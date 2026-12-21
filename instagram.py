"""Public Instagram previews. Never send account cookies or share parameters."""
import base64
from html.parser import HTMLParser
from http.client import HTTPSConnection
from io import BytesIO
import re
from urllib.parse import urlsplit

from PIL import Image


class Metadata(HTMLParser):
    def __init__(self):
        super().__init__()
        self.tags = {}

    def handle_starttag(self, tag, attrs):
        if tag == 'meta':
            fields = dict(attrs)
            self.tags[fields.get('property')] = fields.get('content') or ''


def title(tags):
    description = tags.get('og:description', '').strip()
    match = re.search(r':\s*["“](.+)', description, re.S)
    caption = match[1].rstrip('”. "') if match else description

    if not match and re.search(r' on \w+ \d+, \d{4}', description):
        caption = ''
    if not caption or re.match(r'^[\d,.]+ likes|^Instagram', caption, re.I):
        caption = tags.get('og:title', '')
        caption = re.split(r' on Instagram:\s*', caption, maxsplit=1)[-1].strip('" ')
    if caption.lower() in ('instagram', 'login • instagram', 'log in • instagram'):
        return ''
    return re.split(r'\n|(?<=[.!?])\s', caption.strip(), maxsplit=1)[0][:90]


def download(host, path, limit):
    connection = HTTPSConnection(host, timeout=5)
    try:
        connection.request('GET', path, headers={'User-Agent': 'Loop/1.0', 'Accept-Language': 'en-US'})
        response = connection.getresponse()
        if response.status != 200:
            raise OSError('Unavailable')
        return response.read(limit)
    finally:
        connection.close()


def thumbnail(url):
    parsed = urlsplit(url)
    if parsed.scheme != 'https' or not re.fullmatch(
            r'[a-zA-Z0-9.-]+\.(?:cdninstagram\.com|fbcdn\.net)', parsed.netloc):
        return ''
    path = parsed.path + ('?' + parsed.query if parsed.query else '')
    data = download(parsed.hostname, path, 4_000_000)
    with Image.open(BytesIO(data), formats=['JPEG','PNG','WEBP']) as image:
        if image.width * image.height > 12_000_000:
            return ''
        image.thumbnail((512,512))
        out = BytesIO()
        image.convert('RGB').save(out, 'JPEG', quality=85)
        return base64.b64encode(out.getvalue()).decode()


def preview(key):
    if not re.fullmatch(r'(?:p|reel|tv)/[A-Za-z0-9_-]{1,64}', key):
        raise ValueError
    page = download('www.instagram.com', '/' + key + '/', 1_500_000)
    parser = Metadata()
    parser.feed(page.split(b'</head>', 1)[0].decode('utf-8', 'replace'))
    tags = parser.tags
    try:
        image = thumbnail(tags.get('og:image', ''))
    except (OSError, ValueError, Image.DecompressionBombError):
        image = ''
    return {'title': title(tags), 'image': image}
