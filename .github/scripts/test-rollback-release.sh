#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROLLBACK_SCRIPT="$SCRIPT_DIR/rollback-release.sh"
TEST_ROOT="$(mktemp -d)"
trap 'rm -rf "$TEST_ROOT"' EXIT

run_case() {
  local name="$1" http_code="$2" draft="$3" tag_created="$4"
  local expected_exit="$5" expect_release_delete="$6" expect_tag_delete="$7"
  local dir="$TEST_ROOT/$name" calls="$TEST_ROOT/$name/calls" output="$TEST_ROOT/$name/output"
  mkdir -p "$dir"

  cat > "$dir/curl" <<'CURL'
#!/usr/bin/env bash
set -euo pipefail
output_file=""
while (($#)); do
  case "$1" in
    -o) output_file="$2"; shift 2 ;;
    -w) shift 2 ;;
    *) shift ;;
  esac
done
printf '{"draft":%s}\n' "$MOCK_DRAFT" > "$output_file"
printf '%s' "$MOCK_HTTP_CODE"
CURL

  cat > "$dir/gh" <<'GH'
#!/usr/bin/env bash
printf 'gh %s\n' "$*" >> "$CALLS"
GH

  cat > "$dir/git" <<'GIT'
#!/usr/bin/env bash
set -euo pipefail
if [[ "$1" == "ls-remote" ]]; then
  if [[ "$MOCK_TAG_EXISTS" == "true" ]]; then
    printf 'deadbeef refs/tags/%s\n' "$TAG"
    exit 0
  fi
  exit 2
fi
printf 'git %s\n' "$*" >> "$CALLS"
GIT

  chmod +x "$dir/curl" "$dir/gh" "$dir/git"
  local actual_exit=0
  set +e
  env PATH="$dir:$PATH" CALLS="$calls" MOCK_HTTP_CODE="$http_code" MOCK_DRAFT="$draft" \
    MOCK_TAG_EXISTS="true" TAG_CREATED="$tag_created" TAG="v1.0.0" \
    REPO="Dreamboat-Q/AudioGo" GH_TOKEN="test-token" \
    GITHUB_API_URL="https://api.github.test" bash "$ROLLBACK_SCRIPT" > "$output" 2>&1
  actual_exit=$?
  set -e

  if [[ "$actual_exit" -ne "$expected_exit" ]]; then
    echo "FAIL $name: expected exit $expected_exit, got $actual_exit"
    cat "$output"
    return 1
  fi

  if [[ "$expect_release_delete" == "true" ]]; then
    grep -q "gh release delete v1.0.0" "$calls"
  elif grep -q "gh release delete" "$calls" 2>/dev/null; then
    echo "FAIL $name: unexpected release deletion"; cat "$calls"; return 1
  fi

  if [[ "$expect_tag_delete" == "true" ]]; then
    grep -q "git push origin :refs/tags/v1.0.0" "$calls"
  elif grep -q "git push" "$calls" 2>/dev/null; then
    echo "FAIL $name: unexpected tag deletion"; cat "$calls"; return 1
  fi

  echo "PASS $name"
}

run_case "missing-release-preserves-tag" 404 true true 0 false false
run_case "preexisting-tag-is-preserved" 200 true false 0 true false
run_case "new-draft-and-new-tag-are-rolled-back" 200 true true 0 true true
run_case "public-release-is-never-deleted" 200 false true 1 false false
run_case "unverifiable-api-state-is-never-deleted" 500 true true 1 false false

echo "All release rollback safety tests passed."
