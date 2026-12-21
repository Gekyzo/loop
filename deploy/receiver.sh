#!/bin/bash
# Forced SSH command. Only compatible, transactional migrations are eligible.
set -euo pipefail
umask 077
cd "$(dirname "$0")"
exec 9>.release.lock
flock -n 9
[[ $SSH_ORIGINAL_COMMAND =~ ^release\ ([a-f0-9]{40})\ ([a-f0-9]{64})$ ]] || exit 2
export RELEASE=${BASH_REMATCH[1]}
digest=${BASH_REMATCH[2]}
archive=$(mktemp)
trap 'rm -f "$archive"' EXIT
head -c 536870913 > "$archive"
[[ $(stat -c%s "$archive") -le 536870912 ]]
echo "$digest  $archive" | sha256sum -c -
docker load -i "$archive"
docker image inspect "loop:$RELEASE" "loop-auth:$RELEASE" >/dev/null
previous=$(cat current 2>/dev/null || true)
compose() { docker compose -f compose.prod.yml "$@"; }
compose run -T --rm --no-deps auth-admin migrate </dev/null
compose up -d --no-deps --wait --wait-timeout 90 loop-auth
compose run -T --rm --no-deps migrate </dev/null
if ! compose up -d --no-deps --wait --wait-timeout 90 loop-api ||
   ! curl -fsS --max-time 10 "$(cat origin)/sw.js" | grep -Fq "loop-$RELEASE"; then
    compose stop loop-api
    echo "Release failed. Writes paused. Inspect logs and restore ${previous:-the old service} per RUNBOOK.md." >&2
    exit 1
fi
if [[ $previous != "$RELEASE" ]]; then
    echo "$previous" > previous
    echo "$RELEASE" > current.new
    mv current.new current
fi
printf '%s %s %s\n' "$(date -u +%FT%TZ)" "$RELEASE" "$previous" >> history
