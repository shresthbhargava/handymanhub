#!/bin/bash
# Nightly backup: dump the database, compress, encrypt, copy it off this machine.
# This machine's own disk is not a backup: if it is lost, so is anything on it.
#   VM set-up:   to a separate R2 bucket (BACKUP_S3_BUCKET). Photos are in R2 already.
#   Home set-up: to an encrypted rclone remote such as Google Drive
#                (BACKUP_RCLONE_REMOTE), together with every photo from Garage.
# Cron (installed by setup-host.sh) runs it daily; run it by hand before upgrades.
#
# If BACKUP_PING_URL is set (a free healthchecks.io check, for example), each
# successful backup pings it and a failed one pings <url>/fail. The service
# emails you when a ping is missing, so backups can't stop without you knowing.
. "$(dirname "$0")/lib.sh"

: "${BACKUP_PASSPHRASE:?set BACKUP_PASSPHRASE in .env}"
if [ -z "${BACKUP_S3_BUCKET:-}" ] && [ -z "${BACKUP_RCLONE_REMOTE:-}" ]; then
  echo "Set BACKUP_S3_BUCKET (VM) or BACKUP_RCLONE_REMOTE (home) in .env." >&2; exit 1
fi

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

if [ -n "${BACKUP_S3_BUCKET:-}" ]; then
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
fi

if [ -n "${BACKUP_RCLONE_REMOTE:-}" ]; then
  remote="$BACKUP_RCLONE_REMOTE"
  log "copying the database backup to ${remote}db/"
  rclone_run copy "/backups/$name" "${remote}db/" -q
  rclone_run copy "/backups/$name.sha256" "${remote}db/" -q
  # Off-site database backups older than 30 days are removed, like R2's lifecycle rule.
  rclone_run delete "${remote}db/" --min-age 30d -q

  bucket="${MEDIA_S3_BUCKET:-hunarsetu-evidence}"
  # Guard: a photo store that comes back empty or much smaller (a lost Docker
  # volume, a reset Docker Desktop) must not make the off-site copy follow it.
  here=$(rclone_run lsf -R --files-only "garage:${bucket}" | wc -l)
  # No off-site folder yet (first backup) counts as 0.
  there=$(rclone_run lsf -R --files-only "${remote}photos/" 2>/dev/null | wc -l) || true
  dropped=$(( there - here ))
  suspicious=0
  if [ "$there" -gt 0 ] && [ "$here" -eq 0 ]; then suspicious=1; fi                                      # emptied
  if [ "$dropped" -gt 5 ] && [ $(( dropped * 10 )) -gt "$there" ]; then suspicious=1; fi   # >10% and >5 gone
  if [ "$suspicious" = 1 ]; then
    echo "Garage has $here photos but the off-site copy has $there: refusing to sync." >&2
    echo "If photos really were lost here, restore them: ./scripts/restore-photos.sh" >&2
    false
  fi

  log "syncing $here photos from Garage to ${remote}photos/"
  # A photo deleted here (for example after a consent withdrawal) is moved to
  # photos-deleted/<date>/ off-site; --max-delete is a second brake.
  rclone_run sync "garage:${bucket}" "${remote}photos/" \
    --backup-dir "${remote}photos-deleted/$(date -u +%Y%m%d)" --max-delete 20 -q

  # Purge whole photos-deleted/<date>/ folders once that date is 30 days past.
  # (By folder name, the day of deletion; a file's own time is its upload time.)
  cutoff=$(date -u -d '30 days ago' +%Y%m%d)
  rclone_run mkdir "${remote}photos-deleted"
  for day in $(rclone_run lsf --dirs-only "${remote}photos-deleted/" | tr -d '/'); do
    if [[ "$day" =~ ^[0-9]{8}$ ]] && [ "$day" -lt "$cutoff" ]; then
      rclone_run purge "${remote}photos-deleted/${day}" -q
      log "removed photos deleted on ${day} from the off-site copy (over 30 days ago)"
    fi
  done
fi

find "$backup_dir" -name 'hunarsetu-*.sql.gz.enc*' -mtime +"${BACKUP_KEEP_DAYS:-7}" -delete
heartbeat ""
log "backup done"
