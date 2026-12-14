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

python3 - "$version" <<'PY'
import json
import sys
import tomllib
from pathlib import Path

expected = sys.argv[1]
cargo = tomllib.loads(Path("Cargo.toml").read_text())
lock = tomllib.loads(Path("Cargo.lock").read_text())
package = json.loads(Path("gemacast-mobile/package.json").read_text())
tauri = json.loads(Path("gemacast-mobile/src-tauri/tauri.conf.json").read_text())
manifest = json.loads(Path(".release-please-manifest.json").read_text())
values = {
    "Cargo.toml": cargo["workspace"]["package"]["version"],
    "package.json": package["version"],
    "tauri.conf.json": tauri["version"],
    "release-please manifest": manifest["."],
}
workspace = {
    p["name"]: p["version"]
    for p in lock["package"]
    if p["name"] in {"gemacast-core", "gemacast-mobile", "gemacast-pc"}
}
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
