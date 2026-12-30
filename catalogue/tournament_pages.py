"""Prints the addresses of the pages of Tournament Decks that the daily job reads, one per line: the newest of each start
that tournaments.json names, going by the order of the index of the source.

It prints nothing and exits with an error if a start has too few pages.

Usage: tournament_pages.py <tournaments.json> <index.html>
"""

import json
import re
import sys
from html.parser import HTMLParser
from pathlib import Path

# More than the 6 months that are kept, with room for small Sets that have their own page.
NEWEST = 4


class Links(HTMLParser):
    """Collects the address of each link."""

    def __init__(self):
        super().__init__()
        self.addresses = []

    def handle_starttag(self, tag, attrs):
        if tag == "a":
            self.addresses.append(dict(attrs).get("href") or "")


if __name__ == "__main__":
    source_file, index = map(Path, sys.argv[1:])
    links = Links()
    links.feed(index.read_text(errors="replace"))
    found = []
    for start in json.loads(source_file.read_text())["pages"]:
        # They come from outside and are given to curl.
        form = re.compile(re.escape(start) + r"[a-z0-9-]+/?")
        addresses = list(dict.fromkeys(filter(form.fullmatch, links.addresses)))
        if len(addresses) < NEWEST:
            sys.exit(f"{len(addresses)} pages start with {start}, and {NEWEST} are needed")
        found += addresses[:NEWEST]
    print("\n".join(found))
