"""The daily job seam: the Catalogue and the official pages go in, and the issue (or its absence) is checked."""

import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

HERE = Path(__file__).parent
BANS = "rules_restriction_"
BLOCKS = "rules_blockicon-card_"
ROTATION = "topics_013.php"


def page(*lines, around="Menu"):
    text = "".join(f"<p>{line}</p>\n" for line in lines)
    return f"<html><body><nav>{around}</nav><article class='articleCol'>{text}</article></body></html>"


def card(number, effect=None, blocks=(5,)):
    return {"number": number, "name": "Nami", "effect": effect, "blocks": blocks}


class WatchTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.folder = Path(folder.name)
        self.pages = {
            BANS: page("Banned Cards", "OP03-040 Nami"),
            BLOCKS: page("Always legal", "OP01-016 Nami"),
            ROTATION: page("From April 2026, ② to ⑤"),
        }
        self.cards = [card("OP01-016")]
        self.seen = None

    def run_job(self):
        """Runs the job as on another day, with what the last one saw. Returns the text of the issue, or None."""
        pages = self.folder / "pages"
        pages.mkdir(exist_ok=True)
        for file in pages.iterdir():
            file.unlink()
        for name, content in self.pages.items():
            if content is not None:
                (pages / name).write_text(content)
        catalogue = self.folder / "catalogue.json"
        catalogue.write_text(json.dumps({
            "cards": [{key: c[key] for key in ("number", "name", "effect", "unreleased") if key in c} for c in self.cards],
            "printings": [{"card": c["number"], "block": block} for c in self.cards for block in c["blocks"]],
        }))
        seen, now_seen, issue = (self.folder / name for name in ("seen.json", "now-seen.json", "issue.md"))
        if self.seen is not None:
            seen.write_text(self.seen)
        now_seen.unlink(missing_ok=True)
        issue.unlink(missing_ok=True)
        self.result = subprocess.run(
            [sys.executable, HERE / "watch.py", catalogue, pages, seen, now_seen, issue],
            capture_output=True,
            text=True,
        )
        self.assertTrue(now_seen.exists(), self.result.stderr)
        self.seen = now_seen.read_text()
        return issue.read_text() if issue.exists() else None

    def test_the_first_run_only_remembers(self):
        self.cards = [card("OP16-042", "Under the rules of this game, any number.", [None])]

        self.assertIsNone(self.run_job())
        self.assertIsNone(self.run_job())
        self.assertEqual(self.result.returncode, 0)

    def test_a_card_is_new_once_it_is_official(self):
        self.run_job()
        text = "Under the rules of this game, any number."
        self.cards.append({**card("EB06-012", text, []), "unreleased": True})
        self.assertIsNone(self.run_job())

        self.cards[-1] = card("EB06-012", text)

        self.assertIn("EB06-012", self.run_job())

    def test_a_changed_page_opens_one_issue_with_the_change_and_its_link(self):
        links = {
            BANS: "https://en.onepiece-cardgame.com/rules/restriction/",
            BLOCKS: "https://en.onepiece-cardgame.com/rules/blockicon-card/",
            ROTATION: "https://en.onepiece-cardgame.com/topics/013.php",
        }
        self.run_job()
        for name, link in links.items():
            with self.subTest(name):
                self.pages[name] = page("Banned Cards", "OP06-047 Charlotte Pudding")

                issue = self.run_job()

                self.assertIn("\n+OP06-047 Charlotte Pudding\n", issue)
                self.assertEqual([other for other in links.values() if other in issue], [link])
                self.assertIsNone(self.run_job())

    def test_what_was_removed_from_a_page_is_told(self):
        self.run_job()
        self.pages[BANS] = page("Banned Cards")

        self.assertIn("\n-OP03-040 Nami\n", self.run_job())

    def test_a_change_around_the_text_of_a_page_opens_nothing(self):
        self.run_job()
        self.pages[BANS] = page("Banned  Cards", "<b class='new'>OP03-040 Nami</b>", around="New menu")

        self.assertIsNone(self.run_job())

    def test_a_new_card_that_may_need_a_correction_opens_one_issue(self):
        self.run_job()
        self.cards += [
            card("OP19-001", "[Blocker] Under the rules of this game, you may have any number of this card."),
            card("OP19-002", blocks=[None]),
            # Standard allows a Card as soon as one Printing has no block.
            card("OP19-003", blocks=[6, None]),
            card("OP19-004", "[On Play] Draw 1 card."),
        ]

        issue = self.run_job()

        for number in ("OP19-001", "OP19-002", "OP19-003"):
            self.assertIn(f"https://en.onepiece-cardgame.com/cardlist/?search=true&freewords={number}", issue)
        self.assertIn("you may have any number of this card", issue)
        self.assertNotIn("OP19-004", issue)
        self.assertNotIn("OP01-016", issue)
        self.assertIsNone(self.run_job())

    def test_a_page_that_cannot_be_read_is_reported_and_compared_later(self):
        self.run_job()
        for what, unreadable in {"missing": None, "no text": page(), "another page": "<h1>Maintenance</h1>"}.items():
            with self.subTest(what):
                self.pages[BANS] = unreadable
                self.cards.append(card(f"OP19-00{len(self.cards)}", blocks=[None]))

                # The rest is still checked.
                self.assertIn(self.cards[-1]["number"], self.run_job())
                self.assertNotEqual(self.result.returncode, 0)
                self.assertIn("rules/restriction/", self.result.stderr)

        self.pages[BANS] = page("Banned Cards")
        self.assertIn("\n-OP03-040 Nami\n", self.run_job())
        self.assertEqual(self.result.returncode, 0)

    def test_an_issue_never_exceeds_what_github_accepts(self):
        self.run_job()
        self.pages[BANS] = page(*[f"OP01-{number} Nami" for number in range(9000)])

        self.assertLess(len(self.run_job()), 65536)


if __name__ == "__main__":
    unittest.main()
