#!/usr/bin/env bash
# Runs the site on the AWS server:   sudo mealmind <command>      (from your computer: deploy\aws\run.ps1 <command>)
#
#   update            get the newest code, build and start it
#   start             build and start the code that is there; also reads the OpenAI key again
#   status            the containers
#   logs [service]    the last 100 lines
#   spend             AI spending today
#   backup            save the database to the backup bucket
#   restore <file>    replace the database with a backup from the bucket (asks first)
#   dns [clear]       point the DuckDNS name at this server (every boot) or at 127.0.0.1 (every shutdown)
#   install           set up the DNS update and the backup every night (first boot)
#
# The MEALMIND_* folders can be changed so that mealmind-test.sh can try the script without a server.
set -euo pipefail

ETC="${MEALMIND_ETC:-/etc/mealmind}"
REPO="${MEALMIND_REPO:-/opt/mealmind}"
SYSTEMD="${MEALMIND_SYSTEMD:-/etc/systemd/system}"
RUN="${MEALMIND_RUN:-/run/mealmind}" # held in memory; empty after every boot
RETRY_SECONDS="${MEALMIND_RETRY_SECONDS:-10}"
SSM_PATH=/mealmind/prod
export PATH="$PATH:/snap/bin"
export HOME="${HOME:-/root}"         # not set at the first boot, and Docker looks for its settings there

die() {
  echo "mealmind: $*" >&2
  exit 1
}

# A value from /etc/mealmind/config, written at the first boot.
config() { sed -n "s/^$1=//p" "$ETC/config" | head -n 1; }

compose() { docker compose -f docker-compose.prod.yml --env-file .env.prod "$@"; }

# Prints a secret, or nothing when it does not exist. Any other problem is an error: right after the first start AWS
# may not know the permissions of the server yet, so it tries for a minute.
parameter() {
  local value _
  for _ in 1 2 3 4 5 6; do
    if value="$(aws ssm get-parameters --names "$SSM_PATH/$1" --with-decryption \
      --query 'Parameters[0].Value' --output text --region "$(config AWS_REGION)")"; then
      [[ "$value" == None ]] || printf '%s' "$value"
      return 0
    fi
    sleep "$RETRY_SECONDS"
  done
  die "cannot read $SSM_PATH/$1"
}

# The passwords are made once, here, and never leave the server. The OpenAI key comes from AWS every time, so a new
# one is used after "start".
settings() {
  local key
  [[ -f .env.prod ]] || bash deploy/init-env.sh "$(config DOMAIN)"
  key="$(parameter OPENAI_API_KEY)"
  [[ "$key" =~ ^[A-Za-z0-9_-]*$ ]] || die "the stored OpenAI key contains characters that no key has"
  [[ -n "$key" ]] || echo "No OpenAI key is stored: the chat answers with its rules."
  (
    umask 077
    sed '/^OPENAI_API_KEY=/d' .env.prod > "$ETC/env.new"
    printf 'OPENAI_API_KEY=%s\n' "$key" >> "$ETC/env.new"
  )
  mv "$ETC/env.new" .env.prod
}

start() {
  settings
  compose build      # the old version keeps running, also when this fails
  # A new container for web, because a running one keeps the Caddyfile it was started with.
  compose rm --stop --force web
  compose up -d --wait --wait-timeout 600
  docker image prune --force > /dev/null
  echo "Running $(git log -1 --format='%h %s')"
}

update() {
  git pull --quiet --ff-only
  # The new code may contain a new version of this script.
  exec bash deploy/aws/server/mealmind.sh start
}

backup() {
  local file
  bash deploy/backup.sh
  file="$(ls -1t backups/mealmind-*.sql.gz | head -n 1)"
  aws s3 cp "$file" "s3://$(config BACKUP_BUCKET)/$file" --region "$(config AWS_REGION)" --only-show-errors
  echo "Copied to the backup bucket: $(basename "$file")"
}

restore() {
  local name="${1:-}"
  [[ "$name" =~ ^mealmind-[0-9]{8}-[0-9]{6}\.sql\.gz$ ]] ||
    die "usage: mealmind restore mealmind-20260101-020000.sql.gz"
  (
    umask 077
    mkdir -p backups
    aws s3 cp "s3://$(config BACKUP_BUCKET)/backups/$name" "backups/$name" \
      --region "$(config AWS_REGION)" --only-show-errors
  )
  bash deploy/restore.sh "backups/$name"
}

