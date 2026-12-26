# Changelog

## Unreleased

- Add the dedicated QPlay Shorts destination with a vertical feed, extractor-recognized short-form metadata, native player handoff, paginated loading, sharing and detail navigation.
- Add a focused full-page Explore / Search experience with keyboard focus, voice input, suggestions, provider filters, incremental All sources results and locally stored recent-search history.
- Brand the app as QPlay and use six app destinations: Home, Explore, Shorts, Platforms, Bookmarks and Settings.
- Improve the DJ mixer as a touch-responsive console connected to the current audio session.
- Add bounded playback retry and network recovery, while keeping provider-specific request controls.
- Improve downloads with duplicate-source protection, clear saved-file playback and confirmed deletion.

## v1.0.0 (initial public build)

- One Android application package: `com.muzikqi.pro`.
- YouTube and Bilibili discovery, search, channel and playlist pages.
- Existing ExoPlayer, PlayerService, media session and download manager retained as internal engines.
- Compose Home, Search, Library, Settings, external-link detail pages and mini-player surface.
- Bilibili-only DNS-over-HTTPS routing; YouTube and unrelated hosts retain their original resolver.
- One universal APK containing arm64-v8a, armeabi-v7a, x86 and x86_64 native libraries.
- Android package version code 2, version name 1.0.0.
- CI verifies APK signature, package ID, minSdk and targetSdk before publishing.

### Signing note

Builds without configured production keystore secrets are debug-signed pre-releases. CI stores its debug signing keystore outside version control and restores/saves it through Actions cache. These builds are suitable for testing, not as a substitute for a private production release key.
