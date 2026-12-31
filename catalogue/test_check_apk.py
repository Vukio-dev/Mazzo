"""The release seam: an APK goes in, and whether it may be published is checked."""

import json
import subprocess
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path

HERE = Path(__file__).parent
FILES = "assets/composeResources/dev.vukio.mazzo.resources/files"
CATALOGUE = {
    "cards": [{"number": "OP01-016"}],
    "printings": [{"language": "en", "id": "OP01-016"}, {"language": "en", "id": "OP01-016_p1"}],
    "products": [{"code": "OP-01", "picture": "https://example.com/op01.webp"}, {"code": "ST-01", "picture": None}],
}
SERVER = {"url": "https://example.supabase.co", "publishableKey": "key", "googleClientId": "client"}
PICTURES = ["en/OP01-016.jpg", "en/OP01-016_p1.jpg"]


class CheckApkTest(unittest.TestCase):
    def check(self, catalogue=CATALOGUE, server=SERVER, pictures=PICTURES, setting="true", picture=b"picture"):
        """Whether an APK with these contents may be published. None leaves a file out."""
        with tempfile.TemporaryDirectory() as folder:
            apk = Path(folder) / "app.apk"
            with zipfile.ZipFile(apk, "w") as file:
                for name, content in {"catalogue.json": catalogue, "server.json": server}.items():
                    if content is not None:
                        file.writestr(f"{FILES}/{name}", content if isinstance(content, str) else json.dumps(content))
                for name in pictures:
                    file.writestr(f"{FILES}/pictures/{name}", picture)
            command = [sys.executable, HERE / "check_apk.py", apk, setting]
            return subprocess.run(command, capture_output=True).returncode == 0

    def test_a_complete_one_may_be_published(self):
        self.assertTrue(self.check())

    def test_one_without_a_picture_may_not(self):
        self.assertFalse(self.check(pictures=PICTURES[:1]))
        self.assertFalse(self.check(pictures=[]))
        self.assertFalse(self.check(picture=b""))

    def test_the_picture_of_a_product_may_be_missing(self):
        self.assertTrue(self.check(pictures=[*PICTURES, "products/OP-01.jpg"]))
        self.assertFalse(self.check(pictures=[PICTURES[0], "products/OP-01.jpg"]))

    def test_one_without_a_whole_catalogue_may_not(self):
        self.assertFalse(self.check(catalogue=None))
        self.assertFalse(self.check(catalogue='{"cards": [{"num'))
        self.assertFalse(self.check(catalogue={"cards": [], "printings": []}, pictures=[]))

    def test_one_that_cannot_reach_the_server_may_not(self):
        self.assertFalse(self.check(server=None))
        self.assertFalse(self.check(server={**SERVER, "publishableKey": ""}))

    def test_with_the_pictures_off_it_may_have_none(self):
        self.assertTrue(self.check(pictures=[], setting="false"))
        self.assertFalse(self.check(pictures=PICTURES[:1], setting="false"))
        self.assertFalse(self.check(pictures=["products/OP-01.jpg"], setting="false"))


if __name__ == "__main__":
    unittest.main()
