#!/usr/bin/env bash
set -euo pipefail
API_LEVEL="$1"
EVIDENCE="$RUNNER_TEMP/device-evidence"
mkdir -p "$EVIDENCE"
collect() {
  adb logcat -d > "$EVIDENCE/logcat-api-${API_LEVEL}.txt" || true
  adb pull /sdcard/Android/data/com.example.keyboard/files/Pictures/previews "$RUNNER_TEMP/device-previews" || true
  if [ -d "$RUNNER_TEMP/device-previews" ]; then
    for image in "$RUNNER_TEMP/device-previews/"*.png; do
      if [ -f "$image" ]; then cp "$image" "$EVIDENCE/api-${API_LEVEL}-$(basename "$image")"; fi
    done
  fi
  adb exec-out screencap -p > "$EVIDENCE/api-${API_LEVEL}-last-screen.png" || true
}
trap collect EXIT
adb shell wm size 1080x1920
adb shell wm density 480
adb install -r "$RUNNER_TEMP/apks/lipiswar-debug.apk"
adb install -r "$RUNNER_TEMP/apks/lipiswar-tests.apk"
adb shell pm grant com.example.keyboard android.permission.RECORD_AUDIO
adb logcat -c
adb shell am instrument -w -r com.example.keyboard.test/androidx.test.runner.AndroidJUnitRunner | tee "$EVIDENCE/instrumentation-api-${API_LEVEL}.txt"
grep -q '^OK (' "$EVIDENCE/instrumentation-api-${API_LEVEL}.txt"
if grep -q 'FAILURES!!!\|INSTRUMENTATION_FAILED\|Process crashed' "$EVIDENCE/instrumentation-api-${API_LEVEL}.txt"; then exit 1; fi
# Capture a large-font home screen from the actual native Activity.
adb shell settings put system font_scale 1.3
adb shell am force-stop com.example.keyboard
adb shell am start -W -n com.example.keyboard/.MainActivity
adb shell uiautomator dump /sdcard/window.xml
adb exec-out screencap -p > "$EVIDENCE/api-${API_LEVEL}-home-large-font.png"
adb shell settings put system font_scale 1.0
