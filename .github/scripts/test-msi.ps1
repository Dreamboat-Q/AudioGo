# Full MSI installer test: custom-folder cycle -> install -> verify -> smoke test ->
# uninstall while running -> verify cleanup.
# Expects env var: MSI_PATH (absolute path to the .msi file)
$ErrorActionPreference = 'Stop'

$msiPath = $env:MSI_PATH
if (-not $msiPath -or -not (Test-Path $msiPath)) {
    Write-Error "MSI_PATH is not set or file does not exist: $msiPath"
    exit 1
}

$regKey = "HKLM:\SOFTWARE\EchaApriliyanto\Gemacast"

# The block the installer excludes from ephemeral allocation. Mirrors
# gemacast-core's Ports:: constants and Product.wxs's netsh custom actions.
$reservedStart = 23555
$reservedEnd = 23559

# Whether netsh reports our exclusion for one protocol. The table prints
# "<start> <end>" per row, so both endpoints on one line is an exact match.
function Test-PortExclusion($proto) {
    $out = netsh int ipv4 show excludedportrange protocol=$proto 2>&1 | Out-String
    return $out -match "\b$reservedStart\s+$reservedEnd\b"
}

# ── Custom Folder Cycle ───────────────────────────────────────────────────
# Gates the directory nesting and the remembered install location. The browse
# dialog retargets INSTALLROOT, so passing it here is the silent equivalent.
# This runs first so the registry is clean for the default install below, which
# makes uninstall's removal of the remembered path load-bearing.
# It cannot gate the dialog wiring itself - that needs a human clicking Change.
Write-Host "=== Installing MSI to a custom folder ==="
$customRoot = "$env:SystemDrive\GemacastCustomTest"
$customDir = "$customRoot\Gemacast"

$proc = Start-Process msiexec -ArgumentList "/i", "`"$msiPath`"", "/qn", "/norestart", "INSTALLROOT=`"$customRoot`"" -Wait -PassThru
if ($proc.ExitCode -ne 0) {
    Write-Error "Custom-folder install failed with exit code $($proc.ExitCode)"
    exit 1
}

$errors = @()

foreach ($f in @("gemacast-pc.exe")) {
    if (-not (Test-Path "$customDir\$f")) {
        $errors += "$f not found in $customDir"
    } else {
        Write-Host "PASS: $f installed under the Gemacast subfolder"
    }
}

# The reported bug was files landing straight in the folder the user picked.
$flat = Get-ChildItem $customRoot -File -ErrorAction SilentlyContinue
if ($flat) {
    $errors += "files scattered flat in ${customRoot}: $($flat.Name -join ', ')"
} else {
    Write-Host "PASS: nothing scattered flat in the picked folder"
}

# Remembered so the next upgrade does not relocate the install.
$remembered = (Get-ItemProperty -Path $regKey -Name InstallDir -ErrorAction SilentlyContinue).InstallDir
if ($remembered -and $remembered.TrimEnd('\') -eq $customDir) {
    Write-Host "PASS: install location remembered as $remembered"
} else {
    $errors += "remembered InstallDir is '$remembered', expected '$customDir'"
}

Write-Host "`n=== Uninstalling the custom-folder install ==="
$proc = Start-Process msiexec -ArgumentList "/x", "`"$msiPath`"", "/qn", "/norestart" -Wait -PassThru
if ($proc.ExitCode -ne 0) {
    $errors += "custom-folder uninstall failed with exit code $($proc.ExitCode)"
}

$leftover = Get-ChildItem $customDir -Recurse -ErrorAction SilentlyContinue
if ($leftover) {
    $errors += "custom install directory still contains: $($leftover.Name -join ', ')"
} else {
    Write-Host "PASS: custom install directory cleaned up"
}

$remembered = (Get-ItemProperty -Path $regKey -Name InstallDir -ErrorAction SilentlyContinue).InstallDir
if ($remembered) {
    $errors += "remembered InstallDir survived uninstall: $remembered"
} else {
    Write-Host "PASS: remembered install location removed"
}

if ($errors.Count -gt 0) {
    Write-Host "`n=== CUSTOM FOLDER FAILURES ==="
    $errors | ForEach-Object { Write-Host "FAIL: $_" }
    exit 1
}
if ((Test-Path $customRoot) -and ((Split-Path $customRoot -Leaf) -eq "GemacastCustomTest")) {
    Remove-Item $customRoot -Recurse -Force -ErrorAction SilentlyContinue
}
Write-Host "`nAll custom-folder checks passed"

