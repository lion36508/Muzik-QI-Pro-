package org.schabi.newpipe.extractor.services.niconico.extractors;

import static org.schabi.newpipe.extractor.utils.Utils.isNullOrEmpty;

import com.grack.nanojson.JsonObject;
import com.grack.nanojson.JsonParser;
import com.grack.nanojson.JsonParserException;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.schabi.newpipe.extractor.*;
import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.downloader.Response;
import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.exceptions.ParsingException;
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandler;
import org.schabi.newpipe.extractor.search.SearchExtractor;
import org.schabi.newpipe.extractor.services.bilibili.utils;
import org.schabi.newpipe.extractor.services.niconico.NiconicoService;
import org.schabi.newpipe.extractor.services.niconico.NiconicoServiceParsingHelper;

import java.io.IOException;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.annotation.Nonnull;

public class NiconicoSearchExtractor extends SearchExtractor {
    private JsonObject searchCollection;

    public NiconicoSearchExtractor(final StreamingService service,
                                   final SearchQueryHandler linkHandler) {
        super(service, linkHandler);
    }

    @Override
    public void onFetchPage(final @Nonnull Downloader downloader)
            throws IOException, ExtractionException {
    }

    @Nonnull
    @Override
    public InfoItemsPage<InfoItem> getInitialPageInternal() throws IOException, ExtractionException {
        return getPage(new Page(getUrl()));
    }

    @Override
    public InfoItemsPage<InfoItem> getPageInternal(final Page page)
            throws IOException, ExtractionException {
        if (page == null || isNullOrEmpty(page.getUrl())) {
            throw new IllegalArgumentException("page does not contain an URL.");
        }

        final Map<String, List<String>> headers = new HashMap<>();
        headers.put("User-Agent", Collections.singletonList("Mozilla/5.0 (compatible; Googlebot/2.1; +http://www.google.com/bot.html)"));

        final Response rawResponse = getDownloader().get(
                page.getUrl(), headers, NiconicoService.LOCALE);
        NiconicoServiceParsingHelper.throwIfBlocked(rawResponse);
        final String response = rawResponse.responseBody();

        if(page.getUrl().contains(NiconicoService.SEARCH_URL)){
            Element serverResponse = Jsoup.parse(response).selectFirst("meta[name=server-response]");
            if (serverResponse == null) {
                throw new ParsingException("Could not find server-response meta tag");
            }
            try {
                final JsonObject responseJson = JsonParser.object()
                        .from(serverResponse.attr("content"));
                final JsonObject responseData = responseJson.getObject("data");
                final JsonObject responseObj = responseData == null ? null
                        : responseData.getObject("response");
                final JsonObject searchVideo = responseObj == null ? null
                        : responseObj.getObject("$getSearchVideoV2");
                final JsonObject data = searchVideo == null ? null : searchVideo.getObject("data");
                final com.grack.nanojson.JsonArray items = data == null ? null
                        : data.getArray("items");
                if (items == null) {
                    throw new ParsingException("Could not parse search results");
                }

                final MultiInfoItemsCollector collector = new MultiInfoItemsCollector(getServiceId());

                for (Object item : items) {
                    if (item instanceof JsonObject) {
                        collector.commit(new NiconicoSearchContentItemExtractor((JsonObject) item));
                    }
                }

                if(items.isEmpty()){
                    return new InfoItemsPage<>(collector, null);
                }

                return new InfoItemsPage<>(collector, new Page(utils.getNextPageFromCurrentUrl(page.getUrl(), "page", 1)));
            } catch (JsonParserException e) {
                throw new ParsingException("Could not parse search results", e);
            }

        } else if (page.getUrl().contains(NiconicoService.LIVE_SEARCH_URL)) {
            final MultiInfoItemsCollector collector
                    = new MultiInfoItemsCollector(getServiceId());
            final Element embeddedData = Jsoup.parse(response)
                    .selectFirst("script#embedded-data");
            if (embeddedData == null) {
                throw new ParsingException("Could not find live search data");
            }

            try {
                final JsonObject searchResult = JsonParser.object()
                        .from(embeddedData.attr("data-props"))
                        .getObject("searchResult");
                final JsonObject statusData = searchResult == null ? null
                        : searchResult.getObject("statusData");
                final JsonObject onAir = statusData == null ? null
                        : statusData.getObject("onair");
                final com.grack.nanojson.JsonArray programs = onAir == null ? null
                        : onAir.getArray("programs");
                if (programs == null) {
                    throw new ParsingException("Could not parse live search results");
                }
                for (final Object program : programs) {
                    if (program instanceof JsonObject) {
                        collector.commit(new NiconicoLiveSearchInfoItemExtractor(
                                (JsonObject) program));
                    }
                }

                final Page nextPage = onAir.getBoolean("hasMore")
                        ? new Page(utils.getNextPageFromCurrentUrl(page.getUrl(), "page", 1))
                        : null;
                return new InfoItemsPage<>(collector, nextPage);
            } catch (final JsonParserException | ClassCastException e) {
                throw new ParsingException("Could not parse live search results", e);
            }
        } else if (page.getUrl().contains(NiconicoService.PLAYLIST_SEARCH_API_URL)){
            final MultiInfoItemsCollector collector
                    = new MultiInfoItemsCollector(getServiceId());
            final com.grack.nanojson.JsonArray items;
            try {
                searchCollection = JsonParser.object().from(response).getObject("data");
                items = searchCollection == null ? null : searchCollection.getArray("items");
                if (items == null) {
                    throw new ParsingException("could not parse search results.");
                }
            } catch (final JsonParserException e) {
                throw new ParsingException("could not parse search results.", e);
            }
            for (Object item : items) {
                if (item instanceof JsonObject) {
                    collector.commit(new NiconicoPlaylistInfoItemExtractor((JsonObject) item));
                }
            }
            // pageSize=10 (see search query handler): a short page is the last
            // one, otherwise paging continues forever on empty/duplicate pages.
            final Page nextPage = items.size() < 10 ? null
                    : new Page(utils.getNextPageFromCurrentUrl(page.getUrl(), "page", 1));
            return new InfoItemsPage<>(collector, nextPage);
        }

        throw new ExtractionException("Failed to extract NicoNico search result, url: " + page.getUrl() + " , this should never happen");
    }
}
