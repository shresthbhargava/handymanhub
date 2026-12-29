# Shared helpers for the deploy/vm scripts. Sourced, not run.
set -euo pipefail

VM_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
REPO_DIR="$(cd "$VM_DIR/../.." && pwd)"
cd "$VM_DIR"

if [ ! -f .env ]; then
  echo "deploy/vm/.env is missing: copy .env.example to .env and fill it in." >&2
  exit 1
fi
# .env is read by bash: keep values to letters, digits and - _ . : / @ +
# (openssl rand -hex 32 gives exactly that), or put a value in single quotes.
set -a
# shellcheck disable=SC1091
. ./.env
set +a

compose() { docker compose "$@"; }

# Runs SQL as MySQL root inside the container, using the password the container
# already holds, so it never appears on a command line where `ps` would show it.
mysql_root() {
  compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot "$@"' sh "$@"
}

# The backend's health as Docker reports it: healthy, unhealthy, starting or empty.
health_of() { docker compose ps "$1" --format '{{.Health}}' 2>/dev/null; }
is_healthy() { [ "$(health_of "$1")" = "healthy" ]; }

# Runs rclone in a container, with the rclone config made by `rclone config`
# (deploy/vm/rclone/rclone.conf) and a "garage:" remote for the photo bucket.
# - The garage: remote uses the read-only backup key, unless GARAGE_ACCESS=write
#   (only restore-photos.sh needs to write).
# - It runs as your user, so rclone.conf stays yours (and private: mode 600).
# - Deletions skip Google Drive's trash: backup.sh keeps its own 30-day copy of
#   deleted photos, and a consent withdrawal must not linger a further 30 days.
# Keys go by name, so they stay out of the process list.
rclone_run() {
  mkdir -p "$VM_DIR/rclone" "$VM_DIR/backups"
  if [ "${GARAGE_ACCESS:-read}" = write ]; then
    export RCLONE_CONFIG_GARAGE_ACCESS_KEY_ID="${GARAGE_KEY_ID:-}" \
           RCLONE_CONFIG_GARAGE_SECRET_ACCESS_KEY="${GARAGE_SECRET_KEY:-}"
  else
    export RCLONE_CONFIG_GARAGE_ACCESS_KEY_ID="${GARAGE_BACKUP_KEY_ID:-}" \
           RCLONE_CONFIG_GARAGE_SECRET_ACCESS_KEY="${GARAGE_BACKUP_SECRET_KEY:-}"
  fi
  docker run --rm --network "${COMPOSE_PROJECT_NAME:-hunarsetu}_default" \
    --user "$(id -u):$(id -g)" -e XDG_CACHE_HOME=/tmp/rclone-cache \
    -v "$VM_DIR/rclone:/config/rclone" -v "$VM_DIR/backups:/backups" \
    -e RCLONE_DRIVE_USE_TRASH=false \
    -e RCLONE_CONFIG_GARAGE_TYPE=s3 -e RCLONE_CONFIG_GARAGE_PROVIDER=Other \
    -e RCLONE_CONFIG_GARAGE_ENDPOINT=http://garage:3900 -e RCLONE_CONFIG_GARAGE_REGION=garage \
    -e RCLONE_CONFIG_GARAGE_ACCESS_KEY_ID -e RCLONE_CONFIG_GARAGE_SECRET_ACCESS_KEY \
    rclone/rclone:1 "$@"
}

log() { printf '%s %s\n' "$(date -u +%Y-%m-%dT%H:%M:%SZ)" "$*"; }

# Waits until a command succeeds, or gives up after $1 seconds.
wait_for() {
  local timeout="$1"; shift
  local waited=0
  until "$@" >/dev/null 2>&1; do
    if [ "$waited" -ge "$timeout" ]; then return 1; fi
    sleep 5; waited=$((waited + 5))
  done
}
