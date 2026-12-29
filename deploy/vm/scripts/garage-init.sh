#!/bin/bash
# Prepares Garage (home set-up's photo storage). deploy.sh runs it on every
# deploy; every step checks first, so running it again changes nothing.
#   1. give this single node a storage role (the cluster layout)
#   2. import the backend's access key from .env
#   3. create the private photo bucket and let that key read and write it
#   4. allow the Vercel app's origin to upload and view photos (CORS)
. "$(dirname "$0")/lib.sh"

: "${GARAGE_KEY_ID:?set GARAGE_KEY_ID in .env (GK followed by 24 hex digits)}"
: "${GARAGE_SECRET_KEY:?set GARAGE_SECRET_KEY in .env (openssl rand -hex 32)}"
bucket="${MEDIA_S3_BUCKET:-hunarsetu-evidence}"
if [[ ! "$GARAGE_KEY_ID" =~ ^GK[0-9a-f]{24}$ ]]; then
  echo "GARAGE_KEY_ID must be GK followed by 24 lowercase hex digits: GK\$(openssl rand -hex 12)" >&2; exit 1
fi
if [[ ! "$GARAGE_SECRET_KEY" =~ ^[0-9a-f]{64}$ ]]; then
  echo "GARAGE_SECRET_KEY must be 64 lowercase hex digits: openssl rand -hex 32" >&2; exit 1
fi

garage() { compose exec -T garage /garage "$@"; }

node=$(garage node id -q | cut -d@ -f1)
if garage layout show | grep -q "$node"; then
  log "garage: storage role already set"
else
  version=$(garage layout show | sed -n 's/.*[Cc]urrent cluster layout version: *\([0-9]*\).*/\1/p')
  garage layout assign -z home -c "${GARAGE_CAPACITY:-50G}" "$node" >/dev/null
  garage layout apply --version $(( ${version:-0} + 1 )) >/dev/null
  log "garage: storage role set (capacity ${GARAGE_CAPACITY:-50G})"
fi

if garage key info "$GARAGE_KEY_ID" >/dev/null 2>&1; then
  log "garage: access key present"
else
  garage key import --yes -n hunarsetu-backend "$GARAGE_KEY_ID" "$GARAGE_SECRET_KEY" >/dev/null
  log "garage: access key imported"
fi

if garage bucket info "$bucket" >/dev/null 2>&1; then
  log "garage: bucket $bucket present"
else
  garage bucket create "$bucket" >/dev/null
  log "garage: bucket $bucket created (private)"
fi
garage bucket allow --read --write "$bucket" --key "$GARAGE_KEY_ID" >/dev/null

# CORS can only be set through the S3 API by a bucket owner. Give the backend's
# key "owner" just for this call and take it back afterwards, so the running app
# can read and write photos but never change the bucket's settings.
# Keys go by name, not on the command line.
origins=$(printf '%s' "$APP_CORS_ALLOWED_ORIGINS" | tr ',' '\n' | sed 's/^ *//; s/ *$//' | grep . \
  | sed 's/.*/"&"/' | paste -sd, -)
cors="{\"CORSRules\":[{\"AllowedOrigins\":[${origins}],\"AllowedMethods\":[\"PUT\",\"GET\"],\"AllowedHeaders\":[\"content-type\"],\"MaxAgeSeconds\":3600}]}"
export AWS_ACCESS_KEY_ID="$GARAGE_KEY_ID" AWS_SECRET_ACCESS_KEY="$GARAGE_SECRET_KEY"
garage bucket allow --owner "$bucket" --key "$GARAGE_KEY_ID" >/dev/null
trap 'garage bucket deny --owner "$bucket" --key "$GARAGE_KEY_ID" >/dev/null 2>&1 || true' EXIT
docker run --rm --network "${COMPOSE_PROJECT_NAME:-hunarsetu}_default" \
  -e AWS_ACCESS_KEY_ID -e AWS_SECRET_ACCESS_KEY -e AWS_DEFAULT_REGION=garage \
  -e AWS_REQUEST_CHECKSUM_CALCULATION=when_required -e AWS_RESPONSE_CHECKSUM_VALIDATION=when_required \
  amazon/aws-cli:latest \
  s3api put-bucket-cors --bucket "$bucket" --cors-configuration "$cors" --endpoint-url http://garage:3900
garage bucket deny --owner "$bucket" --key "$GARAGE_KEY_ID" >/dev/null
trap - EXIT
log "garage: CORS allows ${APP_CORS_ALLOWED_ORIGINS}"
