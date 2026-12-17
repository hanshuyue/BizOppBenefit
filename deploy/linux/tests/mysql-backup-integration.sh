#!/usr/bin/env bash
set -Eeuo pipefail
umask 077
: "${MYSQL_PREFIX:?Set MYSQL_PREFIX to an isolated MySQL installation prefix}"
root=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)
mysqld="$MYSQL_PREFIX/sbin/mysqld"
mysql_bin="$MYSQL_PREFIX/bin/mysql"
[[ -x "$mysqld" && -x "$mysql_bin" && -x "$MYSQL_PREFIX/bin/mysqldump" ]] || { echo 'Isolated MySQL binaries are missing' >&2; exit 1; }
test_dir=$(mktemp -d "${TMPDIR:-/tmp}/bizopp-mysql-integration.XXXXXXXX")
mkdir -p "$test_dir/data" "$test_dir/backup" "$test_dir/private" "$test_dir/public" "$test_dir/mysql-files"
chmod 700 "$test_dir" "$test_dir/private" "$test_dir/public"
server_pid=''
cleanup(){
 if [[ -n "$server_pid" ]]; then kill "$server_pid" 2>/dev/null || true; wait "$server_pid" 2>/dev/null || true; fi
 rm -f -- "$test_dir/client.cnf" "$test_dir/init.log"
}
trap cleanup EXIT
export PATH="$MYSQL_PREFIX/bin:$PATH"
# Initialize with MySQL's generated temporary root password, never an empty password.
"$mysqld" --no-defaults --initialize --basedir="$MYSQL_PREFIX" --datadir="$test_dir/data" --lc-messages-dir="$MYSQL_PREFIX/share/mysql" --log-error="$test_dir/init.log"
temporary=$(awk '/temporary password is generated for root@localhost/ {print $NF}' "$test_dir/init.log")
[[ -n "$temporary" ]] || { echo 'Temporary synthetic MySQL password was not created' >&2; exit 1; }
"$mysqld" --no-defaults --basedir="$MYSQL_PREFIX" --datadir="$test_dir/data" --lc-messages-dir="$MYSQL_PREFIX/share/mysql" --secure-file-priv="$test_dir/mysql-files" --socket="$test_dir/mysql.sock" --pid-file="$test_dir/mysql.pid" --log-error="$test_dir/mysql.log" --skip-networking --mysqlx=0 & server_pid=$!
for _ in {1..150}; do
 if [[ -S "$test_dir/mysql.sock" ]] && "$MYSQL_PREFIX/bin/mysqladmin" --no-defaults --protocol=SOCKET --socket="$test_dir/mysql.sock" --user=root ping >/dev/null 2>&1; then break; fi
 if ! kill -0 "$server_pid" 2>/dev/null; then echo 'Isolated MySQL did not start; inspect its temporary log' >&2; exit 1; fi
 sleep 0.2
