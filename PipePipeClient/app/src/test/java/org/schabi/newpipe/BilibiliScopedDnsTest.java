package org.schabi.newpipe;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import okhttp3.Dns;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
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
    public void routesOnlyBilibiliLookupsThroughDohResolver() throws Exception {
        final List<String> originalLookups = new ArrayList<>();
        final List<String> dohLookups = new ArrayList<>();
        final Dns originalDns = hostname -> {
            originalLookups.add(hostname);
            return Collections.singletonList(InetAddress.getLoopbackAddress());
        };
        final Dns dohDns = hostname -> {
            dohLookups.add(hostname);
            return Collections.singletonList(InetAddress.getLoopbackAddress());
        };

        final BilibiliScopedDns scopedDns = new BilibiliScopedDns(originalDns, dohDns);

        scopedDns.lookup("api.bilibili.com");
        scopedDns.lookup("i2.hdslb.com");
        scopedDns.lookup("youtube.com");
        scopedDns.lookup("googlevideo.com");

        assertEquals(List.of("api.bilibili.com", "i2.hdslb.com"), dohLookups);
        assertEquals(List.of("youtube.com", "googlevideo.com"), originalLookups);
    }

    @Test
    public void normalizesCaseAndTrailingDot() {
        assertTrue(BilibiliScopedDns.isBilibiliHost("API.BILIBILI.COM."));
    }
}
