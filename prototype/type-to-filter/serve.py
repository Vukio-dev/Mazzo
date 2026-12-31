#!/usr/bin/env python3
"""PROTOTYPE, throwaway. Run: python3 serve.py  then open http://localhost:8025/?variant=D
The Catalogue and the card images (Bandai's) are cached in ./cache for local viewing only, never committed."""
import os, re, shutil, threading, urllib.request
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer
HERE = os.path.dirname(os.path.abspath(__file__)); CACHE = os.path.join(HERE, 'cache'); os.makedirs(CACHE, exist_ok=True)
FONT = os.path.join(HERE, '../../shared/src/commonMain/composeResources/font/gabarito.ttf')
BUILT = os.path.join(HERE, '../../shared/build/catalogue/files/catalogue.json')
CATALOGUE = 'https://wdwxdasnldfpmlxawzlw.supabase.co/storage/v1/object/public/catalogue/catalogue.json'
def read(path):
    with open(path, 'rb') as f: return f.read()
def cached(name, url):
    path = os.path.join(CACHE, name)
    if not os.path.exists(path):
        data = urllib.request.urlopen(urllib.request.Request(url, headers={'User-Agent': 'Mozilla/5.0'}), timeout=30).read()
        tmp = f'{path}.{threading.get_ident()}'
        with open(tmp, 'wb') as f: f.write(data)
        os.replace(tmp, path)
    return read(path)
def catalogue():
    path = os.path.join(CACHE, 'catalogue.json')
    if not os.path.exists(path) and os.path.exists(BUILT): shutil.copy(BUILT, path)
    return cached('catalogue.json', CATALOGUE)
class H(SimpleHTTPRequestHandler):
    def do_GET(self):
        path = self.path.split('?')[0]; img = re.fullmatch(r'/img/([A-Z0-9]*-?\d+)\.png', path)
        try:
            if path == '/': body, kind = read(os.path.join(HERE, 'index.html')), 'text/html; charset=utf-8'
            elif path == '/gabarito.ttf': body, kind = read(FONT), 'font/ttf'
            elif path == '/catalogue.json': body, kind = catalogue(), 'application/json'
            elif img: body, kind = cached(img[1] + '.png', f'https://en.onepiece-cardgame.com/images/cardlist/card/{img[1]}.png'), 'image/png'
            else: return self.send_error(404)
        except OSError as e: return self.send_error(502, str(e)[:80])
        self.send_response(200); self.send_header('Content-Type', kind); self.send_header('Content-Length', str(len(body)))
        if img: self.send_header('Cache-Control', 'max-age=86400')
        self.end_headers(); self.wfile.write(body)
    def log_message(self, *a): pass
if __name__ == '__main__':
    print('http://localhost:8025/?variant=D'); ThreadingHTTPServer(('127.0.0.1', 8025), H).serve_forever()
