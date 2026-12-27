# Release

`.github/workflows/release.yml` builds the APK with the latest Catalogue and the pictures of cards and products, signs it and leaves it as a draft in [Releases](https://github.com/Vukio-dev/Mazzo/releases). It only runs when the maintainer starts it, once the changelog has the new version:

```sh
gh workflow run release.yml
```

Only the maintainer sees the draft. Install its APK and check it, and then publish it by hand, which also creates the tag:

```sh
gh release edit v<version> --draft=false
```

- **Publishing it announces the version**: `.github/workflows/announce.yml` writes it on the server, and the phones that did not install Mazzo from Google Play say that it is out. If that workflow fails, run it again from its page. Until then nobody hears of the version.
- **A draft that is no good** is deleted before running the workflow again, which would otherwise leave two of the same version: `gh release delete v<version>`.
- **If the Catalogue or the picture of any Printing is missing**, the workflow fails and leaves no draft. If the download failed, run it again. If the source removed a picture for good, no release with pictures can be published until `catalogue/check_apk.py` allows that one to be missing.
- **The picture of a product may be missing**, and the app then shows its code and name. The check of the APK says how many it has. They come from the published Catalogue, so run the Catalogue job before the first release with them.
- **The internal code** is the number of the run, so it always goes up and a phone accepts each release over the previous one.
- **The signing key must never change**, or friends cannot update without uninstalling first. See `secrets.md`.

## The version and its texts

`shared/src/commonMain/composeResources/files/changelog.json` has an entry for each version since 1.1.0, the newest first. It names the version: 1.1.1 if it only fixes things, 1.2.0 if it adds something that players notice, 2.0.0 for a big change.

Each entry has a text for players in Spanish (`es`) and in English (`en`), of at most 500 characters each. An agent can draft them from the commits, and the maintainer approves them. They go to three places:

- **Mazzo** shows them once after an update, in the player's language, and again from "What's new" in Profile. A player who skipped versions sees all the missed ones.
- **The GitHub release** has the English one, with a link to all the commits since the last published version. The link works once the draft is published.
- **Google Play** takes both, pasted by hand in the release notes with the bundle.

The workflow fails at the start if a text is missing or too long, if the entries are out of order, or if the version is already published. To check it before:

```sh
python3 catalogue/test_changelog.py
```

## Without the pictures

No source grants rights to the pictures. To publish an APK without them, turn off the only setting:

```sh
gh workflow run release.yml -f pictures=false
```

After a takedown request, also delete the older releases, because their APKs still have the pictures: `gh release delete <tag> --cleanup-tag`.

## Google Play

Each run also keeps the same version as an app bundle, signed with the release key, for 90 days. To download it:

```sh
gh run download <run> -n mazzo-play
```

Upload `mazzo.aab` by hand in [Play Console](https://play.google.com/console), with the texts of the version in both languages as its release notes. The texts of the listing and the answers to its forms are in `play-store.md`.

- **Before the first rollout**, give Play App Signing a copy of the release key instead of letting Google generate one. Otherwise the app from Play cannot update the one from GitHub, or the other way around, and Google sign-in and the Friend links would not know its signature. The choice cannot be changed after rolling out to open testing or production.
- **Never upload a version older than the last one there**: Play rejects it.
- **To delete an account**, players use Profile in the app. Play also asks for a web page that explains it, for those without the app.
