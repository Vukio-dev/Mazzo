# Google Play listing

What to paste in Play Console, and why the Data safety form says what it says. When the app starts or stops collecting something, update this, the form and the privacy policy together.

## Store listing

- **Category**: Tools. **Email**: the public one of the developer account. **Website**: https://mazzo.vukio.dev
- **Privacy policy**: https://mazzo.vukio.dev/privacy.html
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

Mazzo is a free, unofficial app for people who collect and play the One Piece card game. It covers the English printings.

YOUR COLLECTION
• Scan cards with the camera, or search by name or number.
• Keep each version of a card apart, and see how many copies you have.

YOUR DECKS
• See which cards you own, which ones your friends have and which ones are missing, with a rough price.
• Get a warning when a deck breaks the rules of its format.
• Move decks to and from OPTCGSim and oplaytcg.com, and take your shopping list to Cardmarket.

WITH YOUR FRIENDS
• Share a link to add each other and see both collections.
• Record the cards you trade. Both collections change once the other person accepts.
• Get a notification when a friend sends you a request or a trade.

WITH OR WITHOUT AN ACCOUNT
Your collection and decks work without an account and without a connection. Signing in with Google adds friends, trades, notifications, a backup and your other devices. You can delete your account in the app at any time.

No ads and no purchases.

Mazzo is an unofficial fan-made project, not affiliated with or endorsed by Bandai. "One Piece Card Game" © Bandai Co., Ltd. "One Piece" © Eiichiro Oda / Shueisha, Toei Animation. Card pictures, texts and trademarks belong to their respective owners.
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

Mazzo es una app gratuita y no oficial para quienes coleccionan y juegan al juego de cartas de One Piece. Incluye las ediciones en inglés.

TU COLECCIÓN
• Escanea cartas con la cámara o búscalas por nombre o número.
• Guarda por separado cada versión de una carta y mira cuántas copias tienes.

TUS MAZOS
• Mira qué cartas tienes, cuáles tienen tus amigos y cuáles te faltan, con un precio orientativo.
• Recibe un aviso si un mazo incumple las reglas de su formato.
• Lleva mazos a OPTCGSim y oplaytcg.com o tráelos de allí, y lleva tu lista de la compra a Cardmarket.

CON TUS AMIGOS
• Comparte un enlace para añadiros y ver la colección del otro.
• Registra las cartas que intercambiáis. Las dos colecciones cambian cuando la otra persona acepta.
• Recibe una notificación cuando un amigo te envíe una solicitud o un intercambio.

CON CUENTA O SIN ELLA
Tu colección y tus mazos funcionan sin cuenta y sin conexión. Si inicias sesión con Google, tendrás además amigos, intercambios, notificaciones, copia de seguridad y tus otros dispositivos. Puedes eliminar tu cuenta desde la app cuando quieras.

Sin anuncios ni compras.

Mazzo es un proyecto no oficial hecho por fans, sin afiliación con Bandai ni respaldo suyo. «One Piece Card Game» © Bandai Co., Ltd. «One Piece» © Eiichiro Oda / Shueisha, Toei Animation. Las imágenes, los textos y las marcas de las cartas pertenecen a sus respectivos dueños.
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
| Personal info: Name | Optional | App functionality, Account management | The Google name and the display name |
| Personal info: Email address | Optional | Account management | From Google sign-in |
| Personal info: User IDs | Optional | App functionality, Account management | The id of the account and the Friend code |
| Personal info: Other info | Optional | Account management | The address of the Google profile picture, which comes with the sign-in |
| Contacts: Contacts | Optional | App functionality | The Friends in Mazzo. The definition includes the social graph. It never reads the phone's contacts |
| App activity: Other user-generated content | Optional | App functionality | Collection, Decks and Trades |
| App info and performance: Diagnostics | Required | Analytics | What ML Kit, which reads the cards, sends to Google |
| Device or other IDs | Required | App functionality, Analytics | Firebase's id of the installation, for the notifications, and ML Kit's |

Optional means that Mazzo works without it, because the account is optional. ML Kit cannot be turned off, so its two are required.

Leave these out:

- **Photos and videos**: the camera's images never leave the phone.
- **Location**: Mazzo does not ask for it or work it out from the IP address.
- **Search history**: searches happen on the phone.
- **Sharing**: Supabase and Firebase work on our behalf. Other players see a name when they are given its code, and the Collection once both accept, which are actions of the player and the form does not count them. ML Kit says that it passes nothing on to third parties.

Sources: [the form](https://support.google.com/googleplay/android-developer/answer/10787469), [ML Kit](https://developers.google.com/ml-kit/android-data-disclosure) and [Firebase](https://firebase.google.com/docs/android/play-data-disclosure).

## Other declarations

- **Ads**: no. **Advertising ID**: no. **News, health, financial features, government**: none.
- **Target age**: 16 and over. Nothing under 13, which would bring the rules for children's apps.
- **Content rating**: answer that it is not a game, that users can see each other's name and cards, and that there is no chat, purchases, gambling or location.
- **App access**: part of it is restricted. Give the reviewers a Google account made for them, with nothing personal in it, and this text:

  ```text
  The collection and the decks work without signing in. Friends, trades and backup need a Google account: open Profile, tap "Sign in with Google" and use the account provided. To delete the account, open Profile and tap "Delete account".
  ```
