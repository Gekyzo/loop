"""Offline import into an empty Loop database, or verify an identical retry."""
import argparse
import json
from pathlib import Path
import sqlite3

import images
import storage
from validation import validate


def inventory(rows):
    deleted = sum(bool(x.get('deleted')) for x in rows)
    done = sum(bool(x.get('done')) for x in rows)
    size = len(json.dumps(rows, ensure_ascii=False, separators=(',', ':')).encode())
    print(f'{len(rows)-deleted-done} active, {done} completed, {deleted} deleted, {size} bytes')
    if size >= images.LIMIT * .9:
        raise ValueError('Library near sync limit. Implement incremental sync before import.')


def transfer(folder, dry_run):
    source = (folder / 'loop.sqlite').resolve()
    with sqlite3.connect(source.as_uri() + '?mode=ro', uri=True) as db:
        rows = []
        for key, stamp, body in db.execute('SELECT id, stamp, body FROM items'):
            x = validate(json.loads(body))
            if (key, stamp) != (x['id'], x['updated']):
                raise ValueError('Inconsistent SQLite metadata')
            rows.append(x)
    inventory(rows)
    files = {x['image'] for x in rows if 'image' in x}
    for name in files:
        images.check(folder / name)
    print(f'{len(files)} images')
    if dry_run:
        return
    with storage.psycopg.connect(**storage.settings()) as db:
        storage.lock(db)
        expected = {x['id']: x for x in rows}
        existing = dict(db.execute('SELECT id, body FROM items').fetchall())
        if existing and existing != expected:
            raise ValueError('Destination differs from source')
        for name in files:
            path = folder / name
            with path.open('rb') as stream:
                images.upload(stream, path.stat().st_size, images.DATA / name, db)
            if images.digest(path) != images.digest(images.DATA / name):
                raise ValueError('Image mismatch')
        storage.merge(db, rows)
        actual = db.execute('SELECT id, stamp, body FROM items').fetchall()
        if {k: (s, x) for k, s, x in actual} != {x['id']: (x['updated'], x) for x in rows}:
            raise ValueError('Metadata mismatch')
    print('Verified records and image checksums')


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('folder', type=Path)
    parser.add_argument('--dry-run', action='store_true')
    args = parser.parse_args()
    transfer(args.folder, args.dry_run)
