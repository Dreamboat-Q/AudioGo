#!/usr/bin/env bash
# Static workflow-contract regression checks. These assert the security-critical
# release-resume guards remain wired into the bounded retry workflow; they do not
# replace the hosted private-Draft / tag-provenance integration run.
set -euo pipefail

workflow=".github/workflows/resume-v1.0.0-release.yml"
fail() { echo "FAIL: $*" >&2; exit 1; }
require() {
  grep -Fq -- "$1" "$workflow" || fail "missing required workflow contract: $1"
}

require "  actions: write"
require "  contents: write"
require "  workflow_dispatch:"
require "github.event_name != 'workflow_dispatch'"
require "github.ref == 'refs/heads/main'"
require "    environment: Production"
require "uses: actions/setup-java@v4"
require "Validate production signing materials before any tag mutation"
require "bash .github/scripts/preflight-release-signing.sh"
require 'ANDROID_KEYSTORE_BASE64: ${{ secrets.ANDROID_KEYSTORE_BASE64 }}'
require 'ANDROID_KEY_ALIAS: ${{ secrets.ANDROID_KEY_ALIAS }}'
require 'ANDROID_KEYSTORE_PASSWORD: ${{ secrets.ANDROID_KEYSTORE_PASSWORD }}'
require 'ANDROID_KEY_PASSWORD: ${{ secrets.ANDROID_KEY_PASSWORD }}'
require 'GPG_PRIVATE_KEY: ${{ secrets.GPG_PRIVATE_KEY }}'
require 'GPG_PASSPHRASE: ${{ secrets.GPG_PASSPHRASE }}'
require 'SIGNING_KEY_FINGERPRINT: 2F524D87BE62002ECC64F3B191328E45634037AA'
require 'RELEASE_ID: "476258595"'
require 'PREVIOUS_TAG_COMMIT: c410f27ffa49d7456b6f5d3c68e0513e398b35b2'
require 'FAILED_UNPUBLISHED_TAG_COMMIT: 77f367cf029b742cbfbdc96bf612ebb4c36dea81'
require 'SOURCE_SHA: ${{ github.sha }}'
require 'release_tag'
require 'is_draft'
require '[[ "${release_tag}" != "${TAG}" || "${is_draft}" != "true" ]]'
require 'refs/tags/${TAG}^{}'
require 'old_tag_ref="$(git ls-remote origin "refs/tags/${TAG}"'
require 'current_tag_ref="$(git ls-remote origin "refs/tags/${TAG}"'
require 'git push --force-with-lease="refs/tags/${TAG}:${old_tag_ref}" origin "refs/tags/${TAG}"'
require '[[ "${old_target}" == "${SOURCE_SHA}" ]]'
require '[[ "${old_target}" == "${PREVIOUS_TAG_COMMIT}" || "${old_target}" == "${FAILED_UNPUBLISHED_TAG_COMMIT}" ]]'
require '[[ "${new_target}" != "${SOURCE_SHA}" ]]'
require 'gh workflow run release.yml --repo "${REPOSITORY}" --ref "${TAG}" --field tag="${TAG}" --field tag_created=false'

if grep -Eq 'git push --force([[:space:]]|$)' "$workflow"; then
  fail "tag update must use an expected-old-ref lease, not an unconditional force push"
fi
if grep -Fq 'gh release view' "$workflow"; then
  fail "tag-based gh release view lookup must not return"
fi
if grep -Eq 'ref: main|--ref main' "$workflow"; then
  fail "resume must build from the exact triggering/tag SHA, not floating main"
fi

preflight_line="$(grep -nF 'Validate production signing materials before any tag mutation' "$workflow" | cut -d: -f1)"
tag_step_line="$(grep -nF 'Verify release workflow and private Draft, then align the unpublished tag' "$workflow" | cut -d: -f1)"
if [[ -z "$preflight_line" || -z "$tag_step_line" || "$preflight_line" -ge "$tag_step_line" ]]; then
  fail "Production signing preflight must run before Draft/tag verification and any tag mutation"
fi

echo "PASS: release-resume workflow validates Production signing materials before tag mutation and retains private-Draft, allowlisted-tag, exact-source and tag-dispatch guards."
