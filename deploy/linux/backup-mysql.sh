#!/usr/bin/env bash
set -Eeuo pipefail
umask 077

: "${BACKUP_DIR:?Set BACKUP_DIR to an absolute directory}"
: "${MYSQL_CONFIG:?Set MYSQL_CONFIG to a restricted MySQL client option file}"
: "${MYSQL_DATABASE:?Set MYSQL_DATABASE}"
: "${GNUPGHOME:?Set GNUPGHOME to the backup public-key keyring directory}"
: "${BACKUP_GPG_RECIPIENT:?Set BACKUP_GPG_RECIPIENT to a verified full key fingerprint}"
[[ "$BACKUP_DIR" = /* && "$BACKUP_DIR" != / ]] || { echo 'Invalid backup directory' >&2; exit 1; }
[[ "$MYSQL_CONFIG" = /* && -f "$MYSQL_CONFIG" ]] || { echo 'MySQL option file missing' >&2; exit 1; }
[[ "$MYSQL_DATABASE" =~ ^[A-Za-z0-9_]+$ ]] || { echo 'Invalid database name' >&2; exit 1; }
[[ "$GNUPGHOME" = /* && -d "$GNUPGHOME" ]] || { echo 'Public-key keyring directory missing' >&2; exit 1; }
[[ "$BACKUP_GPG_RECIPIENT" =~ ^([A-Fa-f0-9]{40}|[A-Fa-f0-9]{64})$ ]] || { echo 'A full GPG fingerprint is required' >&2; exit 1; }
mkdir -p -- "$BACKUP_DIR"
exec 9>"$BACKUP_DIR/.backup.lock"
flock -n 9 || { echo 'Another backup is running' >&2; exit 1; }

# --single-transaction guarantees a consistent snapshot only for InnoDB tables.
non_innodb=$(mysql --defaults-file="$MYSQL_CONFIG" -N -B -e "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='$MYSQL_DATABASE' AND table_type='BASE TABLE' AND (engine IS NULL OR engine <> 'InnoDB')")
[[ "$non_innodb" = 0 ]] || { echo 'Non-InnoDB table detected or engine check failed' >&2; exit 1; }
tmp=$(mktemp "$BACKUP_DIR/bizopp-$(date -u +%Y%m%dT%H%M%SZ)-XXXXXXXX.sql.gpg.partial")
manifest_tmp="${tmp}.sha256.partial"
cleanup(){ rm -f -- "$tmp" "$manifest_tmp"; }
trap cleanup EXIT
# The fingerprint must be verified out of band before it is installed. No private key is required here.
mysqldump --defaults-file="$MYSQL_CONFIG" --single-transaction --quick --no-tablespaces --hex-blob --set-gtid-purged=OFF --triggers --routines "$MYSQL_DATABASE" |
  gpg --no-options --homedir "$GNUPGHOME" --batch --no-tty --no-auto-key-locate --no-auto-key-retrieve --no-encrypt-to --trust-model always --recipient "$BACKUP_GPG_RECIPIENT" --encrypt > "$tmp"
[[ -s "$tmp" ]] || { echo 'Empty backup' >&2; exit 1; }
sha256sum -- "$tmp" | awk '{print $1}' > "$manifest_tmp"
[[ $(wc -c < "$manifest_tmp") -eq 65 ]] || { echo 'Hash calculation failed' >&2; exit 1; }
final=${tmp%.partial}
# Hard links are created atomically without replacing an existing backup.
ln -- "$manifest_tmp" "$final.sha256"
ln -- "$tmp" "$final"
echo "Backup complete: $final"
