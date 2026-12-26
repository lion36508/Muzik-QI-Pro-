package org.schabi.newpipe.extractor.services.weibo;

import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.linkhandler.LinkHandler;
import org.schabi.newpipe.extractor.linkhandler.LinkHandlerFactory;
import org.schabi.newpipe.extractor.services.linkonly.LinkOnlyService;
import org.schabi.newpipe.extractor.services.weibo.extractors.WeiboStreamExtractor;
import org.schabi.newpipe.extractor.services.weibo.linkHandler.WeiboStreamLinkHandlerFactory;
import org.schabi.newpipe.extractor.stream.StreamExtractor;

/** Link-only: paste a Weibo post link to play/download its video. */
public class WeiboService extends LinkOnlyService {
    public WeiboService(final int id) {
        super(id, "Weibo");
    }

    @Override
    public String getBaseUrl() {
        return "https://weibo.com";
    }

    @Override
    public java.util.Map<String, String> getImageRequestHeaders(final String imageUrl) {
        if (imageUrl != null && (imageUrl.contains("sinaimg.cn")
                || imageUrl.contains("weibocdn.com"))) {
            return java.util.Collections.singletonMap("Referer", "https://weibo.com/");
        }
        return null;
    }

    @Override
    public LinkHandlerFactory getStreamLHFactory() {
        return new WeiboStreamLinkHandlerFactory();
    }

    @Override
    public StreamExtractor getStreamExtractor(final LinkHandler linkHandler)
            throws ExtractionException {
        return new WeiboStreamExtractor(this, linkHandler);
    }
}
