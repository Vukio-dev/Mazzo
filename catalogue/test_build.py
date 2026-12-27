"""The daily job seam: input files go in, and the published file (or its absence) is checked."""

import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

HERE = Path(__file__).parent
PICTURES = "https://en.onepiece-cardgame.com/images/cardlist/card/"


def row(id, **changes):
    return {
        "id": id,
        "pack_id": "569101",
        "name": "Nami",
        "category": "Character",
        "rarity": "Rare",
        "colors": ["Red"],
        "cost": 1,
        "power": 2000,
        "counter": 1000,
        "attributes": ["Special"],
        "types": ["Straw Hat Crew"],
        "effect": "[On Play] Draw 1 card.",
        "trigger": None,
        "block_number": 1,
        "img_url": f"../images/cardlist/card/{id}.png",
        "img_full_url": f"{PICTURES}{id}.png",
        **changes,
    }


def unreleased(number, **changes):
    """One as the Catalogue job receives it."""
    return {
        "number": number,
        "name": "Koby",
        "category": "Character",
        "colors": ["Black"],
        "cost": 2,
        "power": 3000,
        "counter": 1000,
        "attributes": [],
        "types": ["Navy"],
        "effect": None,
        "trigger": None,
        **changes,
    }


class BuildTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.folder = Path(folder.name)
        self.corrections = {
            "copyLimits": {},
            "rules": {
                "standardBlocks": [],
                "blockExceptions": [],
                "banned": [],
                "restricted": [],
                "bannedPairs": [],
                "leadersWithOwnRule": [],
            },
        }
        self.settings = {"isOn": True, "excluded": []}
        self.unreleased = None
        self.published = self.folder / "catalogue.json"
        self.limits = self.folder / "limits.json"

    def run_job(self, rows, previous=None):
        """Runs the job on these source rows. Returns the published Catalogue, or None."""
        source = self.folder / "english"
        (source / "data").mkdir(parents=True, exist_ok=True)
        packs = {
            "569101": {"id": "569101", "raw_title": "BOOSTER PACK -ROMANCE DAWN- [OP-01]"},
            "569901": {"id": "569901", "raw_title": "Promotion card"},
            "569999": {"id": "569999", "raw_title": ""},
        }
        (source / "packs.json").write_text(json.dumps(packs))
        (source / "data" / "569101.json").write_text(
            rows if isinstance(rows, str) else json.dumps(rows)
        )
        corrections = self.folder / "corrections.json"
        corrections.write_text(json.dumps(self.corrections))
        settings = self.folder / "unreleased.json"
        settings.write_text(json.dumps(self.settings))
        given = self.folder / "given.json"
        if self.unreleased is not None:
            given.write_text(json.dumps(self.unreleased))
        previous_file = self.folder / "previous.json"
        previous_file.unlink(missing_ok=True)
        if previous is not None:
            previous_file.write_text(json.dumps(previous))
        self.published.unlink(missing_ok=True)
        self.limits.unlink(missing_ok=True)
        self.result = subprocess.run(
            [sys.executable, HERE / "build.py", source, corrections, previous_file, settings, self.published, self.limits]
            + ([given] if self.unreleased is not None else []),
            capture_output=True,
            text=True,
        )
        self.assertEqual(self.result.returncode == 0, self.published.exists(), self.result.stderr)
        self.assertEqual(self.published.exists(), self.limits.exists())
        return json.loads(self.published.read_text()) if self.published.exists() else None

    def test_publishes_each_card_once_with_all_its_printings(self):
        catalogue = self.run_job([
            row("OP01-016_p1", pack_id="569901", rarity="Special", block_number=2),
            row("OP01-016", trigger="Draw 1 card."),
        ])

        self.assertEqual(catalogue, {
            "published": catalogue["published"],
            "cards": [{
                "game": "one-piece",
                "number": "OP01-016",
                "name": "Nami",
                "category": "Character",
                "copyLimit": 4,
                "colors": ["Red"],
                "cost": 1,
                "power": 2000,
                "counter": 1000,
                "attributes": ["Special"],
                "types": ["Straw Hat Crew"],
                "effect": "[On Play] Draw 1 card.",
                "trigger": "Draw 1 card.",
            }],
            "printings": [
                {
                    "language": "en",
                    "id": "OP01-016",
                    "card": "OP01-016",
                    "product": "BOOSTER PACK -ROMANCE DAWN- [OP-01]",
                    "rarity": "Rare",
                    "block": 1,
                    "picture": PICTURES + "OP01-016.png",
                    "retired": False,
                },
                {
                    "language": "en",
                    "id": "OP01-016_p1",
                    "card": "OP01-016",
                    "product": "Promotion card",
                    "rarity": "Special",
                    "block": 2,
                    "picture": PICTURES + "OP01-016_p1.png",
                    "retired": False,
                },
            ],
            "rules": self.corrections["rules"],
        })

    def test_a_printing_the_source_lists_in_two_products_is_published_once(self):
        catalogue = self.run_job([row("OP07-091", pack_id="569901"), row("OP07-091")])

        self.assertEqual(
            [printing["product"] for printing in catalogue["printings"]],
            ["BOOSTER PACK -ROMANCE DAWN- [OP-01]"],
        )

    def test_a_card_without_text_has_no_effect(self):
        catalogue = self.run_job([row("OP01-016", effect="-")])

        self.assertIsNone(catalogue["cards"][0]["effect"])

    def test_copy_limits_come_from_the_category_and_the_corrections(self):
        self.corrections["copyLimits"]["OP01-075"] = None

        catalogue = self.run_job([
            row("OP01-001", category="Leader"), row("OP01-016"), row("OP01-075"),
        ])

        self.assertEqual(
            {card["number"]: card["copyLimit"] for card in catalogue["cards"]},
            {"OP01-001": 1, "OP01-016": 4, "OP01-075": None},
        )
        # What the server gets, where a Card without a limit offers no Spares.
        self.assertEqual(json.loads(self.limits.read_text()), {"limits": {"OP01-001": 1, "OP01-016": 4}})

    def test_a_correction_for_an_unknown_card_publishes_nothing(self):
        self.corrections["copyLimits"]["OP01-999"] = None

        self.assertIsNone(self.run_job([row("OP01-016")]))
        self.assertIn("OP01-999", self.result.stderr)

    def test_the_rules_are_published_and_changing_them_changes_the_date(self):
        first = self.run_job([row("OP01-016")])
        self.corrections["rules"]["banned"] = [{"from": "2026-11-27", "cards": ["OP01-016"]}]

        second = self.run_job([row("OP01-016")], first)
        # The file published before there were rules.
        updated = self.run_job([row("OP01-016")], {k: v for k, v in first.items() if k != "rules"})

        self.assertEqual(second["rules"], self.corrections["rules"])
        self.assertGreater(second["published"], first["published"])
        self.assertGreater(updated["published"], first["published"])

    def test_malformed_rules_publish_nothing(self):
        malformed = {
            "unknown card": {"banned": [{"from": "2026-11-27", "cards": ["OP01-999"]}]},
            "unknown leader": {"leadersWithOwnRule": ["OP01-999"]},
            "not a date": {"restricted": [{"from": "2026-11-31", "cards": ["OP01-016"]}]},
            "a date that does not sort as text": {"banned": [{"from": "20261127", "cards": ["OP01-016"]}]},
            "a pair of one": {"bannedPairs": [{"from": "2026-11-27", "cards": ["OP01-016"]}]},
            "a pair with itself": {"bannedPairs": [{"from": "2026-11-27", "cards": ["OP01-016", "OP01-016"]}]},
            "block as text": {"blockExceptions": [{"from": "2026-04-01", "block": "4", "cards": ["OP01-016"]}]},
            "exception without its block": {"blockExceptions": [{"from": "2026-04-01", "cards": ["OP01-016"]}]},
            "no blocks": {"standardBlocks": [{"from": "2026-04-01", "blocks": []}]},
            "unknown rule": {"bans": []},
        }
        normal = self.corrections["rules"]
        for what, rules in malformed.items():
            with self.subTest(what):
                self.corrections["rules"] = {**normal, **rules}
                self.assertIsNone(self.run_job([row("OP01-016")]))

    def retired(self, catalogue):
        return {printing["id"]: printing["retired"] for printing in catalogue["printings"]}

    def test_a_dropped_printing_stays_retired_with_its_last_known_data(self):
        first = self.run_job([row("OP01-016"), row("OP01-017", name="Nico Robin")])

        second = self.run_job([row("OP01-016")], first)
        third = self.run_job([row("OP01-016")], second)

        self.assertEqual(second["cards"], first["cards"])
        self.assertEqual(second["printings"][1], {**first["printings"][1], "retired": True})
        self.assertEqual(third, second)

    def test_a_renamed_printing_becomes_one_retired_and_one_new(self):
        first = self.run_job([row("OP01-016"), row("OP01-016_p1")])

        second = self.run_job([row("OP01-016"), row("OP01-016_p2")], first)

        self.assertEqual(
            self.retired(second),
            {"OP01-016": False, "OP01-016_p1": True, "OP01-016_p2": False},
        )

    def test_a_printing_that_comes_back_is_no_longer_retired(self):
        first = self.run_job([row("OP01-016"), row("OP01-017")])
        second = self.run_job([row("OP01-016")], first)

        third = self.run_job([row("OP01-016"), row("OP01-017")], second)

        self.assertEqual(third["printings"], first["printings"])

    def test_a_card_keeps_its_data_when_its_regular_printing_is_dropped(self):
        first = self.run_job([row("OP01-016"), row("OP01-016_p1", effect="A misprint.")])

        second = self.run_job([row("OP01-016_p1", effect="A misprint.")], first)

        self.assertEqual(second["cards"], first["cards"])

    def test_corrections_also_reach_a_card_that_the_source_dropped(self):
        first = self.run_job([row("OP01-016"), row("OP01-075")])
        self.corrections["copyLimits"]["OP01-075"] = None

        second = self.run_job([row("OP01-016")], first)

        self.assertIsNone(second["cards"][1]["copyLimit"])

    def test_up_to_20_printings_may_go_at_once(self):
        rows = [row(f"OP01-{number:03}") for number in range(1, 43)]
        first = self.run_job(rows)

        self.assertIsNone(self.run_job(rows[21:], first))
        self.assertIn("21 Printings", self.result.stderr)

        second = self.run_job(rows[20:], first)
        self.assertEqual(sum(self.retired(second).values()), 20)
        # Printings that were already retired do not count again.
        self.assertIsNotNone(self.run_job(rows[40:], second))

    def test_the_date_only_changes_when_something_else_does(self):
        first = self.run_job([row("OP01-016")])
        same = self.run_job([row("OP01-016")], first)
        changed = self.run_job([row("OP01-016", cost=2)], same)
        # The file published before there were dates.
        undated = self.run_job([row("OP01-016")], {k: v for k, v in first.items() if k != "published"})

        self.assertEqual(same["published"], first["published"])
        # The app compares the dates as text.
        self.assertGreater(changed["published"], first["published"])
        self.assertGreater(undated["published"], first["published"])

    def test_an_unreleased_card_has_a_mark_and_no_printing(self):
        self.unreleased = [unreleased("EB06-012"), unreleased("EB06-001", category="Leader")]

        catalogue = self.run_job([row("OP01-016")])

        self.assertEqual(catalogue["cards"][1], {
            "game": "one-piece",
            "number": "EB06-012",
            "name": "Koby",
            "category": "Character",
            "copyLimit": 4,
            "colors": ["Black"],
            "cost": 2,
            "power": 3000,
            "counter": 1000,
            "attributes": [],
            "types": ["Navy"],
            "effect": None,
            "trigger": None,
            "unreleased": True,
        })
        self.assertEqual(
            {card["number"]: card["copyLimit"] for card in catalogue["cards"]},
            {"EB06-001": 1, "EB06-012": 4, "OP01-016": 4},
        )
        self.assertEqual([printing["id"] for printing in catalogue["printings"]], ["OP01-016"])

    def test_the_official_card_replaces_the_unreleased_one(self):
        self.unreleased = [unreleased("EB06-012")]
        first = self.run_job([row("OP01-016")])

        # The source still gives it, and the official list has it without its regular Printing.
        second = self.run_job([row("OP01-016"), row("EB06-012_p1", name="Official")], first)

        self.assertEqual(second["cards"][0]["name"], "Official")
        self.assertNotIn("unreleased", second["cards"][0])

    def test_an_unreleased_card_that_is_no_longer_given_leaves(self):
        without = self.run_job([row("OP01-016")])
        self.unreleased = [unreleased("EB06-012")]
        first = self.run_job([row("OP01-016")], without)
        self.unreleased = []

        second = self.run_job([row("OP01-016")], first)

        self.assertEqual(second["cards"], without["cards"])
        # Or phones would never drop it.
        self.assertGreater(second["published"], first["published"])

    def test_an_excluded_unreleased_card_does_not_enter(self):
        self.unreleased = [unreleased("EB06-012"), unreleased("EB06-013")]
        first = self.run_job([row("OP01-016")])
        self.settings["excluded"] = ["EB06-012"]

        second = self.run_job([row("OP01-016")], first)

        self.assertEqual([card["number"] for card in second["cards"]], ["EB06-013", "OP01-016"])

    def test_with_the_switch_off_the_file_is_as_if_there_were_none(self):
        before = self.run_job([row("OP01-016")])
        file = self.published.read_bytes()
        self.unreleased = [unreleased("EB06-012")]
        on = self.run_job([row("OP01-016")], before)
        self.settings["isOn"] = False

        self.run_job([row("OP01-016")], before)
        self.assertEqual(self.published.read_bytes(), file)

        off = self.run_job([row("OP01-016")], on)
        self.assertEqual(off["cards"], before["cards"])

    def test_the_switch_in_the_repository_is_off(self):
        # It stays off until 1.1.0 is out, because 1.0.x reads the same file.
        self.assertIs(json.loads((HERE / "unreleased.json").read_text())["isOn"], False)

    def test_malformed_unreleased_cards_publish_nothing(self):
        without_name = unreleased("EB06-012")
        del without_name["name"]
        malformed = {
            "missing field": [without_name],
            "a Printing": [unreleased("EB06-012_p1")],
            "no dash, which the app rejects": [unreleased("EB06012")],
            "unknown colour": [unreleased("EB06-012", colors=["Pink"])],
            "cost as text": [unreleased("EB06-012", cost="2")],
            "empty effect": [unreleased("EB06-012", effect="")],
        }
        for what, cards in malformed.items():
            with self.subTest(what):
                self.unreleased = cards
                self.assertIsNone(self.run_job([row("OP01-016")]))

    def test_malformed_data_publishes_nothing(self):
        without_name = row("OP01-016")
        del without_name["name"]
        malformed = {
            "not JSON": "<html>",
            "not a list": {"OP01-016": row("OP01-016")},
            "no cards": [],
            "a row that is not an object": ["OP01-016"],
            "missing field": [without_name],
            "empty name": [row("OP01-016", name="")],
            "bad id": [row("OP01_016")],
            "unknown category": [row("OP01-016", category="Sticker")],
            "unknown colour": [row("OP01-016", colors=["Pink"])],
            "no colours": [row("OP01-016", colors=[])],
            "cost as text": [row("OP01-016", cost="1")],
            "block as text": [row("OP01-016", block_number="1")],
            "types as text": [row("OP01-016", types="Navy")],
            "effect missing its text": [row("OP01-016", effect=None)],
            "unknown product": [row("OP01-016", pack_id="1")],
            "product without a name": [row("OP01-016", pack_id="569999")],
            "picture elsewhere": [row("OP01-016", img_full_url="http://example.com/a.png")],
        }
        for what, rows in malformed.items():
            with self.subTest(what):
                self.assertIsNone(self.run_job(rows))


if __name__ == "__main__":
    unittest.main()
