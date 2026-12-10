#!/usr/bin/env bash
# Generate updater.json with SHA-256 checksums for all release assets.
# Expects env vars: TAG, REPO
set -euo pipefail

TAG="${TAG:?TAG is required}"
REPO="${REPO:?REPO is required}"

VERSION="${TAG#v}"
PUB_DATE=$(date -u +"%Y-%m-%dT%H:%M:%SZ")
BASE_URL="https://github.com/${REPO}/releases/download/${TAG}"

# Download all release artifacts to compute SHA-256 checksums.
mkdir -p dl
declare -A FILES=(
  ["windows-x86_64"]="gemacast-pc-x86_64-pc-windows-msvc.msi"
  ["android"]="gemacast-mobile-universal.apk"
)

declare -A SIGS=(
  ["windows-x86_64"]="gemacast-pc-x86_64-pc-windows-msvc.msi.sig"
  ["android"]="gemacast-mobile-universal.apk.sig"
)

# Download each artifact, hash it, and add it to the platform map.
#
# A platform whose artifact cannot be fetched is OMITTED rather than published
# with an empty sha256. The digest is the only integrity check the client
# performs on a downloaded update, so a digest-less entry is refused there — and
# omitting the platform fails closed more gracefully than shipping one: the
# client reports "no entry for platform" and simply does not offer an update,
# instead of downloading an artifact and then rejecting it.
PLATFORMS_JSON="{}"
MISSING=()

for platform in "${!FILES[@]}"; do
  file="${FILES[$platform]}"
  sig="${SIGS[$platform]}"

  if ! gh release download "$TAG" --pattern "$file" --dir dl --repo "$REPO" 2>/dev/null; then
    echo "::error::Required release artifact is missing: $file (platform '$platform')" >&2
    MISSING+=("$platform:$file")
    continue
  fi

  if ! gh release download "$TAG" --pattern "$sig" --dir dl --repo "$REPO" 2>/dev/null || [[ ! -s "dl/$sig" ]]; then
    echo "::error::Required detached GPG signature is missing: $sig (platform '$platform')" >&2
    MISSING+=("$platform:$sig")
    continue
  fi

  hash=$(sha256sum "dl/$file" | cut -d' ' -f1)
  echo "SHA-256 for $platform ($file): $hash"

  PLATFORMS_JSON=$(jq -n \
    --argjson acc "$PLATFORMS_JSON" \
    --arg key "$platform" \
    --arg url "${BASE_URL}/${file}" \
    --arg sig "${BASE_URL}/${sig}" \
    --arg hash "$hash" \
    '$acc + { ($key): { url: $url, signature: $sig, sha256: $hash } }')
done

# A manifest with no platforms would make every client report "no entry for
# platform" — indistinguishable from a deliberate drop, and silent. Fail instead.
if [[ "$(jq -r 'length' <<<"$PLATFORMS_JSON")" -eq 0 ]]; then
  echo "ERROR: no release artifact could be downloaded and hashed; refusing to" >&2
  echo "generate an empty updater.json." >&2
  exit 1
fi

if [[ ${#MISSING[@]} -gt 0 ]]; then
  echo "::error::Required first-release assets/signatures missing: ${MISSING[*]}" >&2
  echo "Refusing to publish a partial updater manifest for the Windows + Android first release." >&2
  exit 1
fi

jq -n \
  --arg version "$VERSION" \
  --arg pub_date "$PUB_DATE" \
  --argjson platforms "$PLATFORMS_JSON" \
  '{ version: $version, pub_date: $pub_date, platforms: $platforms }' > updater.json

echo "Generated updater.json:"
cat updater.json
