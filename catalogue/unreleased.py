"""Makes the file of Unreleased cards that build.py takes, from the card pages of the source, OPTCG Records
(optcgrecords.com/api-docs).

A card that cannot be used is skipped alone. It writes nothing and exits with an error if a page cannot be read, or if
all its cards are malformed.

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


def is_from_elsewhere(card):
    """The source took some cards from TCGplayer, whose terms forbid reusing them (issue #124)."""
    url = card.get("sourceUrl") if isinstance(card, dict) else None
    return isinstance(url, str) and not url.startswith(BANDAI)


def read_card(card):
    """The card with the fields of the Catalogue, or None if it is malformed."""
    try:
        if not (card["sourceUrl"] is None or isinstance(card["sourceUrl"], str)):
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
    usable = [card for card in given if not is_from_elsewhere(card)]
    cards = []
    for card in given:
        if card in usable and (mapped := read_card(card)):
            cards.append(mapped)
        else:
            # Only the number, because the log is public. As JSON, so that it cannot start a line.
            print(f"Skipped {json.dumps(card.get('code') if isinstance(card, dict) else card)}")
    if usable and not cards:
        sys.exit("All the cards of the source are malformed")
    output.write_text(json.dumps(cards, ensure_ascii=False))
    print(f"{len(cards)} Unreleased cards, {len(given) - len(cards)} skipped")
