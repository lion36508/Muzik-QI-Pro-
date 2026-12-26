package org.schabi.newpipe.extractor.services.douyu.linkHandler;

import org.schabi.newpipe.extractor.exceptions.ParsingException;
import org.schabi.newpipe.extractor.linkhandler.LinkHandler;
import org.schabi.newpipe.extractor.linkhandler.LinkHandlerFactory;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Douyu public live room links: douyu.com/<roomId>, m.douyu.com/<roomId>. */
public class DouyuStreamLinkHandlerFactory extends LinkHandlerFactory {
    private static final Pattern[] PATTERNS = {
            Pattern.compile("(?:www\\.|m\\.)?douyu\\.com/(?:topic/)?(\\d+)")
    };

    @Override
    public String getId(final String url) throws ParsingException {
        if (url == null) {
            throw new ParsingException("Not a Douyu link: null");
        }
        for (final Pattern pattern : PATTERNS) {
            final Matcher m = pattern.matcher(url);
            if (m.find()) {
                return m.group(1);
            }
        }
        throw new ParsingException("Not a Douyu link: " + url);
    }

    @Override
    public String getUrl(final String id) throws ParsingException {
        if (id == null || id.isEmpty()) {
            throw new ParsingException("Not a Douyu id: " + id);
        }
        return "https://www.douyu.com/" + id;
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
