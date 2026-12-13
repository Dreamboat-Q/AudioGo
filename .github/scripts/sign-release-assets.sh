#!/usr/bin/env bash
# Sign and immediately verify every distributable release asset with the
# explicitly pinned Audio-Go signing identity.
# Expects env vars: GPG_PASSPHRASE, SIGNING_KEY_FINGERPRINT.
# Must be run from the directory containing the downloaded assets.
set -euo pipefail

GPG_PASSPHRASE="${GPG_PASSPHRASE:?GPG_PASSPHRASE is required}"
SIGNING_KEY_FINGERPRINT="${SIGNING_KEY_FINGERPRINT:?SIGNING_KEY_FINGERPRINT is required}"

cd assets
SIGNED=0
for file in *.msi *.zip *.apk; do
  if [ -f "$file" ]; then
    signature="${file}.sig"
    printf '%s\n' "$GPG_PASSPHRASE" | gpg --batch --yes --pinentry-mode loopback \
      --passphrase-fd 0 \
      --local-user "$SIGNING_KEY_FINGERPRINT" \
      --detach-sign --armor --output "$signature" "$file"

    if ! status_output="$(gpg --batch --status-fd 1 --verify "$signature" "$file" 2>/dev/null)"; then
      echo "::error::GPG verification failed for $file"
      exit 1
    fi
    if ! awk -v expected="$SIGNING_KEY_FINGERPRINT" \
      '$1 == "[GNUPG:]" && $2 == "VALIDSIG" && ($3 == expected || $12 == expected) { valid = 1 } END { exit !valid }' \
      <<< "$status_output"; then
      echo "::error::GPG signature for $file is valid but was not made by the pinned Audio-Go key"
      exit 1
    fi
    SIGNED=$((SIGNED+1))
    echo "Verified pinned-key signature: $file"
  fi
done

if [ "$SIGNED" -eq 0 ]; then
  echo "::error::No files were signed — check that release assets were downloaded"
  exit 1
fi
echo "Signed and verified $SIGNED file(s) with $SIGNING_KEY_FINGERPRINT"
