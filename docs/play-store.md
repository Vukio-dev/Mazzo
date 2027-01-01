# Google Play listing

What to paste in Play Console, and why the Data safety form says what it says. When the app starts or stops collecting something, update this, the form, `privacy.md` and the privacy policy together.

## Store listing

- **Category**: Tools. **Email**: `mazzo@vukio.dev`, only as the public one. The sign-in and the private contact of Play Console do not change. **Website**: https://mazzo.vukio.dev
- **Privacy policy**: https://mazzo.vukio.dev/privacy.html
- **Countries**: only the EU at first. Before adding another one, check its rules on minors.
- **Graphics**: icon of 512 × 512, feature graphic of 1024 × 500, and 2 to 8 phone screenshots. Prefer screens with little or no card art, because the pictures belong to others.

### English (default)

**Name**

```text
Mazzo: TCG Collection & Decks
```

**Short description**

```text
Track your cards, build decks and see which ones your friends already have.
```

**Full description**

```text
Know what you own, what your friends own and what you still need to buy.

Mazzo is a free, unofficial app for people who collect and play the One Piece card game. It covers the English cards.

YOUR COLLECTION
• Scan cards with the camera, or search by name or number.
• Keep each version of a card apart, and see how many copies you have.
• See roughly what your collection is worth.
• Mark the cards you want to keep, so that nobody asks you for them.

YOUR DECKS
• See which cards you own, which ones your friends have and which ones are missing, with a rough price.
• Note the cards you have bought and are waiting for, so that you do not buy them twice.
• Discover decks that you can almost build with your cards and your friends'.
• Find out which boosters and starter decks can bring the cards you lack.
• Get a warning when a deck breaks the rules of its format.
• Move decks to and from OPTCGSim and oplaytcg.com, and take your shopping list to Cardmarket.

WITH YOUR FRIENDS
• Share a link to add each other and see both collections.
• Propose a trade, change it in turns until it suits you both, and accept it once you have handed over the cards. Both collections change by themselves.
• Record the trades you have already made.
• Get a notification when a friend sends you a request or a trade, or when something happens with your communities.

IN COMMUNITIES
• Create a private group for your shop or your club, and choose who gets in.
• See the spare cards that the other members offer, also from your decks, and propose a trade to them.
• Members see only your name, your avatar and the spare cards you have not marked to keep, never your whole collection unless you are friends.
• Report or block anyone who bothers you.

WITH OR WITHOUT AN ACCOUNT
Your collection and decks work without an account and without a connection. Signing in with Google adds friends, trades, communities, notifications, a backup and your other devices. You can delete your account in the app at any time.

No ads and no purchases.

Mazzo is an unofficial fan-made project, not affiliated with or endorsed by Bandai. "One Piece Card Game" © Bandai Co., Ltd. "One Piece" © Eiichiro Oda / Shueisha, Toei Animation. Pictures of cards and products, texts and trademarks belong to their respective owners.
```

### Spanish

**Name**

```text
Mazzo: colección TCG y mazos
```

**Short description**

```text
Organiza tus cartas, crea mazos y mira cuáles tienen ya tus amigos.
```

**Full description**

```text
Descubre qué tienes, qué tienen tus amigos y qué te falta por comprar.

Mazzo es una app gratuita y no oficial para quienes coleccionan y juegan al juego de cartas de One Piece. Incluye las cartas en inglés.

TU COLECCIÓN
• Escanea cartas con la cámara o búscalas por nombre o número.
• Guarda por separado cada versión de una carta y mira cuántas copias tienes.
• Mira cuánto vale tu colección, más o menos.
• Marca las cartas que no quieres dar, para que nadie te las pida.

TUS MAZOS
• Mira qué cartas tienes, cuáles tienen tus amigos y cuáles te faltan, con un precio orientativo.
• Apunta las cartas que has comprado y aún no te han llegado, para no comprarlas dos veces.
• Descubre mazos que casi puedes montar con tus cartas y las de tus amigos.
• Averigua en qué sobres y mazos de inicio pueden salir las cartas que te faltan.
• Recibe un aviso si un mazo incumple las reglas de su formato.
• Lleva mazos a OPTCGSim y oplaytcg.com o tráelos de allí, y lleva tu lista de la compra a Cardmarket.

CON TUS AMIGOS
• Comparte un enlace para añadiros y ver la colección del otro.
• Propón un intercambio, cambiadlo por turnos hasta que os convenga a los dos y aceptadlo cuando os hayáis dado las cartas. Las dos colecciones cambian solas.
• Registra los intercambios que ya habéis hecho.
• Recibe una notificación cuando un amigo te envíe una solicitud o un intercambio, o cuando pase algo en tus comunidades.

EN COMUNIDADES
• Crea un grupo privado para tu tienda o tu club y decide quién entra.
• Mira las cartas de sobra que ofrecen los demás miembros, también desde tus mazos, y proponles un intercambio.
• Los miembros solo ven tu nombre, tu avatar y tus cartas de sobra, menos las que hayas marcado para no darlas, nunca toda tu colección si no sois amigos.
• Denuncia o bloquea a quien te moleste.

CON CUENTA O SIN ELLA
Tu colección y tus mazos funcionan sin cuenta y sin conexión. Si inicias sesión con Google, tendrás además amigos, intercambios, comunidades, notificaciones, copia de seguridad y tus otros dispositivos. Puedes eliminar tu cuenta desde la app cuando quieras.

Sin anuncios ni compras.

Mazzo es un proyecto no oficial hecho por fans, sin afiliación con Bandai ni respaldo suyo. «One Piece Card Game» © Bandai Co., Ltd. «One Piece» © Eiichiro Oda / Shueisha, Toei Animation. Las imágenes de cartas y productos, los textos y las marcas pertenecen a sus respectivos dueños.
```

