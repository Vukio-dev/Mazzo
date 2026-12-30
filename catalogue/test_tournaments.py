"""The daily job seam: the pages of the source go in, and the file of Tournament Decks (or its absence) is checked."""

import json
import subprocess
import sys
import tempfile
import unittest
from datetime import date, timedelta
from pathlib import Path

HERE = Path(__file__).parent
TODAY = date.today()
COLUMNS = {"date": "Date", "placing": "Place", "event": "Tournament"}
# 50 cards and the Leader.
MAIN = {**{f"OP01-{n:03}": 4 for n in range(10, 22)}, "ST01-011": 2}


def text(leader="OP01-001", main=MAIN):
    return "a".join([f"1n{leader}", *(f"{quantity}n{number}" for number, quantity in main.items())])


def row(cards=None, days_ago=1, placing="1st", event="Treasure Cup"):
    played = TODAY - timedelta(days=days_ago)
    # Neither the player nor the country may come out.
    return [text() if cards is None else cards, f"{played:%m/%d/%Y}", "Atlantis", "Someone Private", placing, event]


def page(*rows, header=("Deck", "Date", "Country", "Player", "Place", "Tournament")):
    lines = "".join(f"<tr>{''.join(f'<td><b>{cell}</b></td>' for cell in cells)}</tr>" for cells in rows)
    return f"<p>News</p><table><tr>{''.join(f'<th> {cell}\n</th>' for cell in header)}</tr>{lines}</table>"


class TournamentsTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.folder = Path(folder.name)

    def run_job(self, *pages, listed=None):
        """Runs the job. Returns the file to publish, or None. [listed] is how many pages the repo names."""
        downloads = self.folder / "pages"
        downloads.mkdir(exist_ok=True)
        for old in downloads.iterdir():
            old.unlink()
        for index, content in enumerate(pages):
            (downloads / f"{index}.html").write_text(content)
        source = {
            "name": "A Site", "link": "https://example.com/decks", "columns": COLUMNS, "dateFormat": "%m/%d/%Y",
            "pages": [f"https://example.com/{n}" for n in range(len(pages) if listed is None else listed)],
        }
        (self.folder / "source.json").write_text(json.dumps(source))
        output = self.folder / "tournaments.json"
        output.unlink(missing_ok=True)
        result = subprocess.run(
            [sys.executable, HERE / "tournaments.py", self.folder / "source.json", downloads, output],
            capture_output=True, text=True,
        )
        self.assertEqual(result.returncode == 0, output.exists(), result.stderr)
        # The logs of the job are public.
        for private in ("Someone", "Atlantis"):
            self.assertNotIn(private, result.stdout + result.stderr + (output.read_text() if output.exists() else ""))
        return json.loads(output.read_text()) if output.exists() else None

    def test_a_list_keeps_its_cards_event_placing_and_date_and_the_file_its_credit(self):
        published = self.run_job(page(row()))

        self.assertEqual(published, {
            "source": {"name": "A Site", "link": "https://example.com/decks"},
            "decks": [{
                "leader": "OP01-001", "cards": MAIN,
                "event": "Treasure Cup", "placing": "1st", "date": str(TODAY - timedelta(days=1)),
            }],
        })

    def test_only_a_leader_with_50_cards_of_the_last_6_months_stays(self):
        published = self.run_job(page(
            row(event="Good"),
            row(text(main={**MAIN, "ST01-011": 3}), event="51"),
            row(text(main={**MAIN, "ST01-011": 1}), event="49"),
            row(text().removeprefix("1nOP01-001a"), event="No Leader"),
            row("", event="Empty"),
            row("4 Nami", event="Another form"),
            row(text("OP01-002"), days_ago=170, event="Still recent"),
            row(text("OP01-003"), days_ago=190, event="Old"),
            row(text("OP01-004"), days_ago=-30, event="In the future"),
            ["Only one cell"],
        ))

        self.assertEqual([deck["event"] for deck in published["decks"]], ["Good", "Still recent"])

    def test_identical_lists_count_once_with_the_most_recent(self):
        reordered = text(main=dict(reversed(MAIN.items())))
        published = self.run_job(
            page(row(days_ago=9, event="First"), row(text("OP01-002"), days_ago=5, event="Another Leader")),
            page(row(reordered, days_ago=2, event="Last")),
        )

        self.assertEqual([deck["event"] for deck in published["decks"]], ["Last", "Another Leader"])

    def test_the_column_with_the_lists_needs_no_heading(self):
        published = self.run_job(page(row(), header=("", "Date", "Country", "Player", "Place", "Tournament")))

        self.assertEqual([deck["cards"] for deck in published["decks"]], [MAIN])

    def test_nothing_is_published_if_a_page_cannot_be_read(self):
        good = page(row())
        broken = {
            "no page listed": ([], None),
            "a page that was not downloaded": ([good], 2),
            "a page without a table": ([good, "<html>Come back later</html>"], None),
            "a table with other columns": ([good, page(row(), header=("Deck", "Day", "Country", "Player", "Place", "Tournament"))], None),
            "a page without any list that can be read": ([good, page(row("4 Nami"))], None),
            "only old lists": ([page(row(days_ago=300))], None),
        }
        for what, (pages, listed) in broken.items():
            with self.subTest(what):
                self.assertIsNone(self.run_job(*pages, listed=listed))


if __name__ == "__main__":
    unittest.main()
