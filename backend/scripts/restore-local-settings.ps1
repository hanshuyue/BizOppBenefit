param(
 [Parameter(Mandatory=$true)][string]$BackupFile,
 [Parameter(Mandatory=$true)][string]$DestinationDirectory
)
$ErrorActionPreference='Stop'
$path=(Resolve-Path -LiteralPath $BackupFile).Path
if(-not (Test-Path -LiteralPath ($path+'.sha256') -PathType Leaf)){throw 'SHA-256 file missing.'}
$expected=(Get-Content -Raw -LiteralPath ($path+'.sha256')).Trim()
if($expected -notmatch '^[0-9A-Fa-f]{64}$'){throw 'Invalid settings backup hash.'}
$directory=(Resolve-Path -LiteralPath $DestinationDirectory).Path
if(-not (Test-Path -LiteralPath $directory -PathType Container)){throw 'Destination must be an existing directory.'}
$stream=[IO.File]::Open($path,[IO.FileMode]::Open,[IO.FileAccess]::Read,[IO.FileShare]::Read)
try {
 if($stream.Length -gt 4MB){throw 'Settings backup exceeds size limit.'}
 $sha=[Security.Cryptography.SHA256]::Create()
 try{$actual=[Convert]::ToHexString($sha.ComputeHash($stream))}finally{$sha.Dispose()}
 if($actual -ne $expected){throw 'Settings backup hash mismatch.'}
 $stream.Position=0
 $buffer=[IO.MemoryStream]::new()
 try{$stream.CopyTo($buffer);$encrypted=$buffer.ToArray()}finally{$buffer.Dispose()}
} finally {$stream.Dispose()}
$payload=[Security.Cryptography.ProtectedData]::Unprotect($encrypted,$null,[Security.Cryptography.DataProtectionScope]::CurrentUser)
$object=[Text.Encoding]::UTF8.GetString($payload) | ConvertFrom-Json -AsHashtable
if($object.version -ne 1 -or -not ($object.files -is [System.Collections.IDictionary])){throw 'Invalid settings backup format.'}
$allowed=@('jwt.key','mysql-password.secure','deepseek.properties')
foreach($name in $object.files.Keys){if($name -cnotin $allowed){throw 'Unexpected file in settings backup.'}}
if(-not $object.files.ContainsKey('jwt.key') -or -not $object.files.ContainsKey('mysql-password.secure')){throw 'Required settings are missing.'}
foreach($name in $object.files.Keys){if(Test-Path -LiteralPath (Join-Path $directory $name)){throw 'Destination contains a settings file; refusing to overwrite.'}}
$decoded=@{}
foreach($name in $object.files.Keys){$bytes=[Convert]::FromBase64String($object.files[$name]);if($bytes.Length -gt 1048576){throw 'Settings file exceeds 1 MiB.'};$decoded[$name]=$bytes}
foreach($name in $decoded.Keys){
 $bytes=$decoded[$name]
 $file=[IO.File]::Open((Join-Path $directory $name),[IO.FileMode]::CreateNew,[IO.FileAccess]::Write,[IO.FileShare]::None)
 try{$file.Write($bytes,0,$bytes.Length);$file.Flush($true)}finally{$file.Dispose()}
}
Write-Output 'Settings restored to the specified directory; validate before use.'
