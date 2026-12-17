param(
 [Parameter(Mandatory=$true)][string]$BackupFile,
 [Parameter(Mandatory=$true)][string]$DestinationDirectory,
 [Security.SecureString]$Passphrase
)
$ErrorActionPreference='Stop'
$path=(Resolve-Path -LiteralPath $BackupFile).Path
$directory=(Resolve-Path -LiteralPath $DestinationDirectory).Path
if(-not (Test-Path -LiteralPath $directory -PathType Container)){throw 'Destination must be an existing directory.'}
if(-not (Test-Path -LiteralPath ($path+'.sha256') -PathType Leaf)){throw 'SHA-256 file missing.'}
$expected=(Get-Content -Raw -LiteralPath ($path+'.sha256')).Trim()
if($expected -notmatch '^[0-9A-Fa-f]{64}$'){throw 'Invalid backup hash.'}
$stream=[IO.File]::Open($path,[IO.FileMode]::Open,[IO.FileAccess]::Read,[IO.FileShare]::Read)
try {
 if($stream.Length -gt 4MB){throw 'Backup exceeds size limit.'}
 $sha=[Security.Cryptography.SHA256]::Create()
 try{$actual=[Convert]::ToHexString($sha.ComputeHash($stream))}finally{$sha.Dispose()}
 if($actual -ne $expected){throw 'Backup hash mismatch.'}
 $stream.Position=0;$reader=[IO.StreamReader]::new($stream,[Text.Encoding]::UTF8,$true,4096,$true)
 try{$document=$reader.ReadToEnd() | ConvertFrom-Json -AsHashtable}finally{$reader.Dispose()}
} finally {$stream.Dispose()}
if($document.version -ne 1 -or $document.kdf -cne 'PBKDF2-SHA256' -or $document.iterations -ne 600000 -or $document.cipher -cne 'AES-256-GCM'){throw 'Unsupported backup format.'}
$salt=[Convert]::FromBase64String($document.salt);$nonce=[Convert]::FromBase64String($document.nonce)
$tag=[Convert]::FromBase64String($document.tag);$cipher=[Convert]::FromBase64String($document.data)
if($salt.Length -ne 16 -or $nonce.Length -ne 12 -or $tag.Length -ne 16){throw 'Invalid backup format.'}
if(-not $Passphrase){$Passphrase=Read-Host 'Enter the export passphrase' -AsSecureString}
if($Passphrase.Length -lt 16){throw 'Incorrect or invalid passphrase.'}
$passBytes=[Text.Encoding]::UTF8.GetBytes([Net.NetworkCredential]::new('',$Passphrase).Password)
$key=$null;$payload=$null
try {
 $key=[Security.Cryptography.Rfc2898DeriveBytes]::Pbkdf2($passBytes,$salt,600000,[Security.Cryptography.HashAlgorithmName]::SHA256,32)
 $payload=[byte[]]::new($cipher.Length);$aes=[Security.Cryptography.AesGcm]::new($key,16)
 try{$aes.Decrypt($nonce,$cipher,$tag,$payload)}catch{throw 'Passphrase is incorrect or backup was modified.'}finally{$aes.Dispose()}
 $object=[Text.Encoding]::UTF8.GetString($payload) | ConvertFrom-Json -AsHashtable
 if($object.version -ne 1 -or -not ($object.files -is [System.Collections.IDictionary]) -or -not $object.files.ContainsKey('jwt.key') -or [string]::IsNullOrWhiteSpace($object.mysqlPassword)){throw 'Invalid decrypted settings.'}
 $decoded=@{}
 foreach($name in $object.files.Keys){
  if($name -cnotin @('jwt.key','deepseek.properties')){throw 'Unexpected settings file.'}
  $value=[Convert]::FromBase64String($object.files[$name]);if($value.Length -gt 1048576){throw 'Settings file exceeds 1 MiB.'};$decoded[$name]=$value
 }
 $secure=ConvertTo-SecureString $object.mysqlPassword -AsPlainText -Force
 $decoded['mysql-password.secure']=[Text.Encoding]::UTF8.GetBytes((ConvertFrom-SecureString $secure))
 foreach($name in $decoded.Keys){if(Test-Path -LiteralPath (Join-Path $directory $name)){throw 'Destination contains a settings file; refusing to overwrite.'}}
 foreach($name in $decoded.Keys){
  $file=[IO.File]::Open((Join-Path $directory $name),[IO.FileMode]::CreateNew,[IO.FileAccess]::Write,[IO.FileShare]::None)
  try{$bytes=$decoded[$name];$file.Write($bytes,0,$bytes.Length);$file.Flush($true)}finally{$file.Dispose()}
 }
 Write-Output 'Portable settings restored to the specified directory; validate before use.'
} finally {
 [Array]::Clear($passBytes,0,$passBytes.Length)
 if($payload){[Array]::Clear($payload,0,$payload.Length)}
 if($key){[Array]::Clear($key,0,$key.Length)}
}
