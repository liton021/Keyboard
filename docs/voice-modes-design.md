# Voice modes and system navigation

One microphone starts the selected mode. A small `Record / Live` control next
to it makes the choice visible before audio starts. Record keeps the existing
record-then-Send workflow; Live opens the transcription WebSocket immediately
and streams PCM while showing text above the keys. A checkmark ends Live and
inserts its completed transcript. Cancel discards uninserted text in both modes.

```text
  settings    ready / model         Record [Live]    mic
  cancel      live transcript preview                done
  keys
  spacebar and bottom controls
  reserved area for Android keyboard-hide / switcher controls
```

Keep the existing neutral dark panel `#1D2025`, letter surface `#34373D`, Jade
active surface `#8ED8C7`, text `#E3E5E9`, and corresponding light palette.
Keyboard mode text uses the existing Android sans-serif at 13 sp. Settings keep
Hind Siliguri. No second microphone or new decorative toolbar is needed: the
mode choice directly resolves the ambiguity in the user's screenshots.

Mode filtering happens before chain limits and cooldown handling, so Live can
select a Live model listed after several file models. Record uses file models;
Live uses Live models. Failed attempts retry only within the selected mode.
Disabled models remain disabled until the user explicitly enables one. A
disabled Live model offers `Enable & use Live` beside its status rather than
hiding the recovery action in an overflow menu. The mode is saved on-device.

The previous 24 dp bottom minimum was too short for the system's gesture-mode
IME controls on the user's phone. Reserve at least a 48 dp control row plus
8 dp separation, increasing it for larger reported navigation insets. Read
fresh root insets when the IME opens as well as during inset dispatch.

Verification runs only in GitHub Actions: mode persistence and isolated chain
planning, WebSocket audio arriving before Done, no upload before Send in Record,
enable/select a previously skipped Live model, and screenshots with Android 36
gesture navigation as well as the existing API 24/36 functional checks.
