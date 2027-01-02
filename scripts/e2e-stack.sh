#!/usr/bin/env bash
# Backend stack for the frontend's end-to-end tests:
# MySQL 8.4, moto (standing in for S3) and the backend jar on 8081.
#
#   scripts/e2e-stack.sh up|down
#
# Locally it needs a running Docker daemon, Java 17+ and Python 3.
# E2E_EXTERNAL_MYSQL=1 uses a MySQL already listening on 3306 (CI's service),
# as described by SPRING_DATASOURCE_URL/USERNAME/PASSWORD if set.
# With CI set, the jar must be built and moto installed beforehand.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
# Playwright empties its outputDir (test-results/playwright), not this directory.
RESULTS="$ROOT/frontend/test-results"
PIDS="$RESULTS/stack.pids"
JAR="$ROOT/target/handymanhub-0.0.1-SNAPSHOT.jar"
CONTAINER=hunarsetu-e2e-mysql
BACKEND_LOG="$RESULTS/backend.log"
MOTO_LOG="$RESULTS/moto.log"

die() {
  echo "e2e-stack: $*" >&2
  exit 1
}

port_open() {
  (exec 3<>"/dev/tcp/127.0.0.1/$1") 2>/dev/null
}

# wait_for <seconds> <command...>
wait_for() {
  local end=$((SECONDS + $1))
  shift
  until "$@" >/dev/null 2>&1; do
    ((SECONDS < end)) || return 1
    sleep 1
  done
}

# Stops a process we started, but not a stranger that has since got its PID.
stop_process() {
  local pid=$1 marker=$2
  ps -p "$pid" -o args= 2>/dev/null | grep -qF -- "$marker" || return 0
  kill "$pid" 2>/dev/null || return 0
  wait_for 30 bash -c "! kill -0 $pid" || kill -9 "$pid" 2>/dev/null || true
}

down() {
  [[ -f "$PIDS" ]] || return 0
  local kind value
  while read -r kind value; do
    case "$kind" in
      backend) stop_process "$value" "$JAR" ;;
      moto) stop_process "$value" moto.server ;;
      mysql) docker rm -f -v "$value" >/dev/null 2>&1 || true ;;
    esac
  done <"$PIDS"
  rm -f "$PIDS"
}

# Runs when `up` exits: cleans up after a failure.
on_up_exit() {
  local status=$?
  ((status == 0)) && return 0
  if [[ -f "$BACKEND_LOG" ]]; then
    echo "--- last lines of $BACKEND_LOG ---" >&2
    tail -n 60 "$BACKEND_LOG" >&2
  fi
  down
}

# True once there is nothing left to wait for: healthy, or the process has died.
backend_settled() {
  ! kill -0 "$1" 2>/dev/null ||
    curl -fsS --max-time 5 --noproxy '*' http://127.0.0.1:8081/actuator/health
}

