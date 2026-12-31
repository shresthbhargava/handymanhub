#!/bin/bash
# Nightly backup: dump the database, compress, encrypt, copy it off this machine.
# This machine's own disk is not a backup: if it is lost, so is anything on it.
#   VM set-up:   to a separate S3 bucket, R2 or AWS (BACKUP_S3_BUCKET). Photos are there already.
#   Home set-up: to an encrypted rclone remote such as Google Drive
#                (BACKUP_RCLONE_REMOTE), together with every photo from Garage.
# Cron (installed by setup-host.sh) runs it daily; run it by hand before upgrades.
#
# After deleting many photos on purpose (a consent withdrawal), the safety guard
# below refuses to sync; run once with  BACKUP_ACCEPT_DELETIONS=1 ./scripts/backup.sh
#
# If BACKUP_PING_URL is set (a free healthchecks.io check, for example), each
# successful backup pings it and a failed one pings <url>/fail. The service
# emails you when a ping is missing, so backups can't stop without you knowing.
# The override counts only when typed on the command line for this run: read it
# before .env is loaded, so a line left in .env can't make it permanent.
accept_deletions="${BACKUP_ACCEPT_DELETIONS:-0}"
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
rm -f "$backup_dir"/*.part "$backup_dir/rclone.err"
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
log "uploading to S3 bucket ${BACKUP_S3_BUCKET}"
# Keys are passed by name (-e VAR), so their values stay out of the process list.
export AWS_ACCESS_KEY_ID="$BACKUP_S3_ACCESS_KEY_ID" AWS_SECRET_ACCESS_KEY="$BACKUP_S3_SECRET_ACCESS_KEY"
for file in "$name" "$name.sha256"; do
  docker run --rm -v "$backup_dir:/backups:ro" \
    -e AWS_ACCESS_KEY_ID -e AWS_SECRET_ACCESS_KEY \
    -e AWS_DEFAULT_REGION="${MEDIA_S3_REGION:-auto}" \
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
  # Off-site database backups older than 30 days are removed, like the S3 bucket's lifecycle rule.
  rclone_run delete "${remote}db/" --min-age 30d -q

  bucket="${MEDIA_S3_BUCKET:-hunarsetu-evidence}"
  # Guard: a photo store that comes back empty or much smaller (a lost Docker
  # volume, a reset Docker Desktop) must not make the off-site copy follow it.
  here=$(rclone_run lsf -R --files-only "garage:${bucket}" | wc -l)
  # Only "directory not found" (rclone exit 3: the first backup) counts as 0
  # off-site; any other listing error fails the backup, so the guard can't be
  # skipped by a network or token problem.
  if listing=$(rclone_run lsf -R --files-only "${remote}photos/" 2>"$backup_dir/rclone.err"); then
    there=$(printf '%s' "$listing" | grep -c . || true)
  else
    rc=$?
    if [ "$rc" -ne 3 ]; then
      echo "Could not list the off-site photos (rclone exit $rc); not syncing:" >&2
      tail -n 3 "$backup_dir/rclone.err" >&2
      false
    fi
    there=0
  fi
  dropped=$(( there - here ))
  suspicious=0
  if [ "$there" -gt 0 ] && [ "$here" -eq 0 ]; then suspicious=1; fi                                      # emptied
  if [ "$dropped" -gt 5 ] && [ $(( dropped * 10 )) -gt "$there" ]; then suspicious=1; fi   # >10% and >5 gone
  if [ "$suspicious" = 1 ] && [ "$accept_deletions" != 1 ]; then
    echo "Garage has $here photos but the off-site copy has $there: refusing to sync." >&2
    echo "If photos were lost here, restore them:      ./scripts/restore-photos.sh" >&2
    echo "If you deleted them on purpose (a consent withdrawal), accept it once:" >&2
    echo "  BACKUP_ACCEPT_DELETIONS=1 ./scripts/backup.sh" >&2
    false
  fi
  if [ "$suspicious" = 1 ]; then
    log "accepting the deletions for this run (BACKUP_ACCEPT_DELETIONS=1; $dropped fewer photos than off-site)"
  fi

  log "syncing $here photos from Garage to ${remote}photos/"
  # A photo deleted here (for example after a consent withdrawal) is moved to
  # photos-deleted/<date>/ off-site; --max-delete is a second brake.
  # With the override the operator has accepted the loss, so allow as many
  # deletions as there are off-site photos (the net drop would undercount on a
  # day that also had new uploads, and stop the run part-way).
  max_delete=20
  if [ "$accept_deletions" = 1 ] && [ "$there" -gt "$max_delete" ]; then max_delete=$there; fi
  rclone_run sync "garage:${bucket}" "${remote}photos/" \
    --backup-dir "${remote}photos-deleted/$(date -u +%Y%m%d)" --max-delete "$max_delete" -q

  # Purge whole photos-deleted/<date>/ folders 30 days after that date. The
  # date is the night the backup noticed the deletion, so a deleted photo is
  # gone from the off-site copy at most 31 days after it was deleted.
  # (By folder name: a file's own time is its upload time.)
  cutoff=$(date -u -d '30 days ago' +%Y%m%d)
  rclone_run mkdir "${remote}photos-deleted"
  days=$(rclone_run lsf --dirs-only "${remote}photos-deleted/")   # a failed listing fails the backup
  for day in $(printf '%s' "$days" | tr -d '/'); do
    if [[ "$day" =~ ^[0-9]{8}$ ]] && [ "$day" -le "$cutoff" ]; then
      rclone_run purge "${remote}photos-deleted/${day}" -q
      log "removed photos deleted on ${day} from the off-site copy (over 30 days ago)"
    fi
  done
fi

find "$backup_dir" -name 'hunarsetu-*.sql.gz.enc*' -mtime +"${BACKUP_KEEP_DAYS:-7}" -delete
heartbeat ""
log "backup done"
