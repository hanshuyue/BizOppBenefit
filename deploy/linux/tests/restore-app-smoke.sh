#!/usr/bin/env bash
set -Eeuo pipefail
: "${JAVA_BIN:?}" "${RELEASE_ARCHIVE:?}" "${SMOKE_MYSQL_URL:?}" "${SMOKE_MYSQL_USER:?}" "${SMOKE_MYSQL_PASSWORD:?}"
[[ "$SMOKE_MYSQL_URL" =~ ^jdbc:mysql://127\.0\.0\.1:[0-9]+/bizopp_restore_[A-Za-z0-9_]+\? ]] || { echo 'Unsafe MySQL restore test URL' >&2; exit 1; }
test_dir=$(mktemp -d "${TMPDIR:-/tmp}/bizopp-restored-app.XXXXXXXX")
mkdir -p "$test_dir/release" "$test_dir/work"
tar -xzf "$RELEASE_ARCHIVE" -C "$test_dir/release"
port=$(python3 -c 'import socket; s=socket.socket(); s.bind(("127.0.0.1",0)); print(s.getsockname()[1]); s.close()')
[[ "$port" =~ ^[0-9]+$ ]]
java_pid=''
cleanup(){ if [[ -n "$java_pid" ]]; then kill "$java_pid" 2>/dev/null || true; wait "$java_pid" 2>/dev/null || true; fi; }
trap cleanup EXIT
(
 cd "$test_dir/work"
 export APP_JWT_SECRET='synthetic-secret-for-linux-stack-test-32-bytes'
 export MYSQL_JDBC_URL="$SMOKE_MYSQL_URL" MYSQL_USER="$SMOKE_MYSQL_USER" MYSQL_PASSWORD="$SMOKE_MYSQL_PASSWORD"
 exec "$JAVA_BIN" -jar "$test_dir/release/app/app.jar" "--server.port=$port" '--server.address=127.0.0.1' '--spring.profiles.active=mysql' > "$test_dir/app.log" 2>&1
) & java_pid=$!
for _ in {1..150}; do
 if curl --noproxy '*' --silent --fail "http://127.0.0.1:$port/internal/health" >/dev/null 2>&1; then break; fi
 if ! kill -0 "$java_pid" 2>/dev/null; then echo 'Restored synthetic application did not start' >&2; exit 1; fi
 sleep 0.2
done
curl --noproxy '*' --silent --fail "http://127.0.0.1:$port/internal/health" | grep -q '"status":"UP"'
url="http://127.0.0.1:$port"
login=$(curl --noproxy '*' --silent --fail -H 'Content-Type: application/json' --data '{"username":"admin","password":"synthetic-test-password"}' "$url/api/auth/login")
token=$(printf '%s' "$login" | python3 -c 'import json,sys; print(json.load(sys.stdin)["token"])')
[[ -n "$token" ]]
id=$(curl --noproxy '*' --silent --fail -H "Authorization: Bearer $token" "$url/api/solutions" | python3 -c 'import json,sys; rows=json.load(sys.stdin); print(next(x["id"] for x in rows if x["code"]=="STACK-SOLUTION"))')
[[ "$id" =~ ^[0-9]+$ ]]
curl --noproxy '*' --silent --fail -H "Authorization: Bearer $token" "$url/api/solutions/$id/file" > "$test_dir/download.pdf"
printf '%%PDF-1.4\nsynthetic attachment\n%%%%EOF\n' > "$test_dir/expected.pdf"
[[ $(sha256sum "$test_dir/download.pdf" | awk '{print $1}') = $(sha256sum "$test_dir/expected.pdf" | awk '{print $1}') ]]
echo 'Restored synthetic MySQL application login and attachment download passed.'
