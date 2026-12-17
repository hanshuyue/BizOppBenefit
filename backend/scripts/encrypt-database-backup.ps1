param(
 [Parameter(Mandatory=$true)][string]$BackupFile,
 [Parameter(Mandatory=$true)][string]$Destination,
 [Security.SecureString]$Passphrase
)
$ErrorActionPreference='Stop'
$source=(Resolve-Path -LiteralPath $BackupFile).Path
if($source -notmatch '\.sql$' -or -not (Test-Path -LiteralPath ($source+'.sha256') -PathType Leaf)){throw 'A completed SQL backup and its SHA-256 file are required.'}
if(-not [IO.Path]::IsPathRooted($Destination)){throw 'Destination must be an absolute path.'}
$path=[IO.Path]::GetFullPath($Destination)
if($path -notmatch '\.sql\.portable$'){throw 'Destination must end in .sql.portable.'}
if((Test-Path -LiteralPath $path) -or (Test-Path -LiteralPath ($path+'.sha256'))){throw 'Destination exists; refusing to overwrite.'}
$expected=(Get-Content -Raw -LiteralPath ($source+'.sha256')).Trim()
if($expected -notmatch '^[0-9A-Fa-f]{64}$'){throw 'Invalid SHA-256 file.'}
if(-not $Passphrase){$Passphrase=Read-Host 'Enter an export passphrase (at least 16 characters)' -AsSecureString}
if($Passphrase.Length -lt 16){throw 'Passphrase must be at least 16 characters.'}
$stream=[IO.File]::Open($source,[IO.FileMode]::Open,[IO.FileAccess]::Read,[IO.FileShare]::Read)
try {
 if($stream.Length -eq 0 -or $stream.Length -gt 32MB){throw 'Database backup must be nonempty and no larger than 32 MiB.'}
 $sha=[Security.Cryptography.SHA256]::Create()
 try{$actual=[Convert]::ToHexString($sha.ComputeHash($stream))}finally{$sha.Dispose()}
 if($actual -ne $expected){throw 'Source backup hash mismatch.'}
 $stream.Position=0;$buffer=[IO.MemoryStream]::new()
 try{$stream.CopyTo($buffer);$payload=$buffer.ToArray()}finally{$buffer.Dispose()}
} finally {$stream.Dispose()}
$salt=[Security.Cryptography.RandomNumberGenerator]::GetBytes(16);$nonce=[Security.Cryptography.RandomNumberGenerator]::GetBytes(12)
$passBytes=[Text.Encoding]::UTF8.GetBytes([Net.NetworkCredential]::new('',$Passphrase).Password)
$key=$null
try {
 $key=[Security.Cryptography.Rfc2898DeriveBytes]::Pbkdf2($passBytes,$salt,600000,[Security.Cryptography.HashAlgorithmName]::SHA256,32)
 $cipher=[byte[]]::new($payload.Length);$tag=[byte[]]::new(16);$aes=[Security.Cryptography.AesGcm]::new($key,16)
 try{$aes.Encrypt($nonce,$payload,$cipher,$tag)}finally{$aes.Dispose()}
 $document=@{version=1;type='mysql-sql';kdf='PBKDF2-SHA256';iterations=600000;cipher='AES-256-GCM';salt=[Convert]::ToBase64String($salt);nonce=[Convert]::ToBase64String($nonce);tag=[Convert]::ToBase64String($tag);data=[Convert]::ToBase64String($cipher)} | ConvertTo-Json -Compress
 $out=[IO.File]::Open($path,[IO.FileMode]::CreateNew,[IO.FileAccess]::Write,[IO.FileShare]::None)
 try{$bytes=[Text.Encoding]::UTF8.GetBytes($document);$out.Write($bytes,0,$bytes.Length);$out.Flush($true)}finally{$out.Dispose()}
 $hash=(Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash
 $out=[IO.File]::Open($path+'.sha256',[IO.FileMode]::CreateNew,[IO.FileAccess]::Write,[IO.FileShare]::None)
 try{$bytes=[Text.Encoding]::ASCII.GetBytes($hash+"`n");$out.Write($bytes,0,$bytes.Length);$out.Flush($true)}finally{$out.Dispose()}
 Write-Output 'Encrypted database backup created. Store the passphrase separately.'
} finally {
 [Array]::Clear($passBytes,0,$passBytes.Length);[Array]::Clear($payload,0,$payload.Length)
 if($key){[Array]::Clear($key,0,$key.Length)}
}
