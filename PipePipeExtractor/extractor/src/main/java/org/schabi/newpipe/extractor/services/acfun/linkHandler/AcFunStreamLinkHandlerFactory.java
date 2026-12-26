package org.schabi.newpipe.extractor.services.acfun.linkHandler;

import org.schabi.newpipe.extractor.exceptions.ParsingException;
import org.schabi.newpipe.extractor.linkhandler.LinkHandlerFactory;
import org.schabi.newpipe.extractor.services.acfun.AcFunApi;

public class AcFunStreamLinkHandlerFactory extends LinkHandlerFactory {
    @Override
    public String getUrl(final String id) throws ParsingException {
        if (id == null || id.isEmpty()) {
            throw new ParsingException("Not an AcFun video id: " + id);
        }
        return AcFunApi.watchUrl(id);
    }

    @Override
    public String getId(final String url) throws ParsingException {
        final String id = AcFunApi.idFromUrl(url);
        if (id == null) {
            throw new ParsingException("Not an AcFun video url: " + url);
        }
        return id;
    }

    @Override
    public boolean onAcceptUrl(final String url) throws ParsingException {
        return AcFunApi.acceptsUrl(url);
    }
}
