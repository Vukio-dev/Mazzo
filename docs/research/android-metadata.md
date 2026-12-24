# What Mazzo can declare to Android

Research for [issue #66](https://github.com/Vukio-dev/Mazzo/issues/66). Checked on 2026-12-24 against Android's documentation, Android and Chromium source, the published v1.0.4 APK, and small throwaway apps on an **Android 16 emulator**. Nothing was tested with Mazzo itself or on a phone, and oplaytcg.com was not contacted.

## Conclusion

**Mazzo already declares most of what matters. Four things are worth adding, and most of the rest would do nothing or harm.**

1. **A share target for text**, so that Mazzo appears in Android's share menu and a shared deck becomes a new Deck.
2. **`launchMode="singleTask"`**, needed by both the share target and the friend links. Without it, every share opens another copy of Mazzo.
3. **One app shortcut**, "Add cards", on a long press of the icon.
4. **The notification declarations**, together with push and not before.

Also remove one unused file, `backup_rules.xml`, and trim the unused languages that libraries add.

**"All possible metadata" is not a good goal.** Mazzo has no store listing, so what is written for Google Play changes nothing. A wrong value can hurt: `appCategory="game"` exempts an app from the large screen rules and lets phone makers apply game performance changes to it.

**The most urgent finding is not in the manifest.** In 2027 Google extends [developer verification](https://developer.android.com/developer-verification) to all apps on certified Android phones. An app that nobody registered will need a long "advanced flow" to install **or update**. See [Installing from GitHub](#installing-from-github).

## Everything, one by one

"Cost" is the size of the change. "Present" was checked in the manifest and in the v1.0.4 APK.

### Identity and icon

| Declaration | What the player gets | Today | Recommend |
| --- | --- | --- | --- |
| `label` | The name "Mazzo" | Present | Keep |
| `icon` (adaptive) | Fits any icon shape | Present. The symbol is about 49 dp, inside the [48 to 66 dp](https://developer.android.com/develop/ui/compose/system/icon_design_adaptive) that Android asks for | Keep |
| Monochrome layer | Icon tinted with the wallpaper | Present | Keep |
| `roundIcon` | Nothing extra: it is identical to `icon`, and [most apps only specify `icon`](https://developer.android.com/develop/ui/compose/system/icon_design_adaptive) | Present | Harmless. Remove it when touching the icon |
| `description` | [A longer text about the app](https://developer.android.com/guide/topics/manifest/application-element). It did not appear on the emulator's app info page | Missing | **No** for now: no place that shows it was found. Cost: one string per language |
| `appCategory` | [Groups apps in battery, network or storage summaries](https://developer.android.com/guide/topics/manifest/application-element). Google says to set it only if a category fits well | Missing | **No**: none fits. `game` is wrong, see below |
| Splash screen colours | No white flash when opening | Present, light and dark | Keep. Google [advises against a branding image](https://developer.android.com/develop/ui/views/launch/splash-screen) |

Why not `game`: games are [excluded from the large screen behaviour](https://developer.android.com/about/versions/16/behavior-changes-16) of Android 16, and phone makers [may change a game's performance](https://developer.android.com/games/optimize/adpf/gamemode/gamemode-api) without asking its developer.

### Language, backup and screens

| Declaration | What the player gets | Today | Recommend |
| --- | --- | --- | --- |
| `localeConfig` | Mazzo's language chosen in system settings, Android 13+ | Present: `en`, `es` | Keep |
| `localeFilters` in Gradle | Android stops believing that Mazzo speaks 85 languages | Missing | **Yes**, one line. See below |
| `allowBackup`, `dataExtractionRules` | The Collection and Decks return on a new phone, without the session | Present | Keep. With push, [do not back up the FCM token](https://developer.android.com/identity/data/autobackup) |
| `fullBackupContent` | Nothing: [it is for Android 11 and lower](https://developer.android.com/identity/data/autobackup), and Mazzo needs 12. The file is an untouched template | Present | **Remove** the attribute and `backup_rules.xml` |
| `<cross-platform-transfer>` | Data moves to an iPhone when changing phone. It [needs an Apple team ID](https://developer.android.com/identity/data/autobackup) | Missing | **No**: iPhone is out of scope |
| `hasFragileUserData` | [Uninstalling asks whether to keep the data](https://developer.android.com/guide/topics/manifest/application-element) | Missing | **Later**: backup and the account already cover most cases. One line |
| Predictive back | The gesture shows what is behind | [On by default](https://developer.android.com/about/versions/16/behavior-changes-16) for Mazzo's target on Android 16+. It works at the root because Mazzo only takes the gesture when it can go back | Nothing to declare |
| Large screens, folding, resizing | Mazzo fills the window | Mazzo sets no limits, and with target 37 [they would be ignored on large screens](https://developer.android.com/about/versions/17/behavior-changes-17) | Nothing to declare. A good tablet layout is design work, **later** |
| `supportsRtl`, `windowSoftInputMode`, `configChanges` | Correct layout, keyboard and rotation | Present | Keep |

**The 85 languages.** The APK contains translations from Google's libraries, so Android thinks that Mazzo supports Catalan, for example. In the emulator, with the phone in Catalan first and Spanish second:

- an app with only English and Spanish texts appeared in **Spanish**;
- the same app with one Catalan string appeared in **English**, because Android had chosen Catalan.

[`localeFilters`](https://developer.android.com/reference/tools/gradle-api/9.0/com/android/build/api/dsl/ApplicationAndroidResources) removes the extra languages. That fixes the texts Android itself reads, such as shortcut names. It probably does not fix Mazzo's screens yet: Compose Multiplatform 1.13.0 [looks only at the first language](https://github.com/JetBrains/compose-multiplatform/blob/v1.13.0/components/resources/library/src/commonMain/kotlin/org/jetbrains/compose/resources/ResourceEnvironment.kt) of the phone, while its [current development version](https://github.com/JetBrains/compose-multiplatform/blob/master/components/resources/library/src/androidMain/kotlin/org/jetbrains/compose/resources/ResourceEnvironment.android.kt) uses the whole list. Meanwhile that player can choose Spanish for Mazzo in system settings on Android 13+.

### Ways into Mazzo

| Declaration | What the player gets | Today | Recommend |
| --- | --- | --- | --- |
| Share target, `ACTION_SEND` `text/plain` | "Mazzo" in the share menu | Missing | **Yes**. See [Receiving a deck](#receiving-a-deck). Cost: one filter, plus the import |
| `singleTask` | One Mazzo, not several | Missing | **Yes**, with the first of share target or friend links. One line, plus `onNewIntent` |
| Friend links (`autoVerify`) | A friend's link opens Mazzo | Missing | **Yes**, as in [the links research](https://github.com/Vukio-dev/Mazzo/blob/research/android-links/docs/research/android-links.md) |
| `oplaytcg.com` links | A tapped deck link opens Mazzo | Missing | **No**. See [below](#opening-oplaytcgcom-links) |
| Static shortcut | Long press the icon, then "Add cards" | Missing | **Yes**: one, for the most repeated action. Cost: an XML file, an icon, two strings, and handling its intent. Labels should be [about 10 characters](https://developer.android.com/develop/ui/compose/system/shortcuts/creating-shortcuts) |
| Dynamic shortcuts | Recent Decks on a long press | Missing | **Later**: they must be kept up to date and [are not restored on a new phone](https://developer.android.com/develop/ui/compose/system/shortcuts/best-practices) |
| Direct Share | A row of people or places above the apps | Missing | **No**: [it is meant for contacts and conversations](https://developer.android.com/develop/ui/compose/sharing/direct-share-targets). A new Deck is one action, and the app icon already does it |
| `PROCESS_TEXT` | "Mazzo" when selecting text anywhere | Missing | **No** for now: it would show for every selection in every app. Reconsider it if players copy deck lists from web pages |
| Quick settings tile | Scan from the notification shade | Missing | **No**: Google says to [avoid tiles that only open an app](https://developer.android.com/develop/ui/views/quicksettings-tiles) |
| Home screen widget | A Deck's missing cards at a glance | Missing | **Later**, only if players ask. It is a feature, not metadata: [another UI library](https://developer.android.com/develop/ui/compose/glance), and [strict picture memory limits](https://developer.android.com/about/versions/17/behavior-changes-17) in Android 17 |
| App Actions (Google Assistant) | Voice commands | Missing | **No**: [deprecated, and no new ones are accepted](https://developer.android.com/develop/devices/assistant/overview) |
| AppFunctions | Gemini could read or change Decks | Missing | **No** for now: [experimental, and Gemini needs a developer preview](https://developer.android.com/ai/appfunctions) |
| Handoff (Android 17) | Continue on another Android device | Missing | **No**: it is [code per screen](https://developer.android.com/about/versions/17/features), and Decks already sync |

### Notifications, together with push

| Declaration | What the player gets | Recommend |
| --- | --- | --- |
| `POST_NOTIFICATIONS` | [Required from Android 13](https://developer.android.com/develop/ui/compose/notifications/notification-permission). Off until the player accepts | **With push**. Ask at a moment that explains itself, never at first launch |
| Channels | [Required](https://developer.android.com/develop/ui/compose/notifications/channels). The player can silence one kind and keep another | **With push**. Proposed: two, Friends and Trades. Importance cannot be changed by the app afterwards, so choose it well |
| Default icon and colour | Without an icon, Firebase shows [the app icon rendered in white](https://firebase.google.com/docs/cloud-messaging/android/receive-messages) | **With push**: a white symbol on transparent, and the brand colour |

Declaring the permission before there is anything to notify would only add a line to the permissions list.

### Permissions, privacy and security

| Declaration | What it does | Today | Recommend |
| --- | --- | --- | --- |
| Camera, internet, network state, vibration | What Mazzo uses | Present | Keep |
| Permission descriptions | Android lets an app [describe permissions it defines itself](https://developer.android.com/guide/topics/manifest/permission-element). No equivalent of the iPhone's camera explanation was found | Not applicable | Explain it in the screen if needed |
| `USE_BIOMETRIC`, `USE_FINGERPRINT` | In the APK but not in Mazzo's manifest. They come from the `androidx.biometric` library, probably brought by Google sign-in | In the APK | Leave them: both are [normal permissions](https://developer.android.com/reference/android/Manifest.permission), and removing them could break sign-in |
| `uses-feature` | Only [informs stores](https://developer.android.com/guide/topics/manifest/uses-feature-element). The system does not check it | `camera.any` is optional | Enough. **If Mazzo ever goes to Play**, also mark `android.hardware.camera` as optional: the APK still implies it, and Play would hide Mazzo from devices without a back camera |
| `<queries>` | Lets an app look for other apps | Missing | **No**: opening links and the share menu [works without it](https://developer.android.com/training/package-visibility/automatic) |
| Cleartext traffic | Unencrypted connections are [blocked by default](https://developer.android.com/guide/topics/manifest/application-element) | Default | Do not add `usesCleartextTraffic`: it is ignored from API 38 |
| Network security config | Custom rules for connections | Missing | **No**: Android 17 already turns on [certificate transparency and encrypted hello](https://developer.android.com/about/versions/17/behavior-changes-17). Pinning a certificate could lock everyone out |
| `exported` | Which screens other apps can start | Correct: of Mazzo's own components, only `MainActivity` | Keep |
| `intentMatchingFlags` (Android 16) | [Rejects intents that match no filter](https://developer.android.com/about/versions/16/behavior-changes-16) | Missing | **No** for now: Mazzo must check its input anyway, for Android 12 to 15 |
| Other Android 16 and 17 attributes | The [full list](https://developer.android.com/reference/android/R.attr) is for keyboards, TV, native services, assistants and similar | Missing | **No** |
| 16 KB memory pages | Needed by newer phones. Not a declaration, but checked: every 64-bit library in v1.0.4 is aligned | Correct | Nothing |

### Installing from GitHub

| Item | Finding | Recommend |
| --- | --- | --- |
| **Developer verification** | Since September 30, 2026 it applies to some stores in four countries, and [not yet to an APK installed directly](https://developer.android.com/developer-verification/guides/faq). [In 2027 it becomes global for all apps](https://developer.android.com/developer-verification) | **Decide before 2027** |
| Installer and update ownership | [Set by the app that installs](https://developer.android.com/reference/android/content/pm/PackageInstaller.SessionParams), not in the manifest | Nothing to declare |
| Installing updates from inside Mazzo | Would need `REQUEST_INSTALL_PACKAGES` | **No** as metadata. It would be a feature of its own |
| Play listing data, ratings, badges | Exist only in the store | Not applicable |

Mazzo has [three ways](https://developer.android.com/developer-verification/guides) to go on in 2027:

- **Full account**: 25 dollars once, and an identity document. Friends install as today.
- **Limited account**: [free and without a document](https://developer.android.com/developer-verification/guides/limited-distribution), for up to 50 devices. Each friend accepts an invitation, and Google still receives a legal name and address.
- **Do nothing**: each friend goes through the [advanced flow](https://developer.android.com/developer-verification/guides/faq): developer mode, a restart and a one-day wait. Without it, updates fail too.

Registering needs an APK signed with Mazzo's release key.

## Receiving a deck

### In the manifest

```xml
<activity
    android:name=".MainActivity"
    android:launchMode="singleTask"
    ...>
    <!-- the LAUNCHER filter stays as it is -->
    <intent-filter android:label="@string/new_deck">
        <action android:name="android.intent.action.SEND" />
        <category android:name="android.intent.category.DEFAULT" />
        <data android:mimeType="text/plain" />
    </intent-filter>
</activity>
```

The label puts "New Deck" in small letters under "Mazzo". Google says that [it is optional](https://developer.android.com/develop/ui/compose/sharing/receive), but here it helps, because the icon alone does not say what will happen. It needs its own strings in `app/src/main/res/values` and `values-es`: Compose's texts cannot be used in the manifest. Android always uses the app's icon, never one for the filter.

### Confirmed

- **The filter is enough to appear in the menu.** [Receive data](https://developer.android.com/develop/ui/compose/sharing/receive). Tested, with the label as described.
- **Mazzo appears for any shared text**, not only decks. A filter for `text/plain` cannot look inside the text.
- **With today's `launchMode`, each share creates another copy.** The share menu adds [flags that ask for a new task](https://android.googlesource.com/platform/packages/modules/IntentResolver/+/refs/heads/android17-release/java/src/com/android/intentresolver/ui/viewmodel/ChooserRequestReader.kt). Tested with those flags: two shares gave two more copies in Recents.
- **With `singleTask`, there is one.** The manifest [wins over those flags](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android17-release/services/core/java/com/android/server/wm/ActivityStarter.java). Tested, also from the real share menu.

| Mazzo is | Where the text arrives |
| --- | --- |
| Closed | `onCreate`, in `intent` |
| Open, in front or behind | `onNewIntent`. `intent` stays the old one unless `setIntent` is called |

- **The same text can arrive twice.** This was reproduced: after a share started the app, returning from Recents delivered the old share again. A Deck would be duplicated. Read the intent in `onCreate` only if **both** are true:
  - `savedInstanceState` is null, because it was not null when Android had closed the app in the background;
  - `FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY` is not set, because it was set when the player had left with the back gesture.
- **Friend links use the same door.** They arrive as `VIEW` with an address, shares as `SEND` with text. One function that looks at the action serves `onCreate` and `onNewIntent`, and the same protection against repeats is useful to both.
- **Mazzo would appear in its own share menu**, for example when sharing a friend code. [`EXTRA_EXCLUDE_COMPONENTS`](https://developer.android.com/reference/android/content/Intent#EXTRA_EXCLUDE_COMPONENTS) in `Share.android.kt` removes it.

### From a web page

- A site's own share button can use the browser's share function. Chrome then sends [the text and the address together, separated by a space](https://github.com/chromium/chromium/blob/main/components/browser_ui/share/android/java/src/org/chromium/components/browser_ui/share/ShareParams.java), as `text/plain`.
- Chrome's own menu shares [the visible address](https://github.com/chromium/chromium/blob/main/chrome/android/java/src/org/chromium/chrome/browser/share/ShareDelegateImpl.java) of the page. That works only if the address contains `?d=`.
- So **look for the link inside the text**, not only when it is the whole text.
- A site that only copies to the clipboard never opens the share menu. Mazzo needs a "paste" field for that.
- **Do not add `BROWSABLE` to the share filter.** Chrome [requires it](https://github.com/chromium/chromium/blob/main/components/external_intents/android/java/src/org/chromium/components/external_intents/ExternalNavigationHandler.java) for links that start apps, so without it a page cannot send Mazzo a deck by itself.

### What can arrive, and limits

Any installed app can send anything to an exported screen, without showing the share menu. Android [asks apps to check the data](https://developer.android.com/develop/ui/compose/sharing/receive), and says that the [sender's name can be faked](https://developer.android.com/reference/android/app/Activity#getReferrer()).

1. Accept only `ACTION_SEND` with type `text/plain`, and read `EXTRA_TEXT` as a `CharSequence`, [because it can be styled text](https://developer.android.com/reference/android/content/Intent#EXTRA_TEXT).
2. It can be missing: an app can send a `.txt` file with the same type. Ignore `EXTRA_STREAM` and show the "no deck here" message.
3. Refuse more than 16,384 characters before looking inside. Android itself only stops at [about 1 MB](https://developer.android.com/reference/android/os/TransactionTooLargeException). A normal code is about 200 characters at most, by our calculation, and a written list of 51 Cards is a few thousand.
4. Accept only an `https` link to exactly `oplaytcg.com` with path `/deck-builder` and one `d`. Never open or download it.
5. Check the version, the alphabet, the check character, the number of entries and that the bits are not cut short, as in [the codes research](https://github.com/Vukio-dev/Mazzo/blob/research/oplaytcg-deck-codes/docs/research/oplaytcg-deck-codes.md).
6. Say which card numbers Mazzo does not know. Do not drop them in silence.
7. Read the text away from the main thread, and write the Deck in one database operation, so that a failure leaves no half Deck.

Google also recommends to [let the player confirm or edit](https://developer.android.com/develop/ui/compose/sharing/receive) shared text before using it. **Proposed**: a sheet with the Leader, the number of cards, a name to edit, and "Create". The code brings no name, so it has to be asked somewhere, and no app can then fill the Decks screen by itself.

## Opening oplaytcg.com links

**It is possible without owning the domain, but not recommended.**

- From Android 12, a web link opens an app only if it is [verified for that domain or the player approves it](https://developer.android.com/about/versions/12/behavior-changes-all). Mazzo cannot be verified: that needs a file on their site.
- The player can approve it by hand in system settings, under Open by default. [Google documents this case](https://developer.android.com/training/app-links/verify-applinks), and a button in Mazzo can open that screen.
- Tested with `example.com`, never with the real site: without approval the link opened Chrome, with approval it opened the app. A path outside the filter still resolved to Chrome.
- Such a filter must **not** have `autoVerify`. Android would [ask their site for a file](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android17-release/services/core/java/com/android/server/pm/verify/domain/DomainVerificationCollector.java) that does not name Mazzo.

Why not: once approved, **every** tapped deck link opens Mazzo, also when the player wants to see it on the site. Only [one app at a time](https://developer.android.com/training/app-links/verify-applinks) can have a domain, so it would also compete with an app from the site itself. And it takes several taps in settings, while sharing works at once. The share menu lets the player choose each time.

## Not confirmed

- Everything with Mazzo itself and on a real phone. The tests used empty apps on Android 16. Android 17 was only read in its source, and phone makers can change the share menu.
- **How oplaytcg.com shares**: through the browser's share function, a copy button, or both, and whether the address bar keeps `?d=`. A person can see it in a minute.
- What the other simulators share: text, a link or a file.
- Browsers other than Chrome.
- `singleTask` during Google sign-in or the camera permission prompt: a share or link that arrives then could close that window.
- Where the back gesture leads after an import: Mazzo or the app that shared.
- Whether any phone shows `description`.
- Which language Mazzo's own screens choose with Catalan first and Spanish second. This was deduced from Compose's source.
- The 2027 date of developer verification for each country. Google only says "2027".

## Decisions left

1. **Developer verification**: full account, limited account or nothing. It affects every friend's updates and involves personal data, so only the maintainer can choose.
2. **Import**: a sheet to confirm and name the Deck (proposed), or create it at once and allow undo.
3. **Shortcuts**: only "Add cards" (proposed), or also "New Deck".
4. **Texts without a link**: whether the share target also accepts written lists, such as `4xOP01-016`, or only oplaytcg.com links at first.
5. **Channels**: Friends and Trades (proposed), or a single one.
