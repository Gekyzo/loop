#!/bin/bash
set -euo pipefail
export COMPOSE_PROJECT_NAME=looptest$$ PORT=18736 LOOP_DB_PASSWORD=$(openssl rand -hex 32)
export LOOP_IMAGE=loop:${GITHUB_SHA:-test}
trap 'docker compose down -v' EXIT
docker build --build-arg RELEASE="${GITHUB_SHA:-test}" -t "$LOOP_IMAGE" .
docker compose up -d --wait --no-build
test_api() {
    docker compose exec -T api python - "$@"
}
docker compose cp tests/test_sync.py api:/tmp/test_sync.py
docker compose exec -T api python -m unittest discover -s /tmp -p test_sync.py
docker compose up -d --no-deps --force-recreate --wait api
test_api <<'PY'
import storage, images
with storage.psycopg.connect(**storage.settings()) as db:
    assert db.execute('select count(*) from items').fetchone()[0] >= 2
    assert list(images.DATA.glob('*.img'))
PY
mkdir -p build/browser
# Build a fixture for an older installed worker without rebuilding the candidate.
export PRIOR_IMAGE=loop:prior-$COMPOSE_PROJECT_NAME
docker build -t "$PRIOR_IMAGE" - <<EOF
FROM $LOOP_IMAGE
USER root
RUN sed -i "1cconst cache = 'loop-prior'" web/sw.js
USER 10001:10001
EOF
LOOP_IMAGE="$PRIOR_IMAGE" docker compose up -d --no-deps --wait api
npm install --prefix build/browser --no-audit --no-fund --ignore-scripts playwright-core@1.56.1
NODE_PATH="$PWD/build/browser/node_modules" TEST_KEY=$(docker compose exec -T api cat /images/key) timeout 60 node tests/browser.cjs
bash tests/rehearse.sh
LOOP_IMAGE="$PRIOR_IMAGE" docker compose up -d --no-deps --wait api
curl -fsS "http://127.0.0.1:$PORT/sw.js" | grep loop-prior
docker compose up -d --no-deps --wait api
docker image rm "$PRIOR_IMAGE"
