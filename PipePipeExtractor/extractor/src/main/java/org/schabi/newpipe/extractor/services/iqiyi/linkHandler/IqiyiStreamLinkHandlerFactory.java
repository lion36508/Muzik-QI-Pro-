package org.schabi.newpipe.extractor.services.iqiyi.linkHandler;

import org.schabi.newpipe.extractor.exceptions.ParsingException;
import org.schabi.newpipe.extractor.linkhandler.LinkHandler;
import org.schabi.newpipe.extractor.linkhandler.LinkHandlerFactory;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** iQIYI public video links: iqiyi.com/v_<id>.html, /a_<id>, iq.com/play/<id>. */
public class IqiyiStreamLinkHandlerFactory extends LinkHandlerFactory {
    private static final Pattern[] PATTERNS = {
            Pattern.compile("(?:www\\.|m\\.)?iqiyi\\.com/(?:v_|a_|w_)([A-Za-z0-9]+)"),
            Pattern.compile("(?:www\\.)?iq\\.com/(?:play|album)/([A-Za-z0-9_-]+)")
    };

    @Override
    public String getId(final String url) throws ParsingException {
        if (url == null) {
            throw new ParsingException("Not a iQIYI link: null");
        }
        for (final Pattern pattern : PATTERNS) {
            final Matcher m = pattern.matcher(url);
            if (m.find()) {
                return m.group(1);
            }
        }
        throw new ParsingException("Not a iQIYI link: " + url);
    }

    @Override
    public String getUrl(final String id) throws ParsingException {
        if (id == null || id.isEmpty()) {
            throw new ParsingException("Not a iQIYI id: " + id);
        }
        return "https://www.iqiyi.com/v_" + id + ".html";
    }

    @Override
    public boolean onAcceptUrl(final String url) {
        if (url == null) {
            return false;
        }
        for (final Pattern pattern : PATTERNS) {
            if (pattern.matcher(url).find()) {
                return true;
            }
        }
        return false;
    }

    @Override
    public LinkHandler fromUrl(final String url) throws ParsingException {
        if (!acceptUrl(url)) {
            throw new ParsingException("URL not accepted: " + url);
        }
        // Keep the original url: share parameters may be needed for the
        // public page to serve the same content.
        return new LinkHandler(url, url, getId(url));
    }
}
