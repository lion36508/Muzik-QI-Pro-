package org.schabi.newpipe.extractor.services.hub;

import org.schabi.newpipe.extractor.StreamingService;
import org.schabi.newpipe.extractor.channel.ChannelExtractor;
import org.schabi.newpipe.extractor.channel.ChannelTabExtractor;
import org.schabi.newpipe.extractor.comments.CommentsExtractor;
import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler;
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandlerFactory;
import org.schabi.newpipe.extractor.localization.Localization;
import org.schabi.newpipe.extractor.playlist.PlaylistExtractor;
import org.schabi.newpipe.extractor.subscription.SubscriptionExtractor;
import org.schabi.newpipe.extractor.suggestion.SuggestionExtractor;

import java.util.Collections;
import java.util.List;

/**
 * Base for Global Hub sources: native feed (kiosk) + search + stream only.
 * Zero browser, no login. Channels/playlists/comments are honestly
 * unsupported instead of opening a web page.
 */
public abstract class HubService extends StreamingService {
    public HubService(final int id, final String name) {
        super(id, name, Collections.singletonList(ServiceInfo.MediaCapability.VIDEO));
    }

    @Override
    public long getInfoCacheExpirationMillis() {
        // Signed stream urls (Dailymotion HLS) expire; keep reuse short.
        return 10 * 60 * 1000L;
    }

    @Override
    public ListLinkHandlerFactory getChannelLHFactory() {
        return null;
    }

    @Override
    public ListLinkHandlerFactory getChannelTabLHFactory() {
        return null;
    }

    @Override
    public ListLinkHandlerFactory getPlaylistLHFactory() {
        return null;
    }

    @Override
    public ListLinkHandlerFactory getCommentsLHFactory() {
        return null;
    }

    @Override
    public SuggestionExtractor getSuggestionExtractor() {
        return null;
    }

    @Override
    public SubscriptionExtractor getSubscriptionExtractor() {
        return null;
    }

    @Override
    public ChannelExtractor getChannelExtractor(final ListLinkHandler linkHandler)
            throws ExtractionException {
        throw new ExtractionException(getServiceInfo().getName()
                + " channels are not supported in QPlay yet.");
    }

    @Override
    public ChannelTabExtractor getChannelTabExtractor(final ListLinkHandler linkHandler)
            throws ExtractionException {
        throw new ExtractionException(getServiceInfo().getName()
                + " channels are not supported in QPlay yet.");
    }

    @Override
    public PlaylistExtractor getPlaylistExtractor(final ListLinkHandler linkHandler)
            throws ExtractionException {
        throw new ExtractionException(getServiceInfo().getName()
                + " playlists are not supported in QPlay yet.");
    }

    @Override
    public CommentsExtractor getCommentsExtractor(final ListLinkHandler linkHandler)
            throws ExtractionException {
        throw new ExtractionException(getServiceInfo().getName()
                + " comments are not supported in QPlay.");
    }

    @Override
    public List<Localization> getSupportedLocalizations() {
        return Localization.listFrom("en");
    }
}
