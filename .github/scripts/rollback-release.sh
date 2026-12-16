#!/usr/bin/env bash
# Remove only a Draft Release created by this run.
# The release-list API is required because GET /releases/tags/{tag} does not
# reliably return private Drafts. Never delete a public Release.
#
# Delete the semantic tag only when this run created it and the remote
# annotated tag still peels to this exact release commit. Use a tag-object
# compare-and-swap lease so a concurrent tag update is preserved.
#
# Version files are intentionally preserved. Never create a rollback branch or
# PR: repository policy does not permit GITHUB_TOKEN to create/approve PRs.
# Expects env vars: TAG, REPO, GH_TOKEN; optional TAG_CREATED (default false)
# and TAG_TARGET_SHA (required when TAG_CREATED=true).
set -euo pipefail

TAG="${TAG:?TAG is required}"
REPO="${REPO:?REPO is required}"
TAG_CREATED="${TAG_CREATED:-false}"
TAG_TARGET_SHA="${TAG_TARGET_SHA:-}"

if [[ ! "$TAG" =~ ^v?[0-9]+[.][0-9]+[.][0-9]+([-+][A-Za-z0-9.-]+)?$ ]]; then
  echo "::error::Refusing rollback for non-semantic release tag: $TAG"
  exit 1
fi

echo "=== CLEANUP: Unverified release ==="
echo "Tag: $TAG"
echo "Repository: $REPO"
echo "Version files will be preserved so this version can be retried."

release_json="$(mktemp)"
verify_json="$(mktemp)"
trap 'rm -f "$release_json" "$verify_json"' EXIT
api_base="${GITHUB_API_URL:-https://api.github.com}/repos/${REPO}"
release_list_url="$api_base/releases?per_page=100"
http_code="$(curl -sS -o "$release_json" -w '%{http_code}' \
  -H "Authorization: Bearer ${GH_TOKEN:?GH_TOKEN is required}" \
  -H "Accept: application/vnd.github+json" \
  -H "X-GitHub-Api-Version: 2022-11-28" \
  "$release_list_url")"

if [[ "$http_code" != "200" ]]; then
  echo "::error::Could not list Releases and Drafts for $TAG (HTTP $http_code). Refusing cleanup."
  cat "$release_json"
  exit 1
fi

draft_release_id="$(jq -r --arg tag "$TAG" '[.[] | select(.tag_name == $tag and .draft == true)] | .[0].id // empty' "$release_json")"
public_release_id="$(jq -r --arg tag "$TAG" '[.[] | select(.tag_name == $tag and .draft == false)] | .[0].id // empty' "$release_json")"

if [[ -n "$public_release_id" ]]; then
  echo "::error::Release $TAG is already public. Refusing to delete its Release or tag."
  exit 1
fi

if [[ -z "$draft_release_id" ]]; then
  echo "::error::No Draft Release for $TAG was found, although the host job reported that this run created one. Preserving the tag; manual reconciliation is required."
  exit 1
fi

tag_object_sha=""
if [[ "$TAG_CREATED" == "true" ]]; then
  if [[ ! "$TAG_TARGET_SHA" =~ ^[0-9a-f]{40}$ ]]; then
    echo "::error::TAG_CREATED=true requires the exact 40-character TAG_TARGET_SHA. Preserving Draft and tag."
    exit 1
  fi

  tag_refs="$(git ls-remote origin "refs/tags/$TAG" "refs/tags/$TAG^{}")"
  tag_object_sha="$(awk -v ref="refs/tags/$TAG" '$2 == ref { print $1 }' <<< "$tag_refs")"
  tag_commit_sha="$(awk -v ref="refs/tags/$TAG^{}" '$2 == ref { print $1 }' <<< "$tag_refs")"

  if [[ -z "$tag_object_sha" ]]; then
    echo "Tag $TAG is already absent; the Draft can still be safely removed."
  elif [[ "$tag_commit_sha" != "$TAG_TARGET_SHA" ]]; then
    echo "::error::The remote tag does not peel to this run's exact release commit. Preserving Draft and tag."
    printf '%s\n' "$tag_refs"
    exit 1
  fi
fi

echo "Deleting Draft Release $TAG (release id $draft_release_id)."
gh api --method DELETE "repos/$REPO/releases/$draft_release_id"

http_code="$(curl -sS -o "$verify_json" -w '%{http_code}' \
  -H "Authorization: Bearer $GH_TOKEN" \
  -H "Accept: application/vnd.github+json" \
  -H "X-GitHub-Api-Version: 2022-11-28" \
  "$release_list_url")"
if [[ "$http_code" != "200" ]]; then
  echo "::error::Could not verify Draft deletion (HTTP $http_code)."
  cat "$verify_json"
  exit 1
fi
if jq -e --arg tag "$TAG" 'any(.[]; .tag_name == $tag)' "$verify_json" >/dev/null; then
  echo "::error::A Release entry for $TAG still exists after Draft deletion."
  exit 1
fi
echo "Draft GitHub Release deleted and verified."

if [[ "$TAG_CREATED" != "true" ]]; then
  echo "Tag $TAG was not created by this run; preserving it for a safe retry."
else
  if [[ -z "$tag_object_sha" ]]; then
    echo "Tag $TAG was already absent; no tag deletion was needed."
  else
    git push --force-with-lease="refs/tags/$TAG:$tag_object_sha" origin ":refs/tags/$TAG"
    remaining_tag="$(git ls-remote origin "refs/tags/$TAG" "refs/tags/$TAG^{}")"
    if [[ -n "$remaining_tag" ]]; then
      echo "::error::Tag $TAG still exists after compare-and-swap deletion."
      printf '%s\n' "$remaining_tag"
      exit 1
    fi
    echo "Tag created by this run was deleted with an exact tag-object lease."
  fi
fi

echo "=== CLEANUP COMPLETE ==="
echo "Version files and pre-existing tags were preserved."
echo "No rollback branch or PR was created."
echo "After fixing the failed gate, rerun Release against the preserved source."
