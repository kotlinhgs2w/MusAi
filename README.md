# MusAi

MusAi is an Android AI assistant client built with Kotlin and Jetpack Compose.

## Features
- Gemini-powered general chat and coding assistant
- Multi-turn context for recent messages in each active conversation
- Selectable Gemini Flash model
- White/lavender light theme and black/purple dark theme
- Glass-inspired panels, animated section transitions, swipe and bottom navigation
- Separate chat and coding conversations, new-chat controls, and recent prompt history
- API key encrypted at rest with Android Keystore (AES-GCM)
- GitHub Actions builds Debug and unsigned Release APK artifacts

## Build
Use Android Studio, JDK 17 and Android SDK 35:
```bash
gradle :app:assembleDebug :app:assembleRelease
```

## Connect Gemini
1. Open [Google AI Studio API keys](https://aistudio.google.com/app/apikey).
2. Follow Google's account and age requirements. If you are not eligible to create an API key yourself, ask a parent or guardian to help manage the account and key.
3. Create a key in a project that has access to the Gemini API.
4. Paste it into MusAi > Settings > Gemini API.
5. Select a model available to that project.

Google offers a limited free tier for eligible models and regions. Rate limits, model access and pricing can change; free access is not unlimited. Review the current [Gemini API pricing and limits](https://ai.google.dev/gemini-api/docs/pricing).

## AI specialization vs. model training
MusAi applies focused system instructions for software engineering, coding explanations, safe code review, and general assistance. It also sends recent conversation context to the model. This improves task focus but does **not** change Gemini's model weights or constitute fine-tuning. True fine-tuning requires a supported training service, a prepared dataset, and evaluation.

## Security
The key is encrypted locally using Android Keystore. This protects it at rest, but an API key used directly by an Android client cannot be guaranteed secret from a determined device owner. For a public production service, use a backend proxy with authentication, quotas and abuse monitoring. Never commit API keys to GitHub.

## Release
The CI Release APK is unsigned. A production APK must be signed with a private keystore stored in protected GitHub Actions secrets.
