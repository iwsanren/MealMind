#!/usr/bin/env bash
# Creates .env.prod with new random secrets, readable only by you. Nothing secret is printed.
# Usage, in the project folder:  bash deploy/init-env.sh mealmind-app.duckdns.org
set -euo pipefail

host="${1:-}"
if [[ ! "$host" =~ ^[A-Za-z0-9]([A-Za-z0-9.-]*[A-Za-z0-9])?$ ]]; then
  echo "Usage: bash deploy/init-env.sh HOST   (only the name, without https://)" >&2
  exit 2
fi
if [[ -e .env.prod ]]; then
  # New database passwords would not fit the database that already exists.
  echo ".env.prod already exists; nothing was changed." >&2
  exit 1
fi

umask 077
secret() { openssl rand -hex 32; }
cat > .env.prod <<EOF
# Production settings, made by deploy/init-env.sh. Never commit or share this file.
SITE_ADDRESS=$host

MYSQL_PASSWORD=$(secret)
MYSQL_ROOT_PASSWORD=$(secret)
MEALMIND_JWT_SECRET=$(secret)
MEALMIND_INTERNAL_TOKEN=$(secret)
MEALMIND_AI_SERVICE_TOKEN=$(secret)

# Fill this in. Without it the chat answers with its rules.
OPENAI_API_KEY=

MEALMIND_AGENT_ENABLED=true
MEALMIND_AGENT_ALLOW_QUESTIONS=true
AGENT_ENGINE=langgraph
# USD per day (UTC): everybody together, and one user.
AGENT_DAILY_CAP_USD=0.10
AGENT_USER_DAILY_CAP_USD=0.03
EOF
echo "Created .env.prod for $host. Next: put your OPENAI_API_KEY into it."
