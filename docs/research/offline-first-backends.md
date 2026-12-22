# Managed backends for an offline-first app

Research for [issue #5](https://github.com/Vukio-dev/Mazzo/issues/5). Sources read on 2026-12-22; prices in USD. Statements marked **Inference** are reasoning from the sources. Statements marked **Unverified** could not be confirmed. Nothing was signed up for or run.

## Conclusion

**Supabase fits accounts, friend-scoped visibility and atomic Trades. It does not provide offline sync.** That part needs PowerSync or custom code.

- **Recommendation: Supabase + PowerSync**, with each Trade applied by one Postgres function. PowerSync has SDKs for all three candidate stacks, so this choice does not force the stack decision.
- **Cost: $0 to start, with a catch.** Both free tiers stop after about a week without activity. Removing that costs $25/month (Supabase) plus $49/month (PowerSync).
- **Cheaper variant: Supabase + own sync.** Local SQLite, a queue of pending changes and a pull of changed rows. It drops the second service, but Mazzo then owns retries, deletions and conflicts.
- **Best counter-argument: Firebase.** Firestore is the only option here with offline reads and writes built in, and no inactivity pause was found in its pricing or quota pages. It loses on Trade validation (server functions need the paid plan) and on relational queries over cards, Printings and Decks. If zero maintenance matters more than the data model, it is the one to pick.
- **Google-only sign-in works natively on Android and iOS** with Supabase and Firebase in all three stacks. **It does not meet Apple's guideline 4.8 on its own**: an App Store version needs a second, privacy-preserving login such as Sign in with Apple.

## Comparison

| | Supabase | Firebase (Firestore) | Appwrite Cloud | PocketBase |
| --- | --- | --- | --- | --- |
| Offline sync | Not built in; PowerSync, other libraries or own code | Built in on Android and Apple | Not built in; docs point to RxDB | None found; own code |
| Friend-scoped reads | Postgres row-level security (RLS), can join tables | Security rules, limited lookups | Not examined in depth | Not examined in depth |
| Trade across two Collections | One Postgres function, server-validated | Atomic batch, works offline; validation only in rules | Transactions, 100 operations on Free | Not examined in depth |
| Native Google sign-in | Yes, by ID token | Yes, by credential | Documented flow is browser OAuth | OAuth2; native flow not verified |
| Free tier | 500 MB database, 5 GB egress, 50,000 monthly users | 1 GiB, 50,000 reads and 20,000 writes/day, 10 GiB egress/month | 2 GB storage, 500,000 reads, 250,000 writes, 5 GB bandwidth | Software is free; you host it |
| Inactivity | Paused after 1 week | None found in the pages read | Paused after 1 week | Depends on the host |
| First paid step | $25/month | Pay as you go | $25/month (Pro) | PocketHost $9.99/month per instance |
| Kotlin Multiplatform | Official SDK | Community SDK | No multiplatform SDK found | Not verified |
| Flutter | Official SDK | Official SDK | SDK available | Dart SDK |
| React Native | Official JavaScript SDK | React Native Firebase (community) | SDK available | JavaScript SDK; React Native not verified |

Table sources: [Supabase pricing](https://supabase.com/pricing), [Supabase libraries](https://supabase.com/docs/guides/api/rest/client-libs), [Firebase pricing](https://firebase.google.com/pricing), [Firestore quotas](https://firebase.google.com/docs/firestore/quotas), [Firestore offline](https://firebase.google.com/docs/firestore/manage-data/enable-offline), [GitLive Firebase Kotlin SDK](https://github.com/GitLiveApp/firebase-kotlin-sdk), [React Native Firebase](https://rnfirebase.io/firestore/usage), [Appwrite pricing](https://appwrite.io/pricing.md), [Appwrite offline](https://appwrite.io/docs/products/databases/tablesdb/offline), [Appwrite transactions](https://appwrite.io/docs/products/databases/tablesdb/transactions), [Appwrite OAuth](https://appwrite.io/docs/products/auth/oauth2), [PocketBase docs](https://pocketbase.io/docs/), [PocketBase authentication](https://pocketbase.io/docs/authentication/), [PocketHost pricing](https://pockethost.io/pricing).

## Supabase

### Free tier and pausing

- Two free projects, each with 500 MB of database. The organization gets 5 GB of egress, 1 GB of file storage, 50,000 monthly active users and 500,000 Edge Function calls. [Billing](https://supabase.com/docs/guides/platform/billing-on-supabase)
- A free project is paused after low database activity over 7 days. Supabase says a few user requests to the database per day is typically enough to avoid it, and emails a warning about a week before. [Project pausing](https://supabase.com/docs/guides/platform/free-project-pausing)
- A paused project can be resumed by hand from the dashboard, with its data, for up to 1 year. [Project pausing](https://supabase.com/docs/guides/platform/free-project-pausing)
- Free projects have no automatic backups; Supabase recommends regular exports with `supabase db dump`. [Backups](https://supabase.com/docs/guides/platform/backups)
- Pro starts at $25/month and is never paused for inactivity. [Pricing](https://supabase.com/pricing)
- The region is fixed at creation; Frankfurt, Ireland, Paris and Stockholm are available. [Regions](https://supabase.com/docs/guides/platform/regions)

**Inference:** the size limits are ample for a few friends if card images stay out of Supabase. Pausing is the real risk. Offline use generates no server traffic, so a quiet week can pause the project. The local app keeps working, but sync and new sign-ins stop until someone resumes it. A small scheduled daily query should help, but Supabase does not promise any threshold.

### Friend visibility

RLS policies filter every row by the signed-in user, and a policy may check another table through a `security definer` function. That is the documented way to avoid recursive policies on membership tables. Such functions must pin `search_path` and must not live in an exposed schema. Views bypass RLS by default. [Row-level security](https://supabase.com/docs/guides/database/postgres/row-level-security)

**Inference:** "I can read my own Collection and those of accepted friends" is a direct fit: one `friendships` table and one policy per shared table.

### Trades

**Inference, from the mechanisms below:** a Trade should be one call to a Postgres function that:

1. Takes a Trade ID generated on the device, so a retry has no second effect.
2. Checks that the caller is one of the two players and that they are friends.
3. Checks that each side still owns enough Copies.
4. Updates both Collections and stores the Trade.

Supabase's API runs each request, including a function call, in one transaction, so any failure undoes all of it. [PostgREST: transactions](https://docs.postgrest.org/en/stable/references/transactions.html) Separate client writes would not be safe: the Supabase client has no transaction support and each request commits on its own. PowerSync's documentation recommends a Postgres function called with `rpc()`, or an Edge Function. [PowerSync: Supabase writes](https://docs.powersync.com/handling-writes/write-path/supabase-postgrest)

The function needs elevated rights to change the friend's rows, so its own checks are the security boundary. By default any role, including unauthenticated callers, may execute a new function; that must be revoked. Supabase also warns against elevated functions in an API-exposed schema, so the app should call a thin ordinary function that delegates to a private one. [Database functions](https://supabase.com/docs/guides/database/functions)

## Offline sync on Supabase

**Sync is not built in.** In the long-running [offline discussion](https://github.com/supabase/supabase/discussions/357#discussioncomment-235364), a Supabase team member directs people to third-party tools (Legend-State, WatermelonDB, RxDB, PowerSync, ElectricSQL). A [feature request for an offline layer](https://github.com/orgs/supabase/discussions/40664) is still open for discussion. No official commitment to ship one was found.

| Option | Kotlin Multiplatform | Flutter | React Native | Writes made offline |
| --- | --- | --- | --- | --- |
| PowerSync | Yes | Yes | Yes | Yes, persistent queue |
| ElectricSQL | No official client | No official client | TypeScript client | No: read path only |
| Legend-State | No | No | Yes | Yes, pending changes persisted |
| Brick | No | Yes | No | Yes |
| Own sync | Yes | Yes | Yes | Whatever we build |

Sources: PowerSync [Kotlin](https://docs.powersync.com/client-sdks/reference/kotlin), [Flutter](https://docs.powersync.com/client-sdks/reference/flutter) and [React Native](https://docs.powersync.com/client-sdks/reference/react-native-and-expo) SDKs; [Electric writes](https://electric.ax/docs/sync/guides/writes) and [documentation index](https://electric.ax/llms.txt); [Legend-State Supabase plugin](https://legendapp.com/open-source/state/v3/sync/supabase/); [Brick](https://github.com/GetDutchie/brick).

### PowerSync

- The app reads and writes a local SQLite database. Changes go into an upload queue that retries until the backend accepts them. [Client architecture](https://docs.powersync.com/architecture/client-architecture)
- Free: 2 GB synced per month, 500 MB hosted, 50 concurrent clients. **Free projects are deactivated after 1 week of inactivity.** Pro starts at $49/month. [Pricing](https://www.powersync.com/pricing)
- **Unverified:** what counts as inactivity for PowerSync, and whether its connection to Postgres keeps a Supabase project awake.
- It accepts Supabase sessions directly. [Supabase Auth](https://docs.powersync.com/configuration/auth/supabase-auth)
- **Visibility rules are written twice.** RLS covers uploads; downloads are governed by PowerSync's own Sync Streams. A mistake in the second one could expose Collections even with correct RLS. [RLS and Sync Streams](https://docs.powersync.com/integrations/supabase/rls-and-sync-streams)
- The example Supabase uploader **drops** writes the server rejects and only logs the error. The app must show a rejected Trade to the player. [Supabase writes](https://docs.powersync.com/handling-writes/write-path/supabase-postgrest)
- The simplest backend gives last-write-wins per field. [Conflicts](https://docs.powersync.com/handling-writes/handling-update-conflicts)
- An abandoned instance leaves a replication slot that can fill a small Supabase disk; drop it if PowerSync is removed. [Supabase guide](https://docs.powersync.com/integrations/supabase/guide)
- It can be self-hosted with Docker, which removes the PowerSync fee but adds a server to run. [Self-hosting](https://docs.powersync.com/intro/self-hosting)

### Own sync

**Inference:** this is feasible because most data has one writer: each player edits their own Collection and Decks, and friends only read it. The minimum is a local table of pending operations, idempotent server functions, an `updated_at` column with a pull cursor, and soft deletes. The difficult parts are deletions, revoked friendships and partial failures.

### Conflicts to design for, whichever option is chosen

**Inference:** if the app syncs a quantity as an absolute value ("I own 3"), an old offline edit can overwrite the effect of a Trade recorded meanwhile. Quantity changes should be sent as differences ("+1", "-1").

**Inference:** a Trade recorded offline can only be provisional. The other player's Copies may have changed, so the server decides when the device reconnects.

## Google sign-in

### Support by backend and stack

Supabase and Firebase work the same way: Google's native SDK returns a token and the backend exchanges it for its own session. No browser is needed.

| Stack | Supabase | Firebase |
| --- | --- | --- |
| Kotlin Multiplatform | [Compose Auth](https://github.com/supabase-community/supabase-kt-plugins/tree/main/ComposeAuth): native Google on Android, and on iOS since 3.3.0 | [KMPAuth](https://github.com/mirzemehdi/KMPAuth) (community): native on both; also supports Supabase |
| Flutter | [`google_sign_in`](https://pub.dev/packages/google_sign_in) + [`signInWithIdToken`](https://supabase.com/docs/guides/auth/social-login/auth-google) | `google_sign_in` + [Firebase credential](https://firebase.google.com/docs/auth/flutter/federated-auth) |
| React Native | [Google sign-in library](https://react-native-google-signin.github.io/docs/install) + [`signInWithIdToken`](https://supabase.com/docs/guides/auth/social-login/auth-google) | Same kind of library + [Firebase credential](https://rnfirebase.io/auth/social-auth) |

- **React Native has a cost trap.** The free version of the usual library uses Google's deprecated Android SDK, and the version on the current Credential Manager is paid. [Installation](https://react-native-google-signin.github.io/docs/install) React Native Firebase lists a free MIT alternative, `react-native-nitro-google-signin`. [Social auth](https://rnfirebase.io/auth/social-auth)
- `supabase-kt` became the official Kotlin SDK in December 2026 with version 4.0.0 and new package coordinates. [README](https://github.com/supabase/supabase-kt) **Unverified:** whether the Compose Auth plugin, now in a separate community repository, already works with 4.x. Its README still shows the old coordinates.
- Google needs a separate OAuth client ID for Android, iOS and web. Supabase's instructions for Flutter and native iOS turn on "Skip nonce check", which gives up a replay protection. [Supabase: Google](https://supabase.com/docs/guides/auth/social-login/auth-google)
- Basic sign-in (name, email, profile) is exempt from Google's test-user list, warning screen and 7-day expiry, even with the Google project in "Testing". [Google: app audience](https://support.google.com/cloud/answer/15549945)
- Google-only sign-in also avoids Supabase's built-in email service, which sends only 2 messages per hour and only to project members. [SMTP](https://supabase.com/docs/guides/auth/auth-smtp)
- Appwrite's documented Google flow opens a browser. No native token exchange was found. [OAuth 2](https://appwrite.io/docs/products/auth/oauth2)

### Session while offline

**The first sign-in needs a connection.** After that the session is stored on the device.

- **Supabase:** access tokens last from 5 minutes to 1 hour. Refresh tokens do not expire by default but are single-use. [Sessions](https://supabase.com/docs/guides/auth/sessions) A long time offline therefore leaves an expired access token and a usable refresh token. The clients handle this differently, according to their source code:
  - **Kotlin:** keeps the session and retries, but the status becomes `RefreshFailure` once the token expires. It clears the session if the server rejects the refresh. [`AuthImpl.kt`](https://github.com/supabase/supabase-kt/blob/master/Auth/src/commonMain/kotlin/io/supabase/auth/AuthImpl.kt)
  - **Flutter:** `currentSession` returns the stored session even when the access token has expired. [`auth_client.dart`](https://github.com/supabase/supabase-flutter/blob/main/packages/supabase_auth/lib/src/auth_client.dart)
  - **React Native:** with an expired token and no network, `getSession()` returns an error, but the stored session is not deleted. [`GoTrueClient.ts`](https://github.com/supabase/supabase-js/blob/master/packages/core/auth-js/src/GoTrueClient.ts)
- **Firebase:** the signed-in user persists across restarts. [Users](https://firebase.google.com/docs/auth/users) ID tokens last an hour, and the refresh token expires only on events such as deletion, disabling or a major account change. [Sessions](https://firebase.google.com/docs/auth/admin/manage-sessions)

**Inference:** the app must not treat "no valid token" as "signed out". It should keep the player ID locally, open the local data regardless, and use the session only to sync.

### Apple's requirements for the iPhone version

These apply when the app goes through App Review, not to the Android release. [App Review Guidelines](https://developer.apple.com/app-store/review/guidelines/)

- **4.8 Login Services.** An app that uses Google Sign-In for the primary account must also offer an equivalent login service that:
  1. limits data collection to name and email;
  2. lets users keep their email address private;
  3. does not collect interactions with the app for advertising without consent.
- **None of the listed exceptions fits Mazzo.** They cover apps that use only the company's own accounts, alternative marketplaces, education or business apps with existing accounts, government identification, and clients of one specific third-party service.
- The guideline does not name a product. **Inference:** Sign in with Apple is the natural choice, and both [Supabase](https://supabase.com/docs/guides/auth/social-sign-in/auth-apple) and [Firebase](https://firebase.google.com/docs/auth/ios/apple) support it. Whether a plain email login would pass is **unverified**.
- **5.1.1(v)** adds three points: allow use without login where there are no significant account-based features; offer account deletion inside the app; and, when the core function is not tied to a social network, provide access without a login or by another mechanism. **Inference:** a local Collection usable without an account would be the safest design for review, and it fits offline-first.
- Google Play also requires a way to delete the account from within the app. [Google Play](https://support.google.com/googleplay/android-developer/answer/13327111)

**Inference:** Google-only is fine for v1 on Android. To keep the iPhone door open, use the backend's own user ID as the player's identity, never the Google ID or email. Someone who later uses Apple with a hidden email would otherwise become a second player.

## Firebase

- Offline persistence is on by default on Android and Apple. Changes sync on reconnection, and the last write wins on the same document. [Offline data](https://firebase.google.com/docs/firestore/manage-data/enable-offline)
- Batched writes are atomic and work offline. Transactions, which can read before writing, fail offline. [Transactions](https://firebase.google.com/docs/firestore/manage-data/transactions)
- **Trades are the weak point.** Cloud Functions are not available on the free plan. [Pricing](https://firebase.google.com/pricing) Without them, one player's device must write to the other's Collection and security rules must validate it. Rules allow 10 document lookups per single request and 20 per batch. [Rules](https://firebase.google.com/docs/firestore/security/rules-conditions) **Inference:** a Trade with many cards could reach that limit.
- Rules are not filters: a query that could return a forbidden document fails completely. [Queries and rules](https://firebase.google.com/docs/firestore/security/rules-query)
- Kotlin Multiplatform depends on the community GitLive SDK, which wraps the official ones. [GitLive](https://github.com/GitLiveApp/firebase-kotlin-sdk)
- Firebase Authentication processes data only in the United States, which matters for the privacy notice of a published app. [Privacy](https://firebase.google.com/support/privacy)

## Other alternatives

- **Appwrite Cloud:** transactions are good, but it has the same one-week pause and no sync engine of its own. No clear advantage over Supabase here. [Pricing](https://appwrite.io/pricing.md), [offline](https://appwrite.io/docs/products/databases/tablesdb/offline)
- **PocketBase:** simple and cheap, but someone must host it. Its own docs advise against production-critical use before 1.0 unless you accept manual migrations. [Docs](https://pocketbase.io/docs/) Its GitHub repository is archived because the project [moved to its own server](https://github.com/pocketbase/pocketbase).

## What to check before committing

1. Whether a scheduled query keeps both free services active, over at least two weeks.
2. A Trade recorded offline and rejected on reconnection: does the player see it, and are both Collections right?
3. Google sign-in, then more than an hour offline and an app restart, on the chosen stack.
4. That a player who is not a friend receives nothing, tested through PowerSync as well as through the Supabase API.
