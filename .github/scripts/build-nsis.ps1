$ErrorActionPreference = 'Stop'
$source = Get-ChildItem -Path "dist_extracted" -Filter "Audio-Go.exe" -Recurse | Select-Object -First 1
if (-not $source) { throw "Audio-Go.exe was not found in cargo-dist archive" }

$staging = "wix\nsis\staging"
New-Item -ItemType Directory -Force -Path $staging | Out-Null
Copy-Item $source.FullName (Join-Path $staging "Audio-Go.exe") -Force

$nsisCommand = Get-Command makensis.exe -ErrorAction SilentlyContinue
$nsisPath = if ($nsisCommand) { $nsisCommand.Source } else { $null }
if (-not $nsisPath) {
    $candidates = @(
        (Join-Path ${env:ProgramFiles(x86)} "NSIS\makensis.exe"),
        (Join-Path $env:ProgramFiles "NSIS\makensis.exe"),
        "C:\ProgramData\chocolatey\lib\nsis\tools\makensis.exe"
    )
    $nsisPath = $candidates | Where-Object { $_ -and (Test-Path $_) } | Select-Object -First 1
}
if (-not $nsisPath) {
    throw "NSIS makensis.exe was not found in PATH or standard NSIS installation directories"
}

# NSIS changes its working directory to the .nsi file's folder by default.
# Keep the repository root as the working directory because all File/Icon/OutFile
# paths in AudioGo.nsi are intentionally repository-root-relative.
foreach ($requiredPath in @(
    "gemacast-mobile\src-tauri\icons\icon.ico",
    ".github\scripts\remove-legacy-msi.ps1",
    ".github\scripts\manage-firewall.ps1",
    "wix\nsis\staging\Audio-Go.exe"
)) {
    if (-not (Test-Path $requiredPath)) {
        throw "Required NSIS input is missing: $requiredPath"
    }
}

# The installer script contains Chinese UI strings stored as UTF-8 without a
# BOM. Without an explicit input charset makensis decodes them with the local
# ANSI code page, which produced mojibake installer text on Chinese Windows.
& $nsisPath /NOCD /INPUTCHARSET UTF8 "wix\nsis\AudioGo.nsi"
if ($LASTEXITCODE -ne 0) { throw "makensis failed with exit code $LASTEXITCODE" }

$installer = Join-Path $PWD "Audio-Go-Setup.exe"
if (-not (Test-Path $installer)) { throw "Audio-Go-Setup.exe was not produced" }
"INSTALLER_PATH=$installer" | Out-File -FilePath $env:GITHUB_ENV -Encoding utf8 -Append
Write-Host "Built $installer ($([math]::Round((Get-Item $installer).Length / 1MB,2)) MB)"
