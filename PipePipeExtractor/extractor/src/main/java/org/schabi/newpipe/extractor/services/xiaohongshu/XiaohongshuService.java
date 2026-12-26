package org.schabi.newpipe.extractor.services.xiaohongshu;

import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.linkhandler.LinkHandler;
import org.schabi.newpipe.extractor.linkhandler.LinkHandlerFactory;
import org.schabi.newpipe.extractor.services.linkonly.LinkOnlyService;
import org.schabi.newpipe.extractor.services.xiaohongshu.extractors.XiaohongshuStreamExtractor;
import org.schabi.newpipe.extractor.services.xiaohongshu.linkHandler.XiaohongshuStreamLinkHandlerFactory;
import org.schabi.newpipe.extractor.stream.StreamExtractor;

/** Link-only: paste a Xiaohongshu note share link to play/download its video. */
public class XiaohongshuService extends LinkOnlyService {
    public XiaohongshuService(final int id) {
        super(id, "Xiaohongshu");
    }

    @Override
    public String getBaseUrl() {
        return "https://www.xiaohongshu.com";
    }

    @Override
    public java.util.Map<String, String> getImageRequestHeaders(final String imageUrl) {
        if (imageUrl != null && (imageUrl.contains("xhscdn.com")
                || imageUrl.contains("xiaohongshu.com"))) {
            return java.util.Collections.singletonMap(
                    "Referer", "https://www.xiaohongshu.com/");
        }
        return null;
    }

    @Override
    public LinkHandlerFactory getStreamLHFactory() {
        return new XiaohongshuStreamLinkHandlerFactory();
    }

    @Override
    public StreamExtractor getStreamExtractor(final LinkHandler linkHandler)
            throws ExtractionException {
        return new XiaohongshuStreamExtractor(this, linkHandler);
    }
}
