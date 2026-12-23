#!/usr/bin/env bash
# Writes the database to backups/mealmind-<time>.sql.gz and keeps the newest 14 files.
# Usage, in the project folder:  bash deploy/backup.sh
set -euo pipefail

umask 077      # the dump contains emails, password hashes and messages
mkdir -p backups
file="backups/mealmind-$(date -u +%Y%m%d-%H%M%S).sql.gz"
trap 'rm -f "$file.part"' EXIT

docker compose -f docker-compose.prod.yml --env-file .env.prod exec -T mysql \
  sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" mysqldump --single-transaction --no-tablespaces -umealmind mealmind' \
  | gzip > "$file.part"
# mysqldump writes this line last, so a dump without it is not complete.
if ! gzip -dc "$file.part" | tail -n 1 | grep -q "Dump completed"; then
  echo "The backup is not complete and was deleted." >&2
  exit 1
fi
mv "$file.part" "$file"
ls -1t backups/mealmind-*.sql.gz | tail -n +15 | xargs -r rm --
echo "Saved $file"
