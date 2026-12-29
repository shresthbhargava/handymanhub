#!/bin/bash
# Home set-up: copies photos from the off-site backup back into Garage.
# Photos already in Garage are left alone; nothing is deleted.
#
#   ./scripts/restore-photos.sh                    every current photo (photos/)
#   ./scripts/restore-photos.sh deleted/20261229   photos deleted on that day
#                                                  (photos-deleted/20261229/)
. "$(dirname "$0")/lib.sh"

: "${BACKUP_RCLONE_REMOTE:?set BACKUP_RCLONE_REMOTE in .env}"
bucket="${MEDIA_S3_BUCKET:-hunarsetu-evidence}"
case "${1:-}" in
  "") source_dir="photos/" ;;
  deleted/[0-9]*) source_dir="photos-deleted/${1#deleted/}/" ;;
  *) echo "usage: restore-photos.sh [deleted/YYYYMMDD]" >&2; exit 1 ;;
esac

log "copying ${BACKUP_RCLONE_REMOTE}${source_dir} into Garage bucket ${bucket}"
GARAGE_ACCESS=write rclone_run copy "${BACKUP_RCLONE_REMOTE}${source_dir}" "garage:${bucket}/" \
  --ignore-existing --stats-one-line -v 2>&1 | tail -n 3
log "done. Photos restored after a consent withdrawal must be deleted again (docs/runbook.md, Backup and restore)."
