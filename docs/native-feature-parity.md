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

Connection testing is labelled as a text connection check; it does not claim to
verify audio support. A manual ping can repair health without changing a user's
preferred AI. Discarding all-failed dictation still means no transcript insertion.

The new native app uses one save path; no Dart/native JSON model duplication,
MethodChannel, cached Flutter preference snapshot or parallel AI settings UI
remains. Legacy preferences are import inputs only.

The emoji button remains a placeholder. Direct Bengali layouts, next-word
prediction and personal learning are not part of the migration.
