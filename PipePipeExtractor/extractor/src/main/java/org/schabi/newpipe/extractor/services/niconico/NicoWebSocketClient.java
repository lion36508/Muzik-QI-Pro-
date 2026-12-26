package org.schabi.newpipe.extractor.services.niconico;

import com.grack.nanojson.JsonArray;
import com.grack.nanojson.JsonObject;
import com.grack.nanojson.JsonParser;
import com.grack.nanojson.JsonParserException;

import org.java_websocket.client.WebSocketClient;
import org.java_websocket.handshake.ServerHandshake;
import org.schabi.newpipe.extractor.services.bilibili.BilibiliWebSocketClient;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.Map;
import java.util.StringJoiner;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import javax.annotation.Nonnull;

public class NicoWebSocketClient  {
    volatile WrappedWebSocketClient webSocketClient;
    private final URI serverUri;
    private final Map<String, String> httpHeaders;

    private volatile String serverUrl;
    private String threadId;
    private volatile String url;
    private volatile String streamCookie;
    private volatile int retryTimes = 0;
    private volatile boolean disconnected = false;
    private static final int MAX_RECONNECT_ATTEMPTS = 5;
    // Backoff between reconnect attempts (1s/2s/4s/8s/16s), not immediate.
    private final ScheduledExecutorService reconnectExecutor =
            Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread thread = new Thread(runnable, "nico-ws-reconnect");
                thread.setDaemon(true);
                return thread;
            });
    private volatile ScheduledFuture<?> pendingReconnect;
    private Map<String, String> pageIndicators;

    private final ArrayList<JsonObject> messages  = new ArrayList<>();
    public class WrappedWebSocketClient extends WebSocketClient {
        public int type;
        private boolean shouldSkip = false;

    public WrappedWebSocketClient() {
            super(serverUri, httpHeaders);
        }

        @Override
        public void onOpen(ServerHandshake handshakedata) {
            send("{\"type\":\"startWatching\",\"data\":{\"stream\":{\"quality\":\"abr\",\"protocol\":\"hls\",\"latency\":\"high\",\"accessRightMethod\":\"single_cookie\",\"chasePlay\":false},\"room\":{\"protocol\":\"webSocket\",\"commentable\":true},\"reconnect\":false}}");
        }

        @Override
        public void onMessage(String message) {
            if (message == null) {
                return;
            }
            if (message.equals("{\"type\":\"ping\"}")){
                send("{\"type\":\"pong\"}");
                send("{\"type\":\"keepSeat\"}");
            }
            else {
                try {
                    JsonObject data = JsonParser.object().from(message);
                    final JsonObject chat = data.getObject("chat");
                    final String chatContent = chat == null ? null : chat.getString("content");
                    if (chat != null && chatContent != null && !shouldSkip
                            && !chatContent.startsWith("/nicoad")
                            && !chatContent.startsWith("/info")
                            && !chatContent.startsWith("/gift")) {
                        synchronized (messages) {
                            messages.add(chat);
                        }
                    }else if(data.has("type")){
                        if("stream".equals(data.getString("type"))){
                            final JsonObject streamData = data.getObject("data");
                            if (streamData == null) {
                                return;
                            }
                            final JsonArray cookies = streamData.getArray("cookies");
                            final StringJoiner cookieHeader = new StringJoiner("; ");
                            for (final Object cookieObject : cookies == null
                                    ? java.util.Collections.emptyList() : cookies) {
                                if (cookieObject instanceof JsonObject) {
                                    final JsonObject cookie = (JsonObject) cookieObject;
                                    final String name = cookie.getString("name");
                                    final String value = cookie.getString("value");
                                    if (name != null && !name.isEmpty()
                                            && value != null && !value.isEmpty()) {
                                        cookieHeader.add(name + "=" + value);
                                    }
                                }
                            }
                            streamCookie = cookieHeader.toString();
                            url = streamData.getString("uri");
                            if (url != null) {
                                retryTimes = 0;
                            }
                        }else if("messageServer".equals(data.getString("type"))){
                            final JsonObject serverData = data.getObject("data");
                            if (serverData != null) {
                                serverUrl = serverData.getString("viewUri");
                            }
                        }
                    } else if(data.has("ping")){
                        final JsonObject ping = data.getObject("ping");
                        String content = ping == null ? null : ping.getString("content");
                        if("pf:0".equals(content)){
                            shouldSkip = false;
                        }
                    }
                } catch (JsonParserException | RuntimeException ignored) {
                    // A malformed server message must not kill the socket thread.
                }
            }
        }

        @Override
        public void onClose(int code, String reason, boolean remote) {
            // Bounded reconnect: an unbounded immediate reconnect loop hammers
            // the server (and the battery) when it keeps dropping us.
            if(type != 0 && code != -1 && !disconnected
                    && retryTimes < MAX_RECONNECT_ATTEMPTS){
                retryTimes++;
                long delayMs = Math.min(16_000L, 1_000L << (retryTimes - 1));
                ScheduledFuture<?> previous = pendingReconnect;
                if (previous != null) {
                    previous.cancel(false);
                }
                pendingReconnect = reconnectExecutor.schedule(() -> {
                    if (disconnected) {
                        return;
                    }
                    try {
                        wrappedReconnect();
                    } catch (URISyntaxException | InterruptedException
                            | RuntimeException ignored) {
                        // Give up quietly; the caller times out and can retry.
                    }
                }, delayMs, TimeUnit.MILLISECONDS);
            }
        }

        @Override
        public void onError(Exception ex) {
            // onClose follows and handles bounded reconnect.
        }
    }
    public NicoWebSocketClient(URI serverUri, Map<String, String> httpHeaders){
        this.serverUri = serverUri;
        this.httpHeaders = httpHeaders;
        webSocketClient = new WrappedWebSocketClient();
    }
    public WrappedWebSocketClient getWebSocketClient() {
        return webSocketClient;
    }
    public void wrappedReconnect() throws URISyntaxException, InterruptedException {
        if (disconnected) {
            return;
        }
        webSocketClient = new WrappedWebSocketClient();
        webSocketClient.connect();
    }
    public ArrayList<JsonObject> getMessages() {
        synchronized (messages) {
            ArrayList<JsonObject> temp = (ArrayList<JsonObject>) messages.clone();
            messages.clear();
            return temp;
        }
    }
    public void disconnect(){
        disconnected = true;
        ScheduledFuture<?> previous = pendingReconnect;
        if (previous != null) {
            previous.cancel(false);
        }
        final WrappedWebSocketClient client = webSocketClient;
        if (client != null) {
            client.closeConnection(-1, "Scheduled terminate");
        }
    }
    public boolean hasUrl(){
        return url !=  null;
    }

    public String getUrl() {
        return url;
    }

    public String getStreamCookie() {
        return streamCookie;
    }

    public String getServerUrl() {
        return serverUrl;
    }

    public String getThreadId() {
        return threadId;
    }

    public void setThreadId(String threadId) {
        this.threadId = threadId;
    }
}
