"""instantz: local public Instagram metadata viewer and downloader."""
import html
import json
import re
import secrets
import sys
import threading
import time
import webbrowser
from html.parser import HTMLParser
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.error import HTTPError, URLError
from urllib.parse import urlparse, urlunparse
from urllib.request import Request, urlopen

ROOT = Path(__file__).resolve().parent
STATIC = ROOT / 'static'
MAX_PAGE = 8 * 1024 * 1024
MAX_MEDIA = 150 * 1024 * 1024
HEADERS = {'User-Agent': 'instantz/2.1 (local personal media viewer)'}
DOWNLOADS = {}


def normalize_url(value):
    if not isinstance(value, str) or len(value) > 2048:
        raise ValueError('Enter a valid Instagram URL.')
    p = urlparse(value.strip())
    if p.scheme != 'https' or p.netloc.lower() not in ('instagram.com', 'www.instagram.com'):
        raise ValueError('Use an HTTPS instagram.com link.')
    parts = [x for x in p.path.split('/') if x]
    if len(parts) == 2 and parts[0] in ('p', 'reel', 'reels', 'tv') and re.fullmatch(r'[A-Za-z0-9_-]+', parts[1]):
        kind = 'reel' if parts[0] in ('reel', 'reels', 'tv') else 'post'
    elif len(parts) == 3 and parts[0] == 'stories' and re.fullmatch(r'[A-Za-z0-9_.]+', parts[1]) and parts[2].isdigit():
        kind = 'story'
    elif len(parts) == 1 and re.fullmatch(r'[A-Za-z0-9_.]{1,30}', parts[0]) and parts[0].lower() not in ('accounts', 'explore', 'stories', 'direct', 'reels', 'reel', 'p', 'tv'):
        kind = 'profile'
    else:
        raise ValueError('Use a post, reel, story or profile link.')
    return urlunparse(('https', 'www.instagram.com', '/' + '/'.join(parts) + '/', '', '', '')), kind


def media_host(url):
    try:
        p = urlparse(url)
        host = (p.hostname or '').lower()
        return p.scheme == 'https' and not p.username and not p.password and p.port in (None, 443) and any(host == d or host.endswith('.' + d) for d in ('cdninstagram.com', 'fbcdn.net'))
    except ValueError:
        return False


class Metadata(HTMLParser):
    def __init__(self):
        super().__init__(convert_charrefs=True)
        self.meta = []
        self.scripts = []
        self.in_script = False
        self.parts = []

    def handle_starttag(self, tag, attrs):
        a = dict(attrs)
        if tag == 'meta':
            key = a.get('property') or a.get('name')
            if key and a.get('content'):
                self.meta.append((key, a['content']))
        if tag == 'script' and a.get('type') in ('application/json', 'application/ld+json'):
            self.in_script = True
            self.parts = []

    def handle_data(self, data):
        if self.in_script:
            self.parts.append(data)

    def handle_endtag(self, tag):
        if tag == 'script' and self.in_script:
            self.scripts.append(''.join(self.parts))
            self.in_script = False


def extract_media(page, kind):
    parser = Metadata()
    parser.feed(page)
    found = []
    def add(url, typ):
        if not isinstance(url, str):
            return
        url = html.unescape(url).replace('\\u0026', '&').replace('\\/', '/')
        if media_host(url) and all(x['url'] != url for x in found):
            found.append({'url': url, 'type': typ})

    def walk(obj, depth=0):
        if depth > 40:
            return
        if isinstance(obj, dict):
            if kind == 'profile':
                for key in ('profile_pic_url_hd', 'profile_pic_url'):
                    if key in obj:
                        add(obj[key], 'image')
                        if found:
                            return
            else:
                video = obj.get('video_url') or obj.get('contentUrl')
                if video:
                    add(video, 'video')
                candidates = obj.get('image_versions2', {}).get('candidates', []) if isinstance(obj.get('image_versions2'), dict) else []
                if candidates and not video and not obj.get('is_video') and not obj.get('video_versions'):
                    add(candidates[0].get('url'), 'image')
                if isinstance(obj.get('video_versions'), list) and obj['video_versions']:
                    add(obj['video_versions'][0].get('url'), 'video')
            for v in obj.values():
                if isinstance(v, (dict, list)):
                    walk(v, depth + 1)
        elif isinstance(obj, list):
            for v in obj:
                walk(v, depth + 1)

    for script in parser.scripts:
        try:
            walk(json.loads(script))
        except (ValueError, RecursionError, AttributeError, TypeError):
            continue
        if kind == 'profile' and found:
            return found[:1]
    if found:
        return found[:50]
    meta = dict(parser.meta)
    video = meta.get('og:video:secure_url') or meta.get('og:video')
    if video and kind != 'profile':
        add(video, 'video')
    if not found:
        add(meta.get('og:image'), 'image')
    return found


