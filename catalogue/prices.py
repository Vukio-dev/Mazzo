"""Works out what each Card costs from Cardmarket's price guide, for the table `prices`.

A Card costs the `trend` of its cheapest product in the expansions of english-expansions.json, which is kept by hand.
It writes nothing and exits with an error if a file is malformed.

Usage: prices.py <price guide.json> <product list.json> <english-expansions.json> <prices.json>
"""

import json
import re
import sys
from datetime import date
from pathlib import Path

CARD_NUMBER = re.compile(r"\b[A-Z]+\d*-\d{3}\b")


def read_trends(guide):
    """The price of each product in cents, without those that have none."""
    trends = {}
    for row in guide["priceGuides"]:
        trend = row["trend"]
        if trend is None:
            continue
        if type(trend) not in (int, float) or not 0 <= trend < 1_000_000:
            sys.exit(f"Malformed trend in {json.dumps(row)}")
        # Cardmarket also writes 0 for a price that it does not have.
        if cents := round(trend * 100):
            trends[row["idProduct"]] = cents
    return trends


def cheapest(trends, products, english):
    if unknown := english - {product["idExpansion"] for product in products}:
        sys.exit(f"No products in the listed expansions {sorted(unknown)}")
    cards = {}
    for product in products:
        number = CARD_NUMBER.search(product["name"])
        cents = trends.get(product["idProduct"])
        if number and cents and product["idExpansion"] in english:
            cards[number[0]] = min(cents, cards.get(number[0], cents))
    return cards


if __name__ == "__main__":
    guide_file, products_file, expansions_file, output = map(Path, sys.argv[1:])
    guide = json.loads(guide_file.read_text())
    day = date.fromisoformat(guide["createdAt"][:10]).isoformat()
    english = {int(id) for id in json.loads(expansions_file.read_text())}
    cards = cheapest(read_trends(guide), json.loads(products_file.read_text())["products"], english)
    if not cards:
        sys.exit("No Card has a price")
    output.write_text(json.dumps([{"card": card, "cents": cents, "day": day} for card, cents in sorted(cards.items())]))
    print(f"{len(cards)} Cards have a price of {day}")
