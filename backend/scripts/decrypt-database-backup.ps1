param(
 [Parameter(Mandatory=$true)][string]$BackupFile,
 [Parameter(Mandatory=$true)][string]$Destination,
 [Security.SecureString]$Passphrase
)
$ErrorActionPreference='Stop'
$source=(Resolve-Path -LiteralPath $BackupFile).Path
if($source -notmatch '\.sql\.portable$' -or -not (Test-Path -LiteralPath ($source+'.sha256') -PathType Leaf)){throw 'An encrypted SQL backup and its SHA-256 file are required.'}
if(-not [IO.Path]::IsPathRooted($Destination)){throw 'Destination must be an absolute path.'}
$path=[IO.Path]::GetFullPath($Destination)
if($path -notmatch '\.sql$'){throw 'Destination must end in .sql.'}
if((Test-Path -LiteralPath $path) -or (Test-Path -LiteralPath ($path+'.sha256')) -or (Test-Path -LiteralPath ($path+'.incomplete'))){throw 'Destination exists; refusing to overwrite.'}
$expected=(Get-Content -Raw -LiteralPath ($source+'.sha256')).Trim()
if($expected -notmatch '^[0-9A-Fa-f]{64}$'){throw 'Invalid SHA-256 file.'}
$stream=[IO.File]::Open($source,[IO.FileMode]::Open,[IO.FileAccess]::Read,[IO.FileShare]::Read)
try {
 if($stream.Length -gt 48MB){throw 'Encrypted database backup exceeds size limit.'}
 $sha=[Security.Cryptography.SHA256]::Create()
 try{$actual=[Convert]::ToHexString($sha.ComputeHash($stream))}finally{$sha.Dispose()}
 if($actual -ne $expected){throw 'Encrypted backup hash mismatch.'}
 $stream.Position=0;$reader=[IO.StreamReader]::new($stream,[Text.Encoding]::UTF8,$true,4096,$true)
 try{$document=$reader.ReadToEnd() | ConvertFrom-Json -AsHashtable}finally{$reader.Dispose()}
} finally {$stream.Dispose()}
if($document.version -ne 1 -or $document.type -cne 'mysql-sql' -or $document.kdf -cne 'PBKDF2-SHA256' -or $document.iterations -ne 600000 -or $document.cipher -cne 'AES-256-GCM'){throw 'Unsupported encrypted backup format.'}
$salt=[Convert]::FromBase64String($document.salt);$nonce=[Convert]::FromBase64String($document.nonce)
$tag=[Convert]::FromBase64String($document.tag);$cipher=[Convert]::FromBase64String($document.data)
if($salt.Length -ne 16 -or $nonce.Length -ne 12 -or $tag.Length -ne 16 -or $cipher.Length -eq 0 -or $cipher.Length -gt 32MB){throw 'Invalid encrypted backup format.'}
if(-not $Passphrase){$Passphrase=Read-Host 'Enter the export passphrase' -AsSecureString}
if($Passphrase.Length -lt 16){throw 'Incorrect or invalid passphrase.'}
$passBytes=[Text.Encoding]::UTF8.GetBytes([Net.NetworkCredential]::new('',$Passphrase).Password)
$key=$null;$payload=$null
try {
 $key=[Security.Cryptography.Rfc2898DeriveBytes]::Pbkdf2($passBytes,$salt,600000,[Security.Cryptography.HashAlgorithmName]::SHA256,32)
 $payload=[byte[]]::new($cipher.Length);$aes=[Security.Cryptography.AesGcm]::new($key,16)
 try{$aes.Decrypt($nonce,$cipher,$tag,$payload)}catch{throw 'Passphrase is incorrect or backup was modified.'}finally{$aes.Dispose()}
 $pending=$path+'.incomplete'
 $out=[IO.File]::Open($pending,[IO.FileMode]::CreateNew,[IO.FileAccess]::Write,[IO.FileShare]::None)
 try{$out.Write($payload,0,$payload.Length);$out.Flush($true)}finally{$out.Dispose()}
 $hash=(Get-FileHash -LiteralPath $pending -Algorithm SHA256).Hash
 $out=[IO.File]::Open($path+'.sha256',[IO.FileMode]::CreateNew,[IO.FileAccess]::Write,[IO.FileShare]::None)
 try{$bytes=[Text.Encoding]::ASCII.GetBytes($hash+"`n");$out.Write($bytes,0,$bytes.Length);$out.Flush($true)}finally{$out.Dispose()}
 [IO.File]::Move($pending,$path)
 Write-Output 'Database backup decrypted. The resulting SQL contains unencrypted business data.'
} finally {
 [Array]::Clear($passBytes,0,$passBytes.Length)
 if($payload){[Array]::Clear($payload,0,$payload.Length)}
 if($key){[Array]::Clear($key,0,$key.Length)}
}
