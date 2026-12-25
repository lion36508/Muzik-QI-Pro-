# Muzik QI Pro

**Muzik QI Pro** is an Android media app for discovering and playing video and music with a custom Compose interface.

The project combines a new Muzik UI with the existing PipePipe playback and extraction engine. Engine code stays separate from the UI, inside this repository, so the app builds without Git submodules.

## What is included

- **Home / Discover** — a calmer, premium Compose layout with a featured video card, two compact recommendations, a source picker, rounded search and a paginated feed. Feed cards use real extractor metadata; the UI does not invent views or trending rankings. The bottom navigation has five destinations: Home, Explore, Platforms, Bookmarks and Settings. Bookmarks opens the saved-content hub (favorites, playlists, history, subscriptions and downloads); the Player remains reachable from the playback pill.
- **Search** — **All sources** queries every currently available provider in parallel, while individual provider filters remain available. Built-in services and compatible installed plugins appear only when they expose a usable search filter. Results use cancellation-safe pagination and filters for videos, channels and playlists. Empty YouTube content-filter selections fall back to the extractor's declared **All** filter rather than indexing an empty list.
- **Native platforms** — the vendored extractor registry includes YouTube, Bilibili and NicoNico. A provider is selectable for search only when it exposes a usable search filter. Installed service plugins can be surfaced when they are signed, loaded and expose a compatible search path.
- **Plugin manager** — opt-in plugin loading, the official and optional community repositories, compatible plugin listing, signature/hash verification, install/remove and restart guidance. Plugins execute in-process with app permissions; install only from repositories you trust.
- **Social-source status** — TikTok, Instagram and Facebook extractor implementations are not bundled in this repository. They may appear in the source picker only after a compatible signed service plugin has been installed and loaded; this change does not claim that their engines already work. X, Reddit and Vimeo are not exposed as fake in-app WebView search tabs.
- **Shared links and playback** — supported YouTube/Bilibili stream links open a Muzik detail page and play through PipePipe's ExoPlayer/PlayerService. The player retains its native queue, media session, background playback path and fullscreen mode.
- **Library** — subscriptions, feed, bookmarks and Room-backed remote watch history, plus MediaStore scans for audio/video on phone storage and Android-exposed removable SD-card volumes. Local-file plays are kept in a separate on-device history list because `content://` media URIs are not remote extractor stream records.
- **Downloads** — a Compose quality picker (Best Audio, 1080p MP4, 720p MP4, 480p MP4) starts real Giga missions, including stream selection, video/audio mux metadata and HLS/SABR resource metadata. The Downloads page displays Giga mission progress and pause/resume controls.
- **Bilibili networking** — Cloudflare DoH with Google DoH fallback is scoped to Bilibili-owned service/API/short-link/CDN hosts. YouTube and unrelated hosts keep the original system DNS path. Existing Bilibili Referer/cookie headers and non-MCDN backup selection remain in the extractor.

The Dynamic Island is a Compose control surface over the existing PlayerService snapshot; it does not create a second remote-stream media engine. The TextureView player surface is attached without setting a background drawable on TextureView, which Android does not support.

## Download

[Download the universal APK](https://github.com/lion36508/Muzik-QI-Pro-/releases/download/latest-build/Muzik_QI_Pro_v1.0.0.apk)

The release contains exactly one universal APK for all supported device ABIs, plus a SHA-256 checksum and build information. The current automated build is an installable **debug-signed** pre-release when production signing secrets are absent. The CI job now caches one persistent debug keystore so repeated test builds keep the same signing identity, verifies the APK signature/package/SDK metadata before publishing, and increments versionCode to 2. A production release signature requires the repository's release-keystore secrets to be configured in GitHub Actions.

## Installing and updating

- The app package is `com.muzikqi.pro`, with minimum Android API 24.
- CI builds without production signing secrets are debug-signed pre-releases. The workflow now persists one debug signing identity between runs and checks the APK signature and package metadata before publishing.
- The first APK produced before that persistent signing identity was introduced may have a different debug certificate. Android will reject an in-place update across different signing certificates. Back up anything important before removing an older test install; after installing the persistent-key build, later CI updates should keep the same signing identity.
- A signed production release still requires a private release keystore configured through GitHub Actions secrets. The public repository must not contain that private key.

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

For a release build, configure the following GitHub Actions secrets before running the release workflow:

- `KEYSTORE_BASE64`
- `KEYSTORE_PASSWORD`
- `KEY_ALIAS`
- `KEY_PASSWORD`

The workflow builds the signed release variant when all four secrets are present; otherwise it builds the installable debug variant and publishes it as a pre-release. Only signed builds are published as stable releases. In-app update checks run only in the signed release variant, and the updater accepts only `*-release.apk` assets; debug builds show a note because signing keys are not guaranteed to be stable between CI runs.

## Source attribution and licenses

Muzik QI Pro includes source trees from:

- [PipePipeClient](https://github.com/InfinityLoop1309/PipePipeClient/tree/994c63ddd3596e713557ba0db6caec796c705f24)
- [PipePipeExtractor](https://github.com/InfinityLoop1309/PipePipeExtractor/tree/3f0e7424adbfa2656668c7055dcbfe7aa81f1b27)

The exact vendored revisions are recorded in [VENDORED_SOURCES.md](VENDORED_SOURCES.md). Their license files are retained at [PipePipeClient/LICENSE](PipePipeClient/LICENSE) and [PipePipeExtractor/LICENSE](PipePipeExtractor/LICENSE).

Muzik QI Pro is an independent project. Upstream names and copyright notices in source headers are retained where required for attribution; the app's user-facing branding is Muzik QI Pro.

## CI

[View Android build and test runs](https://github.com/lion36508/Muzik-QI-Pro-/actions).
