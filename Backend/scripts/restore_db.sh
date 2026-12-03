#!/usr/bin/env bash
# Restore a backup_db.sh dump into the database named by PGDATABASE (libpq env vars).
# Replaces what's there, in one transaction, so a failed restore leaves the target as it was.
#
#   scripts/restore_db.sh backups/vyra-20261204T020000Z.dump
#
# Refuses unless RESTORE_CONFIRM equals the target database name, so it can't be pointed at
# production by accident. Stop the API, workers and beat first (docs/OPERATIONS.md).
set -euo pipefail

dump="${1:?Usage: restore_db.sh <file.dump>}"
: "${PGDATABASE:?Set PGDATABASE (and PGHOST/PGUSER/PGPASSWORD) for the target database}"

if [[ "${RESTORE_CONFIRM:-}" != "$PGDATABASE" ]]; then
  echo "Refusing to overwrite '$PGDATABASE'. Re-run with RESTORE_CONFIRM=$PGDATABASE." >&2
  exit 2
fi
if [[ -f "$dump.sha256" ]]; then
  if command -v sha256sum > /dev/null; then
    (cd "$(dirname "$dump")" && sha256sum --check --quiet "$(basename "$dump").sha256")
  else
    (cd "$(dirname "$dump")" && shasum -a 256 --check --quiet "$(basename "$dump").sha256")
  fi
fi

pg_restore --clean --if-exists --no-owner --no-privileges --single-transaction --exit-on-error \
  --dbname="$PGDATABASE" "$dump"
echo "restore_ok database=$PGDATABASE file=$dump"
