package org.schabi.newpipe.extractor.services.dailymotion.extractors;

import com.grack.nanojson.JsonObject;

import org.schabi.newpipe.extractor.InfoItem;
import org.schabi.newpipe.extractor.Page;
import org.schabi.newpipe.extractor.StreamingService;
import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandler;
import org.schabi.newpipe.extractor.search.SearchExtractor;
import org.schabi.newpipe.extractor.services.dailymotion.DailymotionApi;
import org.schabi.newpipe.extractor.services.hub.HubJson;

import java.io.IOException;

import javax.annotation.Nonnull;

public class DailymotionSearchExtractor extends SearchExtractor {
    private JsonObject response;

    public DailymotionSearchExtractor(final StreamingService service,
                                      final SearchQueryHandler linkHandler) {
        super(service, linkHandler);
    }

    @Override
    public void onFetchPage(@Nonnull final Downloader downloader)
            throws IOException, ExtractionException {
        response = HubJson.get(downloader, DailymotionApi.NAME,
                DailymotionApi.searchUrl(getSearchString(), 1));
    }

    @Override
    protected InfoItemsPage<InfoItem> getInitialPageInternal()
            throws IOException, ExtractionException {
        return page(response, 1);
    }

    @Override
    protected InfoItemsPage<InfoItem> getPageInternal(final Page page)
            throws IOException, ExtractionException {
        final int next = DailymotionFeedExtractor.parsePage(page);
        final JsonObject json = HubJson.get(getDownloader(), DailymotionApi.NAME,
                DailymotionApi.searchUrl(getSearchString(), next));
        return page(json, next);
    }

    private InfoItemsPage<InfoItem> page(final JsonObject json, final int pageNumber) {
        final java.util.List<org.schabi.newpipe.extractor.stream.StreamInfoItem> items =
                DailymotionApi.items(getServiceId(), json);
        final Page next = !items.isEmpty() && pageNumber < HubJson.MAX_PAGE
                && DailymotionApi.hasMore(json)
                ? new Page(DailymotionApi.searchUrl(getSearchString(), pageNumber + 1),
                        String.valueOf(pageNumber + 1))
                : null;
        return new InfoItemsPage<>(new java.util.ArrayList<InfoItem>(items), next,
                java.util.Collections.emptyList());
    }
}
