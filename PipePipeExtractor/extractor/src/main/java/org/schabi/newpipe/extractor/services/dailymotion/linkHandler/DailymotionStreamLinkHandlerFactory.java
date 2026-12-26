package org.schabi.newpipe.extractor.services.dailymotion.linkHandler;

import org.schabi.newpipe.extractor.exceptions.ParsingException;
import org.schabi.newpipe.extractor.linkhandler.LinkHandlerFactory;
import org.schabi.newpipe.extractor.services.dailymotion.DailymotionApi;

public class DailymotionStreamLinkHandlerFactory extends LinkHandlerFactory {
    @Override
    public String getUrl(final String id) throws ParsingException {
        if (id == null || id.isEmpty()) {
            throw new ParsingException("Not a Dailymotion video id: " + id);
        }
        return DailymotionApi.watchUrl(id);
    }

    @Override
    public String getId(final String url) throws ParsingException {
        final String id = DailymotionApi.idFromUrl(url);
        if (id == null) {
            throw new ParsingException("Not a Dailymotion video url: " + url);
        }
        return id;
    }

    @Override
    public boolean onAcceptUrl(final String url) throws ParsingException {
        return DailymotionApi.acceptsUrl(url);
    }
}
