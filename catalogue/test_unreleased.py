"""The daily job seam: what the source and the published Catalogue say goes in, and the sets to read, or the file of
Unreleased cards (or its absence), are checked."""

import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

from build import read_unreleased

HERE = Path(__file__).parent
BANDAI = "https://en.onepiece-cardgame.com/cardlist/"


def card(code="EB06-012", **changes):
    """One as the source gives it."""
    return {
        "id": code, "code": code, "artVariant": None, "set": "EB-06", "language": "EN", "name": "Koby",
        "type": "Character", "colors": ["Black"], "cost": 2, "life": None, "power": 3000, "counter": 1000,
        "attributes": ["Strike"], "traits": ["Navy"], "effectText": "[On Play] Draw 1 card.", "trigger": None,
        "rarity": "C", "sourceUrl": BANDAI,
        **changes,
    }


def page(*cards):
    return json.dumps({"data": list(cards), "meta": {"page": 1, "limit": 100, "total": len(cards)}})


class UnreleasedTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.folder = Path(folder.name)

    def run_job(self, *pages):
        """Runs the job on these pages. Returns the written cards, or None."""
        downloads = self.folder / "pages"
        downloads.mkdir(exist_ok=True)
        for old in downloads.iterdir():
            old.unlink()
        for index, content in enumerate(pages):
            (downloads / f"EB-06-{index}.json").write_text(content)
        output = self.folder / "unreleased-cards.json"
        output.unlink(missing_ok=True)
        self.result = subprocess.run(
            [sys.executable, HERE / "unreleased.py", downloads, output], capture_output=True, text=True,
        )
        self.assertEqual(self.result.returncode == 0, output.exists(), self.result.stderr)
        return json.loads(output.read_text()) if output.exists() else None

    def test_a_card_gets_the_fields_of_the_catalogue(self):
        self.assertEqual(self.run_job(page(card())), [{
            "number": "EB06-012",
            "name": "Koby",
            "category": "Character",
            "colors": ["Black"],
            "cost": 2,
            "power": 3000,
            "counter": 1000,
            "attributes": ["Strike"],
            "types": ["Navy"],
            "effect": "[On Play] Draw 1 card.",
            "trigger": None,
        }])
        self.assertIn("1 Unreleased cards", self.result.stdout)

    def test_the_life_of_a_leader_is_its_cost(self):
        written = self.run_job(page(card(type="Leader", cost=None, life=4)))

        self.assertEqual(written[0]["cost"], 4)

    def test_empty_texts_are_none_and_a_trigger_has_the_prefix_of_bandai_once(self):
        written = self.run_job(page(
            card("EB06-001", effectText="", trigger=""),
            card("EB06-002", effectText=None, trigger="Draw 2 cards."),
        ), page(card("EB06-003", trigger="[Trigger] Draw 2 cards.", sourceUrl=None)))

        self.assertEqual(
            [(c["effect"], c["trigger"]) for c in written],
            [(None, None), (None, "[Trigger] Draw 2 cards."), ("[On Play] Draw 1 card.", "[Trigger] Draw 2 cards.")],
        )

    def test_a_card_that_cannot_be_used_is_skipped_alone(self):
        without_name, without_url = card("EB06-002"), card("EB06-003")
        del without_name["name"], without_url["sourceUrl"]
        skipped = {
            "EB06-002": without_name,
            "EB06-003": without_url,
            "EB06-004": card("EB06-004", type="DON"),
            "EB06-005": card("EB06-005", type="Trophy"),
            "EB06-006": card("EB06-006", cost="2"),
            "EB06-007": card("EB06-007", colors=["Pink"]),
            "EB06-008": card("EB06-008", effectText=0),
            "EB06-009": card("EB06-009", trigger=1),
            "EB06-010": card("EB06-010", sourceUrl="https://www.tcgplayer.com/product/1"),
            "EB06-011": card("EB06-011", sourceUrl="https://en.onepiece-cardgame.com.example.com/"),
            "not a card": "not a card",
        }

        written = self.run_job(page(card(), *skipped.values()))

        self.assertEqual([c["number"] for c in written], ["EB06-012"])
        for name in skipped:
            self.assertIn(name, self.result.stdout)

    def test_no_cards_write_an_empty_list(self):
        for what, pages in {"no pages": [], "an empty page": [page()]}.items():
            with self.subTest(what):
                self.assertEqual(self.run_job(*pages), [])

    def test_a_set_with_only_cards_of_tcgplayer_is_no_failure(self):
        written = self.run_job(page(card(sourceUrl="https://www.tcgplayer.com/product/1")))

        self.assertEqual(written, [])
        self.assertNotIn("Koby", self.result.stdout)

    def test_nothing_is_written_if_the_format_changed(self):
        broken = {
            "not JSON": [page(card()), "<html>"],
            "not an object": [json.dumps([card()])],
            "no data": [json.dumps({"cards": [card()]})],
            "data that is not a list": [json.dumps({"data": {}})],
            "no card that can be used": [page(card(type="DON"), card(colors="Black"))],
        }
        for what, pages in broken.items():
            with self.subTest(what):
                self.assertIsNone(self.run_job(*pages))

    def test_the_catalogue_job_accepts_the_output(self):
        written = self.run_job(page(card(), card("EB06-001", type="Leader", cost=None, life=4, trigger="Draw.")))

        self.assertEqual(list(read_unreleased(written, [])), ["EB06-012", "EB06-001"])


