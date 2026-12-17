# Native settings design

The product is an English/Bengali keyboard with optional dictation. Its main
app helps a person enable the keyboard, try typing, and manage their own AI keys.

The native migration keeps Jade: ink #101828, secondary ink #475467, canvas
#F7F8FA, white surfaces, jade #0E6E62 and pale jade #E3F2EE. Dark counterparts
use #0B0F16 / #151B24 with readable #B6C2D2 helper text and #57D9BF actions.
Hind Siliguri sets both scripts, with 32/26/22/17/15/14/13 sp text roles.

Pages are left aligned with 20 dp insets and a readable maximum width. Setup is
a short sequence (enable, select, try); AI rows are numbered because priority
is a sequence. Voice configuration and keyboard preferences have separate
destinations rather than one very long settings wall.

    Lipiswar                         লিপিস্বর
    Type in two languages. Speak in your own.
    [ Enable / select keyboard               ]
    [ Try typing here                        ]
    English + বাংলা              Voice setup
    ------------------------------------------
         Home          Voice          Keyboard

Only readiness, active controls and the dictation route use jade. Surface
grouping serves related decisions; no decorative gradients or automatic motion.
Before implementation the plan was checked against the migration brief: reuse
the familiar geometry and palette, give the AI sequence its own page, and keep
permission and provider details next to the action they affect. Review actual
emulator screenshots in GitHub Actions for contrast, wrapping and touch targets.

The subsequent keyboard revision follows the user's Gboard reference with a
compact number row, softly rounded rectangular keys, regular gutters and a
wider spacebar. The app keeps the settings colors above; the IME uses quieter
neutral surfaces with pale Jade actions. Exact tokens and geometry are in
[keyboard layout reference](keyboard-layout-reference.md).

Press feedback is immediate. Typing avoids repeated editor queries when Android
confirms the composing range and coalesces suggestion refreshes on a frame.
[Typing performance](typing-performance.md) records measured handler times and
the limits of the emulator benchmark.

Gemini Transcribe Live streams microphone PCM and writes the in-progress text
directly into the active editor as composing text, so speech appears in the
input field rather than staying in the keyboard toolbar. The single microphone
has a visible Record/Live mode choice; ✓ finishes Live and commits the completed
transcript in place, while Record retains Send. Cancel removes this session's
live text; hiding the keyboard or leaving the editor keeps the visible words.
Connection progress and failure remain visible in the toolbar, and
retry/fallback stays within the selected mode using only the current recording.
If an editor rejects composing, the toolbar preview remains as the fallback
until the final transcript is committed. See
[voice mode design](voice-modes-design.md) for selection and system-button spacing.
