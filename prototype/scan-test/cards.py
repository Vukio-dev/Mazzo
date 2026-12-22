#!/usr/bin/env python3
"""Writes number, name and printed text of every card, to check readings against. Bandai's data: never committed."""
import concurrent.futures, json, os, urllib.request
RAW = 'https://raw.githubusercontent.com/buhbbl/punk-records/main/english/'
get = lambda path: json.load(urllib.request.urlopen(RAW + path, timeout=30))
cards = {}
with concurrent.futures.ThreadPoolExecutor(16) as pool:
    for pack in pool.map(lambda p: get(f'data/{p}.json'), sorted(get('packs.json'))):
        for c in pack if isinstance(pack, list) else pack.values(): cards.setdefault(c['id'].split('_')[0], c)
out = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'src/main/assets/cards.tsv')
os.makedirs(os.path.dirname(out), exist_ok=True)
with open(out, 'w') as f:
    for n, c in sorted(cards.items()):
        text = ' '.join([c.get('effect') or '', c.get('trigger') or '', c['name'], '/'.join(c['types'] or [])])
        f.write('\t'.join([n, c['name'], ' '.join(text.split())]) + '\n')
print(len(cards), 'cards')
