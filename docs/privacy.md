# Privacy

What Mazzo 1.1.0 stores about players, who sees it, for how long and why. The [privacy policy](https://mazzo.vukio.dev/privacy.html) and the Data safety answers in `play-store.md` are written from here, and this is also the internal record that article 30 of the GDPR asks for. When Mazzo starts or stops storing or showing something, update the three together.

The legal bases are our reading, not legal advice.

- **Responsible**: Darío Martínez Kostyuk, `mazzo@vukio.dev`.
- **Whose data**: players with an account, aged 16 or over. Mazzo does not check the age.
- **Who works on our behalf**: Supabase, for the accounts and the database, and Google, for the notifications.

## What is stored

"Nobody" means nobody besides the maintainer, who can read all of it on the server.

| Data | Who sees it, besides the maintainer | Kept until | Legal basis |
| --- | --- | --- | --- |
| Google name, email and picture address | Nobody | The account is deleted | Contract (the terms) |
| Display name and Avatar | Friends, members of shared Communities, whoever has the Friend code, whoever gets a request or Trade from the player, and whoever answers a request to join | The account is deleted | Contract |
| Friend code, Friends and requests to be Friends | The code, whoever the player gives it to. The rest, the two players | The account of either is deleted. The code, also until it is replaced; the friendship, until either ends it; the request, until it is answered or cancelled | Contract |
| Collection and Kept marks | Friends | The account is deleted | Contract |
| Spares that are not Kept | Members of shared Communities | The player leaves, is expelled or deletes the account | Contract |
| Decks | Nobody. For each Card that the player owns and uses in a Deck, Friends' phones get how many Copies they can give without leaving the Deck that uses the most short. With the Collection, that can say how many Copies that Deck uses, never which Deck or its name. The app shows only the warning | The Deck or the account is deleted | Contract |
| Community: name, members, roles and requests to join | Members. With the code, only its name and number of members | Its Owner leaves and only Suspended members, or nobody, would remain, or it is deleted. Each membership, until the player leaves | Contract |
| Trades, also proposed and Agreed | The two players | See [Trades](#trades). Deleting either account removes them for both | Contract |
| Version of the terms accepted, and when | Nobody | The account is deleted | Legitimate interest |
| Blocks | Nobody, and the blocked player is not told | They are undone, or either account is deleted | Legitimate interest |
| Reports, with their text and the reported name | Nobody | 1 year after the review, or the reported player deletes the account. If the reporter deletes theirs, it stays without saying who sent it | Legitimate interest |
| Suspension and its reason | The suspended player | It is lifted, or the account is deleted | Legitimate interest |
| Count of failed tries of a code | Nobody | The account is deleted, at the latest | Legitimate interest |
| Id of the phone for notifications | Google | The player deletes the account, signs out with a connection or turns notifications off. Google can take up to 180 days more. After signing out offline or uninstalling, it can stay for longer | Consent, withdrawn by turning them off |
| ML Kit's diagnostics | Google | Google decides | Legitimate interest |
| Backups of all of the above, except the ids of the phones and ML Kit's diagnostics | Nobody | 30 days | Legitimate interest |
| Server logs, with the IP address | Nobody | 1 day on Supabase's free plan | Legitimate interest |

The legitimate interests are to keep players safe and the terms respected (acceptance, blocks, Reports, suspensions and failed tries), to recover from a mistake (backups), to keep the server secure (logs), and to read cards with the camera (ML Kit). ML Kit is the weakest, because it cannot be turned off.

### Trades

- **Pending**, proposed or recorded: they never expire. They go for both when cancelled, when the friendship ends or one blocks the other, or when two players who are not Friends no longer share a Community. Only the last version is kept, with what changed from the one before and which of its Printings were Kept when it was written. Whoever has the turn can learn which ones lack Copies or are Kept since then, also from a player who is not a Friend.
- **Declined**: only the other player sees it, until they delete it.
- **Accepted**: they stay in both histories, also after the friendship ends.
- **Undone**: each player keeps it until they delete it from their own history.

## What the policy has to say

Besides the table:

- **Who Mazzo is for**: anyone aged 16 or over who installs it, no longer a small group of friends.
- **Decks**: "They do not see your decks" is no longer true. For each Card that the player owns and uses in a Deck, Friends' phones get how many Copies they can give without leaving the Deck that uses the most short. With the Collection, that can say how many Copies that Deck uses, never which Deck or its name. The app shows only a warning when asking for the Card would leave a Deck short.
- **Communities**: members, also those who join later, see the display name, the Avatar and the Spares that are not Kept. They never receive the Collection, the Kept marks, the Decks, the email or the Friend code, unless they are also Friends, who see the whole Collection as always. Leaving hides the Spares at once.
- **Blocked and reported players**: the Owner and the Admins of a Community still see in its list, with name and Avatar only, the members they blocked and those who blocked them. A reported player is never told.
- **Notifications**: Google receives what happened, the display name of the other player, the name of the Community and a random id of the Trade or the Community. It may process them outside the player's country.
- **Camera**: the images never leave the phone. ML Kit, from Google, sends diagnostics and cannot be turned off. The policy says so openly.
- **Without an account**: the Collection and the Decks stay on the phone. The app asks Mazzo's server for the Catalogue, Prices, Values, Tournament Decks, Notices and the latest version. The server sees the IP address and, for Prices, card numbers. Values are downloaded whole, so they say nothing about the Collection. None of it is linked to a player. Tournament Decks, Unreleased cards and Notices store nothing about anyone.
- **Suggestions**: the form belongs to Google and opens in the browser. It asks for no sign-in or email, and says not to write personal data. Answers are deleted after 1 year at most.
- **Where**: the database is in Ireland, and Supabase's data processing agreement includes the EU's standard contractual clauses.
- **How long**: unused accounts are never deleted automatically. Deleting the account, from Profile or by email, deletes what the table says, and the backups that already exist go after 30 days. A Community that the player owned passes to another member. Friends keep the cards of their own Collection.
- **Rights**: to access, correct, delete, restrict and take away the data, to object to what rests on a legitimate interest, and to withdraw the consent to notifications. They are used by writing to `mazzo@vukio.dev`. Anyone can also complain to the [AEPD](https://www.aepd.es), the Spanish authority.
- **What Mazzo does not do**: sell the data, or use it for ads or to train AI models. What it receives from Google follows Google's API Services User Data Policy, including its Limited Use requirements.

## Telling current players

- The policy is published on release day, before the migrations. The screen for accepting the terms links to it, with nothing extra to accept.
- The 1.1.0 changelog says that Friends now see Kept Printings and can learn that a Card is in a Deck.
- Later changes that matter use a Notice.

## To confirm before publishing the policy

- **The region of the database**: Ireland comes from its network address (`eu-west-1`). Confirm it in the Supabase dashboard.
- **GitHub**: the daily job that makes the backup runs on GitHub's machines, so the export, emails included, passes through one before it is stored in Supabase. Nothing stays there, but the policy should name GitHub, or the job should run elsewhere.
