package org.schabi.newpipe.extractor.services.rumble.linkHandler;

import org.schabi.newpipe.extractor.exceptions.ParsingException;
import org.schabi.newpipe.extractor.linkhandler.LinkHandlerFactory;
import org.schabi.newpipe.extractor.services.rumble.RumbleApi;

public class RumbleStreamLinkHandlerFactory extends LinkHandlerFactory {
    @Override
    public String getUrl(final String id) throws ParsingException {
        if (id == null || id.isEmpty()) {
            throw new ParsingException("Not a Rumble video id: " + id);
        }
        return RumbleApi.watchUrl(id);
    }

    @Override
    public String getId(final String url) throws ParsingException {
        final String id = RumbleApi.idFromUrl(url);
        if (id == null) {
            throw new ParsingException("Not a Rumble video url: " + url);
        }
        return id;
    }

    @Override
    public boolean onAcceptUrl(final String url) throws ParsingException {
        return RumbleApi.acceptsUrl(url);
    }
}
