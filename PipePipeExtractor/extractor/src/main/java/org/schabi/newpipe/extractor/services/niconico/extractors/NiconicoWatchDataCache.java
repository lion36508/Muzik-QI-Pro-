package org.schabi.newpipe.extractor.services.niconico.extractors;

import com.grack.nanojson.JsonObject;
import com.grack.nanojson.JsonParser;
import com.grack.nanojson.JsonParserException;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.schabi.newpipe.extractor.ServiceList;
import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.downloader.Response;
import org.schabi.newpipe.extractor.exceptions.*;
import org.schabi.newpipe.extractor.services.niconico.NiconicoService;
import org.schabi.newpipe.extractor.services.niconico.NiconicoServiceParsingHelper;

import java.io.IOException;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;

import javax.annotation.Nonnull;

public class NiconicoWatchDataCache {
    volatile String lastId;
    volatile Response response;
    volatile Document page;
    volatile JsonObject watchData;
    volatile WatchDataType watchDataType;
    private String threadServer;
    private String threadId;
    private long startAt;
    private String streamCookie="";

    public enum WatchDataType {
        LOGIN(1),
        GUEST(0);

        private final int value;

        WatchDataType(final int value) {
            this.value = value;
        }

        public int getValue() {
            return value;
        }
    }
    public void invalidate(){
        lastId = null;
    }

    @Nonnull
    public JsonObject refreshAndGetWatchData(final Downloader downloader,
                                             @Nonnull final String id) throws ExtractionException, IOException {
        if (watchData != null && id.equals(lastId)) {
            return watchData;
        }

        String url = NiconicoService.WATCH_URL + id;
        if(id.contains("live.nicovideo.jp")){
            url = id;
        }
        final HashMap<String, List<String>> headers = new HashMap<>();
        headers.put("User-Agent", Collections.singletonList("Mozilla/5.0 (compatible; Googlebot/2.1; +http://www.google.com/bot.html)"));
        if (ServiceList.NicoNico.hasTokens()) {
            headers.put("Cookie", Collections.singletonList(ServiceList.NicoNico.getTokens()));
        }
        // Parse into locals and only commit to the cache on success: a failed
        // refresh for a new id must not leave the previous id pointing at
        // this id's (partial) page/data, or a retry serves the wrong video.
        final Response newResponse = downloader.get(url, headers, NiconicoService.LOCALE);
        NiconicoServiceParsingHelper.throwIfBlocked(newResponse);
        final Document newPage = Jsoup.parse(newResponse.responseBody());
        final WatchDataType newType;
        final JsonObject newWatchData;
        try {
            Element element = newPage.select("meta[name=\"server-response\"]").first();
            if (element == null) {
                newType = WatchDataType.LOGIN; //need login
                if(newResponse.responseBody().contains("チャンネル会員専用動画")){
                    throw new PaidContentException("Channel member limited videos");
                } else if (newResponse.responseBody().contains("地域と同じ地域からのみ視聴")) {
                    throw new GeographicRestrictionException("Sorry, this video can only be viewed in the same region where it was uploaded.");
                } else if (newResponse.responseBody().contains("この動画を視聴するにはログインが必要です。")) {
                    // This login prompt can hide a paywall that appears after sign-in.
                    throw new PaidContentException("This video requires paid access after login.");
                }
                final String message = newPage.select("p.fail-message").text();
                if (message.isEmpty()) {
                    throw new ParsingException("Missing Niconico server-response metadata");
                }
                if (message.contains("削除されました") || message.contains("動画が見つかりません")) {
                    throw new ContentNotAvailableException(message);
                }
                throw new ExtractionException("Niconico watch page error: " + message);
            } else {
                newType = WatchDataType.GUEST;
            }
            if (newType == WatchDataType.LOGIN) {
                newWatchData = JsonParser.object().from(
                        newPage.getElementsByClass("content WatchAppContainer")
                                .attr("data-video"));
            } else {
                final JsonObject data = JsonParser.object().from(
                        element.attr("content")).getObject("data");
                final JsonObject responseData = data == null ? null : data.getObject("response");
                if (responseData == null) {
                    throw new ParsingException("Missing Niconico watch data");
                }
                // the watch data is nested in a $watchV4 object since NicoNico's October 2026 change
                final JsonObject watchV4 = responseData.getObject("$watchV4");
                newWatchData = watchV4 != null ? watchV4.getObject("data") : responseData;
            }
        } catch (JsonParserException e) {
            throw new ParsingException("Failed to parse content", e);
        }
        if (newWatchData == null) {
            throw new ParsingException("Missing Niconico watch data");
        }

        if ("FORBIDDEN".equals(newWatchData.getString("errorCode"))) { //TODO: also for other types such as member limited vids
            switch (newWatchData.getString("reasonCode", "")) {
                case "DOMESTIC_VIDEO":
                    throw new GeographicRestrictionException("This video is only available in Japan");
                case "HARMFUL_VIDEO":
                    throw new NeedLoginException("This content need an account to view");
                default:
                    throw new AccessRestrictedException("Niconico access forbidden: "
                            + newWatchData.getString("reasonCode", "unknown"));
            }
        } else if ("PAYMENT_PREVIEW_SUPPORTED".equals(newWatchData.getString("okReason"))) {
            final JsonObject payment = newWatchData.getObject("payment");
            final JsonObject videoPayment = payment == null ? null : payment.getObject("video");
            if (payment != null && videoPayment != null) {
                final String billingType = videoPayment.getString("billingType",
                        payment.getString("billingType", ""));
                if (videoPayment.getBoolean("isPremium")
                        || "premium_only".equals(payment.getString("watchableUserType", ""))) {
                    throw new PaidContentException("This content is limited to premium users");
                } else if ("member_only".equals(billingType)) {
                    throw new PaidContentException("This content is limited to channel members");
                }
            }
        }

        response = newResponse;
        page = newPage;
        watchDataType = newType;
        watchData = newWatchData;
        lastId = id;
        return newWatchData;
    }

    public JsonObject getLastWatchData() {
        return watchData;
    }

    public WatchDataType getLastWatchDataType() {
        return watchDataType;
    }

    public Document getLastPage() {
        return page;
    }

    public Response getLastResponse() {
        return response;
    }

    public String getThreadServer() {
        return threadServer;
    }

    public void setThreadServer(String threadServer) {
        this.threadServer = threadServer;
    }

    public long getStartAt() {
        return startAt;
    }

    public void setStartAt(long startAt) {
        this.startAt = startAt;
    }

    public String getStreamCookie() {
        final String own = streamCookie == null ? "" : streamCookie;
        if(ServiceList.NicoNico.hasTokens()){
            String cookie = ServiceList.NicoNico.getTokens();
            if (cookie == null) {
                return own;
            }
            if(cookie.endsWith(";")){
                cookie = cookie.substring(0, cookie.length() - 1);
            }
            return own.isEmpty() ? cookie : cookie + ";" + own;
        }
        return own;
    }

    public void setStreamCookie(String streamCookie) {
        this.streamCookie = streamCookie == null ? "" : streamCookie;
    }
}
