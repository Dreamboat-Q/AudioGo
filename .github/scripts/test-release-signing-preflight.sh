#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
work_dir="$(mktemp -d)"
trap 'rm -rf "$work_dir"' EXIT

export GNUPGHOME="$work_dir/source-gnupg"
mkdir -m 700 "$GNUPGHOME"
gpg_pass='AudioGo-CI-GPG-Test-Passphrase-91'
store_pass='AudioGo-CI-Store-Pass-82'
key_pass='AudioGo-CI-Key-Pass-73'
key_alias='audio-go-ci-test'

# Create disposable test-only signing material; nothing here is a production key.
gpg --batch --pinentry-mode loopback --passphrase "$gpg_pass" \
  --quick-generate-key 'Audio-Go CI Preflight Test <audio-go-ci-preflight@example.invalid>' ed25519 sign 1d >/dev/null 2>&1
fingerprint="$(gpg --batch --with-colons --list-secret-keys | awk -F: '$1 == "fpr" { print $10; exit }')"
private_key="$(gpg --batch --pinentry-mode loopback --passphrase "$gpg_pass" --armor --export-secret-keys "$fingerprint")"

keytool -genkeypair -noprompt \
  -alias "$key_alias" -keyalg RSA -keysize 2048 -validity 2 \
  -dname 'CN=Audio-Go CI Preflight Test' \
  -storetype JKS -keystore "$work_dir/test.jks" \
  -storepass "$store_pass" -keypass "$key_pass" >/dev/null 2>&1
keystore_base64="$(base64 -w0 "$work_dir/test.jks")"

export ANDROID_KEYSTORE_BASE64="$keystore_base64"
export ANDROID_KEY_ALIAS="$key_alias"
export ANDROID_KEYSTORE_PASSWORD="$store_pass"
export ANDROID_KEY_PASSWORD="$key_pass"
export GPG_PRIVATE_KEY="$private_key"
export GPG_PASSPHRASE="$gpg_pass"
export SIGNING_KEY_FINGERPRINT="$fingerprint"

bash "$ROOT/preflight-release-signing.sh"

expect_failure() {
  local label="$1"
  shift
  if "$@" bash "$ROOT/preflight-release-signing.sh" >/dev/null 2>&1; then
    echo "FAIL: preflight accepted invalid $label"
    exit 1
  fi
  echo "PASS: preflight rejected invalid $label"
}

expect_failure 'missing Android alias' env ANDROID_KEY_ALIAS='missing-alias'
expect_failure 'incorrect Android key password' env ANDROID_KEY_PASSWORD='incorrect-key-password'
expect_failure 'incorrect pinned GPG fingerprint' env SIGNING_KEY_FINGERPRINT='AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA'
expect_failure 'incorrect GPG passphrase' env GPG_PASSPHRASE='incorrect-gpg-passphrase'

echo 'All release signing preflight tests passed.'
