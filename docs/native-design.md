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
