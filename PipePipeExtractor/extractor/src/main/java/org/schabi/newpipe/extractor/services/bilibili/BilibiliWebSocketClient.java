package org.schabi.newpipe.extractor.services.bilibili;

import com.grack.nanojson.JsonObject;
import com.grack.nanojson.JsonParser;
import com.grack.nanojson.JsonParserException;

import org.java_websocket.client.WebSocketClient;
import org.java_websocket.handshake.ServerHandshake;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

public class BilibiliWebSocketClient {
    private final String token;
    WrappedWebSocketClient webSocketClient;
    long id;
    private final AtomicBoolean shouldStop = new AtomicBoolean(false);
    // Bounded exponential backoff for auto-reconnect: immediate unbounded
    // reconnect hammered the server (and battery) when it kept dropping us.
    private static final int MAX_RECONNECT_ATTEMPTS = 5;
    private final AtomicInteger reconnectAttempts = new AtomicInteger(0);
    private final ScheduledExecutorService reconnectExecutor =
            Executors.newSingleThreadScheduledExecutor(new ThreadFactory() {
                @Override
                public Thread newThread(Runnable runnable) {
                    Thread thread = new Thread(runnable, "bilibili-ws-reconnect");
                    thread.setDaemon(true);
                    return thread;
                }
            });
    private volatile ScheduledFuture<?> pendingReconnect;

    // Written on the socket thread, drained on the caller's thread; a plain
    // ArrayList here could corrupt/lose messages or throw on clone+clear.
    private final ConcurrentLinkedQueue<JsonObject> messages = new ConcurrentLinkedQueue<>();

    public class WrappedWebSocketClient extends WebSocketClient {
        private ScheduledExecutorService executor;

        public WrappedWebSocketClient() throws URISyntaxException {
            super(new URI("wss://broadcastlv.chat.bilibili.com/sub"), BilibiliService.getWebSocketHeaders());
            this.setConnectionLostTimeout(0);
        }
        public byte[] encode(String data, int op) throws IOException {
            byte[] dataByte = data.getBytes(StandardCharsets.UTF_8);
            int length = dataByte.length;
            byte[] result = {0, 0, 0, 0, 0, 16, 0, 1, 0, 0, 0, (byte) op, 0, 0, 0, 1};
            for(int i = 0; i < 4; i++){
                result[i] = (byte) ((16 + length)/Math.pow(256, 3 - i));
            }
            ByteArrayOutputStream outputStream = new ByteArrayOutputStream( );
            outputStream.write(result);
            outputStream.write(dataByte);
            return outputStream.toByteArray();
        }
        public int readInt(byte[] bytes, int start, int len){
            int result = 0;
            for(int i=0;i < len;i++){
                result = (result << 8) | (bytes[start + i] & 0xff);
            }
            return result;
        }
        public String authPacket(){
            return  String.format("{\"uid\":0,\"roomid\":%s,\"protover\":3,\"platform\":\"web\",\"clientver\":\"1.4.0\",\"type\":2, \"key\":\"%s\"}", id, token);
        }

