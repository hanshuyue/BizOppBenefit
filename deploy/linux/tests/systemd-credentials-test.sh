#!/usr/bin/env bash
set -Eeuo pipefail
root=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)
: "${XDG_RUNTIME_DIR:?A user systemd runtime directory is required}"
test_dir=$(mktemp -d "$XDG_RUNTIME_DIR/bizopp-systemd-test.XXXXXXXX")
mkdir -m 700 "$test_dir/private" "$test_dir/public" "$test_dir/config" "$test_dir/backup" "$test_dir/restored"
printf '%s\n' 'synthetic application configuration' > "$test_dir/config/app.env"
printf '%s\n' 'synthetic model configuration' > "$test_dir/config/deepseek.properties"
gpg --no-options --homedir "$test_dir/private" --batch --pinentry-mode loopback --passphrase '' --quick-generate-key 'Synthetic Credential Test <synthetic@example.invalid>' rsa2048 encrypt 1d
fingerprint=$(gpg --no-options --homedir "$test_dir/private" --batch --with-colons --list-keys | awk -F: '$1=="fpr" {print $10;exit}')
[[ "$fingerprint" =~ ^[A-F0-9]{40}$ ]]
gpg --no-options --homedir "$test_dir/private" --batch --export "$fingerprint" | gpg --no-options --homedir "$test_dir/public" --batch --import
unit="bizopp-credentials-test-$(basename "$test_dir" | tr -cd 'A-Za-z0-9-')"
systemd-run --user --wait --pipe --unit="$unit" \
 --property="LoadCredential=app.env:$test_dir/config/app.env" \
 --property="LoadCredential=deepseek.properties:$test_dir/config/deepseek.properties" \
 --property=NoNewPrivileges=true --property=PrivateTmp=true --property=ProtectSystem=strict \
 --property="ReadWritePaths=$test_dir/backup $test_dir/public" \
 --setenv="BACKUP_DIR=$test_dir/backup" --setenv="GNUPGHOME=$test_dir/public" --setenv="BACKUP_GPG_RECIPIENT=$fingerprint" \
 /usr/bin/bash "$root/backup-config-from-credentials.sh"
mapfile -d '' backups < <(find "$test_dir/backup" -maxdepth 1 -type f -name '*.tar.gpg' -print0)
[[ ${#backups[@]} -eq 1 ]]
GNUPGHOME="$test_dir/private" BACKUP_FILE="${backups[0]}" DESTINATION_DIR="$test_dir/restored" RESTORE_CONFIRM=RESTORE_CONFIG_TO_EMPTY_DIRECTORY bash "$root/restore-config-empty.sh"
cmp "$test_dir/config/app.env" "$test_dir/restored/app.env"
cmp "$test_dir/config/deepseek.properties" "$test_dir/restored/deepseek.properties"
echo 'Synthetic systemd credential delivery and encrypted configuration recovery passed.'
