package org.schabi.newpipe.extractor.services.hub;

import com.grack.nanojson.JsonArray;
import com.grack.nanojson.JsonObject;
import com.grack.nanojson.JsonParser;
import com.grack.nanojson.JsonParserException;

import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.downloader.Response;
import org.schabi.newpipe.extractor.exceptions.ExtractionException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.annotation.Nullable;

/** Small JSON-over-HTTP helper for hub sources. No browser, no login. */
public final class HubJson {
    /** Hard pagination cap: a misbehaving/repeating upstream must not loop forever. */
    public static final int MAX_PAGE = 50;

    private HubJson() {
    }

    /** Clamp a 1-based page number into [1, {@link #MAX_PAGE}]. */
    public static int clampPage(final int page) {
        return Math.max(1, Math.min(MAX_PAGE, page));
    }

    public static Map<String, List<String>> jsonHeaders() {
        final Map<String, List<String>> headers = new LinkedHashMap<>();
        headers.put("Accept", Collections.singletonList("application/json"));
        return headers;
    }

    public static JsonObject get(final Downloader downloader, final String source,
                                 final String url)
            throws IOException, ExtractionException {
        requireRequest(downloader, source, url);
        return parse(source, downloader.get(url, jsonHeaders()));
    }

    public static JsonObject get(final Downloader downloader, final String source,
                                 final String url,
                                 final Map<String, List<String>> headers)
            throws IOException, ExtractionException {
        requireRequest(downloader, source, url);
        final Map<String, List<String>> merged = jsonHeaders();
        if (headers != null) {
            merged.putAll(headers);
        }
        return parse(source, downloader.get(url, merged));
    }

    public static JsonObject post(final Downloader downloader, final String source,
                                  final String url, final String jsonBody)
            throws IOException, ExtractionException {
        requireRequest(downloader, source, url);
        final Map<String, List<String>> headers = jsonHeaders();
        headers.put("Content-Type", Collections.singletonList("application/json"));
        return parse(source, downloader.post(url, headers,
                (jsonBody == null ? "{}" : jsonBody)
                        .getBytes(StandardCharsets.UTF_8)));
    }

    private static void requireRequest(final Downloader downloader,
                                       final String source, final String url)
            throws ExtractionException {
        if (downloader == null || url == null || url.isEmpty()) {
            throw new ExtractionException(name(source) + " request could not be made.");
        }
    }

    private static String name(@Nullable final String source) {
        return source == null || source.isEmpty() ? "Source" : source;
    }

    /**
     * Detects Cloudflare bot/challenge responses from headers or bounded HTML markers.
     * Used strictly to surface an honest error (zero-browser app cannot solve challenges).
     */
    public static boolean isCloudflareChallenge(@Nullable final Response response) {
        if (response == null) {
            return false;
        }
        final String mitigated = response.getHeader("cf-mitigated");
        if (mitigated != null && mitigated.toLowerCase(java.util.Locale.ROOT)
                .contains("challenge")) {
            return true;
        }
        final int code = response.responseCode();
        if (code != 403 && code != 503 && code != 429 && code != 200) {
            return false;
        }
        final String body = response.responseBody();
        if (body == null || body.isEmpty()) {
            return false;
        }
        final String prefix = body.length() > 8192 ? body.substring(0, 8192) : body;
        final String lower = prefix.toLowerCase(java.util.Locale.ROOT);
        final String server = response.getHeader("server");
        final boolean isCloudflare = (server != null
                && server.toLowerCase(java.util.Locale.ROOT).contains("cloudflare"))
                || response.getHeader("cf-ray") != null
                || lower.contains("cloudflare");
        return isCloudflare && (lower.contains("just a moment")
                || lower.contains("/cdn-cgi/challenge-platform/")
                || lower.contains("cf-browser-verification")
                || lower.contains("attention required!")
                || lower.contains("verify you are human"));
    }