# ── Install ────────────────────────────────────────────────────────────────
Write-Host "`n=== Installing MSI ==="
$proc = Start-Process msiexec -ArgumentList "/i", "`"$msiPath`"", "/qn", "/norestart" -Wait -PassThru
if ($proc.ExitCode -ne 0) {
    Write-Error "MSI install failed with exit code $($proc.ExitCode)"
    exit 1
}
Write-Host "MSI installed successfully"

# ── Verify Installation ───────────────────────────────────────────────────
Write-Host ""
Write-Host "=== Verifying Installation ==="
$installDir = "$env:ProgramFiles\Gemacast"
$exePath = Join-Path $installDir "gemacast-pc.exe"
$errors = @()

function Get-AudioGoFirewallRule([string]$displayName, [string]$expectedProtocol, [string]$expectedProgram) {
    $rules = @(Get-NetFirewallRule -DisplayName $displayName -ErrorAction SilentlyContinue)
    foreach ($rule in $rules) {
        $appFilter = Get-NetFirewallApplicationFilter -AssociatedNetFirewallRule $rule -ErrorAction SilentlyContinue |
            Select-Object -First 1
        $portFilter = Get-NetFirewallPortFilter -AssociatedNetFirewallRule $rule -ErrorAction SilentlyContinue |
            Select-Object -First 1
        $addressFilter = Get-NetFirewallAddressFilter -AssociatedNetFirewallRule $rule -ErrorAction SilentlyContinue |
            Select-Object -First 1

        $protocolNumber = if ($expectedProtocol -eq "TCP") { "6" } else { "17" }
        $protocolValue = [string]$portFilter.Protocol
        $protocolMatches = ($protocolValue -ieq $expectedProtocol) -or ($protocolValue -eq $protocolNumber)
        $remoteAddresses = @($addressFilter.RemoteAddress | ForEach-Object { [string]$_ })
        $programMatches = [string]$appFilter.Program -ieq $expectedProgram
        $scopeMatches = $remoteAddresses -contains "LocalSubnet"

        if ([bool]$rule.Enabled -and
            [string]$rule.Direction -eq "Inbound" -and
            [string]$rule.Action -eq "Allow" -and
            $programMatches -and $protocolMatches -and $scopeMatches) {
            return $rule
        }
    }

    Write-Host "Firewall diagnostic for '$displayName':"
    $service = Get-Service -Name MpsSvc -ErrorAction SilentlyContinue
    if ($service) {
        Write-Host "  Windows Defender Firewall service: $($service.Status), startup=$($service.StartType)"
    } else {
        Write-Host "  Windows Defender Firewall service: not queryable"
    }
    foreach ($rule in $rules) {
        $app = Get-NetFirewallApplicationFilter -AssociatedNetFirewallRule $rule -ErrorAction SilentlyContinue
        $port = Get-NetFirewallPortFilter -AssociatedNetFirewallRule $rule -ErrorAction SilentlyContinue
        $address = Get-NetFirewallAddressFilter -AssociatedNetFirewallRule $rule -ErrorAction SilentlyContinue
        Write-Host "  Candidate: enabled=$($rule.Enabled), direction=$($rule.Direction), action=$($rule.Action), program=$($app.Program), protocol=$($port.Protocol), remote=$($address.RemoteAddress)"
    }
    $allRules = netsh advfirewall firewall show rule name=all verbose 2>&1 | Out-String
    $matchingLines = $allRules -split "\r?\n" | Where-Object { $_ -match "Audio-Go|gemacast-pc.exe" }
    if ($matchingLines) {
        Write-Host "  netsh matching lines:"
        $matchingLines | ForEach-Object { Write-Host "    $_" }
    } else {
        Write-Host "  netsh: no Audio-Go / gemacast-pc.exe rule entries"
    }
    return $null
}

# Check main executable
if (-not (Test-Path $exePath)) {
    $errors += "gemacast-pc.exe not found in $installDir"
} else {
    Write-Host "PASS: gemacast-pc.exe exists"
}

# Check the firewall rules use the installed executable, inbound traffic, and LocalSubnet scope.
$tcpRule = Get-AudioGoFirewallRule "Audio-Go (TCP)" "TCP" $exePath
if ($tcpRule) {
    Write-Host "PASS: TCP firewall rule is enabled for the installed EXE and LocalSubnet"
} else {
    $errors += "TCP firewall rule is missing or has an incorrect program/protocol/scope"
}

$udpRule = Get-AudioGoFirewallRule "Audio-Go (UDP)" "UDP" $exePath
if ($udpRule) {
    Write-Host "PASS: UDP firewall rule is enabled for the installed EXE and LocalSubnet"
} else {
    $errors += "UDP firewall rule is missing or has an incorrect program/protocol/scope"
}

# Check port reservation
foreach ($proto in @("tcp", "udp")) {
    if (Test-PortExclusion $proto) {
        Write-Host "PASS: $proto ports $reservedStart-$reservedEnd excluded from ephemeral allocation"
    } else {
        $errors += "$proto ports $reservedStart-$reservedEnd not excluded after install"
    }
}

# Check Start Menu shortcut
$startMenu = "$env:ProgramData\Microsoft\Windows\Start Menu\Programs\Audio-Go\Audio-Go.lnk"
if (Test-Path $startMenu) {
    Write-Host "PASS: Start Menu shortcut exists"
} else {
    $altMenu = Get-ChildItem "$env:ProgramData\Microsoft\Windows\Start Menu\Programs" -Filter "*Audio-Go*" -Recurse -ErrorAction SilentlyContinue
    if ($altMenu) {
        Write-Host "PASS: Start Menu shortcut found at $($altMenu.FullName)"
    } else {
        $errors += "Start Menu shortcut not found"
    }
}

# Add a separately user-owned rule for the same EXE. Uninstall may remove only
# Audio-Go's two installer-owned rules; it must preserve this custom rule.
$preservedRuleName = "Audio-Go User Rule Preservation Test $env:GITHUB_RUN_ID"
$preservedRuleCreated = $false
if (Test-Path $exePath) {
    try {
        New-NetFirewallRule -DisplayName $preservedRuleName -Direction Inbound -Action Allow -Program $exePath -Protocol UDP -Profile Private -RemoteAddress LocalSubnet -ErrorAction Stop | Out-Null
        $preservedRuleCreated = $true
        Write-Host "PASS: created user-owned firewall preservation sentinel"
    } catch {
        $errors += "Could not create user-owned firewall preservation sentinel: $($_.Exception.Message)"
    }
} else {
    $errors += "Could not create firewall preservation sentinel because the installed EXE is missing"
}

# Smoke-test the actual Windows EXE. A failed assertion must not skip uninstall.
$app = $null
if (Test-Path $exePath) {
    Write-Host ""
    Write-Host "Smoke test: starting gemacast-pc.exe..."
    try {
        $app = Start-Process -FilePath $exePath -PassThru
        Start-Sleep -Seconds 10
        if ($app.HasExited) {
            $errors += "gemacast-pc.exe exited prematurely with code $($app.ExitCode)"
        } else {
            Write-Host "PASS: gemacast-pc.exe is running (PID $($app.Id))"
        }
    } catch {
        $errors += "Could not start gemacast-pc.exe: $($_.Exception.Message)"
    }
} else {
    $errors += "Smoke test skipped because gemacast-pc.exe is missing"
}

# Always attempt MSI uninstall even when the firewall or smoke-test assertions fail.
Write-Host ""
Write-Host "=== Uninstalling MSI (app may still be running) ==="
try {
    $uninstall = Start-Process msiexec -ArgumentList "/x", "`"$msiPath`"", "/qn", "/norestart" -Wait -PassThru
    if ($uninstall.ExitCode -eq 0) {
        Write-Host "PASS: MSI uninstall completed"
    } else {
        $errors += "MSI uninstall failed with exit code $($uninstall.ExitCode)"
    }
} catch {
    $errors += "Could not execute MSI uninstall: $($_.Exception.Message)"
}

