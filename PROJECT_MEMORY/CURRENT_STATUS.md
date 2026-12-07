# Current project status

Last reconciled: 2026-12-07  
Branch: `work/v1.0.0-release-remediation` · PR #7 open, not merged  
Latest code SHA: `415a54430f288ae9bf5b9c839adb122fa92db61d`  
Main: `a587fc2d4a31eeb7cca1f22783350061785d1bde`

## Validation on latest code SHA 415a544

| Gate | Run | Status |
|---|---:|---|
| CI Validation | `47776013103` | FAILURE: frontend format check; Windows/Android backend and dependency audit pass; website pass |
| Test Builds | `47776013086` | Windows MSI install/launch/uninstall PASS; Android APK build still running at last check |
| TypeScript build | included in Android build | Passed far enough to enter Gradle Universal APK build |
| Frontend unit tests | CI frontend job | NOT RUN; format check stops the job first |
| Android emulator install/launch/uninstall | Test Builds | Not yet run for this SHA |

Previous fully green code checkpoint: `20646548dcd5c1d5efff332e1eb4aa489967ff15`; CI `47748041504` and Test Builds `47748041421` both SUCCESS.

## First-release scope

Exactly 15 tasks: #1–#7, #18–#20, #22–#26. Microphone #8–#17 and #21 are excluded.

- #1–#7: source and automated regression coverage; physical volume/mute/keepalive and calibration remain.
- #18: production Opus frame duration remains 10 ms; codec-only benchmark is not end-to-end evidence.
- #19/#23: adaptive jitter, packet loss, reorder and PLC have automated coverage; congested-LAN audible quality remains.
- #20: 2 s recovery probe / 2 s request timeout / 60 s budget; separate 5 s HTTPS fallback for missing WebSocket heartbeat.
- #22: app-open discovery, mDNS/UDP presence, DHCP address refresh and reconnect using fresh IP are implemented. New code also probes already-paired candidates, selects lowest HTTPS control-probe RTT and falls back to the next candidate. Unit tests are present but not yet executed on latest SHA.
- #24: backend-owned route recovery; API 37+ same-configuration AAudio routing callback remains parked.
- #25: WASAPI format validation, bounded staging, discontinuity reset and packed signed PCM24 sign extension. PCM24 regression passed in earlier Windows CI.
- #26: foreground media playback service and wake/Wi-Fi locks; screen-off, Doze and OEM behaviour remain physical checks. START_NOT_STICKY does not guarantee process-death restart.

## Microphone scope

Dormant microphone implementation files have been removed in PR #7. Android manifest contains no `RECORD_AUDIO` or `FOREGROUND_SERVICE_MICROPHONE` permission string. Release workflow also verifies no microphone permissions in the signed APK.

## Automatic connection

Discovery starts automatically on app open. With auto-reconnect enabled, the app reconnects to previously paired PCs when fresh presence arrives. DHCP changes discard stale IP and use the newly discovered address. Multi-server selection is implemented in source using HTTPS control-probe RTT among already-paired candidates, with fallback; current-head unit tests still need to execute and pass. Unknown PCs still require explicit six-digit identity confirmation.

## Release and device acceptance

- No public GitHub Release and no `v1.0.0` tag.
- Android release keystore and GPG secret availability unconfirmed.
- Physical acceptance: 0/15 task groups recorded. No Xiaomi 13 Ultra / HyperOS 3 test.
- PR #6 remains open and diverged from PR #7; PR #4 remains Draft.
- Local workstation state is unknown through GitHub connector.

## Immediate priorities

1. Fix the frontend formatting gate, run frontend unit tests and validate multi-server selection.
2. Finish Android Universal/ARM64 build and emulator lifecycle test on exact current SHA.
3. Verify signing prerequisites and perform formal release.
4. Complete one physical Windows + Android acceptance pass.
