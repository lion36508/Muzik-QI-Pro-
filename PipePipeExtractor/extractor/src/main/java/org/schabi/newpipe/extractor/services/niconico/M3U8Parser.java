package org.schabi.newpipe.extractor.services.niconico;

import java.net.URI;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class M3U8Parser {

    public static Map<String, List<String>> parseMasterM3U8(String masterContent, String cookies, long length) {
        return parseMasterM3U8(masterContent, cookies, length, null);
    }

    /**
     * @param baseUrl url the master playlist was fetched from; relative
     *                variant/audio references are resolved against it.
     *                Without it, relative references are skipped (they
     *                cannot be played as-is) instead of being offered
     *                as broken streams.
     */
    public static Map<String, List<String>> parseMasterM3U8(String masterContent, String cookies,
                                                            long length, String baseUrl) {
        if (masterContent == null || masterContent.isEmpty()) {
            return new HashMap<>();
        }
        cookies = URLEncoder.encode(cookies == null ? "" : cookies);
        Map<String, List<String>> parsedContent = new HashMap<>();

        // Pattern to match audio playlist
        Pattern audioPattern = Pattern.compile("#EXT-X-MEDIA:TYPE=AUDIO.*?URI=\"(.*?)\"");
        // Variant references: absolute, protocol-relative, root-relative or
        // plain relative .m3u8 tokens (query string kept). Newlines may be
        // stripped before parsing, so this scans tokens, not lines.
        Pattern videoPattern = Pattern.compile(
                "(?:https?://|//|/|\\./|\\.\\./)?[A-Za-z0-9_./~%+:-]+\\.m3u8(?:\\?[^\\s\"#]*)?");

        Matcher audioMatcher = audioPattern.matcher(masterContent);
        final Set<String> audioUrls = new HashSet<>();
        // Find and add audio playlists
        while (audioMatcher.find()) {
            String audioUrl = resolve(audioMatcher.group(1), baseUrl);
            if (audioUrl == null || !audioUrls.add(audioUrl)) {
                continue;
            }
            parsedContent.computeIfAbsent("audio", k -> new ArrayList<>()).add(audioUrl + "#cookie=" + cookies + "&length=" + length);
        }

        Matcher videoMatcher = videoPattern.matcher(masterContent);
        final Set<String> seenVideoUrls = new HashSet<>();
        // add all the videos to the list; the audio playlist URI also matches
        // the video pattern, so exclude it or it is offered as a video stream
        while (videoMatcher.find()) {
            String videoUrl = resolve(videoMatcher.group(), baseUrl);
            if (videoUrl == null || audioUrls.contains(videoUrl)
                    || !seenVideoUrls.add(videoUrl)) {
                continue;
            }
            // The master playlist itself is not a variant.
            if (baseUrl != null && stripQuery(videoUrl).equals(stripQuery(baseUrl))) {
                continue;
            }
            parsedContent.computeIfAbsent("video", k -> new ArrayList<>()).add(videoUrl + "#cookie=" + cookies + "&length=" + length);
        }
        return parsedContent;
    }

    private static String stripQuery(String url) {
        int q = url.indexOf('?');
        return q >= 0 ? url.substring(0, q) : url;
    }

    /** Absolute http(s) urls pass through; others resolve against base. */
    private static String resolve(String reference, String baseUrl) {
        if (reference == null || reference.isEmpty()) {
            return null;
        }
        if (reference.startsWith("http://") || reference.startsWith("https://")) {
            return reference;
        }
        if (baseUrl == null || baseUrl.isEmpty()) {
            return null;
        }
        try {
            URI base = new URI(baseUrl);
            if (reference.startsWith("//")) {
                String scheme = base.getScheme() == null ? "https" : base.getScheme();
                return scheme + ":" + reference;
            }
            return base.resolve(reference).toString();
        } catch (Exception e) {
            return null;
        }
    }
}
