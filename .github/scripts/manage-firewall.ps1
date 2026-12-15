[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [ValidateSet('Add', 'Remove')]
    [string]$Action,
    [Parameter(Mandatory = $true)]
    [string]$ProgramPath
)
$ErrorActionPreference = 'Stop'
$logPath = Join-Path $env:TEMP 'Audio-Go-Firewall.log'
function Write-FirewallLog([string]$Message) {
    Add-Content -Path $logPath -Value "$(Get-Date -Format o) $Message"
}
function Find-FirewallRule([string]$Name) {
    foreach ($candidate in $policy.Rules) {
        if ([string]$candidate.Name -eq $Name) { return $candidate }
    }
    return $null
}
$rules = @(
    @{ Name = 'Audio-Go Windows (TCP)'; Protocol = 6; ProtocolName = 'TCP' },
    @{ Name = 'Audio-Go Windows (UDP)'; Protocol = 17; ProtocolName = 'UDP' }
)
try {
    if (-not $ProgramPath) { throw 'ProgramPath is empty.' }
    $ProgramPath = [System.IO.Path]::GetFullPath($ProgramPath)
    if ($Action -eq 'Add' -and -not (Test-Path -LiteralPath $ProgramPath -PathType Leaf)) {
        throw "The application executable does not exist: $ProgramPath"
    }
    $policy = New-Object -ComObject HNetCfg.FwPolicy2
    foreach ($spec in $rules) {
        $existingRule = Find-FirewallRule $spec.Name
        if ($null -ne $existingRule) {
            $existingProgram = [string]$existingRule.ApplicationName
            if ($existingProgram -ieq $ProgramPath) {
                $policy.Rules.Remove($spec.Name)
                Write-FirewallLog "Removed previous managed rule '$($spec.Name)' for '$ProgramPath'."
            }
            elseif ($Action -eq 'Add') {
                throw "A firewall rule named '$($spec.Name)' already exists for a different program ('$existingProgram'); refusing to overwrite it."
            }
        }
        if ($Action -eq 'Add') {
            $rule = New-Object -ComObject HNetCfg.FWRule
            $rule.Name = $spec.Name
            $rule.Description = "Allow Audio-Go $($spec.ProtocolName) traffic from the local subnet"
            $rule.ApplicationName = $ProgramPath
            $rule.Protocol = [int]$spec.Protocol
            $rule.Direction = 1
            $rule.Enabled = $true
            $rule.Profiles = 7
            $rule.Action = 1
            $rule.RemoteAddresses = 'LocalSubnet'
            $rule.LocalPorts = '*'
            $rule.RemotePorts = '*'
            $rule.InterfaceTypes = 'All'
            $rule.EdgeTraversal = $false
            $policy.Rules.Add($rule)

            $createdRule = Find-FirewallRule $spec.Name
            if ($null -eq $createdRule) { throw "Firewall rule '$($spec.Name)' was not found after creation." }
            $remoteAddresses = [string]$createdRule.RemoteAddresses
            if (
                -not $createdRule.Enabled -or
                [string]$createdRule.ApplicationName -ine $ProgramPath -or
                [int]$createdRule.Protocol -ne [int]$spec.Protocol -or
                [int]$createdRule.Direction -ne 1 -or
                [int]$createdRule.Action -ne 1 -or
                (([int]$createdRule.Profiles -band 7) -ne 7) -or
                $remoteAddresses -notmatch '(^|,)\s*LocalSubnet(\s*,|$)'
            ) {
                throw "Firewall rule '$($spec.Name)' failed read-back verification."
            }
            Write-FirewallLog "Verified '$($spec.Name)' ($($spec.ProtocolName), inbound, allow, LocalSubnet) for '$ProgramPath'."
        }
        else {
            $remainingRule = Find-FirewallRule $spec.Name
            if ($null -ne $remainingRule -and [string]$remainingRule.ApplicationName -ieq $ProgramPath) {
                throw "Managed firewall rule '$($spec.Name)' remains after removal."
            }
            Write-FirewallLog "Verified removal of '$($spec.Name)' for '$ProgramPath'."
        }
    }
    exit 0
}
catch {
    Write-FirewallLog "ERROR: $($_.Exception.Message)"
    Write-FirewallLog "ERROR TYPE: $($_.Exception.GetType().FullName)"
    Write-FirewallLog "ERROR DETAILS: $($_ | Out-String)"
    Write-Error "Audio-Go firewall configuration failed: $($_.Exception.Message)"
    exit 1
}
