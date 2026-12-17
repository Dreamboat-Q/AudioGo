# Audio-Go — Active Blocker / Trial Ledger

Updated: 2026-12-17
Authority: GitHub is authoritative for live refs, PRs, checks, artifacts and release state.

## Active acceptance gate — physical Windows + Android: 0/15
- No real-device end-to-end playback acceptance is recorded.
- Still unverified: PC endpoint/app-session volume and mute; PC reboot/session expiry; DHCP/AP/hotspot changes and paired-host fallback; Android speaker/wired/BT route changes; Home/Recents/screen-off/Doze/OEM battery behavior; congested Wi-Fi jitter/loss/PLC quality; WASAPI driver formats/clock drift; measured acoustic/ear-to-ear latency.
- CI, installer builds, signed release, emulator lifecycle and Opus encoder benchmarks are not physical acceptance.
- Run `.github/scripts/test-windows-volume-hardware.ps1` on the physical Windows PC, then use `docs/FIRST_RELEASE_ACCEPTANCE.md` for the coordinated pass. Record device model/OS/build, app SHA, artifact/release version, exact steps, observations and PASS/FAIL/NOT TESTED.
- This is the user's final real-device acceptance gate, not a reason to stop independent engineering. Never mark any item accepted without physical evidence.

## Parked — Android API 37+ active output-route callback
- Pre-API37 AAudio route changes disconnect the stream and the local DeviceNotAvailable recovery path rebuilds it; Kotlin output-device inventory callbacks provide an additional signal.
- API37 can retain a compatible stream and needs a routing-changed callback not exposed by Rust Oboe 0.6.1. Current compile SDK is 36.
- Do not fork/upgrade the native bridge speculatively. Reopen only after a reproduced physical gap or stable low-risk maintained wrapper support. Three materially different approaches maximum.

## Resolved — v1.1.0 release pipeline and Windows startup smoke test
- The cargo-dist 0.32 configuration and hosted Windows WASAPI CI dependency were corrected in PR #23.
- PR #27 fixed Windows Release runner parity: the release workflow used `windows-2022`, but icon generation was guarded by equality with `windows-latest`; the step was skipped. The condition now accepts Windows runner labels via `startsWith(matrix.runner, 'windows-')`.
- The first Release run `49711846421` failed closed when the Windows installer smoke test detected an Audio-Go startup error dialog. PR #27 added UI Automation/Win32 dialog-text and crash-log diagnostics, guarded exact-SHA retry and safe Draft rollback; Test Builds run `49715698424` passed NSIS install/migration/startup/firewall/uninstall.
- Final tag workflow `49718914449` succeeded and safely retargeted v1.1.0 to main SHA `1961c241503e107f8e0ded42d412deac2d3fbca7`. Final Release `49718938846` succeeded, including Windows installer, Android APK, GPG signing, updater and public announce. Do not repeat recovery or alter the published release without new evidence.

## Resolved — release signing assurance
- PR #18 merged as `d843feed6837fac6fc758d3f33bf5460c60b11d6`. Release signing selects the pinned project GPG fingerprint and verifies every detached signature against it. Disposable-key CI tests reject tampering and an unavailable fingerprint.
- v1.0.0 and v1.1.0 are published history. Do not mutate or re-sign their assets absent a demonstrated defect.

## Excluded — PR #4
- PR #4 remains Draft and contains microphone permissions/code, USB/ADB transport and a pilot-tone keepalive. It is not eligible for wholesale merge. Some files already match main; any future extraction must be selective, wireless-only and explicitly approved.

## Trial policy
- Maximum three materially different attempts per blocker. Record exact SHA, action/test, result and evidence. After three failures, pause that route and switch workstreams.
- Remove resolved blockers from the active queue while preserving concise root cause/fix evidence in `TEST_RESULTS.md`, `DECISIONS.md` or `SESSION_LOG.md`.
