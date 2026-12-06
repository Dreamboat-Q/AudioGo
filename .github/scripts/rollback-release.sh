#!/usr/bin/env bash
# Rollback a failed release: delete GitHub release, delete tag, revert version bump.
# Version-only revert (CHANGELOGs are left untouched — release-please will regenerate).
# Expects env vars: TAG, REPO, GH_TOKEN (or GH_PAT for pushing to main)
set -euo pipefail

TAG="${TAG:?TAG is required}"
REPO="${REPO:?REPO is required}"

# This script is only allowed to delete version tags. In particular, a typo in
# workflow_dispatch input must never delete an arbitrary ref/release name.
if [[ ! "$TAG" =~ ^v?[0-9]+\.[0-9]+\.[0-9]+([-+][A-Za-z0-9.-]+)?$ ]]; then
  echo "::error::Refusing rollback for non-semantic release tag: $TAG"
  exit 1
fi

CURRENT_VERSION="${TAG#v}"

# A successful public Release must never be removed by a retry/failure path.
# Verify the Release state independently before deleting either the Release
# or its tag. If the API is unavailable, fail closed and preserve both.
release_json="$(mktemp)"
api_url="${GITHUB_API_URL:-https://api.github.com}/repos/${REPO}/releases/tags/${TAG}"
http_code="$(curl -sS -o "$release_json" -w '%{http_code}' \
  -H "Authorization: Bearer ${GH_TOKEN:-}" \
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
    echo "::error::Could not verify Release state for $TAG (HTTP $http_code). Refusing to delete the Release or tag."
    cat "$release_json"
    exit 1
    ;;
esac
rm -f "$release_json"

echo "=== ROLLBACK: Release pipeline failed ==="
echo "Tag: $TAG"
echo "Version: $CURRENT_VERSION"

# ── Step 1: Delete the GitHub Release ─────────────────────────────────────
echo ""
echo "Step 1: Deleting GitHub release for $TAG..."
gh release delete "$TAG" --yes --repo "$REPO" 2>/dev/null && echo "Release deleted." || echo "No release found for $TAG (already deleted or never created)."

# ── Step 2: Delete the remote tag ─────────────────────────────────────────
echo ""
echo "Step 2: Deleting remote tag $TAG..."
git push --delete origin "$TAG" 2>/dev/null && echo "Tag deleted from remote." || echo "Tag $TAG not found on remote."

# ── Step 3: Determine previous version ────────────────────────────────────
echo ""
echo "Step 3: Determining previous version..."
git fetch --tags origin

# `|| true` matters: grep exits 1 when it filters out every line, and
# `pipefail` + `set -e` then kill the script right here, making the guard below
# unreachable. 
PREV_TAG=$(git tag --sort=-version:refname | grep -v "^${TAG}$" | head -1 || true)

if [ -z "$PREV_TAG" ]; then
  # This repository's first-release baseline is already 1.0.0 on main before
  # the v1.0.0 tag is created. With no earlier tag there is no older version
  # to restore; preserve the committed baseline rather than inventing 0.0.0.
  PREV_VERSION="$CURRENT_VERSION"
  RESTORE_VERSION_FILES=false
  echo "No previous release tag found — preserving the existing first-release baseline $PREV_VERSION."
else
  PREV_VERSION="${PREV_TAG#v}"
  RESTORE_VERSION_FILES=true
  echo "Previous version: $PREV_VERSION (from tag $PREV_TAG)"
fi

# ── Step 4: Revert version files on main ──────────────────────────────────
echo ""
echo "Step 4: Reverting version files from $CURRENT_VERSION → $PREV_VERSION..."

git config user.name "github-actions[bot]"
git config user.email "github-actions[bot]@users.noreply.github.com"

git fetch origin main
git checkout -B main origin/main

if [[ "$RESTORE_VERSION_FILES" == "true" ]]; then
  # Restore the last tagged release's version.
  sed -i "s/version = \"$CURRENT_VERSION\"/version = \"$PREV_VERSION\"/" Cargo.toml
  echo "$PREV_VERSION" > version.txt

  if [ -f gemacast-mobile/package.json ]; then
    jq --arg v "$PREV_VERSION" '.version = $v' gemacast-mobile/package.json > tmp.json && mv tmp.json gemacast-mobile/package.json
  fi

  if [ -f gemacast-mobile/src-tauri/tauri.conf.json ]; then
    jq --arg v "$PREV_VERSION" '.version = $v' gemacast-mobile/src-tauri/tauri.conf.json > tmp.json && mv tmp.json gemacast-mobile/src-tauri/tauri.conf.json
  fi

  if [ -f .release-please-manifest.json ]; then
    jq --arg v "$PREV_VERSION" '.["."] = $v' .release-please-manifest.json > tmp.json && mv tmp.json .release-please-manifest.json
  fi
else
  echo "First release has no earlier version tag; keeping all committed version files at $CURRENT_VERSION."
fi

# ── Step 5: Commit and push ───────────────────────────────────────────────
echo ""
echo "Step 5: Committing and pushing revert..."
# Stage only files this rollback deliberately edits. Do not accidentally commit
# dist archives, MSI staging files, Android build output, or downloaded assets.
for file in \
  Cargo.toml \
  Cargo.lock \
  version.txt \
  gemacast-mobile/package.json \
  gemacast-mobile/src-tauri/tauri.conf.json \
  .release-please-manifest.json; do
  if [ -f "$file" ]; then
    git add -- "$file"
  fi
done

if git diff --cached --quiet; then
  echo "Version files already at $PREV_VERSION — nothing to commit."
else
  git commit -m "chore: revert version ${CURRENT_VERSION} → ${PREV_VERSION} (release pipeline failed)"

  # A unique name avoids collisions with a branch left by an earlier failed
  # release attempt or a rerun of this workflow.
  RUN_SUFFIX="${GITHUB_RUN_ID:-manual}-${GITHUB_RUN_ATTEMPT:-1}"
  ROLLBACK_BRANCH="rollback-${CURRENT_VERSION}-${RUN_SUFFIX}"
  git checkout -b "$ROLLBACK_BRANCH"
  git push origin "$ROLLBACK_BRANCH"

  PR_BODY="$(printf 'Automated rollback because the release pipeline failed.\n\nRollback branch: `%s`.' "$ROLLBACK_BRANCH")"
  if ! gh pr create \
    --title "chore: revert version ${CURRENT_VERSION} → ${PREV_VERSION}" \
    --body "$PR_BODY" \
    --base main; then
    echo "::error::Rollback files were pushed to '$ROLLBACK_BRANCH', but GitHub Actions could not create the PR."
    echo "::error::The repository setting 'Allow GitHub Actions to create and approve pull requests' may be disabled."
    echo "Create the rollback PR manually: ${GITHUB_SERVER_URL:-https://github.com}/${REPO}/pull/new/${ROLLBACK_BRANCH}"
    exit 1
  fi
fi

echo ""
echo "=== ROLLBACK COMPLETE ==="
echo "  - GitHub release for $TAG: DELETED"
echo "  - Remote tag $TAG: DELETED"
if [[ "$RESTORE_VERSION_FILES" == "true" ]]; then
  echo "  - Version reverted: $CURRENT_VERSION → $PREV_VERSION"
else
  echo "  - Version baseline preserved: $CURRENT_VERSION (no previous release tag exists)"
fi
echo ""
echo "The next release-please run will re-create the version bump PR."
