#!/usr/bin/env bash
set -Eeuo pipefail
: "${NGINX_BIN:?Set NGINX_BIN to a trusted nginx binary}"
root=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)
test_dir=$(mktemp -d "${TMPDIR:-/tmp}/bizopp-nginx-test.XXXXXXXX")
mkdir -p "$test_dir/html" "$test_dir/client" "$test_dir/proxy" "$test_dir/fastcgi" "$test_dir/uwsgi" "$test_dir/scgi"
read -r http_port https_port upstream_port < <(python3 - <<'PY'
import socket
sockets=[]
for _ in range(3):
 s=socket.socket(); s.bind(('127.0.0.1',0)); sockets.append(s)
print(*(s.getsockname()[1] for s in sockets))
for s in sockets: s.close()
PY
)
openssl req -x509 -newkey rsa:2048 -keyout "$test_dir/key.pem" -out "$test_dir/cert.pem" -sha256 -days 1 -nodes -subj '/CN=localhost' -addext 'subjectAltName=DNS:localhost' >/dev/null 2>&1
printf 'synthetic frontend\n' > "$test_dir/html/index.html"
cat > "$test_dir/upstream.py" <<'PY'
from http.server import BaseHTTPRequestHandler, HTTPServer
import sys
class Handler(BaseHTTPRequestHandler):
 def do_GET(self): self.reply()
 def do_POST(self): self.reply()
 def reply(self):
  self.send_response(200); self.end_headers(); self.wfile.write(self.path.encode())
 def log_message(self,*args): pass
HTTPServer(('127.0.0.1',int(sys.argv[1])),Handler).serve_forever()
PY
sed -e "s|listen 80;|listen 127.0.0.1:$http_port;|" \
    -e "s|listen 443 ssl;|listen 127.0.0.1:$https_port ssl;|" \
    -e 's|example.invalid|localhost|g' \
    -e "s|/etc/ssl/bizopp/fullchain.pem|$test_dir/cert.pem|" \
    -e "s|/etc/ssl/bizopp/privkey.pem|$test_dir/key.pem|" \
    -e "s|/var/www/bizopp|$test_dir/html|" \
    -e "s|127.0.0.1:8081|127.0.0.1:$upstream_port|g" \
    "$root/nginx-public.conf.example" > "$test_dir/site.conf"
cat > "$test_dir/nginx.conf" <<EOF
daemon off;
pid $test_dir/nginx.pid;
error_log $test_dir/error.log;
events { worker_connections 64; }
http {
 access_log off;
 client_body_temp_path $test_dir/client;
 proxy_temp_path $test_dir/proxy;
 fastcgi_temp_path $test_dir/fastcgi;
 uwsgi_temp_path $test_dir/uwsgi;
 scgi_temp_path $test_dir/scgi;
 include $test_dir/site.conf;
}
EOF
"$NGINX_BIN" -t -p "$test_dir/" -c "$test_dir/nginx.conf"
python3 "$test_dir/upstream.py" "$upstream_port" & upstream_pid=$!
"$NGINX_BIN" -p "$test_dir/" -c "$test_dir/nginx.conf" & nginx_pid=$!
cleanup(){ kill "$nginx_pid" "$upstream_pid" 2>/dev/null || true; wait "$nginx_pid" "$upstream_pid" 2>/dev/null || true; }
trap cleanup EXIT
url="https://localhost:$https_port"
for _ in {1..50}; do
 if curl --noproxy '*' --silent --fail "http://127.0.0.1:$upstream_port/" >/dev/null 2>&1; then break; fi
 sleep 0.1
done
for _ in {1..50}; do
 if curl --noproxy '*' --silent --fail --cacert "$test_dir/cert.pem" "$url/" >/dev/null 2>&1; then break; fi
 sleep 0.1
done
[[ $(curl --noproxy '*' --silent --fail --cacert "$test_dir/cert.pem" "$url/") = 'synthetic frontend' ]]
[[ $(curl --noproxy '*' --silent --fail --cacert "$test_dir/cert.pem" "$url/api/test") = '/api/test' ]]
[[ $(curl --noproxy '*' --silent --output /dev/null --write-out '%{http_code}' --cacert "$test_dir/cert.pem" "$url/internal/health") = 404 ]]
[[ $(curl --noproxy '*' --silent --output /dev/null --write-out '%{http_code}' "http://127.0.0.1:$http_port/test") = 308 ]]
rejected=0
for _ in {1..10}; do
 code=$(curl --noproxy '*' --silent --output /dev/null --write-out '%{http_code}' --cacert "$test_dir/cert.pem" -X POST "$url/api/auth/login")
 [[ "$code" = 200 || "$code" = 429 ]] || { echo "Unexpected auth response: $code" >&2; exit 1; }
 [[ "$code" != 429 ]] || rejected=1
done
(( rejected == 1 )) || { echo 'Rate limit did not reject requests' >&2; exit 1; }
[[ $(curl --noproxy '*' --silent --output /dev/null --write-out '%{http_code}' --cacert "$test_dir/cert.pem" -H 'X-Forwarded-For: 198.51.100.42' -X POST "$url/api/auth/login") = 429 ]]
[[ $(curl --noproxy '*' --silent --output /dev/null --write-out '%{http_code}' --cacert "$test_dir/cert.pem" -X POST "$url/api/auth/register") = 429 ]]
echo 'Synthetic TLS, proxy path, health isolation, HTTP redirect and auth rate limit passed.'
