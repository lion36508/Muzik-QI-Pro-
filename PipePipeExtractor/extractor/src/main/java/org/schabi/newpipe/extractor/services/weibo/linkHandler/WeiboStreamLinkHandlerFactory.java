package org.schabi.newpipe.extractor.services.weibo.linkHandler;

import org.schabi.newpipe.extractor.exceptions.ParsingException;
import org.schabi.newpipe.extractor.linkhandler.LinkHandler;
import org.schabi.newpipe.extractor.linkhandler.LinkHandlerFactory;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Weibo public post links: weibo.com/&lt;uid&gt;/&lt;bid&gt;, m.weibo.cn/status/&lt;id&gt;,
 * m.weibo.cn/detail/&lt;id&gt;, weibo.com/detail/&lt;id&gt;, video.weibo.com/show?fid=...
 */
public class WeiboStreamLinkHandlerFactory extends LinkHandlerFactory {
    private static final Pattern[] PATTERNS = {
            Pattern.compile("(?:m\\.)?weibo\\.cn/(?:status|detail)/(\\d+)"),
            Pattern.compile("weibo\\.com/detail/(\\d+)"),
            Pattern.compile("video\\.weibo\\.com/show\\?fid=([0-9:]+)"),
            Pattern.compile("weibo\\.com/\\d+/([A-Za-z0-9]+)"),
    };

    @Override
    public String getId(final String url) throws ParsingException {
        for (final Pattern pattern : PATTERNS) {
            final Matcher m = pattern.matcher(url);
            if (m.find()) {
                return m.group(1);
            }
        }
        throw new ParsingException("Not a Weibo post link: " + url);
    }

    @Override
    public String getUrl(final String id) {
        return "https://m.weibo.cn/status/" + id;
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
