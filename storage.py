import json
import os
from pathlib import Path

import psycopg
from psycopg.types.json import Jsonb
from psycopg_pool import ConnectionPool

from validation import validate
from images import DATA, LIMIT

MIGRATIONS = sorted(Path(__file__).parent.glob('database/migrations/*.sql'))


def settings():
    options = dict(connect_timeout=4, options='-c statement_timeout=15000')
    if 'PGPASSWORD_FILE' in os.environ:
        options['password'] = Path(os.environ['PGPASSWORD_FILE']).read_text().strip()
    return options


def pool():
    return ConnectionPool(kwargs=settings(), min_size=0, max_size=1, timeout=5)


def lock(db):
    db.execute('SELECT pg_advisory_xact_lock(1280266064)')


def migrate():
    with psycopg.connect(**settings()) as db:
        lock(db)
        db.execute('CREATE TABLE IF NOT EXISTS migrations(version text PRIMARY KEY)')
        for file in MIGRATIONS:
            if not db.execute('SELECT 1 FROM migrations WHERE version=%s', (file.name,)).fetchone():
                db.execute(file.read_text())
                db.execute('INSERT INTO migrations VALUES (%s)', (file.name,))


def merge(db, records):
    if not isinstance(records, list):
        raise ValueError
    with db.transaction():
        lock(db)
        library = {row[0]: row[1] for row in db.execute('SELECT id, body FROM items')}
        changes = {}
        for raw in records:
            x = validate(raw)
            old = library.get(x['id'])
            if old and (old.get('deleted') or
                        (not x.get('deleted') and old['updated'] >= x['updated'])):
                continue
            changes[x['id']] = library[x['id']] = x
        for x in changes.values():
            if 'image' in x and not (DATA / x['image']).is_file():
                raise FileNotFoundError
        payload = json.dumps(list(library.values()), ensure_ascii=False,
                             allow_nan=False, separators=(',', ':')).encode()
        if len(payload) > LIMIT:
            raise OverflowError
        with db.cursor() as cursor:
            cursor.executemany('''INSERT INTO items VALUES (%s,%s,%s)
                ON CONFLICT(id) DO UPDATE SET stamp=excluded.stamp, body=excluded.body''',
                [(x['id'], x['updated'], Jsonb(x)) for x in changes.values()])
        return payload


if __name__ == '__main__':
    migrate()
