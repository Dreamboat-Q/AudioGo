# Audio-Go production signing identity

**Created:** 2026-12-10  
**Scope:** first-party production signing for the `Dreamboat-Q/AudioGo` repository.

## Identity

The repository previously inherited an OpenPGP fingerprint from its upstream project. The matching public key identifies a different individual, so that key is not treated as Audio-Go's signing identity and must not be used to sign this fork's releases.

Audio-Go now has a project-specific signing identity:

- OpenPGP fingerprint: `2F524D87BE62002ECC64F3B191328E45634037AA`
- User ID: `Audio-Go Release Signing <release@audiogo.invalid>`
- Algorithm: Ed25519 signing key, no scheduled expiry.
- The deliberately non-routable `.invalid` address is an identifier, not a contact address or verified email.
- The full public key is distributed as `pubkey.asc` with the signed release. The fingerprint is pinned in both release-tag and release workflows and printed in release notes.

The v1.1.0 user-facing installers are `Audio-Go-Setup.exe` and `Audio-Go-Android.apk`. Each has a detached GPG `.sig` file. The APK is also signed with the Android release keystore described below.

Verify the downloaded installers by importing the included public key and checking both detached signatures:

```sh
gpg --import pubkey.asc
gpg --verify Audio-Go-Setup.exe.sig Audio-Go-Setup.exe
gpg --verify Audio-Go-Android.apk.sig Audio-Go-Android.apk
```

The GPG signature verifies release-asset integrity and project provenance. It is **not** a Windows Authenticode signature and does not make Windows display a verified publisher. The fingerprint must match the value above before trusting the key.

### In-app updater integrity

The in-app updater fetches `updater.json` over HTTPS and checks the downloaded asset against the manifest's SHA-256 digest. It does not currently verify the detached GPG `.sig` URL. GPG signatures remain available for independent manual verification as described above; do not describe the in-app updater as performing GPG verification.

## Android app-signing identity

- Keystore format: JKS
- Alias: `audiogo-release`
- Key algorithm: RSA 4096, SHA-256 signature
- Validity: 10,000 days
- The keystore and its passwords are distinct from the OpenPGP signing key.

Android signing identity is long-lived. Once a signed APK has been publicly distributed, do not replace its keystore for an ordinary password rotation or release fix: Android update installation requires a compatible signing identity. Losing this keystore can prevent in-place updates for existing users.

## GitHub Actions Production environment

The release pipeline reads exactly these six environment secrets:

| Secret | Purpose |
|---|---|
| `ANDROID_KEYSTORE_BASE64` | Base64-encoded JKS keystore bytes |
| `ANDROID_KEY_ALIAS` | Alias `audiogo-release` |
| `ANDROID_KEYSTORE_PASSWORD` | JKS store password |
| `ANDROID_KEY_PASSWORD` | Private-key password |
| `GPG_PRIVATE_KEY` | ASCII-armored OpenPGP private key |
| `GPG_PASSPHRASE` | Passphrase unlocking the OpenPGP key |

No signing private key or password belongs in Git, workflow YAML, release assets, or chat. They must be stored as GitHub **Environment secrets** under the repository's `Production` environment. The public key is not secret.

## Backup and rotation

Keep an encrypted offline backup of the Android keystore, its alias/passwords, and the OpenPGP private key/passphrase. A GitHub Environment secret is not a recoverable backup: GitHub does not reveal its value after it has been saved.

Do not rotate the Android keystore after public distribution unless an Android signing-key upgrade path has been deliberately designed and tested. For OpenPGP rotation, create a new key, review and pin its fingerprint in both workflows, and publish a clear transition that preserves verification of historical signatures. Never silently change the fingerprint to match whatever private key happens to be uploaded.

## Validation

The generated Android keystore was locally checked with keytool -list and a temporary PKCS#12 key-import test. The generated OpenPGP private key was imported into an isolated GPG home, used to create a detached signature, and successfully verified. The GitHub Production preflight on the v1.0.0 release source confirmed all six configured values were usable; GitHub does not reveal saved secret values. Hosted preflight evidence is the authoritative verification.

## First production release — completed

- Production signing preflight passed on source SHA `4b6531fde33e76338eb3de66212a35e9bcf21728` (resume run `48987345534`; formal Release run `48987366888`). Android keystore and project-pinned GPG credentials were accepted without exposing secret values.
- The annotated `v1.0.0` tag peels to that exact source SHA. Release run `48987366888` built and Android-keystore-signed the Universal and ARM64 APKs, built the Windows x64 MSI/ZIP, passed Windows MSI install/launch/uninstall and Android API 31 emulator install/launch/uninstall, generated detached GPG signatures and `pubkey.asc`, generated `updater.json`, and published only after all gates succeeded.
- Published GPG fingerprint: `2F524D87BE62002ECC64F3B191328E45634037AA`. The release is public at https://github.com/Dreamboat-Q/AudioGo/releases/tag/v1.0.0.
- **Follow-up hardening:** release asset signing must explicitly select this pinned fingerprint and verify each generated detached signature before upload. The current published run created the signatures successfully, but the signing job did not independently run `gpg --verify` on every output; do not describe that missing verification step as a failed signature.