up() {
  [[ -f "$PIDS" ]] && die "the stack looks up already ($PIDS); run '$0 down' first"
  local port ports=(8081 9000)
  [[ "${E2E_EXTERNAL_MYSQL:-}" == 1 ]] || ports+=(3306)
  for port in "${ports[@]}"; do
    ! port_open "$port" || die "port $port is already in use"
  done

  mkdir -p "$RESULTS"
  rm -f "$BACKEND_LOG" "$MOTO_LOG"

  local python=python3
  if [[ -z "${CI:-}" ]]; then
    # Always rebuild locally, so the tests never run against a stale jar.
    (cd "$ROOT" && sh ./mvnw -q -B package -DskipTests)
    python="$RESULTS/.venv/bin/python"
    [[ -x "$python" ]] || python3 -m venv "$RESULTS/.venv"
    "$python" -m pip install -q --disable-pip-version-check "moto[server]==5.2.7" boto3
  fi
  [[ -f "$JAR" ]] || die "no backend jar at $JAR"

  trap on_up_exit EXIT
  : >"$PIDS"

  if [[ "${E2E_EXTERNAL_MYSQL:-}" == 1 ]]; then
    wait_for 60 port_open 3306 || die "no MySQL on 127.0.0.1:3306"
  else
    docker info >/dev/null 2>&1 || die "the Docker daemon is not running"
    ! docker container inspect "$CONTAINER" >/dev/null 2>&1 ||
      die "container $CONTAINER already exists; remove it with 'docker rm -f $CONTAINER'"
    echo "mysql $CONTAINER" >>"$PIDS"
    docker run -d --name "$CONTAINER" -p 127.0.0.1:3306:3306 \
      -e MYSQL_ROOT_PASSWORD=root -e MYSQL_DATABASE=hh_test \
      -e MYSQL_USER=hh -e MYSQL_PASSWORD=hh mysql:8.4 >/dev/null
    # Over TCP: the temporary server MySQL initialises with doesn't listen on it.
    wait_for 120 docker exec "$CONTAINER" mysqladmin ping -h 127.0.0.1 -uroot -proot ||
      die "MySQL did not start; see 'docker logs $CONTAINER'"
  fi

  nohup "$python" -m moto.server -H 127.0.0.1 -p 9000 >"$MOTO_LOG" 2>&1 &
  echo "moto $!" >>"$PIDS"
  wait_for 30 port_open 9000 || die "moto did not start; see $MOTO_LOG"
  "$python" - <<'PY'
import boto3

boto3.client(
    "s3",
    endpoint_url="http://127.0.0.1:9000",
    region_name="us-east-1",
    aws_access_key_id="e2e",
    aws_secret_access_key="e2esecret",
).create_bucket(Bucket="hunarsetu-e2e")
PY

  # An external MySQL may be described by the usual Spring variables.
  local db_url="jdbc:mysql://127.0.0.1:3306/hh_test?useSSL=false&allowPublicKeyRetrieval=true"
  local db_user=hh db_password=hh
  if [[ "${E2E_EXTERNAL_MYSQL:-}" == 1 ]]; then
    db_url=${SPRING_DATASOURCE_URL:-$db_url}
    db_user=${SPRING_DATASOURCE_USERNAME:-$db_user}
    db_password=${SPRING_DATASOURCE_PASSWORD:-$db_password}
  fi

  # The app is served on localhost:3000; passport links point at 127.0.0.1:3000
  # (NEXT_PUBLIC_VERIFY_ORIGIN in playwright.config.ts), so /verify/ is opened
  # from that origin too.
  # Test-only values. The keys are new on every run. Scheduling is off, as in
  # the backend's own tests: a run that crosses 01:00 IST must not get a new
  # bias model mid-test. Onboarded workers are listed, so that a customer can
  # hire one who then logs in to take the job (e2e/hire.spec.ts).
  local key_jwt key_audit key_export
  key_jwt=$(openssl rand -hex 32)
  key_audit=$(openssl rand -hex 32)
  key_export=$(openssl rand -hex 32)
  # Passports are signed with the public RFC 8032 TEST 1 key pair, the one
  # behind the backend's golden token: a test vector, not a secret. A real
  # deployment refuses it; APP_PASSPORT_ALLOWTESTKEY lets this stack use it.
  local passport_fixture="$ROOT/src/test/resources/passport/golden-token.json" passport_signing passport_public
  passport_signing=$(python3 -c 'import json, sys; print(json.load(open(sys.argv[1]))["signingKeyPkcs8"])' "$passport_fixture")
  passport_public=$(python3 -c 'import json, sys; print(json.load(open(sys.argv[1]))["publicKeySpki"])' "$passport_fixture")
  SERVER_PORT=8081 \
    SPRING_DATASOURCE_URL="$db_url" \
    SPRING_DATASOURCE_USERNAME="$db_user" \
    SPRING_DATASOURCE_PASSWORD="$db_password" \
    SPRING_DATASOURCE_DRIVER_CLASS_NAME=com.mysql.cj.jdbc.Driver \
    SPRING_JPA_PROPERTIES_HIBERNATE_DIALECT=org.hibernate.dialect.MySQLDialect \
    SPRING_JPA_HIBERNATE_DDL_AUTO=validate \
    SPRING_FLYWAY_ENABLED=true \
    MEDIA_STORE=s3 \
    MEDIA_S3_ENDPOINT=http://127.0.0.1:9000 \
    MEDIA_S3_REGION=us-east-1 \
    MEDIA_S3_BUCKET=hunarsetu-e2e \
    MEDIA_S3_ACCESS_KEY_ID=e2e \
    MEDIA_S3_SECRET_ACCESS_KEY=e2esecret \
    RATE_LIMIT_MAX_REQUESTS=1000 \
    RATE_LIMIT_REFRESH_MAX_REQUESTS=1000 \
    APP_CORS_ALLOWED_ORIGINS=http://localhost:3000,http://127.0.0.1:3000 \
    JWT_SECRET="$key_jwt" \
    AUDIT_PSEUDONYM_KEY="$key_audit" \
    PILOT_EXPORT_KEY="$key_export" \
    PASSPORT_SIGNING_KEY="$passport_signing" \
    PASSPORT_PUBLIC_KEY="$passport_public" \
    APP_PASSPORT_ALLOWTESTKEY=true \
    APP_PASSPORT_CONSENT_VERSIONS=consent-v1 \
    APP_BOOKING_EVIDENCE_CONSENT_VERSIONS=consent-v1 \
    ADMIN_EMAIL=admin@e2e.local \
    ADMIN_PASSWORD='E2eAdmin123!' \
    APP_SCHEDULING_ENABLED=false \
    APP_MARKETPLACE_LISTONBOARDEDWORKERS=true \
    nohup java -jar "$JAR" >"$BACKEND_LOG" 2>&1 &
  local backend=$!
  echo "backend $backend" >>"$PIDS"
  wait_for 180 backend_settled "$backend" || die "no healthy answer from /actuator/health in 180s"
  kill -0 "$backend" 2>/dev/null || die "the backend exited during startup"
  echo "e2e-stack: up (backend http://localhost:8081, logs in $RESULTS)"
}

case "${1:-}" in
  up) up ;;
  down) down ;;
  *) die "usage: $0 up|down" ;;
esac
