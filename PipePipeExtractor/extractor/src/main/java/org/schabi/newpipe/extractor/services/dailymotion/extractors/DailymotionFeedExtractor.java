package org.schabi.newpipe.extractor.services.dailymotion.extractors;

import com.grack.nanojson.JsonObject;

import org.schabi.newpipe.extractor.Page;
import org.schabi.newpipe.extractor.StreamingService;
import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.exceptions.ParsingException;
import org.schabi.newpipe.extractor.kiosk.KioskExtractor;
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler;
import org.schabi.newpipe.extractor.services.dailymotion.DailymotionApi;
import org.schabi.newpipe.extractor.services.hub.HubJson;
import org.schabi.newpipe.extractor.stream.StreamInfoItem;
import org.schabi.newpipe.extractor.stream.StreamInfoItemsCollector;

import java.io.IOException;

import javax.annotation.Nonnull;

public class DailymotionFeedExtractor extends KioskExtractor<StreamInfoItem> {
    private JsonObject response;

    public DailymotionFeedExtractor(final StreamingService service,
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
        response = HubJson.get(downloader, DailymotionApi.NAME,
                DailymotionApi.feedUrl(1));
    }

    @Nonnull
    @Override
    public InfoItemsPage<StreamInfoItem> getInitialPage()
            throws IOException, ExtractionException {
        return page(response, 1);
    }

    @Override
    public InfoItemsPage<StreamInfoItem> getPage(final Page page)
            throws IOException, ExtractionException {
        final int next = parsePage(page);
        final JsonObject json = HubJson.get(getDownloader(), DailymotionApi.NAME,
                DailymotionApi.feedUrl(next));
        return page(json, next);
    }

    private InfoItemsPage<StreamInfoItem> page(final JsonObject json, final int pageNumber) {
        final StreamInfoItemsCollector collector =
                new StreamInfoItemsCollector(getServiceId());
        final java.util.List<StreamInfoItem> items =
                DailymotionApi.items(getServiceId(), json);
        collector.addAll(items);
        // Empty page or page cap ends pagination even if has_more stays true.
        final Page next = !items.isEmpty() && pageNumber < HubJson.MAX_PAGE
                && DailymotionApi.hasMore(json)
                ? new Page(DailymotionApi.feedUrl(pageNumber + 1),
                        String.valueOf(pageNumber + 1))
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
