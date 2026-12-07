#!/usr/bin/env bash
set -euo pipefail

# GitHub-hosted Ubuntu may expose /dev/kvm with permissions that prevent the
# runner user from opening it. Fix the udev permissions before the emulator
# action probes KVM. If KVM is genuinely unavailable, explicitly permit TCG.
if [[ -e /dev/kvm ]]; then
  echo 'KERNEL=="kvm", GROUP="kvm", MODE="0666", OPTIONS+="static_node=kvm"' \
    | sudo tee /etc/udev/rules.d/99-kvm4all.rules >/dev/null || true
  sudo udevadm control --reload-rules || true
  sudo udevadm trigger --name-match=kvm || true
  sudo chmod 0666 /dev/kvm || true
fi

if [[ -r /dev/kvm && -w /dev/kvm ]]; then
  echo "PASS: /dev/kvm is readable and writable; Android emulator will use hardware acceleration."
  if command -v kvm-ok >/dev/null 2>&1; then
    kvm-ok || true
  fi
else
  echo "::warning::KVM is unavailable to this runner; Android emulator will use slower TCG software emulation."
  echo "ANDROID_I_WANT_MY_TCG=yes" >> "${GITHUB_ENV:?GITHUB_ENV must be set by GitHub Actions}"
fi
