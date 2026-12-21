"""Loop WSGI entry point. Keep access logs disabled, including at the proxy."""
from http import HTTPStatus
import json
import logging
import os
import time
from pathlib import Path
import re
import secrets
import tempfile

import images
import storage
from validation import IMAGE

WEB = Path(__file__).parent / 'web'
TYPES = {'html':'text/html', 'js':'text/javascript', 'css':'text/css',
         'webmanifest':'application/manifest+json', 'png':'image/png'}
logging.getLogger('psycopg').disabled = True
logging.getLogger('psycopg.pool').disabled = True
token = Path(os.environ.get('LOOP_KEY_FILE', '/run/secrets/key')).read_text().strip()
if len(token) < 32:
    raise RuntimeError('Invalid key')
AUTH = ('Bearer ' + token).encode()
pool = storage.pool()
failures = {}


def unauthorized(env):
    # Bound failed attempts per proxy client and worker. Caddy sets X-Forwarded-For.
    address = env.get('HTTP_X_FORWARDED_FOR', env.get('REMOTE_ADDR', '')).split(',')[-1].strip()
    minute = int(time.monotonic() // 60)
    if len(failures) >= 4096:
        failures.clear()
    key = (address, minute)
    failures[key] = failures.get(key, 0) + 1
    return (429 if failures[key] > 30 else 401), b''


def route(env):
    method, path = env['REQUEST_METHOD'], env['PATH_INFO']
    if method == 'GET':
        if path == '/live':
            return 200, b''
        if path == '/ready':
            with pool.connection() as db, tempfile.NamedTemporaryFile(dir=images.DATA) as probe:
                probe.write(b'1')
                probe.flush()
                db.execute('SELECT id, stamp, body FROM items LIMIT 0')
                if not db.execute('SELECT 1 FROM migrations WHERE version=%s',
                                  (storage.MIGRATIONS[-1].name,)).fetchone():
                    return 503, b''
            return 200, b''
        if path == '/':
            path = '/index.html'
        if re.fullmatch(r'/[\w-]+\.\w+', path):
            file = WEB / path[1:]
            if file.is_file() and file.suffix[1:] in TYPES:
                return 200, file.read_bytes(), TYPES[file.suffix[1:]]
    if not secrets.compare_digest(env.get('HTTP_AUTHORIZATION', '').encode(), AUTH):
        return unauthorized(env)
    if method in ('PUT', 'POST') and not env.get('CONTENT_LENGTH'):
        return 411, b''
    size = int(env.get('CONTENT_LENGTH') or 0)
    if not 0 <= size <= images.LIMIT:
        return 413, b''
    stream = env['wsgi.input']
    if path == '/sync' and method == 'POST':
        body = stream.read(size)
        if len(body) != size:
            raise ValueError
        records = json.loads(body)
        with pool.connection() as db:
            data = storage.merge(db, records)
        return 200, data, 'application/json'
    if re.fullmatch('/images/' + IMAGE, path):
        target = images.DATA / path.split('/')[-1]
        if method == 'PUT':
            with pool.connection() as db:
                images.upload(stream, size, target, db)
            return 200, b''
        if method in ('GET', 'HEAD') and target.is_file():
            os.utime(target, None)
            return 200, target.read_bytes() if method == 'GET' else b'', 'application/octet-stream'
    return 404, b''


def app(env, start_response):
    try:
        status, data, *mime = route(env)
    except (ValueError, KeyError, TypeError, RecursionError, storage.psycopg.DataError):
        status, data, mime = 400, b'', []
    except OverflowError:
        status, data, mime = 413, b'', []
    except (FileExistsError, FileNotFoundError):
        status, data, mime = 409, b'', []
    except Exception:
        status, data, mime = 503, b'', []
    start_response(f'{status} {HTTPStatus(status).phrase}', [
        ('Content-Type', mime[0] if mime else 'text/plain'),
        ('Content-Length', str(len(data))), ('Cache-Control', 'no-store'),
        ('X-Content-Type-Options', 'nosniff'), ('Referrer-Policy', 'no-referrer'),
        ('Content-Security-Policy', "default-src 'self'; img-src 'self' blob:; frame-ancestors 'none'; object-src 'none'; base-uri 'none'")])
    return [data]
