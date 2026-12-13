$ErrorActionPreference = 'Stop'
$installer = $env:INSTALLER_PATH
if (-not $installer -or -not (Test-Path $installer)) { throw "INSTALLER_PATH is missing" }
$installDir = Join-Path $env:TEMP "Audio-Go-Installer-Test"
$runKey = "HKCU:\Software\Microsoft\Windows\CurrentVersion\Run"
New-Item -Path $runKey -Force | Out-Null
Set-ItemProperty -Path $runKey -Name "Gemacast" -Value "C:\\Program Files\\Gemacast\\gemacast-pc.exe"
$proc = Start-Process -FilePath $installer -ArgumentList "/S", "/D=$installDir" -Wait -PassThru
if ($proc.ExitCode -ne 0) { throw "Silent install failed: $($proc.ExitCode)" }
$exe = Join-Path $installDir "Audio-Go.exe"
if (-not (Test-Path $exe)) { throw "Audio-Go.exe missing after installation" }
$uninstaller = Join-Path $installDir "Uninstall.exe"
if (-not (Test-Path $uninstaller)) { throw "Uninstaller missing" }
$runValuesAfterInstall = Get-ItemProperty -Path $runKey
if ($runValuesAfterInstall.PSObject.Properties.Name -notcontains "Audio-Go") { throw "Legacy startup setting was not migrated to Audio-Go" }
if ($runValuesAfterInstall.PSObject.Properties.Name -contains "Gemacast") { throw "Legacy Gemacast startup value was not removed during upgrade" }
$app = Start-Process -FilePath $exe -PassThru
Start-Sleep -Seconds 5
$app.Refresh()
if ($app.HasExited) { throw "Audio-Go exited during the Windows startup smoke test (exit code $($app.ExitCode))" }
if ($app.MainWindowTitle -match "Audio-Go 错误|Error") {
  throw "Audio-Go displayed a startup error dialog: $($app.MainWindowTitle)"
}
Write-Host "PASS: Audio-Go stayed running for the 5-second startup smoke test"
Stop-Process -Id $app.Id -Force
Start-Sleep -Seconds 2
$rules = @(Get-NetFirewallRule -DisplayName "Audio-Go (TCP)","Audio-Go (UDP)" -ErrorAction SilentlyContinue)
if ($rules.Count -lt 2) { throw "Expected TCP and UDP firewall rules were not installed" }
$tcpRanges = netsh int ipv4 show excludedportrange protocol=tcp
$udpRanges = netsh int ipv4 show excludedportrange protocol=udp
if (($tcpRanges -join "`n") -notmatch '23555\s+23559') { throw "TCP port range 23555-23559 was not reserved" }
if (($udpRanges -join "`n") -notmatch '23555\s+23559') { throw "UDP port range 23555-23559 was not reserved" }
$proc = Start-Process -FilePath $uninstaller -ArgumentList "/S" -Wait -PassThru
if ($proc.ExitCode -ne 0) { throw "Silent uninstall failed: $($proc.ExitCode)" }
$runKey = "HKCU:\Software\Microsoft\Windows\CurrentVersion\Run"
New-Item -Path $runKey -Force | Out-Null
Set-ItemProperty -Path $runKey -Name "Audio-Go" -Value $exe
Set-ItemProperty -Path $runKey -Name "Gemacast" -Value $exe
if (Test-Path $installDir) { throw "Install directory remains after uninstall" }
$runValues = Get-ItemProperty -Path $runKey
if ($runValues.PSObject.Properties.Name -contains "Audio-Go" -or $runValues.PSObject.Properties.Name -contains "Gemacast") {
  throw "Audio-Go or legacy startup registry value remains after uninstall"
}
if (Get-NetFirewallRule -DisplayName "Audio-Go (TCP)","Audio-Go (UDP)" -ErrorAction SilentlyContinue) { throw "Audio-Go firewall rules remain after uninstall" }
$tcpRangesAfter = netsh int ipv4 show excludedportrange protocol=tcp
$udpRangesAfter = netsh int ipv4 show excludedportrange protocol=udp
if (($tcpRangesAfter -join "`n") -match '23555\s+23559') { throw "TCP port reservation remains after uninstall" }
if (($udpRangesAfter -join "`n") -match '23555\s+23559') { throw "UDP port reservation remains after uninstall" }
if (Test-Path "$env:USERPROFILE\Desktop\Audio-Go.lnk") { Remove-Item "$env:USERPROFILE\Desktop\Audio-Go.lnk" -Force }
Write-Host "PASS: NSIS install, executable, uninstaller, firewall setup and cleanup"
