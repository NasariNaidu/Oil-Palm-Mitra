#!/usr/bin/env bash
set -euo pipefail

if [[ $# -lt 1 ]]; then
  echo "Usage: $0 <phone_number> | --all"
  exit 1
fi

TARGET="$1"
DB_CONTAINER="${DB_CONTAINER:-oilpalm-db}"
DB_NAME="${DB_NAME:-oilpalm_db}"
DB_USER="${DB_USER:-farm_admin}"

PSQL="docker exec -i $DB_CONTAINER psql -v ON_ERROR_STOP=1 -U $DB_USER -d $DB_NAME"

if [[ "$TARGET" == "--all" ]]; then
  read -r -p "This will TRUNCATE farmers and ALL related tables in '$DB_NAME'. Type YES to continue: " CONFIRM
  if [[ "$CONFIRM" != "YES" ]]; then
    echo "Aborted."
    exit 0
  fi

  $PSQL <<'SQL'
BEGIN;
TRUNCATE TABLE farmers RESTART IDENTITY CASCADE;
COMMIT;
SQL
  echo "All farmer and related rows wiped."
  exit 0
fi

DIGITS="$(echo "$TARGET" | tr -cd '0-9')"
LAST10="${DIGITS: -10}"

$PSQL -v last10="$LAST10" <<'SQL'
BEGIN;
DELETE FROM farmers
WHERE regexp_replace(wa_phone, '[^0-9]', '', 'g') LIKE '%' || :'last10';
COMMIT;
SQL

echo "Done. Send 'hi' on WhatsApp from $TARGET to test fresh registration."
