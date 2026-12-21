import datetime
import re
UUID = r'[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}'
IMAGE = UUID + r'\.img'


def validate(x):
    if not isinstance(x, dict) or not re.fullmatch('item-' + UUID, x['id']):
        raise ValueError
    if type(x['updated']) != int or not 0 < x['updated'] < 2**53:
        raise ValueError
    if type(x.get("deleted", False)) != bool:
        raise ValueError
    if x.get('deleted') is True:
        return {key:x[key] for key in ('id', 'updated', 'deleted')}
    if not re.fullmatch(r'\d{4}-\d\d-\d\dT\d\d:\d\d', x['due']):
        raise ValueError
    datetime.datetime.fromisoformat(x['due'])
    if (type(x["created"]) != int or not 0 < x["created"] < 2**53 or type(x['cat']) != int or x['cat'] not in range(6)
            or type(x.get('done', False)) != bool
            or any(not isinstance(x[k], str) for k in ('title','text','note'))):
        raise ValueError
    if 'image' in x and not re.fullmatch(IMAGE, x['image']):
        raise ValueError
    return x
