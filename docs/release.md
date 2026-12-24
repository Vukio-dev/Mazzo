# Release

`.github/workflows/release.yml` builds the APK with the latest Catalogue and the card pictures, signs it and publishes it in [Releases](https://github.com/Vukio-dev/Mazzo/releases). It only runs when the maintainer starts it:

```sh
gh workflow run release.yml
```

- **If the Catalogue or the picture of any Printing is missing**, the workflow fails and publishes nothing. If the download failed, run it again. If the source removed a picture for good, no release with pictures can be published until `catalogue/check_apk.py` allows that one to be missing.
- **The version** is `1.0.` and the number of the run, so it always goes up and a phone accepts each release over the previous one.
- **The signing key must never change**, or friends cannot update without uninstalling first. See `secrets.md`.

## Without the pictures

No source grants rights to the pictures. To publish an APK without them, turn off the only setting:

```sh
gh workflow run release.yml -f pictures=false
```

After a takedown request, also delete the older releases, because their APKs still have the pictures: `gh release delete <tag> --cleanup-tag`.
