#!/usr/bin/env bash
set -Eeuo pipefail
root=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)
test_dir=$(mktemp -d "${TMPDIR:-/tmp}/bizopp-unit-test.XXXXXXXX")
units=(bizopp.service bizopp-backup.service bizopp-backup.timer bizopp-backup-check.service bizopp-backup-check.timer bizopp-config-backup.service bizopp-config-backup.timer bizopp-config-backup-check.service bizopp-config-backup-check.timer)
for unit in "${units[@]}"; do
 # Preserve unit syntax but substitute a local executable; actual paths require a target server.
 sed 's|^ExecStart=.*|ExecStart=/bin/true|' "$root/$unit" > "$test_dir/$unit"
 chmod 644 "$test_dir/$unit"
done
systemd-analyze verify "${units[@]/#/$test_dir/}"
echo 'systemd unit syntax checked with local executable placeholders.'
