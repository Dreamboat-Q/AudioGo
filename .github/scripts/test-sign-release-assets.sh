#!/usr/bin/env bash
# Exercise the production asset-signing script with disposable GPG keys.
# Includes an unrelated key to prove that signing is explicitly pinned rather
# than delegated to whichever secret key happens to be the GPG default.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
work_dir="$(mktemp -d)"
trap 'rm -rf "$work_dir"' EXIT

export GNUPGHOME="$work_dir/gnupg"
mkdir -m 700 "$GNUPGHOME"
gpg_pass='AudioGo-CI-Asset-Sign-Test-Passphrase-2026'

gpg --batch --pinentry-mode loopback --passphrase "$gpg_pass" \
  --quick-generate-key 'Audio-Go CI Pinned Signing Test <pinned@example.invalid>' ed25519 sign 1d >/dev/null 2>&1
pinned_fingerprint="$(gpg --batch --with-colons --list-secret-keys | awk -F: '$1 == "fpr" { print $10; exit }')"

# Import a second secret key after the pinned one. Without --local-user the
# default selection may choose this unrelated key and must fail the test.
gpg --batch --pinentry-mode loopback --passphrase "$gpg_pass" \
  --quick-generate-key 'Unrelated CI Signing Test <other@example.invalid>' ed25519 sign 1d >/dev/null 2>&1
unrelated_fingerprint="$(gpg --batch --with-colons --list-secret-keys | awk -F: '$1 == "sec" { key++ } $1 == "fpr" && key == 2 { print $10; exit }')"
if [ -z "$unrelated_fingerprint" ] || [ "$unrelated_fingerprint" = "$pinned_fingerprint" ]; then
  echo "FAIL: could not create a distinct unrelated signing key"
  exit 1
fi
# Force GPG's implicit default to the unrelated key. The production script
# must still sign with the pinned fingerprint passed through --local-user.
printf 'default-key %s\\n' "$unrelated_fingerprint" > "$GNUPGHOME/gpg.conf"

export SIGNING_KEY_FINGERPRINT="$pinned_fingerprint"
export GPG_PASSPHRASE="$gpg_pass"

mkdir -p "$work_dir/assets"
cd "$work_dir"
printf 'Windows installer fixture\n' > assets/audio-go.msi
printf 'Portable archive fixture\n' > assets/audio-go.zip
printf 'Android APK fixture\n' > assets/audio-go.apk
printf 'Not a distributable\n' > assets/notes.txt

bash "$ROOT/sign-release-assets.sh"

for file in audio-go.msi audio-go.zip audio-go.apk; do
  test -s "assets/$file.sig"
  status_output="$(gpg --batch --status-fd 1 --verify "assets/$file.sig" "assets/$file" 2>/dev/null)"
  awk -v expected="$pinned_fingerprint" \
    '$1 == "[GNUPG:]" && $2 == "VALIDSIG" && ($3 == expected || $12 == expected) { valid = 1 } END { exit !valid }' \
    <<< "$status_output" || {
      echo "FAIL: $file was not signed by the pinned test key"
      exit 1
    }
done

if [ -e assets/notes.txt.sig ]; then
  echo "FAIL: non-distributable files must not be signed"
  exit 1
fi

printf 'tampered content\n' >> assets/audio-go.msi
if gpg --batch --verify assets/audio-go.msi.sig assets/audio-go.msi >/dev/null 2>&1; then
  echo "FAIL: modified release asset unexpectedly passed detached-signature verification"
  exit 1
fi
echo "PASS: modified release asset fails detached-signature verification"

printf 'Windows installer fixture\n' > assets/audio-go.msi
if SIGNING_KEY_FINGERPRINT='AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA' \
  bash "$ROOT/sign-release-assets.sh" >/dev/null 2>&1; then
  echo "FAIL: signing accepted a fingerprint that is not in the keyring"
  exit 1
fi
echo "PASS: signing rejects an unavailable pinned fingerprint"
echo "All pinned GPG release-asset signing tests passed."
