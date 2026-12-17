param([string]$DestinationDirectory = (Join-Path $PSScriptRoot '..\..\数据库备份\自动备份'))
$ErrorActionPreference = 'Stop'
$backend = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
$statusLog = Join-Path $backend 'data\backup-status.log'
try {
    New-Item -ItemType Directory -Force -Path $DestinationDirectory | Out-Null
    $directory = (Resolve-Path -LiteralPath $DestinationDirectory).Path
    $name = 'bizopp-' + (Get-Date -Format 'yyyyMMdd-HHmmss') + '-' + [guid]::NewGuid().ToString('N').Substring(0,8)
    $pending = Join-Path $directory ($name + '.sql.incomplete')
    $completed = Join-Path $directory ($name + '.sql')
    $secure = Get-Content -Raw -LiteralPath (Join-Path $backend 'data\mysql-password.secure') | ConvertTo-SecureString
    $env:MYSQL_PASSWORD = [System.Net.NetworkCredential]::new('', $secure).Password
    $env:MYSQL_USER = 'bizopp_local'
    & (Join-Path $PSScriptRoot 'backup-mysql.ps1') -Database 'bizopp_benefit' -Destination $pending
    $hash = (Get-FileHash -LiteralPath $pending -Algorithm SHA256).Hash
    Move-Item -LiteralPath $pending -Destination $completed
    [IO.File]::WriteAllText($completed + '.sha256', $hash + "`n", [Text.UTF8Encoding]::new($false))
    & (Join-Path $PSScriptRoot 'backup-local-settings.ps1') -Destination (Join-Path $directory ($name + '.settings.dpapi'))
    Add-Content -LiteralPath $statusLog -Encoding utf8 -Value "$(Get-Date -Format o) SUCCESS $name"
} catch {
    Add-Content -LiteralPath $statusLog -Encoding utf8 -Value "$(Get-Date -Format o) FAILED $($_.Exception.Message)"
    throw
} finally {
    Remove-Item Env:MYSQL_PASSWORD -ErrorAction SilentlyContinue
}
