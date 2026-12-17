#!/usr/bin/env bash
set -Eeuo pipefail
umask 077
: "${BACKUP_DIR:?Set BACKUP_DIR to an absolute protected directory}"
: "${GNUPGHOME:?Set GNUPGHOME to the backup public-key keyring directory}"
: "${BACKUP_GPG_RECIPIENT:?Set BACKUP_GPG_RECIPIENT to a verified full key fingerprint}"
APP_ENV=${APP_ENV:-/etc/bizopp/app.env}
MODEL_CONFIG=${MODEL_CONFIG:-/var/lib/bizopp/data/deepseek.properties}
[[ "$BACKUP_DIR" = /* && "$BACKUP_DIR" != / ]] || { echo 'Invalid backup directory' >&2; exit 1; }
[[ "$GNUPGHOME" = /* && -d "$GNUPGHOME" ]] || { echo 'Public-key keyring directory missing' >&2; exit 1; }
[[ "$BACKUP_GPG_RECIPIENT" =~ ^([A-Fa-f0-9]{40}|[A-Fa-f0-9]{64})$ ]] || { echo 'A full GPG fingerprint is required' >&2; exit 1; }
[[ "$APP_ENV" = /* && "${APP_ENV##*/}" = app.env && -f "$APP_ENV" && ! -L "$APP_ENV" && -s "$APP_ENV" ]] || { echo 'Application environment file missing or unsafe' >&2; exit 1; }
[[ "$MODEL_CONFIG" = /* && "${MODEL_CONFIG##*/}" = deepseek.properties && ! -L "$MODEL_CONFIG" ]] || { echo 'Model config path is unsafe' >&2; exit 1; }
[[ $(stat -c %s "$APP_ENV") -le 1048576 ]] || { echo 'Application environment file is too large' >&2; exit 1; }
files=(-C "$(dirname -- "$APP_ENV")" app.env)
if [[ -e "$MODEL_CONFIG" ]]; then
 [[ -f "$MODEL_CONFIG" && $(stat -c %s "$MODEL_CONFIG") -le 1048576 ]] || { echo 'Model config is unsafe or too large' >&2; exit 1; }
 files+=(-C "$(dirname -- "$MODEL_CONFIG")" deepseek.properties)
fi
mkdir -p -- "$BACKUP_DIR"
exec 9>"$BACKUP_DIR/.config-backup.lock"
flock -n 9 || { echo 'Another configuration backup is running' >&2; exit 1; }
tmp=$(mktemp "$BACKUP_DIR/bizopp-config-$(date -u +%Y%m%dT%H%M%SZ)-XXXXXXXX.tar.gpg.partial")
manifest_tmp="${tmp}.sha256.partial"
cleanup(){ rm -f -- "$tmp" "$manifest_tmp"; }
trap cleanup EXIT
# Only a separately verified full recipient fingerprint is trusted; no private key is needed here.
tar --format=posix -cf - "${files[@]}" |
 gpg --no-options --homedir "$GNUPGHOME" --batch --no-tty --no-auto-key-locate --no-auto-key-retrieve --no-encrypt-to --trust-model always --recipient "$BACKUP_GPG_RECIPIENT" --encrypt > "$tmp"
[[ -s "$tmp" ]] || { echo 'Empty encrypted backup' >&2; exit 1; }
sha256sum -- "$tmp" | awk '{print $1}' > "$manifest_tmp"
[[ $(wc -c < "$manifest_tmp") -eq 65 ]] || { echo 'Hash calculation failed' >&2; exit 1; }
final=${tmp%.partial}
ln -- "$manifest_tmp" "$final.sha256"
ln -- "$tmp" "$final"
echo "Encrypted configuration backup complete: $final"
