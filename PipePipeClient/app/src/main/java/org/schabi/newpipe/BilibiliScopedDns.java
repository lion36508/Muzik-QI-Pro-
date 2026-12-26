package org.schabi.newpipe;

import androidx.annotation.NonNull;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.List;
import java.util.Locale;

import okhttp3.Dns;

/**
 * Domain-scoped resolver for Bilibili service, API, and media hosts.
 *
 * <p>The upstream OkHttp resolver remains authoritative for YouTube and all non-Bilibili
 * requests. Host matching is suffix-boundary aware, so unrelated domains cannot match.</p>
 */
final class BilibiliScopedDns implements Dns {
    private static final String[] BILIBILI_DOMAINS = {
            "bilibili.com",
            "biliapi.net",
            "b23.tv",
            "bilivideo.com",
            "bilivideo.cn",
            "hdslb.com",
            "mountaintoys.cn",
    };

    private final Dns originalDns;
    private final Dns bilibiliDoh;

    BilibiliScopedDns(final Dns originalDns, final Dns bilibiliDoh) {
        this.originalDns = originalDns;
        this.bilibiliDoh = bilibiliDoh;
    }

    @Override
    @NonNull
    public List<InetAddress> lookup(@NonNull final String hostname)
            throws UnknownHostException {
        if (!isBilibiliHost(hostname)) {
            return originalDns.lookup(hostname);
        }

        try {
            final List<InetAddress> addresses = bilibiliDoh.lookup(hostname);
            if (addresses != null && !addresses.isEmpty()) {
                return addresses;
            }
            throw new UnknownHostException("Bilibili DoH returned no addresses for " + hostname);
        } catch (final UnknownHostException | RuntimeException dohFailure) {
            // Cloudflare DoH can be blocked or unreachable on some mobile/Wi-Fi networks.
            // A failed DoH request must not make every Bilibili endpoint unusable, so
            // always fall back to the device resolver (the DoH client itself is capped
            // at 5s timeouts in DownloaderImpl, keeping this fallback prompt).
            try {
                return originalDns.lookup(hostname);
            } catch (final UnknownHostException systemFailure) {
                systemFailure.addSuppressed(dohFailure);
                throw systemFailure;
            }
        }
    }

    static boolean isBilibiliHost(final String hostname) {
        if (hostname == null || hostname.isEmpty()) {
            return false;
        }

        String normalized = hostname.toLowerCase(Locale.ROOT);
        while (normalized.endsWith(".")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }

        for (final String domain : BILIBILI_DOMAINS) {
            if (normalized.equals(domain) || normalized.endsWith("." + domain)) {
                return true;
            }
        }

        // Bilibili's UPOS media CDN uses an Akamai hostname. Do not route all
        // *.akamaized.net hosts through DoH because Akamai is shared by other services.
        return normalized.startsWith("upos-") && normalized.endsWith(".akamaized.net");
    }
}
