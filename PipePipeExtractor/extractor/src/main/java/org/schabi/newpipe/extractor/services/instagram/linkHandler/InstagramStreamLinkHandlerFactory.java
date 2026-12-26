package org.schabi.newpipe.extractor.services.instagram.linkHandler;

import org.schabi.newpipe.extractor.exceptions.ParsingException;
import org.schabi.newpipe.extractor.linkhandler.LinkHandler;
import org.schabi.newpipe.extractor.linkhandler.LinkHandlerFactory;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Instagram public video/reel links only; no feed or profile browsing. */
public class InstagramStreamLinkHandlerFactory extends LinkHandlerFactory {
    private static final Pattern[] PATTERNS = {
            Pattern.compile("(?:www\\.)?instagram\\.com/(?:reel|reels|p|tv)/([A-Za-z0-9_-]+)")
    };

    @Override
    public String getId(final String url) throws ParsingException {
        if (url == null) {
            throw new ParsingException("Not a Instagram link: null");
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
        throw new ParsingException("Not a Instagram link: " + url);
    }

    @Override
    public String getUrl(final String id) throws ParsingException {
        if (id == null || id.isEmpty()) {
            throw new ParsingException("Not a Instagram id: " + id);
        }
        return "https://www.instagram.com/reel/" + id + "/";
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
