#!/usr/bin/env bash
# Logical PostgreSQL backup (pg_dump custom format), checked, checksummed and optionally
# copied to object storage. Connection comes from libpq env vars (PGHOST, PGPORT, PGUSER,
# PGPASSWORD or ~/.pgpass, PGDATABASE) so no password appears in the process list.
#
#   BACKUP_DIR        where dumps are written (default ./backups)
#   BACKUP_KEEP_DAYS  local dumps older than this are deleted (default 14)
#   BACKUP_S3_URI     optional, e.g. s3://vyra-backups/postgres/ (needs the aws CLI;
#                     the bucket should have versioning, encryption and a lifecycle rule)
#
# Media lives in S3 and is protected there (versioning + replication); see docs/OPERATIONS.md.
set -euo pipefail

: "${PGDATABASE:?Set PGDATABASE (and PGHOST/PGUSER/PGPASSWORD) for the database to back up}"
BACKUP_DIR="${BACKUP_DIR:-./backups}"
BACKUP_KEEP_DAYS="${BACKUP_KEEP_DAYS:-14}"

mkdir -p "$BACKUP_DIR"
umask 077
stamp="$(date -u +%Y%m%dT%H%M%SZ)"
file="$BACKUP_DIR/${PGDATABASE}-${stamp}.dump"
partial="$file.partial"
trap 'rm -f "$partial"' EXIT

pg_dump --format=custom --compress=6 --no-owner --no-privileges --file="$partial"
pg_restore --list "$partial" > /dev/null
mv "$partial" "$file"
if command -v sha256sum > /dev/null; then
  (cd "$BACKUP_DIR" && sha256sum "$(basename "$file")" > "$(basename "$file").sha256")
else
  (cd "$BACKUP_DIR" && shasum -a 256 "$(basename "$file")" > "$(basename "$file").sha256")
fi
echo "backup_ok file=$file bytes=$(wc -c < "$file" | tr -d ' ')"

if [[ -n "${BACKUP_S3_URI:-}" ]]; then
  aws s3 cp --only-show-errors --sse AES256 "$file" "$BACKUP_S3_URI"
  aws s3 cp --only-show-errors --sse AES256 "$file.sha256" "$BACKUP_S3_URI"
  echo "backup_uploaded uri=${BACKUP_S3_URI%/}/$(basename "$file")"
fi

find "$BACKUP_DIR" -name "${PGDATABASE}-*.dump*" -type f -mtime +"$BACKUP_KEEP_DAYS" -delete
