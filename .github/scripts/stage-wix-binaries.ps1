# Stage the Windows desktop executable from a cargo-dist archive for WiX MSI packaging.
# Expects env var: DIST_EXTRACTED (path to extracted archive root)
$ErrorActionPreference = 'Stop'

$distExtracted = if ($env:DIST_EXTRACTED) { $env:DIST_EXTRACTED } else { "dist_extracted" }
$stagingDir = "wix\msi\staging"
New-Item -ItemType Directory -Force -Path $stagingDir | Out-Null

$exe = Get-ChildItem -Path $distExtracted -Filter "gemacast-pc.exe" -Recurse | Select-Object -First 1
if (-not $exe) {
    Write-Error "gemacast-pc.exe not found in extracted archive"
    exit 1
}

Copy-Item $exe.FullName -Destination $stagingDir
Write-Host "Staged: gemacast-pc.exe"

Write-Host "`nStaging complete. Contents:"
Get-ChildItem $stagingDir | Format-Table Name, Length
