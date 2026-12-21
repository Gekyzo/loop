import http.client
from http.cookies import SimpleCookie
import json
import os
from pathlib import Path
from uuid import UUID

origin = os.environ['LOOP_ORIGIN']
owner = str(UUID(os.environ['LOOP_OWNER']))
client = Path('/run/secrets/client').read_text().strip()
cookie = '__Host-loop_session'
if len(client) < 32 or not origin.startswith(('https://','http://127.0.0.1:', 'http://localhost:')):
    raise RuntimeError


def call(op, token='', fields=None, address=''):
    conn = http.client.HTTPConnection('loop-auth', 8091, timeout=7)
    try:
        body = json.dumps(dict(token=token, owner=owner, fields=fields, address=address),
                          ensure_ascii=False).encode()
        conn.request('POST', '/'+op, body, {'X-Client':client, 'Content-Type':'application/json'})
        response = conn.getresponse()
        data = json.loads(response.read(4096))
        if response.status == 200 and op in ('login','session') and data.pop('id') != owner:
            return 403, {}
        return response.status, data
    finally:
        conn.close()


def authorize(env):
    method, path = env['REQUEST_METHOD'], env['PATH_INFO']
    native = env.get('HTTP_X_LOOP') == 'android'
    auth = env.get('HTTP_AUTHORIZATION','')
    op = path[6:] if path.startswith('/auth/') else None
    if origin.startswith('https:') and env.get('HTTP_X_FORWARDED_PROTO') != 'https':
        return 403, b'{}'
    if native:
        if 'HTTP_ORIGIN' in env or 'HTTP_COOKIE' in env or 'HTTP_SEC_FETCH_SITE' in env:
            return 403, b'{}'
        if auth and (not auth.startswith('Bearer ') or op == 'login'):
            return 401, b'{}'
        token = auth[7:]
    else:
        if auth or env.get('HTTP_X_LOOP') != 'web':
            return 401, b'{}'
        if env.get('HTTP_ORIGIN', origin if method in ('GET','HEAD') else '') != origin:
            return 403, b'{}'
        cookies = SimpleCookie(env.get('HTTP_COOKIE',''))
        token = cookies[cookie].value if cookie in cookies else ''
    if len(token) > 128:
        return 401, b'{}'
    fields = {}
    if op is not None:
        if op not in ('login','logout','password','session'):
            return 404, b'{}'
        if method != ('GET' if op == 'session' else 'POST'):
            return 405, b'{}'
        if method == 'POST':
            if env.get('CONTENT_TYPE','').split(';')[0].strip().lower() != 'application/json':
                return 415, b'{}'
            size = int(env.get('CONTENT_LENGTH') or 0)
            if not 0 < size <= 8192:
                return 413, b'{}'
            fields = json.loads(env['wsgi.input'].read(size).decode())
            keys = {'login':{'username','password'}, 'password':{'password','newPassword'}, 'logout':set()}
            if not isinstance(fields,dict) or fields.keys() != keys[op] or any(
                    not isinstance(v,str) or len(v)>128 for v in fields.values()):
                return 400, b'{}'
    if not token and op not in ('login','logout'):
        return 401, b'{}'
    address = env['REMOTE_ADDR']
    if origin.startswith('https:'):
        address = env.get('HTTP_X_FORWARDED_FOR',address).split(',')[-1].strip()
    code, data = call(op or 'session', token, fields, address)
    if code == 200 and not op:
        return None
    if not native and code == 200 and op in ('login','logout','password'):
        value = data.pop('token','')
        age = 2592000 if value else 0
        env['loop.cookie'] = f'{cookie}={value}; Secure; HttpOnly; SameSite=Strict; Path=/; Max-Age={age}'
    return code, json.dumps(data).encode()
