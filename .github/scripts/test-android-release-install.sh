#!/usr/bin/env bash
# Signed release APK install/launch/uninstall smoke test only.
# Foreground-service lifecycle is tested separately on the debuggable x86_64 APK.
set -euo pipefail
APK_PATH="${APK_PATH:?APK_PATH is required}"
PACKAGE="com.apir.gemacast"

adb install -t --no-streaming "$APK_PATH"
echo "PASS: signed APK installed"
adb shell am start -n "$PACKAGE/.MainActivity"
sleep 10

PID="$(adb shell pidof "$PACKAGE" || true)"
if [ -z "$PID" ]; then
  echo "FAIL: app process not found"
  adb logcat -d -t 100 '*:E' 2>/dev/null | grep -i "gemacast\|fatal\|crash" || true
  exit 1
fi
echo "PASS: signed app process alive (PID $PID)"

ACTIVITY_INFO="$(adb shell dumpsys activity activities 2>/dev/null | grep "$PACKAGE" | head -5 || true)"
if [ -n "$ACTIVITY_INFO" ]; then
  echo "PASS: Activity present in task stack"
else
  echo "FAIL: Activity not found in task stack"
  exit 1
fi

adb shell pm uninstall "$PACKAGE"
if adb shell pm list packages 2>/dev/null | grep -q "$PACKAGE"; then
  echo "FAIL: package remained after uninstall"
  exit 1
fi
echo "PASS: signed APK uninstall and cleanup"
