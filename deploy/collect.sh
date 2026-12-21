#!/bin/bash
# Called under the snapshot lock. Use the one-shot maintenance slot so
# both runtime connections remain available to the web workers.
set -euo pipefail
docker compose -f compose.prod.yml run --rm --no-deps -T -v loop_pictures:/images migrate python - <<'PY'
import images, storage
with storage.psycopg.connect(**storage.settings()) as db:
    images.collect(db)
PY
