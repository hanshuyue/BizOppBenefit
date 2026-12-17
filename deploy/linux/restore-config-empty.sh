#!/usr/bin/env bash
set -Eeuo pipefail
umask 077
: "${BACKUP_FILE:?Set BACKUP_FILE to a trusted encrypted configuration backup}"
: "${DESTINATION_DIR:?Set DESTINATION_DIR to a separate empty private directory}"
: "${GNUPGHOME:?Set GNUPGHOME to the recovery keyring directory}"
: "${RESTORE_CONFIRM:?Set RESTORE_CONFIRM to RESTORE_CONFIG_TO_EMPTY_DIRECTORY}"
[[ "$RESTORE_CONFIRM" = RESTORE_CONFIG_TO_EMPTY_DIRECTORY ]] || { echo 'Explicit restore confirmation is required' >&2; exit 1; }
[[ "$BACKUP_FILE" = /* && "$BACKUP_FILE" = *.tar.gpg && -f "$BACKUP_FILE" && ! -L "$BACKUP_FILE" && -f "$BACKUP_FILE.sha256" && ! -L "$BACKUP_FILE.sha256" ]] || { echo 'Encrypted configuration backup and checksum required' >&2; exit 1; }
[[ "$GNUPGHOME" = /* && -d "$GNUPGHOME" ]] || { echo 'Recovery keyring directory missing' >&2; exit 1; }
[[ "$DESTINATION_DIR" = /* && -d "$DESTINATION_DIR" && ! -L "$DESTINATION_DIR" ]] || { echo 'A separate existing directory is required' >&2; exit 1; }
destination=$(realpath -e -- "$DESTINATION_DIR")
case "$destination" in /etc/bizopp|/etc/bizopp/*|/var/lib/bizopp|/var/lib/bizopp/*) echo 'Live application directories are forbidden' >&2; exit 1;; esac
[[ $(stat -c %u "$destination") = $(id -u) && $(stat -c %a "$destination") = 700 ]] || { echo 'Destination must be owned by the current user with mode 700' >&2; exit 1; }
[[ -d /dev/shm && $(stat -f -c %T /dev/shm) = tmpfs ]] || { echo 'A tmpfs /dev/shm is required for temporary plaintext' >&2; exit 1; }
expected=$(<"$BACKUP_FILE.sha256")
[[ "$expected" =~ ^[A-Fa-f0-9]{64}$ ]] || { echo 'Invalid checksum file' >&2; exit 1; }
work=$(mktemp -d /dev/shm/bizopp-config-restore.XXXXXXXX)
cleanup(){ rm -f -- "$work/config.tar.gpg" "$work/config.tar"; rmdir -- "$work"; }
trap cleanup EXIT
cp -- "$BACKUP_FILE" "$work/config.tar.gpg"
actual=$(sha256sum -- "$work/config.tar.gpg" | awk '{print $1}')
[[ "${expected,,}" = "$actual" ]] || { echo 'Backup checksum mismatch' >&2; exit 1; }
gpg --no-options --homedir "$GNUPGHOME" --batch --no-tty --no-auto-key-retrieve --decrypt "$work/config.tar.gpg" > "$work/config.tar"
[[ -s "$work/config.tar" && $(stat -c %s "$work/config.tar") -le 3145728 ]] || { echo 'Invalid configuration archive size' >&2; exit 1; }
python3 - "$work/config.tar" "$destination" <<'PY'
import os, sys, tarfile
archive, destination = sys.argv[1:]
allowed = {'app.env', 'deepseek.properties'}
contents = {}
with tarfile.open(archive, 'r:') as source:
    for entry in source:
        if entry.name not in allowed or entry.name in contents or not entry.isfile() or entry.size > 1048576:
            raise ValueError('Unsafe configuration archive entry')
        file = source.extractfile(entry)
        if file is None:
            raise ValueError('Unreadable configuration archive entry')
        value = file.read(1048577)
        if len(value) != entry.size:
            raise ValueError('Invalid configuration archive entry length')
        contents[entry.name] = value
if 'app.env' not in contents or not contents['app.env']:
    raise ValueError('Application configuration is missing or empty')
directory = os.open(destination, os.O_RDONLY | os.O_DIRECTORY | os.O_NOFOLLOW)
try:
    if os.listdir(directory):
        raise ValueError('Destination must be completely empty')
    for name, value in contents.items():
        descriptor = os.open(name, os.O_WRONLY | os.O_CREAT | os.O_EXCL | os.O_NOFOLLOW, 0o600, dir_fd=directory)
        with os.fdopen(descriptor, 'wb') as output:
            output.write(value)
            output.flush()
            os.fsync(output.fileno())
finally:
    os.close(directory)
PY
echo 'Configuration restored to an isolated directory; validate before use.'
