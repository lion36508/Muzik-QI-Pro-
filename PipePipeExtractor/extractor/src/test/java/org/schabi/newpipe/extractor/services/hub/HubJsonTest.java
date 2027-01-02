package org.schabi.newpipe.extractor.services.hub;

import org.junit.jupiter.api.Test;
import org.schabi.newpipe.extractor.downloader.Response;
import org.schabi.newpipe.extractor.services.linkonly.PublicPage;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HubJsonTest {

    private static Response response(final int code,
                                     final Map<String, List<String>> headers,
                                     final String body) {
        return new Response(code, "status", headers, body,
                body == null ? new byte[0] : body.getBytes(),
                "https://example.test/page");
    }

    @Test
    void detectsCloudflareChallengeByHeader() {
        final Map<String, List<String>> headers = new HashMap<>();
        headers.put("cf-mitigated", Collections.singletonList("challenge"));
        assertTrue(HubJson.isCloudflareChallenge(response(403, headers, "forbidden")));
    }

    @Test
    void detectsCloudflareChallengeByServerAndHtmlMarker() {
        final Map<String, List<String>> headers = new HashMap<>();
        headers.put("Server", Collections.singletonList("cloudflare"));
        final String html = "<html><head><title>Just a moment...</title></head>"
                + "<body>/cdn-cgi/challenge-platform/</body></html>";
        assertTrue(HubJson.isCloudflareChallenge(response(503, headers, html)));
    }

    @Test
    void ignoresOrdinaryErrorsAndValidJson() {
        final Map<String, List<String>> headers = new HashMap<>();
        headers.put("Server", Collections.singletonList("nginx"));
        assertFalse(HubJson.isCloudflareChallenge(response(403, headers, "private video")));
        assertFalse(HubJson.isCloudflareChallenge(response(200, headers, "{\"ok\":true}")));
    }

    @Test
    void publicPageMetaSupportsSingleAndDoubleQuotes() {
        final String singleQuoted = "<meta property='og:video' content='https://cdn.example/v.mp4'>";
        final String doubleQuoted = "<meta content=\"My Title\" property=\"og:title\">";
        assertEquals("https://cdn.example/v.mp4", PublicPage.meta(singleQuoted, "og:video"));
        assertEquals("My Title", PublicPage.meta(doubleQuoted, "og:title"));
    }
}
