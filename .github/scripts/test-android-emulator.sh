#!/usr/bin/env bash
# Android emulator smoke test:
# install -> launch -> verify process -> exercise playback FGS lifecycle while screen is off
# -> stop service -> uninstall -> verify cleanup.
# Expects env var: APK_PATH (path to the signed APK)
# Must be run inside android-emulator-runner.
set -euo pipefail

APK_PATH="${APK_PATH:?APK_PATH is required}"
PACKAGE="com.apir.gemacast"
SERVICE="$PACKAGE/.GemaCastService"

cleanup_playback_service() {
  adb shell am start-service -n "$SERVICE" -a SYNC_STOPPED >/dev/null 2>&1 || true
}
trap cleanup_playback_service EXIT

service_dump() {
  adb shell dumpsys activity services "$PACKAGE" 2>/dev/null || true
}

assert_foreground_service() {
  local phase="$1"
  local dump
  dump="$(service_dump)"
  if ! printf '%s\n' "$dump" | grep -q "GemaCastService"; then
    echo "FAIL: GemaCastService not present during $phase"
    printf '%s\n' "$dump" | tail -80
    exit 1
  fi
  if ! printf '%s\n' "$dump" | grep -Eiq "isForeground=true|foregroundId=1"; then
    echo "FAIL: GemaCastService is not reported as foreground during $phase"
    printf '%s\n' "$dump" | tail -100
    exit 1
  fi
  echo "PASS: media-playback foreground service remains active during $phase"
}

echo "=== Emulator booted ==="
adb install -t --no-streaming "$APK_PATH"
echo "PASS: APK installed successfully"

adb shell am start -n "$PACKAGE/.MainActivity"
echo "Activity started"
sleep 10

PID="$(adb shell pidof "$PACKAGE" || true)"
if [ -n "$PID" ]; then
  echo "PASS: App is running (PID $PID)"
else
  echo "FAIL: App process not found"
  adb logcat -d -t 80 '*:E' 2>/dev/null | grep -i "gemacast\|fatal\|crash" || true
  exit 1
fi

ACTIVITY_INFO="$(adb shell dumpsys activity activities 2>/dev/null | grep "$PACKAGE" | head -5 || true)"
if [ -n "$ACTIVITY_INFO" ]; then
  echo "PASS: Activity found in activity stack"
else
  echo "WARN: Activity not found in activity stack"
fi

# Exercise the exact native service state-sync path used by Rust after a successful
# connect. This validates Android's mediaPlayback FGS, MediaSession, Wi-Fi and CPU
# lock acquisition without pretending that a PC audio sender is connected.
adb shell am start-foreground-service -n "$SERVICE" -a SYNC_PLAYING
sleep 3
assert_foreground_service "screen-on playback"

# MainActivity releases its discovery multicast lock when it pauses. While the
# foreground playback service is active it must own a separate lock, so mDNS
# and presence multicast are still receivable after the app leaves the screen.
assert_streaming_multicast_lock() {
  local phase="$1"
  local wifi_dump
  wifi_dump="$(adb shell dumpsys wifi 2>/dev/null || true)"
  if printf '%s\n' "$wifi_dump" | grep -Fq "GemaCast::StreamingMulticastLock"; then
    echo "PASS: playback service holds Wi-Fi multicast lock during $phase"
  else
    echo "FAIL: playback service multicast lock not present during $phase"
    printf '%s\n' "$wifi_dump" | tail -120
    exit 1
  fi
}
assert_streaming_multicast_lock "screen-on playback"

# A service that only survives while the Activity is visible is not sufficient.
adb shell input keyevent 223 # KEYCODE_SLEEP
sleep 5
assert_foreground_service "screen-off playback"
assert_streaming_multicast_lock "screen-off playback"

# Pausing releases CPU and performance locks but must preserve multicast reception
# so an offline/readdressed PC can still be discovered while the session is resumable.
adb shell am start-foreground-service -n "$SERVICE" -a SYNC_PAUSED
sleep 3
assert_foreground_service "screen-off paused session"
assert_streaming_multicast_lock "screen-off paused session"

adb shell input keyevent 224 # KEYCODE_WAKEUP
sleep 2

# Release locks and remove the FGS notification through the normal SYNC_STOPPED path.
cleanup_playback_service
sleep 3
dump="$(service_dump)"
if printf '%s\n' "$dump" | grep -q "isForeground=true"; then
  echo "FAIL: playback foreground service remained active after SYNC_STOPPED"
  printf '%s\n' "$dump" | tail -100
  exit 1
fi
WIFI_DUMP="$(adb shell dumpsys wifi 2>/dev/null || true)"
if printf '%s\n' "$WIFI_DUMP" | grep -Fq "GemaCast::StreamingMulticastLock"; then
  echo "FAIL: playback service leaked its multicast lock after SYNC_STOPPED"
  printf '%s\n' "$WIFI_DUMP" | tail -120
  exit 1
fi
echo "PASS: foreground service and its multicast lock stopped cleanly"
trap - EXIT

adb shell pm uninstall "$PACKAGE"
echo "PASS: APK uninstalled"

STILL_INSTALLED="$(adb shell pm list packages 2>/dev/null | grep "$PACKAGE" || true)"
if [ -z "$STILL_INSTALLED" ]; then
  echo "PASS: Package fully removed"
else
  echo "FAIL: Package still listed after uninstall"
  exit 1
fi

echo ""
echo "All Android APK and foreground-service checks passed"
