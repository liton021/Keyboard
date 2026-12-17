# Compact keyboard layout

This describes the shipped `2026.12.17.3` layout. The next revision's measured
targets and suggestion/personalization design are recorded in the
[Bengali implementation plan](keyboard-personalization-plan.bn.md).

The user's Gboard screenshot is the visual reference for this revision: a
permanent number row, compact rectangular key boxes with soft corners, even
gaps, a centered home row, wider shift/backspace keys, and a broad rectangular
spacebar. The two terminal shortcut rows above Gboard belong to Termux.

## Tokens

Dark keyboard: panel `#1D2025`, letters `#34373D`, function keys `#3D4857`,
text `#E3E5E9`, Jade action `#8ED8C7`, pressed letters `#4A4F58`.
Light keyboard: panel `#E7E9EE`, letters `#FAFAFC`, function keys `#D4DCE7`,
text `#22262D`, Jade action `#C3EADF`, pressed letters `#D7DEE8`.

Android sans-serif sets key labels at 22 sp, numbers at 18 sp, and language
labels at 14 sp. Bengali uses Android script shaping. Existing bundled Hind
Siliguri remains the settings app typeface. Shapes and tone group the keys;
no outlined boxes or elevated shadows compete with the text.

## Layout

All rows share the same outside edges. Ten equal columns set the number and
top-letter rows; the nine-key home row is centered by half a column. Shift and
backspace are each one and a half columns. Small 4 dp horizontal gutters and
6 dp visible vertical gaps form a regular grid (4 dp key inset plus 2 dp between
rows). Letter rows are 44 dp tall, the number row
38 dp, and the bottom row 48 dp. Main key corners are 6 dp. Only the symbol
switch and return retain capsule-shaped ends.

Both symbol pages occupy the same grid height as the number-and-letter page.
Their three rows share that height evenly, keeping the spacebar, toolbar and
editor in place while switching pages.
The bottom strip reserves at least a 48 dp system-control row plus 8 dp of
separation, growing for larger Android navigation insets. Gesture navigation
can report less space than the system IME buttons occupy, so relying on the
reported inset or the previous 24 dp minimum could leave keys under those
buttons. Insets are refreshed when the keyboard opens and during dispatch.

```text
  settings        suggestions / voice         microphone
  1   2   3   4   5   6   7   8   9   0
  q   w   e   r   t   y   u   i   o   p
    a   s   d   f   g   h   j   k   l
  shift  z   x   c   v   b   n   m  delete
  ?123   ,   globe    English / বাংলা    .   return
```

Compared with the earlier tall pill keys, this gives a larger spacebar, clearer
key boundaries, fewer tiny number hints, and more usable editor space. Comma
is directly accessible; its long press retains the future emoji placeholder.
The normal letter long presses still enter numbers, and Bengali digit long
presses are retained on the visible number row.

## Brief review and verification

The user's reference takes precedence over an unrelated new visual direction.
The compact geometry follows it closely; the existing Jade action color keeps
Lipiswar's identity. No inactive clipboard/translation buttons are added to
imitate Gboard's toolbar. The visible keyboard consists only of implemented
actions, plus the already documented future emoji placeholder on a long press.

Timing changes are described in [typing performance](typing-performance.md).
Builds, functional tests and light/dark/voice screenshots are produced in
GitHub Actions; geometry and typing must be reviewed from those device outputs.
