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
$firewallLog = Join-Path $env:TEMP "Audio-Go-Firewall.log"
Remove-Item -Force -ErrorAction SilentlyContinue $installerLog, $msiMigrationLog, $installerDiagnosticLog, $firewallLog
$exe = Join-Path $installDir "Audio-Go.exe"
$proc = Start-Process -FilePath $installer -ArgumentList "/S", "/LOG=$installerLog", "/D=$installDir" -PassThru
if (-not $proc.WaitForExit(180000)) {
  Write-Host "NSIS installer exceeded the 180-second silent-install timeout."
  Stop-Process -Id $proc.Id -Force -ErrorAction SilentlyContinue
  if (Test-Path $installerLog) { Get-Content -Path $installerLog -Tail 100 }
  if (Test-Path $installerDiagnosticLog) { Get-Content -Path $installerDiagnosticLog -Tail 100 }
  if (Test-Path $msiMigrationLog) { Get-Content -Path $msiMigrationLog -Tail 100 }
  if (Test-Path $firewallLog) { Get-Content -Path $firewallLog -Tail 100 }
  throw "Silent installer did not exit within 180 seconds."
}
$proc.Refresh()
if ($proc.ExitCode -ne 0) {
  if (Test-Path $installerLog) { Write-Host "NSIS installer log:"; Get-Content -Path $installerLog -Tail 100 }
  if (Test-Path $installerDiagnosticLog) { Write-Host "NSIS diagnostic log:"; Get-Content -Path $installerDiagnosticLog -Tail 100 }
  if (Test-Path $msiMigrationLog) { Write-Host "Legacy MSI migration log:"; Get-Content -Path $msiMigrationLog -Tail 100 }
  if (Test-Path $firewallLog) { Write-Host "Firewall configuration log:"; Get-Content -Path $firewallLog -Tail 100 }
  Write-Host "Partial installation state: installDir=$(Test-Path $installDir); exe=$(Test-Path $exe)"
  $legacyAfterFailure = @($windowsInstaller.RelatedProducts($legacyUpgradeCode))
  Write-Host "Legacy MSI products after failed install: $($legacyAfterFailure.Count)"
  $firewallPolicy = New-Object -ComObject HNetCfg.FwPolicy2
  $tcpAfterFailure = @($firewallPolicy.Rules | Where-Object { $_.Name -eq "Audio-Go Windows (TCP)" })
  $udpAfterFailure = @($firewallPolicy.Rules | Where-Object { $_.Name -eq "Audio-Go Windows (UDP)" })
  Write-Host "Firewall rules after failed install: TCP=$($tcpAfterFailure.Count), UDP=$($udpAfterFailure.Count)"
  throw "Silent install failed: $($proc.ExitCode)"
}

if (-not (Test-Path $exe)) { throw "Audio-Go.exe missing after installation" }
$uninstaller = Join-Path $installDir "Uninstall.exe"
if (-not (Test-Path $uninstaller)) { throw "Uninstaller missing" }
if (Test-Path (Join-Path $installDir "remove-legacy-msi.ps1")) { throw "Legacy MSI migration helper was not removed after install" }

$legacyProductsAfterInstall = @($windowsInstaller.RelatedProducts($legacyUpgradeCode))
if ($legacyProductsAfterInstall.Count -ne 0) { throw "Previous Gemacast MSI product remains installed after Audio-Go setup" }
$firewallPolicy = New-Object -ComObject HNetCfg.FwPolicy2
$legacyFirewallRules = @(
  $firewallPolicy.Rules | Where-Object {
    $_.Name -in @("Audio-Go (TCP)", "Audio-Go (UDP)") -and
    [System.IO.Path]::GetFileName([string]$_.ApplicationName) -ieq "gemacast-pc.exe"
  }
)
if ($legacyFirewallRules.Count -gt 0) { throw "Legacy MSI firewall rules remain after migration" }

