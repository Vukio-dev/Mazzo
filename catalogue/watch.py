"""Writes an issue for the maintainer when the hand-kept rules in corrections.json may need an edit.

It compares the official pages and the Cards with what the last run saw. The first run only remembers them.
A page that cannot be read keeps its last known text, and the script exits with an error after writing the rest.

Usage: watch.py <catalogue.json> <pages folder> <seen.json> <now seen.json> <issue.md>
"""

import json
import sys
from difflib import unified_diff
from html.parser import HTMLParser
from pathlib import Path

SITE = "https://en.onepiece-cardgame.com/"
# The workflow downloads each one to a file named like its path, with _ for /.
PAGES = {
    "rules/restriction/": "Banned and restricted cards",
    "rules/blockicon-card/": "Block number updates",
    "topics/013.php": "Blocks allowed in Standard",
}
# GitHub accepts 65,536 characters.
MAX_ISSUE = 60_000


class Article(HTMLParser):
    """Collects the lines of text of a page, without the menus around them."""

    def __init__(self):
        super().__init__()
        self.is_inside = False
        self.lines = []

    def handle_starttag(self, tag, attrs):
        if tag == "article":
            self.is_inside = True

    def handle_endtag(self, tag):
        if tag == "article":
            self.is_inside = False

    def handle_data(self, data):
        # Bullets come alone in their line and only make the comparison longer.
        if self.is_inside and any(map(str.isalnum, data)):
            self.lines.append(" ".join(data.split()))


def read_page(file):
    article = Article()
    if file.exists():
        article.feed(file.read_text(errors="replace"))
    return article.lines


def about_cards(catalogue, seen):
    without_block = {printing["card"] for printing in catalogue["printings"] if printing["block"] is None}
    lines = []
    for card in catalogue["cards"]:
        number, effect = card["number"], card["effect"] or ""
        if number in seen:
            continue
        reasons = []
        if number in without_block:
            reasons.append("has a Printing without a block number, so Standard allows it")
        if "under the rules of this game" in effect.lower():
            reasons.append(f"says: {effect}")
        if reasons:
            link = f"{SITE}cardlist/?search=true&freewords={number}"
            lines.append(f"- [{number} {card['name']}]({link}) {'; '.join(reasons)}")
    return ["## New Cards", "", *lines, ""] if lines else []


def about_page(path, before, now):
    changes = list(unified_diff(before, now, lineterm=""))[2:]
    return [f"## [{PAGES[path]}]({SITE}{path})", "", "```diff", *changes, "```", ""] if changes else []


if __name__ == "__main__":
    catalogue_file, pages, seen_file, now_seen_file, issue_file = map(Path, sys.argv[1:])
    catalogue = json.loads(catalogue_file.read_text())
    # An Unreleased card is new on the day that it is official.
    catalogue["cards"] = [card for card in catalogue["cards"] if not card.get("unreleased")]
    texts = {path: read_page(pages / path.replace("/", "_")) for path in PAGES}
    numbers = [card["number"] for card in catalogue["cards"]]
    seen = json.loads(seen_file.read_text()) if seen_file.exists() else {"cards": numbers, "pages": {}}

    issue = about_cards(catalogue, set(seen["cards"]))
    for path, text in texts.items():
        if text and path in seen["pages"]:
            issue += about_page(path, seen["pages"][path], text)
    if issue:
        intro = ["Check whether `catalogue/corrections.json` needs an edit. Nothing has changed in it.", ""]
        issue_file.write_text("\n".join(intro + issue)[:MAX_ISSUE])

    read = {path: text for path, text in texts.items() if text}
    now_seen = {"cards": numbers, "pages": {**seen["pages"], **read}}
    now_seen_file.write_text(json.dumps(now_seen, ensure_ascii=False))
    if unreadable := [SITE + path for path in PAGES if path not in read]:
        sys.exit(f"Could not read {', '.join(unreadable)}")
