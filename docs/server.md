# Server

The tables, functions and access rules live in `supabase/migrations`, and the Edge Function that sends the notifications in `supabase/functions/push`. `supabase/config.jsonc` is for the local Supabase, which needs Docker, and for publishing that function.

- **Test**: `npx supabase@3.8.0 start`, then `python3 supabase/test_server.py`. After changing a migration that was never published, `npx supabase@3.8.0 db reset` applies it again. `npx deno@2.1.4 test supabase/test_push.ts` tests the Edge Function, without Firebase.
- **Publish**: `npx supabase@3.8.0 db push --db-url "$SUPABASE_DB_URL"` applies to the hosted project the migrations it lacks. Do it before releasing an app that needs them. Never edit a published migration: add another one.
- **Publish the Edge Function**: `npx supabase@3.8.0 login` once, and then `npx supabase@3.8.0 functions deploy push --remote=<project> --use-api`, where `<project>` is what goes before `.supabase.co` in `SUPABASE_URL`. It is only needed when `supabase/functions/push` changes.
- **Versions of the app**: the functions that end in `_v2` are for 1.1.0 and later. The same names without it, and `sync_collection` and `find_player`, are for the versions before it, which can do less and read only the answers that they know. A migration deletes them 6 months after the release of 1.1.0.
- **Codes**: every function that takes a code calls `limit_tries` before it answers. After 20 failed tries in an hour, a player gets HTTP 429 for any code until an hour after the first one. To let someone try again before that: `delete from public.failed_tries where player = '<id>';`
- **Back up and restore**: see `backup.md`.

## Notifications

A trigger decides which phones to notify and calls the Edge Function `push`, which sends the notification through Firebase. See `adr/0005-push-through-firebase.md`.

To turn them on in a project, publish the migrations and the function, and then:

1. Set the function's two secrets, as `secrets.md` explains: `FIREBASE_SERVICE_ACCOUNT` and `PUSH_SECRET`.
2. Run this in the **SQL Editor** of the dashboard, with the same `PUSH_SECRET`. It keeps both values encrypted in Supabase Vault:

   ```sql
   select vault.create_secret('https://<project>.supabase.co/functions/v1/push', 'push_url');
   select vault.create_secret('<PUSH_SECRET>', 'push_secret');
   ```

   To change one later: `select vault.update_secret((select id from vault.secrets where name = 'push_secret'), '<new value>');`

Without those two values the database sends nothing, and everything else works. This also turns the notifications off: `delete from vault.secrets where name = 'push_url';`

If a notification does not arrive, `select created, status_code, content, error_msg from net._http_response order by id desc limit 20;` shows the answers of the last hours:

- `200` and a list with what Firebase answered for each phone. `404` there is a phone that no longer exists, already removed.
- `401`: `PUSH_SECRET` and `push_secret` are not the same.
- `500`: the reason is in the function's logs, in the dashboard.
- No row: the player has no phone in `public.phones`, or the two values are missing.
