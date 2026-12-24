package org.schabi.newpipe;

import java.net.InetAddress;
import java.net.UnknownHostException;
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
        assertTrue(BilibiliScopedDns.isBilibiliHost("b23.tv"));
        assertTrue(BilibiliScopedDns.isBilibiliHost("upos-sz-mirrorcos.bilivideo.cn"));
        assertTrue(BilibiliScopedDns.isBilibiliHost("edge.mountaintoys.cn"));
        assertTrue(BilibiliScopedDns.isBilibiliHost("upos-sz-mirrorakam.akamaized.net"));
    }

    @Test
    public void doesNotRouteYoutubeOrUnrelatedLookalikeHosts() {
        assertFalse(BilibiliScopedDns.isBilibiliHost("youtube.com"));
        assertFalse(BilibiliScopedDns.isBilibiliHost("googlevideo.com"));
        assertFalse(BilibiliScopedDns.isBilibiliHost("notbilibili.com"));
        assertFalse(BilibiliScopedDns.isBilibiliHost("bilibili.com.example.org"));
        assertFalse(BilibiliScopedDns.isBilibiliHost("assets.akamaized.net"));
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
        scopedDns.lookup("b23.tv");
        scopedDns.lookup("upos-sz-mirrorcos.bilivideo.cn");
        scopedDns.lookup("edge.mountaintoys.cn");
        scopedDns.lookup("upos-sz-mirrorakam.akamaized.net");
        scopedDns.lookup("youtube.com");
        scopedDns.lookup("googlevideo.com");
        scopedDns.lookup("assets.akamaized.net");

        assertEquals(List.of(
                "api.bilibili.com",
                "i2.hdslb.com",
                "b23.tv",
                "upos-sz-mirrorcos.bilivideo.cn",
                "edge.mountaintoys.cn",
                "upos-sz-mirrorakam.akamaized.net"
        ), dohLookups);
        assertEquals(List.of(
                "youtube.com",
                "googlevideo.com",
                "assets.akamaized.net"
        ), originalLookups);
    }

    @Test
    public void fallsBackToSystemDnsWhenBilibiliDohIsUnavailable() throws Exception {
        final List<String> systemLookups = new ArrayList<>();
        final Dns systemDns = hostname -> {
            systemLookups.add(hostname);
            return Collections.singletonList(InetAddress.getLoopbackAddress());
        };
        final Dns unavailableDoh = hostname -> {
            throw new UnknownHostException("DoH endpoint is unavailable");
        };

        final BilibiliScopedDns scopedDns = new BilibiliScopedDns(systemDns, unavailableDoh);
        final List<InetAddress> result = scopedDns.lookup("api.bilibili.com");

        assertEquals(1, result.size());
        assertEquals(Collections.singletonList("api.bilibili.com"), systemLookups);
    }

    @Test
    public void reportsSystemAndDohFailureWhenBothResolversFail() throws Exception {
        final UnknownHostException dohFailure =
                new UnknownHostException("DoH endpoint is unavailable");
        final Dns unavailableDoh = hostname -> {
            throw dohFailure;
        };
        final Dns unavailableSystem = hostname -> {
            throw new UnknownHostException("System DNS is unavailable");
        };

        try {
            new BilibiliScopedDns(unavailableSystem, unavailableDoh)
                    .lookup("api.bilibili.com");
            throw new AssertionError("Expected DNS lookup to fail");
        } catch (final UnknownHostException error) {
            assertEquals("System DNS is unavailable", error.getMessage());
            assertEquals(1, error.getSuppressed().length);
            assertEquals(dohFailure, error.getSuppressed()[0]);
        }
    }

    @Test
    public void normalizesCaseAndTrailingDot() {
        assertTrue(BilibiliScopedDns.isBilibiliHost("API.BILIBILI.COM."));
    }
}
