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

Verify a downloaded release by importing the included public key and checking the detached signature:

```sh
gpg --import pubkey.asc
gpg --verify gemacast-mobile.apk.sig gemacast-mobile.apk
```

Use the corresponding `.sig` file for each other asset. The fingerprint must match the value above before trusting the key.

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

The generated Android keystore was locally checked with keytool -list and a temporary PKCS#12 key-import test. The generated OpenPGP private key was imported into an isolated GPG home, used to create a detached signature, and successfully verified. The user confirmed that all six values were saved under GitHub Environment Production on 2026-12-10. GitHub does not reveal saved secret values, so the hosted preflight remains the authoritative verification.

## First production release activation

- The next Production tag-workflow execution validates all six secrets before creating the v1.0.0 tag: Android keystore data, alias, store password, key password, GPG private-key import, pinned fingerprint, passphrase unlock, and a detached-signature self-test.
- If any value is missing or invalid, the workflow stops before creating a tag or starting the Release workflow. Secret values are never printed.
- A one-time marker at .github/release/first-production-release.ready triggers the tag workflow when PR #9 is merged into main. The workflow does not watch its own file, so future maintenance does not accidentally trigger another first-release attempt.
- After preflight passes, the workflow creates the annotated v1.0.0 tag and dispatches the signed Windows/Android Release pipeline. Public announcement remains gated on installer tests, GPG signatures, updater metadata, and final announce.
