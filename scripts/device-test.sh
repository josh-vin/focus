#!/usr/bin/env bash
# Runs the on-device tests on the connected phone or emulator. Use a spare one: it changes system settings.
set -uo pipefail
cd "$(dirname "$0")/.."
PKG=io.jvinnce.focus
OUT=device-test-output
mkdir -p "$OUT"

adb install -r -g app/build/outputs/apk/debug/app-debug.apk || exit 1
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk || exit 1

# What a person switches on by hand during setup
adb shell dpm set-active-admin --user 0 "$PKG/.guard.FocusDeviceAdmin"
adb shell cmd notification allow_listener "$PKG/$PKG.notify.FocusNotificationListener"
adb shell appops set "$PKG" ACTIVATE_VPN allow
adb shell appops get "$PKG" ACTIVATE_VPN
adb shell cmd role add-role-holder android.app.role.HOME "$PKG"
adb shell dumpsys deviceidle whitelist "+$PKG"
adb shell settings put secure enabled_accessibility_services "$PKG/$PKG.guard.FocusAccessibilityService"
adb shell settings put secure accessibility_enabled 1

adb logcat -c
timeout 1200 adb shell am instrument -w --no-window-animation \
  "$PKG.test/androidx.test.runner.AndroidJUnitRunner" | tee "$OUT/result.txt"
adb logcat -d > "$OUT/logcat.txt"
adb exec-out run-as "$PKG" tar c -C files test-output 2>/dev/null | tar x -C "$OUT" 2>/dev/null
adb shell dumpsys accessibility > "$OUT/accessibility.txt"

echo "---- test notes ----"
grep -E "FocusTest|FocusVpn|Focus.*W " "$OUT/logcat.txt" | head -100

grep -q '^OK (' "$OUT/result.txt" && exit 0
echo "---- accessibility ----"
head -60 "$OUT/accessibility.txt"
echo "---- log ----"
grep -E "io.jvinnce.focus|AccessibilityManager|AndroidRuntime|FATAL" "$OUT/logcat.txt" | head -400
echo "---- last windows ----"
for f in "$OUT"/test-output/windows-*.txt; do echo "== $f"; head -c 3000 "$f"; done
exit 1
