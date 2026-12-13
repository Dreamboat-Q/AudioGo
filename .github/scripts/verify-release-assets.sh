#!/usr/bin/env bash
set -euo pipefail

TAG="\${TAG:?TAG is required}"
EXPECTED_ASSETS=(
  "Audio-Go-Setup.exe"
  "Audio-Go-Setup.exe.sig"
  "Audio-Go-Android.apk"
  "Audio-Go-Android.apk.sig"
  "pubkey.asc"
  "updater.json"
)

is_primary_asset() {
  case "$1" in
    Audio-Go-Setup.exe|Audio-Go-Setup.exe.sig|Audio-Go-Android.apk|Audio-Go-Android.apk.sig|pubkey.asc|updater.json)
      return 0
      ;;
    *)
      return 1
      ;;
  esac
}

while IFS= read -r asset; do
  [[ -z "$asset" ]] && continue
  if ! is_primary_asset "$asset"; then
    echo "Removing non-primary release asset: $asset"
    gh release delete-asset "$TAG" "$asset" --yes
  fi
done < <(gh release view "$TAG" --json assets --jq '.assets[].name')

actual_assets="$(gh release view "$TAG" --json assets --jq '.assets[].name' | LC_ALL=C sort)"
expected_assets="$(printf '%s\n' "\${EXPECTED_ASSETS[@]}" | LC_ALL=C sort)"
if [[ "$actual_assets" != "$expected_assets" ]]; then
  echo "::error::Unexpected final release asset set:"
  printf '%s\n' "$actual_assets"
  exit 1
fi

echo "PASS: release contains exactly the six primary installer, signature, key and updater assets."
