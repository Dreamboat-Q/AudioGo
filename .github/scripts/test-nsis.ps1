$ErrorActionPreference = 'Stop'
$installer = $env:INSTALLER_PATH
if (-not $installer -or -not (Test-Path $installer)) { throw "INSTALLER_PATH is missing" }
if (-not $env:GH_TOKEN) { throw "GH_TOKEN is required to download the v1.0.0 MSI migration fixture" }
if (-not $env:RUNNER_TEMP) { throw "RUNNER_TEMP is missing" }

$legacyMsiName = "gemacast-pc-x86_64-pc-windows-msvc.msi"
$legacyMsiDir = Join-Path $env:RUNNER_TEMP "Audio-Go-Legacy-MSI"
New-Item -ItemType Directory -Force -Path $legacyMsiDir | Out-Null
$legacyMsiPath = Join-Path $legacyMsiDir $legacyMsiName
if (-not (Test-Path $legacyMsiPath)) {
  & gh release download "v1.0.0" --repo "Dreamboat-Q/AudioGo" --pattern $legacyMsiName --dir $legacyMsiDir
  if ($LASTEXITCODE -ne 0) { throw "Failed to download the published v1.0.0 MSI migration fixture" }
}
if (-not (Test-Path $legacyMsiPath)) { throw "The v1.0.0 MSI migration fixture was not downloaded" }

$msiArgs = '/i "' + $legacyMsiPath + '" /qn /norestart'
$msiexec = Join-Path $env:WINDIR "System32\msiexec.exe"
$legacyInstall = Start-Process -FilePath $msiexec -ArgumentList $msiArgs -Wait -PassThru
if ($legacyInstall.ExitCode -notin @(0, 3010)) { throw "Legacy MSI fixture install failed: $($legacyInstall.ExitCode)" }

$windowsInstaller = New-Object -ComObject WindowsInstaller.Installer
$legacyUpgradeCode = "{6D490F3C-E477-4FC8-ABF4-71D7CFEA7B53}"
$legacyProductsBefore = @($windowsInstaller.RelatedProducts($legacyUpgradeCode))
if ($legacyProductsBefore.Count -eq 0) { throw "The v1.0.0 MSI fixture did not register its expected UpgradeCode" }
Write-Host "PASS: published v1.0.0 MSI fixture installed; product count: $($legacyProductsBefore.Count)"

$appConfigDir = Join-Path $env:APPDATA "com.apir.gemacast"
New-Item -ItemType Directory -Force -Path $appConfigDir | Out-Null
$sentinelPath = Join-Path $appConfigDir "audio-go-installer-migration-sentinel.txt"
Set-Content -Path $sentinelPath -Value "preserve-user-data" -NoNewline

$installDir = Join-Path $env:TEMP "Audio-Go-Installer-Test"
$runKey = "HKCU:\Software\Microsoft\Windows\CurrentVersion\Run"
New-Item -Path $runKey -Force | Out-Null
Set-ItemProperty -Path $runKey -Name "Gemacast" -Value '"C:\Program Files\Gemacast\gemacast-pc.exe"'

