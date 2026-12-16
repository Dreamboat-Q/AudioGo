#!/usr/bin/env bash
# Validate that the main-branch tag publisher follows the current stable
# workspace version, rather than being permanently pinned to the first release.
set -euo pipefail

workflow=".github/workflows/publish-release-tag.yml"
fail() { echo "FAIL: $*" >&2; exit 1; }
require() { grep -Fq -- "$1" "$workflow" || fail "missing tag workflow contract: $1"; }

version="$(tr -d '[:space:]' < version.txt)"
[[ "$version" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || fail "version.txt is not stable MAJOR.MINOR.PATCH: $version"
if grep -Eq "version.outputs.version == '1\.0\.0'|only publishes the requested 1\.0\.0" "$workflow"; then
  fail "tag workflow is still hardcoded to v1.0.0"
fi
require 'Validate the release version contract'
require 'Validate signing materials before creating the release tag'
require 'bash .github/scripts/preflight-release-signing.sh'
require 'tag="v${VERSION}"'
require 'refs/tags/${tag}^{}'
require 'gh workflow run release.yml --ref main'
require 'retarget_unpublished:'
require 'expected_tag_object_sha:'
require 'expected_tag_commit_sha:'
require 'RETARGET_UNPUBLISHED:'
require 'EXPECTED_TAG_OBJECT_SHA:'
require 'EXPECTED_TAG_COMMIT_SHA:'
require 'known_failed_source="785703d5104671f845b8efb08329648963973a53"'
require 'git push --force-with-lease='
require 'remote_tag_object'
require 'git tag -fa "$tag" "$GITHUB_SHA" -m "Audio-Go $VERSION"'
require 'if [[ "$http_code" != "404" ]]'
require 'releases/tags/$tag'
require '.github/release/v1.1.0-retarget-authorization.txt'
require '.github/release/v1.1.0-retry-authorization.txt'
require 'if [[ "$GITHUB_EVENT_NAME" == "push" ]]; then'
require 'initial_changed="$(git diff --name-only'
require 'retry_changed="$(git diff --name-only'
require 'read -r EXPECTED_TAG_OBJECT_SHA EXPECTED_TAG_COMMIT_SHA < "$retry_authorization_file"'
require 'RETARGET_UNPUBLISHED=true'
require 'if [[ "$VERSION" != "1.1.0" ]]; then'
require 'EXPECTED_TAG_OBJECT_SHA="$(tr -d'
authorization_file=".github/release/v1.1.0-retarget-authorization.txt"
[[ -f "$authorization_file" ]] || fail "one-shot v1.1.0 recovery authorization file is missing"
expected_tag_object_sha="eaf703dbc74745afa36d0913a66c208884271836"
actual_tag_object_sha="$(tr -d '[:space:]' < "$authorization_file")"
[[ "$actual_tag_object_sha" == "$expected_tag_object_sha" ]] || fail "one-shot recovery authorization does not match the known current annotated tag object"
retry_authorization_file=".github/release/v1.1.0-retry-authorization.txt"
[[ -f "$retry_authorization_file" ]] || fail "v1.1.0 retry authorization file is missing"
read -r actual_retry_tag_object_sha actual_retry_tag_commit_sha < "$retry_authorization_file"
[[ "$actual_retry_tag_object_sha" == "9bf540530ace1c6a63e724ac3468220574487ab6" ]] || fail "retry marker tag-object SHA does not match the exact recovered tag"
[[ "$actual_retry_tag_commit_sha" == "fee41771550e9f547ab2a4788a21e58c4d48fc4b" ]] || fail "retry marker peeled commit SHA does not match the exact recovered commit"
require 'retry_tag_object="9bf540530ace1c6a63e724ac3468220574487ab6"'
require 'retry_tag_commit="fee41771550e9f547ab2a4788a21e58c4d48fc4b"'
require 'ensure_release_absent'

release_workflow=".github/workflows/release.yml"
require_release() {
  grep -Fq -- "$1" "$release_workflow" || fail "missing release build parity contract: $1"
}
require_release "if: ${{ startsWith(matrix.runner, 'windows-') }}"
require_release "bun run icons:generate"
require_release "python .github/scripts/verify-png-assets.py"
if grep -Fq "if: ${{ matrix.runner == 'windows-latest' }}" "$release_workflow"; then
  fail "Windows icon generation must not depend on the obsolete windows-latest runner label"
fi
if grep -Fq 'git push --force origin' "$workflow"; then
  fail "unconditional force-push must never be used for tag recovery"
fi

python3 - "$version" <<'PY'
import json
import re
import sys
from pathlib import Path

expected = sys.argv[1]
cargo_text = Path("Cargo.toml").read_text()
lock_text = Path("Cargo.lock").read_text()
cargo_match = re.search(
    r'(?ms)^\[workspace\.package\]\s+.*?^version\s*=\s*"([^"]+)"',
    cargo_text,
)
if not cargo_match:
    raise SystemExit("FAIL: Cargo.toml workspace package version was not found")
package = json.loads(Path("gemacast-mobile/package.json").read_text())
tauri = json.loads(Path("gemacast-mobile/src-tauri/tauri.conf.json").read_text())
manifest = json.loads(Path(".release-please-manifest.json").read_text())
values = {
    "Cargo.toml": cargo_match.group(1),
    "package.json": package["version"],
    "tauri.conf.json": tauri["version"],
    "release-please manifest": manifest["."],
}
workspace = {}
blocks = re.findall(r'(?ms)^\[\[package\]\]\n(.*?)(?=^\[\[package\]\]|\Z)', lock_text)
for block in blocks:
    name = re.search(r'(?m)^name\s*=\s*"([^"]+)"', block)
    version = re.search(r'(?m)^version\s*=\s*"([^"]+)"', block)
    if name and version and name.group(1) in {"gemacast-core", "gemacast-mobile", "gemacast-pc"}:
        workspace[name.group(1)] = version.group(1)
if set(workspace) != {"gemacast-core", "gemacast-mobile", "gemacast-pc"}:
    raise SystemExit(f"FAIL: unexpected Cargo.lock workspace packages: {workspace}")
values.update({f"Cargo.lock:{name}": version for name, version in workspace.items()})
mismatches = {name: version for name, version in values.items() if version != expected}
if mismatches:
    raise SystemExit(f"FAIL: release version mismatch; expected {expected}: {mismatches}")
print(f"PASS: release tag workflow follows the complete Audio-Go {expected} version contract.")
PY

preflight_line="$(grep -nF 'Validate signing materials before creating the release tag' "$workflow" | cut -d: -f1)"
tag_line="$(grep -nF 'Push annotated release tag' "$workflow" | cut -d: -f1)"
[[ -n "$preflight_line" && -n "$tag_line" && "$preflight_line" -lt "$tag_line" ]] || fail "signing preflight must precede tag creation"
