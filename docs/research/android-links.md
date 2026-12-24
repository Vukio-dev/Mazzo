# Links that open Mazzo on Android

Research for [issue #59](https://github.com/Vukio-dev/Mazzo/issues/59). Checked on 2026-12-24 against documentation, source code and the live site. **Nothing was tested on a phone.**

## Conclusion

**An Android App Link works for an APK installed from GitHub Releases.** It needs a verified intent filter in the app and one JSON file on `mazzo.vukio.dev` that names the app and its release certificate. Nothing in the documented mechanism needs a store.

- **Publish the JSON file before the first release that has the intent filter.** Android checks it when the app is installed or updated. If the site is down then, the link opens the browser, and a retry is not guaranteed before the next update.
- **The web page always needs its own "Open in Mazzo" button**, as an `intent:` link. It covers failed verification, the visit after installing, and inner browsers that allow it.
- **Telegram opens a verified app**, according to its source. WhatsApp personal chats should. Discord is unknown. Instagram usually keeps the page inside its own browser, so there the page must be useful alone: the code in large text, a copy button and advice to open it in the browser.
- **The site needs two files and, for links like `/add/MZ-7K4QP`, one nginx rule.** The rule was tested locally with the same image.
- **The app needs `singleTask` and `onNewIntent`**, or a link tapped while Mazzo is open can create a second copy of its screen.

`/add/` is only an example path in this document.

## In the app

```xml
<activity android:name=".MainActivity" android:launchMode="singleTask" ...>
    <!-- the existing LAUNCHER filter stays as it is -->
    <intent-filter android:autoVerify="true">
        <action android:name="android.intent.action.VIEW" />
        <category android:name="android.intent.category.DEFAULT" />
        <category android:name="android.intent.category.BROWSABLE" />
        <data android:scheme="https" android:host="mazzo.vukio.dev" android:pathPrefix="/add/" />
    </intent-filter>
</activity>
```

### Confirmed

- From Android 12, a web link opens an app only if the app is approved for that domain. Otherwise it opens the default browser. Approval comes from verification or from the user, in system settings. [Android 12 changes](https://developer.android.com/about/versions/12/behavior-changes-all#web-intent-resolution)
- `autoVerify`, `VIEW`, `BROWSABLE`, `DEFAULT` and a web scheme are what trigger verification. [Verify App Links](https://developer.android.com/training/app-links/verify-applinks)
- A static `pathPrefix` works on Android 14 and lower and on 15 and higher, so the home page and the privacy policy can stay in the browser. [Add App Links, hybrid example](https://developer.android.com/training/app-links/add-applinks)
- Android 15 also accepts path rules inside the JSON file, but they cannot widen what the manifest declares and older versions ignore them. Mazzo does not need them. [Configure assetlinks.json](https://developer.android.com/training/app-links/configure-assetlinks)

**The documentation disagrees with itself about `http`.** [One page](https://developer.android.com/training/app-links/add-applinks) says the filter must include both `http` and `https`, yet some of its own examples use only `https`. The Android 12 page asks only for `https`. The shared link is always `https`, so `https` alone is the proposal.

### If Mazzo is already open

| `launchMode` | What the documentation says happens |
| --- | --- |
| `standard` (today) | Every new intent creates a new instance of the activity. |
| `singleTop` | The existing instance is reused only if it is on top of the *target* task. A messaging app that opens the link inside its own task gets a second instance. |
| `singleTask` | The existing instance at the root of its task receives the link in `onNewIntent()`. Activities above it are closed. |

Sources: [`<activity>` reference](https://developer.android.com/guide/topics/manifest/activity-element#lmode), [Tasks and the back stack](https://developer.android.com/guide/components/activities/tasks-and-back-stack).

The tasks page also says that `FLAG_ACTIVITY_NEW_TASK` alone delivers to `onNewIntent()`. That contradicts the `<activity>` reference for `standard`, so do not rely on it.

Consequences for `MainActivity`, which today reads no intent:

- Read the link in **both** `onCreate` (Mazzo was closed) and `onNewIntent` (it was open).
- `getIntent()` keeps returning the original intent unless `setIntent()` is called. [Activity source](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android16-release/core/java/android/app/Activity.java)
- Handle each link once. The activity can be recreated with the same intent, for example after a theme change, and must not ask again.
- Google recommends `singleTask` only for special cases. Mazzo has one activity, so the usual problems mostly do not apply, but a link tapped during Google sign-in or a permission prompt could close that window. Test it.
- Any app or page can send any text in the link. Accept only `MZ-` and five characters of the code alphabet, `^MZ-[0-9A-HJKMNP-TV-Z]{5}$`, and never act without the player's confirmation.

## `assetlinks.json`

Served at `https://mazzo.vukio.dev/.well-known/assetlinks.json`:

```json
[{
  "relation": ["delegate_permission/common.handle_all_urls"],
  "target": {
    "namespace": "android_app",
    "package_name": "com.vukio.mazzo",
    "sha256_cert_fingerprints": [
      "CB:11:6A:DB:68:0C:B3:E1:5C:C3:89:B1:F5:89:06:11:94:24:F3:9E:2B:C8:67:76:E2:58:83:FC:D8:AB:A9:43"
    ]
  }
}]
```

The fingerprint is public. It was read with `apksigner verify --print-certs` from the published [v1.0.4 APK](https://github.com/Vukio-dev/Mazzo/releases/tag/v1.0.4), whose file hash matched the one GitHub shows.

### Confirmed

- It must be served over HTTPS as `application/json`, without redirects. [Configure assetlinks.json](https://developer.android.com/training/app-links/configure-assetlinks)
- Any response other than 200, or a certificate that is not trusted, counts as an empty file. [Digital Asset Links](https://developers.google.com/digital-asset-links/v1/create-statement)
- The fingerprint must be in upper case. [Troubleshooting](https://developer.android.com/training/app-links/troubleshoot)
- The list accepts several fingerprints, such as release and debug. [Configure assetlinks.json](https://developer.android.com/training/app-links/configure-assetlinks)
- The troubleshooting page also warns against redirecting `http` to `https`, which this site does with a 308. Android's open source verifier asks for `https` directly, so that redirect should not matter. [StatementUtils.kt](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android16-release/packages/StatementService/src/com/android/statementservice/utils/StatementUtils.kt)

### Debug builds

Debug and release share the package name, and each computer has its own debug key (see `docs/secrets.md`). Two options:

1. **Leave the debug key out (proposed).** Test by naming the package, which skips the domain approval: `adb shell am start -a android.intent.action.VIEW -d "https://mazzo.vukio.dev/add/MZ-7K4QP" com.vukio.mazzo`. To test real taps, turn the domain on in the app's **Open by default** settings.
2. Add each debug fingerprint to the public file. Taps then work without setup, but an APK signed with that debug key is trusted for the domain too.

## When Android verifies, and if the site is down

### Confirmed

- Installing the app starts the check, which is asynchronous. Google says to wait at least 20 seconds. [Verify App Links](https://developer.android.com/training/app-links/verify-applinks)
- Android 14 and lower normally read the file again only when the app is installed or updated. Android 15 and higher also check periodically, and changes can take up to seven days. Server-side caches can add a few hours. [Same page, update latency](https://developer.android.com/training/app-links/verify-applinks)
- An update keeps a successful verification. A failed one is cleared and tried again. [DomainVerificationService.java](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android16-release/services/core/java/com/android/server/pm/verify/domain/DomainVerificationService.java), [DomainVerificationState.java](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android16-release/core/java/android/content/pm/verify/domain/DomainVerificationState.java)
- So a site that goes down *after* a successful check does not normally break the link. The app still opens.

### If the site is down during the check

In Android's open source verifier, a failed connection gives an empty result, stored as "rejected by server" (1026), and that state is **not** retried. A 404 or a 500 ends the same way. The next app update tries again. [DomainVerifier.kt](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android16-release/packages/StatementService/src/com/android/statementservice/domain/DomainVerifier.kt), [StatementRetriever.kt](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android16-release/packages/StatementService/src/com/android/statementservice/network/retriever/StatementRetriever.kt), [VerifyStatus.kt](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android16-release/packages/StatementService/src/com/android/statementservice/domain/VerifyStatus.kt)

**That may not be what a friend's phone does.** The open source receiver ships disabled, "assuming the device ships its own updated version" ([manifest](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android16-release/packages/StatementService/AndroidManifest.xml)). How the closed verifier on phones with Google services retries is not documented in anything found.

### Ways out for the player

- Mazzo can read its state with `DomainVerificationManager` and open the right settings screen with `ACTION_APP_OPEN_BY_DEFAULT_SETTINGS`. [Verify App Links](https://developer.android.com/training/app-links/verify-applinks)
- The player can also turn off supported links there, and then a verified app does not open either.
- To diagnose: `adb shell pm get-app-links com.vukio.mazzo`. To repeat: `adb shell pm verify-app-links --re-verify com.vukio.mazzo`.

## When the link is tapped in a messaging app

Android only decides if the messaging app hands the link to it. An app that loads the page in its own WebView never asks.

| App | With Mazzo installed and verified | Evidence |
| --- | --- | --- |
| Telegram | Opens Mazzo, with its inner browser on or off | Its source, version 13.4.6 |
| WhatsApp, personal chat | Should open Mazzo | Secondary sources only |
| Discord | Unknown | Official notes confirm only that the setting exists |
| Instagram | Usually stays in its inner browser | Secondary sources only |

- **Telegram.** Before using its inner browser, it asks Android for an app that is not a browser (`FLAG_ACTIVITY_REQUIRE_NON_BROWSER`). Its inner browser also follows `intent:` links. [Browser.java](https://github.com/DrKLO/Telegram/blob/4a0740dc2a41e53bbb563eee9dafdcf3999bb8d7/TMessagesProj/src/main/java/org/telegram/messenger/browser/Browser.java), [BotWebViewContainer.java](https://github.com/DrKLO/Telegram/blob/4a0740dc2a41e53bbb563eee9dafdcf3999bb8d7/TMessagesProj/src/main/java/org/telegram/ui/web/BotWebViewContainer.java)
- **WhatsApp.** No official page was found. *Secondary:* its inner browser on Android is for some business links ([WABetaInfo](https://wabetainfo.com/whatsapp-beta-for-android-2-25-14-10-whats-new/)), and links in ordinary messages go to the phone's default browser ([Wati](https://support.wati.io/en/articles/12867737-meta-introduces-in-app-browser-iab-experience-for-whatsapp)). That suggests a normal handover to Android, where a verified app wins. An inner browser for every chat link was reported in October 2026 for [iPhone only](https://9to5mac.com/2026/10/19/whatsapp-may-soon-let-iphone-users-open-any-link-in-an-in-app-browser/).
- **Discord.** Its [April 2026 notes](https://discord.com/blog/discord-patch-notes-april-6-2026) fix the "In-App Browser" setting on Android. They do not say whether an installed app goes first. *Secondary:* users report that YouTube and Reddit links [open those apps](https://support.discord.com/hc/en-us/community/posts/20936222425239-Opened-links-don-t-follow-devices-settings-Android), which does not prove the same for Mazzo. If it uses Chrome Custom Tabs, those open the installed app by default, but not once the calling app has connected to the Custom Tabs service. [Chrome documentation](https://developer.chrome.com/docs/android/custom-tabs/howto-custom-tab-native-apps)
- **Instagram.** No official page was found. *Secondary:* Instagram [handles navigation itself](https://www.airbridge.io/en/blog/deep-link-opened-in-social-app-browser-what-breaks) and usually does not hand it over, and developers report that [`intent:` links fail there](https://developers.secure.facebook.com/community/threads/470205278761649).

## What the web page can do

- **"Open in Mazzo" button.** Example:

  ```html
  <a href="intent://mazzo.vukio.dev/add/MZ-7K4QP#Intent;scheme=https;package=com.vukio.mazzo;end">Open in Mazzo</a>
  ```

  Chrome [supports this format](https://developer.chrome.com/docs/android/intents), needs a tap, and accepts `S.browser_fallback_url` for when the app is missing. In Android's source, an intent that names its package skips the domain approval, so this should work **even if verification failed**. [CrossProfileIntentResolverEngine.java](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android16-release/services/core/java/com/android/server/pm/CrossProfileIntentResolverEngine.java)
- **A plain `https` link to the same page is not enough.** Chrome normally keeps navigation within the same site in the browser. [ExternalNavigationHandler.java](https://github.com/chromium/chromium/blob/main/components/external_intents/android/java/src/org/chromium/components/external_intents/ExternalNavigationHandler.java)
- **Download button.** `https://github.com/Vukio-dev/Mazzo/releases/latest/download/mazzo.apk` always points to the newest APK. [GitHub documentation](https://docs.github.com/en/repositories/releasing-projects-on-github/linking-to-releases). It redirected to v1.0.4 when checked.
- **After installing**, the player can go back to that page and tap "Open in Mazzo". They do not need to find the message again.
- **Where nothing opens**, the page shows the code and a copy button, and suggests the inner browser's "open in browser" option.
- The page must not try to open the app by itself, and must check the code's format before showing it.

## What the site needs

Today `/.well-known/assetlinks.json` and `/add/MZ-7K4QP` both return 404, and unknown paths have no common page.

1. **The JSON file.** nginx 1.27 already serves `.json` as `application/json` ([mime.types](https://github.com/nginx/nginx/blob/release-1.27.5/conf/mime.types)). ConfigMap keys cannot contain `/`, so the key is `assetlinks.json` and the volume's `items` give it the path `.well-known/assetlinks.json`. Once `items` is used, **every** other file has to be listed too, or it disappears. [Kubernetes documentation](https://kubernetes.io/docs/concepts/configuration/configmap/)
2. **One page for every code**, read from the address by a few lines of JavaScript. The whole server file, replacing `/etc/nginx/conf.d/default.conf`:

   ```nginx
   server {
       listen 8080;
       root /usr/share/nginx/html;
       index index.html;

       location /add/ {
           try_files /add.html =404;
       }
   }
   ```

   Tested locally with `nginxinc/nginx-unprivileged:1.27-alpine`: the JSON file returned 200 as `application/json`, `/add/MZ-7K4QP` returned the page with 200, and unknown paths still returned 404.
3. **A restart** after changing the nginx rule. nginx does not reload its configuration alone, and a file mounted with `subPath` does not receive ConfigMap updates. [Kubernetes documentation](https://kubernetes.io/docs/concepts/configuration/configmap/)

**Without any nginx rule**, `https://mazzo.vukio.dev/add.html?code=MZ-7K4QP` also gives one page for every code. The address is longer and the manifest would use `android:path="/add.html"`.

In both forms the code reaches the server's access logs. After `#` it would not, but nobody has checked that each messaging app keeps that part.

The [public cluster guide](https://github.com/Vukio-dev/k3sAndRpiSetup) describes IP blocking and rate limits in front of every site. A blocked checker would get a 403 or a 429, which counts as a failed check.

## Not confirmed

- Everything on a real phone: verification of the installed APK, each messaging app and the "Open in Mazzo" button.
- How often phones with Google services retry after a failure, and whether the phone or a Google server reads the file.
- Discord's behaviour, its default setting, and whether it follows `intent:` links.
- Instagram's current behaviour, and whether it allows the copy button or the APK download.
- WhatsApp's behaviour from an official source.
- `intent:` links in browsers other than Chrome and Telegram's.
- `singleTask` during Google sign-in or the camera permission prompt.

A test with one phone and one release-signed APK would settle most of these. Send the same link through the four apps, first with the site up during installation, then with it unreachable.

## Decisions left

1. The form of the link: `/add/MZ-7K4QP` with one nginx rule, or `/add.html?code=MZ-7K4QP` with none. The path cannot change freely once links have been shared.
2. Whether debug fingerprints go in the public file. Proposed: no.
3. Whether Mazzo tells the player when its links are not approved and offers the settings screen, or leaves it to the page's button.
