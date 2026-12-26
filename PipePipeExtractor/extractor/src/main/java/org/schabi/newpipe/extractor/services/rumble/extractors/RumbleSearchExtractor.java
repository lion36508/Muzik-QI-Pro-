package org.schabi.newpipe.extractor.services.rumble.extractors;

import org.schabi.newpipe.extractor.InfoItem;
import org.schabi.newpipe.extractor.Page;
import org.schabi.newpipe.extractor.StreamingService;
import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandler;
import org.schabi.newpipe.extractor.search.SearchExtractor;
import org.schabi.newpipe.extractor.services.rumble.RumbleApi;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import javax.annotation.Nonnull;

/** One fetch of the public search page; single page, no fake pagination. */
public class RumbleSearchExtractor extends SearchExtractor {
    private List<InfoItem> items = Collections.emptyList();

    public RumbleSearchExtractor(final StreamingService service,
                                 final SearchQueryHandler linkHandler) {
        super(service, linkHandler);
    }

    @Override
    public void onFetchPage(@Nonnull final Downloader downloader)
            throws IOException, ExtractionException {
        items = new ArrayList<InfoItem>(RumbleApi.itemsFromHtml(getServiceId(),
                RumbleApi.fetchPage(downloader,
                        RumbleApi.searchUrl(getSearchString()))));
    }

    @Override
    protected InfoItemsPage<InfoItem> getInitialPageInternal()
            throws IOException, ExtractionException {
        return new InfoItemsPage<>(items, null, Collections.emptyList());
    }

    @Override
    protected InfoItemsPage<InfoItem> getPageInternal(final Page page)
            throws IOException, ExtractionException {
        return new InfoItemsPage<>(Collections.emptyList(), null,
                Collections.emptyList());
    }
}