done
password=$(od -An -N32 -tx1 /dev/urandom | tr -d ' \n')
[[ "$password" =~ ^[0-9a-f]{64}$ ]]
printf "ALTER USER 'root'@'localhost' IDENTIFIED BY '%s';\n" "$password" | MYSQL_PWD="$temporary" "$mysql_bin" --no-defaults --protocol=SOCKET --socket="$test_dir/mysql.sock" --user=root --connect-expired-password
unset temporary
printf '[client]\nuser=root\npassword=%s\nsocket=%s\nprotocol=socket\n' "$password" "$test_dir/mysql.sock" > "$test_dir/client.cnf"
unset password
"$mysql_bin" --defaults-file="$test_dir/client.cnf" <<'SQL'
CREATE DATABASE bizopp_test CHARACTER SET utf8mb4 COLLATE utf8mb4_bin;
CREATE DATABASE bizopp_restore_synthetic CHARACTER SET utf8mb4 COLLATE utf8mb4_bin;
CREATE DATABASE bizopp_synthetic_app CHARACTER SET utf8mb4 COLLATE utf8mb4_bin;
CREATE DATABASE bizopp_restore_app CHARACTER SET utf8mb4 COLLATE utf8mb4_bin;
CREATE TABLE bizopp_test.synthetic (id BIGINT PRIMARY KEY, name VARCHAR(100), amount DECIMAL(18,2), payload BLOB) ENGINE=InnoDB;
INSERT INTO bizopp_test.synthetic VALUES (1, 'synthetic', 123.45, X'00010203FF');
SQL
gpg --no-options --homedir "$test_dir/private" --batch --pinentry-mode loopback --passphrase '' --quick-generate-key 'Synthetic MySQL Test <synthetic@example.invalid>' rsa2048 encrypt 1d
fingerprint=$(gpg --no-options --homedir "$test_dir/private" --batch --with-colons --list-keys | awk -F: '$1=="fpr" {print $10;exit}')
[[ "$fingerprint" =~ ^[A-F0-9]{40}$ ]]
gpg --no-options --homedir "$test_dir/private" --batch --export "$fingerprint" | gpg --no-options --homedir "$test_dir/public" --batch --import
export MYSQL_CONFIG="$test_dir/client.cnf" BACKUP_DIR="$test_dir/backup" MYSQL_DATABASE=bizopp_test GNUPGHOME="$test_dir/public" BACKUP_GPG_RECIPIENT="$fingerprint"
bash "$root/backup-mysql.sh"
mapfile -d '' dumps < <(find "$BACKUP_DIR" -maxdepth 1 -type f -name '*.sql.gpg' -print0)
[[ ${#dumps[@]} -eq 1 ]]
GNUPGHOME="$test_dir/private" BACKUP_FILE="${dumps[0]}" MYSQL_DATABASE=bizopp_restore_synthetic RESTORE_CONFIRM=RESTORE_TO_EMPTY_DATABASE bash "$root/restore-mysql-gpg-empty.sh"
source_sum=$("$mysql_bin" --defaults-file="$MYSQL_CONFIG" -N -B -e 'SELECT CONCAT(id,CHAR(58),name,CHAR(58),amount,CHAR(58),SHA2(payload,256)) FROM bizopp_test.synthetic')
target_sum=$("$mysql_bin" --defaults-file="$MYSQL_CONFIG" -N -B -e 'SELECT CONCAT(id,CHAR(58),name,CHAR(58),amount,CHAR(58),SHA2(payload,256)) FROM bizopp_restore_synthetic.synthetic')
[[ "$source_sum" = "$target_sum" && -n "$source_sum" ]] || { echo 'Restored synthetic data differs' >&2; exit 1; }
if GNUPGHOME="$test_dir/private" BACKUP_FILE="${dumps[0]}" MYSQL_DATABASE=bizopp_restore_synthetic RESTORE_CONFIRM=RESTORE_TO_EMPTY_DATABASE bash "$root/restore-mysql-gpg-empty.sh"; then echo 'Nonempty restore target was accepted' >&2; exit 1; fi
bash "$root/verify-latest-backup.sh"
if [[ -n ${JAVA_BIN:-} || -n ${NGINX_BIN:-} || -n ${RELEASE_ARCHIVE:-} || -n ${FIXTURE_XLSX:-} ]]; then
 : "${JAVA_BIN:?}" "${NGINX_BIN:?}" "${RELEASE_ARCHIVE:?}" "${FIXTURE_XLSX:?}"
 # Only after setting a random password, restart this synthetic instance on loopback.
 "$MYSQL_PREFIX/bin/mysqladmin" --defaults-file="$MYSQL_CONFIG" shutdown
 wait "$server_pid"; server_pid=''
 port=$(python3 -c 'import socket; s=socket.socket(); s.bind(("127.0.0.1",0)); print(s.getsockname()[1]); s.close()')
 [[ "$port" =~ ^[0-9]+$ ]]
 "$mysqld" --no-defaults --basedir="$MYSQL_PREFIX" --datadir="$test_dir/data" --lc-messages-dir="$MYSQL_PREFIX/share/mysql" --secure-file-priv="$test_dir/mysql-files" --socket="$test_dir/mysql.sock" --pid-file="$test_dir/mysql.pid" --log-error="$test_dir/mysql-tcp.log" --bind-address=127.0.0.1 --port="$port" --mysqlx=0 & server_pid=$!
 for _ in {1..150}; do
  if "$MYSQL_PREFIX/bin/mysqladmin" --defaults-file="$MYSQL_CONFIG" ping >/dev/null 2>&1; then break; fi
  if ! kill -0 "$server_pid" 2>/dev/null; then echo 'Isolated loopback MySQL did not start' >&2; exit 1; fi
  sleep 0.2
 done
 "$MYSQL_PREFIX/bin/mysqladmin" --defaults-file="$MYSQL_CONFIG" ping >/dev/null
 app_password=$(od -An -N32 -tx1 /dev/urandom | tr -d ' \n')
 [[ "$app_password" =~ ^[0-9a-f]{64}$ ]]
 printf "CREATE USER 'synthetic_app'@'localhost' IDENTIFIED BY '%s'; GRANT ALL PRIVILEGES ON bizopp_synthetic_app.* TO 'synthetic_app'@'localhost';\n" "$app_password" | "$mysql_bin" --defaults-file="$MYSQL_CONFIG"
 SMOKE_MYSQL_URL="jdbc:mysql://127.0.0.1:$port/bizopp_synthetic_app?characterEncoding=UTF-8&connectionTimeZone=LOCAL&sslMode=DISABLED&allowPublicKeyRetrieval=true" SMOKE_MYSQL_USER=synthetic_app SMOKE_MYSQL_PASSWORD="$app_password" bash "$root/tests/stack-smoke.sh"
 unset app_password
 mkdir "$test_dir/app-backup"
 BACKUP_DIR="$test_dir/app-backup" MYSQL_DATABASE=bizopp_synthetic_app bash "$root/backup-mysql.sh"
 mapfile -d '' app_dumps < <(find "$test_dir/app-backup" -maxdepth 1 -type f -name '*.sql.gpg' -print0)
 [[ ${#app_dumps[@]} -eq 1 ]]
 GNUPGHOME="$test_dir/private" BACKUP_FILE="${app_dumps[0]}" MYSQL_DATABASE=bizopp_restore_app RESTORE_CONFIRM=RESTORE_TO_EMPTY_DATABASE bash "$root/restore-mysql-gpg-empty.sh"
 mapfile -t tables < <("$mysql_bin" --defaults-file="$MYSQL_CONFIG" -N -B -e "SELECT table_name FROM information_schema.tables WHERE table_schema='bizopp_synthetic_app' ORDER BY table_name")
 (( ${#tables[@]} == 16 )) || { echo 'Unexpected application table count' >&2; exit 1; }
 for table in "${tables[@]}"; do
  [[ "$table" =~ ^[A-Za-z0-9_]+$ ]] || { echo 'Unexpected table name' >&2; exit 1; }
  mapfile -t pair < <("$mysql_bin" --defaults-file="$MYSQL_CONFIG" -N -B -e "CHECKSUM TABLE bizopp_synthetic_app.$table, bizopp_restore_app.$table" | awk '{print $NF}')
  [[ ${#pair[@]} -eq 2 && "${pair[0]}" = "${pair[1]}" ]] || { echo "Table checksum differs: $table" >&2; exit 1; }
 done
 attachment_source=$("$mysql_bin" --defaults-file="$MYSQL_CONFIG" -N -B -e "SELECT SHA2(file_data,256) FROM bizopp_synthetic_app.solution WHERE code='STACK-SOLUTION'")
 attachment_target=$("$mysql_bin" --defaults-file="$MYSQL_CONFIG" -N -B -e "SELECT SHA2(file_data,256) FROM bizopp_restore_app.solution WHERE code='STACK-SOLUTION'")
 [[ "$attachment_source" =~ ^[0-9a-f]{64}$ && "$attachment_source" = "$attachment_target" ]] || { echo 'Synthetic attachment checksum differs' >&2; exit 1; }
 echo 'Synthetic MySQL application, 16 restored tables and attachment checksum passed.'
 restore_password=$(od -An -N32 -tx1 /dev/urandom | tr -d ' \n')
 [[ "$restore_password" =~ ^[0-9a-f]{64}$ ]]
 printf "CREATE USER 'synthetic_restore'@'localhost' IDENTIFIED BY '%s'; GRANT ALL PRIVILEGES ON bizopp_restore_app.* TO 'synthetic_restore'@'localhost';\n" "$restore_password" | "$mysql_bin" --defaults-file="$MYSQL_CONFIG"
 SMOKE_MYSQL_URL="jdbc:mysql://127.0.0.1:$port/bizopp_restore_app?characterEncoding=UTF-8&connectionTimeZone=LOCAL&sslMode=DISABLED&allowPublicKeyRetrieval=true" SMOKE_MYSQL_USER=synthetic_restore SMOKE_MYSQL_PASSWORD="$restore_password" bash "$root/tests/restore-app-smoke.sh"
 unset restore_password
fi
echo 'Isolated MySQL encrypted backup and restore passed.'