def resolve(value):
    url, kind = normalize_url(value)
    try:
        with urlopen(Request(url, headers=HEADERS), timeout=20) as response:
            final = urlparse(response.url)
            if final.hostname not in ('instagram.com', 'www.instagram.com') or '/accounts/' in final.path:
                raise ValueError('Instagram requires sign-in for this link.')
            data = response.read(MAX_PAGE + 1)
            if len(data) > MAX_PAGE:
                raise ValueError('Instagram page is too large to process.')
    except HTTPError as e:
        if e.code == 429:
            raise ValueError('Instagram rate limit reached. Try again later.') from e
        raise ValueError('Instagram could not serve this public link. It may be private or unavailable.') from e
    except (URLError, TimeoutError, OSError) as e:
        raise ValueError('Could not reach Instagram. Check your connection.') from e
    items = extract_media(data.decode('utf-8', errors='replace'), kind)
    if not items:
        raise ValueError('No public media was exposed. Instagram may require sign-in, especially for stories and profiles.')
    now = time.time()
    for key in list(DOWNLOADS):
        if DOWNLOADS[key][1] < now:
            DOWNLOADS.pop(key, None)
    result = []
    for item in items:
        token = secrets.token_urlsafe(24)
        DOWNLOADS[token] = (item, now + 900)
        result.append({'type': item['type'], 'download': '/api/download/' + token})
    return {'kind': kind, 'items': result}


class Handler(BaseHTTPRequestHandler):
    def send_json(self, status, data):
        body = json.dumps(data).encode()
        self.send_response(status)
        self.send_header('Content-Type', 'application/json; charset=utf-8')
        self.send_header('Content-Length', str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_POST(self):
        if self.path != '/api/resolve':
            return self.send_json(404, {'error': 'Not found.'})
        try:
            size = int(self.headers.get('Content-Length', '0'))
            if not 0 < size <= 4096:
                raise ValueError('Invalid request size.')
            data = json.loads(self.rfile.read(size))
            self.send_json(200, resolve(data.get('url')))
        except (ValueError, TypeError, AttributeError) as e:
            self.send_json(400, {'error': str(e)})

    def do_GET(self):
        if self.path.startswith('/api/download/'):
            token = self.path.removeprefix('/api/download/')
            entry = DOWNLOADS.get(token)
            if not entry or entry[1] < time.time():
                return self.send_json(404, {'error': 'Download expired. Resolve the link again.'})
            item = entry[0]
            try:
                with urlopen(Request(item['url'], headers=HEADERS), timeout=30) as response:
                    if not media_host(response.url):
                        raise ValueError('Unexpected media location.')
                    content_type = response.headers.get_content_type()
                    if not content_type.startswith(('image/', 'video/')):
                        raise ValueError('Media is unavailable.')
                    body = response.read(MAX_MEDIA + 1)
                    if len(body) > MAX_MEDIA:
                        raise ValueError('Media exceeds the 150 MB limit.')
                ext = {'image/jpeg': 'jpg', 'image/png': 'png', 'image/webp': 'webp', 'video/mp4': 'mp4'}.get(content_type, 'bin')
                self.send_response(200)
                self.send_header('Content-Type', content_type)
                self.send_header('Content-Disposition', f'attachment; filename="instantz-{token[:8]}.{ext}"')
                self.send_header('Content-Length', str(len(body)))
                self.end_headers()
                self.wfile.write(body)
            except (ValueError, URLError, TimeoutError, OSError):
                self.send_json(502, {'error': 'Media unavailable. Resolve the link again.'})
            return
        files = {'/': ('index.html', 'text/html; charset=utf-8'), '/style.css': ('style.css', 'text/css; charset=utf-8'), '/app.js': ('app.js', 'text/javascript; charset=utf-8')}
        if self.path not in files:
            return self.send_json(404, {'error': 'Not found.'})
        name, mime = files[self.path]
        body = (STATIC / name).read_bytes()
        self.send_response(200)
        self.send_header('Content-Type', mime)
        self.send_header('Content-Length', str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def log_message(self, format, *args):
        pass


if __name__ == '__main__':
    server = ThreadingHTTPServer(('127.0.0.1', 8765), Handler)
    print('instantz is running at http://127.0.0.1:8765  (Ctrl+C to stop)', flush=True)
    if '--open' in sys.argv:
        threading.Timer(0.5, webbrowser.open, args=('http://127.0.0.1:8765',)).start()
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        server.server_close()
