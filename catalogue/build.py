"""Builds the Catalogue file, and that of the copy limits for the server, from the English data of punk-records (github.com/buhbbl/punk-records).

On any problem it exits with an error and writes nothing, so the published file stays as it was.

The Unreleased cards, if there is a file with them, are a list of Cards with the fields of the Catalogue, except for its
game, copyLimit and unreleased. unreleased.json has the switch that takes them all out and the numbers to exclude.

Usage: build.py <punk-records/english> <corrections.json> <previous.json> <unreleased.json> <products> <output.json> <limits.json> [<unreleased cards.json>]

<products> is a folder with the pages of Bandai's product list. If any is missing or cannot be read, the last good
products stay and everything else is published.
"""

import html
import json
import re
import sys
from datetime import date, datetime, timezone
from pathlib import Path


MAX_GONE = 20
CATEGORIES = {"Leader", "Character", "Event", "Stage"}
COLORS = {"Red", "Green", "Blue", "Purple", "Black", "Yellow"}
SITE = "https://en.onepiece-cardgame.com"
PICTURES = f"{SITE}/images/"
# What a booster or a deck has at the end of its name. ST-05 has it in the Japanese brackets.
CODE = re.compile(r"[\[【]([^\[\]【】]+)[\]】]\s*$")


def is_text(value):
    return isinstance(value, str) and value != ""


def is_number_or_none(value):
    return value is None or type(value) is int


def is_texts(value):
    return isinstance(value, list) and all(map(is_text, value))


CHECKS = {
    "id": lambda value: is_text(value) and re.fullmatch(r"[A-Z]+\d*-\d+(_[a-z]\d+)?", value),
    "pack_id": is_text,
    "name": is_text,
    "category": lambda value: is_text(value) and value in CATEGORIES,
    "rarity": is_text,
    "colors": lambda value: is_texts(value) and value and COLORS.issuperset(value),
    "cost": is_number_or_none,
    "power": is_number_or_none,
    "counter": is_number_or_none,
    "attributes": is_texts,
    "types": is_texts,
    "effect": is_text,
    "trigger": lambda value: value is None or is_text(value),
    "block_number": is_number_or_none,
    "img_full_url": lambda value: is_text(value) and value.startswith(PICTURES),
}


def is_text_or_none(value):
    return value is None or is_text(value)


UNRELEASED_CHECKS = {
    "number": lambda value: CHECKS["id"](value) and "_" not in value,
    **{field: CHECKS[field] for field in ("name", "category", "colors", "cost", "power", "counter", "attributes", "types")},
    "effect": is_text_or_none,
    "trigger": is_text_or_none,
}


def read_unreleased(cards, excluded):
    """The Unreleased cards to publish, by number."""
    for card in cards:
        for field, is_valid in UNRELEASED_CHECKS.items():
            if not isinstance(card, dict) or field not in card or not is_valid(card[field]):
                sys.exit(f"Malformed {field} in {json.dumps(card)}")
    return {
        card["number"]: {"game": "one-piece", **{field: card[field] for field in UNRELEASED_CHECKS}, "unreleased": True}
        for card in cards if card["number"] not in excluded
    }


def read_rows(source, packs):
    rows = []
    for file in (source / "data").glob("*.json"):
        content = json.loads(file.read_text())
        if not isinstance(content, list):
            sys.exit(f"{file.name} is not a list")
        rows += content
    if not rows:
        sys.exit("The source has no Printings")
    for row in rows:
        for field, is_valid in CHECKS.items():
            if not isinstance(row, dict) or field not in row or not is_valid(row[field]):
                sys.exit(f"Malformed {field} in {json.dumps(row)}")
        if not is_text(packs.get(row["pack_id"], {}).get("raw_title")):
            sys.exit(f"Unknown or unnamed product in {json.dumps(row)}")
    return rows


def rule_cards(rules):
    """Checks the hand-kept rules, because the app rejects a whole file that it cannot read. Returns the Cards they name.

    A rule applies from the day in "from". An exception counts a Card as of its "block", or as always allowed if null.
    """
    if rules.keys() != {"standardBlocks", "blockExceptions", "banned", "restricted", "bannedPairs", "leadersWithOwnRule"}:
        sys.exit(f"Missing or unknown rules: {', '.join(rules)}")
    about_cards = [*rules["blockExceptions"], *rules["banned"], *rules["restricted"], *rules["bannedPairs"]]
    for rule in [*rules["standardBlocks"], *about_cards]:
        # The app compares the dates as text.
        if date.fromisoformat(rule["from"]).isoformat() != rule["from"]:
            sys.exit(f"Malformed date in {json.dumps(rule)}")
    for rule in rules["standardBlocks"]:
        if not rule["blocks"] or not all(type(block) is int for block in rule["blocks"]):
            sys.exit(f"Malformed blocks in {json.dumps(rule)}")
    for rule in rules["blockExceptions"]:
        if not is_number_or_none(rule["block"]):
            sys.exit(f"Malformed block in {json.dumps(rule)}")
    for rule in rules["bannedPairs"]:
        if len(rule["cards"]) != 2 or len(set(rule["cards"])) != 2:
            sys.exit(f"Not a pair: {json.dumps(rule)}")
    return {number for rule in about_cards for number in rule["cards"]}.union(rules["leadersWithOwnRule"])


