$ErrorActionPreference = 'Stop'
$source = Get-ChildItem -Path "dist_extracted" -Filter "gemacast-pc.exe" -Recurse | Select-Object -First 1
if (-not $source) { throw "Windows application executable was not found in cargo-dist archive" }
$staging = "wix\nsis\staging"
New-Item -ItemType Directory -Force -Path $staging | Out-Null
Copy-Item $source.FullName (Join-Path $staging "Audio-Go.exe") -Force
$nsis = Get-Command makensis.exe -ErrorAction SilentlyContinue
if (-not $nsis) { throw "NSIS makensis.exe is unavailable" }
& $nsis.Source "wix\nsis\AudioGo.nsi"
if ($LASTEXITCODE -ne 0) { throw "makensis failed with exit code $LASTEXITCODE" }
$installer = Join-Path $PWD "Audio-Go-Setup.exe"
if (-not (Test-Path $installer)) { throw "Audio-Go-Setup.exe was not produced" }
"INSTALLER_PATH=$installer" | Out-File -FilePath $env:GITHUB_ENV -Encoding utf8 -Append
Write-Host "Built $installer ($([math]::Round((Get-Item $installer).Length / 1MB,2)) MB)"