$installerLog = Join-Path $env:TEMP "Audio-Go-Installer-Test.log"
$msiMigrationLog = Join-Path $env:TEMP "Audio-Go-MSI-Migration.log"
$installerDiagnosticLog = Join-Path $env:TEMP "Audio-Go-Setup-Diagnostic.log"
Remove-Item -Force -ErrorAction SilentlyContinue $installerLog, $msiMigrationLog, $installerDiagnosticLog
$exe = Join-Path $installDir "Audio-Go.exe"
$proc = Start-Process -FilePath $installer -ArgumentList "/S", "/LOG=$installerLog", "/D=$installDir" -Wait -PassThru
if ($proc.ExitCode -ne 0) {
  if (Test-Path $installerLog) { Write-Host "NSIS installer log:"; Get-Content -Path $installerLog -Tail 100 }
  if (Test-Path $installerDiagnosticLog) { Write-Host "NSIS diagnostic log:"; Get-Content -Path $installerDiagnosticLog -Tail 100 }
  if (Test-Path $msiMigrationLog) { Write-Host "Legacy MSI migration log:"; Get-Content -Path $msiMigrationLog -Tail 100 }
  Write-Host "Partial installation state: installDir=$(Test-Path $installDir); exe=$(Test-Path $exe)"
  $legacyAfterFailure = @($windowsInstaller.RelatedProducts($legacyUpgradeCode))
  Write-Host "Legacy MSI products after failed install: $($legacyAfterFailure.Count)"
  $tcpAfterFailure = @(Get-NetFirewallRule -DisplayName "Audio-Go (TCP)" -ErrorAction SilentlyContinue)
  $udpAfterFailure = @(Get-NetFirewallRule -DisplayName "Audio-Go (UDP)" -ErrorAction SilentlyContinue)
  Write-Host "Firewall rules after failed install: TCP=$($tcpAfterFailure.Count), UDP=$($udpAfterFailure.Count)"
  throw "Silent install failed: $($proc.ExitCode)"
}

if (-not (Test-Path $exe)) { throw "Audio-Go.exe missing after installation" }
$uninstaller = Join-Path $installDir "Uninstall.exe"
if (-not (Test-Path $uninstaller)) { throw "Uninstaller missing" }

$legacyProductsAfterInstall = @($windowsInstaller.RelatedProducts($legacyUpgradeCode))
if ($legacyProductsAfterInstall.Count -ne 0) { throw "Previous Gemacast MSI product remains installed after Audio-Go setup" }

$runValuesAfterInstall = Get-ItemProperty -Path $runKey
$runPropertiesAfterInstall = $runValuesAfterInstall.PSObject.Properties.Name
if ($runPropertiesAfterInstall -notcontains "Audio-Go") { throw "Legacy startup setting was not migrated to Audio-Go" }
if ($runPropertiesAfterInstall -contains "Gemacast") { throw "Legacy Gemacast startup value was not removed during upgrade" }

if (-not (Test-Path $sentinelPath) -or (Get-Content -Raw $sentinelPath) -ne "preserve-user-data") {
  throw "Existing app data was not preserved during MSI-to-NSIS migration"
}

$app = Start-Process -FilePath $exe -PassThru
Start-Sleep -Seconds 5
$app.Refresh()
if ($app.HasExited) { throw "Audio-Go exited during the 5-second startup smoke test (exit code $($app.ExitCode))" }
if ($app.MainWindowTitle -match "Audio-Go 错误|Error") {
  throw "Audio-Go displayed a startup error dialog: $($app.MainWindowTitle)"
}
Write-Host "PASS: Audio-Go stayed running for the 5-second startup smoke test"
Stop-Process -Id $app.Id -Force
Start-Sleep -Seconds 2

$tcpRules = @(Get-NetFirewallRule -DisplayName "Audio-Go (TCP)" -ErrorAction SilentlyContinue)
$udpRules = @(Get-NetFirewallRule -DisplayName "Audio-Go (UDP)" -ErrorAction SilentlyContinue)
Write-Host "Firewall rule counts after install: TCP=$($tcpRules.Count), UDP=$($udpRules.Count)"
if ($tcpRules.Count -lt 1 -or $udpRules.Count -lt 1) {
  $audioGoRules = @(Get-NetFirewallRule -ErrorAction SilentlyContinue | Where-Object { $_.DisplayName -like "*Audio-Go*" })
  if ($audioGoRules.Count -gt 0) { Write-Host ($audioGoRules | Format-Table DisplayName, Enabled, Direction, Action, Profile -AutoSize | Out-String) }
  $netsh = Join-Path $env:WINDIR "System32\netsh.exe"
  & $netsh advfirewall firewall show rule name="Audio-Go (TCP)"
  Write-Host "TCP firewall rule query exit code: $LASTEXITCODE"
  & $netsh advfirewall firewall show rule name="Audio-Go (UDP)"
  Write-Host "UDP firewall rule query exit code: $LASTEXITCODE"
  throw "Expected TCP and UDP firewall rules were not installed (TCP=$($tcpRules.Count), UDP=$($udpRules.Count))"
}