        @Override
        public void onOpen(ServerHandshake handshakedata) {
            reconnectAttempts.set(0);
            try {
                send(encode(authPacket(), 7));
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
            executor = Executors.newSingleThreadScheduledExecutor();
            // One heartbeat per scheduled run. The previous while loop sent
            // heartbeats back-to-back with no pause, flooding the socket and
            // pinning a CPU core for the whole live session.
            executor.scheduleAtFixedRate(() -> {
                if (shouldStop.get()) {
                    return;
                }
                try {
                    send(encode("",2));
                } catch (IOException e) {
                    e.printStackTrace();
                }
            }, 30000, 30000, TimeUnit.MILLISECONDS);
        }

        @Override
        public void onMessage(String message) {

        }

        @Override
        public void onMessage(ByteBuffer byteBuffer) {
            byte[] data = byteBuffer.array();
            if (data.length < 16) {
                return;
            }
            int op = readInt(data,8,4);
            if(op != 5){
                return ;
            }
            int type = readInt(data, 6,2);
            byte[] body = Arrays.copyOfRange(data, 16, data.length);
            String rawJson = null;
            if(type == 0){
                rawJson = new String(body, StandardCharsets.UTF_8);
            } else if (type == 2) {
                rawJson = new String(utils.decompressZlib(body), StandardCharsets.UTF_8);
            } else if (type == 3) {
                try {
                    rawJson = utils.decompressBrotli(body);
                } catch (IOException e) {
                    return;
                }
            }
            if (rawJson == null || rawJson.isEmpty()) {
                return;
            }
            final String regex = "[\\x00-\\x1f]+";

            String[] groups = rawJson.split(regex);
            for(String group:groups){
                JsonObject result = null;
                try{
                    result = JsonParser.object().from(group);
                    messages.add(result);
                } catch (JsonParserException ignored) {

                }
            }
        }

        @Override
        public void onClose(int code, String reason, boolean remote) {
            stopTimer();
            if(code != -1 && !shouldStop.get()){
                scheduleReconnect();
            }
        }

        @Override
        public void onError(Exception ex) {
            System.out.println(ex.fillInStackTrace());
        }
        public void stopTimer() {
            try {
                executor.shutdown();
            } catch (Exception ignored){

            }

        }
    }
    public BilibiliWebSocketClient(long id, String token) throws URISyntaxException {
        this.id = id;
        this.token = token;
        webSocketClient = new WrappedWebSocketClient();
    }

    public WrappedWebSocketClient getWebSocketClient() {
        return webSocketClient;
    }
    private void scheduleReconnect() {
        int attempt = reconnectAttempts.incrementAndGet();
        if (attempt > MAX_RECONNECT_ATTEMPTS || shouldStop.get()) {
            return;
        }
        long delayMs = Math.min(16_000L, 1_000L << (attempt - 1));
        ScheduledFuture<?> previous = pendingReconnect;
        if (previous != null) {
            previous.cancel(false);
        }
        pendingReconnect = reconnectExecutor.schedule(() -> {
            if (shouldStop.get()) {
                return;
            }
            try {
                // Manual path, but keep the attempt count: wrappedReconnect
                // only resets it on an explicit caller request below.
                shouldStop.set(false);
                webSocketClient.stopTimer();
                webSocketClient = new WrappedWebSocketClient();
                webSocketClient.connectBlocking();
            } catch (Exception ignored) {
                // onClose of the failed socket schedules the next attempt.
            }
        }, delayMs, TimeUnit.MILLISECONDS);
    }

    public void wrappedReconnect() throws URISyntaxException, InterruptedException {
        reconnectAttempts.set(0);
        ScheduledFuture<?> previous = pendingReconnect;
        if (previous != null) {
            previous.cancel(false);
        }
        // disconnect() sets this flag to keep onClose from reconnecting on the intentional close.
        // A reconnect requested after that (e.g. when playback of a live stream resumes) has to
        // clear it again, otherwise the new socket would never send the keep-alive packets and
        // would never reconnect on its own either.
        shouldStop.set(false);
        webSocketClient.stopTimer();
        webSocketClient = new WrappedWebSocketClient();
        webSocketClient.connectBlocking();
    }
    public ArrayList<JsonObject> getMessages() {
        ArrayList<JsonObject> temp = new ArrayList<>();
        JsonObject message;
        while ((message = messages.poll()) != null) {
            temp.add(message);
        }
        return temp;
    }
    public void disconnect(){
        shouldStop.set(true);
        ScheduledFuture<?> previous = pendingReconnect;
        if (previous != null) {
            previous.cancel(false);
        }
        if (webSocketClient != null) {
            webSocketClient.closeConnection(-1, "Scheduled terminate");
            webSocketClient.stopTimer();
        }
    }
}
