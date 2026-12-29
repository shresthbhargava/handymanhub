#!/bin/bash
# Builds and (re)starts the stack, safely, in this order:
#   1. pull the latest main (skip with --no-pull)
#   2. update MySQL and Caddy images, build the backend on a fresh base image
#   3. start MySQL and wait for it
#   4. start the backend: Flyway migrates as the migration user
#   5. grant the app user access to every table (new ones too)
#   6. wait until the backend is healthy, then start Caddy
# Run it for the first install and for every update:  ./scripts/deploy.sh
# Options: --no-pull (deploy the checkout as it is), --no-build (use the
# hunarsetu-backend:latest image already on this machine, e.g. after editing .env).
. "$(dirname "$0")/lib.sh"

# Read once: a broken .env fails here, with compose's own message.
services=$(compose config --services) || exit 1
has() { grep -qx "$1" <<<"$services"; }

if ! has tailscale && [ -z "${ACME_EMAIL:-}" ]; then
  echo "Set ACME_EMAIL in .env: Caddy needs it to get the HTTPS certificate." >&2
  exit 1
fi

pull=1; build=1
for arg in "$@"; do
  case "$arg" in
    --no-pull) pull=0 ;;
    --no-build) build=0 ;;
    *) echo "unknown option: $arg" >&2; exit 1 ;;
  esac
done

if [ "$pull" = 1 ]; then
  log "pulling the latest code"
  git -C "$REPO_DIR" pull --ff-only
fi

if [ "$build" = 1 ]; then
  log "updating base images (security fixes)"
  # Garage is pinned to a version in docker-compose.home.yml and only changes
  # when you change that tag (docs/deploy-home.md, Upgrading Garage).
  compose pull --quiet mysql caddy $(has tailscale && echo tailscale) $(has garage && echo garage)
  docker pull -q amazon/aws-cli:latest >/dev/null
  if has garage; then docker pull -q rclone/rclone:1 >/dev/null; fi
  log "building the backend image on a fresh base image (a few minutes the first time)"
  compose build --pull backend
  # The image this build replaced is now unused; don't let old ones fill the disk.
  docker image prune -f >/dev/null
elif ! docker image inspect hunarsetu-backend:latest >/dev/null 2>&1; then
  echo "--no-build, but there is no hunarsetu-backend:latest image yet: run without --no-build." >&2
  exit 1
fi

log "starting MySQL"
compose up -d mysql
wait_for 180 is_healthy mysql \
  || { echo "MySQL is not healthy ($(health_of mysql)); see: docker compose logs mysql" >&2; exit 1; }

# Home set-up only: local photo storage (Garage) must be ready before the backend.
if has garage; then
  log "starting photo storage (Garage)"
  compose up -d garage
  wait_for 120 is_healthy garage \
    || { echo "Garage is not healthy ($(health_of garage)); see: docker compose logs garage" >&2; exit 1; }
  "$VM_DIR/scripts/garage-init.sh"
fi

# The migrations this image carries, counted inside the image, not in the
# checkout, which can differ after a pull with --no-build.
expected=$(docker run --rm --entrypoint sh hunarsetu-backend:latest -c \
  'unzip -l app.jar | grep -cE "BOOT-INF/classes/db/migration/V[^/]*\.sql$"') || expected=0
if [ "$expected" -lt 1 ]; then
  echo "Could not find the database migrations inside hunarsetu-backend:latest; is it the right image?" >&2
  exit 1
fi
migrated() {
  mysql_root -N -B -e "SELECT COUNT(*) FROM \`${MYSQL_DATABASE}\`.flyway_schema_history
                       WHERE success = 1 AND type <> 'BASELINE' AND version IS NOT NULL" 2>/dev/null || true
}
failed_migrations() {
  mysql_root -N -B -e "SELECT COUNT(*) FROM \`${MYSQL_DATABASE}\`.flyway_schema_history
                       WHERE success = 0" 2>/dev/null || echo 0
}
show_backend_logs() { compose logs --tail=40 backend >&2 || true; }

before=$(migrated); before=${before:-0}
log "starting the backend; Flyway applies any new migrations ($expected in this image, $before already applied)"
compose up -d --no-build backend
# On a first install the backend migrates, then stops because the app user has
# no grants yet. Docker restarts it; once granted, it starts normally.
waited=0
while :; do
  done_count=$(migrated); done_count=${done_count:-0}
  [ "$done_count" -ge "$expected" ] && break
  if [ "$(failed_migrations)" -gt 0 ]; then
    echo "A migration failed. Fix it before anything else. Last backend log lines:" >&2
    show_backend_logs; exit 1
  fi
  if [ "$waited" -ge 300 ]; then
    echo "Only $done_count of $expected migrations applied after 5 minutes. Last backend log lines:" >&2
    show_backend_logs; exit 1
  fi
  sleep 5; waited=$((waited + 5))
done
log "migrations done ($expected applied)"

"$VM_DIR/scripts/grant-app-user.sh"

log "waiting for the backend to be healthy"
# A backend that stopped for lack of grants (first install, or a release with a
# new table) restarts by itself; give it a minute, then restart it ourselves.
if ! wait_for 60 is_healthy backend; then
  compose restart backend >/dev/null
  wait_for 300 is_healthy backend \
    || { echo "The backend is not healthy ($(health_of backend)). Last log lines:" >&2; show_backend_logs; exit 1; }
fi

log "starting the front door (Caddy$(has tailscale && echo ' and Tailscale Funnel' || true))"
compose up -d --no-build

log "done. Check from anywhere:  curl https://${API_DOMAIN}/actuator/health"
log "then do the pilot switches check (docs/runbook.md, after every deploy). The backend logged:"
compose logs backend 2>/dev/null | grep 'Pilot switches' | tail -n 1 || echo "  (no 'Pilot switches' line yet: see docker compose logs backend)"
