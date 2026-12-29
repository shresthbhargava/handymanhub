#!/bin/bash
# Prepares Garage (home set-up's photo storage). deploy.sh runs it on every
# deploy; every step checks first, so running it again changes nothing.
#   1. give this single node a storage role (the cluster layout)
#   2. import the backend's key (read/write) and the backup key (read only) from .env
#   3. create the private photo bucket and grant those two keys
#   4. allow the Vercel app's origin to upload and view photos (CORS)
. "$(dirname "$0")/lib.sh"

bucket="${MEDIA_S3_BUCKET:-hunarsetu-evidence}"
check_key() {   # name of the ID variable, name of the secret variable
  local id="${!1:-}" secret="${!2:-}"
  if [[ ! "$id" =~ ^GK[0-9a-f]{24}$ ]]; then
    echo "$1 must be GK followed by 24 lowercase hex digits: echo \"GK\$(openssl rand -hex 12)\"" >&2; exit 1
  fi
  if [[ ! "$secret" =~ ^[0-9a-f]{64}$ ]]; then
    echo "$2 must be 64 lowercase hex digits: openssl rand -hex 32" >&2; exit 1
  fi
}
check_key GARAGE_KEY_ID GARAGE_SECRET_KEY
check_key GARAGE_BACKUP_KEY_ID GARAGE_BACKUP_SECRET_KEY

garage() { compose exec -T garage /garage "$@"; }

status=$(garage status)   # captured first: a failing command must not read as "role set"
if grep -q 'NO ROLE' <<<"$status"; then
  node=$(garage node id -q | cut -d@ -f1)
  version=$(garage layout show | sed -n 's/.*[Cc]urrent cluster layout version: *\([0-9]*\).*/\1/p')
  garage layout assign -z home -c "${GARAGE_CAPACITY:-50G}" "$node" >/dev/null
  garage layout apply --version $(( ${version:-0} + 1 )) >/dev/null
  log "garage: storage role set (capacity ${GARAGE_CAPACITY:-50G})"
else
  log "garage: storage role already set"
fi

import_key() {   # id, secret, name
  if garage key info "$1" >/dev/null 2>&1; then
    # An existing ID keeps its first secret; a changed secret in .env would
    # make every request fail with SignatureDoesNotMatch, so say so now.
    info=$(garage key info --show-secret "$1")
    if ! grep -qF -- "$2" <<<"$info"; then
      echo "The secret in .env for key $1 ($3) is not the one Garage has. Keep the old" >&2
      echo "secret, or make a new key ID together with the new secret." >&2
      exit 1
    fi
    log "garage: key $3 present"
  else
    garage key import --yes -n "$3" "$1" "$2" >/dev/null
    log "garage: key $3 imported"
  fi
}
import_key "$GARAGE_KEY_ID" "$GARAGE_SECRET_KEY" hunarsetu-backend
import_key "$GARAGE_BACKUP_KEY_ID" "$GARAGE_BACKUP_SECRET_KEY" hunarsetu-backup

if garage bucket info "$bucket" >/dev/null 2>&1; then
  log "garage: bucket $bucket present"
else
  garage bucket create "$bucket" >/dev/null
  log "garage: bucket $bucket created (private)"
fi
garage bucket allow --read --write "$bucket" --key "$GARAGE_KEY_ID" >/dev/null
garage bucket allow --read "$bucket" --key "$GARAGE_BACKUP_KEY_ID" >/dev/null

# CORS can only be set through the S3 API by a bucket owner. Give the backend's
# key "owner" just for this call and take it back afterwards, so the running app
# can read and write photos but never change the bucket's settings.
# Keys go by name, not on the command line.
origins=$(printf '%s' "$APP_CORS_ALLOWED_ORIGINS" | tr ',' '\n' | sed 's/^ *//; s/ *$//' | grep . \
  | sed 's/.*/"&"/' | paste -sd, -)
cors="{\"CORSRules\":[{\"AllowedOrigins\":[${origins}],\"AllowedMethods\":[\"PUT\",\"GET\"],\"AllowedHeaders\":[\"content-type\"],\"MaxAgeSeconds\":3600}]}"
export AWS_ACCESS_KEY_ID="$GARAGE_KEY_ID" AWS_SECRET_ACCESS_KEY="$GARAGE_SECRET_KEY"
trap 'garage bucket deny --owner "$bucket" --key "$GARAGE_KEY_ID" >/dev/null 2>&1 || true' EXIT
garage bucket allow --owner "$bucket" --key "$GARAGE_KEY_ID" >/dev/null
docker run --rm --network "${COMPOSE_PROJECT_NAME:-hunarsetu}_default" \
  -e AWS_ACCESS_KEY_ID -e AWS_SECRET_ACCESS_KEY -e AWS_DEFAULT_REGION=garage \
  -e AWS_REQUEST_CHECKSUM_CALCULATION=when_required -e AWS_RESPONSE_CHECKSUM_VALIDATION=when_required \
  amazon/aws-cli:latest \
  s3api put-bucket-cors --bucket "$bucket" --cors-configuration "$cors" --endpoint-url http://garage:3900
garage bucket deny --owner "$bucket" --key "$GARAGE_KEY_ID" >/dev/null
trap - EXIT
log "garage: CORS allows ${APP_CORS_ALLOWED_ORIGINS}"