$runValuesAfterInstall = Get-ItemProperty -Path $runKey
$runPropertiesAfterInstall = $runValuesAfterInstall.PSObject.Properties.Name
if ($runPropertiesAfterInstall -notcontains "Audio-Go") { throw "Legacy startup setting was not migrated to Audio-Go" }
if ($runPropertiesAfterInstall -contains "Gemacast") { throw "Legacy Gemacast startup value was not removed during upgrade" }

if (-not (Test-Path $sentinelPath) -or (Get-Content -Raw $sentinelPath) -ne "preserve-user-data") {
  throw "Existing app data was not preserved during MSI-to-NSIS migration"
}

function Get-StartupErrorDetails([IntPtr]$windowHandle) {
  $details = [System.Collections.Generic.List[string]]::new()
  try {
    Add-Type -AssemblyName UIAutomationClient -ErrorAction Stop
    $root = [System.Windows.Automation.AutomationElement]::FromHandle($windowHandle)
    $elements = $root.FindAll(
      [System.Windows.Automation.TreeScope]::Descendants,
      [System.Windows.Automation.Condition]::TrueCondition
    )
    foreach ($element in $elements) {
      try {
        $name = [string]$element.Current.Name
        if (-not [string]::IsNullOrWhiteSpace($name)) {
          $value = $name.Trim()
          if (-not $details.Contains($value)) { $details.Add($value) }
        }
      } catch {
        # A disappearing native child control must not hide the startup error.
      }
    }
  } catch {
    $uiAutomationError = $_.Exception.Message
  }

  # Native TaskDialog controls are also readable through user32 if UI Automation
  # is unavailable in the runner's PowerShell host.
  if ($details.Count -eq 0) {
    try {
      Add-Type -TypeDefinition @'
using System;
using System.Text;
using System.Runtime.InteropServices;
public static class AudioGoWindowTextReader {
    public delegate bool EnumWindowsProc(IntPtr hWnd, IntPtr lParam);
    [DllImport("user32.dll", CharSet = CharSet.Unicode)]
    public static extern int GetWindowText(IntPtr hWnd, StringBuilder text, int maxCount);
    [DllImport("user32.dll")]
    public static extern int GetWindowTextLength(IntPtr hWnd);
    [DllImport("user32.dll")]
    public static extern bool EnumChildWindows(IntPtr hWndParent, EnumWindowsProc callback, IntPtr lParam);
}
'@ -ErrorAction Stop
      $callback = [AudioGoWindowTextReader+EnumWindowsProc]{
        param([IntPtr]$child, [IntPtr]$lParam)
        $length = [AudioGoWindowTextReader]::GetWindowTextLength($child)
        if ($length -gt 0) {
          $buffer = [System.Text.StringBuilder]::new($length + 1)
          [void][AudioGoWindowTextReader]::GetWindowText($child, $buffer, $buffer.Capacity)
          $value = $buffer.ToString().Trim()
          if (-not [string]::IsNullOrWhiteSpace($value) -and -not $details.Contains($value)) {
            $details.Add($value)
          }
        }
        return $true
      }
      [void][AudioGoWindowTextReader]::EnumChildWindows($windowHandle, $callback, [IntPtr]::Zero)
    } catch {
      $details.Add("Win32 dialog-text extraction failed: $($_.Exception.Message)")
    }
  }
  if ($details.Count -eq 0 -and $uiAutomationError) {
    $details.Add("UI Automation extraction failed: $uiAutomationError")
  }

  $crashLogPath = Join-Path $env:APPDATA "gemacast\crash.log"
  if (Test-Path $crashLogPath) {
    try {
      $crashLog = Get-Content -Raw $crashLogPath
      if (-not [string]::IsNullOrWhiteSpace($crashLog)) {
        $details.Add("crash.log: $($crashLog.Substring(0, [Math]::Min(4000, $crashLog.Length)))")
      }
    } catch {
      $details.Add("crash.log read failed: $($_.Exception.Message)")
    }
  }

  return [string]::Join(" | ", $details)
}

