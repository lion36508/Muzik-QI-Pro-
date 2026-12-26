package org.schabi.newpipe.extractor.services.vimeo.linkHandler;

import org.schabi.newpipe.extractor.exceptions.ParsingException;
import org.schabi.newpipe.extractor.linkhandler.LinkHandlerFactory;
import org.schabi.newpipe.extractor.services.vimeo.VimeoApi;

public class VimeoStreamLinkHandlerFactory extends LinkHandlerFactory {
    @Override
    public String getUrl(final String id) throws ParsingException {
        if (id == null || id.isEmpty()) {
            throw new ParsingException("Not a Vimeo video id: " + id);
        }
        return VimeoApi.watchUrl(id);
    }

    @Override
    public String getId(final String url) throws ParsingException {
        final String id = VimeoApi.idFromUrl(url);
        if (id == null) {
            throw new ParsingException("Not a Vimeo video url: " + url);
        }
        return id;
    }

    @Override
    public boolean onAcceptUrl(final String url) throws ParsingException {
        return VimeoApi.acceptsUrl(url);
    }
}
