#!/usr/bin/env bash
# Validate all production signing inputs before a Draft Release is created.
# Expects ANDROID_KEYSTORE_BASE64, ANDROID_KEY_ALIAS, ANDROID_KEYSTORE_PASSWORD,
# ANDROID_KEY_PASSWORD, GPG_PRIVATE_KEY, GPG_PASSPHRASE and
# SIGNING_KEY_FINGERPRINT. Never prints secret values.
set -euo pipefail

required=(
  ANDROID_KEYSTORE_BASE64
  ANDROID_KEY_ALIAS
  ANDROID_KEYSTORE_PASSWORD
  ANDROID_KEY_PASSWORD
  GPG_PRIVATE_KEY
  GPG_PASSPHRASE
  SIGNING_KEY_FINGERPRINT
)
for name in "${required[@]}"; do
  if [[ -z "${!name:-}" ]]; then
    echo "::error title=Missing signing input::$name is not configured in the Production environment."
    exit 1
  fi
done

work_dir="$(mktemp -d)"
export GNUPGHOME="$work_dir/gnupg"
mkdir -m 700 "$GNUPGHOME"
trap 'rm -rf "$work_dir"' EXIT

keystore="$work_dir/release.keystore"
if ! printf '%s' "$ANDROID_KEYSTORE_BASE64" | base64 --decode > "$keystore" 2>/dev/null || [[ ! -s "$keystore" ]]; then
  echo "::error title=Invalid Android keystore::ANDROID_KEYSTORE_BASE64 is not valid base64 keystore data."
  exit 1
fi

# Validate store password and alias, then force keytool to extract the private
# key using the configured key password into a disposable PKCS12 copy. The
# original signing keystore is never modified or exported from the runner.
if ! keytool -list -keystore "$keystore" \
  -storepass "$ANDROID_KEYSTORE_PASSWORD" \
  -alias "$ANDROID_KEY_ALIAS" >/dev/null 2>&1; then
  echo "::error title=Invalid Android keystore credentials::The keystore password or alias is invalid."
  exit 1
fi
if ! keytool -importkeystore -noprompt \
  -srckeystore "$keystore" \
  -srcstorepass "$ANDROID_KEYSTORE_PASSWORD" \
  -srcalias "$ANDROID_KEY_ALIAS" \
  -srckeypass "$ANDROID_KEY_PASSWORD" \
  -destkeystore "$work_dir/validated-key.p12" \
  -deststoretype PKCS12 \
  -deststorepass 'AudioGoPreflightTemp-Only-Not-A-Secret-42' \
  -destkeypass 'AudioGoPreflightTemp-Only-Not-A-Secret-42' \
  >/dev/null 2>&1; then
  echo "::error title=Invalid Android key password::The configured key password could not unlock the selected signing key."
  exit 1
fi

if ! printf '%s\n' "$GPG_PRIVATE_KEY" | gpg --batch --import >/dev/null 2>&1; then
  echo "::error title=Invalid GPG key::GPG_PRIVATE_KEY could not be imported."
  exit 1
fi
expected_fingerprint="${SIGNING_KEY_FINGERPRINT//[[:space:]]/}"
if ! gpg --list-secret-keys --with-colons \
  | awk -F: '$1 == "fpr" { print $10 }' \
  | grep -Fxiq "$expected_fingerprint"; then
  echo "::error title=Unexpected GPG key::Imported private key does not match the pinned release fingerprint."
  exit 1
fi

printf '%s\n' 'Audio-Go release signing preflight verification' > "$work_dir/probe.txt"
if ! printf '%s' "$GPG_PASSPHRASE" | gpg --batch --yes \
  --pinentry-mode loopback --passphrase-fd 0 \
  --local-user "$expected_fingerprint" \
  --detach-sign --armor \
  --output "$work_dir/probe.txt.asc" "$work_dir/probe.txt" >/dev/null 2>&1; then
  echo "::error title=Invalid GPG passphrase::The configured passphrase could not unlock the pinned signing key."
  exit 1
fi
if ! gpg --batch --verify "$work_dir/probe.txt.asc" "$work_dir/probe.txt" >/dev/null 2>&1; then
  echo "::error title=GPG signing self-test failed::The temporary signature did not verify."
  exit 1
fi

echo "PASS: Android keystore, alias, store/key passwords, pinned GPG fingerprint and GPG passphrase are valid."
echo "No signing material was printed, persisted, or uploaded by this preflight."
