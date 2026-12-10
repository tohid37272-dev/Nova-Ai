# NOVA AI (Stage 1: project structure + dashboard)

Native Android assistant: Kotlin, Jetpack Compose, Material 3, MVVM. Gemini is the only AI provider.

## Build with GitHub Actions (recommended)
1. Create a new GitHub repository and upload everything in this folder (keep `.github/`).
2. Open the **Actions** tab. The "Build debug APK" workflow runs on every push.
3. Open the finished run and download the `nova-ai-debug-apk` artifact. Unzip and install `app-debug.apk`.

## Build locally
Needs JDK 17, Android SDK 34 and Gradle 8.9: `gradle assembleDebug`.
The APK lands in `app/build/outputs/apk/debug/`. (Termux needs an aarch64 Android SDK, so GitHub Actions is far easier.)

## API key security
The Gemini key is typed in Settings and stored in EncryptedSharedPreferences (Android Keystore). It is never in the source or APK.
For production, do not ship a shared key at all: call Gemini through your own backend that holds the key and authenticates users.
