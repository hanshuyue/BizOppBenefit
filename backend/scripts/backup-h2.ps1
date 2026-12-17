param(
    [Parameter(Mandatory=$true)][string]$Destination,
    [string]$Source = (Join-Path $PSScriptRoot '..\data\opportunity.mv.db')
)
$ErrorActionPreference = 'Stop'
$sourcePath = (Resolve-Path -LiteralPath $Source).Path
$destinationPath = [IO.Path]::GetFullPath($Destination)
if (-not [IO.Path]::IsPathRooted($Destination)) { throw 'Destination must be an absolute path.' }
if ($sourcePath -eq $destinationPath) { throw 'Source and destination must differ.' }
if (-not (Test-Path -LiteralPath (Split-Path -Parent $destinationPath) -PathType Container)) { throw 'Destination parent directory does not exist.' }
$sourceStream = $null
$targetStream = $null
try {
    # Exclusive access fails when the database file is held by the running service.
    $sourceStream = [IO.File]::Open($sourcePath,[IO.FileMode]::Open,[IO.FileAccess]::Read,[IO.FileShare]::None)
    $targetStream = [IO.File]::Open($destinationPath,[IO.FileMode]::CreateNew,[IO.FileAccess]::Write,[IO.FileShare]::None)
    $sourceStream.CopyTo($targetStream)
    $targetStream.Flush($true)
    $targetStream.Dispose(); $targetStream = $null
    $sourceStream.Position = 0
    $sha = [Security.Cryptography.SHA256]::Create()
    try { $sourceHash = [BitConverter]::ToString($sha.ComputeHash($sourceStream)).Replace('-', '') } finally { $sha.Dispose() }
    $targetHash = (Get-FileHash -LiteralPath $destinationPath -Algorithm SHA256).Hash
    if ($sourceHash -ne $targetHash) { throw 'Backup verification failed; do not use this copy.' }
} finally {
    if ($targetStream) { $targetStream.Dispose() }
    if ($sourceStream) { $sourceStream.Dispose() }
}
Write-Output "Backup verified: $destinationPath"
