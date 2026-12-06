#!/usr/bin/env bash
# Debug-build Android emulator acceptance:
# install -> app-owned FGS start -> multicast lock -> screen-off -> paused-session
# lock continuity -> stop and lock release -> uninstall.
# Expects APK_PATH and must run inside android-emulator-runner.
set -euo pipefail

APK_PATH="${APK_PATH:?APK_PATH is required}"
PACKAGE="com.apir.gemacast"
DEBUG_ACTION="$PACKAGE.DEBUG_PLAYBACK_SERVICE"

service_dump() {
  adb shell dumpsys activity services "$PACKAGE" 2>/dev/null || true
}

send_debug_service_action() {
  local action="$1"
  adb shell am start -W -n "$PACKAGE/.MainActivity" \
    -a "$DEBUG_ACTION" --es audioGoPlaybackAction "$action"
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
    echo "FAIL: playback FGS not active during $phase"
    printf '%s\n' "$dump" | tail -100
    exit 1
  fi
  echo "PASS: playback foreground service active during $phase"
}

assert_streaming_multicast_lock() {
  local phase="$1"
  local wifi_dump
  wifi_dump="$(adb shell dumpsys wifi 2>/dev/null || true)"
  if printf '%s\n' "$wifi_dump" | grep -Fq "GemaCast::StreamingMulticastLock"; then
    echo "PASS: streaming multicast lock held during $phase"
  else
    echo "FAIL: streaming multicast lock missing during $phase"
    printf '%s\n' "$wifi_dump" | tail -120
    exit 1
  fi
}

cleanup() {
  adb shell input keyevent 224 >/dev/null 2>&1 || true
  send_debug_service_action "SYNC_STOPPED" >/dev/null 2>&1 || true
}
trap cleanup EXIT

echo "=== Android API 31 x86_64 emulator booted ==="
adb install -t --no-streaming "$APK_PATH"
echo "PASS: debug APK installed"

# Launch the exported Activity with a DEBUG-only intent. It starts its own
# non-exported playback service from the application UID; production builds do
# not contain an active test hook (BuildConfig.DEBUG is false).
send_debug_service_action "SYNC_PLAYING" >/dev/null
sleep 10

PID="$(adb shell pidof "$PACKAGE" || true)"
if [ -z "$PID" ]; then
  echo "FAIL: app process not found"
  adb logcat -d -t 100 '*:E' 2>/dev/null | grep -i "gemacast\|fatal\|crash" || true
  exit 1
fi
echo "PASS: app process alive (PID $PID)"
assert_foreground_service "screen-on playback"
assert_streaming_multicast_lock "screen-on playback"

# Pause while the Activity is still foreground. The service must retain its
# discovery multicast lock even though CPU/Wi-Fi performance locks are released.
send_debug_service_action "SYNC_PAUSED" >/dev/null
sleep 3
assert_foreground_service "screen-on paused session"
assert_streaming_multicast_lock "screen-on paused session"

# The Activity now leaves the foreground and releases its own discovery lock.
adb shell input keyevent 223 # KEYCODE_SLEEP
sleep 5
assert_foreground_service "screen-off paused session"
assert_streaming_multicast_lock "screen-off paused session"

# Wake, then use the same app-owned path to stop the session and release the lock.
adb shell input keyevent 224 # KEYCODE_WAKEUP
sleep 2
send_debug_service_action "SYNC_STOPPED" >/dev/null
sleep 3

dump="$(service_dump)"
if printf '%s\n' "$dump" | grep -q "isForeground=true"; then
  echo "FAIL: playback FGS remained active after stop"
  printf '%s\n' "$dump" | tail -100
  exit 1
fi
wifi_dump="$(adb shell dumpsys wifi 2>/dev/null || true)"
if printf '%s\n' "$wifi_dump" | grep -Fq "GemaCast::StreamingMulticastLock"; then
  echo "FAIL: service multicast lock leaked after stop"
  printf '%s\n' "$wifi_dump" | tail -120
  exit 1
fi
echo "PASS: FGS and multicast lock stopped cleanly"

adb shell pm uninstall "$PACKAGE"
echo "PASS: APK uninstalled"
if adb shell pm list packages 2>/dev/null | grep -q "$PACKAGE"; then
  echo "FAIL: package remained after uninstall"
  exit 1
fi
trap - EXIT
echo "All Android FGS and multicast lifecycle checks passed"
