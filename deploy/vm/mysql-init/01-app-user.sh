#!/bin/bash
# Runs once, when MySQL starts on an empty data volume. The image has already
# created the database and the migration user (MYSQL_USER, all privileges).
# Here we create the application user with no grants: scripts/grant-app-user.sh
# gives it table grants after the migrations, and only SELECT/INSERT on
# audit_events, so the app can never edit or delete the audit log.
set -euo pipefail

mysql -uroot -p"${MYSQL_ROOT_PASSWORD}" <<SQL
CREATE USER IF NOT EXISTS '${MYSQL_APP_USER}'@'%' IDENTIFIED BY '${MYSQL_APP_PASSWORD}';
SQL
