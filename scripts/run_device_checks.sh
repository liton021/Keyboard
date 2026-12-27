#!/usr/bin/env bash
set -euo pipefail
API_LEVEL="$1"
EVIDENCE="$RUNNER_TEMP/device-evidence"
RECORDING_DONE="$RUNNER_TEMP/recording-pulled-api-${API_LEVEL}"
mkdir -p "$EVIDENCE"
finish_recording() {
  [ "${CI_SCREENRECORD:-0}" = 1 ] || return 0
  [ -f "$RECORDING_DONE" ] && return 0
  # Give screenrecord time to finalize the MP4 (moov atom) after SIGINT.
  adb shell pkill -2 screenrecord >/dev/null 2>&1 || true
  sleep 3
  adb pull /sdcard/native-preview.mp4 "$EVIDENCE/api-${API_LEVEL}-preview.mp4" >> "$EVIDENCE/screenrecord-api-${API_LEVEL}.log" 2>&1 || true
  touch "$RECORDING_DONE"
}
collect() {
  adb logcat -d > "$EVIDENCE/logcat-api-${API_LEVEL}.txt" || true
  adb logcat -b events -d -s am_anr am_crash > "$EVIDENCE/system-anrs-api-${API_LEVEL}.txt" || true
  local preview_root="$RUNNER_TEMP/device-previews" previews="$RUNNER_TEMP/device-previews/previews"
  mkdir -p "$preview_root"
  adb pull /sdcard/Android/data/com.example.keyboard/files/Pictures/previews "$preview_root/" || true
  if [ -d "$previews" ]; then
    for image in "$previews/"*.png; do
      if [ -f "$image" ]; then cp "$image" "$EVIDENCE/api-${API_LEVEL}-$(basename "$image")"; fi
    done
    for report in "$previews/"*.json; do
      if [ -f "$report" ]; then cp "$report" "$EVIDENCE/api-${API_LEVEL}-$(basename "$report")"; fi
    done
    for report in "$previews/"*.xml "$previews/"*.txt; do
      if [ -f "$report" ]; then cp "$report" "$EVIDENCE/api-${API_LEVEL}-$(basename "$report")"; fi
    done
  fi
  if [ ! -f "$EVIDENCE/api-${API_LEVEL}-last-screen.png" ]; then
    adb exec-out screencap -p > "$EVIDENCE/api-${API_LEVEL}-last-screen.png" || true
  fi
  finish_recording
}
trap collect EXIT
adb shell wm size 1080x1920
adb shell wm density 480
adb shell settings put secure show_ime_with_hard_keyboard 1
# The emulator's Quickstep launcher occasionally ANRs under CI load; a system
# error dialog would cover the app and make every following UI assertion fail.
# Test failures and crashes are still visible through assertions and logcat.
adb shell settings put global hide_error_dialogs 1
adb install "$RUNNER_TEMP/apks/legacy-fixture.apk"
adb shell am start -W -n com.example.keyboard/.LegacySeedActivity
adb shell ime enable com.example.keyboard/.KeyboardService
adb shell ime set com.example.keyboard/.KeyboardService
adb install -r "$RUNNER_TEMP/apks/lipiswar-debug.apk"
adb install -r "$RUNNER_TEMP/apks/lipiswar-tests.apk"
adb install -r "$RUNNER_TEMP/apks/content-fixture.apk"
adb shell pm grant com.example.keyboard android.permission.RECORD_AUDIO
adb logcat -c
# Keep the software GPU free for SystemUI/IME tests. Preview video is opt-in.
if [ "${CI_SCREENRECORD:-0}" = 1 ]; then
  adb shell screenrecord --time-limit 90 /sdcard/native-preview.mp4 > "$EVIDENCE/screenrecord-api-${API_LEVEL}.log" 2>&1 &
fi
run_tests() {
  local classes="$1" report="$2"
  adb shell am instrument -w -r -e class "$classes" com.example.keyboard.test/androidx.test.runner.AndroidJUnitRunner | tee "$report"
  grep -q '^OK (' "$report"
  if grep -q 'FAILURES!!!\|INSTRUMENTATION_FAILED\|Process crashed' "$report"; then return 1; fi
}
run_tests com.example.keyboard.UpgradeSmokeTest "$EVIDENCE/upgrade-api-${API_LEVEL}.txt"
run_tests com.example.keyboard.NativeMigrationTest,com.example.keyboard.NativeUiTest,com.example.keyboard.PersonalKeyboardTest,com.example.keyboard.TypingPerformanceTest "$EVIDENCE/instrumentation-api-${API_LEVEL}.txt"
if [ "$API_LEVEL" -ge 30 ]; then
  adb shell cmd overlay enable-exclusive --category com.android.internal.systemui.navbar.gestural
  sleep 3
  adb shell cmd overlay list > "$EVIDENCE/navigation-overlays-api-${API_LEVEL}.txt"
  run_tests com.example.keyboard.NavigationInsetsTest "$EVIDENCE/navigation-gesture-api-${API_LEVEL}.txt"
fi
if [ "$API_LEVEL" -ge 36 ]; then
  finish_recording
  run_tests 'com.example.keyboard.ClipboardRebootTest#savePins' "$EVIDENCE/clipboard-before-reboot-api-${API_LEVEL}.txt"
  adb logcat -d > "$EVIDENCE/logcat-before-reboot-api-${API_LEVEL}.txt"
  adb logcat -b events -d -s am_anr am_crash > "$EVIDENCE/system-anrs-before-reboot-api-${API_LEVEL}.txt" || true
  adb reboot
  adb wait-for-device
  for ((attempt = 0; attempt < 90; attempt++)); do
    if adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' | grep -qx 1; then break; fi
    sleep 2
  done
  adb shell getprop sys.boot_completed | tr -d '\r' | grep -qx 1
  adb shell input keyevent KEYCODE_WAKEUP
  adb shell wm dismiss-keyguard
  run_tests 'com.example.keyboard.ClipboardRebootTest#restorePins' "$EVIDENCE/clipboard-after-reboot-api-${API_LEVEL}.txt"
fi
collect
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
