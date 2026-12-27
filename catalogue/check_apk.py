"""Stops a release whose APK lacks the Catalogue, the way to reach the server or the picture of any Printing.

With the pictures off, it stops one that has any. A product may lack its picture, because the app shows a label.

Usage: check_apk.py <app.apk> <true or false: whether it ships the pictures>
"""

import json
import sys
import zipfile

FILES = "assets/composeResources/com.vukio.mazzo.resources/files"

if __name__ == "__main__":
    path, ships_pictures = sys.argv[1:]
    with zipfile.ZipFile(path) as apk:
        catalogue = json.loads(apk.read(f"{FILES}/catalogue.json"))
        server = json.loads(apk.read(f"{FILES}/server.json"))
        shipped = {file.filename for file in apk.infolist() if file.file_size}
    if not catalogue["cards"] or not catalogue["printings"]:
        sys.exit("The Catalogue is empty")
    if empty := [name for name in ("url", "publishableKey", "googleClientId") if not server[name]]:
        sys.exit(f"The app cannot reach the server without {', '.join(empty)}")
    pictures = {name for name in shipped if name.startswith(f"{FILES}/pictures/")}
    if ships_pictures == "false":
        if pictures:
            sys.exit(f"It has {len(pictures)} pictures, and they are off")
    else:
        printings = [f"{p['language']}/{p['id']}" for p in catalogue["printings"]]
        if missing := [p for p in printings if f"{FILES}/pictures/{p}.jpg" not in pictures]:
            sys.exit(f"{len(missing)} Printings have no picture, such as {', '.join(missing[:20])}")
    of_products = sum(name.startswith(f"{FILES}/pictures/products/") for name in pictures)
    print(f"{len(catalogue['printings'])} Printings and {len(pictures)} pictures, {of_products} of them of products")
