#!/usr/bin/env bash
set -Eeuo pipefail
: "${JAVA_BIN:?Set JAVA_BIN to a trusted Java 21 runtime}"
: "${NGINX_BIN:?Set NGINX_BIN to a trusted nginx binary}"
: "${RELEASE_ARCHIVE:?Set RELEASE_ARCHIVE to a trusted staging archive}"
: "${FIXTURE_XLSX:?Set FIXTURE_XLSX to a synthetic partner workbook}"
test_dir=$(mktemp -d "${TMPDIR:-/tmp}/bizopp-stack-test.XXXXXXXX")
mkdir -p "$test_dir/release" "$test_dir/app/data/partner" "$test_dir/client" "$test_dir/proxy" "$test_dir/fastcgi" "$test_dir/uwsgi" "$test_dir/scgi"
tar -xzf "$RELEASE_ARCHIVE" -C "$test_dir/release"
cp -- "$FIXTURE_XLSX" "$test_dir/app/data/partner/partner-catalog.xlsx"
read -r http_port https_port app_port < <(python3 - <<'PY'
import socket
sockets=[]
for _ in range(3):
 s=socket.socket(); s.bind(('127.0.0.1',0)); sockets.append(s)
print(*(s.getsockname()[1] for s in sockets))
for s in sockets: s.close()
PY
)
openssl req -x509 -newkey rsa:2048 -keyout "$test_dir/key.pem" -out "$test_dir/cert.pem" -sha256 -days 1 -nodes -subj '/CN=localhost' -addext 'subjectAltName=DNS:localhost' >/dev/null 2>&1
sed -e "s|listen 80;|listen 127.0.0.1:$http_port;|" \
    -e "s|listen 443 ssl;|listen 127.0.0.1:$https_port ssl;|" \
    -e 's|example.invalid|localhost|g' \
    -e "s|/etc/ssl/bizopp/fullchain.pem|$test_dir/cert.pem|" \
    -e "s|/etc/ssl/bizopp/privkey.pem|$test_dir/key.pem|" \
    -e "s|/var/www/bizopp|$test_dir/release/web|" \
    -e "s|127.0.0.1:8081|127.0.0.1:$app_port|g" \
    "$test_dir/release/deploy/nginx-public.conf.example" > "$test_dir/site.conf"
