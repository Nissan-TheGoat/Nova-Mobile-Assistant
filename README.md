# Nova — Personal Floating AI Companion

Nova is a native Android personal AI companion built with Kotlin and Jetpack Compose for personal sideloaded use (`minSdk 26`, `targetSdk 35`, Gradle Kotlin DSL).

## Build from the Root Folder

```bash
./gradlew assembleDebug
```

The APK outputs to:

```text
app/build/outputs/apk/debug/app-debug.apk
```

> **Note**: `compileSdk` remains `37` to stay aligned with the project's AndroidX and Compose libraries while targeting Android 15 (`targetSdk 35`).

## Project Files

- `MainActivity.kt` — Hosts the warm soft lavender Settings screen and permission launchers.
- `OverlayService.kt` — Foreground service managing the floating character (`TYPE_APPLICATION_OVERLAY`), tap-to-open chat panel (30s auto-hide), dual captions, voice pipelines, wake word, tool-calling loop, companion check-ins, and Stop notification.
- `CharacterView.kt` — Renders `res/drawable/nova_sheet.png` (4×4 × 256×256: row 0 idle, row 1 listening, row 2 talking, row 3 working, plus sleeping pose when voice is off), mood tinting, and a star fallback.
- `ChatPanel.kt` — Visible only after tapping Nova; auto-hides after 30s without interaction. Includes text box, send button, voice button, active-control Stop bar, and per-app confirmation prompt.
- `CaptionBar.kt` — Small floating bubble near Nova showing spoken words for both speakers.
- `NovaAccessibilityService.kt` — Normalized `0..1000` gesture dispatch (`tap`, `long_press`, `swipe`, `scroll`), global actions (`back`, `home`, `recents`, `notifications`), `ACTION_SET_TEXT`, launchable app lookup, and hard blocks for banking, payment, password manager, and system settings apps.
- `ScreenCapture.kt` — Single-frame `MediaProjection` capturer downscaled to ~1080 px wide JPEG; discards frames immediately and never records video.
- `WakeWord.kt` — Picovoice Porcupine (`4.0.2`) wake-word listener for custom keyword `"Nova"` (place trained file at `app/src/main/assets/nova_en_android.ppn`). Stays off cleanly without a key.
- `VoiceInput.kt` / `VoiceOutput.kt` — Default speech loop using Android `SpeechRecognizer` and `TextToSpeech` (with subtle mood-adjusted tone).
- `VoiceSession.kt` / `GeminiClient.kt` — REST `generateContent` with all 13 function-calling tools (`open_app`, `tap`, `long_press`, `swipe`, `scroll`, `back`, `home`, `recents`, `type_text`, `see_screen`, `remember`, `forget`, `set_reminder`), plus optional Live Voice (`gemini-4-live`, voice `Aoede`, off by default).
- `ChessMode.kt` — Launches `chess.com`, reads the board on request, shows algebraic notation before tapping moves in casual games, asks when unclear, and politely refuses move help in rated/online games against people.
- `Memory.kt` / `Reminders.kt` — Up to 50 safe encrypted facts (with sensitive-data filtering and `"forget ..."`) and reboot-safe `AlarmManager` reminders.
- `SettingsScreen.kt` / `NovaStore.kt` — Encrypted key storage (`EncryptedSharedPreferences`) for Gemini and Picovoice keys, model dropdown (`gemini-3.5-flash-lite` default, `gemini-3.8-flash`), toggles, memory/reminder lists, and first-run safety notice.

## Permissions & How to Grant Them

| Permission | Purpose & How to Grant |
| --- | --- |
| `RECORD_AUDIO` | Voice input & optional wake word. Tap **Allow** in Settings or grant when first starting voice. |
| `INTERNET` | Gemini API and optional Live Voice connection (install-time). |
| `POST_NOTIFICATIONS` | Ongoing Stop control and reminder alerts on Android 13+. Tap **Allow** in Settings. |
| `SYSTEM_ALERT_WINDOW` | Floating character, captions, and tap-to-open chat bubble. Tap **Grant** under Overlay in Settings and enable **Display over other apps** for Nova. |
| `FOREGROUND_SERVICE` | Keeps Nova running cleanly while floating over apps (install-time). |
| `FOREGROUND_SERVICE_MICROPHONE` | Active microphone use inside the foreground service on Android 14+. |
| `FOREGROUND_SERVICE_MEDIA_PROJECTION` | Single-frame screen capture (`see_screen()`) inside the foreground service on Android 14+. Tap **Allow** under Screen capture in Settings or approve when Nova first needs to see the screen. |
| `SCHEDULE_EXACT_ALARM` | Fires reminders right on the minute (falls back to inexact alarms if unset). Tap **Set** under Exact alarms in Settings. |
| `QUERY_ALL_PACKAGES` | Lets `open_app(name)` find launchable apps on your sideloaded personal APK. |
| `BIND_ACCESSIBILITY_SERVICE` | Declared on `NovaAccessibilityService` with `res/xml/nova_accessibility_config.xml`. Tap **Enable** under Accessibility in Settings, find **Nova**, and toggle it on. First action in each app always asks for confirmation; banking, payment, password manager, and Settings apps are permanently blocked. |

## Custom Wake Word ("Nova")

1. Sign in to the free Picovoice Console and paste your AccessKey into Nova's Settings screen.
2. Train an Android wake word model named **"Nova"** and copy the downloaded `.ppn` file to `app/src/main/assets/nova_en_android.ppn`.
3. Rebuild and enable **Listen for "Nova"** in Settings. Without a key, wake word stays off and tapping Nova works normally.
