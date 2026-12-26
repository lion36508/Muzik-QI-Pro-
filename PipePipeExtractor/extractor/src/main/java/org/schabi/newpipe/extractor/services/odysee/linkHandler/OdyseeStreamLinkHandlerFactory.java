package org.schabi.newpipe.extractor.services.odysee.linkHandler;

import org.schabi.newpipe.extractor.exceptions.ParsingException;
import org.schabi.newpipe.extractor.linkhandler.LinkHandlerFactory;
import org.schabi.newpipe.extractor.services.odysee.OdyseeApi;

public class OdyseeStreamLinkHandlerFactory extends LinkHandlerFactory {
    @Override
    public String getUrl(final String id) throws ParsingException {
        if (id == null || id.isEmpty()) {
            throw new ParsingException("Not an Odysee video id: " + id);
        }
        // id is the lbry:// uri; watch url is derived at extraction time.
        return OdyseeApi.BASE + "/" + id.replace("lbry://", "").replace('#', ':');
    }

    @Override
    public String getId(final String url) throws ParsingException {
        final String uri = OdyseeApi.lbryUri(url);
        if (uri == null) {
            throw new ParsingException("Not an Odysee video url: " + url);
        }
        return uri;
    }

    @Override
    public boolean onAcceptUrl(final String url) throws ParsingException {
        return OdyseeApi.acceptsUrl(url);
    }
}
