#!/usr/bin/env python3
"""PROTOTYPE, throwaway. Run: python3 serve.py  then open http://localhost:8012/?variant=A
Catalogue and card images are Bandai's: cached in ./cache for local viewing only, never committed."""
import json, os, re, urllib.request
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer
HERE = os.path.dirname(os.path.abspath(__file__)); CACHE = os.path.join(HERE, 'cache'); os.makedirs(CACHE, exist_ok=True)
RAW = 'https://raw.githubusercontent.com/buhbbl/punk-records/main/english/'
def get(url): return urllib.request.urlopen(urllib.request.Request(url, headers={'User-Agent': 'Mozilla/5.0'}), timeout=30).read()
def cached(name, make):
    path = os.path.join(CACHE, name)
    if not os.path.exists(path):
        data = make(); tmp = f'{path}.{os.getpid()}.{id(data)}'
        with open(tmp, 'wb') as f: f.write(data)
        os.replace(tmp, path)
    with open(path, 'rb') as f: return f.read()
def catalogue():
    packs = json.loads(get(RAW + 'packs.json'))
    rows = [[p['card_id'], p['name'], p['category'], p['colors'], p['cost'], p['rarity'],
             packs[p['pack_id']]['title_parts']['label'] or packs[p['pack_id']]['raw_title']]
            for p in json.loads(get(RAW + 'index/cards_by_id.json')).values()]
    return json.dumps(rows).encode()
class H(SimpleHTTPRequestHandler):
    def do_GET(self):
        path = self.path.split('?')[0]; img = re.fullmatch(r'/img/([A-Z0-9]+-\d+(?:_[pr]\d+)?)\.png', path)
        try:
            if path == '/': body, kind = open(os.path.join(HERE, 'index.html'), 'rb').read(), 'text/html'
            elif path == '/catalogue.json': body, kind = cached('catalogue.json', catalogue), 'application/json'
            elif img: body, kind = cached(img[1] + '.png', lambda: get(f'https://en.onepiece-cardgame.com/images/cardlist/card/{img[1]}.png')), 'image/png'
            else: return self.send_error(404)
        except OSError as e: return self.send_error(502, str(e)[:80])
        self.send_response(200); self.send_header('Content-Type', kind); self.send_header('Content-Length', str(len(body)))
        if img: self.send_header('Cache-Control', 'max-age=86400')
        self.end_headers(); self.wfile.write(body)
    def log_message(self, *a): pass
print('http://localhost:8012/?variant=A'); ThreadingHTTPServer(('127.0.0.1', 8012), H).serve_forever()
