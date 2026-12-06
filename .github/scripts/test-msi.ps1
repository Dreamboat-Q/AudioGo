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
Write-Host "`n=== Verifying Installation ==="
$installDir = "$env:ProgramFiles\Gemacast"
$errors = @()

# Check main executable
if (-not (Test-Path "$installDir\gemacast-pc.exe")) {
    $errors += "gemacast-pc.exe not found in $installDir"
} else {
    Write-Host "PASS: gemacast-pc.exe exists"
}

# Query the firewall API, not localized netsh display text. WiX creates
# application-scoped inbound rules; verify their real filters and target path.
function Test-AudioGoFirewallRule($displayName, $protocol, $expectedProgram) {
    $rules = @(Get-NetFirewallRule -DisplayName $displayName -ErrorAction SilentlyContinue)
    if ($rules.Count -eq 0) {
        Write-Host "FAIL: no Windows Firewall rule with DisplayName '$displayName'"
        $nearMatches = @(Get-NetFirewallRule -ErrorAction SilentlyContinue |
            Where-Object { $_.DisplayName -like '*Audio-Go*' })
        if ($nearMatches.Count -gt 0) {
            Write-Host "Related Audio-Go rules found:"
            $nearMatches | Format-Table DisplayName, Name, Enabled, Direction, Action, Profile -AutoSize
        } else {
            Write-Host "No Audio-Go display-name rules exist in the Windows Firewall policy."
        }
        return $false
    }

    $expected = [System.IO.Path]::GetFullPath($expectedProgram)
    foreach ($rule in $rules) {
        $appFilter = Get-NetFirewallApplicationFilter -AssociatedNetFirewallRule $rule -ErrorAction SilentlyContinue
        $portFilter = Get-NetFirewallPortFilter -AssociatedNetFirewallRule $rule -ErrorAction SilentlyContinue
        $actualProgram = if ($appFilter) { [string]$appFilter.Program } else { "" }
        $actualProtocol = if ($portFilter) { [string]$portFilter.Protocol } else { "" }
        $programMatches = $actualProgram -and
            ([string]::Equals($actualProgram.Trim('"'), $expected, [System.StringComparison]::OrdinalIgnoreCase))
        $protocolMatches = $actualProtocol -eq $protocol -or
            ($protocol -eq "TCP" -and $actualProtocol -eq "6") -or
            ($protocol -eq "UDP" -and $actualProtocol -eq "17")
        $ruleIsValid = $rule.Enabled -eq "True" -and
            $rule.Direction -eq "Inbound" -and
            $rule.Action -eq "Allow" -and
            $programMatches -and $protocolMatches

        Write-Host ("Firewall rule '{0}': Enabled={1}, Direction={2}, Action={3}, Program='{4}', Protocol='{5}'" -f
            $displayName, $rule.Enabled, $rule.Direction, $rule.Action, $actualProgram, $actualProtocol)
        if ($ruleIsValid) {
            Write-Host "PASS: $protocol firewall rule exists and targets the installed Audio-Go executable"
            return $true
        }
    }

    Write-Host "FAIL: '$displayName' exists, but no enabled inbound allow rule targets '$expected' with protocol $protocol"
    return $false
}

$expectedProgram = Join-Path $installDir "gemacast-pc.exe"
if (-not (Test-AudioGoFirewallRule "Audio-Go (TCP)" "TCP" $expectedProgram)) {
    $errors += "TCP firewall rule missing or has incorrect filters"
}
if (-not (Test-AudioGoFirewallRule "Audio-Go (UDP)" "UDP" $expectedProgram)) {
    $errors += "UDP firewall rule missing or has incorrect filters"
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
    # Try alternative location
    $altMenu = Get-ChildItem "$env:ProgramData\Microsoft\Windows\Start Menu\Programs" -Filter "*Audio-Go*" -Recurse -ErrorAction SilentlyContinue
    if ($altMenu) {
        Write-Host "PASS: Start Menu shortcut found at $($altMenu.FullName)"
    } else {
        $errors += "Start Menu shortcut not found"
    }
}