if (Get-Process gemacast-pc -ErrorAction SilentlyContinue) {
    $errors += "gemacast-pc process survived MSI uninstall"
} else {
    Write-Host "PASS: no gemacast-pc process survived the uninstall"
}
Get-Process gemacast-pc -ErrorAction SilentlyContinue | Stop-Process -Force -ErrorAction SilentlyContinue

# ── Verify Uninstall ──────────────────────────────────────────────────────
Write-Host ""
Write-Host "=== Verifying Uninstall Cleanup ==="

if (Test-Path $installDir) {
    $remaining = @(Get-ChildItem $installDir -Recurse -ErrorAction SilentlyContinue)
    if ($remaining.Count -gt 0) {
        $errors += "Installation directory still contains files: $($remaining.Name -join ', ')"
    } else {
        Write-Host "PASS: Installation directory is empty (will be removed)"
    }
} else {
    Write-Host "PASS: Installation directory removed"
}

foreach ($displayName in @("Audio-Go (TCP)", "Audio-Go (UDP)")) {
    $remainingRules = @(Get-NetFirewallRule -DisplayName $displayName -ErrorAction SilentlyContinue)
    if ($remainingRules.Count -eq 0) {
        Write-Host "PASS: $displayName firewall rule removed"
    } else {
        $errors += "$displayName firewall rule still exists after uninstall"
    }
}

if ($preservedRuleCreated) {
    $preservedRules = @(Get-NetFirewallRule -DisplayName $preservedRuleName -ErrorAction SilentlyContinue)
    if ($preservedRules.Count -gt 0) {
        Write-Host "PASS: user-owned firewall rule was preserved by uninstall"
    } else {
        $errors += "User-owned firewall rule was removed by MSI uninstall"
    }
    $preservedRules | Remove-NetFirewallRule -ErrorAction SilentlyContinue
    if (Get-NetFirewallRule -DisplayName $preservedRuleName -ErrorAction SilentlyContinue) {
        $errors += "Test firewall preservation sentinel could not be cleaned up"
    } else {
        Write-Host "PASS: firewall preservation sentinel cleaned up by test"
    }
}

# The exclusion must not outlive the product - it would keep the block off-limits
# to every other program on the box for nothing.
foreach ($proto in @("tcp", "udp")) {
    if (Test-PortExclusion $proto) {
        $errors += "$proto ports $reservedStart-$reservedEnd still excluded after uninstall"
    } else {
        Write-Host "PASS: $proto port exclusion removed"
    }
}

if ($errors.Count -gt 0) {
    Write-Host ""
    Write-Host "=== MSI INSTALLER TEST FAILURES ==="
    $errors | ForEach-Object { Write-Host "FAIL: $_" }
    exit 1
}
Write-Host ""
Write-Host "All MSI installer checks passed"
exit 0
