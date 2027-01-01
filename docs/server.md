# Server

The tables, functions and access rules live in `supabase/migrations`, and the Edge Function that sends the notifications in `supabase/functions/push`. `supabase/config.jsonc` is for the local Supabase, which needs Docker, and for publishing that function.

- **Test**: `npx supabase@3.8.0 start`, then `python3 supabase/test_server.py`. After changing a migration that was never published, `npx supabase@3.8.0 db reset` applies it again. `npx deno@2.1.4 test supabase/test_push.ts` tests the Edge Function, without Firebase.
- **Publish**: `npx supabase@3.8.0 db push --db-url "$SUPABASE_DB_URL"` applies to the hosted project the migrations it lacks. Do it before releasing an app that needs them. Never edit a published migration: add another one.
- **Publish the Edge Function**: `npx supabase@3.8.0 login` once, and then `npx supabase@3.8.0 functions deploy push --remote=<project> --use-api`, where `<project>` is what goes before `.supabase.co` in `SUPABASE_URL`. It is only needed when `supabase/functions/push` changes.
- **Versions of the app**: the functions that end in `_v2` are for 1.1.0 and later. The same names without it, and `sync_collection` and `find_player`, are for the versions before it, which can do less and read only the answers that they know. A migration deletes them 6 months after the release of 1.1.0.
- **Codes**: every function that takes a code calls `limit_tries` before it answers. After 20 failed tries in an hour, a player gets HTTP 429 for any code until an hour after the first one. To let someone try again before that: `delete from public.failed_tries where player = '<id>';`
- **Back up and restore**: see `backup.md`.

## Limits

What one player can store and send, so that the server stays usable for everyone. No honest player gets near them.

| Limit | At the limit |
| --- | --- |
| 10000 Copies of a Printing | The quantity stays at 10000 |
| 30000 Printings in the Collection | The sync, or accepting a Trade, does not finish |
| 30000 Kept marks | The sync, or accepting a Trade, does not finish |
| 10000 of a Printing on the way | The quantity stays at 10000 |
| 30000 Printings on the way, also those at 0 | A new one is not stored, and the rest of the sync is |
| An arrival of more than fits in the two limits of the Collection above | What does not fit stays on the way, and the rest of the sync is stored |
| 200000 changes to what is on the way, in the life of the account | The next ones are not stored, and the rest of the sync is |
| 200000 changes to the Collection, Decks and marks, in the life of the account | The sync, or accepting a Trade, does not finish |
| 5000000 bytes of Decks | The sync, or accepting a Trade, does not finish |
| 1000 rows of Copies in a Trade | The Trade is rejected, and changing one fails |
| 50 pending Trades recorded with the same Friend | The Trade is rejected |
| 50000 rows of Copies in all the Trades that the player recorded | The Trade is rejected |

`keep_limits` fails what goes over those of the Collection, the marks, the changes and the Decks, and saves nothing of that call. A sync that only downloads still works. `change_owned` stops the quantity, and `record_trade` rejects a Trade, so that the rest of the sync is saved. A proposal that it rejects fails instead.

How much each player can ask is limited too:

| Limit | After |
| --- | --- |
| 4 requests a second | 240 at once |
| 100 KB sent in syncs a second | About 6 MB at once |

Over it, the answer is HTTP 429, and the app syncs again later. Calls that only read, and calls without an account, are not counted. A call that fails counts too. PostgREST runs `limits.check_request` before each request because of a setting of the role `authenticator`, and the count is in the sequences `limits.bucket_*`, one of which each player shares with any other whose id falls in it.

- **Turn it off** in an emergency, in the **SQL Editor**: `alter role authenticator reset pgrst.db_pre_request; notify pgrst, 'reload config';`
- **Let a player in** before: `select setval(('limits.bucket_' || (hashtextextended('<id>', 0) & 511))::regclass, 1);`

Notifications are limited too, and only they: what the player did works all the same.