# Smoke test: start the app and deliberately leave it running so MSI must close it
# before uninstalling.
Write-Host "`nSmoke test: starting gemacast-pc.exe..."
$app = Start-Process -FilePath "$installDir\gemacast-pc.exe" -PassThru

try {
    Start-Sleep -Seconds 10

    if ($app.HasExited) {
        $errors += "gemacast-pc.exe exited prematurely with code $($app.ExitCode)"
    } else {
        Write-Host "PASS: gemacast-pc.exe is running (PID $($app.Id))"
    }
    if ($errors.Count -gt 0) {
        Write-Host "`n=== INSTALLATION FAILURES ==="
        $errors | ForEach-Object { Write-Host "FAIL: $_" }
        exit 1
    }
    Write-Host "`nAll installation checks passed"

    # ── Uninstall, with the app still running ─────────────────────────────
    Write-Host "`n=== Uninstalling MSI (app still running) ==="
    $proc = Start-Process msiexec -ArgumentList "/x", "`"$msiPath`"", "/qn", "/norestart" -Wait -PassThru
    # Exactly 0. 3010 means a reboot was requested, which is what a failed close
    # looks like from out here.
    if ($proc.ExitCode -ne 0) {
        Write-Error "MSI uninstall failed with exit code $($proc.ExitCode)"
        exit 1
    }
    Write-Host "MSI uninstalled successfully"

    # Checked here rather than below, because the cleanup in `finally` would make
    # the assertion pass on its own.
    $survivors = @()
    foreach ($name in @("gemacast-pc")) {
        if (Get-Process $name -ErrorAction SilentlyContinue) {
            $survivors += $name
        } else {
            Write-Host "PASS: no $name process survived the uninstall"
        }
    }
    if ($survivors.Count -gt 0) {
        Write-Host "`n=== UNINSTALL FAILURES ==="
        $survivors | ForEach-Object { Write-Host "FAIL: $_ is still running after uninstall" }
        exit 1
    }
}
finally {
    # A failed assertion above must not leave processes behind for the rest of the job.
    Get-Process gemacast-pc -ErrorAction SilentlyContinue | Stop-Process -Force -ErrorAction SilentlyContinue
}

# ── Verify Uninstall ──────────────────────────────────────────────────────
Write-Host "`n=== Verifying Uninstall Cleanup ==="
$errors = @()

# Installation directory should be removed
if (Test-Path $installDir) {
    $remaining = Get-ChildItem $installDir -Recurse
    if ($remaining.Count -gt 0) {
        $errors += "Installation directory still contains files: $($remaining.Name -join ', ')"
    } else {
        Write-Host "PASS: Installation directory is empty (will be removed)"
    }
} else {
    Write-Host "PASS: Installation directory removed"
}

# Firewall rules should be cleaned up. Use the same API queried above.
foreach ($displayName in @("Audio-Go (TCP)", "Audio-Go (UDP)")) {
    $remainingRules = @(Get-NetFirewallRule -DisplayName $displayName -ErrorAction SilentlyContinue)
    if ($remainingRules.Count -eq 0) {
        Write-Host "PASS: firewall rule '$displayName' removed"
    } else {
        $errors += "Firewall rule '$displayName' still exists after uninstall"
        $remainingRules | Format-Table DisplayName, Enabled, Direction, Action -AutoSize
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
    Write-Host "`n=== UNINSTALL FAILURES ==="
    $errors | ForEach-Object { Write-Host "FAIL: $_" }
    exit 1
}
Write-Host "`nAll uninstall checks passed"
# Explicit, because the last thing above is netsh reporting "No rules match" with
# exit code 1. Without this the script inherits it and a clean run fails the job.
exit 0
