#!/usr/bin/env python3
"""PROTOTYPE, throwaway. Run: python3 serve.py  then open http://localhost:8024/?variant=B
Card images are Bandai's: cached in ./cache for local viewing only, never committed."""
import os, re, urllib.request
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer
HERE = os.path.dirname(os.path.abspath(__file__)); CACHE = os.path.join(HERE, 'cache'); os.makedirs(CACHE, exist_ok=True)
FONT = os.path.join(HERE, '../../shared/src/commonMain/composeResources/font/gabarito.ttf')
def read(path):
    with open(path, 'rb') as f: return f.read()
def picture(id):
    path = os.path.join(CACHE, id + '.png')
    if not os.path.exists(path):
        url = f'https://en.onepiece-cardgame.com/images/cardlist/card/{id}.png'
        data = urllib.request.urlopen(urllib.request.Request(url, headers={'User-Agent': 'Mozilla/5.0'}), timeout=30).read()
        tmp = f'{path}.{id_(data)}'
        with open(tmp, 'wb') as f: f.write(data)
        os.replace(tmp, path)
    return read(path)
id_ = id
class H(SimpleHTTPRequestHandler):
    def do_GET(self):
        path = self.path.split('?')[0]; img = re.fullmatch(r'/img/([A-Z0-9]+-\d+(?:_p\d+)?)\.png', path)
        try:
            if path == '/': body, kind = read(os.path.join(HERE, 'index.html')), 'text/html'
            elif path == '/gabarito.ttf': body, kind = read(FONT), 'font/ttf'
            elif img: body, kind = picture(img[1]), 'image/png'
            else: return self.send_error(404)
        except OSError as e: return self.send_error(502, str(e)[:80])
        self.send_response(200); self.send_header('Content-Type', kind); self.send_header('Content-Length', str(len(body)))
        if img: self.send_header('Cache-Control', 'max-age=86400')
        self.end_headers(); self.wfile.write(body)
    def log_message(self, *a): pass
if __name__ == '__main__':
    print('http://localhost:8024/?variant=B'); ThreadingHTTPServer(('127.0.0.1', 8024), H).serve_forever()
