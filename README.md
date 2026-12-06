# MusAi

MusAi is an Android AI assistant client built with Kotlin and Jetpack Compose.

## Features
- Gemini 2.5 Flash chat and coding assistant modes
- Light white/lavender and dark black/purple themes
- Glass-inspired translucent panels
- Swipe navigation and bottom navigation
- Recent prompt history for the current app session
- API key entered by the user and kept in memory only

## Build
The GitHub Actions workflow builds Debug and Release APKs on pushes, pull requests, and manual dispatch.

For local builds, use Android Studio with JDK 17 and Android SDK 35:
```bash
gradle :app:assembleDebug :app:assembleRelease
```

## Gemini API
Create a Gemini API key from Google's AI developer tooling and enter it in MusAi Settings. The app does not bundle a shared key. Client-side API keys can still be extracted from a device's runtime/network traffic, so for a public production service use a backend proxy with rate limits and abuse protection.

## Notes
- The Release APK produced by CI is unsigned. Configure a protected signing workflow before distributing a production release.
- Chat content and API key are currently session-only; they are not persisted.
