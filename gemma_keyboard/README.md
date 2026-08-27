# Gemma AI Keyboard

A custom Android keyboard (IME) built with Flutter that brings
**voice-to-text** powered by **Gemini 3.1 Flash Live Preview**, with optional
**Gemma 4 31B / 26B A4B** text cleanup. Bring-your-own-API-key, 140+ languages.

## Architecture

```
+--------------------------------------------------------------+
|                       Android system                         |
|                                                              |
|  +-----------------+        +-----------------------------+  |
|  |  Client app     |  <-->  |   InputMethodService        |  |
|  |  (TextField)    |        |   (GemmaKeyboardService.kt) |  |
|  +-----------------+        |                             |  |
|                             |  +-----------------------+  |  |
|                             |  |   FlutterEngine       |  |  |
|                             |  |   entrypoint:         |  |  |
|                             |  |   keyboardMain        |  |  |
|                             |  |                       |  |  |
|                             |  |   KeyboardView        |  |  |
|                             |  |     \\\\               |  |  |
|                             |  |      KeyboardController  |  |
|                             |  |       |  |  \\\\          |  |  |
|                             |  |       |  |   \\\\         |  |  |
|                             |  |       |  |    SettingsStore| |
|                             |  |       |  |                 |  |
|                             |  |       v  v                 |  |
|                             |  |  GeminiLiveClient  GemmaRefine |
|                             |  |   (WebSocket)       (HTTP)     |
|                             |  +-----------------------+      |
|                             +-----------------------------+   |
+--------------------------------------------------------------+
```

* **Text path** (Flutter -> native): the Flutter keyboard calls a
  `MethodChannel("gemma_keyboard/text")` to commit text, delete, enter, switch
  IME, etc. The native service routes these to the host app's
  `InputConnection`.
* **Audio path** (native -> Flutter): a separate
  `MethodChannel("gemma_keyboard/audio")` is used so the Kotlin side can
  `AudioRecord` from the system mic reliably (Dart audio inside an IME is
  fragile) and push 16 kHz mono PCM chunks into the Dart side. Dart then
  base64-encodes them and ships them to the Gemini Live WebSocket.
* **Settings** (host app only): API key, refinement model, refinement toggle,
  language. Stored in `SharedPreferences`. The IME service reads them on
  startup via `SettingsStore.load()`.

## Models

* **STT**: `gemini-3.1-flash-live-preview` — Google's low-latency audio-to-audio
  model. We use it in text-only output mode with `input_audio_transcription`
  enabled, which streams back the transcript of the user's speech as it
  arrives. This is the only model in the chain that accepts audio input.
* **Refinement** (optional, user toggle in settings):
  * `gemma-4-31b-it` (31B dense, best quality)
  * `gemma-4-26b-a4b-it` (26B MoE, 3.8B active, faster)
  * `none` (skip the refinement step, commit raw STT output)
* **BYOK**: user pastes a Google AI Studio API key into the host app. The key
  is used for both the Live WebSocket (as a query param) and the refinement
  REST call (as a query param).

## Building

You need Flutter 3.27+ and JDK 17. The Android SDK is fetched automatically by
`flutter build`.

```bash
cd gemma_keyboard
flutter pub get
# Per-ABI release APKs (smallest per-device download).
flutter build apk --release --split-per-abi
# Or a Play-Store ready App Bundle (also R8 shrunk, per-ABI at install time).
flutter build appbundle --release
adb install build/app/outputs/flutter-apk/app-arm64-v8a-release.apk
```

### Build via GitHub Actions

The workflow at `.github/workflows/build-apk.yml` runs on every push to `main`
and produces three release artifacts:

| Artifact | Size (R8 + split) | What it is |
|---|---|---|
| `gemma-keyboard-arm64_v8a-release.apk` | ~15 MB | Modern 64-bit phones |
| `gemma-keyboard-armeabi_v7a-release.apk` | ~13 MB | Older 32-bit phones |
| `gemma-keyboard-x86_64-release.apk` | ~16 MB | Chromebook / emulator |
| `gemma-keyboard-universal-release.apk` | ~45 MB | All ABIs in one file |
| `app-release.aab` | ~21 MB | Play Store upload |

The split-per-ABI APKs are extracted from the AAB via `bundletool` because
`flutter build apk --split-per-abi` in Flutter 3.27 has a file-watcher bug
when combined with R8 code shrinking. The AAB path is the canonical way to
ship R8-shrunk, per-ABI APKs.

To publish a GitHub Release, push a tag:
```bash
git tag v0.1.0
git push origin v0.1.0
```

### First-run setup on the device

1. Open **Gemma AI Keyboard** from the launcher.
2. Tap **Grant microphone permission**.
3. Tap **Enable keyboard** -> toggle on **Gemma AI Keyboard** in system settings.
4. Back in the app, tap **Choose keyboard** and pick **Gemma AI Keyboard** (or
   select it from any text field via the globe icon).
5. In a text field, tap the **mic** key in the keyboard. While it's red, speak.
   Tap again to insert the transcript.

## Files of interest

```
gemma_keyboard/
  android/app/src/main/
    AndroidManifest.xml                     IME service, permissions
    kotlin/.../GemmaKeyboardService.kt      InputMethodService + Flutter engine
    kotlin/.../MainActivity.kt              Host app entry
    res/xml/method.xml                      Subtype declaration
    res/values/strings.xml                  Labels
  lib/
    main.dart                               Host app root
    screens/home_screen.dart                Settings UI
    keyboard/
      keyboard_main.dart                    Dart entrypoint for the IME
      keyboard_view.dart                    Gboard-like UI
      keyboard_controller.dart              Bridges channels + voice state
      keys.dart                             Static layouts
    services/
      settings_store.dart                   SharedPreferences wrapper
      gemini_live_client.dart               WebSocket to Gemini 3.1 Flash Live
      gemma_refine_client.dart              REST call to Gemma 4 31B/26B
  pubspec.yaml
```

## Notes & limitations

* `Gemma 4 31B` and `Gemma 4 26B A4B` **do not accept audio input** on the
  Gemini Developer API. That is why STT goes through `gemini-3.1-flash-live-preview`
  and refinement (text-only) goes through the Gemma model. The "BYOK with
  Gemma" idea is preserved as the cleanup step.
* The keyboard caches its own `FlutterEngine` so the API key in `SharedPreferences`
  is picked up at engine-start. If the user changes the key while the keyboard
  is showing, they need to dismiss the keyboard once.
* Tested architecture: Kotlin `InputMethodService` with `FlutterView` embedded
  inside a `FrameLayout` (the same pattern used by other Flutter keyboards such
  as Rephrase+). `onComputeInsets()` is overridden to give the OS an explicit
  height so the keyboard does not fill the screen.
