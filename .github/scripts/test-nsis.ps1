$ErrorActionPreference = 'Stop'
$installer = $env:INSTALLER_PATH
if (-not $installer -or -not (Test-Path $installer)) { throw "INSTALLER_PATH is missing" }
$installDir = Join-Path $env:TEMP "Audio-Go-Installer-Test"
$proc = Start-Process -FilePath $installer -ArgumentList "/S", "/D=$installDir" -Wait -PassThru
if ($proc.ExitCode -ne 0) { throw "Silent install failed: $($proc.ExitCode)" }
$exe = Join-Path $installDir "Audio-Go.exe"
if (-not (Test-Path $exe)) { throw "Audio-Go.exe missing after installation" }
$uninstaller = Join-Path $installDir "Uninstall.exe"
if (-not (Test-Path $uninstaller)) { throw "Uninstaller missing" }
$rules = @(Get-NetFirewallRule -DisplayName "Audio-Go (TCP)","Audio-Go (UDP)" -ErrorAction SilentlyContinue)
if ($rules.Count -lt 2) { throw "Expected TCP and UDP firewall rules were not installed" }
$proc = Start-Process -FilePath $uninstaller -ArgumentList "/S" -Wait -PassThru
if ($proc.ExitCode -ne 0) { throw "Silent uninstall failed: $($proc.ExitCode)" }
if (Test-Path $installDir) { throw "Install directory remains after uninstall" }
if (Get-NetFirewallRule -DisplayName "Audio-Go (TCP)","Audio-Go (UDP)" -ErrorAction SilentlyContinue) { throw "Audio-Go firewall rules remain after uninstall" }
if (Test-Path "$env:USERPROFILE\Desktop\Audio-Go.lnk") { Remove-Item "$env:USERPROFILE\Desktop\Audio-Go.lnk" -Force }
Write-Host "PASS: NSIS install, executable, uninstaller, firewall setup and cleanup"
