package org.schabi.newpipe.extractor.services.acfun;

import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.kiosk.KioskList;
import org.schabi.newpipe.extractor.linkhandler.LinkHandler;
import org.schabi.newpipe.extractor.linkhandler.LinkHandlerFactory;
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandler;
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandlerFactory;
import org.schabi.newpipe.extractor.search.SearchExtractor;
import org.schabi.newpipe.extractor.services.acfun.extractors.AcFunFeedExtractor;
import org.schabi.newpipe.extractor.services.acfun.extractors.AcFunSearchExtractor;
import org.schabi.newpipe.extractor.services.acfun.extractors.AcFunStreamExtractor;
import org.schabi.newpipe.extractor.services.acfun.linkHandler.AcFunFeedLinkHandlerFactory;
import org.schabi.newpipe.extractor.services.acfun.linkHandler.AcFunSearchQueryHandlerFactory;
import org.schabi.newpipe.extractor.services.acfun.linkHandler.AcFunStreamLinkHandlerFactory;
import org.schabi.newpipe.extractor.services.hub.HubService;
import org.schabi.newpipe.extractor.stream.StreamExtractor;

/** AcFun: public ranking feed + search + page HLS, no login/browser. */
public class AcFunService extends HubService {
    public AcFunService(final int id) {
        super(id, AcFunApi.NAME);
    }

    @Override
    public String getBaseUrl() {
        return AcFunApi.BASE;
    }

    /**
     * AcFun's image CDN hotlink-blocks requests without an acfun.cn
     * Referer (and a browser UA), which left every AcFun thumbnail blank.
     * Covers acfun hosts and its image CDNs (aixifan, Kuaishou kwimgs).
     */
    @Override
    public java.util.Map<String, String> getImageRequestHeaders(final String imageUrl) {
        if (imageUrl == null) {
            return null;
        }
        final String host;
        try {
            host = new java.net.URI(imageUrl).getHost();
        } catch (final Exception e) {
            return null;
        }
        if (host == null) {
            return null;
        }
        final String lower = host.toLowerCase(java.util.Locale.ROOT);
        if (lower.equals("acfun.cn") || lower.endsWith(".acfun.cn")
                || lower.equals("acfun.tv") || lower.endsWith(".acfun.tv")
                || lower.endsWith(".aixifan.com") || lower.equals("aixifan.com")
                || lower.endsWith(".kwimgs.com") || lower.equals("kwimgs.com")) {
            final java.util.Map<String, String> headers = new java.util.LinkedHashMap<>();
            headers.put("Referer", "https://www.acfun.cn/");
            headers.put("User-Agent",
                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                            + "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36");
            return headers;
        }
        return null;
    }

    @Override
    public LinkHandlerFactory getStreamLHFactory() {
        return new AcFunStreamLinkHandlerFactory();
    }

    @Override
    public SearchQueryHandlerFactory getSearchQHFactory() {
        return new AcFunSearchQueryHandlerFactory();
    }

    @Override
    public SearchExtractor getSearchExtractor(final SearchQueryHandler queryHandler) {
        return new AcFunSearchExtractor(this, queryHandler);
    }

    @Override
    public KioskList getKioskList() throws ExtractionException {
        final KioskList kioskList = new KioskList(this);
        final AcFunFeedLinkHandlerFactory handler = new AcFunFeedLinkHandlerFactory();
        try {
            kioskList.addKioskEntry(
                    (service, url, id) -> new AcFunFeedExtractor(
                            this, handler.fromUrl(url), id),
                    handler, AcFunFeedLinkHandlerFactory.RANKING);
            kioskList.setDefaultKiosk(AcFunFeedLinkHandlerFactory.RANKING);
        } catch (final Exception e) {
            throw new ExtractionException("Could not set up AcFun feed", e);
        }
        return kioskList;
    }

    @Override
    public StreamExtractor getStreamExtractor(final LinkHandler linkHandler)
            throws ExtractionException {
        return new AcFunStreamExtractor(this, linkHandler);
    }
}
