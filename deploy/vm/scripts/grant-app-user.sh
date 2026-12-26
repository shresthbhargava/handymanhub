#!/bin/bash
# Gives the application user table grants on every table the migrations made:
# SELECT, INSERT, UPDATE, DELETE, except audit_events, which gets SELECT and
# INSERT only, so SQL sent over the app's connection can't change or delete
# the audit log.
# Safe to run any number of times. deploy.sh runs it after every migration,
# so a release that adds a table is covered automatically.
. "$(dirname "$0")/lib.sh"

statements=$(mysql_root -N -B -e "
  SELECT CONCAT('GRANT SELECT, INSERT', IF(table_name = 'audit_events', '', ', UPDATE, DELETE'),
                ' ON \`', table_schema, '\`.\`', table_name, '\` TO ''${MYSQL_APP_USER}''@''%'';')
  FROM information_schema.tables
  WHERE table_schema = '${MYSQL_DATABASE}' AND table_name <> 'flyway_schema_history';")

if [ -z "$statements" ]; then
  echo "No tables in ${MYSQL_DATABASE} yet: start the backend once so the migrations run." >&2
  exit 1
fi

printf '%s\n' "$statements" | mysql_root
count=$(printf '%s\n' "$statements" | wc -l)
log "granted ${MYSQL_APP_USER} access to ${count} tables (audit_events: SELECT, INSERT only)"
