#!/bin/sh
# Nightly Postgres backup — keeps the last 14 days.
# Cron example (2:30 AM):  30 2 * * * /path/to/deploy/backup.sh
set -eu

BACKUP_DIR="${BACKUP_DIR:-$HOME/sahayak-backups}"
mkdir -p "$BACKUP_DIR"

STAMP=$(date +%Y-%m-%d)
docker exec sahayak-postgres pg_dump -U agent agentdb | gzip > "$BACKUP_DIR/sahayak-$STAMP.sql.gz"

# prune backups older than 14 days
find "$BACKUP_DIR" -name 'sahayak-*.sql.gz' -mtime +14 -delete

echo "Backup written: $BACKUP_DIR/sahayak-$STAMP.sql.gz"
