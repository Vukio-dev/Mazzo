# Backup

Supabase's free plan pauses a project after about a week of low activity and makes no backups. Every day, `.github/workflows/backup.yml` runs a small query, so that the project counts as active, deletes the Reports reviewed more than a year ago and the suspensions kept for more than a year after their account was deleted (`supabase/daily.sql`), and exports the players' data to `backups`, a private bucket in Supabase Storage. Each export is named after its day and time in UTC, such as `2026-12-24T0329.sql.gz`, and is **deleted after 30 days**.

- **What an export has**: every table of `public` except the prices and the copy limits of the Cards, which their own jobs store again, the phones that get notifications, which register again when Mazzo opens, and when each player last notified another one, which only matters for 10 minutes. Also who each account belongs to, emails included. It does not have the secrets of the Vault, so not the `suspension_key`. It has no sessions, so after a restore into another project the players have to sign in again.
- **Never put an export in this repo, in a CI artifact or in a log.** The repo is public.
- **The exports live in the same project as the data.** They help after a mistake or a bad migration, but they would be lost with the project. Download one now and then, keep it somewhere private, and **delete it within 30 days**, as the privacy policy promises.
- **If the query or the export fails**, the workflow fails and GitHub emails whoever last edited its schedule, if their [notifications](https://github.com/settings/notifications) for Actions are on. Old exports are only deleted after a new one is stored.
- **GitHub stops scheduled workflows** in a public repo after 60 days without activity in it. `gh workflow enable backup.yml` starts this one again.

## Restore an export

Try it on the local Supabase first. It needs Docker. Work outside the repo, except where a step says otherwise.

1. In the Supabase dashboard, open **Storage**, then `backups`, and download the export.
2. Save this as `after.sql`. A phone only downloads what is newer than the last version it saw, and the export takes the versions back, so this raises them all:

   ```sql
   reset search_path;
   update public.players set version = version + extract(epoch from now())::bigint;
   update public.owned set version = version + extract(epoch from now())::bigint;
   update public.kept set version = version + extract(epoch from now())::bigint;
   update public.on_the_way set version = version + extract(epoch from now())::bigint;
   update public.decks set version = version + extract(epoch from now())::bigint;
   update public.trades set recorder_version = recorder_version + extract(epoch from now())::bigint,
       friend_version = friend_version + extract(epoch from now())::bigint;
   ```

3. Choose where it goes:
   - **The local Supabase**: in the repo, `npx supabase@3.8.0 start` and then `npx supabase@3.8.0 db reset`, which empties it. Then `export TARGET=postgresql://postgres:postgres@127.0.0.1:54322/postgres`.
   - **A new project**: publish the migrations to it, as `server.md` explains. Then set `TARGET` to its session pooler connection string. The app, the secrets and Google sign-in also have to point to the new project: see `secrets.md`. Create its `suspension_key` with the value that you kept, as the old project had it: `select vault.create_secret('<the key>', 'suspension_key');`
   - **The same project**: set `TARGET` to `SUPABASE_DB_URL`. First run the **Backup** workflow by hand and download what it stores, because the next step deletes the players' current data.
4. Restore it. Either all of it is applied or nothing is:

   ```sh
   { echo 'delete from public.trades; delete from public.reports; delete from public.communities; delete from public.deleted_suspensions; delete from public.notices; delete from public.latest_version; delete from auth.users;' && gunzip -c 2026-12-24T0329.sql.gz && cat after.sql; } > restore.sql &&
     docker run --rm -i --network host -e TARGET postgres:17 \
       sh -c 'psql "$TARGET" -q -v ON_ERROR_STOP=1 --single-transaction' < restore.sql > /dev/null
   ```

   The first line empties Trades, Reports, Communities, kept suspensions, Notices and the latest version, which deleting the accounts would leave behind, and then deletes every account with the rest of their data, because the export cannot be added over rows that already exist. A new table that no account takes away with it has to be added there. Keep the `&&`: without them, a damaged export would delete everything and restore nothing. Delete the export and `restore.sql` from your computer when you no longer need them.
5. In a new project, run the **Catalogue** and **Prices** workflows by hand. Until the first one stores the copy limits, nobody offers Spares (see `server.md`).
6. Compare the number of players, Copies and Trades with what you expect, and open the app as one of them.

An account deleted after the export comes back with it: ask whoever deleted theirs before restoring, and delete it again, running `keep_suspension` first if they are Suspended (see `server.md`).

What a player added after the export stays on their phone, but the server no longer has it.

Tried on 2026-12-29 on the local Supabase with a few players: Copies, Decks, Kept marks, Trades, among them one whose players were both deleted from the dashboard, a Community with a request to join, Reports about a player and a Community, a Notice and a latest version. Restored over that data and into an emptied database, every exported table had the same rows with the same content, and new rows could be added.
