# Muzik QI Pro Privacy Notes

**Last updated: 24 December 2026**

Muzik QI Pro is an independent Android app built on the PipePipeClient and PipePipeExtractor source trees. These notes describe the app integrations currently present in this repository. They are not a privacy policy for third-party services.

## Accounts and service requests

Muzik QI Pro does not operate a separate Muzik QI Pro account server. When you search, browse, play, comment, subscribe, sign in or download through a supported service, the app sends requests to that service and its media hosts. YouTube and Bilibili process those requests under their own terms and privacy policies.

When you choose to sign in to a service, its session data is handled by the existing service integration. Do not share exported app data, cookies or error reports publicly unless you have reviewed them first.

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

ACRA uses a custom on-device sender: when an uncaught crash is captured, it opens the app's local error-report screen. The app does not automatically upload crash reports. A report can include technical details such as the app version, Android/device information, the failed action and stack traces. Copying or sharing a report is user-initiated; review it before sharing.

The app supports third-party extractor plugins. A plugin runs with the permissions and data access available to the app, including service-session data where applicable. Install plugins only from repositories you trust.

## Third-party policies

Muzik QI Pro does not control the privacy practices of YouTube, Bilibili, Cloudflare, plugin authors, Android, or your network provider. Their terms and policies apply to the services and infrastructure they operate.

These notes are updated as the app's integrations change. They should not be read as a claim that the app performs no diagnostics, network requests or local storage.