| Limit | At the limit |
| --- | --- |
| A notification every 10 minutes from a player to another one of the same kind | The next ones are not sent |
| 5 phones of a player | The one that registered longest ago gets no more |

`notify_player` records each one in `public.notified`, and `register_phone_v2` deletes the other phones. Those that say that a request to join was accepted, and those about Reports, are not recorded there.

## Who sees whom

`can_see(other)` says whether the caller and another player may see each other, which a block by either of them, or either of them being Suspended, prevents. Every function that shows, finds or sends something to another player has to ask it. `is_friend`, `player_with_code` and `notify_player` already do. `can_see_other(trade)` asks it about the other player of a Trade, to hide it while it is pending. Reporting a player does not ask it, because refusing would tell someone that they are Blocked.

In a Community, `sees_member(community, other)` says it instead, because whoever runs it sees every member. `runs_community(community)` says whether the caller does, as its Owner or an Admin, and `is_owner_of(community, who)` whether someone is its Owner, whom nobody can expel or demote. However a member goes, `take_out(community, who)` does it: it passes the role of Owner to `next_owner(community)`, the Admin who joined first or else the member who did, and deletes the Community when there is none. A Suspended member stays, and `pass_on_role(community)` takes their role instead, but they never become the Owner: an Owner who leaves while only Suspended members remain takes the Community with them. Everything that changes a Community locks its row before those of players.

`can_trade(other)` says whether the caller and another player can have a Trade that waits for an answer: they may see each other, and are Friends or share a Community. Recording one still takes `is_friend`. When that ends, `end_waiting_trades(other, one)` removes their pending Trades and their requests to undo, and `trades.undo_ended` marks the accepted ones as final unless they become Friends again. Ending a friendship and blocking call it. For a Community, the trigger `end_trades` on `community_members` does, for each pair that is no longer related, so deleting its rows in any way is enough.

## Names

`check_name` refuses, with status 422, the names of players and Communities that could pass for empty or for another one: control and invisible characters, spaces other than the common and the Japanese one, and nothing to see. Joiners stay between emoji, the non-joiner between Arabic letters, and both after a virama. The functions that write a name call it, so a name stored before stays until it changes. A version of the app before 1.2.0 says that the name could not be saved, and asks to check the connection.

To find the names stored before that it refuses, in the **SQL Editor**, and then remove them as below:

```sql
do $$
declare
    found record;
begin
    for found in select 'player' as kind, id, name from public.players where name is not null
        union all select 'community', id, name from public.communities where name <> ''
    loop
        begin
            perform public.check_name(found.name);
        exception when sqlstate 'PT422' then
            raise notice '% %: %', found.kind, found.id, found.name;
        end;
    end loop;
end
$$;
```

## Spares

`get_spares_v2` is the only thing that tells a member of a Community what another one has: how many Copies of each Card they offer, and the most of each Printing. `spares_of(who)` works it out here, because a phone that received the Collection or the Kept marks could show them. `can_be_asked` uses it too, so that nobody asks a member for more.

It needs the Playset of each Card, which the table `copy_limits` has. The **Catalogue** workflow stores it every day once the variable `STORE_COPY_LIMITS` is `true`. Until then nobody offers Spares, and neither does a Card that is not there. To turn it on, after publishing the migrations:

```sh
gh variable set STORE_COPY_LIMITS --body true
gh workflow run catalogue.yml
```

A new limit reaches the phones by itself: `store_copy_limits` raises the version of whoever owns the Card.

## Terms of use

Until a player accepts the version of the terms that `required_terms()` gives, every function that ends in `_v2` for a player fails with status 428, except the ones to read and accept the terms, to forget a phone and to delete the account, and `get_prices_v2`, which needs no account. Each new function has to start with `require_terms()`. The versions of the app before 1.1.0 are not asked.

`players.terms_version` and `players.terms_accepted` keep which version each player accepted last, and when.

To ask everybody again, only when the terms change in something that matters, publish the new text and then a migration with the next number:

```sql
create or replace function public.required_terms() returns integer
language sql immutable set search_path = '' as $$
    select 2;
$$;
```

