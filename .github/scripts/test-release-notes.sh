#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
mkdir -p "$TMP/bin"

cat > "$TMP/bin/gh" <<'GH'
#!/usr/bin/env bash
set -euo pipefail
[[ "$1" == "release" && "$2" == "edit" ]] || exit 2
notes_file=""
while (($#)); do
  if [[ "$1" == "--notes-file" ]]; then
    notes_file="$2"
    break
  fi
  shift
done
[[ -n "$notes_file" && -s "$notes_file" ]]
cp "$notes_file" "$TEST_CAPTURE"
GH
chmod +x "$TMP/bin/gh"

(
  cd "$TMP"
  PATH="$TMP/bin:$PATH" \
    TAG="v1.1.0" \
    REPO="Dreamboat-Q/AudioGo" \
    SIGNING_KEY_FINGERPRINT="2F524D87BE62002ECC64F3B191328E45634037AA" \
    TEST_CAPTURE="$TMP/captured-notes.md" \
    bash "$ROOT/.github/scripts/generate-release-notes.sh"
)

grep -Fq "## Audio-Go 1.1.0" "$TMP/captured-notes.md"
grep -Fq "Audio-Go-Setup.exe" "$TMP/captured-notes.md"
grep -Fq "Audio-Go-Android.apk" "$TMP/captured-notes.md"
grep -Fq "请手动下载安装本版本一次" "$TMP/captured-notes.md"
grep -Fq "后续更新将使用 Audio-Go 自己的发布源" "$TMP/captured-notes.md"
grep -Fq "2F524D87BE62002ECC64F3B191328E45634037AA" "$TMP/captured-notes.md"
[[ "$(grep -Fxc '```sh' "$TMP/captured-notes.md")" -eq 1 ]]
[[ "$(grep -Fxc '```' "$TMP/captured-notes.md")" -eq 1 ]]
! grep -Eq 'gemacast|Gemacast|MSI Installer|portable ZIP' "$TMP/captured-notes.md"
echo "PASS: Chinese-first release notes contain exactly the two primary download references and literal signature instructions."
