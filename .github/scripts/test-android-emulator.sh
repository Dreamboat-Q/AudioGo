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

dump_debug_logs() {
  echo "=== app-owned Android service diagnostics ==="
  adb logcat -d -s AudioGoLockTest:I 2>/dev/null | tail -100 || true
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

remove_activity_task_from_recents() {
  local dump task_id
  dump="$(adb shell dumpsys activity activities 2>/dev/null)"
  task_id="$(printf '%s\\n' "$dump" | awk -v package="$PACKAGE" '
    /Task\\{/ { task_line = $0 }
    index($0, package) && task_line ~ /Task\\{/ {
      if (match(task_line, /#[0-9]+/)) {
        print substr(task_line, RSTART + 1, RLENGTH - 1)
        exit
      }
    }
  ')"
  if [[ -z "$task_id" ]]; then
    echo "FAIL: could not resolve Audio-Go task ID before Recents removal"
    printf '%s\\n' "$dump" | grep -C 3 -F "$PACKAGE" || printf '%s\\n' "$dump" | tail -100
    exit 1
  fi
  echo "Removing Audio-Go Activity task #$task_id from Recents (without force-stop)"
  adb shell am stack remove "$task_id"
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
if [ -z "$PID" ]; then
  echo "FAIL: app process not found"
  adb logcat -d -t 100 '*:E' 2>/dev/null | grep -i "gemacast\|fatal\|crash" || true
  dump_debug_logs
  exit 1
fi
echo "PASS: app process alive (PID $PID)"
assert_foreground_service "screen-on playback"
assert_lock_log "SERVICE phase=PLAYING held=true"

# Remove the Activity task exactly as a user swiping Audio-Go away from Recents
# would, without force-stopping the package. The started foreground service must
# outlive its UI task and retain its own multicast lock.
remove_activity_task_from_recents
sleep 3
assert_foreground_service "after Activity task removal from Recents"
assert_lock_log "SERVICE phase=TASK_REMOVED held=true"
PID="$(adb shell pidof "$PACKAGE" || true)"
if [ -z "$PID" ]; then
  echo "FAIL: app process died after its Recents task was removed"
  dump_debug_logs
  exit 1
fi
echo "PASS: app process remains alive after Recents task removal (PID $PID)"

# Reopen the UI to continue the pause/screen-off checks and then stop the
# service through the same app-owned debug path.
adb shell am start -W -n "$PACKAGE/.MainActivity" >/dev/null
sleep 3
assert_foreground_service "after reopening UI from Recents removal"

# Pause while the Activity is foreground. The service must retain its
# discovery multicast lock even though CPU/Wi-Fi performance locks are released.
send_debug_service_action "SYNC_PAUSED" >/dev/null
sleep 3
assert_foreground_service "screen-on paused session"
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
echo "All Android FGS and multicast lifecycle checks passed"
