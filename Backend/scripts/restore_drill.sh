#!/usr/bin/env bash
# Proves a backup can be restored: dumps PGDATABASE, restores it into a scratch database,
# compares every table's row count, then drops the scratch database. Read-only for the source.
# Run it regularly (docs/OPERATIONS.md); an untested backup isn't a backup.
#
#   DRILL_STRICT=0  on a database that is taking writes: tables must still match exactly,
#                   but row-count differences are reported instead of failing the drill.
set -euo pipefail
DRILL_STRICT="${DRILL_STRICT:-1}"

: "${PGDATABASE:?Set PGDATABASE (and PGHOST/PGUSER/PGPASSWORD) for the source database}"
source_db="$PGDATABASE"
scratch="${source_db}_restore_drill"
workdir="$(mktemp -d)"
trap 'rm -rf "$workdir"; PGDATABASE=postgres dropdb --if-exists "$scratch" 2>/dev/null || true' EXIT

here="$(cd "$(dirname "$0")" && pwd)"
BACKUP_DIR="$workdir" BACKUP_S3_URI="" "$here/backup_db.sh" > /dev/null
dump="$(ls "$workdir"/*.dump)"

PGDATABASE=postgres dropdb --if-exists "$scratch"
PGDATABASE=postgres createdb "$scratch"
PGDATABASE="$scratch" RESTORE_CONFIRM="$scratch" "$here/restore_db.sh" "$dump" > /dev/null

counts() {
  PGDATABASE="$1" psql -X -A -t -v ON_ERROR_STOP=1 -c "
    SELECT format('SELECT %L || '' '' || count(*) FROM %I.%I;', tablename, schemaname, tablename)
    FROM pg_tables WHERE schemaname = 'public' ORDER BY tablename" \
  | PGDATABASE="$1" psql -X -A -t -v ON_ERROR_STOP=1
}
counts "$source_db" > "$workdir/source.txt"
counts "$scratch" > "$workdir/restored.txt"

tables="$(wc -l < "$workdir/source.txt" | tr -d ' ')"
if ! diff <(cut -d' ' -f1 "$workdir/source.txt") <(cut -d' ' -f1 "$workdir/restored.txt"); then
  echo "restore_drill_failed: the restored database has different tables" >&2
  exit 1
fi
if ! diff -u "$workdir/source.txt" "$workdir/restored.txt"; then
  if [[ "$DRILL_STRICT" == "1" ]]; then
    echo "restore_drill_failed: row counts differ (see diff above; DRILL_STRICT=0 on a live database)" >&2
    exit 1
  fi
  echo "restore_drill_warning: row counts changed since the dump (live database)" >&2
fi
echo "restore_drill_ok tables=$tables dump_bytes=$(wc -c < "$dump" | tr -d ' ')"
