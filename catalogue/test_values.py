"""The daily job seam: Cardmarket's files and the Catalogue go in, and the published Values (or their absence) are checked."""

import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

HERE = Path(__file__).parent
DAWN, BEST, UTA, PROMOS, JAPANESE = 5229, 5805, 5427, 5230, 5484
OP01, OP02 = "BOOSTER PACK -ROMANCE DAWN- [OP-01]", "BOOSTER PACK -PARAMOUNT WAR- [OP-02]"
PRB01, ST11 = "PREMIUM BOOSTER -ONE PIECE CARD THE BEST- [PRB-01]", "STARTER DECK -Uta- [ST-11]"
NAMI = "OP01-016"


def printings(product, *ids):
    return [{"language": "en", "id": id, "card": id.split("_")[0], "product": product} for id in ids]


def products(expansion, *cards, added="2022-12-28 22:11:43"):
    """By product id, the number of its Card."""
    return [
        {"idProduct": id, "name": f"Name ({card})", "idExpansion": expansion, "dateAdded": added}
        for id, card in cards
    ]


class ValuesTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.folder = Path(folder.name)
        self.expansions = {str(DAWN): "Romance Dawn"}
        self.checked = []

    def run_job(self, catalogue, products, averages, created="2026-12-26T02:44:45+0100"):
        """Runs the job. Returns what it publishes, or None. Text stands for a whole file."""
        guide = averages if isinstance(averages, str) else {"createdAt": created, "priceGuides": [
            {"idProduct": id, "avg30": average, "trend": 77} for id, average in averages.items()
        ]}
        files = {
            "guide.json": guide,
            "products.json": {"products": products},
            "expansions.json": self.expansions,
            "catalogue.json": {"printings": catalogue},
            "checked.json": self.checked,
        }
        for name, content in files.items():
            (self.folder / name).write_text(content if isinstance(content, str) else json.dumps(content))
        output = self.folder / "values.json"
        output.unlink(missing_ok=True)
        result = subprocess.run(
            [sys.executable, HERE / "values.py", *(self.folder / name for name in files), output],
            capture_output=True,
            text=True,
        )
        self.assertEqual(result.returncode == 0, output.exists(), result.stderr)
        self.printed = result.stdout
        return json.loads(output.read_text()) if output.exists() else None

    def test_publishes_the_average_of_each_printing_and_the_cheapest_of_each_card(self):
        published = self.run_job(
            printings(OP01, NAMI, f"{NAMI}_p1", "OP01-025"),
            products(DAWN, (1, NAMI), (2, NAMI), (3, "OP01-025")),
            {1: 0.29, 2: 380.34, 3: 1},
        )

        self.assertEqual(published, {
            "day": "2026-12-26",
            "printings": {NAMI: 29, f"{NAMI}_p1": 38034, "OP01-025": 100},
            "cards": {NAMI: 29, "OP01-025": 100},
        })

    def test_the_cheapest_product_is_the_regular_printing_and_the_rest_go_in_order(self):
        # The tenth alternate art goes after the second one.
        catalogue = printings(OP01, f"{NAMI}_p10", f"{NAMI}_p2", NAMI)

        published = self.run_job(catalogue, products(DAWN, (7, NAMI), (5, NAMI), (6, NAMI)), {5: 30, 6: 1, 7: 20})

        self.assertEqual(published["printings"], {NAMI: 100, f"{NAMI}_p2": 3000, f"{NAMI}_p10": 2000})

    def test_without_a_regular_printing_the_order_decides(self):
        published = self.run_job(
            printings(OP01, "OP01-025", f"{NAMI}_p1", f"{NAMI}_r1"),
            products(DAWN, (1, "OP01-025"), (2, NAMI), (3, NAMI)),
            {1: 1, 2: 9, 3: 2},
        )

        self.assertEqual(published["printings"], {"OP01-025": 100, f"{NAMI}_r1": 900, f"{NAMI}_p1": 200})

    def test_in_prb01_the_listedadded_later_go_first(self):
        self.expansions = {str(BEST): "The Best"}

        published = self.run_job(
            printings(PRB01, f"{NAMI}_p3", f"{NAMI}_r1"),
            products(BEST, (1, NAMI), added="2024-11-07 10:00:00") + products(BEST, (2, NAMI), added="2024-11-08 10:00:00"),
            {1: 40, 2: 0.5},
        )

        self.assertEqual(published["printings"], {f"{NAMI}_r1": 50, f"{NAMI}_p3": 4000})

    def test_a_printing_without_a_safe_match_only_has_the_cheapest_of_its_card(self):
        self.expansions = {str(DAWN): "Romance Dawn", str(PROMOS): "Promos"}

        published = self.run_job(
            [
                *printings(OP01, NAMI, f"{NAMI}_p1", "OP01-025", "OP01-004", "OP01-004_p1", "OP01-013"),
                *printings("Promotion card", "OP01-025_p1", "P-001"),
            ],
            [
                # One product for two Printings, and a figure that is missing where the cheapest one decides.
                *products(DAWN, (1, NAMI), (2, "OP01-025"), (3, "OP01-004"), (4, "OP01-004"), (5, "OP01-013")),
                *products(PROMOS, (6, "OP01-025"), (7, "P-001")),
                *products(JAPANESE, (8, "P-001")),
            ],
            {1: 2, 2: 3, 3: None, 4: 8, 5: 0, 6: 1, 7: 6, 8: 0.1},
        )

        self.assertEqual(published["printings"], {"OP01-025": 300})
        self.assertEqual(published["cards"], {NAMI: 200, "OP01-004": 800, "OP01-025": 100, "P-001": 600})

    def test_an_expansion_belongs_to_the_product_that_has_most_of_its_cards(self):
        # The deck shares more Cards with the booster than with its own small expansion.
        self.expansions = {str(DAWN): "Paramount War", str(UTA): "Starter Deck: Uta"}
        booster = [f"OP02-00{n}" for n in range(1, 8)]

        published = self.run_job(
            [*printings(OP02, *booster), *printings(ST11, "ST11-001", *(f"{card}_p1" for card in booster[:3]))],
            products(DAWN, *enumerate(booster, start=1)) + products(UTA, (20, "ST11-001")),
            {**{n: n for n in range(1, 8)}, 20: 4},
        )

        self.assertEqual(published["printings"], {"ST11-001": 400, **{card: n * 100 for n, card in enumerate(booster, start=1)}})

    def test_a_product_whose_expansion_is_not_listed_does_not_take_another_one(self):
        published = self.run_job(
            [*printings(OP01, NAMI, "OP01-025", "OP01-004"), *printings(OP02, "OP02-001", f"{NAMI}_p1")],
            products(DAWN, (1, NAMI), (2, "OP01-025"), (3, "OP01-004")),
            {1: 1, 2: 1, 3: 1},
        )

        self.assertNotIn(f"{NAMI}_p1", published["printings"])

    def test_a_dear_group_of_three_waits_until_someone_checks_it(self):
        catalogue = printings(OP01, NAMI, f"{NAMI}_p1", f"{NAMI}_p2", "OP01-025")
        listed = products(DAWN, (1, NAMI), (2, NAMI), (3, NAMI), (4, "OP01-025"))
        averages = {1: 1, 2: 14, 3: 50.01, 4: 1}

        published = self.run_job(catalogue, listed, averages)
        self.assertEqual(published["printings"], {"OP01-025": 100})
        self.assertEqual(published["cards"][NAMI], 100)
        # Ready to paste, with the prices that Limitless shows.
        self.assertIn(f'["{NAMI}", "{NAMI}_p1", "{NAMI}_p2"]', self.printed)
        self.assertIn("€77.00", self.printed)

        # At exactly 50 there is nothing to check.
        self.assertEqual(len(self.run_job(catalogue, listed, {**averages, 3: 50})["printings"]), 4)
        self.assertNotIn(f"{NAMI}_p1", self.printed)

        # Checked, and with the two alternate arts the other way round.
        self.checked = [[NAMI, f"{NAMI}_p2", f"{NAMI}_p1"]]
        published = self.run_job(catalogue, listed, averages)
        self.assertEqual(published["printings"], {NAMI: 100, f"{NAMI}_p1": 5001, f"{NAMI}_p2": 1400, "OP01-025": 100})
        self.assertNotIn(f"{NAMI}_p1", self.printed)

    def test_a_correction_goes_before_both_rules(self):
        self.checked = [[f"{NAMI}_p1", NAMI]]

        published = self.run_job(
            printings(OP01, NAMI, f"{NAMI}_p1"), products(DAWN, (1, NAMI), (2, NAMI)), {1: 1, 2: 3},
        )

        self.assertEqual(published["printings"], {f"{NAMI}_p1": 100, NAMI: 300})

    def test_a_check_that_no_longer_fits_its_group_does_not_count(self):
        self.checked = [[NAMI, f"{NAMI}_p1", f"{NAMI}_p2"], ["OP01-999", "OP01-999_p1"]]

        published = self.run_job(
            printings(OP01, "OP01-025", NAMI, f"{NAMI}_p1", f"{NAMI}_p2", f"{NAMI}_p3"),
            products(DAWN, (5, "OP01-025"), (1, NAMI), (2, NAMI), (3, NAMI), (4, NAMI)),
            {1: 1, 2: 60, 3: 70, 4: 80, 5: 1},
        )

        self.assertEqual(published["printings"], {"OP01-025": 100})
        self.assertIn(f'["{NAMI}", "{NAMI}_p1", "{NAMI}_p2", "{NAMI}_p3"]', self.printed)
        self.assertIn('fits no group: ["OP01-999", "OP01-999_p1"]', self.printed)

    def test_malformed_sources_publish_nothing(self):
        catalogue, listed = printings(OP01, NAMI), products(DAWN, (1, NAMI))
        malformed = {
            "guide that is not JSON": (catalogue, listed, "<html>"),
            "guide without a date": (catalogue, listed, {1: 1}, "yesterday"),
            "average as text": (catalogue, listed, {1: "0.40"}),
            "negative average": (catalogue, listed, {1: -1}),
            "no products": (catalogue, [], {1: 1}),
            "no Catalogue": ([], listed, {1: 1}),
            "Printing without a product": ([{"language": "en", "id": NAMI, "card": NAMI}], listed, {1: 1}),
        }
        for what, files in malformed.items():
            with self.subTest(what):
                self.assertIsNone(self.run_job(*files))

    def test_the_file_of_the_repo_names_each_printing_once(self):
        checked = [id for group in json.loads((HERE / "checked-printings.json").read_text()) for id in group]

        self.assertEqual(len(checked), len(set(checked)))
        for id in checked:
            self.assertRegex(id, r"^[A-Z]+\d*-\d{3}(_[pr]\d+)?$")


if __name__ == "__main__":
    unittest.main()
