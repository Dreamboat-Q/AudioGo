#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "\${BASH_SOURCE[0]}")/../.." && pwd)"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
mkdir -p "$TMP/bin"

cat > "$TMP/bin/gh" <<'GH'
#!/usr/bin/env bash
set -euo pipefail
[[ "$1" == "release" ]] || exit 2
case "$2" in
  view)
    cat "$MOCK_ASSETS_FILE"
    ;;
  delete-asset)
    asset="$4"
    tmp_file="\${MOCK_ASSETS_FILE}.tmp"
    awk -v target="$asset" '$0 != target' "$MOCK_ASSETS_FILE" > "$tmp_file"
    mv "$tmp_file" "$MOCK_ASSETS_FILE"
    ;;
  *)
    exit 2
    ;;
esac
GH
chmod +x "$TMP/bin/gh"

cat > "$TMP/assets.txt" <<'ASSETS'
Audio-Go-Setup.exe
Audio-Go-Setup.exe.sig
Audio-Go-Android.apk
Audio-Go-Android.apk.sig
pubkey.asc
updater.json
Audio-Go-Android-arm64.apk
gemacast-pc-x86_64-pc-windows-msvc.zip
dist-manifest.json
source.tar.gz
ASSETS

PATH="$TMP/bin:$PATH" TAG="v1.1.0" MOCK_ASSETS_FILE="$TMP/assets.txt" \
  bash "$ROOT/.github/scripts/verify-release-assets.sh"

cat > "$TMP/expected.txt" <<'EXPECTED'
Audio-Go-Android.apk
Audio-Go-Android.apk.sig
Audio-Go-Setup.exe
Audio-Go-Setup.exe.sig
pubkey.asc
updater.json
EXPECTED
LC_ALL=C sort -o "$TMP/expected.txt" "$TMP/expected.txt"
LC_ALL=C sort "$TMP/assets.txt" > "$TMP/actual.txt"
diff -u "$TMP/expected.txt" "$TMP/actual.txt"

awk '$0 != "Audio-Go-Android.apk.sig"' "$TMP/assets.txt" > "$TMP/missing.txt"
if PATH="$TMP/bin:$PATH" TAG="v1.1.0" MOCK_ASSETS_FILE="$TMP/missing.txt" \
  bash "$ROOT/.github/scripts/verify-release-assets.sh"; then
  echo "FAIL: missing required release asset was accepted"
  exit 1
fi

echo "PASS: release asset cleanup removes extras and refuses an incomplete release."
