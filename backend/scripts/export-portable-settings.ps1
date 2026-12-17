param(
 [Parameter(Mandatory=$true)][string]$Destination,
 [string]$DataDirectory=(Join-Path $PSScriptRoot '..\data'),
 [Security.SecureString]$Passphrase
)
$ErrorActionPreference='Stop'
if(-not [IO.Path]::IsPathRooted($Destination)){throw 'Destination must be an absolute path.'}
$path=[IO.Path]::GetFullPath($Destination)
if((Test-Path -LiteralPath $path) -or (Test-Path -LiteralPath ($path+'.sha256'))){throw 'Destination exists; refusing to overwrite.'}
if(-not $Passphrase){$Passphrase=Read-Host 'Enter an export passphrase (at least 16 characters)' -AsSecureString}
if($Passphrase.Length -lt 16){throw 'Passphrase must be at least 16 characters.'}
$directory=(Resolve-Path -LiteralPath $DataDirectory).Path
$files=@{}
foreach($name in @('jwt.key','deepseek.properties')){
 $file=Join-Path $directory $name
 if(Test-Path -LiteralPath $file -PathType Leaf){$bytes=[IO.File]::ReadAllBytes($file);if($bytes.Length -gt 1048576){throw 'Settings file exceeds 1 MiB.'};$files[$name]=[Convert]::ToBase64String($bytes)}
}
if(-not $files.ContainsKey('jwt.key')){throw 'JWT key is missing.'}
$credentialPath=Join-Path $directory 'mysql-password.secure'
if(-not (Test-Path -LiteralPath $credentialPath -PathType Leaf)){throw 'MySQL credential is missing.'}
$credential=Get-Content -Raw -LiteralPath $credentialPath | ConvertTo-SecureString
$mysqlPassword=[Net.NetworkCredential]::new('',$credential).Password
if([string]::IsNullOrWhiteSpace($mysqlPassword)){throw 'MySQL credential is empty.'}
$payload=[Text.Encoding]::UTF8.GetBytes((ConvertTo-Json -Compress -Depth 4 @{version=1;files=$files;mysqlPassword=$mysqlPassword}))
$salt=[Security.Cryptography.RandomNumberGenerator]::GetBytes(16)
$nonce=[Security.Cryptography.RandomNumberGenerator]::GetBytes(12)
$passBytes=[Text.Encoding]::UTF8.GetBytes([Net.NetworkCredential]::new('',$Passphrase).Password)
$key=$null
try {
 $key=[Security.Cryptography.Rfc2898DeriveBytes]::Pbkdf2($passBytes,$salt,600000,[Security.Cryptography.HashAlgorithmName]::SHA256,32)
 $cipher=[byte[]]::new($payload.Length);$tag=[byte[]]::new(16)
 $aes=[Security.Cryptography.AesGcm]::new($key,16)
 try{$aes.Encrypt($nonce,$payload,$cipher,$tag)}finally{$aes.Dispose()}
 $document=@{version=1;kdf='PBKDF2-SHA256';iterations=600000;cipher='AES-256-GCM';salt=[Convert]::ToBase64String($salt);nonce=[Convert]::ToBase64String($nonce);tag=[Convert]::ToBase64String($tag);data=[Convert]::ToBase64String($cipher)} | ConvertTo-Json -Compress
 $out=[IO.File]::Open($path,[IO.FileMode]::CreateNew,[IO.FileAccess]::Write,[IO.FileShare]::None)
 try{$bytes=[Text.Encoding]::UTF8.GetBytes($document);$out.Write($bytes,0,$bytes.Length);$out.Flush($true)}finally{$out.Dispose()}
 $hash=(Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash
 $out=[IO.File]::Open($path+'.sha256',[IO.FileMode]::CreateNew,[IO.FileAccess]::Write,[IO.FileShare]::None)
 try{$bytes=[Text.Encoding]::ASCII.GetBytes($hash+"`n");$out.Write($bytes,0,$bytes.Length);$out.Flush($true)}finally{$out.Dispose()}
 Write-Output 'Portable encrypted settings backup created. Store the passphrase separately.'
} finally {
 [Array]::Clear($passBytes,0,$passBytes.Length)
 [Array]::Clear($payload,0,$payload.Length)
 if($key){[Array]::Clear($key,0,$key.Length)}
}
