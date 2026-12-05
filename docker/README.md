# Android container checks

The Android container mirrors the Android backend checks in
[CI](../.github/workflows/ci.yml): Rust formatting, ARM64 Android Clippy,
and Kotlin/JVM unit tests.

## Commands

Run from the repository root with Docker configured:

```sh
docker compose -f docker/compose.yaml build android
docker compose -f docker/compose.yaml run --rm android
```

The repository is mounted at `/work`. Cargo targets, Cargo registry, and
Gradle caches use named volumes. Generated Android project files are written
to the host checkout.
