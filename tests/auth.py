"""Destructive cases confined to stack.sh's disposable Compose project."""
from concurrent.futures import ThreadPoolExecutor
from http.client import HTTPConnection
from pathlib import Path
import json
import os
import secrets
import subprocess
import sys
import time
import uuid

assert os.environ['COMPOSE_PROJECT_NAME'].startswith('looptest')
password = Path(sys.argv[1]).read_text().strip()
port = int(os.environ['PORT'])
origin = f'http://127.0.0.1:{port}'
image = '/images/'+str(uuid.uuid4())+'.img'


def compose(*args, data=b''):
    return subprocess.check_output(['docker','compose',*args], input=data)


def sql(query):
    return compose('exec','-T','postgres','psql','-XAt','-v','ON_ERROR_STOP=1','-U','postgres','auth',
                   data=query.encode()).decode().strip()


def request(path, fields=None, token=None, method=None, extra=None):
    headers = {'Content-Type':'application/json','X-Loop':'android'}
    if token:
        headers['Authorization'] = 'Bearer '+token
    headers.update(extra or {})
    conn = HTTPConnection('127.0.0.1', port, timeout=12)
    try:
        conn.request(method or ('GET' if fields is None else 'POST'), path,
                     None if fields is None else json.dumps(fields).encode(),headers)
        r = conn.getresponse()
        return r.status, r.headers, r.read()
    finally:
        conn.close()


def login(value=password):
    return request('/auth/login',dict(username='ciro',password=value))


def issue():
    status, headers, body = login()
    assert status == 200 and not headers.get('Set-Cookie')
    return json.loads(body)['token']


def denied(token, expected):
    for path,method,data in [('/sync','POST',[]),(image,'GET',None),(image,'HEAD',None),(image,'PUT',{})]:
        status = request(path,data,token,method)[0]
        assert status == expected, (method,status,expected)


assert sql("""SELECT has_database_privilege('auth_app','loop','CONNECT'),
 has_database_privilege('loop_app','auth','CONNECT'),
 has_table_privilege('auth_app','migrations','UPDATE'),
 has_table_privilege('auth_app','app_access','UPDATE'),
 has_table_privilege('auth_app','users','INSERT'),
 has_schema_privilege('auth_app','public','CREATE')""") == 'f|f|f|f|f|f'
assert sql("SELECT count(*) FROM users WHERE password_hash LIKE '$argon2id$%'") == '1'
assert sql("SELECT bool_and(octet_length(digest)=32) FROM sessions") == 't'
denied('old-key',401)
for headers in [{'Origin':origin},{'Cookie':'foo=x'},{'X-Loop':'web','Origin':'https://sibling.invalid'}]:
    assert request('/auth/login',{},extra=headers)[0] == 403
assert request('/auth/login',{'x':'x'*8192})[0] == 413
assert request('/auth/login',{'password':42,'username':'x'})[0] == 400
assert request('/auth/login',{},extra={'Content-Type':'text/plain'})[0] == 415
sql('DELETE FROM login_limits')
assert login('x'*16)[0] == 401
start = time.monotonic()
one = issue()
print('Login ms',round(1000*(time.monotonic()-start)))
two = issue()
for _ in range(2):
    assert request('/auth/logout',{},one)[0] == 200
denied(one,401)
assert request('/auth/session',token=two)[0] == 200
compose('restart','loop-auth')
compose('up','--wait','-d','loop-auth')
assert request('/auth/session',token=two)[0] == 200
for table,field in [('users','active'),('app_access','approved'),('applications','enabled')]:
    sql(f'UPDATE {table} SET {field}=false')
    denied(two,403)
    sql(f'UPDATE {table} SET {field}=true')
sql("INSERT INTO applications VALUES ('other'); INSERT INTO app_access SELECT id,'other',true FROM users; UPDATE sessions SET app='other'")
denied(two,401)
sql("UPDATE sessions SET app='loop'")
real = os.environ['LOOP_OWNER']
os.environ['LOOP_OWNER'] = str(uuid.uuid4())
compose('up','-d','--wait','--no-deps','api')
denied(two,403)
os.environ['LOOP_OWNER'] = real
compose('up','-d','--wait','--no-deps','api')
compose('stop','loop-auth')
denied(two,503)
compose('up','--wait','-d','loop-auth')
sql('UPDATE sessions SET expires=now()')
denied(two,401)
one, two = issue(), issue()
new = secrets.token_urlsafe(32)
assert request('/auth/password',dict(password=password,newPassword=new),one)[0] == 200
denied(one,401)
denied(two,401)
assert login()[0] == 401
with ThreadPoolExecutor(2) as executor:
    concurrent = executor.submit(login,new)
    compose('run','--rm','-T','--no-deps','auth-admin','reset','ciro',data=password.encode())
    status, _, body = concurrent.result()
    assert status in (200,401)
    if status == 200:
        denied(json.loads(body)['token'],401)
sql('DELETE FROM login_limits')
for i in range(10):
    assert login('x'*20)[0] == 401
status, headers, _ = login()
assert status == 429 and headers['Retry-After']
sql('DELETE FROM login_limits')
assert not any(x.encode() in compose('logs','loop-auth','api') for x in (password,one,two,new))
assert request(image,token=issue())[0] == 404
print('Authentication matrix passed')
