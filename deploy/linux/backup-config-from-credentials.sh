#!/usr/bin/env bash
set -Eeuo pipefail
: "${CREDENTIALS_DIRECTORY:?systemd credentials directory is required}"
export APP_ENV="$CREDENTIALS_DIRECTORY/app.env"
export MODEL_CONFIG="$CREDENTIALS_DIRECTORY/deepseek.properties"
script_dir=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
exec "$script_dir/backup-config.sh"
