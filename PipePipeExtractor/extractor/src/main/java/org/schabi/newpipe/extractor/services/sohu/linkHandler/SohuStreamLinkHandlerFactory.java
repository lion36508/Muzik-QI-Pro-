package org.schabi.newpipe.extractor.services.sohu.linkHandler;

import org.schabi.newpipe.extractor.exceptions.ParsingException;
import org.schabi.newpipe.extractor.linkhandler.LinkHandler;
import org.schabi.newpipe.extractor.linkhandler.LinkHandlerFactory;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Sohu TV public video links: tv.sohu.com/v/<id>.shtml, sohu.com/a/<id>. */
public class SohuStreamLinkHandlerFactory extends LinkHandlerFactory {
    private static final Pattern[] PATTERNS = {
            Pattern.compile("(?:tv\\.|my\\.tv\\.)?sohu\\.com/v/([A-Za-z0-9_/=-]+?)(?:\\.shtml|$)"),
            Pattern.compile("(?:www\\.)?sohu\\.com/a/(\\d+)")
    };

    @Override
    public String getId(final String url) throws ParsingException {
        if (url == null) {
            throw new ParsingException("Not a Sohu TV link: null");
        }
        for (final Pattern pattern : PATTERNS) {
            final Matcher m = pattern.matcher(url);
            if (m.find()) {
                return m.group(1);
            }
        }
        throw new ParsingException("Not a Sohu TV link: " + url);
    }

    @Override
    public String getUrl(final String id) throws ParsingException {
        if (id == null || id.isEmpty()) {
            throw new ParsingException("Not a Sohu TV id: " + id);
        }
        return "https://tv.sohu.com/v/" + id;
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
