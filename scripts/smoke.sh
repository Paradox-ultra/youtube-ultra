#!/usr/bin/env bash
# Emulator smoke test: install, open YouTube Ultra (cold start + return from home) and report how it ends.
# usage: smoke.sh <apk> [label]   exit 1 if the app dies
set -uo pipefail
APK="$1"; L="${2:-build}"; PKG=app.paradox.youtube
adb uninstall $PKG >/dev/null 2>&1 || true
adb install -r -g "$APK" || { echo "[$L] install failed"; exit 1; }
adb logcat -c
adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 >/dev/null
sleep 30
adb shell input keyevent KEYCODE_HOME; sleep 3
adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 >/dev/null
sleep 15
adb logcat -d > "logcat-$L.txt"; adb logcat -d -b crash > "crash-$L.txt" 2>/dev/null || true
echo "===== [$L] crash buffer"; head -150 "crash-$L.txt"
echo "===== [$L] app deaths / errors"
grep -n -E "am_crash|am_proc_died|Process $PKG|has died|Force finishing|FATAL|AndroidRuntime|DEBUG   :|Abort message|signal [0-9]+|ANR in|Fatal signal|lowmemorykiller|am_kill" "logcat-$L.txt" | head -60
for pid in $(grep -o -E "Start proc [0-9]+:$PKG" "logcat-$L.txt" | grep -o -E "[0-9]+" | head -3); do
  echo "===== [$L] last E/F/W lines of pid $pid"; grep -E "^\S+ \S+ +$pid +[0-9]+ [EFW] " "logcat-$L.txt" | tail -40; done
if adb shell pidof $PKG >/dev/null; then echo "[$L] RESULT: app is running"; exit 0; else echo "[$L] RESULT: app is NOT running"; exit 1; fi
