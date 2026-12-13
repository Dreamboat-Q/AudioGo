$ErrorActionPreference = 'Stop'
$upgradeCode = '{6D490F3C-E477-4FC8-ABF4-71D7CFEA7B53}'
try {
    $installer = New-Object -ComObject WindowsInstaller.Installer
    $products = @($installer.RelatedProducts($upgradeCode))
    foreach ($productCode in $products) {
        Write-Output "Removing previous Audio-Go MSI product $productCode"
        $process = Start-Process -FilePath "$env:SystemRoot\System32\msiexec.exe" -ArgumentList @('/x', $productCode, '/qn', '/norestart') -Wait -PassThru
        if ($process.ExitCode -notin @(0, 1605, 1614, 3010)) {
            throw "Previous MSI product $productCode could not be removed (exit $($process.ExitCode))"
        }
    }
    exit 0
}
catch {
    Write-Error "无法清理旧版 Windows 安装程序：$($_.Exception.Message)"
    exit 1
}
