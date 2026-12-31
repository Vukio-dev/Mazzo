<p align="center">
  <img src="brand/logo/src/mazzo-banner.svg" alt="Mazzo" width="420">
</p>

# Mazzo

An Android app to manage your TCG collection, build decks, and see what you own, what your friends have and what you still need to buy.

**[Download for Android](https://github.com/Vukio-dev/Mazzo/releases/latest/download/mazzo.apk)** · [Website](https://mazzo.vukio.dev) · [All versions](https://github.com/Vukio-dev/Mazzo/releases)

## What is this?

Everyone keeps their cards in boxes and binders, so nobody is sure what they own, let alone what the others own. Mazzo brings those collections together so that, before you buy a card, you know whom to ask for it.

It is a personal project in development, for anyone aged 16 or over. It covers the One Piece card game, with English printings only for now.

## Install

1. On a phone with Android 12 or later, download the [latest APK](https://github.com/Vukio-dev/Mazzo/releases/latest/download/mazzo.apk) (about 140 MB).
2. Open it. If Android asks, allow your browser to install apps.

To update, install a newer one over it without uninstalling first: your cards stay. There is no iPhone version.

**From 1.1.0 or earlier:** since 1.2.0 Mazzo is a new app, which installs beside the old one and starts empty. To take your cards with you:

1. In the old app, sign in from Profile and sync. Without an account, your collection and decks stay in the old app and are lost when you delete it.
2. Install the new one and sign in with the same account.
3. Check that everything is there, and then delete the old one.

## Features

- **Collection:** scan your cards with the camera, or search for them by name or number.
- **Friends:** share your friend link, and once the request is accepted you see each other's whole collection.
- **Communities:** join a private group by its code, such as your shop's, see which spare cards each member offers and propose trades for them. Only members who are also your friends see your whole collection.
- **Trades:** propose a trade and take turns changing it, or record the cards you handed each other. Both collections change once the other one accepts.
- **Decks:** see which cards you own, which ones your friends have or members of your communities offer, and which ones to buy, with a rough price and the boosters that can bring them. Mazzo warns you when a deck breaks the rules of its format.
- **Other apps:** move decks to and from OPTCGSim and oplaytcg.com, and take the shopping list to Cardmarket.
- **Notifications:** know when a friend sends you a request, when someone proposes or answers a trade, and when something happens with your communities.

Your collection and decks work without an account or a connection. Signing in with Google adds friends, trades, communities, notifications, a backup and your other devices.

Planned: more games, such as Magic and Pokémon, and putting your extra cards up for sale automatically.

## Build

Mazzo is made with Kotlin and Compose Multiplatform, and its server is Supabase. You need JDK 25, the Android SDK and a `.env` file with the [public values](docs/secrets.md#github-actions-variables). Then:

```sh
./gradlew :app:assembleDebug -Ppictures=false
```

Without `-Ppictures=false`, the build also downloads more than 1 GB of pictures of cards and products.

## Documentation

- [Glossary](GLOSSARY.md): what each term means.
- [Decisions](docs/adr): why Mazzo is built this way.
- [Server](docs/server.md), [release](docs/release.md), [secrets](docs/secrets.md), [prices](docs/prices.md), [Tournament Decks](docs/tournaments.md) and [backup](docs/backup.md).
- [Logo guidelines](brand/logo/GUIDELINES.md).

## License

Created under the MIT License. See [LICENSE](LICENSE) for more information. It covers the code, not the pictures of cards and products, texts or trademarks.

Mazzo is an unofficial fan-made project, not affiliated with or endorsed by Bandai. "One Piece Card Game" © Bandai Co., Ltd. "One Piece" © Eiichiro Oda / Shueisha, Toei Animation. Pictures of cards and products, texts and trademarks belong to their respective owners.

Created by [Darío Martínez Kostyuk](https://linktree.volkhost.es/) - 2026
