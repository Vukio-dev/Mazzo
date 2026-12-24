# Secrets and keys

What the app, the daily jobs and the release build need, and what each value is for. No secret value belongs in this repo.

## GitHub Actions secrets

| Name | What it is for |
| --- | --- |
| `SUPABASE_SECRET_KEY` | Lets the daily jobs write to Supabase, such as publishing the Catalogue in Storage and storing the prices. It bypasses every access rule, so it must never reach the app. |
| `SUPABASE_DB_URL` | Postgres connection string, password included, for the daily query, the scheduled export and publishing migrations (see `server.md`). It uses the session pooler because GitHub's runners have no IPv6. |
| `RELEASE_KEYSTORE_BASE64` | The release signing keystore (PKCS12), encoded in base64. The release build signs the APK with it (see `release.md`). |
| `RELEASE_KEYSTORE_PASSWORD` | Password of that keystore and of the key inside it. The key's alias is `mazzo`. |

## GitHub Actions variables

These end up inside the app, so they are public by design. A local copy goes in `.env`, which git ignores.

| Name | What it is for |
| --- | --- |
| `SUPABASE_URL` | Address of the Supabase project. The build also needs it, to download the Catalogue that ships in the app, and the app looks there for a newer one. |
| `SUPABASE_PUBLISHABLE_KEY` | Identifies the app to Supabase. It only reaches what the access rules allow. The build writes it into the app. |
| `GOOGLE_WEB_CLIENT_ID` | The app asks Google for a sign-in token meant for this client, and Supabase accepts it. The build writes it into the app. |

## Kept outside GitHub

- **The release keystore and its password**: the maintainer keeps a backup of both. GitHub never shows a secret again, so it does not count as a backup. Without them, friends cannot install an update over the app they have.
- **The Google client secret**: only Supabase's Google provider has it.
- **The database password**: in the maintainer's password manager. It can be reset in Supabase, and then `SUPABASE_DB_URL` has to be updated.

## Google clients

Google sign-in needs three OAuth clients in the same Google Cloud project: one of type Web, and two of type Android for `com.vukio.mazzo`, one with the SHA-1 fingerprint of the debug key and one with that of the release key. A debug build from another computer has another debug key, so its fingerprint needs its own Android client.
