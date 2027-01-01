#!/bin/bash
# Restores an encrypted backup into a database.
#
#   ./scripts/restore.sh <backup> <target-database> [--into-live]
#
# <backup> is a local file (backups/hunarsetu-....sql.gz.enc), or a name under
# db/ off-site (db/hunarsetu-....sql.gz.enc): from the rclone remote when
# BACKUP_RCLONE_REMOTE is set (home), otherwise from the S3 backup bucket, R2 or AWS (VM).
# Photos (home set-up) are restored separately; see docs/deploy-home.md.
#
# Restore drill (before onboarding, and every few weeks): restore into a
# scratch database such as `restore_drill`, compare row counts, drop it.
# Real restore into the live database: stop the backend first
# (`docker compose stop backend`) and pass --into-live. The live database is
# dumped to backups/ first, and is only replaced once the backup has been
# decrypted and checked to be complete.
. "$(dirname "$0")/lib.sh"

usage="usage: restore.sh <backup file or S3 key> <target database> [--into-live]"
backup="${1:?$usage}"
target="${2:?$usage}"
: "${BACKUP_PASSPHRASE:?set BACKUP_PASSPHRASE in .env}"

if [[ ! "$target" =~ ^[A-Za-z0-9_]+$ ]]; then
  echo "Database names may use letters, digits and _ only." >&2; exit 1
fi
live=0
if [ "$target" = "$MYSQL_DATABASE" ]; then
  if [ "${3:-}" != "--into-live" ]; then
    echo "Refusing to overwrite the live database without --into-live." >&2; exit 1
  fi
  # Running, restarting or paused all count: only a stopped backend is safe.
  state=$(docker compose ps -a backend --format '{{.State}}' 2>/dev/null || true)
  if [ -n "$state" ] && [ "$state" != "exited" ]; then
    echo "Stop the backend first (it is $state): docker compose stop backend" >&2; exit 1
  fi
  live=1
fi

# Decrypted personal data stays inside backups/ (mode 700), and is removed on any exit.
mkdir -p "$VM_DIR/backups" && chmod 700 "$VM_DIR/backups"
work=$(mktemp -d -p "$VM_DIR/backups" restore.XXXXXX)
trap 'rm -rf "$work"' EXIT

if [ -f "$backup" ]; then
  cp "$backup" "$work/backup.enc"
elif [ -n "${BACKUP_RCLONE_REMOTE:-}" ]; then
  log "downloading $backup from ${BACKUP_RCLONE_REMOTE}"
  rclone_run copyto "${BACKUP_RCLONE_REMOTE}${backup}" "/backups/$(basename "$work")/backup.enc" -q
else
  log "downloading $backup from ${BACKUP_S3_BUCKET}"
  export AWS_ACCESS_KEY_ID="$BACKUP_S3_ACCESS_KEY_ID" AWS_SECRET_ACCESS_KEY="$BACKUP_S3_SECRET_ACCESS_KEY"
  docker run --rm -v "$work:/work" \
    -e AWS_ACCESS_KEY_ID -e AWS_SECRET_ACCESS_KEY \
    -e AWS_DEFAULT_REGION="${MEDIA_S3_REGION:-auto}" \
    -e AWS_REQUEST_CHECKSUM_CALCULATION=when_required \
    -e AWS_RESPONSE_CHECKSUM_VALIDATION=when_required \
    amazon/aws-cli:latest \
    s3 cp "s3://${BACKUP_S3_BUCKET}/$backup" /work/backup.enc --endpoint-url "$MEDIA_S3_ENDPOINT" --only-show-errors
fi

# Decrypt and decompress completely before touching any database. A wrong
# passphrase, a corrupt download or a cut-off file stops here.
log "decrypting and checking the backup"
if ! openssl enc -d -aes-256-cbc -pbkdf2 -iter 200000 -pass env:BACKUP_PASSPHRASE \
       < "$work/backup.enc" > "$work/dump.sql.gz" 2>"$work/openssl.err"; then
  echo "Could not decrypt the backup (wrong BACKUP_PASSPHRASE, or a damaged file)." >&2; exit 1
fi
if ! gunzip -t "$work/dump.sql.gz" 2>/dev/null; then
  echo "The backup decrypts but is not a complete gzip file: it is damaged or cut off." >&2; exit 1
fi
gunzip "$work/dump.sql.gz"
if ! tail -n 1 "$work/dump.sql" | grep -q '^-- Dump completed'; then
  echo "The dump inside the backup is incomplete (no 'Dump completed' line)." >&2; exit 1
fi

if [ "$live" = 1 ]; then
  safety="$VM_DIR/backups/before-restore-$(date -u +%Y%m%dT%H%M%SZ).sql.gz"
  mkdir -p "$VM_DIR/backups"
  log "saving the current live database first: $safety"
  compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" exec mysqldump -u"$MYSQL_USER" \
      --single-transaction --routines --triggers --no-tablespaces "$MYSQL_DATABASE"' \
    | gzip -9 > "$safety"
  chmod 600 "$safety"
fi

log "restoring into ${target}"
if [ "$live" = 1 ]; then
  # If loading fails part-way, say exactly how to put the old database back.
  trap 'echo "The restore failed part-way. To put back the database as it was before:" >&2
        echo "  docker compose exec -T mysql sh -c '"'"'MYSQL_PWD=\"\$MYSQL_ROOT_PASSWORD\" mysql -uroot -e \"DROP DATABASE IF EXISTS ${target}; CREATE DATABASE ${target}\"'"'"'" >&2
        echo "  gunzip -c ${safety} | docker compose exec -T mysql sh -c '"'"'MYSQL_PWD=\"\$MYSQL_ROOT_PASSWORD\" mysql -uroot ${target}'"'"'" >&2
        echo "  then ./scripts/grant-app-user.sh and docker compose start backend" >&2' ERR
fi
mysql_root -e "DROP DATABASE IF EXISTS \`${target}\`; CREATE DATABASE \`${target}\`;"
mysql_root "$target" < "$work/dump.sql"
trap - ERR

mysql_root -N -B -e "
  SELECT 'users', COUNT(*) FROM \`${target}\`.users UNION ALL
  SELECT 'evidence', COUNT(*) FROM \`${target}\`.evidence UNION ALL
  SELECT 'assessments', COUNT(*) FROM \`${target}\`.assessments UNION ALL
  SELECT 'audit_events', COUNT(*) FROM \`${target}\`.audit_events;" \
  | while read -r table rows; do log "  ${table}: ${rows} rows"; done

if [ "$live" = 1 ]; then
  log "restored the live database. Next:"
  log "  1. ./scripts/grant-app-user.sh"
  log "  2. docker compose start backend"
  log "  3. Repeat every consent withdrawal made since this backup (docs/runbook.md, Backup and restore)."
  log "  The database as it was before the restore is in ${safety}; delete it once you are sure."
else
  log "restored into scratch database ${target}. Compare the counts above with the live ones, then:"
  log "  docker compose exec -T mysql sh -c 'MYSQL_PWD=\"\$MYSQL_ROOT_PASSWORD\" mysql -uroot -e \"DROP DATABASE ${target}\"'"
fi
