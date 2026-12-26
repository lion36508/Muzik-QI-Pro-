package org.schabi.newpipe.extractor.services.rumble.extractors;

import org.schabi.newpipe.extractor.Page;
import org.schabi.newpipe.extractor.StreamingService;
import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.exceptions.ParsingException;
import org.schabi.newpipe.extractor.kiosk.KioskExtractor;
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler;
import org.schabi.newpipe.extractor.services.rumble.RumbleApi;
import org.schabi.newpipe.extractor.stream.StreamInfoItem;
import org.schabi.newpipe.extractor.stream.StreamInfoItemsCollector;

import java.io.IOException;
import java.util.Collections;
import java.util.List;

import javax.annotation.Nonnull;

/**
 * One fetch of the public /videos listing. Single page only: Rumble has no
 * public feed API and its HTML pagination is not a stable contract, so no
 * fake next page is offered.
 */
public class RumbleFeedExtractor extends KioskExtractor<StreamInfoItem> {
    private List<StreamInfoItem> items = Collections.emptyList();

    public RumbleFeedExtractor(final StreamingService service,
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
        items = RumbleApi.itemsFromHtml(getServiceId(),
                RumbleApi.fetchPage(downloader, RumbleApi.feedUrl()));
        if (items.isEmpty()) {
            throw new ExtractionException(
                    "Rumble returned no public videos for the feed right now.");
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
