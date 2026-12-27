# Lipiswar Keyboard · লিপিস্বর

A native Android keyboard for English and phonetic Bengali, with optional
dictation through your own AI keys. The launcher/settings app uses Kotlin,
Jetpack Compose and Material 3. The IME uses Kotlin Android Views; a small Java
adapter handles Android's keyboard enable/select APIs.

There is no Flutter SDK, Dart app, Flutter engine or MethodChannel in the native
build. The package and IME component stay `com.example.keyboard` and
`com.example.keyboard.KeyboardService` to preserve their Android identity.

## Using the app

1. Open Lipiswar, enable the keyboard in Android settings, then select it.
2. Use the typing field on Home to try the keyboard. The globe switches
   English ↔ বাংলা; hold it to open Android's keyboard picker.
3. In বাংলা mode, `ami` → `আমি`, `bangla` → `বাংলা`, `kkh` → `ক্ষ`.
   Case-sensitive rules include `t` → `ত`, `T` → `ট`.
4. Open Voice to add Gemini or an OpenAI-compatible AI, its model and your API
   key. Microphone access is optional. The keyboard gear opens the same screen.
5. Open Keyboard to change appearance, haptics, sound or typing language.
   Both settings entry points and the IME use one native settings repository.

## Features

- Compact English QWERTY, a visible number row, shift/one-shot/caps lock and
  number long presses. Even rectangular key boxes follow the user's Gboard reference.
- Bengali phonetic composition with bundled Avro rules, offline English/Bengali
  completions and context-based next-word/emoji predictions, including Roman
  Bangla. The suggestions use bundled word frequencies and can match both the
  Roman keystrokes and their Bengali rendering. Completed words and word/emoji
  combinations learn locally; settings can pause learning, clear it or remove
  a suggestion by holding it. No automatic word replacement is enabled.
- One toolbar row: tools, up to three candidates, or recording controls.
- A live clipboard panel with Recent and Pinned tabs, one-tap pin/unpin, text and
  image paste, multi-selection and editing. The newest seven unpinned clips
  stay available; older unpinned clips expire after one hour by default.
  Image paste needs a compatible receiving app.
- Hold comma for the full Unicode Emoji 17.0 picker (3,944 sequences), categories,
  search, skin-tone variants and persisted recent emoji. A bundled font keeps
  the picker offline on old Android versions; other apps control their own rendering.
- Symbol pages, Bengali digit long-presses, language-labelled spacebar and
  editor actions, a direct comma key and a wider rectangular spacebar.
- Selection-aware composition/backspace, sensitive-field rules, numeric fields
  and stale-response guards. Password/PIN fields disable suggestions and voice.
- Optional AI dictation: record, cancel or send, with a three-minute cap.
  One mic has a visible **Record ↔ Live** mode selector. Record uploads only
  after Send; Live writes interim text straight into the active input field as
  you speak and finishes with **✓**.
  Each AI gets **two tries by default** before moving to the next one. If the
  final AI fails, no transcript is inserted. A retry counts as one health strike.
- Full AI management: add/edit/remove, label, provider/model/key/base URL,
  enable/disable, audio capability, reorder, preferred AI, per-AI retry count,
  maximum AIs, cooldown, health reset and connection testing.
- Jade light/dark/system themes and bundled Hind Siliguri typography. The same
  preference applies to the app and keyboard.

Hold comma for emoji. Direct Bengali layouts remain a future feature.

Personal words/word–emoji combinations and clipboard history use separate
app-private SQLite repositories. Clipboard content is not fed into the learning
model. Password/private fields suppress personal data, and Android's
`IME_FLAG_NO_PERSONALIZED_LEARNING` is respected. No typing data is uploaded.
Details and limits: [personal typing, clipboard and emoji](docs/personal-typing-and-clipboard.md).

## Storage and upgrades

`SettingsRepository` owns a single Preferences DataStore in the app's private
storage. Its serialized transactions transform current settings, so a voice
health update cannot restore removed AIs or overwrite a newer key/order/rule.
The app observes the same state as the IME. The old settings are imported once:

- `FlutterSharedPreferences` (`flutter.*` keys), and older package preferences;
- `ai_config.json`, choosing the newest valid old AI document by `savedAt`;
- older `gemini_api_key`, model-list and `gemini_keys.txt` formats.