$netsh = Join-Path $env:WINDIR "System32\netsh.exe"
$tcpRanges = & $netsh int ipv4 show excludedportrange protocol=tcp
if ($LASTEXITCODE -ne 0) { throw "Unable to query TCP excluded port ranges" }
$udpRanges = & $netsh int ipv4 show excludedportrange protocol=udp
if ($LASTEXITCODE -ne 0) { throw "Unable to query UDP excluded port ranges" }
if (($tcpRanges -join [Environment]::NewLine) -notmatch '23555\s+23559') { throw "TCP port range 23555-23559 was not reserved" }
if (($udpRanges -join [Environment]::NewLine) -notmatch '23555\s+23559') { throw "UDP port range 23555-23559 was not reserved" }

Set-ItemProperty -Path $runKey -Name "Gemacast" -Value $exe
$uninstall = Start-Process -FilePath $uninstaller -ArgumentList "/S" -Wait -PassThru
if ($uninstall.ExitCode -ne 0) { throw "Silent uninstall failed: $($uninstall.ExitCode)" }

if (Test-Path $installDir) { throw "Install directory remains after uninstall" }
$runValuesAfterUninstall = Get-ItemProperty -Path $runKey
$runPropertiesAfterUninstall = $runValuesAfterUninstall.PSObject.Properties.Name
if ($runPropertiesAfterUninstall -contains "Audio-Go" -or $runPropertiesAfterUninstall -contains "Gemacast") {
  throw "Audio-Go or legacy startup registry value remains after uninstall"
}
if (@(Get-NetFirewallRule -DisplayName "Audio-Go (TCP)","Audio-Go (UDP)" -ErrorAction SilentlyContinue).Count -gt 0) {
  throw "Audio-Go firewall rules remain after uninstall"
}
$tcpRangesAfter = & $netsh int ipv4 show excludedportrange protocol=tcp
$udpRangesAfter = & $netsh int ipv4 show excludedportrange protocol=udp
if (($tcpRangesAfter -join [Environment]::NewLine) -match '23555\s+23559') { throw "TCP port reservation remains after uninstall" }
if (($udpRangesAfter -join [Environment]::NewLine) -match '23555\s+23559') { throw "UDP port reservation remains after uninstall" }

$desktopShortcut = Join-Path $env:USERPROFILE "Desktop\Audio-Go.lnk"
$startMenuShortcut = Join-Path $env:APPDATA "Microsoft\Windows\Start Menu\Programs\Audio-Go\Audio-Go.lnk"
if (Test-Path $desktopShortcut) { throw "Desktop shortcut remains after uninstall" }
if (Test-Path $startMenuShortcut) { throw "Start Menu shortcut remains after uninstall" }

$uninstallKeyPaths = @(
  "HKLM:\Software\Microsoft\Windows\CurrentVersion\Uninstall\Audio-Go",
  "HKLM:\Software\WOW6432Node\Microsoft\Windows\CurrentVersion\Uninstall\Audio-Go",
  "HKLM:\Software\Audio-Go",
  "HKLM:\Software\WOW6432Node\Audio-Go"
)
foreach ($keyPath in $uninstallKeyPaths) {
  if (Test-Path $keyPath) { throw "Audio-Go uninstall registry key remains: $keyPath" }
}
$legacyProductsAfterUninstall = @($windowsInstaller.RelatedProducts($legacyUpgradeCode))
if ($legacyProductsAfterUninstall.Count -ne 0) { throw "Legacy MSI product reappeared after Audio-Go uninstall" }
if (-not (Test-Path $sentinelPath) -or (Get-Content -Raw $sentinelPath) -ne "preserve-user-data") {
  throw "User app data was removed by Audio-Go uninstaller"
}

Write-Host "PASS: NSIS install, v1.0.0 MSI migration, startup migration, app-data preservation, launch, firewall setup and complete uninstall"
