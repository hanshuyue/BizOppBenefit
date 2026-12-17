$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
$env:APP_JWT_SECRET = Get-Content -Raw -LiteralPath 'data\jwt.key'
$secure = Get-Content -Raw -LiteralPath 'data\mysql-password.secure' | ConvertTo-SecureString
$env:MYSQL_PASSWORD = [System.Net.NetworkCredential]::new('', $secure).Password
$env:MYSQL_USER = 'bizopp_local'
$env:MYSQL_JDBC_URL = 'jdbc:mysql://127.0.0.1:3306/bizopp_benefit?characterEncoding=UTF-8&connectionTimeZone=LOCAL'
& mvn.cmd -o '-Dmaven.repo.local=../.maven-cache' spring-boot:run '-Dspring-boot.run.arguments=--server.port=8081 --spring.profiles.active=mysql'
exit $LASTEXITCODE
