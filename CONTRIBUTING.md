# AudioGo 贡献指南

本项目产品名统一为 **AudioGo**。源码中的 `gemacast-core`、`gemacast-pc`、`gemacast-mobile` 目录、包名 `com.apir.gemacast` 和日志目录是历史内部标识，为兼容已有安装与升级暂时保留；文档、安装包、界面和发布说明一律使用 AudioGo。

[架构说明](ARCHITECTURE.md) · [开发约束](CLAUDE.md) ·
[官网说明](web/README.md) · [容器检查](docker/README.md)

## Toolchain

| Component | Version or requirement |
| --- | --- |
| Rust, rustfmt, Clippy | [rust-toolchain.toml](rust-toolchain.toml) |
| Bun | CI uses 1.3.14 |
| Native builds | Clang and CMake; Android also uses Ninja |
| Android Java | JDK 17 |
| Android NDK | 25.2.9519653 |
| Android CMake | 3.22.1 |
| Android build-tools | 34.0.0 |
| Android SDK platform | 36 |
| Website Node.js | `^22.18.0` or `>=24.12.0` |

Android versions and target checks are defined in [CI](.github/workflows/ci.yml).
Frontend commands are defined in each application's `package.json`.

## Setup

```bash
git clone https://github.com/Dreamboat-Q/AudioGo.git
cd AudioGo
```

Install dependencies for the frontend being developed:

| Working directory | Command |
| --- | --- |
| `gemacast-mobile/` | `bun install --frozen-lockfile` |
| `web/` | `bun install --frozen-lockfile` |

### Windows desktop dependencies

Windows builds require MSVC C++ build tools, the Windows SDK, Clang, CMake, and WebView2 for the Tauri desktop UI.

The Windows desktop build does not bundle ADB or any phone-connection helper runtime. Phone-to-PC audio runs over Wi-Fi/LAN only.

### Android SDK

Install the Android packages listed above. Configure:

| Variable | Value |
| --- | --- |
| `JAVA_HOME` | JDK 17 directory |
| `ANDROID_HOME` | Android SDK directory |
| `NDK_HOME`, `ANDROID_NDK_HOME`, `ANDROID_NDK_ROOT` | SDK directory followed by `ndk/25.2.9519653` |

Accept the SDK licenses. Android builds target ARM64 and do not require a
phone connected by USB. From the repository root:

```bash
cargo install cargo-ndk
rustup target add aarch64-linux-android
```

Android builds target ARM64 (`aarch64-linux-android`). The APK can be built
without a phone attached. Real-device playback acceptance is a separate,
coordinated Windows + Android step after non-microphone work.

## Build

| Target | Working directory | Command |
| --- | --- | --- |
| PC development run | Repository root | `cargo run -p gemacast-pc` |
| PC release binary | Repository root | `cargo build --release -p gemacast-pc` |
| Android development run | `gemacast-mobile/` | `bunx tauri android dev` |
| Android debug APK, ARM64 | `gemacast-mobile/` | `bunx tauri android build --debug --apk --target aarch64` |
| Android universal APK | `gemacast-mobile/` | `bunx tauri android build --apk` |
| Android ARM64 APK | `gemacast-mobile/` | `bunx tauri android build --apk --target aarch64 --split-per-abi` |
| Mobile frontend only | `gemacast-mobile/` | `bun run dev` |
| Website development | `web/` | `bun run dev` |
| Website production build | `web/` | `bun run build` |

PC release output is `target/release/gemacast-pc.exe`.
APK output is under `gemacast-mobile/src-tauri/gen/android/app/build/outputs/apk/`.
The mobile Vite server alone provides no native audio or Tauri services.
The tracked Android project contains hand-written Kotlin; retain it when building.

## Validate

### Rust

From the repository root:

```bash
cargo fmt --check
cargo clippy --workspace --all-targets -- -D warnings
cargo test --workspace
```

Use `cargo test -p gemacast-core <test-filter>` for a filtered core test run.
Windows workspace checks compile the desktop app and the mobile crate's Windows host target.

