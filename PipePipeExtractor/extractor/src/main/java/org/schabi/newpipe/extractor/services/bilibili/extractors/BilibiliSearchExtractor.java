package org.schabi.newpipe.extractor.services.bilibili.extractors;

import java.io.IOException;

import com.grack.nanojson.JsonArray;
import com.grack.nanojson.JsonObject;
import com.grack.nanojson.JsonParser;
import com.grack.nanojson.JsonParserException;

import org.schabi.newpipe.extractor.*;
import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandler;
import org.schabi.newpipe.extractor.search.SearchExtractor;
import org.schabi.newpipe.extractor.services.bilibili.utils;

import static org.schabi.newpipe.extractor.services.bilibili.BilibiliService.getDefaultCookies;
import static org.schabi.newpipe.extractor.services.bilibili.BilibiliService.getHeaders;

public class BilibiliSearchExtractor extends SearchExtractor{

    private JsonObject searchCollection;

    public BilibiliSearchExtractor(StreamingService service, SearchQueryHandler linkHandler) {
        super(service, linkHandler);
    }

    @Override
    public InfoItemsPage<InfoItem> getInitialPageInternal() throws IOException, ExtractionException {
        if (searchCollection == null || searchCollection.getObject("data") == null
                || searchCollection.getObject("data").getArray("result") == null
                || searchCollection.getObject("data").getArray("result").isEmpty()) {
            return new InfoItemsPage<>(new MultiInfoItemsCollector(getServiceId()), null);
        }
        int currentPage = 1;
        String nextPage = getUrl().replace(String.format("page=%s", 1), String.format("page=%s", String.valueOf(currentPage + 1)));
        return new InfoItemsPage<>(getCommittedCollector(), new Page(nextPage, getDefaultCookies()));
    }

    private MultiInfoItemsCollector getCommittedCollector(){
        JsonArray result = searchCollection.getObject("data").getArray("result");
        final MultiInfoItemsCollector collector = new MultiInfoItemsCollector(getServiceId());
        for (int i = 0; i< result.size(); i++) {
            final JsonObject item = result.getObject(i);
            if (item == null) {
                continue;
            }
            String type = item.getString("type");
            if (type == null) {
                continue;
            }
            switch (type){
                case "video":
                    collector.commit(new BilibiliStreamInfoItemExtractor(item));
                    break;
                case "live_room":
                    collector.commit(new BilibiliLiveInfoItemExtractor(item, 0));
                    break;
                case "bili_user":
                    collector.commit(new BilibiliSearchResultChannelInfoItemExtractor(item));
                    break;
                case "media_bangumi":
                case "media_ft":
                    collector.commit(new BilibiliPremiumContentInfoItemExtractor(item));
                    break;
                default:
                    break;
            }
        }
        return collector;
    }

    @Override
    public InfoItemsPage<InfoItem> getPageInternal(Page page) throws IOException, ExtractionException {
        try {
            final String html = utils.getRiskCheckedBody(
                    getDownloader().get(page.getUrl(), getHeaders(getOriginalUrl())));
            searchCollection = JsonParser.object().from(html);
        } catch (JsonParserException e) {
            throw new ExtractionException("Could not parse Bilibili search results page.", e);
        }

        if (searchCollection == null || searchCollection.getObject("data") == null
                || searchCollection.getObject("data").getArray("result") == null
                || searchCollection.getObject("data").getArray("result").isEmpty()) {
            return new InfoItemsPage<>(new MultiInfoItemsCollector(getServiceId()), null);
        }

        if (page == null || page.getUrl() == null || !page.getUrl().contains("page=")) {
            throw new ExtractionException("Bilibili search page url missing page number");
        }
        String currentPageString = page.getUrl().split("page=")[page.getUrl().split("page=").length-1]
                .split("&")[0];
        final int currentPage;
        try {
            currentPage = Integer.parseInt(currentPageString);
        } catch (NumberFormatException e) {
            throw new ExtractionException("Bilibili search page number invalid: " + currentPageString, e);
        }
        String nextPage = page.getUrl().replace(String.format("page=%s", currentPageString), String.format("page=%s", String.valueOf(currentPage + 1)));
        return new InfoItemsPage<>(getCommittedCollector(), new Page(nextPage, getDefaultCookies()));
    }

    @Override
    public void onFetchPage(Downloader downloader) throws IOException, ExtractionException {
        try {
            final String response = utils.getRiskCheckedBody(getDownloader().get(
                    getLinkHandler().getUrl(), getHeaders(getOriginalUrl())));
            searchCollection = JsonParser.object().from(response);
            if (searchCollection.getObject("data") == null
                    || searchCollection.getObject("data").getArray("result") == null) {
                throw new ExtractionException("Bilibili returned an unexpected search response.");
            }
        } catch (final JsonParserException e) {
            throw new ExtractionException("Could not parse Bilibili search results.", e);
        }
    }
}
