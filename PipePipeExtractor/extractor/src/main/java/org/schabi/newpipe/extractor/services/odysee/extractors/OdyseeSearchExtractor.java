package org.schabi.newpipe.extractor.services.odysee.extractors;

import org.schabi.newpipe.extractor.InfoItem;
import org.schabi.newpipe.extractor.Page;
import org.schabi.newpipe.extractor.StreamingService;
import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandler;
import org.schabi.newpipe.extractor.search.SearchExtractor;
import org.schabi.newpipe.extractor.services.hub.HubJson;
import org.schabi.newpipe.extractor.services.odysee.OdyseeApi;
import org.schabi.newpipe.extractor.stream.StreamInfoItem;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import javax.annotation.Nonnull;

public class OdyseeSearchExtractor extends SearchExtractor {
    private List<StreamInfoItem> firstPage = Collections.emptyList();

    public OdyseeSearchExtractor(final StreamingService service,
                                 final SearchQueryHandler linkHandler) {
        super(service, linkHandler);
    }

    @Override
    public void onFetchPage(@Nonnull final Downloader downloader)
            throws IOException, ExtractionException {
        firstPage = OdyseeApi.search(downloader, getServiceId(), getSearchString(), 1);
    }

    @Override
    protected InfoItemsPage<InfoItem> getInitialPageInternal()
            throws IOException, ExtractionException {
        return page(firstPage, 1);
    }

    @Override
    protected InfoItemsPage<InfoItem> getPageInternal(final Page page)
            throws IOException, ExtractionException {
        final int next = OdyseeFeedExtractor.parsePage(page);
        return page(OdyseeApi.search(getDownloader(), getServiceId(),
                getSearchString(), next), next);
    }

    private InfoItemsPage<InfoItem> page(final List<StreamInfoItem> items,
                                         final int pageNumber)
            throws IOException, ExtractionException {
        final Page next = items.size() >= OdyseeApi.PAGE_SIZE
                && pageNumber < HubJson.MAX_PAGE
                ? new Page(getUrl(), String.valueOf(pageNumber + 1))
                : null;
        return new InfoItemsPage<>(new ArrayList<InfoItem>(items), next,
                Collections.emptyList());
    }
}
