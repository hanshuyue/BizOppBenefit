$env:VITE_API_TARGET = 'http://127.0.0.1:8081'
$taskAddress = (Get-NetIPAddress -AddressFamily IPv4 -ErrorAction SilentlyContinue | Where-Object { $_.IPAddress -like '192.168.*' -and $_.AddressState -eq 'Preferred' } | Select-Object -First 1 -ExpandProperty IPAddress)
if ($taskAddress) { $env:VITE_MOBILE_URL = "http://${taskAddress}:5174/mobile" }
& node.exe .\node_modules\vite\bin\vite.js --host 0.0.0.0 --port 5174 --strictPort
