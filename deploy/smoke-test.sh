#!/usr/bin/env bash
# Checks a running deployment from the outside. Free: it never asks for a recommendation.
# Usage:  bash deploy/smoke-test.sh https://HOST [--ports]        --ports: also check that nothing else is open
#         INSECURE=1 bash deploy/smoke-test.sh https://localhost  for a certificate that is not public (local test)
set -uo pipefail

url="${1:?Usage: bash deploy/smoke-test.sh https://HOST [--ports]}"
url="${url%/}"
curl_options=(-sS --max-time 15)
[[ "${INSECURE:-}" == "1" ]] && curl_options+=(-k)
failed=0

report() {      # report NAME EXPECTED ACTUAL
  if [[ "$3" == "$2" ]]; then echo "ok    $1"; else echo "FAIL  $1: expected $2, got $3"; failed=1; fi
}
status() { curl "${curl_options[@]}" -o /dev/null -w '%{http_code}' "$@"; }

report "the start page"                          200 "$(status "$url/")"
report "a page of the app opened directly"       200 "$(status "$url/admin/evaluations")"
report "a missing asset is not the start page"   404 "$(status "$url/assets/nope.js")"
report "the public meals (backend and database)" 200 "$(status "$url/api/v1/meals/public")"
report "the evaluation runs"                     200 "$(status "$url/api/v1/evaluations")"
report "traces need a login"                     401 "$(status "$url/api/v1/debug/traces/export?sourceMode=PUBLIC")"
report "the internal API is not reachable"       404 "$(status -X POST "$url/internal/v1/traces")"
report "the internal API, written differently"   404 "$(status --path-as-is -X POST "$url/api/../internal/v1/traces")"

headers="$(curl "${curl_options[@]}" -D - -o /dev/null "$url/" | tr 'A-Z' 'a-z')"
for name in strict-transport-security content-security-policy x-content-type-options; do
  report "header $name" yes "$(grep -q "^$name:" <<< "$headers" && echo yes || echo no)"
done

if [[ "${2:-}" == "--ports" ]]; then
  host="${url#https://}"; host="${host%%[:/]*}"
  report "http leads to https" 308 "$(status "http://$host/")"
  for port in 3306 3307 5173 8000 8080; do
    report "port $port is closed" closed \
      "$(timeout 4 bash -c "exec 3<>/dev/tcp/$host/$port" 2> /dev/null && echo open || echo closed)"
  done
fi

if [[ $failed == 0 ]]; then echo "All checks passed."; else echo "Some checks failed."; fi
exit $failed
