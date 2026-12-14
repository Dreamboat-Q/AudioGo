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
$rules = @(
    @{ Name = 'Audio-Go (TCP)'; Protocol = 'TCP' },
    @{ Name = 'Audio-Go (UDP)'; Protocol = 'UDP' }
)
try {
    Import-Module NetSecurity -ErrorAction Stop
    if (-not $ProgramPath) { throw 'ProgramPath is empty.' }
    if ($Action -eq 'Add' -and -not (Test-Path -LiteralPath $ProgramPath -PathType Leaf)) {
        throw "The application executable does not exist: $ProgramPath"
    }
    foreach ($spec in $rules) {
        $existingRules = @(Get-NetFirewallRule -DisplayName $spec.Name -ErrorAction SilentlyContinue)
        foreach ($existingRule in $existingRules) {
            $applicationFilter = Get-NetFirewallApplicationFilter -AssociatedNetFirewallRule $existingRule
            $existingProgram = [string]$applicationFilter.Program
            if ($existingProgram -ieq $ProgramPath) {
                Remove-NetFirewallRule -InputObject $existingRule -ErrorAction Stop
                Write-FirewallLog "Removed previous managed rule '$($spec.Name)' for '$ProgramPath'."
            }
            elseif ($Action -eq 'Add') {
                throw "A firewall rule named '$($spec.Name)' already exists for a different program ('$existingProgram'); refusing to overwrite it."
            }
        }
        if ($Action -eq 'Add') {
            $ruleParameters = @{
                DisplayName = $spec.Name
                Description = "Allow Audio-Go $($spec.Protocol) traffic from the local subnet"
                Direction = 'Inbound'
                Action = 'Allow'
                Enabled = 'True'
                Program = $ProgramPath
                Protocol = $spec.Protocol
                RemoteAddress = 'LocalSubnet'
                Profile = 'Any'
                PolicyStore = 'PersistentStore'
                ErrorAction = 'Stop'
            }
            New-NetFirewallRule @ruleParameters | Out-Null
            $createdRules = @(Get-NetFirewallRule -DisplayName $spec.Name -ErrorAction Stop)
            $verified = $false
            foreach ($createdRule in $createdRules) {
                $applicationFilter = Get-NetFirewallApplicationFilter -AssociatedNetFirewallRule $createdRule
                $portFilter = Get-NetFirewallPortFilter -AssociatedNetFirewallRule $createdRule
                $addressFilter = Get-NetFirewallAddressFilter -AssociatedNetFirewallRule $createdRule
                if ($createdRule.Enabled -eq 'True' -and $createdRule.Direction -eq 'Inbound' -and $createdRule.Action -eq 'Allow' -and $applicationFilter.Program -ieq $ProgramPath -and $portFilter.Protocol -eq $spec.Protocol -and @($addressFilter.RemoteAddress) -contains 'LocalSubnet') {
                    $verified = $true
                    break
                }
            }
            if (-not $verified) {
                throw "The firewall rule '$($spec.Name)' was created but did not pass read-back verification."
            }
            Write-FirewallLog "Verified '$($spec.Name)' ($($spec.Protocol), inbound, allow, LocalSubnet) for '$ProgramPath'."
        }
        else {
            $remainingManaged = @(
                Get-NetFirewallRule -DisplayName $spec.Name -ErrorAction SilentlyContinue |
                    Where-Object {
                        $filter = Get-NetFirewallApplicationFilter -AssociatedNetFirewallRule $_
                        $filter.Program -ieq $ProgramPath
                    }
            )
            if ($remainingManaged.Count -gt 0) {
                throw "Managed firewall rule '$($spec.Name)' remains after removal."
            }
            Write-FirewallLog "Verified removal of '$($spec.Name)' for '$ProgramPath'."
        }
    }
    exit 0
}
catch {
    Write-FirewallLog "ERROR: $($_.Exception.Message)"
    Write-Error "Audio-Go firewall configuration failed: $($_.Exception.Message)"
    exit 1
}