$app = Start-Process -FilePath $exe -PassThru
Start-Sleep -Seconds 5
$app.Refresh()
if ($app.HasExited) { throw "Audio-Go exited during the 5-second startup smoke test (exit code $($app.ExitCode))" }
if ($app.MainWindowTitle -match "Audio-Go 错误|Error") {
  $details = Get-StartupErrorDetails -windowHandle $app.MainWindowHandle
  if ([string]::IsNullOrWhiteSpace($details)) { $details = "No dialog text or crash log was available" }
  throw "Audio-Go displayed a startup error dialog: $($app.MainWindowTitle). Details: $details"
}
Write-Host "PASS: Audio-Go stayed running for the 5-second startup smoke test"
Stop-Process -Id $app.Id -Force
Start-Sleep -Seconds 2

$firewallPolicy = New-Object -ComObject HNetCfg.FwPolicy2
function Get-AudioGoFirewallRule([string]$name, [int]$protocol) {
  foreach ($rule in $firewallPolicy.Rules) {
    if (
      $rule.Name -eq $name -and
      $rule.Enabled -and
      [System.IO.Path]::GetFileName([string]$rule.ApplicationName) -ieq "Audio-Go.exe" -and
      [int]$rule.Protocol -eq $protocol -and
      [int]$rule.Direction -eq 1 -and
      [int]$rule.Action -eq 1 -and
      (([int]$rule.Profiles -band 7) -eq 7) -and
      [string]$rule.RemoteAddresses -match '(^|,)\s*LocalSubnet(\s*,|$)'
    ) { return $rule }
  }
  return $null
}
$tcpRule = Get-AudioGoFirewallRule "Audio-Go Windows (TCP)" 6
$udpRule = Get-AudioGoFirewallRule "Audio-Go Windows (UDP)" 17
if (-not $tcpRule -or -not $udpRule) {
  if (Test-Path $firewallLog) { Get-Content -Path $firewallLog -Tail 100 }
  foreach ($rule in $firewallPolicy.Rules) {
    if ([string]$rule.Name -like "Audio-Go*") {
      Write-Host "Firewall rule diagnostic: Name=$($rule.Name); Program=$($rule.ApplicationName); Enabled=$($rule.Enabled); Protocol=$($rule.Protocol); Direction=$($rule.Direction); Action=$($rule.Action); Profiles=$($rule.Profiles); RemoteAddresses=$($rule.RemoteAddresses)"
    }
  }
  throw "Expected verified inbound TCP and UDP LocalSubnet firewall rules were not installed."
}
Write-Host "PASS: TCP and UDP firewall rules are enabled, inbound, allow-only, bound to Audio-Go.exe, and limited to LocalSubnet."

$netsh = Join-Path $env:WINDIR "System32\netsh.exe"
$tcpRanges = & $netsh int ipv4 show excludedportrange protocol=tcp
if ($LASTEXITCODE -ne 0) { throw "Unable to query TCP excluded port ranges" }
$udpRanges = & $netsh int ipv4 show excludedportrange protocol=udp
if ($LASTEXITCODE -ne 0) { throw "Unable to query UDP excluded port ranges" }
if (($tcpRanges -join [Environment]::NewLine) -notmatch '23555\s+23559') { throw "TCP port range 23555-23559 was not reserved" }
if (($udpRanges -join [Environment]::NewLine) -notmatch '23555\s+23559') { throw "UDP port range 23555-23559 was not reserved" }

function Get-FirewallRuleSnapshot($rule) {
  return [ordered]@{
    ApplicationName = [string]$rule.ApplicationName
    Protocol = [int]$rule.Protocol
    Direction = [int]$rule.Direction
    Action = [int]$rule.Action
    Enabled = [bool]$rule.Enabled
    Profiles = [int]$rule.Profiles
    RemoteAddresses = [string]$rule.RemoteAddresses
    LocalPorts = [string]$rule.LocalPorts
    RemotePorts = [string]$rule.RemotePorts
    InterfaceTypes = [string]$rule.InterfaceTypes
    EdgeTraversal = [bool]$rule.EdgeTraversal
    Description = [string]$rule.Description
  }
}

