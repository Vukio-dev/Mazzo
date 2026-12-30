"""Makes the file of Unreleased cards that build.py takes, from the card pages of the source, OPTCG Records
(optcgrecords.com/api-docs).

A card that cannot be used is skipped alone. It writes nothing and exits with an error if a page cannot be read, or if
there are cards but none can be used.

Usage: unreleased.py <pages folder> <output.json>
"""

import json
import sys
from pathlib import Path

from build import UNRELEASED_CHECKS

BANDAI = "https://en.onepiece-cardgame.com/"


def read_page(file):
    try:
        cards = json.loads(file.read_text())["data"]
    except (ValueError, KeyError, TypeError):
        cards = None
    if not isinstance(cards, list):
        sys.exit(f"{file.name} is not a page of cards")
    return cards


def read_card(card):
    """The card with the fields of the Catalogue, or None if it cannot be used."""
    try:
        url = card["sourceUrl"]
        # The source took some cards from TCGplayer, whose terms forbid reusing them (issue #124).
        if url is not None and not (isinstance(url, str) and url.startswith(BANDAI)):
            return None
        effect, trigger = card["effectText"], card["trigger"]
        # Bandai's data has the prefix.
        if isinstance(trigger, str) and trigger and not trigger.startswith("[Trigger]"):
            trigger = f"[Trigger] {trigger}"
        cost, life = card["cost"], card["life"]
        mapped = {
            "number": card["code"],
            "name": card["name"],
            "category": card["type"],
            "colors": card["colors"],
            # Mazzo keeps the life of a Leader in cost.
            "cost": life if card["type"] == "Leader" else cost,
            "power": card["power"],
            "counter": card["counter"],
            "attributes": card["attributes"],
            "types": card["traits"],
            "effect": None if effect == "" else effect,
            "trigger": None if trigger == "" else trigger,
        }
    except (KeyError, TypeError):
        return None
    return mapped if all(is_valid(mapped[field]) for field, is_valid in UNRELEASED_CHECKS.items()) else None


if __name__ == "__main__":
    pages, output = map(Path, sys.argv[1:])
    given = [card for file in sorted(pages.glob("*.json")) for card in read_page(file)]
    cards = []
    for card in given:
        if mapped := read_card(card):
            cards.append(mapped)
        else:
            # As JSON, so that no text of the source starts a line of the log.
            print(f"Skipped {json.dumps(card)}")
    if given and not cards:
        sys.exit("None of the cards of the source can be used")
    output.write_text(json.dumps(cards, ensure_ascii=False))
    print(f"{len(cards)} Unreleased cards, {len(given) - len(cards)} skipped")
