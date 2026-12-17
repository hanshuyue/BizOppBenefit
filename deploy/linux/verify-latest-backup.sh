#!/usr/bin/env bash
set -Eeuo pipefail
umask 077
: "${BACKUP_DIR:?Set BACKUP_DIR to an absolute directory}"
MAX_AGE_SECONDS=${MAX_AGE_SECONDS:-172800}
BACKUP_KIND=${BACKUP_KIND:-database}
[[ "$BACKUP_DIR" = /* && "$BACKUP_DIR" != / && -d "$BACKUP_DIR" ]] || { echo 'Invalid backup directory' >&2; exit 1; }
[[ "$MAX_AGE_SECONDS" =~ ^[1-9][0-9]{0,7}$ ]] || { echo 'Invalid maximum backup age' >&2; exit 1; }
case "$BACKUP_KIND" in database) pattern='*.sql.gpg';; configuration) pattern='*.tar.gpg';; *) echo 'Invalid backup kind' >&2; exit 1;; esac
mapfile -d '' candidates < <(find "$BACKUP_DIR" -maxdepth 1 -type f -name "$pattern" -printf '%T@ %p\0' | sort -zrn)
(( ${#candidates[@]} > 0 )) || { echo 'No completed encrypted backup found' >&2; exit 1; }
file=${candidates[0]#* }
manifest="$file.sha256"
[[ -f "$file" && ! -L "$file" && -f "$manifest" && ! -L "$manifest" ]] || { echo 'Backup or checksum missing' >&2; exit 1; }
[[ $(stat -c %s "$manifest") -le 256 ]] || { echo 'Invalid checksum file' >&2; exit 1; }
expected=$(<"$manifest")
[[ "$expected" =~ ^[A-Fa-f0-9]{64}$ ]] || { echo 'Invalid checksum file' >&2; exit 1; }
now=$(date +%s); modified=$(stat -c %Y "$file")
(( modified <= now + 300 )) || { echo 'Backup timestamp is in the future' >&2; exit 1; }
(( now - modified <= MAX_AGE_SECONDS )) || { echo 'Backup is older than the configured limit' >&2; exit 1; }
before=$(stat -c '%d:%i:%s:%Y:%y' "$file")
actual=$(sha256sum -- "$file" | awk '{print $1}')
after=$(stat -c '%d:%i:%s:%Y:%y' "$file")
[[ "$before" = "$after" ]] || { echo 'Backup changed during verification' >&2; exit 1; }
[[ "${expected,,}" = "$actual" ]] || { echo 'Backup checksum mismatch' >&2; exit 1; }
echo "Latest encrypted backup checksum verified: $file"
echo 'A matching checksum does not replace a restore test.'
