# Scribelate 🎙️

An elegant, modern, edge-to-edge Android application that converts audio files and chat voice messages into written text in real time. Built with **Kotlin**, **Android Gradle Plugin 9.5+**, and **Material Design 3**.

---

## ✨ Features

- **Seamless Voice Message Share Target**: Share any audio or voice note directly from WhatsApp, Telegram, or other messaging apps straight into Scribelate via an animated bottom overlay—no need to switch out of your chat!
- **Two Clean Operating Modes** (choose either one from the first-run banner or Settings):
  - **ElevenLabs + Google Translate**: Fast, accurate speech-to-text powered by the [ElevenLabs API](https://elevenlabs.io) (`scribe_v3`) with one-tap handoff to the installed Google Translate app (requires only an ElevenLabs API key).
  - **Gemini AI (All-in-One)**: Single-step multimodal audio transcription and in-app translation with a **Gemini Model Picker** (`gemini-3.5-flash-lite` default, `gemini-3.8-flash`, `gemini-4-hydrogen`, and `gemini-4-neon`) and automatic Files API upload for large recordings (requires only a Gemini API key—no ElevenLabs key needed).
- **Modern Material Design 3 UI**:
  - **Edge-to-Edge & Launch Animation**: Transparent system navigation and status bar integration with proper window insets, plus an animated Material 3 splash logo on cold launch.
  - **Material 3 Themes & Dynamic Color**: Choose from System / Light / Dark modes plus 8 Material 3 color palettes (**Dynamic**, **Lavender**, **Ocean**, **Teal**, **Forest**, **Sunset**, **Rose**, **Mono**) applied live across both the main app and the share overlay.
  - **Focused Home Screen & Instant Settings**: Clean audio-first home screen with quick language/mode chips, a dual-option first-run setup banner (**ElevenLabs** or **Gemini AI**), and a card-grouped Settings bottom sheet (**Engine & setup**, **Languages**, **Appearance**) that surfaces only the controls and API key for your chosen mode.
  - **Transcription History**: View, preview, restore, or delete past transcriptions from a Material 3 bottom sheet.

---

## 📱 How to Use

### 1. Transcribe Voice Messages from WhatsApp / Telegram
1. Select a voice message or audio file in any chat app and tap **Share**.
2. Choose **Scribelate**.
3. A floating card opens over your chat displaying the transcribed text (and translation if using Gemini AI mode).
4. Tap **Copy**, **Share**, or **Translate** as desired, then dismiss the overlay to return seamlessly to your conversation.

### 2. Transcribe Local Audio Files
1. Open **Scribelate** from your home screen or app drawer.
2. Tap the **Audio file** card to choose one or more local audio recordings.
3. View or copy the transcription and translation right away.

---

## ⚙️ Setup & Requirements

- **Minimum Android Version**: Android 8.0 (API level 26) or higher.
- **API Key** (only one key is required depending on your chosen mode):
  - **ElevenLabs + Google Translate mode**: Save your **ElevenLabs API Key**.
  - **Gemini AI mode**: Save your **Gemini API Key**, pick your preferred Gemini model, and choose your target translation language.

---

## 🛠️ Tech Stack & Architecture

- **Language**: 100% Idiomatic Kotlin
- **Build System**: Gradle 9.9.3 / AGP 9.5.3 (Built-in Kotlin & Java 21)
- **UI Architecture**: ViewBinding, AndroidX ViewModel, Material Design 3, Core SplashScreen, Edge-to-Edge Window Insets
- **Asynchronous Execution**: Kotlin Coroutines & StateFlow
- **Network**: OkHttp 5.x (shared client & connection pool)
- **CI/CD**: GitHub Actions (Automated Tests & Signed Release APK Generation)

---

## 📦 Building & Testing

To build the APK and run unit tests locally:

```bash
./gradlew testDebugUnitTest assembleRelease
```

The GitHub Actions workflow automatically builds and publishes the latest Release APK artifact under the **Actions** tab on every push to `master`.

---

## 📄 License

Distributed under the Apache License 2.0. See [LICENSE](LICENSE) for details.
