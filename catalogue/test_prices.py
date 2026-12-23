"""The daily job seam: Cardmarket's files go in, and the prices to store (or their absence) are checked."""

import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

HERE = Path(__file__).parent
ENGLISH, JAPANESE = 5229, 5484


def product(id, name="Nami (OP01-016)", expansion=ENGLISH):
    return {"idProduct": id, "name": name, "idExpansion": expansion}


def price(id, trend, **others):
    return {"idProduct": id, "avg": 9.5, "low": 0.02, "trend": trend, **others}


class PricesTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.folder = Path(folder.name)
        self.expansions = {str(ENGLISH): "Romance Dawn"}

    def run_job(self, products, prices, created="2026-12-23T02:43:52+0100"):
        """Runs the job. Returns the rows to store, or None. Text stands for a whole file."""
        files = {
            "guide.json": prices if isinstance(prices, str) else {"createdAt": created, "priceGuides": prices},
            "products.json": products if isinstance(products, str) else {"products": products},
            "expansions.json": self.expansions,
        }
        for name, content in files.items():
            (self.folder / name).write_text(content if isinstance(content, str) else json.dumps(content))
        output = self.folder / "prices.json"
        output.unlink(missing_ok=True)
        result = subprocess.run(
            [sys.executable, HERE / "prices.py", *(self.folder / name for name in files), output],
            capture_output=True,
            text=True,
        )
        self.assertEqual(result.returncode == 0, output.exists(), result.stderr)
        return json.loads(output.read_text()) if output.exists() else None

    def test_a_card_costs_the_trend_of_its_cheapest_english_product(self):
        rows = self.run_job(
            [product(1), product(2), product(3, expansion=JAPANESE), product(4, "Uta ( ST11-001)")],
            [price(1, 2.73), price(2, 0.29), price(3, 0.05), price(4, 1)],
        )

        self.assertEqual(rows, [
            {"card": "OP01-016", "cents": 29, "day": "2026-12-23"},
            {"card": "ST11-001", "cents": 100, "day": "2026-12-23"},
        ])

    def test_without_a_trend_in_a_listed_expansion_there_is_no_price(self):
        rows = self.run_job(
            [
                product(1),
                product(2, "Usopp (OP01-004)"),
                product(3, "Zoro (OP01-025)"),
                product(4, "Sanji (OP01-013)", JAPANESE),
                product(5, "Robin (OP01-017)"),
                product(6, "Don!! (Luffy)"),
            ],
            # Product 5 is not in the guide at all.
            [price(1, 0.4), price(2, None), price(3, 0), price(4, 3), price(6, 1)],
        )

        self.assertEqual([row["card"] for row in rows], ["OP01-016"])

    def test_a_product_without_a_trend_does_not_hide_another_one(self):
        rows = self.run_job([product(1), product(2)], [price(1, None), price(2, 5.5)])

        self.assertEqual([row["cents"] for row in rows], [550])

    def test_malformed_sources_store_nothing(self):
        products, prices = [product(1)], [price(1, 0.4)]
        malformed = {
            "guide that is not JSON": (products, "<html>"),
            "guide without prices": (products, []),
            "guide without its list": (products, "{}"),
            "guide without a date": (products, prices, "yesterday"),
            "price without a trend": (products, [{"idProduct": 1, "low": 0.4}]),
            "trend as text": (products, [price(1, "0.40")]),
            "negative trend": (products, [price(1, -0.4)]),
            "trend that is not a number": (products, [price(1, float("nan"))]),
            "one bad trend among good ones": (products, [*prices, price(2, "?")]),
            "products that are not JSON": ("<html>", prices),
            "products without an expansion": ([{"idProduct": 1, "name": "Nami (OP01-016)"}], prices),
            "no products": ([], prices),
        }
        for what, files in malformed.items():
            with self.subTest(what):
                self.assertIsNone(self.run_job(*files))

    def test_a_listed_expansion_without_products_is_a_mistake(self):
        self.expansions["52299"] = "Romance Dawn"

        self.assertIsNone(self.run_job([product(1)], [price(1, 0.4)]))


if __name__ == "__main__":
    unittest.main()
