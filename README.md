# Muzik QI Pro

**Muzik QI Pro** is an Android media app for discovering and playing video and music with a custom Compose interface.

The project combines a new Muzik UI with the existing PipePipe playback and extraction engine. Engine code stays separate from the UI, inside this repository, so the app builds without Git submodules.

## What is included

- **Home / Discover** — a two-column staggered feed with live discovery from the currently selected native provider. Installed plugin providers appear automatically after a full app restart.
- **Search** — searches all active native services, including installed plugins, or one selected provider. Results are filtered by videos, channels and playlists and use cancellation-safe pagination.
- **Native platforms** — YouTube, Bilibili and NicoNico are built in. Additional native services are installed from the signed PipePipe plugin catalogue: official plugins include SoundCloud, Bandcamp, PeerTube and media.ccc.de. The optional community catalogue currently lists services such as Twitch.
- **Web search destinations** — TikTok, Facebook, Instagram, X, Reddit and Vimeo open their public search pages inside Muzik. These are WebView destinations, not native extractors; login prompts and regional/site restrictions still apply.
- **Plugin manager** — opt-in plugin loading, official and optional community repositories, compatible plugin listing, signature/hash verification, install/remove, and restart guidance. Plugins execute in-process with app permissions; install only from trusted repositories.
- **Shared links** — supported native stream/channel/playlist links open Muzik detail pages. Stream thumbnails and Play actions route to the in-app video player; channel and playlist pages include paginated video lists.
- **Library** — subscriptions, feed, bookmarks, watch history, downloads, and Now Playing routes.
- **Playback** — the established ExoPlayer-based playback service, queue, media session, background playback path, in-app viewing page and fullscreen control.
- **Downloads** — the existing download manager and post-processing pipeline.
- **Bilibili networking** — a hostname-scoped DNS-over-HTTPS resolver for Bilibili service/API domains, short links and media CDNs (`b23.tv`, `bilivideo.cn`, `mountaintoys.cn`, `hdslb.com`, `bilivideo.com`, plus Bilibili UPOS Akamai hosts). Other Akamai hosts, YouTube and unrelated services retain the original resolver.

The Compose mini-player is a control surface over the existing player service; it does not create a second media engine.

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
