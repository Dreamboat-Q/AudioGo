#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROLLBACK_SCRIPT="$SCRIPT_DIR/rollback-release.sh"
TEST_ROOT="$(mktemp -d)"
trap 'rm -rf "$TEST_ROOT"' EXIT

TARGET_SHA="aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
OTHER_SHA="cccccccccccccccccccccccccccccccccccccccc"
TAG_OBJECT_SHA="bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"

run_case() {
  local name="$1" http_code="$2" release_json="$3" tag_created="$4"
  local tag_exists="$5" tag_commit="$6" push_fail="$7"
  local expected_exit="$8" expect_release_delete="$9" expect_tag_push="${10}"
  local dir="$TEST_ROOT/$name" calls="$TEST_ROOT/$name/calls" output="$TEST_ROOT/$name/output"
  local release_state="$TEST_ROOT/$name/release-state" tag_state="$TEST_ROOT/$name/tag-state"
  mkdir -p "$dir"
  printf '%s\n' "$release_json" > "$release_state"
  if [[ "$tag_exists" == "true" ]]; then
    printf 'present\n' > "$tag_state"
  else
    printf 'missing\n' > "$tag_state"
  fi

  cat > "$dir/curl" <<'CURL'
#!/usr/bin/env bash
set -euo pipefail
output_file=""
request_url=""
while (($#)); do
  case "$1" in
    -o) output_file="$2"; shift 2 ;;
    -w|-H) shift 2 ;;
    *) request_url="$1"; shift ;;
  esac
done
expected_url="$GITHUB_API_URL/repos/$REPO/releases?per_page=100"
if [[ "$request_url" != "$expected_url" ]]; then
  echo "unexpected rollback API URL: $request_url" >&2
  exit 2
fi
cat "$MOCK_RELEASE_STATE" > "$output_file"
printf '%s' "$MOCK_HTTP_CODE"
CURL

  cat > "$dir/gh" <<'GH'
#!/usr/bin/env bash
set -euo pipefail
printf 'gh %s\n' "$*" >> "$CALLS"
if [[ "$1" == "api" && "$2" == "--method" && "$3" == "DELETE" ]]; then
  printf '[]\n' > "$MOCK_RELEASE_STATE"
fi
GH

  cat > "$dir/git" <<'GIT'
#!/usr/bin/env bash
set -euo pipefail
if [[ "$1" == "ls-remote" ]]; then
  if [[ "$(cat "$MOCK_TAG_STATE")" == "present" ]]; then
    printf '%s refs/tags/%s\n' "$MOCK_TAG_OBJECT" "$TAG"
    printf '%s refs/tags/%s^{}\n' "$MOCK_TAG_COMMIT" "$TAG"
  fi
  exit 0
fi
if [[ "$1" == "push" ]]; then
  printf 'git %s\n' "$*" >> "$CALLS"
  if [[ "$MOCK_PUSH_FAIL" == "true" ]]; then
    exit 1
  fi
  printf 'deleted\n' > "$MOCK_TAG_STATE"
  exit 0
fi
printf 'git %s\n' "$*" >> "$CALLS"
GIT

  chmod +x "$dir/curl" "$dir/gh" "$dir/git"
  local actual_exit=0
  set +e
  env PATH="$dir:$PATH" CALLS="$calls" MOCK_HTTP_CODE="$http_code" \
    MOCK_RELEASE_STATE="$release_state" MOCK_TAG_STATE="$tag_state" \
    MOCK_TAG_OBJECT="$TAG_OBJECT_SHA" MOCK_TAG_COMMIT="$tag_commit" \
    MOCK_PUSH_FAIL="$push_fail" TAG_CREATED="$tag_created" TAG_TARGET_SHA="$TARGET_SHA" \
    TAG="v1.0.0" REPO="Dreamboat-Q/AudioGo" GH_TOKEN="test-token" \
    GITHUB_API_URL="https://api.github.test" bash "$ROLLBACK_SCRIPT" > "$output" 2>&1
  actual_exit=$?
  set -e

  if [[ "$actual_exit" -ne "$expected_exit" ]]; then
    echo "FAIL $name: expected exit $expected_exit, got $actual_exit"
    cat "$output"
    return 1
  fi

  if [[ "$expect_release_delete" == "true" ]]; then
    grep -Fq "gh api --method DELETE repos/Dreamboat-Q/AudioGo/releases/123" "$calls"
  elif grep -Fq "gh api --method DELETE" "$calls" 2>/dev/null; then
    echo "FAIL $name: unexpected Draft deletion"; cat "$calls"; return 1
  fi

  if [[ "$expect_tag_push" == "true" ]]; then
    grep -Fq "git push --force-with-lease=refs/tags/v1.0.0:$TAG_OBJECT_SHA origin :refs/tags/v1.0.0" "$calls"
  elif grep -Fq "git push" "$calls" 2>/dev/null; then
    echo "FAIL $name: unexpected tag deletion"; cat "$calls"; return 1
  fi

  echo "PASS $name"
}

DRAFT='[{"id":123,"tag_name":"v1.0.0","draft":true}]'
PUBLIC='[{"id":456,"tag_name":"v1.0.0","draft":false}]'

run_case "new-draft-and-new-tag-are-rolled-back" 200 "$DRAFT" true true "$TARGET_SHA" false 0 true true
run_case "new-draft-with-preexisting-tag-preserves-tag" 200 "$DRAFT" false true "$TARGET_SHA" false 0 true false
run_case "public-release-is-never-deleted" 200 "$PUBLIC" true true "$TARGET_SHA" false 1 false false
run_case "missing-draft-fails-closed" 200 '[]' true true "$TARGET_SHA" false 1 false false
run_case "unverifiable-api-state-fails-closed" 500 '[]' true true "$TARGET_SHA" false 1 false false
run_case "tag-target-mismatch-preserves-draft-and-tag" 200 "$DRAFT" true true "$OTHER_SHA" false 1 false false
run_case "missing-tag-fails-closed-before-draft-deletion" 200 "$DRAFT" true false "$TARGET_SHA" false 1 false false
run_case "tag-lease-rejects-concurrent-change" 200 "$DRAFT" true true "$TARGET_SHA" true 1 true true

echo "All release rollback safety tests passed."