### Mobile frontend

From `gemacast-mobile/`:

```bash
bun run format:check
bun run lint
bun run typecheck
bun test
```

### Android

Direct Cargo checks require the following variables to generate ignored
Gradle and Kotlin support files. Run from the repository root after SDK setup.

Bash:

```bash
export TAURI_ANDROID_PROJECT_PATH="$PWD/gemacast-mobile/src-tauri/gen/android"
export WRY_ANDROID_PACKAGE="com.apir.gemacast"
export WRY_ANDROID_LIBRARY="gemacast_mobile_lib"
export WRY_ANDROID_KOTLIN_FILES_OUT_DIR="$TAURI_ANDROID_PROJECT_PATH/app/src/main/java/com/apir/gemacast/generated"
mkdir -p "$WRY_ANDROID_KOTLIN_FILES_OUT_DIR"
cargo ndk -t arm64-v8a clippy --workspace --exclude gemacast-pc -- -D warnings
```

PowerShell:

```powershell
$env:TAURI_ANDROID_PROJECT_PATH = (Resolve-Path 'gemacast-mobile/src-tauri/gen/android').Path
$env:WRY_ANDROID_PACKAGE = 'com.apir.gemacast'
$env:WRY_ANDROID_LIBRARY = 'gemacast_mobile_lib'
$env:WRY_ANDROID_KOTLIN_FILES_OUT_DIR = Join-Path $env:TAURI_ANDROID_PROJECT_PATH 'app/src/main/java/com/apir/gemacast/generated'
New-Item -ItemType Directory -Force -Path $env:WRY_ANDROID_KOTLIN_FILES_OUT_DIR | Out-Null
cargo ndk -t arm64-v8a clippy --workspace --exclude gemacast-pc -- -D warnings
```

Then run JVM tests from `gemacast-mobile/src-tauri/gen/android/`:

| Shell | Command |
| --- | --- |
| Bash | `bash ./gradlew :app:testUniversalDebugUnitTest --no-daemon` |
| PowerShell | `./gradlew.bat :app:testUniversalDebugUnitTest --no-daemon` |

JVM tests cover Kotlin logic. They do not exercise device audio or release R8
minification. JNI changes require a release APK check. Shell scripts and
`gradlew` use LF line endings.

### Website and containers

Website checks are listed in [web/README.md](web/README.md). The main CI
frontend job checks the mobile frontend only.

Android container commands are in [docker/README.md](docker/README.md). Windows checks run on a native Windows CI host.

## Diagnostics

PC debug builds write tracing to stderr. From the repository root:

```bash
RUST_LOG=gemacast_core=debug,gemacast_pc=debug cargo run -p gemacast-pc
```

PowerShell:

```powershell
$env:RUST_LOG = 'gemacast_core=debug,gemacast_pc=debug'
cargo run -p gemacast-pc
```

PC and Android release builds compile out Rust tracing. Android diagnostics
require a debug APK and Android Studio Logcat.

PC panic reports overwrite `crash.log` in the configuration directory:

| OS | Directory |
| --- | --- |
| Windows | `%APPDATA%/gemacast/` |

## Reporting bugs

Include these fields in an [issue](https://github.com/Dreamboat-Q/AudioGo/issues):

- Windows and Android app versions or source commit.
- PC OS and audio device; phone model and Android version.
- Wi-Fi/LAN topology, capture source, codec/bitrate, buffer preset, and screen state.
- Reproduction steps, expected result, actual result, and relevant logs.

Audio measurements also need the measurement method and affected transport.
RTT and buffer depth do not measure total capture-to-output latency. Remove
credentials and private identity material from diagnostic attachments.

## Pull requests

Target `main`. Include the change, test commands and results, and affected
platforms. Protocol changes require matching PC and phone changes. Repository
constraints are in [CLAUDE.md](CLAUDE.md).

Release-please manages versions from the root `Cargo.toml`. CI runs on pull
requests to `main` and manual dispatch; release preparation runs on pushes to
`main`, and packaging runs for version tags.
