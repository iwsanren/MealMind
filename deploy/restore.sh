#!/usr/bin/env bash
# Replaces the database with a backup. Everything that was stored after the backup is lost.
# Usage, in the project folder:  bash deploy/restore.sh backups/mealmind-20260101-020000.sql.gz
set -euo pipefail

file="${1:-}"
if [[ ! -f "$file" ]] || ! gzip -dc "$file" | tail -n 1 | grep -q "Dump completed"; then
  echo "Usage: bash deploy/restore.sh FILE   (a complete file made by deploy/backup.sh)" >&2
  exit 2
fi
read -r -p "Replace the current database with $file? Type yes: " answer
[[ "$answer" == "yes" ]] || { echo "Nothing was changed."; exit 1; }

compose() { docker compose -f docker-compose.prod.yml --env-file .env.prod "$@"; }
compose stop backend      # nobody may write in between
# A fresh database first: tables that are newer than the backup would otherwise stay and confuse Flyway.
compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot -e "DROP DATABASE mealmind; CREATE DATABASE mealmind"'
gzip -dc "$file" | compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" mysql -umealmind mealmind'
compose start backend
echo "Restored $file"
