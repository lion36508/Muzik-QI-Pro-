package org.schabi.newpipe.extractor.services.acfun.extractors;

import com.grack.nanojson.JsonObject;

import org.schabi.newpipe.extractor.Page;
import org.schabi.newpipe.extractor.StreamingService;
import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.exceptions.ParsingException;
import org.schabi.newpipe.extractor.kiosk.KioskExtractor;
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler;
import org.schabi.newpipe.extractor.services.acfun.AcFunApi;
import org.schabi.newpipe.extractor.services.hub.HubJson;
import org.schabi.newpipe.extractor.services.linkonly.PublicPage;
import org.schabi.newpipe.extractor.stream.StreamInfoItem;
import org.schabi.newpipe.extractor.stream.StreamInfoItemsCollector;

import java.io.IOException;
import java.util.List;

import javax.annotation.Nonnull;

/** Daily ranking feed. One request, no pagination (ranking is a fixed list). */
public class AcFunFeedExtractor extends KioskExtractor<StreamInfoItem> {
    private JsonObject response;

    public AcFunFeedExtractor(final StreamingService service,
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
        response = HubJson.get(downloader, AcFunApi.NAME, AcFunApi.feedUrl(),
                PublicPage.headers(AcFunApi.BASE + "/"));
    }

    @Nonnull
    @Override
    public InfoItemsPage<StreamInfoItem> getInitialPage()
            throws IOException, ExtractionException {
        final List<StreamInfoItem> items = AcFunApi.items(getServiceId(), response);
        if (items.isEmpty()) {
            throw new ExtractionException("AcFun ranking returned no videos. "
                    + "It may be geo-blocked or need sign-in there.");
        }
        final StreamInfoItemsCollector collector =
                new StreamInfoItemsCollector(getServiceId());
        collector.addAll(items);
        return new InfoItemsPage<>(collector, null);
    }

    @Override
    public InfoItemsPage<StreamInfoItem> getPage(final Page page)
            throws IOException, ExtractionException {
        // Single-page ranking: returning the initial page here would let a
        // caller that ignores nextPage==null loop on duplicates forever.
        return new InfoItemsPage<>(
                new StreamInfoItemsCollector(getServiceId()), null);
    }
}
