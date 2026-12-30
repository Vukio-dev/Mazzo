"""Makes the file of Tournament Decks that the app downloads, from the downloaded pages of the source.

It keeps the complete lists of the last 6 months, and identical ones once, with the most recent. The pages also have the
names and countries of the players, which must never reach the file nor the logs: only the listed columns are read.
It writes nothing and exits with an error if there is no page, one cannot be read or no list is from the last 30 days.

Usage: tournaments.py <tournaments.json> <pages folder> <decks.json>
"""

import json
import re
import sys
from datetime import date, datetime, timedelta
from html.parser import HTMLParser
from pathlib import Path

# Such as 1nOP18-001a4nOP13-016, with the Leader first.
LIST = re.compile(r"[1-9]\d?n[A-Z]+\d*-\d{3}(a[1-9]\d?n[A-Z]+\d*-\d{3})+")
MAIN_SIZE = 50
KEPT = timedelta(days=183)
FRESH = timedelta(days=30)


class Tables(HTMLParser):
    """Collects the text of each cell, by row."""

    def __init__(self):
        super().__init__()
        self.rows = []
        self.is_in_cell = False

    def handle_starttag(self, tag, attrs):
        if tag == "tr":
            self.rows.append([])
        self.is_in_cell = tag in ("td", "th") or (self.is_in_cell and tag != "tr")
        if tag in ("td", "th") and self.rows:
            self.rows[-1].append("")

    def handle_endtag(self, tag):
        if tag in ("td", "th", "tr", "table"):
            self.is_in_cell = False

    def handle_data(self, data):
        if self.is_in_cell and self.rows and self.rows[-1]:
            self.rows[-1][-1] += data


def read_deck(cells, places, date_format):
    """The Deck in a row, or None if it is not a complete one with a date."""
    if len(cells) <= max(places.values()):
        return None
    day, placing, event = (cells[places[what]] for what in ("date", "placing", "event"))
    # By its form, because the source sometimes leaves that column without its heading.
    listed = next(filter(LIST.fullmatch, cells), None)
    if listed is None:
        return None
    try:
        played = datetime.strptime(day, date_format).date()
    except ValueError:
        return None
    (leaders, leader), *rest = (card.split("n") for card in listed.split("a"))
    cards = {}
    for quantity, number in rest:
        cards[number] = cards.get(number, 0) + int(quantity)
    if leaders != "1" or sum(cards.values()) != MAIN_SIZE:
        return None
    return {"leader": leader, "cards": cards, "event": event, "placing": placing, "date": played.isoformat()}


def read_page(file, source):
    content = file.read_text(errors="replace")
    # The source may link the page of a new Set before it has any.
    if not LIST.search(content):
        print(f"{file.name}: no lists yet")
        return []
    tables = Tables()
    tables.feed(content)
    rows = [[" ".join(cell.split()) for cell in row] for row in tables.rows]
    columns = source["columns"]
    header = next((index for index, row in enumerate(rows) if set(columns.values()) <= set(row)), None)
    if header is None:
        sys.exit(f"{file.name} has no table with the columns {list(columns.values())}")
    places = {what: rows[header].index(name) for what, name in columns.items()}
    decks = [deck for row in rows[header + 1:] if (deck := read_deck(row, places, source["dateFormat"]))]
    print(f"{file.name}: {len(decks)} complete lists in {len(rows) - header - 1} rows")
    if not decks:
        sys.exit(f"{file.name} has no list that can be read")
    return decks


if __name__ == "__main__":
    source_file, pages, output = map(Path, sys.argv[1:])
    source = json.loads(source_file.read_text())
    files = sorted(pages.glob("*.html"))
    if not files:
        sys.exit("No page was downloaded")
    decks = [deck for file in files for deck in read_page(file, source)]
    # Japan is a day ahead for some hours.
    first, last = (date.today() - KEPT).isoformat(), (date.today() + timedelta(days=1)).isoformat()
    recent = sorted((deck for deck in decks if first <= deck["date"] <= last), key=lambda deck: deck["date"], reverse=True)
    different = {}
    for deck in recent:
        different.setdefault((deck["leader"], frozenset(deck["cards"].items())), deck)
    # Sorted, so the first is the newest.
    if not recent or recent[0]["date"] < (date.today() - FRESH).isoformat():
        sys.exit("No list is from the last 30 days: the index of the source may no longer give the newest pages")
    published = {"source": {"name": source["name"], "link": source["link"]}, "decks": list(different.values())}
    output.write_text(json.dumps(published, ensure_ascii=False, separators=(",", ":")))
    print(f"{len(different)} Tournament Decks in {output.stat().st_size} bytes")
