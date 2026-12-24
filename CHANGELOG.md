# Changelog

## v1.0.0 (initial public build)

- One Android application package: `com.muzikqi.pro`.
- YouTube and Bilibili discovery, search, channel and playlist pages.
- Existing ExoPlayer, PlayerService, media session and download manager retained as the app's internal engine.
- Compose Home, Search, Library, Settings, external-link detail pages and mini-player surface.
- Bilibili-only DNS-over-HTTPS routing; YouTube and unrelated hosts retain their original resolver.
- One universal APK containing arm64-v8a, armeabi-v7a, x86 and x86_64 native libraries.
- Android package version code 2, version name 1.0.0.
- CI verifies APK signature, package ID, minSdk and targetSdk before publishing.

### Signing note

Builds without configured production keystore secrets are debug-signed pre-releases. CI now stores its debug signing keystore at an explicit project-local path, excludes it from Git, and restores/saves it through Actions cache. These builds are suitable for testing, not as a substitute for a private production release key.