def a_set(code="EB-06", released="2020-01-01"):
    """One as the source gives it. It is on sale by default, which must not matter."""
    return {"code": code, "releasedAt": released}


class UnlistedSetsTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.folder = Path(folder.name)

    def run_job(self, sets, *products):
        """Runs the job on these sets and a published Catalogue with a Printing in each product. Returns the result."""
        source, previous = self.folder / "sets.json", self.folder / "previous.json"
        source.write_text(sets if isinstance(sets, str) else json.dumps(sets))
        previous.write_text(json.dumps({"printings": [{"id": "EB06-012_p1", "product": name} for name in products]}))
        return subprocess.run(
            [sys.executable, HERE / "unlisted_sets.py", source, previous], capture_output=True, text=True,
        )

    def codes(self, sets, *products):
        result = self.run_job(sets, *products)
        self.assertEqual(result.returncode, 0, result.stderr)
        return result.stdout.splitlines()

    def test_a_set_is_read_until_bandai_lists_it_even_after_its_release(self):
        sets = [a_set(), a_set("OP-19", "2099-01-01")]

        self.assertEqual(self.codes(sets, "BOOSTER PACK -ROMANCE DAWN- [OP-01]"), ["EB-06", "OP-19"])
        self.assertEqual(self.codes(sets, "EXTRA BOOSTER -EAST BLUE- [EB-06]"), ["OP-19"])

    def test_a_product_with_two_sets_lists_both(self):
        sets = [a_set("EB-04"), a_set("OP-14"), a_set("OP-15")]

        self.assertEqual(self.codes(sets, "BOOSTER PACK -THE AZURE SEA'S SEVEN- [OP14-EB04]"), ["OP-15"])

    def test_a_promo_with_the_number_of_a_set_does_not_list_it(self):
        self.assertEqual(self.codes([a_set()], "Promotion card"), ["EB-06"])

    def test_a_set_without_a_date_is_not_read(self):
        self.assertEqual(self.codes([a_set("P", None), a_set()]), ["EB-06"])

    def test_no_code_is_printed_if_the_format_changed(self):
        broken = {
            "not JSON": "<html>",
            "not a list": {"data": [a_set()]},
            "no sets": [],
            "a set that is not an object": [a_set(), "OP-19"],
            "no set with a date": [a_set(released=None)],
            "a date that is not one": [a_set(), a_set("OP-19", "March 2027")],
            "a date with a time": [a_set(released="2027-01-29T00:00:00Z")],
            "a date as a number": [a_set(released=2027)],
            "a code that leaves the folder": [a_set(), a_set("../OP-19")],
            "a code with a new line": [a_set("OP-19\n")],
            "no code": [{"releasedAt": "2027-01-29"}],
        }
        for what, sets in broken.items():
            with self.subTest(what):
                result = self.run_job(sets)
                self.assertNotEqual(result.returncode, 0)
                self.assertEqual(result.stdout, "")
                # A message of its own, not a crash.
                self.assertNotIn("Traceback", result.stderr)


if __name__ == "__main__":
    unittest.main()
