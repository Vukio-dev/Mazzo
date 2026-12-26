"""Works out what each Printing sells for from Cardmarket's price guide, and publishes it for the app.

A Value is the `avg30` of a product: the average of its sales over 30 days. Cardmarket's list says the expansion and the
Card of a product but not its Printing, so the products of a Card in an expansion go with its Printings in that official
product one by one, in order, and only if there are as many of both. A Printing without a match has no Value here, and
the app takes the cheapest of its Card.

checked-printings.json has a list for each group that a person has checked: the Printings of a Card in a product, in the
order of Cardmarket's product ids. It goes before the rules, so it also corrects them. docs/prices.md explains the check.

It writes nothing and exits with an error if a file is malformed.

Usage: values.py <price guide.json> <product list.json> <english-expansions.json> <catalogue.json>
                 <checked-printings.json> <values.json>
"""

import json
import re
import sys
from collections import defaultdict
from datetime import date
from pathlib import Path

from prices import CARD_NUMBER, cheapest, read_prices

# A mistake among this many Printings, with one above this Value in cents, would show in the total.
MANY, DEAR = 3, 5000
# Until this day, the products of PRB-01 were its alternate arts. The plain reprints, which Bandai lists first, came later.
FIRST_OF_PRB01 = "2024-11-07"


def position(id):
    """Where Bandai lists a Printing among those of its Card: the regular one, the reprints and the alternate arts."""
    kind, number = re.fullmatch(r"[^_]+(?:_([a-z])(\d+))?", id).groups()
    return {None: 0, "r": 1}.get(kind, 2), int(number or 0)


def official_products(printings, products, english):
    """The products of each official product and Card, by both. An expansion goes with whichever has most of its Cards."""
    cards = defaultdict(set)
    for printing in printings:
        # Those without a code, such as promos, mix what came out in many places.
        if printing["product"].endswith("]"):
            cards[printing["product"]].add(printing["card"])
    expansions = defaultdict(lambda: defaultdict(list))
    for product in sorted(products, key=lambda product: product["idProduct"]):
        number = CARD_NUMBER.search(product["name"])
        if number and product["idExpansion"] in english:
            expansions[product["idExpansion"]][number[0]].append(product)
    found = defaultdict(list)
    for by_card in expansions.values():
        official = max(cards, key=lambda name: len(cards[name] & by_card.keys()))
        if 2 * len(cards[official] & by_card.keys()) > len(by_card):
            for card, those in by_card.items():
                found[official, card] += those
    return found


def in_order(official, ids, products, averages):
    """The Printings with these ids as the two rules put them, in the order of the products, or None if they cannot tell."""
    if "[PRB-01]" in official:
        by_rule = sorted(products, key=lambda product: product["dateAdded"][:10] <= FIRST_OF_PRB01)
    elif len(ids) > 1 and "_" not in ids[0]:
        if any(product["idProduct"] not in averages for product in products):
            return None
        regular = min(products, key=lambda product: averages[product["idProduct"]])
        by_rule = [regular, *(product for product in products if product is not regular)]
    else:
        by_rule = products
    return [ids[by_rule.index(product)] for product in products]


def match(printings, products, english, averages, checked):
    """The Value of each matched Printing, and the groups left to check with their products."""
    groups = defaultdict(list)
    for printing in printings:
        groups[printing["product"], printing["card"]].append(printing["id"])
    official = official_products(printings, products, english)
    checks = {frozenset(ids): ids for ids in checked}
    values, unchecked = {}, []
    for group, ids in groups.items():
        those = official[group]
        if len(those) != len(ids):
            continue
        found = [averages.get(product["idProduct"]) for product in those]
        order = checks.pop(frozenset(ids), None)
        if order is None:
            order = in_order(group[0], sorted(ids, key=position), those, averages)
            if order is None:
                continue
            if len(ids) >= MANY and max(cents or 0 for cents in found) > DEAR:
                unchecked.append((group[0], order, those))
                continue
        values.update((id, cents) for id, cents in zip(order, found) if cents)
    for ids in checks.values():
        print(f"A list in checked-printings.json fits no group: {json.dumps(ids)}")
    return values, unchecked


if __name__ == "__main__":
    *sources, output = map(Path, sys.argv[1:])
    guide, products, expansions, catalogue, checked = (json.loads(file.read_text()) for file in sources)
    day = date.fromisoformat(guide["createdAt"][:10]).isoformat()
    english = {int(id) for id in expansions}
    averages, trends = read_prices(guide, "avg30"), read_prices(guide, "trend")
    cards = cheapest(averages, products["products"], english)
    values, unchecked = match(catalogue["printings"], products["products"], english, averages, checked)
    if not values:
        sys.exit("No Printing has a Value")
    content = {"day": day, "printings": dict(sorted(values.items())), "cards": dict(sorted(cards.items()))}
    output.write_text(json.dumps(content, separators=(",", ":")))
    print(f"{len(values)} Printings have a Value of {day}, and {len(cards)} Cards a cheapest one")
    print(f"{len(unchecked)} groups left to check, each with the trend of its products:")
    for official, order, those in sorted(unchecked, key=lambda group: group[1]):
        prices = ", ".join(f"€{trends.get(product['idProduct'], 0) / 100:.2f}" for product in those)
        print(f"  {json.dumps(order)}  {prices}  {official}")
