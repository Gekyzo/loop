import concurrent.futures
import http.client
import json
import os
from pathlib import Path
import sqlite3
import tempfile
import unittest
import urllib.error
import urllib.request
from uuid import uuid4

import images
import import_loop
import storage

import sys
PASSWORD = sys.stdin.readline().rstrip('\n')


def request(path, data=None, method=None, key=None):
    headers = {'X-Loop':'android','Content-Type':'application/json'}
    if key != '':
        headers['Authorization'] = 'Bearer ' + (key or KEY)
    req = urllib.request.Request('http://127.0.0.1:8086' + path, data,
                                 headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=15) as result:
            return result.status, result.read()
    except urllib.error.HTTPError as error:
        return error.code, error.read()


def login():
    status, body = request('/auth/login', json.dumps(dict(username='Ciro',password=PASSWORD)).encode(), key='')
    assert status == 200, status
    return json.loads(body)['token']


KEY = login()


class SyncTest(unittest.TestCase):
    def setUp(self):
        self.item = dict(id='item-'+str(uuid4()), created=1, updated=2, title='Book',
                         note='', text='Read', cat=1, due='2026-12-21T19:00')
        self.image = str(uuid4())+'.img'
        self.path = '/images/'+self.image

    def sync(self, *rows, status=200):
        code, data = request('/sync', json.dumps(rows).encode())
        self.assertEqual(code, status)
        if code == 200:
            return {x['id']: x for x in json.loads(data)}.get(self.item['id'])

    def test_import(self):
        # Rehearse in a private schema, leaving the running API untouched.
        from unittest.mock import patch
        schema = 'test_'+uuid4().hex
        with storage.psycopg.connect(**storage.settings()) as db:
            db.execute('CREATE SCHEMA '+schema)
        with tempfile.TemporaryDirectory() as folder, patch.dict(os.environ, PGOPTIONS='-c search_path='+schema):
            with patch.object(storage, 'settings', return_value={}):
                storage.migrate()
                root = Path(folder)
                (root/self.image).write_bytes(Path('web/loop192.png').read_bytes())
                with sqlite3.connect(root/'loop.sqlite') as old:
                    old.execute('CREATE TABLE items(id text, stamp integer, body text)')
                    for x in [dict(self.item, image=self.image), dict(id='item-'+str(uuid4()), updated=3, deleted=True)]:
                        old.execute('INSERT INTO items VALUES (?,?,?)', (x['id'], x['updated'], json.dumps(x)))
                for dry in (True, False, False):
                    import_loop.transfer(root, dry)
        with storage.psycopg.connect(**storage.settings()) as db:
            db.execute('DROP SCHEMA '+schema+' CASCADE')

    def test_writers(self):
        with concurrent.futures.ThreadPoolExecutor(5) as executor:
            list(executor.map(self.sync, [dict(self.item, updated=i) for i in range(10, 0, -1)]))
        self.assertEqual(self.sync(dict(self.item, updated=10, done=True)), dict(self.item, updated=10))
        deleted = dict(id=self.item['id'], deleted=True, updated=1)
        self.assertEqual(self.sync(deleted), deleted)
        self.assertEqual(self.sync(dict(self.item, updated=99)), deleted)

    def test_entertainment(self):
        item = dict(self.item, cat=6)
        self.assertEqual(self.sync(item), item)

    def test_rollback(self):
        for change in [dict(cat=7), dict(due='2026-02-31T19:00'), dict(image='../key')]:
            self.sync(self.item, dict(self.item, **change), status=400)
            self.assertIsNone(self.sync())
        self.sync(dict(self.item, image=self.image), status=409)
        self.assertIsNone(self.sync())

    def test_access(self):
        for path, body in [('/sync', b'[]'), (self.path, None), (self.path, b'x')]:
            self.assertEqual(request(path, body, key='invalid')[0], 401)
        conn = http.client.HTTPConnection('127.0.0.1', 8086, timeout=5)
        self.addCleanup(conn.close)
        conn.request('POST', '/sync', headers={'X-Loop':'android','Authorization': 'Bearer '+KEY,
                                               'Content-Length': str(images.LIMIT+1)})
        self.assertEqual(conn.getresponse().status, 413)

    def test_images(self):
        png = Path('web/loop192.png').read_bytes()
        self.assertEqual(request(self.path, b'bad', 'PUT')[0], 400)
        for data, status in [(png, 200), (png, 200), (Path('web/loop512.png').read_bytes(), 409)]:
            self.assertEqual(request(self.path, data, 'PUT')[0], status)
        self.assertEqual(request(self.path), (200, png))
        self.sync(dict(self.item, image=self.image))
        self.sync(dict(id=self.item['id'], deleted=True, updated=1))
        with storage.psycopg.connect(**storage.settings()) as db:
            images.collect(db)
            self.assertEqual(request(self.path, method='HEAD')[0], 200)
            os.utime(images.DATA/self.image, (1, 1))
            images.collect(db)
            self.assertEqual(request(self.path, method='HEAD')[0], 404)
