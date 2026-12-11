# Audio-Go — Latest Handoff

Updated: 2026-12-11
Repo: `Dreamboat-Q/AudioGo`
Protected main: `4eefe5470b04114edc57901c15dd157f420b1a56`
Merged: PR #7–#11. Open engineering: PR #12 and #13. PR #4 remains Draft/out of scope.

## GitHub and CI

- Main SHA `4eefe5470b04114edc57901c15dd157f420b1a56`; tree `7e29463db4c3cd4d5617fa920b16ccb6db684ae2`; branch protected.
- Main CI `48711840564`: PASS on exact main SHA.
- PR #12 branch `fix/resume-draft-release-contents-write`; includes `contents: write`, revision-3 marker, and a fail-closed retag step. The retry only realigns the private Draft's `v1.0.0` tag from known original target `c410f27ffa49d7456b6f5d3c68e0513e398b35b2` to the exact PR #12 merge SHA; unexpected tag targets, missing/public Drafts or failed tag verification stop the workflow. It then dispatches `release.yml` from the tag itself to keep source and release target identical. Recheck newest PR head and exact-SHA tests live.
- PR #13 branch `fix/autoreconnect-after-pc-restart`; initial code commit `035b48413a11f64885aaee1fe1f7393cace1627c`; CI `48745681899` and Test Builds `48745681874`: running at checkpoint. Two Android frontend files changed; one regression added.
- PR #11 merged on main. Exact PR head CI `48704009569` and Test Builds `48704009597` passed 4/4. Windows MSI install/launch/uninstall, Opus benchmark, Android Universal/ARM64 debug APKs, API31/API36 x86_64 emulator lifecycle passed. Debug/test artefacts are not physical acceptance.
- Resume workflow run `48711840616`, job `149736794476`, failed at private Draft GET with HTTP 403; tag lookup passed; formal Release dispatch skipped.

## Release state

- Tag `v1.0.0` points to `c410f27ffa49d7456b6f5d3c68e0513e398b35b2`.
- Draft Release ID `476258595`: `tag_name=v1.0.0`, `draft=true`; still private. No public Release verified.
- Prior hosted signing preflight passed. Fresh full formal Release still needs to produce and verify signed Windows MSI + Android Universal/ARM64 APKs, package/version metadata, no microphone permissions, apksigner, API31 install/launch/uninstall, GPG signatures, `pubkey.asc`, `updater.json`, hashes, then publish only after all gates.

## Automatic discovery and reconnect

- Upstream source: `apirJS/gemacast` main `830a0a7547a5d7319505d9636875cd2ba44b31ca`. Upstream has UDP broadcast/multicast and mDNS plus basic reconnect to a previously saved device when present in discovery.
- Audio-Go PC broadcasts Presence per Wi-Fi interface and globally, plus multicast `224.0.0.124`; mDNS service `_gemacast._tcp.local.`. Android listens via UDP/mDNS, refreshes Wi-Fi/SoftAP multicast membership every 3s and probes Wi-Fi /24 hosts every 5s while not streaming. Discovery child workers are supervised and cancelled together.
- Audio-Go auto-connects only devices in local paired-PC IDs; candidate PCs are concurrently HTTPS-probed and ranked by measured control RTT. It silently tries the next responsive PC if the fastest disappears. Fresh device-ID Presence updates the PC address after DHCP changes; old saved IP is not authoritative.
- **#20 defect:** candidate filter rejected `presence.deviceRegistered === false`. PC Probe obtains this from transient active-session `DeviceRegistry::update_last_seen`, while durable pairing is `TrustedDeviceStore::is_trusted`. After PC restart/session expiry, false is normal for a still-paired phone. PR #13 removes this invalid pairing gate; local paired-ID allowlist and actual certificate/trusted-key handshake remain.
- Existing discovery tests cover DHCP change, multiple paired PCs by measured RTT, failover, unpaired PC rejection, app reopen and Wi-Fi return after offline start. PR #13 adds PC restart/session-reset false-registry regression. Do not close #20 until its exact-head CI and Test Builds pass and it merges.
- Android network changes currently use browser online/offline and visibility events, 3s foreground polling, and native interface/multicast refresh. No explicit native `registerDefaultNetworkCallback` was found in inspected MainActivity source. Verify actual transitions on handset.
- Control-probe RTT is not audio ear-to-ear latency. Android `START_NOT_STICKY` is not a process-death restart guarantee.

## Scope and progress

- Fixed 15 tasks: #1–#7, #18–#20, #22–#26. Mic #8–#17 and #21 excluded. Windows + Android only; Wi-Fi/LAN/hotspot only; no USB/ADB/RNDIS; no added status/mute flashes/Toast/tray prompts; Opus production frames fixed at 10ms.
- Source task count currently 14/15 considered complete; #20 reopened pending PR #13. Physical Windows/Android acceptance remains 0/15. CI/emulators do not count as physical acceptance.
- #24 caveat: Android API37+ same-configuration output route callback remains parked due Rust Oboe 0.6.1 wrapper limitation.
- Task weights are undefined; never invent an overall weighted percentage.

## Immediate next steps

1. Poll PR #13 CI + Test Builds; if green, merge #13 first. Then merge PR #12 only after its newest exact-head CI/build pass. Confirm revision-3 marker performs the guarded tag realignment and starts one formal Release from `v1.0.0`.
2. Poll latest PR #13 CI and Test Builds; if green, review and merge through protected branch.
3. Run signed v1.0.0 formal pipeline; verify all asset and installer checks before public release.
4. Perform and record real PC + handset acceptance separately. Keep 0/15 until actual hardware results exist.