def read_products(folder):
    """The products of Bandai's list, by code, without those that are not as expected."""
    products = {}
    for file in sorted(folder.glob("*.html")):
        for item in file.read_text(errors="replace").split('<li class="linkListColBox"')[1:]:
            title = re.search(r'class="linkListColTitle">([^<]*)<', item)
            released = re.search(r'class="newsDate" datetime="(\d{4}-\d\d-\d\d)"', item)
            # What follows the address changes on its own.
            picture = re.search(rf'data-src="(?:{SITE})?(/[^/"?][^"?]*)', item)
            name = " ".join(html.unescape(title[1]).split()) if title else ""
            code = CODE.search(name)
            if not (code and released and picture):
                continue
            try:
                date.fromisoformat(released[1])
            except ValueError:
                continue
            products[code[1]] = {
                "code": code[1],
                "name": name,
                "released": released[1],
                "picture": None if "noimage" in picture[1] else SITE + picture[1],
            }
    return products


def build(source, corrections, previous, unreleased, listed):
    packs = json.loads((source / "packs.json").read_text())
    rows = read_rows(source, packs)
    cards, printings = {}, {}
    # A Card's own data comes from its regular Printing, whose id is the card number and sorts first.
    for row in sorted(rows, key=lambda row: (row["id"], row["pack_id"])):
        number = row["id"].split("_")[0]
        cards.setdefault(number, {
            "game": "one-piece",
            "number": number,
            "name": row["name"],
            "category": row["category"],
            "colors": row["colors"],
            "cost": row["cost"],
            "power": row["power"],
            "counter": row["counter"],
            "attributes": row["attributes"],
            "types": row["types"],
            "effect": None if row["effect"] == "-" else row["effect"],
            "trigger": row["trigger"],
        })
        # The source lists a Printing sold in two products twice. The first product stands.
        printings.setdefault(row["id"], {
            "language": "en",
            "id": row["id"],
            "card": number,
            "product": packs[row["pack_id"]]["raw_title"],
            "rarity": row["rarity"],
            "block": row["block_number"],
            "picture": row["img_full_url"],
            "retired": False,
        })
    gone = [p for p in previous["printings"] if p["id"] not in printings]
    newly_gone = [p["id"] for p in gone if not p["retired"]]
    if len(newly_gone) > MAX_GONE:
        sys.exit(f"{len(newly_gone)} Printings are gone at once: {', '.join(newly_gone)}")
    # Without its regular Printing in the source, a Card keeps its last known data. An Unreleased one is only there while
    # it is given.
    for card in previous["cards"]:
        if card["number"] not in printings and not card.get("unreleased"):
            cards[card["number"]] = card
    for printing in gone:
        printings[printing["id"]] = {**printing, "retired": True}

    limits, rules = corrections["copyLimits"], corrections["rules"]
    if unknown := (limits.keys() | rule_cards(rules)) - cards.keys():
        sys.exit(f"The corrections name unknown Cards: {', '.join(sorted(unknown))}")
    # After the check, so that no correction depends on a Card that can leave. The official one wins.
    cards = {**unreleased, **cards}
    for number, card in cards.items():
        # A new dictionary, because one that came from the previous file has to stay as it was to compare them.
        names = corrections["traits"]
        traits = [names.get(trait, trait) for trait in card["types"]]
        card = cards[number] = {**card, "types": list(dict.fromkeys(filter(None, traits)))}
        card["copyLimit"] = limits.get(number, 1 if card["category"] == "Leader" else 4)

    codes = {code[1] for p in printings.values() if (code := CODE.search(p["product"]))}
    if unlisted := codes - listed.keys():
        print(f"::warning::Bandai's product list lacks {', '.join(sorted(unlisted))}, so what was known of them stays")
    products = {p["code"]: p for p in previous.get("products", [])} | listed

    content = {
        "cards": sorted(cards.values(), key=lambda card: card["number"]),
        "printings": sorted(printings.values(), key=lambda printing: printing["id"]),
        "rules": rules,
        "products": [products[code] for code in sorted(codes & products.keys())],
    }
    # The app replaces its Catalogue only with one of a later date, which it compares as text.
    published = previous.get("published")
    if published is None or any(previous.get(part) != content[part] for part in content):
        published = datetime.now(timezone.utc).isoformat(timespec="microseconds")
    return {"published": published, **content}


if __name__ == "__main__":
    source, corrections, previous, settings, pages, output, limits, *given = map(Path, sys.argv[1:])
    settings = json.loads(settings.read_text())
    given = json.loads(given[0].read_text()) if given and settings["isOn"] else []
    catalogue = build(
        source,
        json.loads(corrections.read_text()),
        # Only the very first run has no previous file.
        json.loads(previous.read_text()) if previous.exists() else {"cards": [], "printings": []},
        read_unreleased(given, settings["excluded"]),
        read_products(pages),
    )
    output.write_text(json.dumps(catalogue, ensure_ascii=False, separators=(",", ":")))
    # Without those that a Deck may contain without limit, which have no Playset and so no Spares.
    limits.write_text(json.dumps({"limits": {c["number"]: c["copyLimit"] for c in catalogue["cards"] if c["copyLimit"] is not None}}))
