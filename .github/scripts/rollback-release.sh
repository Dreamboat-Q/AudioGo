#!/usr/bin/env bash
# Remove an unverified GitHub Release and its tag after a failed publication.
#
# Deliberately do NOT rewrite version files or push a rollback branch. The release
# version bump is still the source-of-truth candidate and can be rebuilt with the
# same version after the underlying issue is fixed. GITHUB_TOKEN is not guaranteed
# to be allowed to create PRs; silently leaving an orphan rollback branch makes
# project state harder to recover, not safer.
# Expects env vars: TAG, REPO, GH_TOKEN
set -euo pipefail

TAG="${TAG:?TAG is required}"
REPO="${REPO:?REPO is required}"

echo "=== CLEANUP: Unverified release ==="
echo "Tag: $TAG"
echo "Repository: $REPO"
echo "Version files are intentionally preserved so this version can be retried."

echo ""
echo "Step 1: Delete GitHub Release (when present)..."
if gh release view "$TAG" --repo "$REPO" >/dev/null 2>&1; then
    gh release delete "$TAG" --yes --repo "$REPO"
    echo "GitHub Release deleted."
else
    echo "No GitHub Release exists for $TAG."
fi

echo ""
echo "Step 2: Delete remote tag (when present)..."
if git ls-remote --exit-code --tags origin "refs/tags/$TAG" >/dev/null 2>&1; then
    git push origin ":refs/tags/$TAG"
    echo "Remote tag deleted."
else
    echo "No remote tag exists for $TAG."
fi

echo ""
echo "=== CLEANUP COMPLETE ==="
echo "Version files were not changed."
echo "After fixing the failed gate, recreate $TAG on the validated main commit and rerun Release."
