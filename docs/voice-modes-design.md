# Voice modes and system navigation

One microphone starts the selected mode. A small `Record / Live` control next
to it makes the choice visible before audio starts. Record keeps the existing
record-then-Send workflow; Live opens the transcription WebSocket immediately
and streams PCM while writing interim and final chunks directly into the active
input field as composing text. A checkmark ends Live and commits the completed
transcript in place. Cancel removes this session's live text; hiding the
keyboard or leaving the editor keeps the words already visible. In Record mode,
Cancel discards the pending recording or result without inserting text.
Editors that reject composing fall back to the toolbar preview until final
commit.

```text
  settings    ready / model         Record [Live]    mic
  cancel      ● Live · 0:05 / 3:00                   done
  keys
  spacebar and bottom controls
  reserved area for Android keyboard-hide / switcher controls
```

Transcripts now live where the cursor is, so the user does not have to watch a
separate preview in the keyboard chrome while speaking. The toolbar keeps only
connection/elapsed status and failure guidance.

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
planning, direct editor composing/replace/finish/cancel/keep behavior, interim
text appearing in the editor before ✓, WebSocket audio arriving before ✓, no
upload before Send in Record, Cancel restoring previous field text, hiding the
keyboard keeping visible text, enabling a previously skipped Live model, and
screenshots with Android 36 gesture navigation as well as the existing API
24/36 functional checks.
