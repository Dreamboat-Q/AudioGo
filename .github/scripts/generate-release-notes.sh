#!/usr/bin/env bash
# Generate formatted release notes with download matrix.
# Expects env vars: TAG, REPO, SIGNING_KEY_FINGERPRINT
set -euo pipefail

TAG="${TAG:?TAG is required}"
REPO="${REPO:?REPO is required}"
FPR="${SIGNING_KEY_FINGERPRINT:?SIGNING_KEY_FINGERPRINT is required}"

VERSION="${TAG#v}"
BASE_URL="https://github.com/${REPO}/releases/download/${TAG}"

# Extract the changelog for the current version from the release-please generated
# CHANGELOG.md at the repo root.
#
# This path is load-bearing and was wrong until v0.3.0: it pointed at
# gemacast-pc/CHANGELOG.md, a leftover from the release-plz era that stopped being
# written at 0.1.0. release-please is configured with a single "." package
# (release-please-config.json), so the only changelog it maintains is this one. The
# awk found no matching heading in the stale file, the extraction came back empty,
# and every release since shipped with an empty "### Changelog" section.
CHANGELOG_PATH="CHANGELOG.md"
: > current_changelog.md
if [ -f "$CHANGELOG_PATH" ]; then
  awk "/^## \[${VERSION}\]/ {flag=1; next} /^## \[/ {if(flag) exit} flag" "$CHANGELOG_PATH" > current_changelog.md
fi

# An empty extraction is a silent failure that still produces a publishable release,
# which is exactly how the wrong path survived three releases. Make it loud in the
# Actions log and visible in the notes themselves, rather than shipping a blank
# section again.
#
# Test for non-whitespace content, not `-s`: the awk emits the blank lines that
# follow the version heading even when it matches nothing useful, and a one-byte
# newline is "non-empty" to `-s` while rendering as an empty section on GitHub.
if ! grep -q '[^[:space:]]' current_changelog.md; then
  echo "::error title=Empty changelog::No '## [${VERSION}]' section with content found in ${CHANGELOG_PATH}. Falling back to a link."
  {
    echo ""
    echo "See [CHANGELOG.md](https://github.com/${REPO}/blob/${TAG}/CHANGELOG.md) for the full list of changes."
  } > current_changelog.md
fi

# Preserve the existing release body (contains cargo-dist checksum table)
EXISTING_BODY=$(gh release view "$TAG" --json body -q .body 2>/dev/null || echo "")

# Extract the cargo-dist checksum table if present
CHECKSUM_TABLE=""
if echo "$EXISTING_BODY" | grep -q "checksum"; then
  CHECKSUM_TABLE=$(echo "$EXISTING_BODY" | sed -n '/^|.*checksum/I,$ p')
fi

# Keep the public release page focused on the two user-facing installers.
{
  echo "## Audio-Go ${VERSION}"
  echo ""
  echo "### 下载"
  echo ""
  echo "* **Windows（64 位）**：[Audio-Go 安装程序（EXE）](${BASE_URL}/Audio-Go-Setup.exe)"
  echo "* **Android**：[Audio-Go 安装包（通用 APK）](${BASE_URL}/gemacast-mobile-universal.apk)"
  echo ""
  echo "### 安全与校验"
  echo ""
  echo "Windows 安装程序和 Android APK 均附带 Audio-Go 发布密钥生成的 GPG 分离式签名。密钥指纹：`\${FPR}`。Android APK 同时使用 Android 应用签名证书签名。GPG 资产签名不等同于 Windows Authenticode 代码签名。"
  echo ""
  echo "校验命令："
  echo "```sh"
  echo "gpg --import pubkey.asc"
  echo "gpg --verify Audio-Go-Setup.exe.sig Audio-Go-Setup.exe"
  echo "gpg --verify gemacast-mobile-universal.apk.sig gemacast-mobile-universal.apk"
  echo "```"
  echo ""
  echo "### 更新内容"
} > custom_header.md

# Combine: download matrix + changelog + cargo-dist checksums
cat custom_header.md current_changelog.md > new_notes.md
if [ -n "$CHECKSUM_TABLE" ]; then
  printf "\n\n---\n\n### Checksums\n\n%s\n" "$CHECKSUM_TABLE" >> new_notes.md
fi
gh release edit "$TAG" --notes-file new_notes.md --draft=false
