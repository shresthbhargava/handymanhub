#!/bin/bash
# Nightly database backup: dump, compress, encrypt, upload to a separate R2 bucket.
# The VM's own disk is not a backup: if the VM is lost, so is anything on it.
# Photos are already in R2 and are not part of this dump.
# Cron (installed by setup-host.sh) runs it daily; run it by hand before upgrades.
#
# If BACKUP_PING_URL is set (a free healthchecks.io check, for example), each
# successful backup pings it and a failed one pings <url>/fail. The service
# emails you when a ping is missing, so backups can't stop without you knowing.
. "$(dirname "$0")/lib.sh"

: "${BACKUP_PASSPHRASE:?set BACKUP_PASSPHRASE in .env}"
: "${BACKUP_S3_BUCKET:?set BACKUP_S3_BUCKET in .env}"

heartbeat() {
  [ -n "${BACKUP_PING_URL:-}" ] || return 0
  curl -fsS -m 10 --retry 3 -o /dev/null "${BACKUP_PING_URL}$1" || log "could not reach BACKUP_PING_URL"
}
set -E   # let the ERR trap fire inside functions as well
trap 'log "backup FAILED"; heartbeat /fail' ERR
heartbeat /start

backup_dir="$VM_DIR/backups"
mkdir -p "$backup_dir"
chmod 700 "$backup_dir"
rm -f "$backup_dir"/*.part
name="hunarsetu-$(date -u +%Y%m%dT%H%M%SZ).sql.gz.enc"

log "dumping ${MYSQL_DATABASE}"
# --single-transaction gives a consistent snapshot without locking the app out
# (every table is InnoDB). It runs as the migration user, which can read every
# table, with the credentials the container already holds (MYSQL_USER and
# MYSQL_PASSWORD), so no password appears in the process list. --no-tablespaces
# because that user has no PROCESS privilege.
compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" exec mysqldump -u"$MYSQL_USER" \
    --single-transaction --routines --triggers --no-tablespaces "$MYSQL_DATABASE"' \
  | gzip -9 \
  | openssl enc -aes-256-cbc -pbkdf2 -iter 200000 -salt -pass env:BACKUP_PASSPHRASE \
  > "$backup_dir/$name.part"
mv "$backup_dir/$name.part" "$backup_dir/$name"
(cd "$backup_dir" && sha256sum "$name" > "$name.sha256")
log "wrote $name ($(du -h "$backup_dir/$name" | cut -f1))"

log "uploading to R2 bucket ${BACKUP_S3_BUCKET}"
# Keys are passed by name (-e VAR), so their values stay out of the process list.
export AWS_ACCESS_KEY_ID="$BACKUP_S3_ACCESS_KEY_ID" AWS_SECRET_ACCESS_KEY="$BACKUP_S3_SECRET_ACCESS_KEY"
for file in "$name" "$name.sha256"; do
  docker run --rm -v "$backup_dir:/backups:ro" \
    -e AWS_ACCESS_KEY_ID -e AWS_SECRET_ACCESS_KEY \
    -e AWS_DEFAULT_REGION=auto \
    -e AWS_REQUEST_CHECKSUM_CALCULATION=when_required \
    -e AWS_RESPONSE_CHECKSUM_VALIDATION=when_required \
    amazon/aws-cli:latest \
    s3 cp "/backups/$file" "s3://${BACKUP_S3_BUCKET}/db/$file" --endpoint-url "$MEDIA_S3_ENDPOINT" --only-show-errors
done

find "$backup_dir" -name 'hunarsetu-*.sql.gz.enc*' -mtime +"${BACKUP_KEEP_DAYS:-7}" -delete
heartbeat ""
log "backup done"
