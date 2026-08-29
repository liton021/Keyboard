# OneLiton Keyboard

A **system-wide Android keyboard (IME)** shipped as a Flutter app. The Flutter
app is the settings/launcher UI; the keyboard itself is a native Kotlin
`InputMethodService` living in the same APK.

> **Why two technologies?** Android only allows *native* services
> (`InputMethodService`) to be system keyboards. Flutter can't replace that
> layer — so the app uses the proven hybrid pattern: Kotlin owns the IME
> (key grid, text committing), Flutter owns everything the user sees in the
> app (settings, enable flow, theming).

```
┌────────────────────────────────────────────────────────┐
│  APK: com.oneliton.keyboard                            │
│                                                        │
│  Flutter app (lib/main.dart)          Kotlin (android) │
│  ┌──────────────────────────┐         ┌──────────────┐ │
│  │ Settings UI (Material 3) │◄──ch.──►│ MainActivity │ │
│  │  • enable IME button     │         │ (MethodChan.)│ │
│  │  • haptics / sound /theme│         └──────────────┘ │
│  └────────────┬─────────────┘         ┌──────────────┐ │
│               │ SharedPreferences     │ Keyboard-    │ │
│               ▼                       │ Service (IME)│ │
│      <package>_preferences  ◄──reads──│  QWERTY grid │ │
│                                       │  Input-      │ │
│                                       │  Connection  │ │
│                                       └──────┬───────┘ │
└──────────────────────────────────────────────┼─────────
                                               ▼
                                   system text fields
                                   (any app on the phone)
```

## Features (v1)

- QWERTY letters + symbols/numbers mode (`123` / `ABC` key)
- Auto-switches to the number layout in number/datetime fields
- Toggle shift (`⇧`), one-shot shift (long-press), auto-capitalize after `. ! ?`
- Backspace with long-press auto-repeat
- Enter key respects the field's action (`Done` / `Go` / `Send` / `Next` …)
- Haptic feedback + optional key sound (toggles in the app)
- Light / dark / system theme (applied live, no rebuild)
- No runtime permissions required

## Project structure

```
lib/main.dart                     Flutter settings app + MethodChannel
test/widget_test.dart             Smoke test for the settings screen
android/app/src/main/
├── AndroidManifest.xml           Declares the IME <service> + BIND_INPUT_METHOD
├── kotlin/com/oneliton/keyboard/
│   ├── MainActivity.kt           Flutter host activity (channel: oneliton/keyboard)
│   ├── KeyboardService.kt        The IME: layout, key handling, text commit
│   ├── KeyView.kt                Rounded key widget with pressed state
│   └── Palette.kt                Light/dark colors
└── res/
    ├── xml/method.xml            IME metadata + English subtype
    ├── values/strings.xml        App + IME labels
    ├── values/styles.xml         Flutter launch/normal themes
    └── drawable/launch_background.xml
```

## Building

**Prereqs:** Flutter stable (3.22+ recommended), Android SDK, JDK 17, and a
physical device or emulator (API 24+). The IME is far easier to test on a real
phone.

```bash
# 1. Restore the standard Flutter/Android scaffolding that is intentionally
#    not checked in (Gradle files, wrapper, launcher icons, debug manifests).
#    It creates only MISSING files — the custom IME files above are untouched.
flutter create . --org com.oneliton --project-name keyboard

# 2. Get dependencies
flutter pub get

# 3. Build
flutter build apk --debug      # or --release with signing config
```

> If you ever change the org/application id, keep it in sync in three places:
> the `--org` flag above, `android/app/src/main/res/xml/method.xml`
> (`android:settingsActivity`) and `MainActivity.kt` (channel class path).

## Using the keyboard

1. Open the app → **Enable keyboard** → toggle **OneLiton Keyboard** on.
2. Focus any text field in any app.
3. Open the keyboard switcher (⌨ icon / long-press the field) → pick
   **OneLiton Keyboard**.
4. Tweak haptics/sound/theme in the app — changes apply the next time the
   keyboard opens.

## How the keyboard inserts text

`KeyboardService` extends `InputMethodService`:

| Concern | API used |
|---|---|
| Key grid | `onCreateInputView()` returns a `LinearLayout` of `KeyView`s |
| Insert a character | `currentInputConnection.commitText("a", 1)` |
| Backspace | `deleteSurroundingText(1, 0)` (repeat via `Handler`) |
| Enter | `sendDefaultEditorAction(true)`, fallback to raw `KEYCODE_ENTER` |
| Field type detection | `onStartInputView(EditorInfo)` (`TYPE_CLASS_NUMBER`, `…_PASSWORD`) |
| Haptics | `performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)` |

## Customizing

- **Add a key / row** — edit `rebuild()` / the row builders in
  `KeyboardService.kt`; each key is one `makeKey(label, weight) { … }` call.
- **Colors** — `Palette.kt` (light + dark), corner radius and sizing in
  `makeKey()`.
- **More languages** — add `<subtype>` entries in `res/xml/method.xml` and
  branch layouts on `onCurrentInputMethodSubtypeChanged` (roadmap).

## Roadmap

- [ ] Candidates/suggestion strip (on-the-fly dictionary)
- [ ] Emoji page
- [ ] Additional language subtypes (Bengali, Hindi, …)
- [ ] Clipboard + swipe actions
- [ ] Custom themes in the app

## Troubleshooting

| Symptom | Fix |
|---|---|
| Keyboard not in the list | Make sure the APK installed successfully and you look under **Languages & input → On-screen keyboard** (not a different settings page) |
| `flutter build` fails on Gradle | Re-run step 1 (`flutter create .`) after a major Flutter upgrade, then build |
| Settings changes don't apply | Kill and reopen the keyboard (settings are read on each `onStartInputView`) |
| IME crashes on old devices | minSdk follows the Flutter default (24 / Android 7.0+); older devices aren't supported |

## References

- [Android: Creating an Input Method](https://developer.android.com/guide/topics/text/creating-input-method)
- [InputMethodService reference](https://developer.android.com/reference/android/inputmethodservice/InputMethodService)
- Example projects: [my-flutter-ime-app](https://github.com/fengyuemoo/my-flutter-ime-app), [flutterIME](https://github.com/ziadaburas/flutterIME), [KeyFlow-IME](https://github.com/anuragkanojiya1/KeyFlow-IME)
