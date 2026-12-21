#!/bin/bash
# Use only the disposable project created by stack.sh.
set -euo pipefail
[[ $COMPOSE_PROJECT_NAME =~ ^looptest[0-9]+$ ]]
admin() { docker compose exec -T postgres psql -v ON_ERROR_STOP=1 -U postgres "$@"; }
admin <<'SQL'

CREATE DATABASE rehearsal OWNER loop_owner;
REVOKE ALL ON DATABASE rehearsal FROM PUBLIC;
GRANT CONNECT ON DATABASE rehearsal TO loop_app;
CREATE DATABASE neighbor;
REVOKE ALL ON DATABASE neighbor FROM PUBLIC;
SQL
admin -d rehearsal <<'SQL'
ALTER DEFAULT PRIVILEGES FOR ROLE loop_owner IN SCHEMA public
  GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO loop_app;
SQL
# Use local socket trust inside this throwaway Postgres container to set ephemeral passwords.
for role in loop_owner loop_app; do
    printf "ALTER ROLE %s PASSWORD '%s';\n" "$role" "$LOOP_DB_PASSWORD" | admin
done
runner() {
    docker compose run -T --rm --no-deps -e PGUSER="$1" -e PGDATABASE=rehearsal api python -
}
runner loop_owner <<'PY'
import storage
storage.migrate()
storage.migrate()
PY
runner loop_app <<'PY'
import storage
with storage.psycopg.connect(**storage.settings()) as db:
    assert storage.merge(db, []) == b'[]'
    assert db.execute("""SELECT has_schema_privilege('public','CREATE'),
        has_database_privilege('neighbor','CONNECT'),
        has_table_privilege('items','DELETE'),
        has_table_privilege('migrations','UPDATE')""").fetchone() == (False,)*4
PY
runner loop_owner <<'PY'
import storage, tempfile
from pathlib import Path
with tempfile.TemporaryDirectory() as folder:
    file = Path(folder)/'002_failure.sql'
    file.write_text('ALTER TABLE items DROP COLUMN stamp; SELECT 1/0;')
    storage.MIGRATIONS.append(file)
    try:
        storage.migrate()
    except storage.psycopg.errors.DivisionByZero:
        pass
    else:
        raise AssertionError('Expected migration failure')
    with storage.psycopg.connect(**storage.settings()) as db:
        db.execute('SELECT stamp FROM items LIMIT 0')
        assert db.execute('SELECT count(*) FROM migrations').fetchone() == (1,)
PY
# Restore an independent matched pair while the browser is closed and no clients write.
docker compose exec -T postgres pg_dump -U postgres -Fc loop > build/test.dump
docker compose exec -T api tar -C /images --exclude=key -cf - . > build/test.tar
admin -c 'CREATE DATABASE restored'
docker compose exec -T postgres pg_restore -U postgres -e -d restored < build/test.dump
docker compose cp build/test.tar api:/tmp/test.tar
docker compose exec -T -e PGUSER=postgres api python - <<'PY'
import images, storage, tarfile
from pathlib import Path
with tarfile.open('/tmp/test.tar') as archive:
    archive.extractall('/tmp/restored', filter='data')
def read(name):
    with storage.psycopg.connect(dbname=name, **storage.settings()) as db:
        return db.execute('SELECT id, stamp, body FROM items ORDER BY id').fetchall()
rows = read('loop')
assert rows == read('restored')
names = [x['image'] for _, _, x in rows if 'image' in x]
assert names
for name in names:
    assert images.digest(images.DATA/name) == images.digest(Path('/tmp/restored')/name)
PY
docker compose stop api loop-auth
for pair in loop-auth:loop api:auth; do
    docker compose run --rm --no-deps -T "${pair%:*}" python - "${pair#*:}" <<'PY'
import psycopg, sys
try:
    psycopg.connect(dbname=sys.argv[1],connect_timeout=4)
except psycopg.OperationalError as error:
    assert 'permission denied for database' in str(error)
else:
    raise AssertionError('Cross-database connection allowed')
PY
done
docker compose up -d --wait loop-auth api
docker compose run --rm -T --no-deps --entrypoint python auth-admin - <<'PY'
import service, tempfile
from pathlib import Path
with tempfile.TemporaryDirectory() as folder:
    file = Path(folder)/'002.sql'
    file.write_text('ALTER TABLE users DROP COLUMN active; SELECT 1/0')
    service.files.append(file)
    try:
        with service.psycopg.connect(**service.settings) as db:
            service.admin(db,'migrate')
    except service.psycopg.errors.DivisionByZero:
        pass
    else:
        raise AssertionError
    with service.psycopg.connect(**service.settings) as db:
        db.execute('SELECT active FROM users LIMIT 0')
        assert db.execute('SELECT count(*) FROM migrations').fetchone()==(1,)
PY
docker compose exec -T postgres pg_dump -U postgres -Fc auth > "$fixture/auth.dump"
admin -c 'CREATE DATABASE restored_auth OWNER auth_owner'
docker compose exec -T postgres pg_restore -U postgres -e -d restored_auth < "$fixture/auth.dump"
admin -d restored_auth -c 'UPDATE sessions SET revoked=now()'
test "$(admin -At -d restored_auth -c 'SELECT count(*) FROM users')" = 1
test "$(admin -At -d restored_auth -c 'SELECT count(*) FROM sessions WHERE revoked IS NULL')" = 0
