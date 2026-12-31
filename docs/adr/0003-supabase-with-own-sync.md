# Use Supabase with our own offline sync

Mazzo works offline first and without an account, and its backend has to cost nothing for a small group of friends. It uses Supabase for accounts, friend visibility and Trades. Supabase has no offline sync, so Mazzo writes its own: a Room 3 database on the device, a queue of pending changes, and a download of whatever changed. Nearly all data is edited only by the player who owns it, which keeps that sync small.

## Considered Options

- **Supabase with PowerSync**: the queue and downloads come ready-made, but it adds a second service that stops after an idle week, costs $49 a month to avoid that, and needs a second set of visibility rules where a mistake could expose a Collection. It remains the fallback if our own sync proves unreliable.
- **Firebase**: offline sync is built in, but validating a Trade on the server needs the paid plan, the Kotlin Multiplatform SDK is community-made, and relational data fits less well.

## Consequences

- Mazzo owns retries, deletions and removing a former Friend's downloaded data.
- Collection quantities sync as differences ("+1"), each with a unique id, so a retry never counts twice and an old offline edit cannot erase a Trade. Decks sync whole: the last version to reach the server wins, and a deletion beats an edit. Only the date when a Deck was created stays on a phone that has it, because 1.1.0 sends Decks back without it. The marks of Kept Printings sync like that too, apart from the quantities.
- The free plan pauses after about a week of low activity and has no automatic backups. A daily query and a scheduled private export reduce both risks, and the app treats a paused backend as having no connection.
- A player is identified by Mazzo's own user id, never by a Google id or email, so that Sign in with Apple can be added for iPhone.
