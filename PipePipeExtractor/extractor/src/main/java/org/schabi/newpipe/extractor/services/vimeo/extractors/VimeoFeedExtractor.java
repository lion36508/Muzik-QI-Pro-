package org.schabi.newpipe.extractor.services.vimeo.extractors;

import org.schabi.newpipe.extractor.Page;
import org.schabi.newpipe.extractor.StreamingService;
import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.exceptions.ParsingException;
import org.schabi.newpipe.extractor.kiosk.KioskExtractor;
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler;
import org.schabi.newpipe.extractor.services.vimeo.VimeoApi;
import org.schabi.newpipe.extractor.stream.StreamInfoItem;
import org.schabi.newpipe.extractor.stream.StreamInfoItemsCollector;

import java.io.IOException;
import java.util.Collections;
import java.util.List;

import javax.annotation.Nonnull;

/**
 * One fetch of the public Staff Picks MediaRSS. Single page only: Vimeo's
 * API needs a token QPlay does not collect, so no fake next page.
 */
public class VimeoFeedExtractor extends KioskExtractor<StreamInfoItem> {
    private List<StreamInfoItem> items = Collections.emptyList();

    public VimeoFeedExtractor(final StreamingService service,
                              final ListLinkHandler linkHandler,
                              final String kioskId) {
        super(service, linkHandler, kioskId);
    }

    @Nonnull
    @Override
    public String getName() throws ParsingException {
        return getId();
    }

    @Override
    public void onFetchPage(@Nonnull final Downloader downloader)
            throws IOException, ExtractionException {
        items = VimeoApi.itemsFromRss(getServiceId(),
                VimeoApi.fetchPage(downloader, VimeoApi.feedUrl()));
        if (items.isEmpty()) {
            throw new ExtractionException(
                    "Vimeo returned no public Staff Picks videos right now.");
        }
    }

    @Nonnull
    @Override
    public InfoItemsPage<StreamInfoItem> getInitialPage()
            throws IOException, ExtractionException {
        final StreamInfoItemsCollector collector =
                new StreamInfoItemsCollector(getServiceId());
        collector.addAll(items);
        return new InfoItemsPage<>(collector, null);
    }

    @Override
    public InfoItemsPage<StreamInfoItem> getPage(final Page page)
            throws IOException, ExtractionException {
        return new InfoItemsPage<>(
                new StreamInfoItemsCollector(getServiceId()), null);
    }
}
