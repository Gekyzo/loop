import hashlib
import os
from pathlib import Path
import re
import tempfile
import time

from PIL import Image
from validation import IMAGE

DATA = Path(os.environ.get('LOOP_DATA', '/images'))
LIMIT = 32 * 1024 * 1024


def digest(path):
    with path.open('rb') as stream:
        return hashlib.file_digest(stream, 'sha256').hexdigest()


def check(path):
    if not 0 < path.stat().st_size <= LIMIT:
        raise ValueError
    try:
        with Image.open(path, formats=['PNG', 'JPEG', 'GIF', 'WEBP']) as image:
            if image.width * image.height > 25000000:
                raise ValueError
            image.verify()
        with Image.open(path) as image:
            image.load()
    except Exception as error:
        raise ValueError from error


def upload(stream, size, target, db):
    with tempfile.NamedTemporaryFile(dir=DATA) as tmp:
        while size:
            chunk = stream.read(min(size, 65536))
            if not chunk:
                raise ValueError
            tmp.write(chunk)
            size -= len(chunk)
        tmp.flush()
        path = Path(tmp.name)
        check(path)
        # Serialize publication with cleanup and library commits.
        from storage import lock
        with db.transaction():
            lock(db)
            try:
                os.link(path, target)
            except FileExistsError:
                if digest(path) != digest(target):
                    raise
                target.touch()


def collect(db):
    from storage import lock
    with db.transaction():
        lock(db)
        used = {row[0] for row in db.execute("SELECT body->>'image' FROM items")}
        cutoff = time.time() - 86400
        for path in DATA.glob('*.img'):
            if re.fullmatch(IMAGE, path.name) and path.name not in used and path.stat().st_mtime < cutoff:
                path.unlink()
