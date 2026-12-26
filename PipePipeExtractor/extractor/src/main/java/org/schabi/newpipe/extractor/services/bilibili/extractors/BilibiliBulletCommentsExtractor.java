package org.schabi.newpipe.extractor.services.bilibili.extractors;

import com.grack.nanojson.JsonObject;
import com.grack.nanojson.JsonParserException;
import org.json.JSONException;
import org.json.JSONObject;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
import org.schabi.newpipe.extractor.StreamingService;
import org.schabi.newpipe.extractor.bulletComments.BulletCommentsExtractor;
import org.schabi.newpipe.extractor.bulletComments.BulletCommentsInfoItem;
import org.schabi.newpipe.extractor.bulletComments.BulletCommentsInfoItemsCollector;
import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.exceptions.ParsingException;
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler;
import org.schabi.newpipe.extractor.services.bilibili.BilibiliWebSocketClient;
import org.schabi.newpipe.extractor.services.bilibili.WatchDataCache;
import org.schabi.newpipe.extractor.services.bilibili.utils;

import javax.annotation.Nonnull;
import java.io.IOException;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.List;

import static org.schabi.newpipe.extractor.services.bilibili.BilibiliService.*;

public class BilibiliBulletCommentsExtractor extends BulletCommentsExtractor {
    private long cid;
    private long roomId;
    private long startTime;
    private Document result;
    private BilibiliWebSocketClient webSocketClient;
    private boolean isLive = false;
    private WatchDataCache watchDataCache;

    public BilibiliBulletCommentsExtractor(StreamingService service, ListLinkHandler uiHandler, WatchDataCache watchDataCache) {
        super(service, uiHandler);
        this.watchDataCache = watchDataCache;
    }

    @Override
    public void onFetchPage(@Nonnull Downloader downloader) throws IOException, ExtractionException {
        if (getUrl().contains(LIVE_BASE_URL)) {
            try {
                roomId = watchDataCache.getRoomId();
                if (roomId <= 0) {
                    throw new ExtractionException("Bilibili live room id unknown");
                }
                startTime = watchDataCache.getStartTime();
                String token = new JSONObject(downloader.get(QUERY_DANMU_INFO_URL + roomId).responseBody()).getJSONObject("data").getString("token");
                webSocketClient = new BilibiliWebSocketClient(roomId, token);
                webSocketClient.getWebSocketClient().connectBlocking();
                isLive = true;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new ExtractionException("Interrupted connecting to live chat", e);
            } catch (URISyntaxException e) {
                throw new ParsingException("Failed to connect to live chat", e);
            } catch (JSONException e) {
                throw new ParsingException("Failed to connect to live chat", e);
            }
            return;
        }
        cid = watchDataCache.getCid(getId());
        if (cid <= 0) {
            throw new ExtractionException("Bilibili danmaku cid unknown for " + getId());
        }
        result = Jsoup.parse(new String(utils.decompress(downloader.get(
                QUERY_VIDEO_BULLET_COMMENTS_URL + cid).rawResponseBody()),
                java.nio.charset.StandardCharsets.UTF_8));
    }

    @Override
    public List<BulletCommentsInfoItem> getLiveMessages() {
        final BulletCommentsInfoItemsCollector collector =
                new BulletCommentsInfoItemsCollector(getServiceId());
        if (webSocketClient == null) {
            return new InfoItemsPage<>(collector, null).getItems();
        }
        ArrayList<JsonObject> messages = webSocketClient.getMessages();
        for (final JsonObject message : messages) {
            String cmd = message == null ? null : message.getString("cmd");
            if (cmd == null) {
                continue;
            }
            try {
                if (cmd.equals("DANMU_MSG")) {
                    collector.commit(new BilibiliLiveBulletCommentsInfoItemExtractor(message, startTime));
                } else if (cmd.contains("SUPER_CHAT_MESSAGE")) {
                    collector.commit(new BilibiliSuperChatInfoItemExtractor(message, startTime));
                }

            } catch (JsonParserException e) {
                throw new RuntimeException(e);
            }
        }
        return new InfoItemsPage<>(collector, null).getItems();
    }

    @Nonnull
    @Override
    public InfoItemsPage<BulletCommentsInfoItem> getInitialPage() throws IOException, ExtractionException {
        final BulletCommentsInfoItemsCollector collector =
                new BulletCommentsInfoItemsCollector(getServiceId());
        if (getUrl().contains(LIVE_BASE_URL) || result == null) {
            return new InfoItemsPage<>(collector, null);
        } else {
            if (result.select("state").text().equals("1")) {
                return new InfoItemsPage<>(collector, null);
            } else {
                Elements elements = result.select("d");
                for (final Element element : elements) {
                    final String[] attrs = element.attr("p").split(",");
                    if (attrs.length <= 5) {
                        continue; // one malformed entry must not lose all danmaku
                    }
                    try {
                        if (Integer.parseInt(attrs[5].trim()) == 3) { // voting
                            continue;
                        }
                    } catch (NumberFormatException ignored) {
                        continue;
                    }
                    collector.commit(new BilibiliBulletCommentsInfoItemExtractor(element));
                }
            }
            return new InfoItemsPage<>(collector, null);
        }
    }

    @Override
    public boolean isLive() {
        return isLive;
    }

    @Override
    public void disconnect() {
        if (webSocketClient != null) {
            webSocketClient.disconnect();
        }
    }

    @Override
    public void reconnect() {
        if (webSocketClient != null && webSocketClient.getWebSocketClient() != null
                && webSocketClient.getWebSocketClient().isClosed()) {
            try {
                webSocketClient.wrappedReconnect();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (URISyntaxException ignored) {
                // keep the closed client; a later reconnect can retry
            }
        }
    }
}
