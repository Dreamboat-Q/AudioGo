# Audio-Go — Latest Handoff

Updated: 2026-12-12
Repo: `Dreamboat-Q/AudioGo`
Main checkpoint: always query the live `main` SHA from GitHub.

## Verified live state
- PR #16 merged through protected Squash as `77f367cf029b742cbfbdc96bf612ebb4c36dea81`.
- Post-merge CI run `48981696456`: SUCCESS, 9/9 jobs on the merge SHA.
- Active main ruleset remains ID `28804009`; PR required, Squash only, required CI + Website Checks, unresolved review threads blocked, zero approving reviews required.
- PR #4 remains Draft and out of v1.0 scope; its branch contains microphone/USB/ADB-related work. Do not merge it.

## Release attempt and current blocker
- Release ID `476258595` remains private Draft (`draft=true`, `published_at=null`).
- Resume run `48981696333` succeeded. Production preflight confirmed Android keystore/alias/passwords and the project-pinned GPG key/passphrase are valid.
- Annotated tag `v1.0.0` currently peels to failed unpublished source SHA `77f367cf029b742cbfbdc96bf612ebb4c36dea81`; tag object `13de23e0fbeaa9808eac9db2abb5a920544b9fb0`.
- Formal Release run `48981722687` used exact source SHA `77f367cf029b742cbfbdc96bf612ebb4c36dea81`. Plan, signing preflight, Windows cargo-dist build, host-to-Draft, MSI build and MSI install/launch/uninstall all passed.
- Android Universal + ARM64 APKs built, Android keystore-signed and uploaded to the Draft. The Android APK verifier then failed before emulator testing: `find /usr` selected non-executable `/usr/share/bash-completion/completions/apksigner`; executing it returned permission denied (exit 126). API package metadata check had already passed: `com.apir.gemacast`, versionName `1.0.0`, versionCode `1000000`.
- Because the Android installer gate failed, GPG asset signing, `pubkey.asc`, `updater.json` and final announce/publish were skipped. The Draft is private and must remain so.
- The old cargo-dist repository URL `Dreamboat-Q/Audio-Go` returns GitHub API `Moved Permanently` to the current `Dreamboat-Q/AudioGo` repository; final release notes are regenerated with `github.repository`. It is not the current release blocker.

## Current repair route
- PR #17 branch: `fix/android-apksigner-release-resume` (query its live HEAD and checks).
- Fix APK tool resolution by preferring executable `command -v` paths, falling back only to executable files under `$ANDROID_HOME/build-tools`; never search all of `/usr`.
- Add a CI regression check for AAPT2/apksigner resolution.
- Make the resume workflow safely repeatable from `main` via `workflow_dispatch`, and add the exact known failed unpublished source `77f367cf029b742cbfbdc96bf612ebb4c36dea81` to the old-tag allowlist. The marker revision 5 also triggers the automatic retry when PR #17 merges.
- After PR #17 passes exact-head CI + Test Builds, merge only through protected Squash. Verify new resume run preflight, tag peel == new main merge SHA, Release workflow checkout == that SHA, Android signature verification and emulator install/launch, Windows MSI tests, GPG signatures, pubkey, updater, checksums, then publish only if every gate passes.

## Product / acceptance
- Source capability groups: 15/15 implemented by checklist; physical Windows + Android acceptance remains **0/15**.
- Only Windows PC + Android; wireless Wi-Fi/LAN/phone hotspot; no USB/ADB/RNDIS or recurring manual pairing. Unknown hosts require explicit trust.
- Microphone #8–#17 and #21 deferred. Opus production frames remain 10 ms. HTTPS control RTT is not ear-to-ear latency. Android START_NOT_STICKY is not process-death restart.
- CI, test artifacts and emulators are not real-device acceptance.

No local repository/worktree is mounted; only remote GitHub state was verified.
