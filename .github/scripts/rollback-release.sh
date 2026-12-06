#!/usr/bin/env bash
# Remove only an unverified Draft Release and its tag after a failed publication.
#
# Version files are intentionally preserved. A release version bump remains the
# source-of-truth candidate and can be rebuilt with the same version after the
# underlying issue is fixed. Never create a rollback branch or PR: repository
# policy does not permit GITHUB_TOKEN to create/approve PRs.
# Expects env vars: TAG, REPO, GH_TOKEN
set -euo pipefail

TAG="${TAG:?TAG is required}"
REPO="${REPO:?REPO is required}"

# This script is only allowed to delete semantic release tags.
if [[ ! "$TAG" =~ ^v?[0-9]+\.[0-9]+\.[0-9]+([-+][A-Za-z0-9.-]+)?$ ]]; then
  echo "::error::Refusing rollback for non-semantic release tag: $TAG"
  exit 1
fi

echo "=== CLEANUP: Unverified release ==="
echo "Tag: $TAG"
echo "Repository: $REPO"
echo "Version files will be preserved so this version can be retried."

# Independently verify that a Release is still a Draft before deleting anything.
release_json="$(mktemp)"
trap 'rm -f "$release_json"' EXIT
api_url="${GITHUB_API_URL:-https://api.github.com}/repos/${REPO}/releases/tags/${TAG}"
http_code="$(curl -sS -o "$release_json" -w '%{http_code}' \
  -H "Authorization: Bearer ${GH_TOKEN:?GH_TOKEN is required}" \
  -H "Accept: application/vnd.github+json" \
  -H "X-GitHub-Api-Version: 2022-11-28" \
  "$api_url")"

case "$http_code" in
  404)
    echo "No GitHub Release exists for $TAG; tag cleanup may continue."
    ;;
  200)
    is_draft="$(jq -r '.draft' "$release_json")"
    if [[ "$is_draft" != "true" ]]; then
      echo "::error::Release $TAG is already public. Refusing to delete its Release or tag."
      exit 1
    fi
    echo "Release $TAG is still a Draft; cleanup may continue."
    ;;
  *)
    echo "::error::Could not verify Release state for $TAG (HTTP $http_code). Refusing cleanup."
    cat "$release_json"
    exit 1
    ;;
esac

if [[ "$http_code" == "200" ]]; then
  gh release delete "$TAG" --yes --repo "$REPO"
  echo "Draft GitHub Release deleted."
fi

set +e
tag_lookup="$(git ls-remote --exit-code --tags origin "refs/tags/$TAG" 2>&1)"
tag_status=$?
set -e
case "$tag_status" in
  0)
    git push origin ":refs/tags/$TAG"
    echo "Remote tag deleted."
    ;;
  2)
    echo "No remote tag exists for $TAG."
    ;;
  *)
    echo "::error::Could not verify remote tag state (git ls-remote exit $tag_status). Refusing to claim cleanup succeeded."
    printf '%s\n' "$tag_lookup"
    exit 1
    ;;
esac

echo "=== CLEANUP COMPLETE ==="
echo "Version files were not changed."
echo "No rollback branch or PR was created."
echo "After fixing the failed gate, recreate $TAG on the validated main commit and rerun Release."
