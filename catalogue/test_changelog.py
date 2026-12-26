"""The release seam: a changelog goes in, and whether it may be released, and with which notes, is checked."""

import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

HERE = Path(__file__).parent
CHANGELOG = HERE.parent / "shared/src/commonMain/composeResources/files/changelog.json"
NEWEST = {"version": "1.10.0", "es": "Novedades", "en": "News"}
OLDER = {"version": "1.9.0", "es": "Otras", "en": "Others"}


class ChangelogTest(unittest.TestCase):
    def release(self, *entries, published=("v1.0.13",)):
        """The version and the notes that a release with these entries would have, or None if it may not go out."""
        with tempfile.TemporaryDirectory() as folder:
            changelog, tags, notes = (Path(folder) / name for name in ("changelog.json", "published.txt", "notes.md"))
            changelog.write_text(json.dumps(entries))
            tags.write_text("".join(f"{tag}\n" for tag in published))
            command = [sys.executable, HERE / "changelog.py", changelog, tags, "Vukio-dev/Mazzo", notes]
            result = subprocess.run(command, capture_output=True, text=True)
            return (result.stdout.strip(), notes.read_text()) if result.returncode == 0 else None

    def test_the_newest_entry_gives_the_version_and_the_english_notes(self):
        version, notes = self.release(NEWEST, OLDER, published=("v1.9.0", "v1.0.13", "v1.0.9"))
        self.assertEqual("1.10.0", version)
        self.assertEqual("News\n\n[All commits](https://github.com/Vukio-dev/Mazzo/compare/v1.9.0...v1.10.0)\n", notes)

    def test_one_without_a_text_in_both_languages_may_not(self):
        for language in ("es", "en"):
            self.assertIsNone(self.release({**NEWEST, language: " "}))
            self.assertIsNone(self.release({key: text for key, text in NEWEST.items() if key != language}))
        self.assertIsNone(self.release())

    def test_one_over_500_characters_may_not(self):
        for language in ("es", "en"):
            self.assertIsNotNone(self.release({**NEWEST, language: "ñ" * 500}))
            self.assertIsNone(self.release({**NEWEST, language: "ñ" * 501}))

    def test_one_that_is_already_published_may_not(self):
        self.assertIsNone(self.release(NEWEST, OLDER, published=("v1.10.0", "v1.9.0")))

    def test_the_newest_goes_first(self):
        self.assertIsNone(self.release(OLDER, NEWEST))
        self.assertIsNone(self.release(NEWEST, NEWEST))

    def test_a_version_that_is_not_three_numbers_may_not(self):
        self.assertIsNone(self.release({**NEWEST, "version": "1.10"}))
        self.assertIsNone(self.release({**NEWEST, "version": "v1.10.0"}))

    def test_that_of_mazzo_has_everything(self):
        self.assertIsNotNone(self.release(*json.loads(CHANGELOG.read_text())))


if __name__ == "__main__":
    unittest.main()
