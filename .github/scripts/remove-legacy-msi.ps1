$ErrorActionPreference = 'Stop'
$upgradeCode = '{6D490F3C-E477-4FC8-ABF4-71D7CFEA7B53}'
$logPath = Join-Path $env:TEMP "Audio-Go-MSI-Migration.log"
$msiLogDir = Join-Path $env:TEMP "Audio-Go-MSI-Uninstall-Logs"
New-Item -ItemType Directory -Force -Path $msiLogDir | Out-Null
"Starting legacy MSI migration at $(Get-Date -Format o)" | Set-Content -Path $logPath

try {
    $installer = New-Object -ComObject WindowsInstaller.Installer
    $products = @($installer.RelatedProducts($upgradeCode))
    Add-Content -Path $logPath -Value "RelatedProducts count: $($products.Count)"
    foreach ($productCode in $products) {
        Add-Content -Path $logPath -Value "Removing previous MSI product $productCode"
        $productIdForLog = $productCode.Replace('{', '').Replace('}', '')
        $verboseLog = Join-Path $msiLogDir "uninstall-$productIdForLog.log"
        $arguments = @('/x', $productCode, '/qn', '/norestart', '/l*v', ('"' + $verboseLog + '"'))
        $process = Start-Process -FilePath "$env:SystemRoot\System32\msiexec.exe" -ArgumentList $arguments -Wait -PassThru
        Add-Content -Path $logPath -Value ("msiexec exit code for " + $productCode + ": " + $process.ExitCode + "; log: " + $verboseLog)
        if ($process.ExitCode -notin @(0, 1605, 1614, 3010)) {
            throw "Previous MSI product $productCode could not be removed (exit $($process.ExitCode)); see $verboseLog"
        }
    }
    Add-Content -Path $logPath -Value "Legacy MSI migration completed successfully"
    exit 0
}
catch {
    Add-Content -Path $logPath -Value "ERROR: $($_.Exception.Message)"
    Write-Error "无法清理旧版 Windows 安装程序：$($_.Exception.Message)"
    exit 1
}
