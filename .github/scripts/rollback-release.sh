#!/usr/bin/env bash
# Remove only a Draft Release created by this run.
# Delete the semantic tag only when the tag-creation workflow explicitly says
# this run created it. Existing drafts and pre-existing tags are preserved.
#
# Version files are intentionally preserved. Never create a rollback branch or
# PR: repository policy does not permit GITHUB_TOKEN to create/approve PRs.
# Expects env vars: TAG, REPO, GH_TOKEN; optional TAG_CREATED (default false).
set -euo pipefail

TAG="${TAG:?TAG is required}"
REPO="${REPO:?REPO is required}"
TAG_CREATED="${TAG_CREATED:-false}"

if [[ ! "$TAG" =~ ^v?[0-9]+[.][0-9]+[.][0-9]+([-+][A-Za-z0-9.-]+)?$ ]]; then
  echo "::error::Refusing rollback for non-semantic release tag: $TAG"
  exit 1
fi

echo "=== CLEANUP: Unverified release ==="
echo "Tag: $TAG"
echo "Repository: $REPO"
echo "Version files will be preserved so this version can be retried."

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
    echo "No GitHub Release exists for $TAG; preserving the tag because no Draft Release proves ownership."
    exit 0
    ;;
  200)
    is_draft="$(jq -r '.draft' "$release_json")"
    if [[ "$is_draft" != "true" ]]; then
      echo "::error::Release $TAG is already public. Refusing to delete its Release or tag."
      exit 1
    fi
    ;;
  *)
    echo "::error::Could not verify Release state for $TAG (HTTP $http_code). Refusing cleanup."
    cat "$release_json"
    exit 1
    ;;
esac

gh release delete "$TAG" --yes --repo "$REPO"
echo "Draft GitHub Release deleted."

if [[ "$TAG_CREATED" != "true" ]]; then
  echo "Tag $TAG was not created by this run; preserving it for a safe retry."
else
  set +e
  tag_lookup="$(git ls-remote --exit-code --tags origin "refs/tags/$TAG" 2>&1)"
  tag_status=$?
  set -e
  case "$tag_status" in
    0)
      git push origin ":refs/tags/$TAG"
      echo "Tag created by this run was deleted."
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
fi

echo "=== CLEANUP COMPLETE ==="
echo "Version files and pre-existing tags were preserved."
echo "No rollback branch or PR was created."
echo "After fixing the failed gate, rerun Release against the preserved tag."