## Deleted accounts

No record of them is kept, except of a suspension, as [below](#remove-a-name-and-suspend). A phone whose session is still valid learns it because `missing_terms_v2`, and so `require_terms`, fails with status 410 when the caller is not in `auth.users`. A new account that has not accepted the terms is there, although it is not in `players` yet. Once the session expires, the app calls `account_exists(account)`, which needs no account and says only whether that id exists.

When a player asks by email to delete their account, copy their id from **Authentication > Users** and run this in the **SQL Editor**, which does the same as the button of the app. Deleting the user in the dashboard would leave their name in the Trades of the others.

```sql
begin;
select set_config('request.jwt.claims', json_build_object('sub', '<id>', 'role', 'authenticated')::text, true);
select public.delete_account_v2();
commit;
```

## Reports

A Report is what a player tells the maintainer about another one or about a Community. It changes nothing by itself, and only the dashboard can read it or close it. The terms of use promise a review within 14 days.

1. Read those that wait, in the **SQL Editor**: `select id, created, name, reason, explanation, reported, community from public.reports where reviewed is null order by id;`

   `name` is the one that the player or the Community had at that moment. `reported` is the id of the player, and `community` that of the Community. Both are empty if the Community is gone. `reporter` is who sent it, or null if they deleted their account.
2. Act if it goes against the terms, as the next two sections explain.
3. Close it with its `id`, and whether you took action: `select public.close_report(12, true);`

The next time that the reporter opens Mazzo, they see once "We reviewed your report and took action" or "We reviewed your report and found nothing against the terms". Closing cannot be undone.

- A player can have one Report about the same person or Community waiting for its review, and send 10 in 24 hours.
- A Report is deleted a year after its review, by `supabase/daily.sql`, which `.github/workflows/backup.yml` runs every day. It is also deleted with the account of the reported player. One about a Community stays when the Community goes, so that its reporter sees the outcome.

To get a notification for each one on your phone, which names nobody, say which account is yours. The notifications of the project have to be on, as explained below, and Mazzo signed in on that phone:

```sql
select vault.create_secret((select id::text from auth.users where email = '<your email>'), 'maintainer');
```

To change it, or to stop them: `delete from vault.secrets where name = 'maintainer';`

## Remove a name and suspend

Run these in the **SQL Editor**, with the player's id. In a Report it is `reported`. Nobody can call them from the app. They fail if there is no such player, and send no notification.

- **Remove a name**: `select public.remove_name('<id>');`

  The player reads that it goes against the terms, and has to choose another one before using Friends, Trades and Communities. Meanwhile the others see "Player without a name", also in the Trades that kept a copy of the old one. Nothing stops them from choosing the same one again: suspend them if they do.
- **Suspend**: `select public.suspend_player('<id>', '<reason>');`

  The player reads the reason as you write it, so write it for them and in their language. They also read that they can write to `mazzo@vukio.dev`. Doing it again replaces the reason.

  They and the others stop seeing and finding each other. Friendships, requests, pending Trades and Communities are hidden, not deleted, except a Community whose Owner leaves it, or deletes the account, while everybody else in it is Suspended. If they are the Owner or an Admin of a Community, they lose the role, and an Owner's passes to someone who is not Suspended, if there is anyone. Accepted Trades stay in both histories. Their Collection and Decks go on syncing, and they can delete the account. Friends are told nothing.
- **Lift it**: `select public.lift_suspension('<id>');`

  What was hidden returns, except what someone blocked or deleted meanwhile, also by leaving a Community as said above. They are normal members of their Communities, unless nobody else could run one.

A suspension outlives the account. When a Suspended player deletes it, `deleted_suspensions` keeps a hash of their Google id, made with a key, the reason and the day, for 1 year. If they sign in again, the new account is Suspended with that reason and the record goes; deleting it again starts another year. To appeal, they sign in again and write: without the account nobody can tell which record is theirs, and `lift_suspension` on the new one leaves nothing. `daily.sql` deletes the old records.

The key is a secret of the Vault. **Create it once, before anyone deletes an account**, in the **SQL Editor**, and keep a copy in your password manager (see `secrets.md`):

```sql
select vault.create_secret(encode(extensions.gen_random_bytes(32), 'hex'), 'suspension_key');
select decrypted_secret from vault.decrypted_secrets where name = 'suspension_key';
```

While it is not there, accounts are deleted as always and no suspension is kept; the database logs a warning. Changing it makes the kept records useless.

[Deleting the account of a Suspended player by hand](#deleted-accounts) keeps the suspension too.

Each phone shows the change the next time that it syncs, which happens when Mazzo opens. To see who is Suspended: `select id, name, suspension from public.players where suspension is not null;`

## Remove the name of a Community and close it

Run these in the **SQL Editor** too, with the Community's id. In a Report it is `community`. To find it by its name: `select id, name, code from public.communities where name ilike '%<part of it>%';` They fail if there is no such Community, and send no notification.

- **Remove its name**: `select public.remove_community_name('<id>');`

  Everybody sees "Community without a name" until its Owner or an Admin chooses another one. Mazzo does not tell them why, and nothing stops them from choosing the same one again: close it if they do.
- **Close it**: `select public.close_community('<id>');`

  It is deleted for all its members, with the requests to join. Their phones say "You are no longer in" it, without the reason. It cannot be undone. The players are not Suspended and can create another one.

Then close the Report, as above.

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

Draft for the release day of 1.2.0, to write once the new privacy policy is published, with no `highest_version` nor `has_update`:

- `es`: Con Mazzo 1.2.0 cambia la política de privacidad: podrás apuntar las cartas en camino, que solo verás tú, y explica lo de Google Play y la prueba cerrada. Además, si tu cuenta está suspendida y la eliminas, guardamos 1 año el motivo y un código sacado de tu id de Google, por si vuelves. Léela en https://mazzo.vukio.dev/privacy.html
- `en`: Mazzo 1.2.0 changes the privacy policy: you will be able to note cards on the way, which only you see, and it covers Google Play and the closed test. Also, if your account is suspended and you delete it, we keep the reason and a code worked out from your Google id for 1 year, in case you come back. Read it at https://mazzo.vukio.dev/privacy.html

The table `latest_version` is not for writing by hand. `.github/workflows/announce.yml` fills it when the draft of a release is published, and phones that did not install Mazzo from Google Play then see that there is a new version.

## Notifications

A trigger, or the function that a player called, decides which phones to notify and calls the Edge Function `push`, which sends the notification through Firebase. See `adr/0005-push-through-firebase.md`.

To turn them on in a project, publish the migrations and the function, and then:

1. Set the function's two secrets, as `secrets.md` explains: `FIREBASE_SERVICE_ACCOUNT` and `PUSH_SECRET`.
2. Run this in the **SQL Editor** of the dashboard, with the same `PUSH_SECRET`. It keeps both values encrypted in Supabase Vault:

   ```sql
   select vault.create_secret('https://<project>.supabase.co/functions/v1/push', 'push_url');
   select vault.create_secret('<PUSH_SECRET>', 'push_secret');
   ```

   To change one later: `select vault.update_secret((select id from vault.secrets where name = 'push_secret'), '<new value>');`

Those about Reports also need to know who the maintainer is: see above.

Without those two values the database sends nothing, and everything else works. This also turns the notifications off: `delete from vault.secrets where name = 'push_url';`

If a notification does not arrive, `select created, status_code, content, error_msg from net._http_response order by id desc limit 20;` shows the answers of the last hours:

- `200` and a list with what Firebase answered for each phone. `404` there is a phone that no longer exists, already removed.
- `401`: `PUSH_SECRET` and `push_secret` are not the same.
- `500`: the reason is in the function's logs, in the dashboard.
- No row: the player has no phone in `public.phones`, or the two values are missing, or the same player sent them one of the same kind less than 10 minutes before. To see when: `select * from public.notified where receiver = '<id>';`
