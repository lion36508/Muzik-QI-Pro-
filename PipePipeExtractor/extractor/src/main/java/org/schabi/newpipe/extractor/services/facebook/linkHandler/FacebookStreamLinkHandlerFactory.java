package org.schabi.newpipe.extractor.services.facebook.linkHandler;

import org.schabi.newpipe.extractor.exceptions.ParsingException;
import org.schabi.newpipe.extractor.linkhandler.LinkHandler;
import org.schabi.newpipe.extractor.linkhandler.LinkHandlerFactory;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Facebook public video/reel links only; no feed or profile browsing. */
public class FacebookStreamLinkHandlerFactory extends LinkHandlerFactory {
    private static final Pattern[] PATTERNS = {
            Pattern.compile("(?:www\\.|m\\.|web\\.)?facebook\\.com/(?:reel/(\\d+)|watch/?\\?v=(\\d+)|[^/]+/videos/(\\d+))"),
            Pattern.compile("fb\\.watch/([A-Za-z0-9_-]+)")
    };

    @Override
    public String getId(final String url) throws ParsingException {
        if (url == null) {
            throw new ParsingException("Not a Facebook link: null");
        }
        for (final Pattern pattern : PATTERNS) {
            final Matcher m = pattern.matcher(url);
            if (m.find()) {
                for (int group = 1; group <= m.groupCount(); group++) {
                    if (m.group(group) != null) {
                        return m.group(group);
                    }
                }
            }
        }
        throw new ParsingException("Not a Facebook link: " + url);
    }

    @Override
    public String getUrl(final String id) throws ParsingException {
        if (id == null || id.isEmpty()) {
            throw new ParsingException("Not a Facebook id: " + id);
        }
        return "https://www.facebook.com/watch/?v=" + id;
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
        return new LinkHandler(url, url, getId(url));
    }
}
