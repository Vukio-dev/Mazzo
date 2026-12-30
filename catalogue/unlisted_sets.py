"""Prints the codes of the sets whose cards the daily job reads from OPTCG Records, one per line: those that Bandai's list
does not have yet, going by the products of the published Catalogue. The release date does not matter, so that there is no
day without the cards. A set without a date is never a product of Bandai.

It prints nothing and exits with an error if the list of sets is not as expected.

Usage: unlisted_sets.py <sets.json> <previous.json>
"""

import json
import re
import sys
from pathlib import Path

from build import CODE


def read_sets(file):
    """The codes of the sets with a date."""
    try:
        sets = json.loads(file.read_text())
    except ValueError:
        sets = None
    if not (isinstance(sets, list) and sets and all(isinstance(item, dict) for item in sets)):
        sys.exit(f"{file.name} is not a list of sets")
    codes = []
    for item in sets:
        released, code = item.get("releasedAt"), item.get("code")
        if released is None:
            continue
        # A code goes into an address and a file name.
        if not (isinstance(released, str) and re.fullmatch(r"\d{4}-\d\d-\d\d", released)
                and isinstance(code, str) and re.fullmatch(r"[A-Z0-9-]+", code)):
            sys.exit(f"Malformed set {json.dumps(item)}")
        codes.append(code)
    if not codes:
        sys.exit("No set has a date")
    return codes


if __name__ == "__main__":
    source, previous = map(Path, sys.argv[1:])
    # By product and not by card number: a promo can be listed before its set.
    listed = [
        found[1].replace("-", "")
        for printing in json.loads(previous.read_text())["printings"]
        if (found := CODE.search(printing["product"]))
    ]
    for code in read_sets(source):
        if not any(code.replace("-", "") in product for product in listed):
            print(code)
