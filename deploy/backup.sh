#!/bin/bash
# Run as the host backup operator with an initialized encrypted off-host restic repository.
set -euo pipefail
umask 077
cd "$(dirname "$0")"
exec 9>.release.lock
flock -n 9
RELEASE=$(cat current)
export RELEASE
compose() { docker compose -f compose.prod.yml "$@"; }
stage=$(mktemp -d)
trap 'rm -rf "$stage"' EXIT
resume() { compose up -d --no-deps --wait loop-api; }
compose stop loop-api
trap resume ERR
docker exec "${DB_CONTAINER:-pwa-server-db-1}" sh -ec \
    'PGPASSWORD="$POSTGRES_PASSWORD" pg_dump -h 127.0.0.1 -U "$POSTGRES_USER" -Fc loop' > "$stage/loop.dump"
compose run -T --rm --no-deps loop-api tar -C /images -cf - . > "$stage/images.tar"
docker exec "${DB_CONTAINER:-pwa-server-db-1}" sh -ec \
    'PGPASSWORD="$POSTGRES_PASSWORD" pg_dump -h 127.0.0.1 -U "$POSTGRES_USER" -Fc auth' > "$stage/auth.dump"
docker exec -i "${DB_CONTAINER:-pwa-server-db-1}" pg_restore -l < "$stage/auth.dump" | grep 'TABLE DATA public users'
cp current "$stage/"
resume
trap - ERR
(cd "$stage" && sha256sum current loop.dump auth.dump images.tar > SHA256SUMS && restic backup --tag loop loop.dump auth.dump images.tar current SHA256SUMS)
compose run -T --rm --no-deps auth-admin cleanup </dev/null
bash collect.sh
