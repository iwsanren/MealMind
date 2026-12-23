#!/usr/bin/env bash
# Tries mealmind.sh without a server: aws, docker, git, curl and systemctl are replaced by small stand-ins that write
# down how they were called.      bash deploy/aws/server/mealmind-test.sh
set -euo pipefail

source_root="$(cd "$(dirname "$0")/../../.." && pwd)"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
export CALLS="$work/calls" FAKE="$work/fake"
export MEALMIND_ETC="$work/etc" MEALMIND_REPO="$work/repo" MEALMIND_SYSTEMD="$work/systemd" MEALMIND_RUN="$work/run"
export MEALMIND_RETRY_SECONDS=0
mkdir -p "$work/bin" "$FAKE" "$MEALMIND_ETC" "$MEALMIND_REPO" "$MEALMIND_SYSTEMD"
cp -r "$source_root/deploy" "$MEALMIND_REPO/deploy"
printf 'AWS_REGION=eu-west-1\nDOMAIN=mealmind-test.duckdns.org\nBACKUP_BUCKET=test-bucket\n' > "$MEALMIND_ETC/config"

fake() { printf '#!/usr/bin/env bash\necho "%s $*" >> "$CALLS"\n%s\n' "$1" "$2" > "$work/bin/$1"; chmod +x "$work/bin/$1"; }
fake aws '
[[ ! -e "$FAKE/aws-down" ]] || exit 255
case "$*" in
  *OPENAI_API_KEY*) cat "$FAKE/openai" ;;
  *DUCKDNS_TOKEN*) cat "$FAKE/duckdns" ;;
  "s3 cp s3://"*) printf "%s\n" "-- a backup" "-- Dump completed" | gzip > "$4" ;;
esac'
fake docker '
[[ ! -e "$FAKE/build-fails" || "$*" != *" build"* ]] || exit 1
[[ "$*" != *mysqldump* ]] || printf "%s\n" "-- a backup" "-- Dump completed"'
fake git '[[ "$1" != log ]] || echo "abc1234 a commit"'
fake curl 'cat >> "$FAKE/curl-input"; cat "$FAKE/duckdns-answer"'
fake systemctl ''
export PATH="$work/bin:$PATH"

failed=0
mealmind() { bash "$MEALMIND_REPO/deploy/aws/server/mealmind.sh" "$@"; }
reset() { : > "$CALLS"; rm -f "$FAKE"/*; echo None > "$FAKE/openai"; echo test-token > "$FAKE/duckdns"; echo OK > "$FAKE/duckdns-answer"; }
check() { # check NAME COMMAND...
  local name="$1"
  shift
  if "$@"; then echo "ok    $name"; else echo "FAIL  $name"; failed=1; fi
}
called() { grep -qF -- "$1" "$CALLS"; }
not() { ! "$@"; }
env_file="$MEALMIND_REPO/.env.prod"

reset
echo sk-first_key-1 > "$FAKE/openai"
output="$(mealmind start 2>&1)"
check "start makes the settings with the domain" grep -qx "SITE_ADDRESS=mealmind-test.duckdns.org" "$env_file"
check "start puts the key from AWS into them" grep -qx "OPENAI_API_KEY=sk-first_key-1" "$env_file"
check "only the owner can read the settings" test "$(stat -c %a "$env_file")" = 600
check "start prints no secret" not grep -qE "sk-first|$(sed -n 's/^MYSQL_PASSWORD=//p' "$env_file")" <<< "$output"
check "no secret is an argument of a program" not called "sk-first"
check "start waits until the site is up" called "up -d --wait"
password="$(grep '^MYSQL_PASSWORD=' "$env_file")"

reset
echo sk-second > "$FAKE/openai"
mealmind update > /dev/null
check "update gets the new code" called "git pull"
check "update uses a new key" grep -qx "OPENAI_API_KEY=sk-second" "$env_file"
check "there is only one key in the settings" test "$(grep -c '^OPENAI_API_KEY=' "$env_file")" = 1
check "the database password never changes" grep -qxF "$password" "$env_file"

reset
output="$(mealmind start)"
check "without a key the site starts anyway" called "up -d --wait"
check "and says so" grep -q "No OpenAI key" <<< "$output"

reset
touch "$FAKE/aws-down"
cp "$env_file" "$work/before"
check "start stops when AWS cannot be asked" not mealmind start 2> /dev/null
check "and keeps the settings" cmp -s "$env_file" "$work/before"
check "and changes no container" not called "docker"

reset
touch "$FAKE/build-fails"
check "a build that fails is an error" not mealmind start
check "and the old version keeps running" not called "rm --stop"

reset
mealmind dns > /dev/null
check "dns asks DuckDNS for the address of the server" \
  grep -qF "domains=mealmind-test&token=test-token&ip=\"" "$FAKE/curl-input"
check "the token is not an argument of curl" not called "test-token"
touch "$FAKE/aws-down"
mealmind dns clear > /dev/null
check "dns clear works at a shutdown without AWS" grep -qF "ip=127.0.0.1\"" "$FAKE/curl-input"
echo KO > "$FAKE/duckdns-answer"
check "a refused update is an error" not mealmind dns 2> /dev/null

reset
mealmind backup > /dev/null
file="$(basename "$(ls "$MEALMIND_REPO"/backups/*.gz)")"
check "backup copies the file to the bucket" called "s3 cp backups/$file s3://test-bucket/backups/$file"

reset
check "restore needs a yes" not mealmind restore mealmind-20260101-020000.sql.gz <<< "no"
check "and changes nothing without it" not called "DROP DATABASE"
mealmind restore mealmind-20260101-020000.sql.gz <<< "yes" > /dev/null
check "restore replaces the database" called "DROP DATABASE"
check "restore takes only names of backups" not mealmind restore ../../etc/passwd 2> /dev/null

reset
mealmind install
check "install starts the backup every night" called "enable --now mealmind-backup.timer"
check "install updates the DNS name at every boot" called "enable mealmind-dns.service"
check "an unknown command is an error" not mealmind format-disk 2> /dev/null

if [[ $failed == 0 ]]; then echo "All checks passed."; else echo "Some checks failed."; fi
exit $failed
