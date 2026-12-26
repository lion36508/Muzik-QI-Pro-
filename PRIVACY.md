# Muzik QI Pro Privacy Notes

**Last updated: 27 December 2026**

Muzik QI Pro is an independent Android app built on the PipePipeClient and PipePipeExtractor source trees. These notes describe the app integrations currently present in this repository. They are not a privacy policy for third-party services.

## Accounts and service requests

Muzik QI Pro does not operate a separate Muzik QI Pro account server. When you search, browse, play, comment, subscribe, sign in or download through a supported service, the app sends requests to that service and its media hosts. YouTube and Bilibili process those requests under their own terms and privacy policies.

When you choose to sign in to a service, its session data is handled by the existing service integration. Do not share exported app data, cookies or error reports publicly unless you have reviewed them first.

## Remote configuration and anonymous usage stats

On first launch the app shows a Terms of Service & Privacy Policy screen that must be accepted before the main app or any download can be used. When the terms change materially (for example the watched-stats disclosure added in consent version 2), the screen is shown again and must be re-accepted. The same text can be re-read anytime in Settings → Terms & Privacy Policy.

For anti-abuse, security and service-integrity purposes, the app checks a signed remote configuration from the developer's server (Cloudflare Worker). It controls whether the app or the download engine is paused, which domains are blocked, and whether an update is required. The response is cryptographically signed; tampered or unsigned responses are rejected. If no valid configuration can be verified for more than 24 hours, the download engine locks until the app can verify again; local playback of media already on the device keeps working.

After you have accepted the terms, and unless you turn it off in Settings → Privacy → "Share anonymous usage stats", the app shares anonymous usage stats with the developer's server. Every report carries a hashed anonymous device ID (a random value generated on your device; only its SHA-256 hash is stored and sent) and the app version. The reports are:

- **Live presence:** while the app is in the foreground, a heartbeat about once a minute, so the developer can see how many people are using the app right now ("live users") in the private admin panel.
- **Watched:** when you play an online stream (including Shorts), the stream title (truncated to 300 characters), the platform name and the time, and only while logging is enabled in the remote configuration. The stream link/URL is not sent, files stored on your device are never reported, and re-playing the same stream within 10 minutes is de-duplicated on-device. Your full watch history stays on your device.
- **Downloads:** when you start a download, and only while logging is enabled in the remote configuration, the downloaded media link, its domain and the platform/domain.
- **Crash reports:** if the app crashes or shows a serious error, the technical error log, app version, Android version and device model (see "Crash reports and live users" below).

The detailed records above are automatically and permanently deleted after 24 hours (rolling cleanup on each write plus an hourly server-side purge). Only anonymous aggregates are kept longer — total counts and top watched titles, with no device ID attached — so they cannot be linked back to a device.

Turning off Settings → Privacy → "Share anonymous usage stats" stops all of it: the presence heartbeat, watched reporting, download logs and crash-report uploads (including discarding crash reports queued before the opt-out). Playback and downloads keep working.

No personal identity (name, email, phone number, contacts, location, or local files) is collected by this system, and there are no user accounts. The developer can pause the download engine, block specific domains, or require updates remotely, as described in the in-app terms.

## DNS and network routing

The main HTTP(S) downloader routes Bilibili service, API and media hostname lookups through Cloudflare DNS-over-HTTPS. The resolver matches these suffix-boundary-checked domains:

- `bilibili.com`
- `biliapi.net`
- `b23.tv` (Bilibili short links)
- `bilivideo.com`
- `bilivideo.cn`
- `hdslb.com`
- `mountaintoys.cn`

It also matches Bilibili UPOS media hosts under `*.akamaized.net` when the hostname begins with `upos-`; other Akamai hostnames do not match. YouTube, Google video hosts and all unrelated domains continue to use the DNS resolver configured by Android/the device network. This DoH resolver is used only by the app's OkHttp downloader to resolve hostnames; it does not proxy video traffic. Bilibili live-comment WebSocket traffic uses a separate Java-WebSocket client and therefore continues to use the device's configured DNS resolver.

## On-device storage

The app uses Android app storage for preferences and its local database, including app settings and library-related records. Downloaded media is written to the location selected in download settings. The app also has backup/export and restore features; those are user-initiated actions and the destination you choose matters.

Android's storage, notification and background-playback controls determine how files and notifications are handled on your device.

## Error reports and plugins

ACRA uses a custom on-device sender: when an uncaught crash is captured, it opens the app's local error-report screen. After consent, and while "Share anonymous usage stats" is on, crash/error reports are automatically sent to the developer server and deleted within 24 hours (see below). A report can include technical details such as the app version, Android/device information, the failed action and stack traces. Copying or sharing a report is user-initiated; review it before sharing.

The app supports third-party extractor plugins. A plugin runs with the permissions and data access available to the app, including service-session data where applicable. Install plugins only from repositories you trust.

## Third-party policies

Muzik QI Pro does not control the privacy practices of YouTube, Bilibili, Cloudflare, plugin authors, Android, or your network provider. Their terms and policies apply to the services and infrastructure they operate.

These notes are updated as the app's integrations change. They should not be read as a claim that the app performs no diagnostics, network requests or local storage.

## Crash reports, live users and watched stats

After consent, and while "Share anonymous usage stats" (Settings → Privacy) is on, the app sends an anonymous presence heartbeat (hashed install ID + app version, about once a minute while open) so the developer can see live/active users, and a watched report (stream title + platform + time, hashed install ID, app version; never the link, never local files) when an online stream plays, so the developer can see total watched counts and top titles. If the app crashes or shows a serious error, an anonymous crash report (technical stack trace, app/Android version, device model, hashed install ID) is automatically sent to the developer's server so the problem can be fixed. Detailed presence, watched and crash records auto-delete after 24 hours; only anonymous aggregates (total counts, top titles, no install ID) are kept longer. Turning the stats setting off stops presence, watched, download-log and crash reporting entirely. No personal data (name, location, contacts) is collected.

## VPN (WireGuard, bring your own server)

QPlay includes an optional, off-by-default VPN feature based on WireGuard. QPlay does not operate a VPN server, does not provide a free VPN, and does not embed any third-party or free server list (including VPN Gate). The feature only works with a WireGuard configuration you import yourself — your own VPS, home server, or a provider config you choose to trust.

When the tunnel is running, only QPlay's own traffic goes through the VPN server (app-only / split tunnel); other apps on the phone keep their direct connection, and DNS for QPlay is resolved inside the tunnel. The server operator can see your IP address, which sites QPlay connects to, when, and how much data moves; they cannot see inside HTTPS content. QPlay keeps no VPN logs, but the log policy of your chosen server is that operator's policy, not QPlay's. Android allows one active VPN at a time, so enabling QPlay's VPN turns any other VPN off, and Android always shows its own system permission dialog before the tunnel can start.

Your imported configuration, including its private key, is stored only on your device, encrypted with AES-GCM under a key held in the Android Keystore. It is never sent to QPlay's servers. You can delete it at any time in Settings → VPN (WireGuard). The default mode is downloads-only once set up, and the default behaviour if the tunnel drops is fail-closed: traffic stops rather than silently falling back to a direct connection, unless you change that setting.

Note: in the current build the WireGuard tunnel backend is not bundled yet, so the tunnel cannot connect — config import, encrypted storage, consent and the Android permission flow are present, and the app says so plainly instead of showing a fake "connected" state.
