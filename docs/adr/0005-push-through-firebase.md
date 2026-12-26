# Send push notifications through Firebase

Mazzo notifies a player about Friends, Trades and Communities even with the app closed, at no cost. Supabase cannot reach a closed app, so database triggers call one Supabase Edge Function, which sends the push through Firebase Cloud Messaging. Each push says what happened, the other player's display name and, if it is about a Community, its name. Google can read all of it.

## Considered Options

- **OneSignal and similar**: they need Firebase anyway, and add another company that receives the data.
- **UnifiedPush, such as ntfy**: it avoids Google, but each player would have to install and choose another app.
- **The app checks by itself**: it needs no other service, but Android allows it every 15 minutes at most, and much less in an app that is rarely opened.
- **A push that only wakes the app, which syncs and writes the text**: Google would not see the name, but the notification would be slower and say less whenever that sync fails.

## Consequences

- A push can be lost, and nothing retries it. It may only announce what the next sync brings anyway, and a failed one never blocks a Trade.
- Cards, emails, friend codes and player ids never go in a push. The random id of a Trade or a Community does, so that each one keeps a single notification with the latest news.
- The server keeps one row per phone, only while someone is signed in on it and Android allows the notifications. The backups leave these rows out, because they are useless after a restore.
- Signing out works without a connection, so the server may keep sending to that phone. Each sign-in creates a random value that every push carries, and the app discards those that do not match. This needs data messages, which the app's own code receives before anything is shown.
- The privacy policy has to name Firebase before the release that adds notifications.
