#!/bin/sh
# Card images are Bandai's: downloaded for local viewing only, never committed.
cd "$(dirname "$0")" && mkdir -p img
grep -oE '(OP|ST)[0-9]{2}-[0-9]{3}' index.html | sort -u | xargs -P 4 -I{} sh -c '
  [ -s "img/{}.png" ] || { curl -sf --max-time 15 --retry 1 "https://en.onepiece-cardgame.com/images/cardlist/card/{}.png" -o "img/{}.tmp" && mv "img/{}.tmp" "img/{}.png"; } || { rm -f "img/{}.tmp"; echo "missing {}"; }'
