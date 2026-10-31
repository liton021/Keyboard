#!/usr/bin/env bash
#
# Runs the pure-JVM keyboard layout regressions (shift labels + row alignment).
# Requires `kotlinc` and `java` on PATH (or KOTLINC / JAVA overrides).
#
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
KOTLINC="${KOTLINC:-kotlinc}"
JAVA="${JAVA:-java}"
OUT="$(mktemp -d)"
trap 'rm -rf "$OUT"' EXIT

"$KOTLINC" \
  "$ROOT/android/app/src/main/kotlin/com/example/keyboard/KeyboardLayout.kt" \
  "$ROOT/test/keyboard/KeyboardLayoutTest.kt" \
  -include-runtime -d "$OUT/keyboard-layout-tests.jar"

"$JAVA" -jar "$OUT/keyboard-layout-tests.jar"
