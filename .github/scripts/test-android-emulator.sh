#!/usr/bin/env bash
# Debug-build Android emulator acceptance:
# install -> app-owned FGS -> Home/background -> service continuity ->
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

background_activity_to_home() {
  local dump resumed
  dump="$(adb shell dumpsys activity activities 2>/dev/null)"
  if ! printf '%s\n' "$dump" | grep -Fq "$PACKAGE"; then
    echo "FAIL: Audio-Go Activity is not present before backgrounding"
    printf '%s\n' "$dump" | tail -100
    exit 1
  fi

  # The emulator's automated lifecycle gate uses the deterministic Home
  # transition. A launcher-specific Recents swipe is reserved for the explicit
  # physical-device acceptance procedure in docs/FIRST_RELEASE_ACCEPTANCE.md.
  echo "Sending Audio-Go to the Android Home screen"
  adb shell input keyevent 3 # KEYCODE_HOME
  sleep 3

  dump="$(adb shell dumpsys activity activities 2>/dev/null)"
  resumed="$(printf '%s\n' "$dump" | grep -E 'mResumedActivity|topResumedActivity' || true)"
  if printf '%s\n' "$resumed" | grep -Fq "$PACKAGE"; then
    echo "FAIL: Audio-Go Activity remains resumed after Home"
    printf '%s\n' "$resumed"
    dump_debug_logs
    exit 1
  fi
  echo "PASS: Audio-Go Activity moved to the background through Home"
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

API_LEVEL="$(adb shell getprop ro.build.version.sdk | tr -d "\r")"
echo "=== Android API ${API_LEVEL} x86_64 emulator booted ==="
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

# Move the UI to Android Home. The app process and native FGS must remain
# alive while the Activity is backgrounded and unbound. This automated check is
# not a substitute for the Recents-swipe step in physical-device acceptance.
APP_PID="$PID"
background_activity_to_home
PID="$(adb shell pidof "$PACKAGE" || true)"
if [ -z "$PID" ]; then
  echo "FAIL: app process died after Home backgrounding"
  dump_debug_logs
  exit 1
fi
assert_foreground_service "after Home backgrounded the Activity"
assert_lock_log "SERVICE phase=PLAYING held=true"
assert_lock_log "ACTIVITY phase=onPause held=false"
echo "PASS: playback service and app process survived Home backgrounding (PID $PID)"

# Reopen the UI and transition to paused in one DEBUG-only intent. This
# avoids the first-run battery-optimization prompt during the test.
send_debug_service_action "SYNC_PAUSED" >/dev/null
sleep 3
assert_foreground_service "after reopening UI from Home"
assert_lock_log "SERVICE phase=PAUSED held=true"

# The Activity now leaves the foreground and releases its own discovery lock.
adb shell input keyevent 223 # KEYCODE_SLEEP
sleep 5
assert_foreground_service "screen-off paused session"
assert_lock_log "ACTIVITY phase=onPause held=false serviceHeld=true bound=true"

# Wake, then use the same app-owned path to stop playback. Since 1.4.0 a stop
# with a retained MediaSession enters dormant state (so the glasses can still
# wake/resume it): the multicast lock must be released while the service and
# session intentionally stay available. The final adb uninstall below tears
# down the whole app.
adb shell input keyevent 224 # KEYCODE_WAKEUP
sleep 2
send_debug_service_action "SYNC_STOPPED" >/dev/null
sleep 3

if ! adb logcat -d -s AudioGoLockTest:I 2>/dev/null | grep -Fq "SERVICE event=dormant"; then
  echo "FAIL: stopping playback did not enter the dormant media-session state"
  adb logcat -d -s AudioGoLockTest:I 2>/dev/null | tail -80
  dump_debug_logs
  exit 1
fi
assert_lock_log "SERVICE phase=STOPPED held=false"
echo "PASS: playback stopped into dormant session and multicast lock was released"

adb shell pm uninstall "$PACKAGE"
echo "PASS: APK uninstalled"
if adb shell pm list packages 2>/dev/null | grep -q "$PACKAGE"; then
  echo "FAIL: package remained after uninstall"
  exit 1
fi
trap - EXIT
echo "All Android FGS, Home-background and multicast lifecycle checks passed"
