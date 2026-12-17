param([Parameter(Mandatory=$true)][string]$BackupFile)
$ErrorActionPreference = 'Stop'
$path = (Resolve-Path -LiteralPath $BackupFile).Path
if (-not (Test-Path -LiteralPath $path -PathType Leaf) -or $path -notmatch '\.sql$') { throw 'Specify a completed .sql backup file.' }
$manifest = $path + '.sha256'
if (-not (Test-Path -LiteralPath $manifest -PathType Leaf)) { throw 'Backup SHA-256 file is missing.' }
$expected = (Get-Content -Raw -LiteralPath $manifest).Trim()
if ($expected -notmatch '^[0-9A-Fa-f]{64}$') { throw 'Invalid SHA-256 file.' }
$actual = (Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash
if ($actual -ne $expected) { throw 'Backup hash does not match; do not restore this file.' }
Write-Output 'Backup SHA-256 verified. Restore to a separate empty database to verify recoverability.'
