package org.schabi.newpipe.extractor.services.linkonly;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.annotation.Nullable;

/**
 * Tiny helpers for link-only services (Xiaohongshu, Weibo): parse what a public
 * share page already contains. No login, no cookies, no Python/yt-dlp embed,
 * no extra network calls - callers fetch the page once and parse it here.
 */
public final class PublicPage {
    private PublicPage() {
    }

    public static Map<String, List<String>> headers(final String referer) {
        final Map<String, List<String>> headers = new HashMap<>();
        headers.put("User-Agent", Collections.singletonList(
                "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 "
                        + "(KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"));
        headers.put("Accept-Language", Collections.singletonList("zh-CN,zh;q=0.9,en;q=0.8"));
        headers.put("Referer", Collections.singletonList(referer));
        return headers;
    }

    /** Undo JSON/HTML escaping found in embedded page state. */
    public static String unescape(final String text) {
        if (text == null) {
            return "";
        }
        return text.replace("\\u002F", "/").replace("\\u002f", "/")
                .replace("\\/", "/").replace("\\u0026", "&")
                .replace("&amp;", "&").replace("&quot;", "\"")
                .replace("&#39;", "'").replace("&lt;", "<").replace("&gt;", ">");
    }

    @Nullable
    public static String meta(final String html, final String property) {
        final Pattern p = Pattern.compile(
                "<meta[^>]+(?:property|name)=\"" + Pattern.quote(property)
                        + "\"[^>]+content=\"([^\"]*)\"|<meta[^>]+content=\"([^\"]*)\""
                        + "[^>]+(?:property|name)=\"" + Pattern.quote(property) + "\"",
                Pattern.CASE_INSENSITIVE);
        final Matcher m = p.matcher(html);
        if (m.find()) {
            final String value = m.group(1) != null ? m.group(1) : m.group(2);
            return value == null || value.isEmpty() ? null : unescape(value);
        }
        return null;
    }

    /** First JSON string value for any of the given keys, in order. */
    @Nullable
    public static String jsonString(final String body, final String... keys) {
        for (final String key : keys) {
            final Matcher m = Pattern.compile(
                    "\"" + Pattern.quote(key) + "\"\\s*:\\s*\"([^\"]+)\"").matcher(body);
            if (m.find()) {
                final String value = unescape(m.group(1));
                if (!value.isEmpty()) {
                    return value;
                }
            }
        }
        return null;
    }

    /** All distinct .mp4 urls in the page, preferred-host ones first. */
    public static List<String> mp4Urls(final String body, final String preferredHostPart) {
        final List<String> preferred = new ArrayList<>();
        final List<String> rest = new ArrayList<>();
        final Matcher m = Pattern.compile("https?://[^\"'\\\\\\s<>]+?\\.mp4[^\"'\\\\\\s<>]*")
                .matcher(unescape(body));
        while (m.find()) {
            final String url = m.group();
            if (preferred.contains(url) || rest.contains(url)) {
                continue;
            }
            if (preferredHostPart != null && url.contains(preferredHostPart)) {
                preferred.add(url);
            } else {
                rest.add(url);
            }
        }
        preferred.addAll(rest);
        return preferred;
    }
}