cat > "$test_dir/nginx.conf" <<EOF
daemon off;
pid $test_dir/nginx.pid;
error_log $test_dir/nginx-error.log;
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
java_pid=''; nginx_pid=''
cleanup(){ for pid in "$nginx_pid" "$java_pid"; do if [[ -n "$pid" ]]; then kill "$pid" 2>/dev/null || true; wait "$pid" 2>/dev/null || true; fi; done; }
trap cleanup EXIT
(
 cd "$test_dir/app"
 export APP_JWT_SECRET='synthetic-secret-for-linux-stack-test-32-bytes' APP_BOOTSTRAP_PASSWORD='synthetic-test-password'
 if [[ -n ${SMOKE_MYSQL_URL:-} ]]; then
  [[ "$SMOKE_MYSQL_URL" =~ ^jdbc:mysql://127\.0\.0\.1:[0-9]+/bizopp_synthetic_[A-Za-z0-9_]+\? ]] || { echo 'Unsafe MySQL test URL' >&2; exit 1; }
  : "${SMOKE_MYSQL_USER:?}" "${SMOKE_MYSQL_PASSWORD:?}"
  export MYSQL_JDBC_URL="$SMOKE_MYSQL_URL" MYSQL_USER="$SMOKE_MYSQL_USER" MYSQL_PASSWORD="$SMOKE_MYSQL_PASSWORD"
  exec "$JAVA_BIN" -jar "$test_dir/release/app/app.jar" "--server.port=$app_port" '--server.address=127.0.0.1' '--spring.profiles.active=mysql' > "$test_dir/app.log" 2>&1
 else
  exec "$JAVA_BIN" -jar "$test_dir/release/app/app.jar" "--server.port=$app_port" '--server.address=127.0.0.1' '--spring.datasource.url=jdbc:h2:mem:linux_stack;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1' > "$test_dir/app.log" 2>&1
 fi
) & java_pid=$!
for _ in {1..150}; do
 if curl --noproxy '*' --silent --fail "http://127.0.0.1:$app_port/internal/health" >/dev/null 2>&1; then break; fi
 if ! kill -0 "$java_pid" 2>/dev/null; then echo 'Synthetic application did not start; inspect its isolated log' >&2; exit 1; fi
 sleep 0.2
done
curl --noproxy '*' --silent --fail "http://127.0.0.1:$app_port/internal/health" | grep -q '"status":"UP"'
"$NGINX_BIN" -p "$test_dir/" -c "$test_dir/nginx.conf" & nginx_pid=$!
url="https://localhost:$https_port"
for _ in {1..50}; do
 if curl --noproxy '*' --silent --fail --cacert "$test_dir/cert.pem" "$url/" >/dev/null 2>&1; then break; fi
 sleep 0.1
done
[[ $(curl --noproxy '*' --silent --output /dev/null --write-out '%{http_code}' --cacert "$test_dir/cert.pem" "$url/api/auth/me") = 401 ]]
[[ $(curl --noproxy '*' --silent --output /dev/null --write-out '%{http_code}' --cacert "$test_dir/cert.pem" "$url/internal/health") = 404 ]]
login=$(curl --noproxy '*' --silent --fail --cacert "$test_dir/cert.pem" -H 'Content-Type: application/json' --data '{"username":"admin","password":"synthetic-test-password"}' "$url/api/auth/login")
token=$(printf '%s' "$login" | python3 -c 'import json,sys; print(json.load(sys.stdin)["token"])')
[[ -n "$token" ]]
curl --noproxy '*' --silent --fail --cacert "$test_dir/cert.pem" -H "Authorization: Bearer $token" "$url/api/opportunities" | python3 -c 'import json,sys; assert isinstance(json.load(sys.stdin),list)'
printf '%%PDF-1.4\nsynthetic attachment\n%%%%EOF\n' > "$test_dir/synthetic.pdf"
curl --noproxy '*' --silent --fail --cacert "$test_dir/cert.pem" -H "Authorization: Bearer $token" -F 'code=STACK-SOLUTION' -F 'name=Synthetic Solution' -F 'category=项目' -F 'industry=教育' -F "file=@$test_dir/synthetic.pdf;type=application/pdf" "$url/api/solutions" >/dev/null
curl --noproxy '*' --silent --fail --cacert "$test_dir/cert.pem" -H "Authorization: Bearer $token" -H 'Content-Type: application/json' --data '{"username":"synthetic-client","displayName":"Synthetic Client","password":"synthetic-client-pass","role":"CLIENT","industries":["教育"]}' "$url/api/users" >/dev/null
curl --noproxy '*' --silent --fail --cacert "$test_dir/cert.pem" -H "Authorization: Bearer $token" -H 'Content-Type: application/json' --data '{"username":"synthetic-support","displayName":"Synthetic Support","password":"synthetic-support-pass","role":"SUPPORT","industries":["教育"]}' "$url/api/users" >/dev/null
client_login=$(curl --noproxy '*' --silent --fail --cacert "$test_dir/cert.pem" -H 'Content-Type: application/json' --data '{"username":"synthetic-client","password":"synthetic-client-pass"}' "$url/api/auth/login")
client_token=$(printf '%s' "$client_login" | python3 -c 'import json,sys; print(json.load(sys.stdin)["token"])')
[[ -n "$client_token" ]]
support_login=$(curl --noproxy '*' --silent --fail --cacert "$test_dir/cert.pem" -H 'Content-Type: application/json' --data '{"username":"synthetic-support","password":"synthetic-support-pass"}' "$url/api/auth/login")
support_token=$(printf '%s' "$support_login" | python3 -c 'import json,sys; print(json.load(sys.stdin)["token"])')
[[ -n "$support_token" ]]
[[ $(curl --noproxy '*' --silent --output /dev/null --write-out '%{http_code}' --cacert "$test_dir/cert.pem" -H "Authorization: Bearer $client_token" "$url/api/users") = 403 ]]
[[ $(curl --noproxy '*' --silent --output /dev/null --write-out '%{http_code}' --cacert "$test_dir/cert.pem" -H "Authorization: Bearer $client_token" "$url/api/operation-logs") = 403 ]]
created=$(curl --noproxy '*' --silent --fail --cacert "$test_dir/cert.pem" -H "Authorization: Bearer $client_token" -H 'Content-Type: application/json' --data '{"code":"STACK-001","name":"Synthetic Opportunity","industry":"教育"}' "$url/api/opportunities")
opportunity_id=$(printf '%s' "$created" | python3 -c 'import json,sys; x=json.load(sys.stdin); assert x["version"]==0; print(x["id"])')
[[ "$opportunity_id" =~ ^[0-9]+$ ]]
[[ $(curl --noproxy '*' --silent --output /dev/null --write-out '%{http_code}' --cacert "$test_dir/cert.pem" -H "Authorization: Bearer $client_token" -H 'Content-Type: application/json' --data '{"code":"STACK-002","name":"Synthetic Opportunity","industry":"金融"}' "$url/api/opportunities") = 403 ]]
[[ $(curl --noproxy '*' --silent --output /dev/null --write-out '%{http_code}' --cacert "$test_dir/cert.pem" -H "Authorization: Bearer $support_token" -H 'Content-Type: application/json' -X PUT --data '{"status":"暂停","version":0}' "$url/api/opportunities/$opportunity_id/status") = 200 ]]
[[ $(curl --noproxy '*' --silent --output /dev/null --write-out '%{http_code}' --cacert "$test_dir/cert.pem" -H "Authorization: Bearer $client_token" -H 'Content-Type: application/json' -X PUT --data '{"status":"签约","version":0}' "$url/api/opportunities/$opportunity_id/status") = 409 ]]
[[ $(curl --noproxy '*' --silent --output /dev/null --write-out '%{http_code}' --cacert "$test_dir/cert.pem" -H "Authorization: Bearer $support_token" -X DELETE "$url/api/opportunities/$opportunity_id?version=1") = 200 ]]
[[ $(curl --noproxy '*' --silent --output /dev/null --write-out '%{http_code}' --cacert "$test_dir/cert.pem" -H "Authorization: Bearer $client_token" "$url/api/opportunities/$opportunity_id") = 404 ]]
curl --noproxy '*' --silent --fail --cacert "$test_dir/cert.pem" -H "Authorization: Bearer $token" "$url/api/operation-logs?actor=synthetic-support" | python3 -c 'import json,sys; rows=json.load(sys.stdin); assert any(r["action"]=="PUT" and r["result_status"]==200 for r in rows); assert any(r["action"]=="DELETE" and r["result_status"]==200 for r in rows)'
for _ in {1..5}; do
 code=$(curl --noproxy '*' --silent --output /dev/null --write-out '%{http_code}' -H 'Content-Type: application/json' --data '{"username":"synthetic-missing","password":"invalid"}' "http://127.0.0.1:$app_port/api/auth/login")
 [[ "$code" = 401 ]] || { echo "Unexpected synthetic login response: $code" >&2; exit 1; }
done
[[ $(curl --noproxy '*' --silent --output /dev/null --write-out '%{http_code}' -H 'Content-Type: application/json' --data '{"username":"synthetic-missing","password":"invalid"}' "http://127.0.0.1:$app_port/api/auth/login") = 429 ]]
echo 'Synthetic Linux Java, TLS proxy, login, permissions and account rate-limit smoke passed.'
