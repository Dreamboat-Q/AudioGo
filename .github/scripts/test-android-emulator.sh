#!/usr/bin/env bash
# Debug-build Android emulator acceptance:
# install -> app-owned FGS -> Recents task removal -> service continuity ->
# screen-off -> stop and lock release -> uninstall.
# Expects APK_PATH and must run inside android-emulator-runner.
set -euo pipefail

APK_PATH="${APK_PATH:?APK_PATH is required}"
PACKAGE="com.apir.gemacast"
DEBUG_ACTION="$PACKAGE.DEBUG_PLAYBACK_SERVICE"

service_dump() {
  adb shell dumpsys activity services "$PACKAGE" 2>/dev/null || true
}

APP_PID=""

dump_debug_logs() {
  echo "=== app-owned Android service diagnostics ==="
  adb shell dumpsys activity exit-info "$PACKAGE" 2>/dev/null || true
  adb shell dumpsys meminfo "$PACKAGE" 2>/dev/null || true
  adb logcat -d -v threadtime 2>/dev/null | grep -E "lmkd|lowmemory|am_kill|am_proc_died|com.apir.gemacast|ActivityManager|AndroidRuntime|AudioGoLockTest|GemaCastService" | tail -300 || true
  if [[ -n "$APP_PID" ]]; then
    adb logcat -d -v threadtime 2>/dev/null | grep -F " $APP_PID " | tail -160 || true
  fi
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
    dump_debug_logs
    exit 1
  fi
  if ! printf '%s\n' "$dump" | grep -Eiq "isForeground=true|foregroundId=1"; then
    echo "FAIL: playback FGS not active during $phase"
    printf '%s\n' "$dump" | tail -100
    dump_debug_logs
    exit 1
  fi
  echo "PASS: playback foreground service active during $phase"
}

dismiss_activity_from_recents() {
  local dump size_output dimensions width height start_x start_y end_y attempt removed=0
  dump="$(adb shell dumpsys activity recents 2>/dev/null)"
  if ! printf '%s\n' "$dump" | grep -Fq "$PACKAGE"; then
    echo "FAIL: Audio-Go Activity task is not present before Recents dismissal"
    printf '%s\n' "$dump" | tail -100
    exit 1
  fi

  # Read the active emulator display size rather than assuming a fixed 320x640
  # coordinate space. The previous hard-coded swipe missed the task card on the
  # runner's actual AVD resolution.
  size_output="$(adb shell wm size 2>/dev/null | tr -d '\r')"
  dimensions="$(printf '%s\n' "$size_output" | sed -nE 's/.*size: ([0-9]+)x([0-9]+).*/\1 \2/p' | tail -1)"
  read -r width height <<< "$dimensions"
  if [[ ! "$width" =~ ^[0-9]+$ || ! "$height" =~ ^[0-9]+$ || "$width" -lt 200 || "$height" -lt 200 ]]; then
    echo "FAIL: could not determine Android display dimensions for Recents swipe"
    printf '%s\n' "$size_output"
    exit 1
  fi

  start_x=$((width / 2))
  start_y=$((height * 70 / 100))
  end_y=$((height * 10 / 100))
  echo "Opening Android Recents and dismissing Audio-Go task (${width}x${height}, swipe ${start_x},${start_y} -> ${start_x},${end_y})"
  adb shell input keyevent 187 # KEYCODE_APP_SWITCH
  sleep 2
  adb shell input swipe "$start_x" "$start_y" "$start_x" "$end_y" 450

  for attempt in $(seq 1 10); do
    dump="$(adb shell dumpsys activity recents 2>/dev/null)"
    if ! printf '%s\n' "$dump" | grep -Fq "$PACKAGE"; then
      removed=1
      break
    fi
    sleep 1
  done

  if [[ "$removed" -ne 1 ]]; then
    echo "FAIL: Audio-Go Activity task remained after the resolution-aware Recents swipe"
    printf '%s\n' "$size_output"
    printf '%s\n' "$dump" | grep -C 4 -F "$PACKAGE" || printf '%s\n' "$dump" | tail -100
    dump_debug_logs
    exit 1
  fi
  echo "PASS: Audio-Go Activity task removed through Android Recents"
}

