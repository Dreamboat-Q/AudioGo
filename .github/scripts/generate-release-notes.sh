#!/usr/bin/env bash
# Publish a concise, Chinese-first release description with only the two primary downloads.
set -euo pipefail
TAG="${TAG:?TAG is required}"
REPO="${REPO:?REPO is required}"
FPR="${SIGNING_KEY_FINGERPRINT:?SIGNING_KEY_FINGERPRINT is required}"
VERSION="${TAG#v}"
BASE_URL="https://github.com/${REPO}/releases/download/${TAG}"

# Use a quoted heredoc so Markdown backticks and code fences are literal text,
# never shell command substitutions.
cat > release-notes.md <<'EOF'
## Audio-Go @VERSION@

### 下载

- **Windows（64 位）**：[Audio-Go 安装程序（EXE）](@BASE_URL@/Audio-Go-Setup.exe)
- **Android**：[Audio-Go 安装包（通用 APK）](@BASE_URL@/Audio-Go-Android.apk)

### 从 1.0.0 升级

如果你当前安装的是 Audio-Go 1.0.0，请手动下载安装本版本一次。1.0.0 内置更新源仍指向原始上游仓库；从本版本开始，后续更新将使用 Audio-Go 自己的发布源。

### 安全校验

Windows 安装程序和 Android APK 均附带 Audio-Go 发布密钥生成的 GPG 分离式签名。密钥指纹：`@FPR@`。Android APK 同时使用 Android 应用签名证书签名。GPG 资产签名不等同于 Windows Authenticode 代码签名。

```sh
gpg --import pubkey.asc
gpg --verify Audio-Go-Setup.exe.sig Audio-Go-Setup.exe
gpg --verify Audio-Go-Android.apk.sig Audio-Go-Android.apk
```
EOF

sed -i \
  -e "s|@VERSION@|${VERSION}|g" \
  -e "s|@BASE_URL@|${BASE_URL}|g" \
  -e "s|@FPR@|${FPR}|g" \
  release-notes.md

gh release edit "$TAG" --notes-file release-notes.md --draft=false
