#!/usr/bin/env bash
set -euo pipefail

APK_PATH="${APK_PATH:?APK_PATH must point to the Universal APK}"
PACKAGE="com.apir.gemacast"
COMPONENT="${PACKAGE}/.MainActivity"
INSTALLED=0

cleanup() {
  if [[ "$INSTALLED" == "1" ]]; then
    adb shell pm uninstall "$PACKAGE" >/dev/null 2>&1 || true
  fi
}
trap cleanup EXIT

if [[ ! -f "$APK_PATH" ]]; then
  echo "::error::APK not found: $APK_PATH"
  exit 1
fi

adb wait-for-device
echo "Installing Android debug APK: $APK_PATH"
if ! adb install -t --no-streaming "$APK_PATH"; then
  echo "::error::adb install failed"
  adb logcat -d -t 200 || true
  exit 1
fi
INSTALLED=1

echo "Launching $COMPONENT"
START_OUTPUT="$(adb shell am start -W -n "$COMPONENT" 2>&1 || true)"
printf '%s\n' "$START_OUTPUT"
if ! printf '%s\n' "$START_OUTPUT" | tr -d '\r' | grep -q "Status: ok"; then
  echo "::error::MainActivity did not report a successful launch"
  adb logcat -d -t 200 || true
  exit 1
fi

sleep 10

PID="$(adb shell pidof "$PACKAGE" 2>/dev/null | tr -d '\r' || true)"
if [[ -z "$PID" ]]; then
  echo "::error::Android app process is not running after launch"
  adb logcat -d -t 200 || true
  exit 1
fi
echo "PASS: Android app process is running (PID $PID)"

ACTIVITY_INFO="$(adb shell dumpsys activity activities 2>/dev/null | tr -d '\r' | grep -F "$COMPONENT" || true)"
if [[ -z "$ACTIVITY_INFO" ]]; then
  echo "::error::MainActivity was not found in the Android activity stack"
  adb shell dumpsys activity activities || true
  adb logcat -d -t 200 || true
  exit 1
fi
echo "PASS: MainActivity is present in the Android activity stack"
printf '%s\n' "$ACTIVITY_INFO" | head -5

echo "Uninstalling test APK"
adb uninstall "$PACKAGE"
INSTALLED=0
trap - EXIT
if adb shell pm list packages | tr -d '\r' | grep -Fxq "package:$PACKAGE"; then
  echo "::error::Android package remains installed after uninstall"
  exit 1
fi
echo "PASS: Android APK uninstall and package cleanup verified"
