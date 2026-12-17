#!/usr/bin/env bash
set -Eeuo pipefail
umask 077

: "${BACKUP_FILE:?Set BACKUP_FILE to a trusted encrypted backup}"
: "${MYSQL_CONFIG:?Set MYSQL_CONFIG to a restricted MySQL client option file}"
: "${MYSQL_DATABASE:?Set MYSQL_DATABASE to an isolated empty restore database}"
: "${GNUPGHOME:?Set GNUPGHOME to the recovery keyring directory}"
: "${RESTORE_CONFIRM:?Set RESTORE_CONFIRM to RESTORE_TO_EMPTY_DATABASE}"
[[ "$RESTORE_CONFIRM" = RESTORE_TO_EMPTY_DATABASE ]] || { echo 'Explicit restore confirmation is required' >&2; exit 1; }
[[ "$MYSQL_DATABASE" =~ ^bizopp_restore_[A-Za-z0-9_]+$ ]] || { echo 'Target must be a separate bizopp_restore_ database' >&2; exit 1; }
[[ "$MYSQL_CONFIG" = /* && -f "$MYSQL_CONFIG" && ! -L "$MYSQL_CONFIG" ]] || { echo 'MySQL option file missing or unsafe' >&2; exit 1; }
[[ "$GNUPGHOME" = /* && -d "$GNUPGHOME" ]] || { echo 'Recovery keyring directory missing' >&2; exit 1; }
[[ "$BACKUP_FILE" = /* && "$BACKUP_FILE" = *.sql.gpg && -f "$BACKUP_FILE" && ! -L "$BACKUP_FILE" && -f "$BACKUP_FILE.sha256" && ! -L "$BACKUP_FILE.sha256" ]] || { echo 'Encrypted backup and checksum required' >&2; exit 1; }
[[ -d /dev/shm && $(stat -f -c %T /dev/shm) = tmpfs ]] || { echo 'A tmpfs /dev/shm is required for temporary plaintext' >&2; exit 1; }
expected=$(<"$BACKUP_FILE.sha256")
[[ "$expected" =~ ^[A-Fa-f0-9]{64}$ ]] || { echo 'Invalid checksum file' >&2; exit 1; }

work=$(mktemp -d /dev/shm/bizopp-restore.XXXXXXXX)
cleanup(){ rm -f -- "$work/backup.sql.gpg" "$work/restore.sql"; rmdir -- "$work"; }
trap cleanup EXIT
# Copy first, then verify and decrypt that same private copy to prevent a source-file race.
cp -- "$BACKUP_FILE" "$work/backup.sql.gpg"
actual=$(sha256sum -- "$work/backup.sql.gpg" | awk '{print $1}')
[[ "${expected,,}" = "$actual" ]] || { echo 'Backup checksum mismatch' >&2; exit 1; }
gpg --no-options --homedir "$GNUPGHOME" --batch --no-tty --no-auto-key-retrieve --decrypt "$work/backup.sql.gpg" > "$work/restore.sql"
[[ -s "$work/restore.sql" ]] || { echo 'Decrypted backup is empty' >&2; exit 1; }
IFS= read -r first < "$work/restore.sql" || true
[[ "$first" = '-- MySQL dump '* ]] || { echo 'Expected a trusted mysqldump backup' >&2; exit 1; }
if LC_ALL=C grep -aiEq '^[[:space:]]*(USE[[:space:]]|((CREATE|ALTER|DROP)[[:space:]]+(DATABASE|SCHEMA))\b|SOURCE[[:space:]]|\\\.)' "$work/restore.sql"; then
  echo 'Backup contains database switching or database-level commands' >&2; exit 1
fi
count=$(mysql --defaults-file="$MYSQL_CONFIG" --local-infile=0 --database="$MYSQL_DATABASE" -N -B -e 'SELECT (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE()) + (SELECT COUNT(*) FROM information_schema.routines WHERE routine_schema=DATABASE()) + (SELECT COUNT(*) FROM information_schema.events WHERE event_schema=DATABASE())')
[[ "$count" = 0 ]] || { echo 'Target must be an accessible, completely empty database' >&2; exit 1; }
if ! mysql --defaults-file="$MYSQL_CONFIG" --local-infile=0 --default-character-set=utf8mb4 --database="$MYSQL_DATABASE" < "$work/restore.sql"; then
  echo 'Restore failed; target may be partially populated and must be inspected before retrying' >&2; exit 1
fi
echo "Restored into isolated database $MYSQL_DATABASE. Verify contents and business functions before use."
