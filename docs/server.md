# Server

The tables, functions and access rules live in `supabase/migrations`, and the Edge Function that sends the notifications in `supabase/functions/push`. `supabase/config.jsonc` is for the local Supabase, which needs Docker, and for publishing that function.

- **Test**: `npx supabase@3.8.0 start`, then `python3 supabase/test_server.py`. After changing a migration that was never published, `npx supabase@3.8.0 db reset` applies it again. `npx deno@2.1.4 test supabase/test_push.ts` tests the Edge Function, without Firebase.
- **Publish**: `npx supabase@3.8.0 db push --db-url "$SUPABASE_DB_URL"` applies to the hosted project the migrations it lacks. Do it before releasing an app that needs them. Never edit a published migration: add another one.
- **Publish the Edge Function**: `npx supabase@3.8.0 login` once, and then `npx supabase@3.8.0 functions deploy push --remote=<project> --use-api`, where `<project>` is what goes before `.supabase.co` in `SUPABASE_URL`. It is only needed when `supabase/functions/push` changes.
- **Versions of the app**: the functions that end in `_v2` are for 1.1.0 and later. The same names without it, and `sync_collection` and `find_player`, are for the versions before it, which can do less and read only the answers that they know. A migration deletes them 6 months after the release of 1.1.0.
- **Codes**: every function that takes a code calls `limit_tries` before it answers. After 20 failed tries in an hour, a player gets HTTP 429 for any code until an hour after the first one. To let someone try again before that: `delete from public.failed_tries where player = '<id>';`
- **Back up and restore**: see `backup.md`.

## Who sees whom

`can_see(other)` says whether the caller and another player may see each other, which a block by either of them prevents. Every function that shows, finds or sends something to another player has to ask it. `is_friend`, `player_with_code` and `notify_player` already do.

In a Community, `sees_member(community, other)` says it instead, because whoever runs it sees every member. `runs_community(community)` says who that is. However a member goes, `take_out(community, who)` does it: it passes the role of Owner to `next_owner(community)` and deletes the Community when nobody is left. Everything that changes a Community locks its row before those of players.

## Terms of use

Until a player accepts the version of the terms that `required_terms()` gives, every function that ends in `_v2` for a player fails with status 428, except the ones to read and accept the terms, to forget a phone and to delete the account. Each new function has to start with `require_terms()`. The versions of the app before 1.1.0 are not asked.

`players.terms_version` and `players.terms_accepted` keep which version each player accepted last, and when.

To ask everybody again, only when the terms change in something that matters, publish the new text and then a migration with the next number:

```sql
create or replace function public.required_terms() returns integer
language sql immutable set search_path = '' as $$
    select 2;
$$;
```

## Notices

A Notice is a message for players, which shows as a card at the top of the first screen until it ends or they close it. To write one, insert a row in the table `notices`, in the **Table Editor** of the dashboard:

| Column | What to write |
| --- | --- |
| `id` | Nothing, it fills itself. The highest one is the newest |
| `es`, `en` | The text in Spanish and in English. Both are required |
| `ends` | When it stops showing. Required, and in UTC unless it has another time zone: `2027-03-01 20:00+01` |
| `highest_version` | The last version that gets it, such as `1.1.0`, always with three numbers. Empty for everyone |
| `has_update` | Whether it has an "Update" button, which leads to Google Play or GitHub, wherever the phone installed Mazzo from. It needs a `highest_version`: the last version that is too old |

- Phones ask for the Notices each time that Mazzo comes to the front with a connection. It is never a notification.
- Players see one at a time, from the newest. One that they close does not come back on that phone, except one with "Update", which returns each time that Mazzo opens from scratch until they update.
- To take one back, delete its row or bring `ends` forward. A corrected text does not come back to those who closed it: for that, write another one.
- A Notice never blocks Mazzo. If an old version can damage shared data, the server has to reject its changes.

The table `latest_version` is not for writing by hand. `.github/workflows/announce.yml` fills it when the draft of a release is published, and phones that did not install Mazzo from Google Play then see that there is a new version.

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
