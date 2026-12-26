package org.schabi.newpipe.extractor.services.odysee.extractors;

import com.grack.nanojson.JsonObject;

import org.schabi.newpipe.extractor.Page;
import org.schabi.newpipe.extractor.StreamingService;
import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.exceptions.ParsingException;
import org.schabi.newpipe.extractor.kiosk.KioskExtractor;
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler;
import org.schabi.newpipe.extractor.services.hub.HubJson;
import org.schabi.newpipe.extractor.services.odysee.OdyseeApi;
import org.schabi.newpipe.extractor.stream.StreamInfoItem;
import org.schabi.newpipe.extractor.stream.StreamInfoItemsCollector;

import java.io.IOException;
import java.util.List;

import javax.annotation.Nonnull;

public class OdyseeFeedExtractor extends KioskExtractor<StreamInfoItem> {
    private JsonObject response;

    public OdyseeFeedExtractor(final StreamingService service,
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
        response = OdyseeApi.claimSearch(downloader, null, 1);
    }

    @Nonnull
    @Override
    public InfoItemsPage<StreamInfoItem> getInitialPage() {
        return page(OdyseeApi.items(getServiceId(), response), 1);
    }

    @Override
    public InfoItemsPage<StreamInfoItem> getPage(final Page page)
            throws IOException, ExtractionException {
        final int next = parsePage(page);
        final JsonObject json = OdyseeApi.claimSearch(getDownloader(), null, next);
        return page(OdyseeApi.items(getServiceId(), json), next);
    }

    private InfoItemsPage<StreamInfoItem> page(final List<StreamInfoItem> items,
                                               final int pageNumber) {
        final StreamInfoItemsCollector collector =
                new StreamInfoItemsCollector(getServiceId());
        collector.addAll(items);
        final Page next = items.size() >= OdyseeApi.PAGE_SIZE
                && pageNumber < HubJson.MAX_PAGE
                ? new Page(OdyseeApi.BASE, String.valueOf(pageNumber + 1))
                : null;
        return new InfoItemsPage<>(collector, next);
    }

    static int parsePage(final Page page) {
        try {
            return Math.max(2, HubJson.clampPage(Integer.parseInt(page.getId())));
        } catch (final Exception e) {
            return 2;
        }
    }
}