## Data safety

- Does the app collect or share any of the required user data types? **Yes**
- Is all of it encrypted in transit? **Yes**
- How can users create an account? **OAuth** (Google)
- Link to delete the account: https://mazzo.vukio.dev/privacy.html#delete
- Can users ask to delete some data without deleting the account? **No**

Mark these types as **collected**, **not shared** and **not ephemeral**:

| Type | Required? | Purposes | What it is |
| --- | --- | --- | --- |
| Personal info: Name | Optional | App functionality, Account management, Fraud prevention, security, and compliance | The Google name and the display name |
| Personal info: Email address | Optional | Account management | From Google sign-in |
| Personal info: User IDs | Optional | App functionality, Account management, Fraud prevention, security, and compliance | The id of the account and the Friend code. Of an account deleted while Suspended, a keyed hash of the Google id and the reason stay for 1 year, to apply the suspension if the player comes back |
| Personal info: Other info | Optional | Account management, Fraud prevention, security, and compliance | The address of the Google profile picture, which comes with the sign-in, and which version of the terms was accepted and when |
| Contacts: Contacts | Optional | App functionality, Fraud prevention, security, and compliance | The Friends in Mazzo, the members of Communities and the blocked players. The definition includes the social graph. It never reads the phone's contacts |
| App activity: Other user-generated content | Optional | App functionality, Fraud prevention, security, and compliance | Collection with its Kept marks, cards on the way, Decks, Trades, also proposed ones, Communities, and Reports with their text |
| App info and performance: Diagnostics | Required | Analytics | What ML Kit, which reads the cards, sends to Google |
| Device or other IDs | Required | App functionality, Analytics | Firebase's id of the installation, for the notifications, and ML Kit's |

Mark this one as **collected**, **shared** and **not ephemeral**:

| Type | Required? | Purposes | What it is |
| --- | --- | --- | --- |
| App activity: App interactions | Required | App functionality | Which pictures Bandai's website is asked for, with the IP address: when the player opens one, scans a card, sees the Leader of a Deck or there is no small one. Bandai does not work on our behalf, and the player may not expect it, so none of Google's exemptions clearly applies |

Optional means that Mazzo works without it, because the account is optional. Neither ML Kit nor the pictures can be turned off, so those three are required.

Leave these out:

- **Purchase history**: Google defines it as "Information about purchases or transactions a user has made". The cards on the way go under user-generated content instead, like the Collection: the player types a card and a quantity, and Mazzo stores no shop, price, date or order. The definition is broad, so this is our reading.
- **Photos and videos**: the camera's images never leave the phone.
- **Location**: Mazzo does not ask for it or work it out from the IP address.
- **Search history**: searches happen on the phone.
- **Any other sharing**: Supabase, Firebase and GitHub, which makes the backup, work on our behalf. Other players see a name when they are given its code or get a request or a Trade, the Collection once both accept to be Friends, and the name and the Spares after joining a Community, where a notice says so first. They are actions of the player and the form does not count them. ML Kit says that it passes nothing on to third parties.
- **Messages**: a Report has a text, but only the maintainer reads it, and players cannot write to each other. It goes under user-generated content.
- **Suggestions**: the form belongs to Google and opens in the browser, outside Mazzo. Google's text does not cover this case explicitly.

Sources: [the form](https://support.google.com/googleplay/android-developer/answer/10787469), [ML Kit](https://developers.google.com/ml-kit/android-data-disclosure) and [Firebase](https://firebase.google.com/docs/android/play-data-disclosure).

## Other declarations

- **Ads**: no. **Advertising ID**: no. **News, health, financial features, government**: none.
- **Target age**: 16 and over. Nothing under 13, which would bring the rules for children's apps.
- **Content rating**: answered on 2027-01-01 as "All other app types". It gave PEGI Parental guidance, USK 16, ESRB Teen and ClassInd 16. The pictures of the cards count as content of the app, so repeat these answers if Play asks again:
  - **In the app and online**: fantasy violence against people and creatures, unrealistic and infrequent, with limited blood. Seeing it is **not** the main purpose of the app: answering yes by mistake gave PEGI 18. Only 56 pictures were looked at, and none had clear blood.
  - **Only asked about the app**: infrequent scary elements; frequent suggestive clothing, also out of context, but no nudity; infrequent alcohol and tobacco, shown but not encouraged; no gambling.
  - **Language**: infrequent mild swearing, such as "Damned Punk".
  - **Players**: they interact and see each other's names, the names of Communities and cards, also without being Friends. There is reporting and blocking, but no chat, and it cannot be limited to Friends.
  - **No** to location, purchases, rewards in money, browser, and news or education.
- **App access**, now called "Datos de inicio de sesión" in the Spanish Play Console: part of it is restricted. Leave off the option that lets Google use the account for tests, because they could use up the Trade or delete the account. Give the reviewers a Google account made for them, with nothing personal in it. It is already in a Community with a second account, which has Spares and a pending Trade with it. And this text:

  ```text
  The collection and decks work without signing in. The rest needs a Google account: open Profile, tap "Sign in with Google" and use the one provided. It is in a Community with another player, who offers spare cards and has a pending trade with it: open Friends, then Communities or Trades. To report or block a player, tap the three dots beside them in the Community or beside the trade. To report the Community, tap those at the top. To delete the account, open Profile and tap "Delete account".
  ```
