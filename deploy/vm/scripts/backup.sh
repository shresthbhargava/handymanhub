#!/bin/bash
# Nightly database backup: dump, compress, encrypt, upload to a separate R2 bucket.
# The VM's own disk is not a backup: if the VM is lost, so is anything on it.
# Photos are already in R2 and are not part of this dump.
# Cron (installed by setup-host.sh) runs it daily; run it by hand before upgrades.
. "$(dirname "$0")/lib.sh"

: "${BACKUP_PASSPHRASE:?set BACKUP_PASSPHRASE in .env}"
: "${BACKUP_S3_BUCKET:?set BACKUP_S3_BUCKET in .env}"

backup_dir="$VM_DIR/backups"
mkdir -p "$backup_dir"
chmod 700 "$backup_dir"
name="hunarsetu-$(date -u +%Y%m%dT%H%M%SZ).sql.gz.enc"

log "dumping ${MYSQL_DATABASE}"
# --single-transaction gives a consistent snapshot without locking the app out.
# Runs as the migration user, which can read every table; --no-tablespaces
# because that user has no PROCESS privilege.
compose exec -T -e MYSQL_PWD="$MYSQL_MIGRATION_PASSWORD" mysql \
  mysqldump -u"$MYSQL_MIGRATION_USER" --single-transaction --routines --triggers \
  --no-tablespaces "$MYSQL_DATABASE" \
  | gzip -9 \
  | openssl enc -aes-256-cbc -pbkdf2 -iter 200000 -salt -pass env:BACKUP_PASSPHRASE \
  > "$backup_dir/$name.part"
mv "$backup_dir/$name.part" "$backup_dir/$name"
log "wrote $name ($(du -h "$backup_dir/$name" | cut -f1))"

log "uploading to R2 bucket ${BACKUP_S3_BUCKET}"
docker run --rm \
  -v "$backup_dir:/backups:ro" \
  -e AWS_ACCESS_KEY_ID="$BACKUP_S3_ACCESS_KEY_ID" \
  -e AWS_SECRET_ACCESS_KEY="$BACKUP_S3_SECRET_ACCESS_KEY" \
  -e AWS_DEFAULT_REGION=auto \
  -e AWS_REQUEST_CHECKSUM_CALCULATION=when_required \
  -e AWS_RESPONSE_CHECKSUM_VALIDATION=when_required \
  amazon/aws-cli:latest \
  s3 cp "/backups/$name" "s3://${BACKUP_S3_BUCKET}/db/$name" --endpoint-url "$MEDIA_S3_ENDPOINT" --only-show-errors

find "$backup_dir" -name 'hunarsetu-*.sql.gz.enc' -mtime +"${BACKUP_KEEP_DAYS:-7}" -delete
log "backup done"
