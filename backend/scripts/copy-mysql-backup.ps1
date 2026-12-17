param(
    [Parameter(Mandatory=$true)][string]$BackupFile,
    [Parameter(Mandatory=$true)][string]$DestinationDirectory
)
$ErrorActionPreference='Stop'
$source=(Resolve-Path -LiteralPath $BackupFile).Path
if(($source -notmatch '\.sql$' -and $source -notmatch '\.sql\.portable$' -and $source -notmatch '\.settings\.dpapi$' -and $source -notmatch '\.settings\.portable$') -or -not (Test-Path -LiteralPath ($source+'.sha256') -PathType Leaf)){throw 'A completed database or encrypted settings backup and its SHA-256 file are required.'}
$expected=(Get-Content -Raw -LiteralPath ($source+'.sha256')).Trim()
if($expected -notmatch '^[0-9A-Fa-f]{64}$'){throw 'Invalid SHA-256 file.'}
$directory=(Resolve-Path -LiteralPath $DestinationDirectory).Path
if(-not (Test-Path -LiteralPath $directory -PathType Container)){throw 'Destination must be an existing directory.'}
$destination=Join-Path $directory ([IO.Path]::GetFileName($source))
if([string]::Equals($source,$destination,[StringComparison]::OrdinalIgnoreCase)){throw 'Source and destination must differ.'}
$pending=$destination+'.incomplete'; $manifest=$destination+'.sha256'
if((Test-Path -LiteralPath $destination) -or (Test-Path -LiteralPath $manifest)){throw 'Destination already exists; refusing to overwrite.'}
$inputFile=$null; $outputFile=$null
try {
 $inputFile=[IO.File]::Open($source,[IO.FileMode]::Open,[IO.FileAccess]::Read,[IO.FileShare]::Read)
 $sha=[Security.Cryptography.SHA256]::Create()
 try{$actual=[Convert]::ToHexString($sha.ComputeHash($inputFile))}finally{$sha.Dispose()}
 if($actual -ne $expected){throw 'Source hash mismatch; copy canceled.'}
 $inputFile.Position=0
 $outputFile=[IO.File]::Open($pending,[IO.FileMode]::CreateNew,[IO.FileAccess]::Write,[IO.FileShare]::None)
 $inputFile.CopyTo($outputFile); $outputFile.Flush($true); $outputFile.Dispose(); $outputFile=$null
 if((Get-FileHash -LiteralPath $pending -Algorithm SHA256).Hash -ne $expected){throw 'Copied file hash mismatch; do not use the incomplete copy.'}
 $manifestStream=[IO.File]::Open($manifest,[IO.FileMode]::CreateNew,[IO.FileAccess]::Write,[IO.FileShare]::None)
 try{$bytes=[Text.Encoding]::ASCII.GetBytes($expected+"`n");$manifestStream.Write($bytes,0,$bytes.Length);$manifestStream.Flush($true)}finally{$manifestStream.Dispose()}
 [IO.File]::Move($pending,$destination)
 Write-Output "Verified backup copy created: $destination. Database and encrypted settings backups must be copied separately."
} finally {
 if($outputFile){$outputFile.Dispose()}
 if($inputFile){$inputFile.Dispose()}
}