The import marker and imported data commit together. Later legacy changes
cannot overwrite native settings or resurrect a deleted AI. API keys, chain
priority, retry counts, cooldowns, theme, sound/haptics and language are retained
when existing Android app data is available. Old files are retained as migration
sources and are no longer updated. App backup is disabled; API keys remain in
app-private storage. Keystore encryption is a separate future improvement.

**Signing matters for an installed upgrade.** Earlier Flutter preview APKs used
temporary GitHub-runner debug keys, which were not retained. A new certificate
cannot update those APKs in place. Native releases use a persistent PKCS#12 key
held in GitHub repository secrets; future native releases can update each other.
The workflow compares the previous certificate and publishes `signing.txt`.
Uninstalling an old app removes its settings; keep your provider keys before
doing so. The CI installed-upgrade test uses a legacy-format fixture signed with
the same test certificate, and separately verifies data migration and IME identity.

## GitHub Actions is the build and preview environment

Development here does not require a local JDK, Android SDK or emulator. All
compilation, automated tests, Android UI previews, APK/AAB builds and signature
verification run in [GitHub Actions](https://github.com/liton021/Keyboard/actions).

The workflow runs on main, `migration/**` branches, pull requests and manual
dispatch. Each run publishes an isolated `native-ci-<run-id>` prerelease. Build
and device evidence use GitHub Release assets, avoiding the account's previous
Actions artifact-storage quota problem. Failed builds include diagnostics too.

The workflow performs:

1. JDK 17, Android API 36 and a checked Gradle 8.13 wrapper setup; no Flutter.
2. Existing Kotlin keyboard regressions, including 413 Avro reference cases,
   composition, key hints, field policy, UI state and AI failover.
3. JVM tests for the stored JSON document and mock AI HTTP/audio/retry behavior,
   plus Android lint, debug/test APKs, a signed release APK and App Bundle.
4. API 24 and API 36 emulator integration tests: install a legacy-format app,
   replace it with the native APK, check retained settings and IME identity,
   exercise native settings, and type English/Bengali through the actual IME.
5. Screenshots of the real app and IME in light/dark and large-font states;
   logs and instrumentation results are attached to the same prerelease.
6. APK inspection to verify the Flutter runtime is absent, signature verification
   and SHA-256 checksums.

Use `gh api repos/liton021/Keyboard/actions/runs` to find runs and the matching
release `native-ci-<id>` to inspect its outputs. The checked-in Gradle wrapper
also supports standard Android Studio/Gradle development on other machines:

```bash
./gradlew :app:testDebugUnitTest :app:lintDebug
./gradlew :app:assembleDebug :app:assembleRelease :app:bundleRelease
```

Pinned toolchain: AGP 8.13.2, Gradle 8.13, Kotlin/Compose compiler 2.2.20,
Compose BOM 2025.11.01, JDK 17, compile/target SDK 36, minimum SDK 24.
`scripts/check_toolchain.sh` checks a CI runner or an optional local installation.

Release signing secrets: `KEYBOARD_KEYSTORE_BASE64`, `KEYBOARD_STORE_PASSWORD`,
`KEYBOARD_KEY_ALIAS`, `KEYBOARD_KEY_PASSWORD`. Pull requests from forks cannot
access them and never publish repository release assets.

## Voice behavior and test limits

Typing/suggestions stay offline. Voice audio is uploaded to the configured
provider when sent or when the three-minute recording limit is reached for file
models. Live models stream microphone audio from the moment recording starts. A request
already transmitted cannot be retracted; cancellation/editor changes prevent its
result from being inserted. In the same editor a transcript uses the current
cursor/selection. Avoid moving the cursor while waiting for a transcript.

Gemini requests explicitly use the lowest documented thinking level for known
models: `MINIMAL` for 3.1 Flash-Lite (including its old preview ID), 3.5 Flash-Lite,
3 Flash Preview and 3.6 Flash; `LOW` for 3 Pro Preview, 3.1 Pro Preview and 3.8
Flash. Unknown model IDs receive no thinking override. Thought summaries are
disabled on these requests and any Gemini response parts marked `thought` are
excluded from inserted text. `MINIMAL` permits some internal reasoning; hiding
thought summaries alone does not turn reasoning off. Flash-Lite 3.1/3.5 already
default to minimal thinking, so explicitly setting it does not guarantee a
latency improvement over those defaults. See Google's [thinking levels](https://aistudio.google.com/docs/thinking#thinking-levels).

Use stable model IDs such as `gemini-3.1-flash-lite` or `gemini-3.5-flash-lite`;
the 3.1 Flash-Lite preview has been shut down.

For streaming dictation, choose Gemini and enter **`gemini-3.5-transcribe-live`**
or the current stable **`gemini-transcribe-live-1`** (both have presets), your
Gemini API key, and leave Base URL blank. Tap **Use Live**, or **Enable & use
Live** if the model is disabled. The keyboard's single mic then starts Live;
tap **Live ↔ Record** beside it to change modes. These models use WebSockets,
mono 16 kHz PCM and verbatim text, with no thinking configuration. Interim text
is written directly into the active input field as composing text while you
speak; **✓** ends the stream and commits the final transcript in place. **Cancel**
closes the stream and removes this session's live text, while hiding the keyboard
or leaving the field keeps the words already visible. Audio already streamed cannot be
retracted. Final transcript insertion remains guarded against cancellation and
editor changes. No existing field text is uploaded. Automatic language detection
supports Bengali and mixed speech, subject to the provider's availability/quota.

A bounded local WAV recording is retained for Live retries so two tries per AI
can replay the same audio through a new WebSocket without making you speak
again. It is deleted after finish/cancel. Mode filtering happens before the
chain limit: Live uses only Live models; Record uses only file models. A Live
model listed fourth is still selected in Live mode even with a three-AI limit.
There is no silent change of mode after a failure. File-based
`gemini-3.5-transcribe`/`gemini-transcribe-1`
are separate protocols and are not integrated. See Google's
[Live transcription guide](https://aistudio.google.com/docs/live-api/live-transcribe).

Connection testing sends a text prompt for file models, or performs a WebSocket
setup handshake for Live models. Neither check tests microphone transcription. Audio
protocol/container support varies across OpenAI-compatible providers. The
deterministic automated tests use mock responses and test audio, without real
provider keys. Emulator checks do not prove physical microphone quality,
device haptics, OEM-specific input behavior or live provider availability.

## Project structure

```text
settings.gradle.kts / build.gradle.kts / gradlew   Complete native build
android/app/build.gradle.kts                     Android application module
android/app/src/main/kotlin/com/example/keyboard/
  MainActivity.kt / SettingsApp.kt                Native settings UI
  AiSettingsActivity.kt                           Same UI, keyboard entry point
  AppTheme.kt                                    Jade themes and typography
  SettingsViewModel.kt / SettingsRepository.kt   Shared settings mutations/storage
  KeyboardService.kt / KeyView.kt                 Native IME and touch keys
  KeyboardLayout.kt / KeyboardUiState.kt          Layout/state decisions
  ComposingSession.kt / EditorPolicy.kt           Composition and field rules
  PhoneticEngine.kt / AvroGrammar.kt              Bengali phonetic conversion
  SuggestionEngine.kt                            Offline completions
  AiBackend.kt / AiFailover.kt / AiClient.kt       AI data, retry/health and HTTP
  AiConfigStore.kt                               JSON codec and legacy importer
android/app/src/main/java/                       Android enable/select adapter
android/app/src/main/res/font/                   Bundled Hind Siliguri
android/app/src/main/assets/                     Rules, dictionaries, licenses
android/app/src/test/                            HTTP/storage-format JVM tests
android/app/src/androidTest/                     Upgrade, storage and actual UI tests
test/keyboard/                                  Existing Kotlin regression suites
test/legacy-app/                                Legacy-format installed-upgrade fixture
scripts/run_device_checks.sh                    CI emulator checks/evidence collection
.github/workflows/build-apk.yml                  Build, test, preview and package
```

Design notes: [native design](docs/native-design.md),
[migration plan in Bengali](docs/native-migration-plan.bn.md), and the historical
[typing plan](docs/keyboard-typing-plan.bn.md). The interactive
[keyboard design lab](design/keyboard-redesign.html) remains a design reference.
Bundled source/license details are in [THIRD_PARTY.md](THIRD_PARTY.md).

Typing latency measurements and their limits are documented in
[typing performance](docs/typing-performance.md). Per-device JSON reports are
attached to the corresponding CI preview release.
The [keyboard layout reference](docs/keyboard-layout-reference.md) records the
compact key shapes, spacing and palette used for this revision.
The [voice mode design](docs/voice-modes-design.md) records the single-mic flow
and the reserved area for Android's keyboard-hide and switcher buttons.

Debug IME failures with `adb logcat -s OneLitonIME`; the historical log tag is
kept stable. Do not change the package/service names for a display-name rebrand.
