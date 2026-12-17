#!/usr/bin/env bash
set -Eeuo pipefail
root=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)
test_dir=$(mktemp -d "${TMPDIR:-/tmp}/bizopp-backup-test.XXXXXXXX")
mkdir -p "$test_dir/bin" "$test_dir/backup" "$test_dir/private" "$test_dir/public"
chmod 700 "$test_dir/private" "$test_dir/public"
gpg --no-options --homedir "$test_dir/private" --batch --pinentry-mode loopback --passphrase '' --quick-generate-key 'Synthetic Backup Test <synthetic@example.invalid>' rsa2048 encrypt 1d
fingerprint=$(gpg --no-options --homedir "$test_dir/private" --batch --with-colons --list-keys | awk -F: '$1=="fpr" {print $10;exit}')
[[ "$fingerprint" =~ ^[A-F0-9]{40}$ ]]
gpg --no-options --homedir "$test_dir/private" --batch --export "$fingerprint" | gpg --no-options --homedir "$test_dir/public" --batch --import
mkdir -p "$test_dir/config" "$test_dir/config-backup" "$test_dir/config-restored" "$test_dir/unsafe"
chmod 700 "$test_dir/config-restored"
printf '%s\n' 'synthetic application configuration' > "$test_dir/config/app.env"
printf '%s\n' 'synthetic model configuration' > "$test_dir/config/deepseek.properties"
GNUPGHOME="$test_dir/public" BACKUP_GPG_RECIPIENT="$fingerprint" BACKUP_DIR="$test_dir/config-backup" APP_ENV="$test_dir/config/app.env" MODEL_CONFIG="$test_dir/config/deepseek.properties" bash "$root/backup-config.sh"
mapfile -d '' config_dumps < <(find "$test_dir/config-backup" -maxdepth 1 -type f -name '*.tar.gpg' -print0)
[[ ${#config_dumps[@]} -eq 1 ]]
[[ $(<"${config_dumps[0]}.sha256") = $(sha256sum "${config_dumps[0]}" | awk '{print $1}') ]]
BACKUP_DIR="$test_dir/config-backup" BACKUP_KIND=configuration bash "$root/verify-latest-backup.sh"
if BACKUP_DIR="$test_dir/config-backup" BACKUP_KIND=unknown bash "$root/verify-latest-backup.sh"; then echo 'Invalid backup kind was accepted' >&2; exit 1; fi
GNUPGHOME="$test_dir/private" BACKUP_FILE="${config_dumps[0]}" DESTINATION_DIR="$test_dir/config-restored" RESTORE_CONFIRM=RESTORE_CONFIG_TO_EMPTY_DIRECTORY bash "$root/restore-config-empty.sh"
cmp "$test_dir/config/app.env" "$test_dir/config-restored/app.env"
cmp "$test_dir/config/deepseek.properties" "$test_dir/config-restored/deepseek.properties"
[[ $(stat -c %a "$test_dir/config-restored/app.env") = 600 ]]
if GNUPGHOME="$test_dir/private" BACKUP_FILE="${config_dumps[0]}" DESTINATION_DIR="$test_dir/config-restored" RESTORE_CONFIRM=RESTORE_CONFIG_TO_EMPTY_DIRECTORY bash "$root/restore-config-empty.sh"; then echo 'Nonempty configuration target was accepted' >&2; exit 1; fi
ln -s "$test_dir/config/app.env" "$test_dir/unsafe/app.env"
if GNUPGHOME="$test_dir/public" BACKUP_GPG_RECIPIENT="$fingerprint" BACKUP_DIR="$test_dir/config-backup" APP_ENV="$test_dir/unsafe/app.env" MODEL_CONFIG="$test_dir/config/deepseek.properties" bash "$root/backup-config.sh"; then echo 'Symlinked configuration was accepted' >&2; exit 1; fi
tar -C "$test_dir/unsafe" -cf - app.env | gpg --no-options --homedir "$test_dir/public" --batch --no-tty --trust-model always --recipient "$fingerprint" --encrypt > "$test_dir/unsafe.tar.gpg"
sha256sum "$test_dir/unsafe.tar.gpg" | awk '{print $1}' > "$test_dir/unsafe.tar.gpg.sha256"
mkdir -m 700 "$test_dir/unsafe-restored"
if GNUPGHOME="$test_dir/private" BACKUP_FILE="$test_dir/unsafe.tar.gpg" DESTINATION_DIR="$test_dir/unsafe-restored" RESTORE_CONFIRM=RESTORE_CONFIG_TO_EMPTY_DIRECTORY bash "$root/restore-config-empty.sh"; then echo 'Symlinked archive entry was accepted' >&2; exit 1; fi
[[ -z $(find "$test_dir/unsafe-restored" -mindepth 1 -print -quit) ]]
printf '[client]\nuser=synthetic\n' > "$test_dir/client.cnf"
cat > "$test_dir/bin/mysql" <<'EOF'
#!/usr/bin/env bash
if [[ " $* " = *" -e "* ]]; then
 if [[ "$*" = *routine_schema* ]]; then printf '%s\n' "${FAKE_TARGET_COUNT:-0}"; else printf '%s\n' "${FAKE_NON_INNODB:-0}"; fi
else
 : "${RESTORE_CAPTURE:?Missing synthetic capture path}"
 cat > "$RESTORE_CAPTURE"
fi
EOF
cat > "$test_dir/bin/mysqldump" <<'EOF'
#!/usr/bin/env bash
if [[ ${FAKE_DUMP_FAIL:-0} = 1 ]]; then exit 1; fi
printf '%s\n' '-- MySQL dump 10.13 synthetic' 'SELECT 1;'
EOF
chmod 700 "$test_dir/bin/mysql" "$test_dir/bin/mysqldump"
export PATH="$test_dir/bin:$PATH" MYSQL_CONFIG="$test_dir/client.cnf" MYSQL_DATABASE=bizopp_test BACKUP_DIR="$test_dir/backup" GNUPGHOME="$test_dir/public" BACKUP_GPG_RECIPIENT="$fingerprint"
bash "$root/backup-mysql.sh"
mapfile -d '' dumps < <(find "$BACKUP_DIR" -maxdepth 1 -type f -name '*.sql.gpg' -print0)
[[ ${#dumps[@]} -eq 1 ]]
expected=$(cat "${dumps[0]}.sha256")
actual=$(sha256sum "${dumps[0]}" | awk '{print $1}')
[[ "$expected" = "$actual" ]]
[[ $(gpg --no-options --homedir "$test_dir/private" --batch --decrypt "${dumps[0]}" 2>/dev/null) = $'-- MySQL dump 10.13 synthetic\nSELECT 1;' ]]
export RESTORE_CAPTURE="$test_dir/restored.sql"
GNUPGHOME="$test_dir/private" BACKUP_FILE="${dumps[0]}" MYSQL_DATABASE=bizopp_restore_synthetic RESTORE_CONFIRM=RESTORE_TO_EMPTY_DATABASE bash "$root/restore-mysql-gpg-empty.sh"
[[ $(cat "$RESTORE_CAPTURE") = $'-- MySQL dump 10.13 synthetic\nSELECT 1;' ]]
if GNUPGHOME="$test_dir/private" BACKUP_FILE="${dumps[0]}" MYSQL_DATABASE=bizopp_benefit RESTORE_CONFIRM=RESTORE_TO_EMPTY_DATABASE bash "$root/restore-mysql-gpg-empty.sh"; then echo 'Live database target was accepted' >&2; exit 1; fi
if GNUPGHOME="$test_dir/private" BACKUP_FILE="${dumps[0]}" MYSQL_DATABASE=bizopp_restore_synthetic RESTORE_CONFIRM=RESTORE_TO_EMPTY_DATABASE FAKE_TARGET_COUNT=1 bash "$root/restore-mysql-gpg-empty.sh"; then echo 'Nonempty restore target was accepted' >&2; exit 1; fi
cp -- "${dumps[0]}" "$test_dir/tampered.sql.gpg"
cp -- "${dumps[0]}.sha256" "$test_dir/tampered.sql.gpg.sha256"
printf x >> "$test_dir/tampered.sql.gpg"
if GNUPGHOME="$test_dir/private" BACKUP_FILE="$test_dir/tampered.sql.gpg" MYSQL_DATABASE=bizopp_restore_synthetic RESTORE_CONFIRM=RESTORE_TO_EMPTY_DATABASE bash "$root/restore-mysql-gpg-empty.sh"; then echo 'Tampered backup was accepted' >&2; exit 1; fi
cp -- "${dumps[0]}" "$test_dir/corrupt.sql.gpg"
printf '\377' | dd of="$test_dir/corrupt.sql.gpg" bs=1 seek=35 conv=notrunc status=none
sha256sum "$test_dir/corrupt.sql.gpg" | awk '{print $1}' > "$test_dir/corrupt.sql.gpg.sha256"
if GNUPGHOME="$test_dir/private" BACKUP_FILE="$test_dir/corrupt.sql.gpg" MYSQL_DATABASE=bizopp_restore_synthetic RESTORE_CONFIRM=RESTORE_TO_EMPTY_DATABASE bash "$root/restore-mysql-gpg-empty.sh"; then echo 'Corrupt ciphertext was accepted' >&2; exit 1; fi
printf '%s\n' '-- MySQL dump 10.13 synthetic' 'USE mysql;' | gpg --no-options --homedir "$test_dir/public" --batch --no-tty --trust-model always --recipient "$fingerprint" --encrypt > "$test_dir/switch.sql.gpg"
sha256sum "$test_dir/switch.sql.gpg" | awk '{print $1}' > "$test_dir/switch.sql.gpg.sha256"
if GNUPGHOME="$test_dir/private" BACKUP_FILE="$test_dir/switch.sql.gpg" MYSQL_DATABASE=bizopp_restore_synthetic RESTORE_CONFIRM=RESTORE_TO_EMPTY_DATABASE bash "$root/restore-mysql-gpg-empty.sh"; then echo 'Database switch was accepted' >&2; exit 1; fi
if FAKE_NON_INNODB=1 bash "$root/backup-mysql.sh"; then echo 'Non-InnoDB backup was accepted' >&2; exit 1; fi
if FAKE_DUMP_FAIL=1 bash "$root/backup-mysql.sh"; then echo 'Failed dump was accepted' >&2; exit 1; fi
if BACKUP_GPG_RECIPIENT=0000000000000000000000000000000000000000 bash "$root/backup-mysql.sh"; then echo 'Unknown key was accepted' >&2; exit 1; fi
if BACKUP_GPG_RECIPIENT='' bash "$root/backup-mysql.sh"; then echo 'Missing key was accepted' >&2; exit 1; fi
mapfile -d '' after < <(find "$BACKUP_DIR" -maxdepth 1 -type f -name '*.sql.gpg' -print0)
[[ ${#after[@]} -eq 1 ]]
if find "$BACKUP_DIR" -maxdepth 1 -type f -name '*.partial' | grep -q .; then echo 'Partial backup remains' >&2; exit 1; fi
if find "$BACKUP_DIR" -maxdepth 1 -type f -name '*.sql' | grep -q .; then echo 'Plaintext SQL was written' >&2; exit 1; fi
bash "$root/verify-latest-backup.sh"
touch -d '3 days ago' -- "${dumps[0]}"
if bash "$root/verify-latest-backup.sh"; then echo 'Stale backup was accepted' >&2; exit 1; fi
touch -- "${dumps[0]}"
printf x >> "${dumps[0]}"
if bash "$root/verify-latest-backup.sh"; then echo 'Corrupted backup was accepted' >&2; exit 1; fi
echo 'Synthetic encrypted backup, restore and failure guards passed.'
