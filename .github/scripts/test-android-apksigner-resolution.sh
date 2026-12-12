#!/usr/bin/env bash
# Prevent release APK verification from selecting non-executable completion stubs.
set -euo pipefail

workflow=".github/workflows/release.yml"
fail() { echo "FAIL: $*" >&2; exit 1; }
require() {
  grep -Fq -- "$1" "$workflow" || fail "missing Android release-tool resolver contract: $1"
}

require 'AAPT2="$(command -v aapt2 2>/dev/null || true)"'
require 'APKSIGNER="$(command -v apksigner 2>/dev/null || true)"'
require 'find "${ANDROID_HOME}/build-tools" -type f -name "apksigner" -perm /111'
require 'find "${ANDROID_HOME}/build-tools" -type f -name "aapt2" -perm /111'
require '[[ -z "$APKSIGNER" || ! -x "$APKSIGNER" ]]'
require '[[ -z "$AAPT2" || ! -x "$AAPT2" ]]'

if grep -Fq 'find /usr "$ANDROID_HOME" -name "apksigner"' "$workflow"; then
  fail "do not search all of /usr for apksigner; that finds bash-completion stubs"
fi
if grep -Fq '/usr/share/bash-completion/completions' "$workflow"; then
  fail "bash-completion files must never be considered Android build tools"
fi

echo "PASS: release APK verifier resolves executable AAPT2/apksigner from PATH or Android SDK build-tools only."
