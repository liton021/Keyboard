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
adb shell settings put secure show_ime_with_hard_keyboard 1
adb install "$RUNNER_TEMP/apks/legacy-fixture.apk"
adb shell am start -W -n com.example.keyboard/.LegacySeedActivity
adb shell ime enable com.example.keyboard/.KeyboardService
adb shell ime set com.example.keyboard/.KeyboardService
adb install -r "$RUNNER_TEMP/apks/lipiswar-debug.apk"
adb install -r "$RUNNER_TEMP/apks/lipiswar-tests.apk"
adb shell pm grant com.example.keyboard android.permission.RECORD_AUDIO
adb logcat -c
adb shell screenrecord --time-limit 90 /sdcard/native-preview.mp4 > "$EVIDENCE/screenrecord-api-${API_LEVEL}.log" 2>&1 &
run_tests() {
  local classes="$1" report="$2"
  adb shell am instrument -w -r -e class "$classes" com.example.keyboard.test/androidx.test.runner.AndroidJUnitRunner | tee "$report"
  grep -q '^OK (' "$report"
  if grep -q 'FAILURES!!!\|INSTRUMENTATION_FAILED\|Process crashed' "$report"; then return 1; fi
}
run_tests com.example.keyboard.UpgradeSmokeTest "$EVIDENCE/upgrade-api-${API_LEVEL}.txt"
run_tests com.example.keyboard.NativeMigrationTest,com.example.keyboard.NativeUiTest "$EVIDENCE/instrumentation-api-${API_LEVEL}.txt"
collect
adb shell pkill -2 screenrecord || true
adb pull /sdcard/native-preview.mp4 "$EVIDENCE/api-${API_LEVEL}-preview.mp4" || true
adb shell am force-stop com.example.keyboard
adb shell pm clear com.example.keyboard
run_tests com.example.keyboard.FreshInstallSmokeTest "$EVIDENCE/fresh-install-api-${API_LEVEL}.txt"
# Capture a large-font home screen from the actual native Activity.
adb shell settings put system font_scale 1.3
adb shell am force-stop com.example.keyboard
adb shell am start -W -n com.example.keyboard/.MainActivity
adb shell uiautomator dump /sdcard/window.xml
adb exec-out screencap -p > "$EVIDENCE/api-${API_LEVEL}-home-large-font.png"
adb shell settings put system font_scale 1.0
