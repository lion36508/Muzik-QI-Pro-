package org.schabi.newpipe.extractor.services.bilibili.extractors;

import static org.schabi.newpipe.extractor.services.bilibili.BilibiliService.getHeaders;

import java.io.IOException;

import com.grack.nanojson.JsonArray;
import com.grack.nanojson.JsonObject;
import com.grack.nanojson.JsonParser;
import com.grack.nanojson.JsonParserException;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
import org.schabi.newpipe.extractor.Page;
import org.schabi.newpipe.extractor.ServiceList;
import org.schabi.newpipe.extractor.StreamingService;
import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.exceptions.ParsingException;
import org.schabi.newpipe.extractor.kiosk.KioskExtractor;
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler;
import org.schabi.newpipe.extractor.services.bilibili.utils;
import org.schabi.newpipe.extractor.stream.StreamInfoItem;
import org.schabi.newpipe.extractor.stream.StreamInfoItemsCollector;

import javax.annotation.Nonnull;

public class BilibiliFeedExtractor extends KioskExtractor<StreamInfoItem> {
    public BilibiliFeedExtractor(StreamingService streamingService, ListLinkHandler linkHandler, String kioskId) {
        super(streamingService, linkHandler, kioskId);
    }

    private JsonObject response = new JsonObject();
    private Document document;

    @Nonnull
    @Override
    public String getName() throws ParsingException {
        return getId();
    }

    @Nonnull
    @Override
    public InfoItemsPage<StreamInfoItem> getInitialPage() throws IOException, ExtractionException {
        final StreamInfoItemsCollector collector = new StreamInfoItemsCollector(getServiceId());
        JsonArray results = null;
        final JsonObject data = response == null ? null : response.getObject("data");
        switch (getId() == null ? "" : getId()) {
            case "Recommended Videos":
                results = data == null ? null : data.getArray("item");
                if (results != null) {
                    for (int i = 0; i < results.size(); i++) {
                        final JsonObject item = results.getObject(i);
                        if (item != null) {
                            collector.commit(new BilibiliRecommendedVideosInfoItemExtractor(item));
                        }
                    }
                }
                break;
            case "Recommended Lives":
                results = response == null ? null : response.getArray("data");
                if (results != null) {
                    for (int i = 0; i < results.size(); i++) {
                        final JsonObject item = results.getObject(i);
                        if (item != null) {
                            collector.commit(new BilibiliRecommendLiveInfoItemExtractor(item));
                        }
                    }
                }
                break;
            case "Top 100":
                results = data == null ? null : data.getArray("list");
                if (results != null) {
                    for (int i = 0; i < results.size(); i++) {
                        final JsonObject item = results.getObject(i);
                        if (item != null) {
                            collector.commit(new BilibiliTrendingInfoItemExtractor(item));
                        }
                    }
                }
                break;
            default:
                break;
        }
        if (ServiceList.BiliBili.getFilterTypes().contains("recommendations")) {
            collector.applyBlocking(ServiceList.BiliBili.getFilterConfig());
        }
        return new InfoItemsPage<>(collector, null);
    }

    @Override
    public InfoItemsPage<StreamInfoItem> getPage(Page page) throws IOException, ExtractionException {
        return new InfoItemsPage<>(new StreamInfoItemsCollector(getServiceId()), null);
    }

    @Override
    public void onFetchPage(Downloader downloader) throws IOException, ExtractionException {
        final String url;
        switch (getId() == null ? "" : getId()) {
            case "Top 100":
                url = getUrl();
                break;
            case "Recommended Lives":
                url = getUrl() + "&page=1";
                break;
            case "Recommended Videos":
            default:
                url = "https://api.bilibili.com/x/web-interface/index/top/rcmd?fresh_type=3";
                break;
        }
        try {
            response = JsonParser.object().from(utils.getRiskCheckedBody(
                    downloader.get(url, getHeaders(getOriginalUrl()))));
        } catch (JsonParserException e) {
            // Previously Recommended Videos swallowed this and then NPE'd in
            // getInitialPage, masking the real (retryable) failure.
            throw new ExtractionException("Could not parse Bilibili feed", e);
        }
        if (response != null && response.isNumber("code") && response.getLong("code") != 0) {
            throw new ExtractionException("Bilibili feed request failed ("
                    + response.getLong("code") + "): " + response.getString("message", ""));
        }
    }

}
