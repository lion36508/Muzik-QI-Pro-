package org.schabi.newpipe;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class BilibiliScopedDnsTest {
    @Test
    public void routesBilibiliServiceAndApiHosts() {
        assertTrue(BilibiliScopedDns.isBilibiliHost("bilibili.com"));
        assertTrue(BilibiliScopedDns.isBilibiliHost("api.bilibili.com"));
        assertTrue(BilibiliScopedDns.isBilibiliHost("api.live.bilibili.com"));
        assertTrue(BilibiliScopedDns.isBilibiliHost("app.bilibili.com"));
        assertTrue(BilibiliScopedDns.isBilibiliHost("s.search.bilibili.com"));
    }

    @Test
    public void routesBilibiliMediaDomains() {
        assertTrue(BilibiliScopedDns.isBilibiliHost("i2.hdslb.com"));
        assertTrue(BilibiliScopedDns.isBilibiliHost("upos-sz-mirrorcos.bilivideo.com"));
        assertTrue(BilibiliScopedDns.isBilibiliHost("api.biliapi.net"));
    }

    @Test
    public void doesNotRouteYoutubeOrUnrelatedLookalikeHosts() {
        assertFalse(BilibiliScopedDns.isBilibiliHost("youtube.com"));
        assertFalse(BilibiliScopedDns.isBilibiliHost("googlevideo.com"));
        assertFalse(BilibiliScopedDns.isBilibiliHost("notbilibili.com"));
        assertFalse(BilibiliScopedDns.isBilibiliHost("bilibili.com.example.org"));
    }

    @Test
    public void normalizesCaseAndTrailingDot() {
        assertTrue(BilibiliScopedDns.isBilibiliHost("API.BILIBILI.COM."));
    }
}
