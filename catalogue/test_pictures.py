"""The build seam: a Catalogue goes in, and the small pictures that the app ships are checked. It runs Gradle."""

import base64
import json
import os
import subprocess
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).parent.parent
# 40 x 20, lossy, the left half transparent and the right half red, like Bandai's pictures of products.
WEBP = base64.b64decode(
    "UklGRoQAAABXRUJQVlA4WAoAAAAQAAAAJwAAEwAAQUxQSBQAAAABDzD/ERFCIED4r3VgQEBE/wOsPVZQOCBKAAAAcAMAnQEqKAAUAD7RVqVMqCSjojAaqAEA"
    "GgljAC7/wNsZ91doAP72vYfjn305MfStiyBd//XvQYcG//AruvexODfp/vOmkEwAAAA="
)
# A single white pixel.
PNG = base64.b64decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAAAAAA6fptVAAAACklEQVR4nGP4DwABAQEAsTj4+QAAAABJRU5ErkJggg==")


class PicturesTest(unittest.TestCase):
    def test_products_have_a_small_picture_and_one_that_fails_does_not_stop_the_build(self):
        with tempfile.TemporaryDirectory() as folder:
            folder = Path(folder)
            (folder / "good.webp").write_bytes(WEBP)
            (folder / "cut.webp").write_bytes(WEBP[:60])
            (folder / "page.webp").write_text("<html>Not a picture</html>")
            (folder / "card.png").write_bytes(PNG)
            products = {"OP-01": "good.webp", "OP-02": "cut.webp", "OP-03": "page.webp", "OP-04": "gone.webp"}
            published = folder / "storage/v1/object/public/catalogue/catalogue.json"
            published.parent.mkdir(parents=True)
            published.write_text(json.dumps({
                "cards": [{"number": "OP01-001"}],
                "printings": [{"language": "en", "id": "OP01-001", "picture": (folder / "card.png").as_uri()}],
                "products": [{"code": code, "picture": (folder / name).as_uri()} for code, name in products.items()]
                + [{"code": "OP-05", "picture": None}, {"code": "OP-06", "picture": "not an address"}],
            }))
            # Apart from the pictures of the real build.
            script = folder / "init.gradle"
            script.write_text(f"allprojects {{ layout.buildDirectory = new File('{folder.as_posix()}/build/' + name) }}")

            subprocess.run(
                [ROOT / "gradlew", "-p", ROOT, "-q", "-I", script, ":shared:fetchPictures"],
                env={**os.environ, "SUPABASE_URL": folder.as_uri()}, check=True,
            )

            pictures = folder / "build/shared/pictures"
            shipped = {file.relative_to(pictures).as_posix(): file.read_bytes() for file in pictures.rglob("*") if file.is_file()}
            self.assertEqual({"en/OP01-001.jpg", "products/OP-01.jpg"}, shipped.keys())
            for picture in shipped.values():
                self.assertEqual(b"\xff\xd8\xff", picture[:3])


if __name__ == "__main__":
    unittest.main()
