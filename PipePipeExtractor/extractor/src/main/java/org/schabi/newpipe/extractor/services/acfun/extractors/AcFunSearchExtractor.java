package org.schabi.newpipe.extractor.services.acfun.extractors;

import com.grack.nanojson.JsonObject;

import org.schabi.newpipe.extractor.InfoItem;
import org.schabi.newpipe.extractor.Page;
import org.schabi.newpipe.extractor.StreamingService;
import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandler;
import org.schabi.newpipe.extractor.search.SearchExtractor;
import org.schabi.newpipe.extractor.services.acfun.AcFunApi;
import org.schabi.newpipe.extractor.services.hub.HubJson;
import org.schabi.newpipe.extractor.services.linkonly.PublicPage;
import org.schabi.newpipe.extractor.stream.StreamInfoItem;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import javax.annotation.Nonnull;

public class AcFunSearchExtractor extends SearchExtractor {
    private JsonObject response;

    public AcFunSearchExtractor(final StreamingService service,
                                final SearchQueryHandler linkHandler) {
        super(service, linkHandler);
    }

    @Override
    public void onFetchPage(@Nonnull final Downloader downloader)
            throws IOException, ExtractionException {
        response = fetch(downloader, 1);
    }

    private JsonObject fetch(final Downloader downloader, final int page)
            throws IOException, ExtractionException {
        return HubJson.get(downloader, AcFunApi.NAME,
                AcFunApi.searchUrl(getSearchString(), page),
                PublicPage.headers(AcFunApi.BASE + "/search?keyword="
                        + AcFunApi.encode(getSearchString())));
    }

    @Override
    protected InfoItemsPage<InfoItem> getInitialPageInternal()
            throws IOException, ExtractionException {
        return page(response, 1);
    }

    @Override
    protected InfoItemsPage<InfoItem> getPageInternal(final Page page)
            throws IOException, ExtractionException {
        final int next;
        try {
            next = Math.max(2, HubJson.clampPage(Integer.parseInt(page.getId())));
        } catch (final Exception e) {
            // Do not bounce back to page 1 (it would offer page 2 again).
            return new InfoItemsPage<>(Collections.emptyList(), null,
                    Collections.emptyList());
        }
        return page(fetch(getDownloader(), next), next);
    }

    private InfoItemsPage<InfoItem> page(final JsonObject json, final int pageNumber) {
        final List<StreamInfoItem> items = AcFunApi.items(getServiceId(), json);
        // Next page only when this page was full; empty/short page = end.
        final Page next = items.size() >= 20 && pageNumber < HubJson.MAX_PAGE
                ? new Page(AcFunApi.searchUrl(getSearchString(), pageNumber + 1),
                        String.valueOf(pageNumber + 1))
                : null;
        return new InfoItemsPage<>(new ArrayList<InfoItem>(items), next,
                Collections.emptyList());
    }
}
