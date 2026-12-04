#!/usr/bin/env bash
# Emulator smoke test: install, open YouTube Ultra twice (cold start + return from home), fail on any crash of app.paradox.youtube.
set -uo pipefail
APK="$1"; PKG=app.paradox.youtube
adb install -r -g "$APK" || { echo "install failed"; exit 1; }
adb logcat -c
adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 >/dev/null
sleep 30
adb shell input keyevent KEYCODE_HOME; sleep 3
adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 >/dev/null
sleep 15
adb shell pidof $PKG && echo "app is running" || echo "app is NOT running"
adb logcat -d > logcat.txt
grep -n -E "YouTubeUltra|ParadoxGuard|ParadoxMicroG" logcat.txt | head -40
if grep -q -E "FATAL EXCEPTION|Process: $PKG" logcat.txt && grep -A40 "FATAL EXCEPTION" logcat.txt | grep -q "$PKG"; then
  echo "=== CRASH ==="; grep -A60 "FATAL EXCEPTION" logcat.txt | head -120; exit 1; fi
adb shell pidof $PKG >/dev/null || { echo "=== app not running, no Java crash found; native / ANR lines:"; grep -E -i "$PKG|DEBUG|libc|ANR" logcat.txt | tail -60; exit 1; }
echo "smoke test passed: no crash"