    private static JsonObject parse(final String source, final Response response)
            throws ExtractionException {
        if (response == null) {
            throw new ExtractionException(name(source) + " returned no response.");
        }
        final String label = name(source);
        if (isCloudflareChallenge(response)) {
            throw new ExtractionException(label
                    + " requested a Cloudflare verification check that QPlay's browser-free"
                    + " app cannot solve. Try again later or switch networks.");
        }
        final int code = response.responseCode();
        if (code == 429) {
            throw new ExtractionException(label
                    + " is rate-limiting requests right now. Please wait and try again.");
        }
        if (code == 403 || code == 401) {
            throw new ExtractionException(label
                    + " refused this public request (HTTP " + code
                    + "). The video may be private, geo-blocked, or need sign-in there.");
        }
        if (code == 404 || code == 410) {
            throw new ExtractionException(label
                    + " could not find this content (HTTP " + code
                    + "). It may be deleted or private.");
        }
        if (code < 200 || code >= 300) {
            throw new ExtractionException(label + " request failed (HTTP " + code + ").");
        }
        final String body = response.responseBody();
        if (body == null || body.trim().isEmpty()) {
            throw new ExtractionException(label + " returned an empty response.");
        }
        final String trimmed = body.trim();
        if (trimmed.startsWith("<")) {
            throw new ExtractionException(label
                    + " returned a web page instead of video data (it may require verification"
                    + " or sign-in).");
        }
        final JsonObject json;
        try {
            json = JsonParser.object().from(body);
        } catch (final JsonParserException e) {
            throw new ExtractionException(label + " returned data QPlay could not read.", e);
        } catch (final RuntimeException e) {
            // A top-level array/scalar or malformed body is a parse failure,
            // never an unchecked crash escaping the extractor.
            throw new ExtractionException(label + " returned data QPlay could not read.", e);
        }
        if (json == null) {
            throw new ExtractionException(label + " returned an empty response.");
        }
        return json;
    }

    /*
     * Type-safe accessors. Upstream JSON field types drift (a boolean arrives
     * as 0/1, ksPlayJson as object or string, a count as a string); nanojson's
     * typed getters may throw on a mismatch, so never call them on hub data.
     * These read the raw value and check its type instead.
     */

    @Nullable
    public static JsonObject obj(@Nullable final JsonObject json,
                                 @Nullable final String key) {
        if (json == null || key == null) {
            return null;
        }
        final Object value = json.get(key);
        return value instanceof JsonObject ? (JsonObject) value : null;
    }

    @Nullable
    public static JsonArray arr(@Nullable final JsonObject json,
                                @Nullable final String key) {
        if (json == null || key == null) {
            return null;
        }
        final Object value = json.get(key);
        return value instanceof JsonArray ? (JsonArray) value : null;
    }

    @Nullable
    public static JsonObject objAt(@Nullable final JsonArray array, final int index) {
        if (array == null || index < 0 || index >= array.size()) {
            return null;
        }
        final Object value = array.get(index);
        return value instanceof JsonObject ? (JsonObject) value : null;
    }

    @Nullable
    public static String strAt(@Nullable final JsonArray array, final int index) {
        if (array == null || index < 0 || index >= array.size()) {
            return null;
        }
        final Object value = array.get(index);
        if (value instanceof String) {
            final String text = (String) value;
            return text.isEmpty() ? null : text;
        }
        return value instanceof Number || value instanceof Boolean
                ? String.valueOf(value) : null;
    }

    public static boolean bool(@Nullable final JsonObject json,
                               @Nullable final String key) {
        if (json == null || key == null) {
            return false;
        }
        final Object value = json.get(key);
        if (value instanceof Boolean) {
            return (Boolean) value;
        }
        if (value instanceof Number) {
            return ((Number) value).longValue() != 0;
        }
        return value instanceof String
                && ("true".equalsIgnoreCase(((String) value).trim())
                || "1".equals(((String) value).trim()));
    }

    @Nullable
    public static String str(@Nullable final JsonObject json,
                             @Nullable final String key) {
        if (json == null || key == null) {
            return null;
        }
        final Object value = json.get(key);
        if (value instanceof String) {
            final String text = (String) value;
            return text.isEmpty() ? null : text;
        }
        // Ids/counts sometimes arrive as numbers; objects/arrays are not text.
        return value instanceof Number || value instanceof Boolean
                ? String.valueOf(value) : null;
    }

    public static long lng(@Nullable final JsonObject json,
                           @Nullable final String key, final long fallback) {
        if (json == null || key == null) {
            return fallback;
        }
        final Object value = json.get(key);
        if (value instanceof Number) {
            return ((Number) value).longValue();
        }
        if (value instanceof Boolean) {
            return (Boolean) value ? 1 : 0;
        }
        if (value instanceof String) {
            final String text = ((String) value).trim();
            try {
                return Long.parseLong(text);
            } catch (final NumberFormatException notLong) {
                try {
                    return (long) Double.parseDouble(text);
                } catch (final NumberFormatException notNumber) {
                    return fallback;
                }
            }
        }
        return fallback;
    }
}
