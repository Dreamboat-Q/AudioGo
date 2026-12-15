$ErrorActionPreference = "Stop"
Set-StrictMode -Version Latest

if ($env:OS -ne "Windows_NT") {
    throw "This hardware check must run on a physical Windows PC."
}

Write-Host "Running opt-in WASAPI endpoint probes. A default Windows playback device must be available."
cargo test -p gemacast-core output_volume -- --ignored --nocapture
if ($LASTEXITCODE -ne 0) {
    exit $LASTEXITCODE
}
