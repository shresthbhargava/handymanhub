#!/bin/bash
# Restores an encrypted backup into a database.
#
#   ./scripts/restore.sh <backup> <target-database>
#
# <backup> is a local file (backups/hunarsetu-....sql.gz.enc) or an R2 key
# (db/hunarsetu-....sql.gz.enc), which is downloaded first.
#
# Restore drill (before onboarding, and every few weeks): restore into a
# scratch database such as `restore_drill`, compare row counts, drop it.
# Real restore into the live database: stop the backend first
# (`docker compose stop backend`) and pass --into-live as a third argument.
. "$(dirname "$0")/lib.sh"

backup="${1:?usage: restore.sh <backup file or R2 key> <target database> [--into-live]}"
target="${2:?usage: restore.sh <backup file or R2 key> <target database> [--into-live]}"
: "${BACKUP_PASSPHRASE:?set BACKUP_PASSPHRASE in .env}"

if [[ ! "$target" =~ ^[A-Za-z0-9_]+$ ]]; then
  echo "Database names may use letters, digits and _ only." >&2; exit 1
fi
if [ "$target" = "$MYSQL_DATABASE" ]; then
  if [ "${3:-}" != "--into-live" ]; then
    echo "Refusing to overwrite the live database without --into-live." >&2; exit 1
  fi
  if [ -n "$(compose ps --status running -q backend)" ]; then
    echo "Stop the backend first: docker compose stop backend" >&2; exit 1
  fi
fi

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

if [ -f "$backup" ]; then
  cp "$backup" "$work/backup.enc"
else
  log "downloading $backup from ${BACKUP_S3_BUCKET}"
  docker run --rm -v "$work:/work" \
    -e AWS_ACCESS_KEY_ID="$BACKUP_S3_ACCESS_KEY_ID" \
    -e AWS_SECRET_ACCESS_KEY="$BACKUP_S3_SECRET_ACCESS_KEY" \
    -e AWS_DEFAULT_REGION=auto \
    -e AWS_REQUEST_CHECKSUM_CALCULATION=when_required \
    -e AWS_RESPONSE_CHECKSUM_VALIDATION=when_required \
    amazon/aws-cli:latest \
    s3 cp "s3://${BACKUP_S3_BUCKET}/$backup" /work/backup.enc --endpoint-url "$MEDIA_S3_ENDPOINT" --only-show-errors
fi

log "restoring into ${target}"
mysql_root -e "DROP DATABASE IF EXISTS \`${target}\`; CREATE DATABASE \`${target}\`;"
openssl enc -d -aes-256-cbc -pbkdf2 -iter 200000 -pass env:BACKUP_PASSPHRASE < "$work/backup.enc" \
  | gunzip \
  | mysql_root "$target"

mysql_root -N -B -e "
  SELECT 'users', COUNT(*) FROM \`${target}\`.users UNION ALL
  SELECT 'evidence', COUNT(*) FROM \`${target}\`.evidence UNION ALL
  SELECT 'assessments', COUNT(*) FROM \`${target}\`.assessments UNION ALL
  SELECT 'audit_events', COUNT(*) FROM \`${target}\`.audit_events;" \
  | while read -r table rows; do log "  ${table}: ${rows} rows"; done

if [ "$target" = "$MYSQL_DATABASE" ]; then
  log "restored the live database. Next:"
  log "  1. ./scripts/grant-app-user.sh"
  log "  2. docker compose start backend"
  log "  3. Repeat every consent withdrawal made since this backup (docs/runbook.md, Backup and restore)."
else
  log "restored into scratch database ${target}. Compare the counts above with the live ones, then:"
  log "  docker compose exec -T mysql sh -c 'MYSQL_PWD=\"\$MYSQL_ROOT_PASSWORD\" mysql -uroot -e \"DROP DATABASE ${target}\"'"
fi
