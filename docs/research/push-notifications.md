# Push notifications from Supabase to Android

Research for [issue #58](https://github.com/Vukio-dev/Mazzo/issues/58). Checked on 2026-12-24. Nothing was sent to a real phone: see [Not confirmed](#not-confirmed).

## Conclusion

**Database triggers on `trades` and `friend_requests` → `pg_net` → one Supabase Edge Function → Firebase Cloud Messaging (FCM) HTTP v1 → the phone.** All of it fits in the free plans, without a payment card on the Firebase side.

- The four events are three triggers on two tables. `sync_collection` and the friend functions do not have to change.
- Firebase only goes in `androidMain`. The iPhone version gets an empty `actual`, as Google sign-in already does.
- The Firebase values in the app are public by design, and the `google-services` Gradle plugin is avoidable. The **service account key is a real secret**, and lives only in Supabase's Edge Function secrets.
- FCM changed in 2026: registration tokens are deprecated in favour of Firebase Installation IDs (FIDs). New code should start with FIDs. Older tutorials, and Supabase's own FCM example, still use tokens.
- Delivery is best effort at two points: `pg_net` does not retry, and Android delivers nothing to an app that was force-stopped. A notification must therefore only announce what the next sync brings anyway.

## Confirmed

Each point was read in the linked source, or tried as described in [What was tried](#what-was-tried).

### Cost and limits

| Piece | Free allowance | Source |
|---|---|---|
| FCM | No cost, on the Spark plan, which needs no payment method | [Firebase pricing](https://firebase.google.com/pricing) |
| FCM rate | 600,000 messages a minute per project; 240 a minute and 5,000 an hour per Android device | [FCM quotas](https://firebase.google.com/docs/cloud-messaging/throttling-and-quotas) |
| FCM payload | 4,096 bytes | [Message types](https://firebase.google.com/docs/cloud-messaging/customize-messages/set-message-type) |
| Edge Functions | 500,000 calls a month, 100 functions | [Pricing](https://supabase.com/docs/guides/functions/pricing), [limits](https://supabase.com/docs/guides/functions/limits) |
| Each function | 2 s of CPU, 150 s of wall clock, 256 MB | [Limits](https://supabase.com/docs/guides/functions/limits) |
| `pg_net` | 200 requests a second | [pg_net](https://supabase.com/docs/guides/database/extensions/pg_net) |

One call per event, for a small group of friends, is far below all of these. The project still pauses [after a week of inactivity](https://supabase.com/pricing), which the daily query in `backup.yml` already addresses.

### Alternatives

| Option | Why not |
|---|---|
| OneSignal and similar | [Needs FCM configured anyway](https://documentation.onesignal.com/docs/en/android-sdk-setup), and adds another company that receives the data |
| UnifiedPush, such as ntfy | Each player [has to choose a distributor app](https://unifiedpush.org/users/distributors/) and have it on the phone |
| The app asks by itself with WorkManager | Needs no Google, but [never more often than every 15 minutes](https://developer.android.com/develop/background-work/background-tasks/persistent/getting-started/define-work), and [much less for an app that is rarely opened](https://developer.android.com/topic/performance/power/power-details). It is polling, not push. The only fallback worth keeping in mind |
| A connection kept open by the app | Android [strongly recommends FCM](https://developer.android.com/training/monitoring-device-state/doze-standby) instead, because Doze cuts the network |

### Where each event happens

`sync_collection` was last replaced in `20261226120000_hold_duplicate_trades.sql`. The lines are those of the files in `supabase/migrations`.

| Event | Exact place | Who is notified | What must stay silent, and does |
|---|---|---|---|
| A Friend records a Trade | `20261226120000_hold_duplicate_trades.sql`, lines 119-121: `insert into public.trades` | `new.friend` | A retry (line 85), a rejected Trade (86-91) and a held one (114-116) all `continue` before the insert |
| A Friend undoes a Trade | Same file, lines 142-147: `update public.trades set undone_by = me` | The one of `recorder` and `friend` who is not `undone_by` | A second undo (line 135) and a rejected one (137-140) |
| You receive a friend request | `20261224120000_friends.sql`, line 97, in `request_friend` | `new.receiver` | Asking again: `on conflict do nothing` inserts nothing |
| Someone accepts yours | Same file, lines 112-115, in `accept_request`, **and also line 97** in `request_friend` | `new.receiver` | Accepting twice, or a request that was cancelled |

Two details that are easy to miss:

- **`request_friend` is also an acceptance** when the other player had already asked. Two players are Friends when each has a row towards the other. So one trigger on `friend_requests` covers both events, always notifies `new.receiver`, and the kind depends on whether the opposite row exists.
- **The row of `trades` is inserted before its `trade_copies`** (lines 175-178). If the text says what was traded, read the Copies later, in the Edge Function, and not in the trigger. By then the transaction has committed.

Triggers that do this, which were tried:

```sql
create trigger ... after insert on public.friend_requests
    for each row when (auth.uid() is not null) ...
create trigger ... after insert on public.trades
    for each row when (auth.uid() is not null) ...
create trigger ... after update of undone_by on public.trades
    for each row when (auth.uid() is not null and old.undone_by is null and new.undone_by is not null) ...
```

**`auth.uid() is not null` matters.** The restore in `docs/backup.md` inserts every Trade and request again, and without that condition it would notify the whole history. A restore has no signed-in player, so the condition is false there. The Database Webhooks made in the dashboard fire on [every insert, update or delete](https://supabase.com/docs/guides/database/webhooks) of the table and do not tell these cases apart.

### From the database to the Edge Function

- Database Webhooks are [a wrapper around triggers that use `pg_net`](https://supabase.com/docs/guides/database/webhooks). Writing the trigger in a migration does the same, is versioned, and allows the conditions above.
- `pg_net` is asynchronous, and [requests start only after the transaction commits](https://supabase.com/docs/guides/database/extensions/pg_net). A slow or broken push never blocks a Trade, and a Trade that rolls back sends nothing.
- It cancels a request [after 2 seconds by default](https://supabase.com/docs/guides/database/extensions/pg_net). The function has to get a Google token and then call FCM, so set a longer `timeout_milliseconds`, or answer at once and send in [`EdgeRuntime.waitUntil`](https://supabase.com/docs/guides/functions/background-tasks).
- **It does not retry.** Its [README](https://github.com/supabase/pg_net#retrying-failed-requests) explains how to build that by hand. Its queue is an [unlogged table](https://supabase.com/docs/guides/database/extensions/pg_net), which a crash empties. Responses are kept 6 hours for debugging. Its API is still beta.
- Postgres cannot easily call FCM without the function: FCM wants an OAuth token [derived from a service account](https://firebase.google.com/docs/cloud-messaging/send/v1-api), which takes an RSA signature, and `pgcrypto` [has no support for signing](https://www.postgresql.org/docs/17/pgcrypto.html).

### Where the credentials live

| Value | Secret? | Where |
|---|---|---|
| Service account key (JSON) | **Yes**: whoever has it can send notifications to every player | [Edge Function secrets](https://supabase.com/docs/guides/functions/secrets), up to [48 KiB each](https://supabase.com/docs/guides/functions/limits) |
| What proves to the function that the database is calling | **Yes** | [Supabase Vault](https://supabase.com/docs/guides/database/vault), read by the trigger function, plus the function's own secrets |
| Address of the function | No | Vault too, so that the migration works in the local Supabase and in the hosted one |
| Supabase access token, only if CI deploys the function | **Yes** | A [GitHub Actions secret](https://supabase.com/docs/guides/functions/deploy). Deploying by hand avoids it |

- **Do not follow Supabase's FCM example for the key.** It [imports `service-account.json` from the functions folder](https://supabase.com/docs/guides/functions/examples/push-notifications), which in this public repo is one `git add` away from a leak. Use a secret.
- **Do not use the project's secret key for the call.** Supabase [suggests it](https://supabase.com/docs/guides/database/webhooks), but [any database role that can use `pg_net` can read the headers](https://supabase.com/kb/troubleshooting/database-roles-can-read-request-headers-queued-by-pg_net-ad6357) while a request waits, and that key bypasses every access rule. A random value that is only good for calling this function limits the damage. The function then uses `verify_jwt = false` and [`auth: 'none'`](https://supabase.com/docs/guides/functions/auth), and compares the value itself.
- Give the service account only the [Firebase Cloud Messaging API Admin](https://firebase.google.com/docs/projects/iam/roles-predefined-product) role, instead of using the default Firebase Admin SDK account.
- Google organizations created since May 2024 [block service account keys by default](https://docs.cloud.google.com/resource-manager/docs/manage-baseline-constraints). It should not affect a project without an organization.

### Can the Firebase values be public?

**Yes.** They will also be inside every APK.

- `google-services.json` has [unique but non-secret identifiers](https://firebase.google.com/docs/android/google-services-plugin-and-file).
- Firebase API keys are [public by design, and safe to include in code](https://firebase.google.com/docs/projects/api-keys), **as long as** the key is used only for Firebase and restricted to its APIs. Firebase applies that restriction to the keys it creates. It warns never to allow the Gemini API on such a key.
- FCM needs two APIs [allowed on the key](https://firebase.google.com/docs/projects/api-keys#faq-required-apis-for-restricted-firebase-api-key): Firebase Installations and FCM Registration.
- If the key is committed, GitHub [reports Google API keys to the public repo](https://docs.github.com/en/code-security/reference/secret-security/supported-secret-scanning-patterns). It would be a false alarm, and the way Mazzo already handles `GOOGLE_WEB_CLIENT_ID`, a GitHub Actions variable plus `.env`, avoids it.

### Is the `google-services` plugin avoidable?

**Yes, and Firebase documents how.** The plugin only turns the JSON into Android string resources and checks versions. [They can be defined by hand](https://firebase.google.com/docs/android/google-services-plugin-and-file), and three are required: `google_app_id`, `project_id` and `google_api_key`. FCM's sender id is optional, because the SDK [takes it from the app id](https://github.com/firebase/firebase-android-sdk/blob/main/firebase-messaging/src/main/java/com/google/firebase/messaging/Metadata.java).

For Mazzo that is three more public variables, written as resources by `app/build.gradle.kts`. As resources, Firebase starts by itself even when a push wakes the app. The alternative is [`FirebaseOptions`](https://firebase.google.com/docs/reference/android/com/google/firebase/FirebaseOptions) in `MazzoApplication`.

Firebase can be [added to the Google Cloud project that already exists](https://firebase.google.com/docs/android/setup), the one with the sign-in clients.

### Tokens, now installation ids

FCM is [moving from registration tokens to FIDs](https://firebase.google.com/docs/cloud-messaging/migrate/tokens-to-fids). `getToken`, `deleteToken`, `onNewToken` and the `token` field are deprecated. Both work for now, and no removal date was found.

| Moment | What happens | What Mazzo does |
|---|---|---|
| Registering | With `firebase_messaging_installation_id_enabled` in the manifest, [`onRegistered(fid)`](https://firebase.google.com/docs/cloud-messaging/android/get-started) gives the id. `register()` does not return it | Stores FID, player and time |
| Renewal | `onRegistered` is called [again at start-up and whenever the FID changes](https://firebase.google.com/docs/cloud-messaging/manage-tokens) | Uploads it each time, even if it is the same: Firebase [asks not to skip it](https://firebase.google.com/docs/cloud-messaging/migrate/tokens-to-fids) |
| Reinstalling, clearing data, new phone | [A new FID](https://firebase.google.com/docs/cloud-messaging/android/get-started) | The old row dies by the next line |
| No longer valid | FCM answers [`UNREGISTERED` (404)](https://firebase.google.com/docs/cloud-messaging/manage-tokens). It also expires after 270 days without connecting | The Edge Function deletes the row |
| Several devices | One FID per installation | One row per device, and a push to each |
| Another account on the same phone | The FID stays the same | The FID is the primary key, so the row moves to the new player |
| Sign-out | [`unregister()`](https://firebase.google.com/docs/cloud-messaging/migrate/tokens-to-fids) stops messages, but auto-init registers again at the next start | Deletes the row, unregisters and turns auto-init off |
| Deleting the account | | `on delete cascade`, as in the other tables |

**Sign-out without a connection is the hard case.** `Sync.signOut` only clears the phone: the server is not told. The row has to be deleted before the session is cleared, and if there is no connection it stays, so the phone would keep getting pushes for an account that left it. The app can only drop those itself if its own code runs before showing anything, which decides the [type of message](#delivery-with-the-app-closed).

A `devices` table in `public` would enter the daily export. The ids are useless after a restore into another project, so exclude it in `backup.yml`, as the prices are.

### What to add to the app

| Where | What |
|---|---|
| `gradle/libs.versions.toml`, `androidMain` | `com.google.firebase:firebase-messaging`. The latest is [26.0.3](https://firebase.google.com/support/release-notes/android), of 9 December 2026, with minSdk 24. The separate `-ktx` library is [no longer supported](https://firebase.google.com/support/release-notes/android) |
| `androidMain` | A `FirebaseMessagingService` that uploads the FID and shows the notification, and the notification channel |
| `AndroidManifest.xml` | [The service, the FID flag and `firebase_messaging_auto_init_enabled` = `false`](https://firebase.google.com/docs/cloud-messaging/android/get-started), plus an icon |
| `commonMain` | Two calls in `Server`, to store and to forget a device, and an `expect` to ask for the permission |
| `iosMain` | An `actual` that returns null, like `rememberGoogleSignIn` |
| `supabase` | A migration with the table, its two functions and the triggers, plus the Edge Function |
| CI | The local Supabase needs `edge_runtime` only if the function itself is tested. The triggers can be tested without it |

- No Kotlin Multiplatform library for Firebase is needed: no shared code calls Firebase. `iosMain` never sees the dependency, so the iPhone build does not change.
- Google Play services is already a requirement of the sign-in. FCM needs [Android 7 and the Play Store app installed, but not publishing there](https://firebase.google.com/docs/cloud-messaging/android/get-started), so an APK from GitHub Releases is fine.
- Google Analytics is [recommended, not required](https://firebase.google.com/docs/cloud-messaging/android/get-started). Leave it out.

### The permission

- On Android 13 and later, notifications of a new install are [off until the player grants `POST_NOTIFICATIONS`](https://developer.android.com/develop/ui/views/notifications/notification-permission). As Mazzo targets 37, the app chooses when to ask. The SDK [already declares it](https://firebase.google.com/docs/cloud-messaging/android/get-started) in the manifest.
- Android 12 and 12L, which Mazzo supports, have [no such permission](https://firebase.google.com/docs/cloud-messaging/android/get-started). Notifications work unless they are turned off.
- Android recommends [asking after an action of the user that explains why](https://developer.android.com/develop/ui/views/notifications/notification-permission), not at start-up. In Mazzo, that could be sending or accepting the first friend request.
- If it is denied, Firebase recommends [not sending high priority messages](https://firebase.google.com/docs/cloud-messaging/android/message-priority) to that phone. The simplest is not to register it.

### Delivery with the app closed

| Situation | What happens |
|---|---|
| App closed or swiped away, screen on | [Delivered at once](https://firebase.google.com/docs/cloud-messaging/android/message-priority) |
| Phone asleep (Doze) | [High priority wakes it; normal priority waits](https://firebase.google.com/docs/cloud-messaging/android/message-priority) |
| App rarely used | Since Android 13, [it no longer limits high priority messages](https://developer.android.com/topic/performance/power/power-details) |
| **Force-stopped in Settings** | [Dropped](https://firebase.blog/posts/2024/07/understand-fcm-delivery-rates/), until the player opens the app |
| No connection | Kept [up to 4 weeks by default](https://firebase.google.com/docs/cloud-messaging/customize-messages/setting-message-lifespan), or for the `ttl` |
| Phone not connected for over a month | [Accepted and discarded](https://firebase.google.com/docs/cloud-messaging/customize-messages/setting-message-lifespan) |
| High priority without showing a notification | FCM [lowers the priority of the next ones](https://firebase.google.com/docs/cloud-messaging/android/message-priority), looking at the last 7 days |

There are three kinds of message to choose from:

| Kind | For | Against |
|---|---|---|
| **Data message, high priority** (recommended) | [The app's code always runs](https://firebase.google.com/docs/cloud-messaging/android/receive-messages), so it can check who is signed in, use the app's language and stay quiet in front | [A few seconds](https://firebase.google.com/docs/cloud-messaging/android/message-priority) to show it, without calling the server first |
| Notification message | Android shows it without starting the app. It can be [translated on the phone](https://firebase.google.com/docs/reference/fcm/rest/v1/projects.messages) with `title_loc_key` | With the app closed no code runs, so the sign-out case above cannot be filtered. [Always collapsible](https://firebase.google.com/docs/cloud-messaging/customize-messages/collapsible-message-types) |
| `AndroidConfigV2` | The future replacement of both | [Preview](https://firebase.google.com/docs/cloud-messaging/send/v2-api): its SDK is a zip to download, not on Maven |

Google's documents disagree on the last one: Firebase calls `AndroidConfigV2` a preview, while Android's [Doze page](https://developer.android.com/training/monitoring-device-state/doze-standby) already calls the previous one deprecated. V2 messages [also reach apps with the older SDK](https://firebase.google.com/docs/cloud-messaging/send/v2-api), so changing later is mostly work in the Edge Function.

### What reaches Google

| Data | When |
|---|---|
| Firebase Installation ID, which [does not identify a user or a physical device](https://firebase.google.com/docs/android/play-data-disclosure) | On registering |
| [Phone model, Android version, installer app and SDK versions](https://firebase.google.com/docs/android/play-data-disclosure), not linked to an identifier according to Google | On registering |
| [App version](https://firebase.google.com/docs/android/play-data-disclosure) | Only with topics, which Mazzo does not need |
| [IP addresses and other service data](https://firebase.google.com/support/privacy) | In any connection |
| **Whatever the message says** | On each push |

- Messages are encrypted on the way and [at rest](https://firebase.google.com/support/privacy), but [not end to end](https://firebase.google.com/docs/cloud-messaging/encryption): Google can read them. Firebase [may process data anywhere it has facilities](https://firebase.google.com/support/privacy), unless a service offers a choice of location.
- **The only personal data Mazzo has to decide about is the Friend's name in the text.** Never send emails, player ids or friend codes.
- Google keeps the FID [until it is asked to delete it](https://firebase.google.com/support/privacy), and then up to 180 days. Deleting it takes a [call to Firebase Installations](https://firebase.google.com/docs/projects/manage-installations); `unregister()` is not enough.
- With auto-init off, FCM [does not register or upload the id](https://firebase.google.com/docs/cloud-messaging/android/get-started). So who has no account, or does not want notifications, need not be registered.
- **Mazzo's [privacy policy](https://mazzo.vukio.dev/privacy.html) has to change first.** It says that account data is processed by Supabase and not shared with anyone else.

## What was tried

On a separate, temporary container with the same Postgres image as the local Supabase (17.12, `pg_net` 0.20.4), with all the migrations of this repo and the triggers above:

| Action | Notifications |
|---|---|
| Asking for friendship twice | 1, to the receiver |
| Accepting it twice | 1, to who had asked |
| Asking back instead of accepting | 1, as accepted, to who had asked first |
| Sending the same Trade twice | 1, to the Friend |
| The Friend records the same Trade, which is held | 0 |
| Undoing it twice | 1, to the other one |
| A Trade in a transaction that rolls back | 0, and `pg_net` made no request |
| Deleting and inserting everything again, as a restore does | 0 |
| Asking, cancelling and asking again | **2**: nothing limits it |

In that container `authenticated` could read the queue of `pg_net` and call `net.http_post`. The Data API of the local Supabase only exposes `public`, so an app cannot reach them through it.

## Not confirmed

- **No push was sent.** There is no Firebase project yet. Real delay, and delivery on phones whose maker closes apps aggressively, need a test with the players' phones.
- **The app was not built with Firebase.** Its version is not tested with AGP 9.5.3, Kotlin 2.5.0 or R8, nor how much it adds to the APK.
- **Calling FCM from an Edge Function with the `fid` field.** Google documents the field and Supabase the function, but its example uses the older `token`.
- **How long the function takes** from cold, against the 2 seconds of `pg_net`.
- **The hosted project**: that `pg_net` and Vault can be enabled there as they were locally, and which schemas its API exposes.
- **Whether Android's backup carries the FID to another phone.** Firebase says that a restored app gets a new one, and Android [recommends excluding such files](https://developer.android.com/identity/data/autobackup). Mazzo's rules exclude only shared preferences.
- **Force stop**: the sources are a Firebase blog post and the [Flutter guide](https://firebase.google.com/docs/cloud-messaging/flutter/receive-messages). The native Android guide does not mention it.
- **Whether adding an Android app in Firebase conflicts** with the Android sign-in clients that already exist for the same package and fingerprints.

## Decisions and questions it raises

1. **Does the text include the Friend's name?** With it, Google receives the display name. Without it, the notification can only say "A Friend recorded a Trade with you". Reading the name from the phone works for Friends already synced, but not for a new request.
2. **When does the app ask for the permission**, and is there a switch in the Profile to turn notifications off?
3. **What does a phone that signed out offline do?** The recommendation is to drop the push there, which requires data messages.
4. **Should repeated requests be limited?** Someone with your code can ask, cancel and ask again, with a push each time. Replacing the code stops it.
5. **Should several Trades that arrive in one sync be one notification or many?** A day recorded offline sends one per Trade.
6. **Who deploys the Edge Function?** By hand, as the migrations are, or from CI with a new secret.
7. **Is it acceptable to lose a push now and then?** If not, a table of pending notifications with retries is needed. The recommendation is to accept it, because the sync brings the same news.
