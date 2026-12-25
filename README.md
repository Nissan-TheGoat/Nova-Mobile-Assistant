# Nova — Floating AI Companion

Nova is a native Android AI companion built with Kotlin and Jetpack Compose that floats gently over other apps as an expressive 4×4 chibi mascot.

## Features

- **Floating Character Overlay** (`OverlayService.kt`, `CharacterView.kt`): Uses `WindowManager` (`TYPE_APPLICATION_OVERLAY`) with a transparent 4×4 sprite sheet at `app/src/main/res/drawable/nova_sheet.png` (256×256 per frame: row 0 idle, row 1 listening, row 2 talking, row 3 working), with a star fallback if the file is removed.
- **Interactive Controls**: Tap to start/stop voice, drag anywhere on screen (clamped within bounds), optional slow wandering, and an ongoing foreground notification with a **Stop** button.
- **Real-Time Voice** (`VoiceSession.kt`, `GeminiClient.kt`): Connects to the Gemini Live API (`BidiGenerateContent` WebSocket) using voice `Aoede`, `AUDIO` responses, input/output transcription, 16 kHz PCM microphone capture, 24 kHz PCM playback, and instant stop on interruption.
- **Quick Typed Chat**: Small expandable warm-lavender panel anchored right beside the floating character using `generateContent`.
- **Editable Models & Encrypted Key**: Paste your Gemini API key in Settings; it is stored on-device with `EncryptedSharedPreferences` and never hard-coded. Live (`gemini-4-live`) and typed chat (`gemini-3.5-flash-lite` / `gemini-3.8-flash`) model IDs can be edited directly in Settings.
- **Mood & Companion Mode**: Neutral, happy (when you talk), and sad (after 20 minutes of silence) subtly tint Nova. Companion mode (off by default) sends a quiet check-in cue every 60–150 seconds with time of day and silence duration.
- **Safe Memory & Persistent Reminders** (`Memory.kt`, `Reminders.kt`): Keeps up to 50 short non-sensitive facts (screens out passwords, PINs, SSNs, cards, and ID numbers), supports `"forget ..."` commands, and schedules `"Remind me in N minutes to ..."` alerts via `AlarmManager` that survive restarts and speak aloud if voice is active.

## Build Steps

1. Open the project in Android Studio (or use the command line with JDK 17+ and Android SDK installed).
2. Build the debug APK:
   ```bash
   ./gradlew assembleDebug
   ```
3. The debug APK will be written to:
   ```text
   app/build/outputs/apk/debug/app-debug.apk
   ```
4. Install on an Android 8.0+ (API 26+) device, open **Nova**, acknowledge the first-run privacy notice, paste your Gemini API key, grant the overlay permission, and tap **Summon Nova**.

> **SDK Note**: `minSdk` is `26` and `targetSdk` is `35`. `compileSdk` stays at `37` to stay aligned with the project's pre-installed AndroidX and Compose libraries.

## Permissions

- `RECORD_AUDIO` — Requested only when you tap Nova to start voice (or tap Allow in Settings). Streams 16 kHz audio to Google during active voice sessions.
- `INTERNET` — Connects to the Gemini Live WebSocket and `generateContent` endpoints.
- `POST_NOTIFICATIONS` — Shows Nova's ongoing overlay notification (with Stop action) and reminder notifications on Android 13+.
- `SYSTEM_ALERT_WINDOW` — Allows Nova's floating character and quick-chat pill to appear over other apps.
- `FOREGROUND_SERVICE` — Keeps Nova running reliably while floating over other apps.
- `FOREGROUND_SERVICE_MICROPHONE` — Used on Android 14+ when active voice streaming is turned on (only after `RECORD_AUDIO` is granted).
- `FOREGROUND_SERVICE_SPECIAL_USE` — Lets the floating overlay run before microphone permission is requested.
- `SCHEDULE_EXACT_ALARM` — Lets Nova fire reminders right on time (gracefully falls back to inexact alarms if not granted).
- `RECEIVE_BOOT_COMPLETED` — Reschedules saved reminders after device restarts.

Nova does **not** control other apps, read other apps' data, take screenshots, or browse device files.
