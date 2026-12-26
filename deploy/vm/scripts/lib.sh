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