$userRuleName = "Audio-Go User-Owned Test Rule"
# The hosted Windows runner rejects attempts to add a second firewall rule,
# but the installer-created TCP rule is already present and fully configured.
# Rename that existing INetFwRule to simulate a separately user-owned rule.
# INetFwRule.Name is read/write; the uninstall helper must leave unknown names
# alone even when they point to the Audio-Go executable.
$userRuleSnapshot = Get-FirewallRuleSnapshot $tcpRule
$tcpRule.Name = $userRuleName
$userRuleBeforeUninstall = $null
foreach ($rule in $firewallPolicy.Rules) {
  if ($rule.Name -eq $userRuleName) { $userRuleBeforeUninstall = $rule; break }
}
if ($null -eq $userRuleBeforeUninstall) { throw "The renamed user-owned firewall fixture was not found" }
$renamedSnapshot = Get-FirewallRuleSnapshot $userRuleBeforeUninstall
if ((ConvertTo-Json -InputObject $userRuleSnapshot -Compress) -cne (ConvertTo-Json -InputObject $renamedSnapshot -Compress)) {
  throw "Renaming the user-owned firewall fixture unexpectedly changed its settings. Before=$($userRuleSnapshot | ConvertTo-Json -Compress); After=$($renamedSnapshot | ConvertTo-Json -Compress)"
}
Set-ItemProperty -Path $runKey -Name "Gemacast" -Value $exe
$uninstall = Start-Process -FilePath $uninstaller -ArgumentList "/S" -Wait -PassThru
if ($uninstall.ExitCode -ne 0) { throw "Silent uninstall failed: $($uninstall.ExitCode)" }

if (Test-Path $installDir) { throw "Install directory remains after uninstall" }
if (Test-Path (Join-Path $installDir "manage-firewall.ps1")) { throw "Firewall helper remains after uninstall" }
if (Test-Path (Join-Path $installDir "remove-legacy-msi.ps1")) { throw "Legacy MSI migration helper remains after uninstall" }
$runValuesAfterUninstall = Get-ItemProperty -Path $runKey
$runPropertiesAfterUninstall = $runValuesAfterUninstall.PSObject.Properties.Name
if ($runPropertiesAfterUninstall -contains "Audio-Go" -or $runPropertiesAfterUninstall -contains "Gemacast") {
  throw "Audio-Go or legacy startup registry value remains after uninstall"
}
$firewallPolicy = New-Object -ComObject HNetCfg.FwPolicy2
foreach ($managedRuleName in @("Audio-Go Windows (TCP)", "Audio-Go Windows (UDP)")) {
  foreach ($rule in $firewallPolicy.Rules) {
    if ($rule.Name -eq $managedRuleName -and [string]$rule.ApplicationName -ieq $exe) {
      throw "Audio-Go firewall rule remains after uninstall: $managedRuleName"
    }
  }
}
$userRuleAfterUninstall = $null
foreach ($rule in $firewallPolicy.Rules) {
  if ($rule.Name -eq $userRuleName) { $userRuleAfterUninstall = $rule; break }
}
if ($null -eq $userRuleAfterUninstall) { throw "The user-owned firewall rule was removed by Audio-Go uninstall" }
$userRuleSnapshotAfter = Get-FirewallRuleSnapshot $userRuleAfterUninstall
if ((ConvertTo-Json -InputObject $userRuleSnapshot -Compress) -cne (ConvertTo-Json -InputObject $userRuleSnapshotAfter -Compress)) {
  throw "The user-owned firewall rule was removed or modified by Audio-Go uninstall. Before=$($userRuleSnapshot | ConvertTo-Json -Compress); After=$($userRuleSnapshotAfter | ConvertTo-Json -Compress)"
}
$firewallPolicy.Rules.Remove($userRuleName)
$userRuleCleanup = $null
foreach ($rule in $firewallPolicy.Rules) {
  if ($rule.Name -eq $userRuleName) { $userRuleCleanup = $rule; break }
}
if ($null -ne $userRuleCleanup) { throw "The test-only user-owned firewall fixture could not be cleaned up" }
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
