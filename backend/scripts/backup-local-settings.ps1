param(
 [Parameter(Mandatory=$true)][string]$Destination,
 [string]$DataDirectory=(Join-Path $PSScriptRoot '..\data')
)
$ErrorActionPreference='Stop'
if(-not [IO.Path]::IsPathRooted($Destination)){throw 'Destination must be an absolute path.'}
$path=[IO.Path]::GetFullPath($Destination)
if((Test-Path -LiteralPath $path) -or (Test-Path -LiteralPath ($path+'.sha256'))){throw 'Destination exists; refusing to overwrite.'}
$directory=(Resolve-Path -LiteralPath $DataDirectory).Path
$files=@{}
foreach($name in @('jwt.key','mysql-password.secure','deepseek.properties')){
 $file=Join-Path $directory $name
 if(Test-Path -LiteralPath $file -PathType Leaf){
  $bytes=[IO.File]::ReadAllBytes($file)
  if($bytes.Length -gt 1048576){throw "Settings file exceeds 1 MiB: $name"}
  $files[$name]=[Convert]::ToBase64String($bytes)
 }
}
if(-not $files.ContainsKey('jwt.key') -or -not $files.ContainsKey('mysql-password.secure')){throw 'Required local key or MySQL credential is missing.'}
$payload=[Text.Encoding]::UTF8.GetBytes((ConvertTo-Json -Compress -Depth 3 @{version=1;files=$files}))
$encrypted=[Security.Cryptography.ProtectedData]::Protect($payload,$null,[Security.Cryptography.DataProtectionScope]::CurrentUser)
$roundTrip=[Security.Cryptography.ProtectedData]::Unprotect($encrypted,$null,[Security.Cryptography.DataProtectionScope]::CurrentUser)
if(-not [Security.Cryptography.CryptographicOperations]::FixedTimeEquals($payload,$roundTrip)){throw 'Encryption verification failed.'}
$stream=[IO.File]::Open($path,[IO.FileMode]::CreateNew,[IO.FileAccess]::Write,[IO.FileShare]::None)
try{$stream.Write($encrypted,0,$encrypted.Length);$stream.Flush($true)}finally{$stream.Dispose()}
$hash=(Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash
$stream=[IO.File]::Open($path+'.sha256',[IO.FileMode]::CreateNew,[IO.FileAccess]::Write,[IO.FileShare]::None)
try{$bytes=[Text.Encoding]::ASCII.GetBytes($hash+"`n");$stream.Write($bytes,0,$bytes.Length);$stream.Flush($true)}finally{$stream.Dispose()}
Write-Output 'Encrypted local settings backup created and verified for the current Windows user.'
