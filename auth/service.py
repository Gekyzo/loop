import hashlib
import json
import logging
import os
from pathlib import Path
import re
import secrets
import sys
import psycopg
from psycopg_pool import ConnectionPool
from argon2 import PasswordHasher
from argon2.exceptions import VerifyMismatchError

logging.disable(logging.CRITICAL)
hasher = PasswordHasher(time_cost=3, memory_cost=32768, parallelism=1)
files = sorted(Path('database/migrations').glob('*.sql'))
settings = dict(connect_timeout=3, options='-c statement_timeout=5000')
if 'PGPASSWORD_FILE' in os.environ:
    settings['password'] = Path(os.environ['PGPASSWORD_FILE']).read_text().strip()


def username(value):
    name = value.strip().lower()
    if not re.fullmatch('[a-z0-9_.-]{1,64}', name):
        raise ValueError
    return name


def password(value):
    if not isinstance(value, str) or not 15 <= len(value) <= 128:
        raise ValueError
    value.encode()
    return value


def revoke(db, uid):
    db.execute('UPDATE sessions SET revoked=now() WHERE principal=%s AND revoked IS NULL', (uid,))


def admin(db, action, name=None):
    db.execute('SELECT pg_advisory_xact_lock(740901)')
    if action == 'migrate':
        db.execute('CREATE TABLE IF NOT EXISTS migrations(version text PRIMARY KEY, applied timestamptz DEFAULT now())')
        for file in files:
            if not db.execute('SELECT version FROM migrations WHERE version=%s', (file.name,)).fetchone():
                db.execute(file.read_text())
                db.execute('INSERT INTO migrations(version) VALUES (%s)', (file.name,))
        return
    if action == 'cleanup':
        db.execute('DELETE FROM sessions WHERE expires<=now() OR revoked IS NOT NULL')
        return
    name = username(name)
    row = db.execute('SELECT id FROM users WHERE username=%s FOR UPDATE', (name,)).fetchone()
    if action == 'create' and not row:
        if db.execute('SELECT 1 FROM users').fetchone():
            raise ValueError
        digest = hasher.hash(password(sys.stdin.read().removesuffix('\n')))
        row = db.execute('INSERT INTO users(username,password_hash) VALUES (%s,%s) RETURNING id',
                         (name, digest)).fetchone()
        db.execute("INSERT INTO app_access VALUES (%s,'loop',true)", row)
    uid, = row
    if action == 'reset':
        digest = hasher.hash(password(sys.stdin.read().removesuffix('\n')))
        db.execute('UPDATE users SET password_hash=%s, changed=now() WHERE id=%s', (digest, uid))
    if action in ('reset','revoke-all'):
        revoke(db, uid)
    elif action != 'create' or not allowed(db, uid):
        raise ValueError
    return uid


def allowed(db, uid):
    return db.execute("""SELECT 1 FROM app_access a JOIN applications p ON p.code=a.app
        JOIN users u ON u.id=a.principal WHERE principal=%s AND app='loop'
        AND approved AND enabled AND active""", (uid,)).fetchone()


def limited(db, address, name):
    blocked = False
    for offset, value, limit in [(0,address,30), (65536,name,10)]:
        bucket = offset + int.from_bytes(hashlib.sha256(value.encode()).digest()[:2])
        count, = db.execute("""INSERT INTO login_limits VALUES (%s,now(),1)
            ON CONFLICT(bucket) DO UPDATE SET
            attempts=CASE WHEN login_limits.started<=now()-interval '1 minute' THEN 1
                          ELSE least(login_limits.attempts+1,100) END,
            started=CASE WHEN login_limits.started<=now()-interval '1 minute' THEN now()
                         ELSE login_limits.started END RETURNING attempts""", (bucket,)).fetchone()
        blocked |= count > limit
    db.commit()
    return blocked


def digest(token):
    return hashlib.sha256(token.encode()).digest()


def handle(db, op, data):
    if op == '/ready':
        return (200 if db.execute('SELECT version FROM migrations WHERE version=%s',
                                  (files[-1].name,)).fetchone() else 503), {}
    token = data['token']
    fields = data['fields']
    if op != '/login':
        row = db.execute("""SELECT principal,username,expires FROM sessions JOIN users ON principal=users.id
            WHERE digest=%s AND app='loop' AND revoked IS NULL AND expires>clock_timestamp()""",
            (digest(token),)).fetchone()
        if op == '/logout':
            db.execute("UPDATE sessions SET revoked=now() WHERE digest=%s AND app='loop' AND revoked IS NULL",
                       (digest(token),))
            return 200, {}
        if not row:
            return 401, {}
        uid, name, expiry = row
        if not allowed(db, uid):
            return 403, {}
        if op == '/session':
            return 200, dict(id=str(uid), username=name, expires=expiry.isoformat())
        if op != '/password' or str(uid) != data['owner']:
            return 403, {}
        new = password(fields['newPassword'])
    else:
        name = username(fields['username'])
    secret = password(fields['password'])
    if limited(db, data['address'], name):
        return 429, {}
    row = db.execute('SELECT id,password_hash FROM users WHERE username=%s FOR UPDATE', (name,)).fetchone()
    try:
        hasher.verify(row[1] if row else dummy, secret)
    except VerifyMismatchError:
        return 401, {}
    if not row or not allowed(db, row[0]) or str(row[0]) != data['owner']:
        return 403, {}
    uid = row[0]
    if op == '/password':
        if not db.execute("""SELECT 1 FROM sessions WHERE digest=%s AND principal=%s
                AND app='loop' AND revoked IS NULL AND expires>clock_timestamp() FOR UPDATE""",
                          (digest(token), uid)).fetchone():
            return 401, {}
        db.execute('UPDATE users SET password_hash=%s,changed=now() WHERE id=%s',(hasher.hash(new),uid))
        revoke(db, uid)
        return 200, {}
    token = secrets.token_urlsafe(32)
    expiry, = db.execute("""INSERT INTO sessions(digest,principal,app) VALUES (%s,%s,'loop')
                            RETURNING expires""", (digest(token), uid)).fetchone()
    return 200, dict(token=token, id=str(uid), username=name, expires=expiry.isoformat())


def app(env, start):
    code, result = 403, {}
    try:
        if secrets.compare_digest(env.get('HTTP_X_CLIENT','').encode(), client):
            size = int(env['CONTENT_LENGTH'])
            if env['REQUEST_METHOD'] != 'POST' or not 0 < size <= 16384:
                raise ValueError
            data = json.loads(env['wsgi.input'].read(size))
            with pool.connection() as db:
                code, result = handle(db, env['PATH_INFO'], data)
    except (ValueError, KeyError, TypeError, AttributeError, RecursionError):
        code, result = 400, {}
    except Exception:
        code, result = 503, {}
    start(f'{code} Response', [('Content-Type','application/json'),('Cache-Control','no-store')])
    return [json.dumps(result).encode()]


if __name__ == '__main__':
    try:
        with psycopg.connect(**settings) as db:
            result = admin(db, *sys.argv[1:])
        if result:
            print(result)
    except Exception:
        sys.exit('Auth administration failed')
elif os.environ.get('PGUSER') == 'auth_app':
    client = Path('/run/secrets/client').read_bytes().strip()
    if len(client) < 32:
        raise RuntimeError
    dummy = hasher.hash(secrets.token_urlsafe())
    pool = ConnectionPool(kwargs=settings, min_size=0, max_size=1, timeout=3)
