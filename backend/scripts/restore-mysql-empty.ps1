param(
    [Parameter(Mandatory=$true)][string]$Database,
    [Parameter(Mandatory=$true)][string]$BackupFile,
    [Parameter(Mandatory=$true)][string]$Confirm,
    [string]$HostName = '127.0.0.1',
    [int]$Port = 3306,
    [string]$MySqlBin = 'C:\Program Files\MySQL\MySQL Server 8.0\bin'
)
$ErrorActionPreference = 'Stop'
if ($Confirm -cne 'RESTORE_TO_EMPTY_DATABASE') { throw 'Explicit confirmation RESTORE_TO_EMPTY_DATABASE is required.' }
if ($Database -notmatch '^[A-Za-z0-9_]+$' -or $Database -in @('bizopp_benefit','mysql','sys','performance_schema','information_schema')) { throw 'Specify a separate empty database; the active and system databases are forbidden.' }
if (-not $env:MYSQL_USER -or -not $env:MYSQL_PASSWORD) { throw 'Set MYSQL_USER and MYSQL_PASSWORD in the environment.' }
$path = (Resolve-Path -LiteralPath $BackupFile).Path
if ($path -notmatch '\.sql$' -or -not (Test-Path -LiteralPath ($path + '.sha256') -PathType Leaf)) { throw 'A completed SQL backup and its .sha256 file are required.' }
$expected = (Get-Content -Raw -LiteralPath ($path + '.sha256')).Trim()
if ($expected -notmatch '^[0-9A-Fa-f]{64}$') { throw 'Invalid SHA-256 file.' }
$file = [IO.File]::Open($path,[IO.FileMode]::Open,[IO.FileAccess]::Read,[IO.FileShare]::Read)
$oldPassword = $env:MYSQL_PWD
try {
    $sha = [Security.Cryptography.SHA256]::Create()
    try { $actual = [Convert]::ToHexString($sha.ComputeHash($file)) } finally { $sha.Dispose() }
    if ($actual -ne $expected) { throw 'Backup hash does not match; restore canceled.' }
    $file.Position=0
    $reader = [IO.StreamReader]::new($file,[Text.Encoding]::UTF8,$true,4096,$true)
    try {
        $first = $reader.ReadLine()
        if ($first -notmatch '^-- MySQL dump ') { throw 'Expected a trusted mysqldump backup.' }
        while (($line=$reader.ReadLine()) -ne $null) {
            if ($line -match '(?i)^\s*(USE\s|(?:CREATE|ALTER|DROP)\s+(?:DATABASE|SCHEMA)\b|SOURCE\s|\\\.)') { throw 'Backup contains database switching or database-level commands.' }
        }
    } finally { $reader.Dispose() }
    $env:MYSQL_PWD=$env:MYSQL_PASSWORD
    $mysql=Join-Path $MySqlBin 'mysql.exe'
    $common=@('--no-defaults','--protocol=TCP',"--host=$HostName","--port=$Port","--user=$env:MYSQL_USER",'--default-character-set=utf8mb4',"--database=$Database")
    $count=& $mysql @common -N -B -e 'SELECT (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE()) + (SELECT COUNT(*) FROM information_schema.routines WHERE routine_schema=DATABASE()) + (SELECT COUNT(*) FROM information_schema.events WHERE event_schema=DATABASE())'
    if ($LASTEXITCODE -ne 0 -or $count -ne '0') { throw 'Target must exist, be completely empty, and be accessible.' }
    $start=[Diagnostics.ProcessStartInfo]::new()
    $start.FileName=$mysql; $start.UseShellExecute=$false; $start.RedirectStandardInput=$true; $start.RedirectStandardError=$true
    foreach($arg in $common){[void]$start.ArgumentList.Add($arg)}
    $process=[Diagnostics.Process]::Start($start)
    try {
        $errors=$process.StandardError.ReadToEndAsync()
        $file.Position=0
        try { $file.CopyTo($process.StandardInput.BaseStream) } finally { $process.StandardInput.Close() }
        $process.WaitForExit(); $null=$errors.GetAwaiter().GetResult()
        if($process.ExitCode -ne 0){throw 'Restore failed. The target may be partially populated; inspect it before retrying.'}
    } finally { $process.Dispose() }
    Write-Output "Restored into isolated database $Database. Verify table contents and business functions before use."
} finally {
    $file.Dispose()
    if($null -eq $oldPassword){Remove-Item Env:MYSQL_PWD -ErrorAction SilentlyContinue}else{$env:MYSQL_PWD=$oldPassword}
}
