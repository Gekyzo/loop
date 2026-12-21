#!/bin/bash
# Loop-only rolling snapshots. All writers publish images before referencing
# them. Hold the same lock as collection so every dumped reference survives.
set -euo pipefail
umask 077
cd "$(dirname "$0")"
exec 9>.release.lock
flock -w 60 9
RELEASE=$(cat current)
export RELEASE
compose() { docker compose -f compose.prod.yml "$@"; }
mkdir -p snapshots
stage=$(mktemp -d snapshots/.pending.XXXXXXXX)
trap 'rm -rf "$stage"' EXIT
docker exec "${DB_CONTAINER:-pwa-server-db-1}" sh -ec \
    'PGPASSWORD="$POSTGRES_PASSWORD" pg_dump -h 127.0.0.1 -U "$POSTGRES_USER" -Fc loop' > "$stage/loop.dump"
docker exec -i "${DB_CONTAINER:-pwa-server-db-1}" pg_restore -l < "$stage/loop.dump" | grep 'TABLE DATA public items'
compose exec -T loop-api tar -C /images --exclude=tmp* -cf - . > "$stage/images.tar"
tar -tf "$stage/images.tar" >/dev/null
docker exec "${DB_CONTAINER:-pwa-server-db-1}" sh -ec \
    'PGPASSWORD="$POSTGRES_PASSWORD" pg_dump -h 127.0.0.1 -U "$POSTGRES_USER" -Fc auth' > "$stage/auth.dump"
docker exec -i "${DB_CONTAINER:-pwa-server-db-1}" pg_restore -l < "$stage/auth.dump" | grep 'TABLE DATA public users'
cp current "$stage/"
(cd "$stage" && sha256sum current loop.dump auth.dump images.tar > SHA256SUMS && sha256sum -c SHA256SUMS)
mv "$stage" "snapshots/$(date -u +%Y%m%dT%H%M%SZ)"
trap - EXIT
find snapshots -mindepth 1 -maxdepth 1 -type d -name '20??????T??????Z' -mtime +6 -exec rm -rf -- {} +
compose run -T --rm --no-deps auth-admin cleanup </dev/null
bash collect.sh
