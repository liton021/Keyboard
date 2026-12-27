# Compact keyboard layout

This describes the `2026.12.27.1` implementation. Measured screenshot targets
and suggestion/personalization design are recorded in the
[Bengali implementation plan](keyboard-personalization-plan.bn.md).

The user's Gboard screenshot is the visual reference for this revision: a
permanent number row, compact rectangular key boxes with soft corners, even
gaps, a centered home row, wider shift/backspace keys, and a broad rectangular
spacebar. The reference images are 706 × 1568 pixels; only the keyboard panel
is used as layout input.

## Tokens

Dark keyboard: panel `#1D2025`, letters `#37383E`, function keys `#3D4857`,
text `#E3E5E9`, Jade action `#8ED8C7`, pressed letters `#4A4F58`.
Light keyboard: panel `#E7E9EE`, letters `#FAFAFC`, function keys `#D4DCE7`,
text `#22262D`, Jade action `#C3EADF`, pressed letters `#D7DEE8`.

Android sans-serif sets key labels at 22 sp, numbers at 20 sp, and language
labels at 14 sp. Bengali uses Android script shaping. Bundled Hind Siliguri
is used for suggestions, clipboard controls and settings. Shapes and tone
group the keys; outlined boxes or elevated shadows do not compete with the text.

## Layout

All rows share the same outside edges. Ten equal columns set the number and
top-letter rows; the nine-key home row is centered by half a column. Shift and
backspace are each one and a half columns. `ReferenceKeyRow` divides column
cells before applying gutters, so the home row and shift row preserve the
same letter-key width as QWERTY. Bottom cell weights are
`1.5 : 1 : 1 : 4 : 1 : 1.5`.

Dimensions are scaled from reference pixels by the available portrait width
divided by 706. The panel has 3 reference pixels of outside horizontal padding;
each cell has 4 reference pixels of inset on each side. The toolbar is 76
reference pixels tall; the number row is 79; letter and bottom rows are 84.
Key surface insets are 5 pixels above and 7/9/4 below number/letter/bottom keys.
This gives approximately 62 × 70 pixel letter surfaces and a 273 × 75 pixel
spacebar at the reference width, subject to pixel rounding. Main key corners
are 7 dp, with 8 dp for wide function keys. Only the symbol switch and return
retain capsule-shaped ends.
Landscape height scaling is capped at the equivalent of a 360 dp portrait
keyboard; columns still fill the available width.

Both symbol pages occupy the same grid height as the number-and-letter page.
Their three rows share that height evenly, keeping the spacebar, toolbar and
editor in place while switching pages.
The bottom strip reserves at least a 48 dp system-control row plus 8 dp of
separation, growing for larger Android navigation insets. Gesture navigation
can report less space than the system IME buttons occupy, so relying on the
reported inset or the previous 24 dp minimum could leave keys under those
buttons. Insets are refreshed when the keyboard opens and during dispatch.

```text
  settings  clipboard   suggestions / voice   microphone
  1   2   3   4   5   6   7   8   9   0
  q   w   e   r   t   y   u   i   o   p
    a   s   d   f   g   h   j   k   l
  shift  z   x   c   v   b   n   m  delete
  ?123   ,   globe    English / বাংলা    .   return
```

Compared with the earlier tall pill keys, this gives a larger spacebar, clearer
key boundaries, fewer tiny number hints, and more usable editor space. Comma
is directly accessible; its long press opens the full offline emoji picker.
The normal letter long presses still enter numbers, and Bengali digit long
presses are retained on the visible number row.

## Brief review and verification

The user's reference takes precedence over an unrelated new visual direction.
The compact geometry follows it closely; the existing Jade action color remains
on active controls. Clipboard and emoji panels replace the grid at the same
height. Clipboard cards use two columns with Recent/Pinned tabs and a pin
control on every card. In the suggestion row, a Jade tile marks the word as
typed. The clipboard stays within one tap, and unused slots stay blank.

Timing changes are described in [typing performance](typing-performance.md).
Builds, functional tests and light/dark/voice screenshots are produced in
GitHub Actions; geometry and typing must be reviewed from those device outputs.
