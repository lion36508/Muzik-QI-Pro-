# QPlay (Muzik QI Pro)

**QPlay** is an Android video and music discovery app with its own native Jetpack Compose interface. The repository is named **Muzik QI Pro** and the Android application ID remains `com.muzikqi.pro`.

QPlay keeps the playback, extraction and download engines inside the project while presenting its own navigation and UI. The PipePipe source trees are vendored as ordinary repository files; the build does not depend on Git submodules.

## What is included

- **Home / Discover** — a custom feed with featured content, compact recommendations, provider selection, quick search, voice search, link opening and real extractor metadata. The six app destinations are Home, Explore, Shorts, Platforms, Bookmarks and Settings. The Player remains available through the playback pill and dedicated player controls.
- **Explore / Search** — a dedicated full-page search screen opened from the Home search action or Explore destination. It provides All sources and individual provider filters, live suggestions, voice input, recent-search history stored locally on the device, Videos / Channels / Playlists filters, cancellation-safe requests and incremental pagination. All sources publishes each provider's results as that provider finishes instead of waiting for the slowest provider.
- **QPlay Shorts** — a vertical swipe feed with separate YouTube Shorts and TikTok sources. YouTube continues to use the existing Shorts extractor and native PipePipe / ExoPlayer player. TikTok accepts public video links from Android share intents or the in-app Add link action, stores the selected links locally, and plays them with TikTok's official Embed Player in one isolated WebView component. TikTok media is not scraped, downloaded, or stripped of attribution. TikTok's standard Display API is not a global public discovery feed; automatic creator feeds require TikTok developer approval and user authorization.
- **Native platforms** — the vendored extractor registry includes YouTube, Bilibili and NicoNico. A provider is selectable for search only when it exposes a usable search filter. Compatible installed plugins can be surfaced when signed, loaded and exposing a supported search path.
- **Plugin manager** — opt-in plugin loading, official and optional community repositories, compatible plugin listing, signature/hash verification, install/remove and restart guidance. Plugins execute in-process with app permissions; install only from repositories you trust.
- **Native playback and scoped TikTok embedding** — app search and supported provider playback use native extraction/player paths. The only embedded web content is TikTok's official public-post Embed Player, isolated in `QPlayTikTokShorts.kt`; the architecture guard rejects WebViews elsewhere and forbids JavaScript bridges, cookie injection, file access and arbitrary HTML loading. Interactive sign-in, automatic cookie rotation and CAPTCHA verification are intentionally unavailable in this build.
- **Shared links and playback** — supported YouTube/Bilibili stream links open a QPlay detail page and play through PipePipe's ExoPlayer / PlayerService. The existing queue, media session, background playback path and fullscreen player are retained.
- **Player and audio studio** — native playback controls, local video playback, fullscreen and gesture controls, audio-only selection where provided by the stream, and a DJ-style audio mixer panel connected to the active audio session.
- **Library** — subscriptions, feed, bookmarks, playlists and Room-backed remote watch history, plus MediaStore scans for audio/video on phone storage and Android-exposed removable SD-card volumes. Local-file plays use a separate on-device history because `content://` media URIs are not remote extractor stream records.
- **Downloads** — a Compose quality picker starts real Giga missions with stream selection and mux/resource metadata. The Downloads page shows mission progress and pause/resume controls, blocks duplicate downloads for the same source and output type, and allows completed files to be played or deleted.
- **Network recovery** — bounded retry and connection-recovery logic is integrated with playback and provider requests. Bilibili-specific DNS-over-HTTPS routing is scoped to Bilibili-owned service/API/short-link/CDN hosts; YouTube and unrelated hosts retain their original resolver.

The Dynamic Island is a Compose control surface over the existing PlayerService snapshot; it does not create a second remote-stream media engine. The TextureView player surface is attached without setting a background drawable on TextureView, which Android does not support.

## Download

The automated workflow publishes one universal APK named **QPlay.apk**, together with a SHA-256 checksum and build information, when a build runs on `main` and publishing succeeds:

[Open the latest QPlay build](https://github.com/lion36508/Muzik-QI-Pro-/releases/tag/latest-build)

The workflow builds an installable **debug-signed pre-release** when production signing secrets are absent. It persists a CI debug keystore between builds and verifies the APK signature, package ID and SDK metadata. A production release signature requires the private release-keystore secrets to be configured in GitHub Actions.

## Installing and updating

- The Android application ID is `com.muzikqi.pro`, with minimum Android API 24.
- CI builds without production signing secrets are debug-signed pre-releases. The workflow persists one debug signing identity between runs and checks the APK signature and package metadata.
- Android does not allow an in-place update when the signing certificate changes. Back up anything important before replacing an older test install that may have been signed with an earlier temporary debug key.
- A signed production release requires a private release keystore configured through GitHub Actions secrets. The public repository must not contain that private key.
- In-app update checks run only in the signed release variant and accept release APK assets; debug builds do not claim that the CI debug key is a production update identity.

## Build from source

### Requirements

- JDK 25
- Android SDK with API 37
- Android SDK platform tools
- A working Android SDK license acceptance

### Build and test

The Android project is in `PipePipeClient/`. The extractor source is vendored in `PipePipeExtractor/`.

```bash
cd PipePipeClient
./gradlew assembleDebug testDebugUnitTest
```

The CI workflow also runs the extractor unit tests and browser-free architecture check.

For a release build, configure the following GitHub Actions secrets:

- `KEYSTORE_BASE64`
- `KEYSTORE_PASSWORD`
- `KEY_ALIAS`
- `KEY_PASSWORD`

With all four secrets present, the workflow builds the signed release variant. Without them, it builds an installable debug variant and publishes it as a pre-release.

## Source attribution and licenses

QPlay includes source trees from:

- [PipePipeClient](https://github.com/InfinityLoop1309/PipePipeClient/tree/994c63ddd3596e713557ba0db6caec796c705f24)
- [PipePipeExtractor](https://github.com/InfinityLoop1309/PipePipeExtractor/tree/3f0e7424adbfa2656668c7055dcbfe7aa81f1b27)

The exact vendored revisions are recorded in [VENDORED_SOURCES.md](VENDORED_SOURCES.md). Their license files are retained at [PipePipeClient/LICENSE](PipePipeClient/LICENSE) and [PipePipeExtractor/LICENSE](PipePipeExtractor/LICENSE).

QPlay is an independent app with its own user-facing brand and Compose navigation. Upstream source names and copyright notices are retained where required for attribution. The vendored engine source is not a claim that every upstream provider or upstream UI screen is exposed in QPlay.

## CI

[View Android build and test runs](https://github.com/lion36508/Muzik-QI-Pro-/actions).