# When the server is stopped, its address goes to another AWS customer. Whoever has it could get a certificate for a
# name that still points there and show a false login page, so the shutdown clears the name.
dns() {
  local action="${1:-}" address="" domain token="" answer
  [[ -z "$action" || "$action" == clear ]] || die "usage: mealmind dns [clear]"
  domain="$(config DOMAIN)"
  if [[ "$domain" != *.duckdns.org ]]; then
    echo "$domain is not a DuckDNS name; nothing to do."
    return 0
  fi
  if [[ "$action" == clear ]]; then
    address=127.0.0.1
    [[ ! -r "$RUN/token" ]] || token="$(< "$RUN/token")"      # AWS may be out of reach during a shutdown
  fi
  [[ -n "$token" ]] || token="$(parameter DUCKDNS_TOKEN)"
  [[ -n "$token" ]] || die "no DuckDNS token is stored (deploy/aws/up.ps1 asks for it)"
  (
    umask 077
    mkdir -p "$RUN"
    printf '%s' "$token" > "$RUN/token"
  )
  for _ in 1 2 3 4 5 6; do
    # Without an address DuckDNS takes the one the request comes from. The URL contains the token, so curl reads it
    # from standard input: arguments can be seen in the list of processes.
    answer="$(printf 'url = "https://www.duckdns.org/update?domains=%s&token=%s&ip=%s"\n' \
      "${domain%.duckdns.org}" "$token" "$address" | curl --silent --max-time 10 --config -)" || answer=""
    if [[ "$answer" == OK ]]; then
      echo "$domain now points to ${address:-this server}"
      return 0
    fi
    sleep "$RETRY_SECONDS"
  done
  die "DuckDNS refused the update: check the token and the name"
}

install_units() {
  cat > "$SYSTEMD/mealmind-dns.service" <<'UNIT'
[Unit]
Description=Point the DuckDNS name at this server
Wants=network-online.target
After=network-online.target snapd.seeded.service

[Service]
Type=oneshot
# Stays "active", so that systemd runs ExecStop at the shutdown, while the network is still there.
RemainAfterExit=yes
ExecStart=/usr/local/bin/mealmind dns
ExecStop=/usr/local/bin/mealmind dns clear
TimeoutStopSec=60

[Install]
WantedBy=multi-user.target
UNIT
  cat > "$SYSTEMD/mealmind-backup.service" <<'UNIT'
[Unit]
Description=Save the database to the backup bucket
After=network-online.target docker.service

[Service]
Type=oneshot
ExecStart=/usr/local/bin/mealmind backup
UNIT
  cat > "$SYSTEMD/mealmind-backup.timer" <<'UNIT'
[Unit]
Description=Save the database every night

[Timer]
OnCalendar=*-*-* 02:00:00 UTC

[Install]
WantedBy=timers.target
UNIT
  systemctl daemon-reload
  systemctl enable --now mealmind-backup.timer
  systemctl enable mealmind-dns.service
  # A wrong token must not stop the first boot: it can be corrected later (up.ps1 -NewSecrets, then run.ps1 dns).
  systemctl restart mealmind-dns.service || echo "The DNS update failed: journalctl -u mealmind-dns" >&2
}

main() {
  local command="${1:-}"
  [[ $# == 0 ]] || shift
  [[ "$(id -u)" == 0 || -n "${MEALMIND_ETC:-}" ]] || die "run it with sudo"
  cd "$REPO"
  case "$command" in
    update) update ;;
    start) start ;;
    status) compose ps ;;
    logs) compose logs --tail 100 "$@" ;;
    spend) compose exec -T ai-service python -m app.spend ;;
    backup) backup ;;
    restore) restore "$@" ;;
    dns) dns "$@" ;;
    install) install_units ;;
    *) die "usage: mealmind update | start | status | logs [service] | spend | backup | restore <file> | dns [clear]" ;;
  esac
}

# One line, so that bash has read all of it before "git pull" changes this file.
main "$@"; exit
