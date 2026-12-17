param(
    [Parameter(Mandatory=$true)][string]$Database,
    [Parameter(Mandatory=$true)][string]$Destination,
    [string]$HostName = '127.0.0.1',
    [int]$Port = 3306,
    [string]$MySqlBin = 'C:\Program Files\MySQL\MySQL Server 8.0\bin'
)
$ErrorActionPreference = 'Stop'
if ($Database -notmatch '^[A-Za-z0-9_]+$') { throw 'Invalid database name.' }
if (-not $env:MYSQL_USER -or -not $env:MYSQL_PASSWORD) { throw 'Set MYSQL_USER and MYSQL_PASSWORD in the environment.' }
if (-not [IO.Path]::IsPathRooted($Destination)) { throw 'Destination must be an absolute path.' }
$path = [IO.Path]::GetFullPath($Destination)
if (Test-Path -LiteralPath $path) { throw 'Destination already exists.' }
if (-not (Test-Path -LiteralPath (Split-Path -Parent $path) -PathType Container)) { throw 'Destination parent directory does not exist.' }
$dump = Join-Path $MySqlBin 'mysqldump.exe'
$oldPassword = $env:MYSQL_PWD
try {
    # Reserve a unique name before letting mysqldump write to it.
    $reserved = [IO.File]::Open($path, [IO.FileMode]::CreateNew, [IO.FileAccess]::Write, [IO.FileShare]::None)
    $env:MYSQL_PWD = $env:MYSQL_PASSWORD
    $start = [Diagnostics.ProcessStartInfo]::new()
    $start.FileName = $dump
    $start.UseShellExecute = $false
    $start.RedirectStandardOutput = $true
    $start.RedirectStandardError = $true
    foreach ($arg in @('--no-defaults','--protocol=TCP',"--host=$HostName","--port=$Port","--user=$env:MYSQL_USER",'--single-transaction','--no-tablespaces','--hex-blob','--routines','--triggers','--set-gtid-purged=OFF',$Database)) { [void]$start.ArgumentList.Add($arg) }
    try {
        $process = [Diagnostics.Process]::Start($start)
        $errors = $process.StandardError.ReadToEndAsync()
        $process.StandardOutput.BaseStream.CopyTo($reserved)
        $process.WaitForExit()
        $errorText = $errors.GetAwaiter().GetResult()
        if ($process.ExitCode -ne 0) { throw "mysqldump failed (exit $($process.ExitCode)): $errorText. Do not use the incomplete file." }
        $reserved.Flush($true)
    } finally {
        $reserved.Dispose()
        if ($process) { $process.Dispose() }
    }
    if ((Get-Item -LiteralPath $path).Length -eq 0) { throw 'Backup is empty; do not use it.' }
    $hash = (Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash
    Write-Output "Backup created: $path"
    Write-Output "SHA256: $hash"
    Write-Output 'Verify by restoring into a separate empty database; keep this file and its hash securely.'
} finally {
    if ($null -eq $oldPassword) { Remove-Item Env:MYSQL_PWD -ErrorAction SilentlyContinue } else { $env:MYSQL_PWD = $oldPassword }
}
