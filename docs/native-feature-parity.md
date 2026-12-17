# Native migration feature review

The migration preserves Android package/service identity, the existing keyboard
geometry and the behavior of the pure Kotlin typing/failover engines. This list
maps the removed Flutter settings responsibilities to native code and checks.

| Existing responsibility | Native owner | Verification |
|---|---|---|
| Enable/select IME and enabled status | `ImePlatform.java`, Home | Installed-upgrade IME identity and UI/typing tests |
| Haptics/sound | `SettingsRepository`, Keyboard page, IME observer | Import test and UI save/readback |
| Light/dark/system | `AppTheme`, repository, IME palette | Shared preference readback and actual screenshots |
| Microphone permission | Compose Activity Result permission launcher | Emulator permission and recorder test |
| Add/edit/remove AI | `SettingsViewModel`, `BackendEditor` | Native UI add and codec/storage tests |
| Provider/model/label/key/base URL | Shared `AiBackend` | JSON round trip, HTTP tests and editor validation |
| Enabled/audio-capable switches | Same editor and `AiFailover.plan` | Existing field/order/failover regressions |
| Preferred AI and reorder | Repository transformations | Failover ordering tests; latest-value update semantics |
| Default key and key rotation | `SettingsViewModel.setDefaultKey`, `AiSettings.withDefaultKey` | Blank/default/separate-key and clearing regressions, explicit Save key |
| Per-AI tries / chain limit / cooldown | Voice page and `AiSettings` | Codec/default/clamp and retry/failover regressions |
| One/test-all and health reset | `SettingsViewModel` and `AiFailover` | Mock HTTP failures and health tests |
| Keyboard settings entry point | `AiSettingsActivity` | Same native screen; UI/gear test |
| Existing stored settings | Repository's atomic one-time import | Legacy-format APK upgrade, migration/storage restart |
| Stale voice result and cancellations | Existing `AsyncStamp`, guarded attempts | Regression tests and actual recorder/cancel test |
| English/Bengali phonetic and suggestions | Existing native engines | 413 reference cases and actual IME input |

Connection testing performs a text check or a Live setup handshake; it does not
claim to verify microphone transcription. A manual ping can repair health without changing a user's
preferred AI. Discarding all-failed dictation still means no transcript insertion.

The new native app uses one save path; no Dart/native JSON model duplication,
MethodChannel, cached Flutter preference snapshot or parallel AI settings UI
remains. Legacy preferences are import inputs only.

Holding comma opens the existing emoji placeholder. Direct Bengali layouts, next-word
prediction and personal learning are not part of the migration.

After migration, dedicated Gemini Transcribe Live support adds PCM audio
streaming, a toolbar transcript preview, Send/Cancel, and replay through the
existing retry/fallback chain. Both `gemini-3.5-transcribe-live` and
`gemini-transcribe-live-1` use the documented WebSocket protocol. Tests use a
loopback WebSocket server and emulator audio; real provider accuracy, latency,
quota and availability require testing with the user's own API key.

Typing performance evidence is produced by `TypingPerformanceTest`: rapid IME
taps write into a separate process editor with ordinary and delayed text-query
responses. Reports contain handler durations and surrounding-text read counts,
never the text or keys typed. Cursor moves, backspace and key-margin taps are
checked alongside the timing measurements.

The later compact layout intentionally updates the migration's original key
geometry to follow the user's Gboard reference. It adds a directly accessible
number row and comma, keeps letter/digit long presses, and gives the spacebar
more width. UI checks verify aligned number/letter columns and actual input.

Voice now has an explicit persisted Record/Live choice beside one microphone.
Each mode filters models before applying chain limits. A disabled Live model
has an `Enable & use Live` action, and finishing Live uses a checkmark rather
than the recording-upload Send control. Live transcript chunks are inserted
directly into the active editor as composing text, replaced by the final
transcript on ✓, removed on Cancel, and kept when the keyboard/editor closes.
CI verifies interim text appears in the editor before finishing, audio reaches
the mock WebSocket before ✓, Cancel restores the prior field text, Record makes
no request before Send, and hiding the keyboard keeps the visible live words.
The API 36 device suite also switches to gesture navigation and checks the
reserved system IME control area in an actual screenshot.
