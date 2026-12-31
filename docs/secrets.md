# Secrets and keys

What the app, the daily jobs and the release build need, and what each value is for. No secret value belongs in this repo.

## GitHub Actions secrets

| Name | What it is for |
| --- | --- |
| `SUPABASE_SECRET_KEY` | Lets the workflows write to Supabase, such as publishing the Catalogue in Storage, storing the prices and announcing a release. It bypasses every access rule, so it must never reach the app. |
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
| `FIREBASE_APP_ID` | Which app of the Firebase project this is. The build writes it into the app, as the next two. Without all three, the app has no notifications and the rest works. |
| `FIREBASE_PROJECT_ID` | The Firebase project that sends the notifications. |
| `FIREBASE_API_KEY` | Identifies the app to Firebase. It only works for the Firebase APIs that it is restricted to. |

## Supabase secrets

`npx supabase@3.8.0 secrets set --remote=<project> --env-file <file>` sets the first two from a file outside the repo, or the dashboard does, in the secrets of the Edge Functions. `server.md` explains how to set the others.

| Name | Where | What it is for |
| --- | --- | --- |
| `FIREBASE_SERVICE_ACCOUNT` | Edge Functions | The whole JSON key of a Google service account that only has the role "Firebase Cloud Messaging API Admin". Whoever has it can send notifications to every player. |
| `PUSH_SECRET` | Edge Functions | Proves to the function `push` that the database is calling. Any long random value, such as the output of `openssl rand -hex 32`. |
| `push_secret` | Vault | The same value, for the database to send it. |
| `push_url` | Vault | The address of the function. It is not secret, but each project has its own. |
| `suspension_key` | Vault | Makes the hash of the Google id of who deletes a Suspended account. Without it no suspension outlives its account. It is not in the backups. |

## Kept outside GitHub

- **The release keystore and its password**: the maintainer keeps a backup of both. GitHub never shows a secret again, so it does not count as a backup. Without them, friends cannot install an update over the app they have.
- **The Google client secret**: only Supabase's Google provider has it.
- **`suspension_key`**: the maintainer keeps a copy. A new project needs the same one, or the suspensions that a backup has are useless.
- **The database password**: in the maintainer's password manager. It can be reset in Supabase, and then `SUPABASE_DB_URL` has to be updated.

## Google clients

Google sign-in needs three OAuth clients in the same Google Cloud project: one of type Web, and two of type Android for `dev.vukio.mazzo`, one with the SHA-1 fingerprint of the debug key and one with that of the release key. A debug build from another computer has another debug key, so its fingerprint needs its own Android client. The two Android clients for `com.vukio.mazzo` stay in Google Cloud while the old app is in use.
