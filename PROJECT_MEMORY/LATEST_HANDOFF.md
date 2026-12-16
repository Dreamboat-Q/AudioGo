# Audio-Go — Latest Handoff

Updated: 2026-12-16
Repository: `Dreamboat-Q/AudioGo`
Formal branch: `main`

## Authoritative current state

- `main`: `fee41771550e9f547ab2a4788a21e58c4d48fc4b`
- Main tree: `3e51ad53e3a1ed1bb2ed176c97810f2f672149b8`
- PR #26 merged by protected squash merge. It adds a one-shot, exact-SHA authorization marker for the guarded v1.1.0 tag recovery path. The marker is limited to version 1.1.0; all existing release checks remain.
- PR #24 and PR #25 are already merged. PR #25 removed the Android Toast notification system; do not redo that work.
- PR #4 remains an open draft containing USB/ADB and microphone scope that conflicts with product requirements. Do not merge it wholesale.

## v1.1.0 release — currently running

- `v1.1.0` annotated tag object: `9bf540530ace1c6a63e724ac3468220574487ab6`
- Tag target commit: `fee41771550e9f547ab2a4788a21e58c4d48fc4b` (verified through the Git tag object API).
- Guarded tag-recovery workflow run `49711818966`: SUCCESS. Its log confirms the protected-push marker was detected, the known old tag-object SHA was checked, the Release lookup returned 404, and the tag was updated with an exact `--force-with-lease`.
- Main CI run `49711824088`: SUCCESS, 9/9, on the exact main SHA above.
- PR #26 CI run `49710978351`: SUCCESS, 9/9, on PR head `76963c9d4d029debc24f26082f4c89d0a2c87091`.
- PR #26 Test Builds run `49710978301`: Windows desktop/EXE installation, v1.0.0 MSI migration, launch, firewall and uninstall tests passed; Android Universal APK build was still running at this checkpoint. Previous PR #25 Test Builds run `49592908257` passed 4/4, including Android API 31 and API 36 emulator install/launch/uninstall on the same application source tree.
- Release workflow run `49711846421`: cargo-dist plan SUCCESS; Production Android/GPG signing-material preflight SUCCESS; Windows `build-local-artifacts` was still running at this checkpoint. No v1.1.0 Draft or public Release existed yet (Release lookup 404).
- Public v1.0.0 tag and Release remain untouched.
- Do not claim v1.1.0 is published until the Release workflow completes and the public Release, assets, detached signatures, checksums and updater metadata are independently verified.

## Fixed product constraints

- Windows PC + Android only.
- Phone-to-PC audio transport is wireless Wi-Fi/LAN or phone hotspot only. No USB, ADB, RNDIS or wired phone transport.
- Previously paired devices may auto-discover/reconnect; unknown devices must not be silently trusted.
- No unnecessary Toasts, flashing status indicators or mute notifications.
- Microphone support is deferred until all non-microphone requirements are complete.
- Opus production frame duration is fixed at 10 ms.
- Control RTT must never be presented as actual ear-to-ear audio latency.
- User requires real-device validation; CI/emulator success is not physical audio acceptance.

## Open work

1. Continue monitoring Release run `49711846421`; inspect each job and fix demonstrated failures without looping on the same approach.
2. After publication, verify the tag target, public Release, every expected asset, GPG signatures, checksums and updater manifest. Then update README and project memory with final release IDs and exact evidence.
3. Real-device acceptance remains **0/15**. The user must perform Windows + Android device/audio/network/background/latency acceptance; do not mark emulator tests as real-device acceptance.

## Tool/cost constraints

- Prefer GitHub connector read/write actions and TinyFish free Search/Fetch.
- TinyFish wallet was negative at this checkpoint. Do not start paid browser automation, auto-reload, or bind payment. No paid automation was used.
- Do not directly force-push a tag or bypass the guarded workflow.