assert_lock_log() {
  local expected="$1"
  local attempt
  for attempt in $(seq 1 15); do
    if adb logcat -d -s AudioGoLockTest:I 2>/dev/null | grep -Fq "$expected"; then
      echo "PASS: app-reported multicast lock state: $expected"
      return
    fi
    sleep 1
  done
  echo "FAIL: expected app-reported multicast lock state: $expected"
  adb logcat -d -s AudioGoLockTest:I 2>/dev/null | tail -80
  exit 1
}

cleanup() {
  adb shell input keyevent 224 >/dev/null 2>&1 || true
  send_debug_service_action "SYNC_STOPPED" >/dev/null 2>&1 || true
}
trap cleanup EXIT

echo "=== Android API 31 x86_64 emulator booted ==="
adb install -t --no-streaming "$APK_PATH"
echo "PASS: debug APK installed"
adb logcat -c

# Launch the app normally and let Tauri/Rust/frontend initialization finish
# before injecting the debug playback action. The Activity is singleTask, so
# the second am start is delivered through onNewIntent without recreating it.
# This avoids racing the app's startup cleanup with the test-only SYNC_PLAYING.
adb shell am start -W -n "$PACKAGE/.MainActivity" >/dev/null
echo "PASS: app Activity launched"
sleep 10
assert_lock_log "ACTIVITY phase=onResume held=true"

# This DEBUG-only action starts the app-owned non-exported playback service from
# the application UID. Production builds do not contain an active test hook.
send_debug_service_action "SYNC_PLAYING" >/dev/null
sleep 3

PID="$(adb shell pidof "$PACKAGE" || true)"
APP_PID="$PID"
if [ -z "$PID" ]; then
  echo "FAIL: app process not found"
  adb logcat -d -t 100 '*:E' 2>/dev/null | grep -i "gemacast\|fatal\|crash" || true
  dump_debug_logs
  exit 1
fi
echo "PASS: app process alive (PID $PID)"
assert_foreground_service "screen-on playback"
assert_lock_log "SERVICE phase=PLAYING held=true"

# Dismiss the Activity task from Android Recents, as a user would. The native
# playback FGS must survive removal of its UI task and retain its multicast lock.
APP_PID="$PID"
dismiss_activity_from_recents
PID="$(adb shell pidof "$PACKAGE" || true)"
if [ -z "$PID" ]; then
  echo "FAIL: app process died after its Recents task was removed"
  dump_debug_logs
  exit 1
fi
assert_foreground_service "after Activity task removal from Recents"
assert_lock_log "SERVICE phase=PLAYING held=true"
echo "PASS: playback service and app process survived Recents task removal (PID $PID)"

# Reopen the UI after task removal and transition to paused in one DEBUG-only
# intent. This avoids the first-run battery-optimization prompt during testing.
send_debug_service_action "SYNC_PAUSED" >/dev/null
sleep 3
assert_foreground_service "after reopening UI from Recents removal"
assert_lock_log "SERVICE phase=PAUSED held=true"

# The Activity now leaves the foreground and releases its own discovery lock.
adb shell input keyevent 223 # KEYCODE_SLEEP
sleep 5
assert_foreground_service "screen-off paused session"
assert_lock_log "ACTIVITY phase=onPause held=false serviceHeld=true bound=true"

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
assert_lock_log "SERVICE phase=STOPPED held=false"
echo "PASS: FGS and multicast lock stopped cleanly"

adb shell pm uninstall "$PACKAGE"
echo "PASS: APK uninstalled"
if adb shell pm list packages 2>/dev/null | grep -q "$PACKAGE"; then
  echo "FAIL: package remained after uninstall"
  exit 1
fi
trap - EXIT
echo "All Android FGS, Recents-removal and multicast lifecycle checks passed"
