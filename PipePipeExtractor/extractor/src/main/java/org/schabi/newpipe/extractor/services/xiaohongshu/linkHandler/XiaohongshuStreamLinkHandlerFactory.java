package org.schabi.newpipe.extractor.services.xiaohongshu.linkHandler;

import org.schabi.newpipe.extractor.exceptions.ParsingException;
import org.schabi.newpipe.extractor.linkhandler.LinkHandler;
import org.schabi.newpipe.extractor.linkhandler.LinkHandlerFactory;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Xiaohongshu public note links:
 * xiaohongshu.com/explore/&lt;id&gt;, /discovery/item/&lt;id&gt; (share links carry
 * ?xsec_token=... which must be preserved), and xhslink.com short links.
 */
public class XiaohongshuStreamLinkHandlerFactory extends LinkHandlerFactory {
    private static final Pattern NOTE = Pattern.compile(
            "(?:www\\.)?xiaohongshu\\.com/(?:explore|discovery/item)/([0-9a-fA-F]{16,32})");
    private static final Pattern SHORT = Pattern.compile(
            "xhslink\\.com/([A-Za-z0-9]+)");

    @Override
    public String getId(final String url) throws ParsingException {
        Matcher m = NOTE.matcher(url);
        if (m.find()) {
            return m.group(1);
        }
        m = SHORT.matcher(url);
        if (m.find()) {
            return m.group(1);
        }
        throw new ParsingException("Not a Xiaohongshu note link: " + url);
    }

    @Override
    public String getUrl(final String id) {
        return "https://www.xiaohongshu.com/explore/" + id;
    }

    @Override
    public boolean onAcceptUrl(final String url) {
        return url != null && (NOTE.matcher(url).find() || SHORT.matcher(url).find());
    }

    @Override
    public LinkHandler fromUrl(final String url) throws ParsingException {
        if (!acceptUrl(url)) {
            throw new ParsingException("URL not accepted: " + url);
        }
        // Keep the original url (with xsec_token) as canonical: without the
        // token Xiaohongshu usually serves a login wall instead of the note.
        return new LinkHandler(url, url, getId(url));
    }
}
