#!/bin/bash
# Builds and (re)starts the stack, safely, in this order:
#   1. pull the latest main (skip with --no-pull)
#   2. build the backend image
#   3. start MySQL and wait for it
#   4. start the backend: Flyway migrates as the migration user
#   5. grant the app user access to every table (new ones too)
#   6. wait until the backend is healthy, then start Caddy
# Run it for the first install and for every update:  ./scripts/deploy.sh
# Options: --no-pull (deploy the checkout as it is), --no-build (use the
# hunarsetu-backend:latest image already on this machine).
. "$(dirname "$0")/lib.sh"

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
  log "building the backend image (a few minutes the first time)"
  compose build backend
fi

log "starting MySQL"
compose up -d mysql
wait_for 180 sh -c 'docker compose ps mysql --format "{{.Health}}" | grep -q healthy' \
  || { echo "MySQL did not become healthy; see: docker compose logs mysql" >&2; exit 1; }

expected=$(find "$REPO_DIR/src/main/resources/db/migration" -name 'V*.sql' | wc -l)
migrated() {
  mysql_root -N -B -e "SELECT COUNT(*) FROM \`${MYSQL_DATABASE}\`.flyway_schema_history
                       WHERE success = 1 AND version IS NOT NULL" 2>/dev/null
}
failed_migrations() {
  mysql_root -N -B -e "SELECT COUNT(*) FROM \`${MYSQL_DATABASE}\`.flyway_schema_history
                       WHERE success = 0" 2>/dev/null || echo 0
}

log "starting the backend; Flyway applies any new migrations ($expected in this release)"
compose up -d --no-build backend
# On a first install the backend migrates, then stops because the app user has
# no grants yet. Docker restarts it; once granted, it starts normally.
waited=0
until [ "$(migrated || echo 0)" -ge "$expected" ]; do
  if [ "$(failed_migrations)" -gt 0 ]; then
    echo "A migration failed. Fix it before anything else; see: docker compose logs backend" >&2
    exit 1
  fi
  if [ "$waited" -ge 300 ]; then
    echo "Migrations did not finish in 5 minutes; see: docker compose logs backend" >&2
    exit 1
  fi
  sleep 5; waited=$((waited + 5))
done
log "migrations done ($expected applied)"

"$VM_DIR/scripts/grant-app-user.sh"

log "waiting for the backend to be healthy"
compose restart backend >/dev/null
wait_for 300 sh -c 'docker compose ps backend --format "{{.Health}}" | grep -q healthy' \
  || { echo "The backend is not healthy; see: docker compose logs backend" >&2; exit 1; }

log "starting Caddy (HTTPS for ${API_DOMAIN})"
compose up -d --no-build caddy

log "done. Check from anywhere:  curl https://${API_DOMAIN}/actuator/health"
