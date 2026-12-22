# Cross-platform stacks and building for iPhone without a Mac

Research for [issue #4](https://github.com/Vukio-dev/Mazzo/issues/4). Sources read on 2026-12-22. Prices exclude tax. Nothing was built, installed or signed up for: this is a reading of documentation, licences and source code.

## Conclusion

1. **No Mac is needed to ship, but macOS is.** The iOS build has to run on Apple hardware to stay within Apple's licence. A cloud service can supply that hardware, and everything else can be driven from Linux.
2. **If "no Mac" weighs most, React Native with Expo fits best.** It is the only one of the three with a vendor-supported loop from Linux to a real iPhone: build once in the cloud, install by QR code, then edit JavaScript on Linux with live reload and a debugger. Flutter is second. Kotlin Multiplatform (KMP) is the most Mac-dependent. All three can cover the app's features.
3. **Cost:** nothing while only Android ships. For iPhone, 99 USD a year for the Apple Developer Program. Builds can stay at zero: this repo is public, so GitHub's standard macOS runners are free, and Expo and Codemagic have free tiers.
4. **xtool does not replace the cloud build.** The stable version builds only SwiftPM (Swift) packages, not KMP, Flutter or React Native. Its useful role is to **sign and install an IPA built elsewhere** on your own iPhone from Linux, even with a free Apple account. That is less clear-cut legally but still goes against the literal terms. Its build mode uses Apple's SDK on Linux, which Apple's licence prohibits.
5. **Suggested route:** develop and release on Android first, compile for iOS in cloud CI from early on, and pay Apple only when iPhone testing starts. Give friends the app through TestFlight.

## Comparison

| | KMP + Compose Multiplatform | Flutter | React Native (Expo) |
|---|---|---|---|
| iOS maturity | Stable since 1.8.0, May 2025 [1] | iOS is an established target with its own release guide [2] | iOS is an established target; Expo documents the full path to the App Store [3] |
| Camera | No first-party common camera API found; write it per platform against iOS frameworks [4] | `camera` plugin, Android and iOS [5] | `expo-camera` [6]; VisionCamera, with per-frame processing [7] |
| On-device text recognition | Per platform: ML Kit on Android, Apple Vision or ML Kit on iOS. Swift package import is Alpha [8] | Community ML Kit plugin; on iOS **Latin script only** [9] | Community packages only, such as `rn-mlkit-ocr` [10] and `react-native-executorch` [11]; quality not tested |
| Local database | Room supports iOS [12]; SQLDelight [13] | Drift, Android and iOS [14] | `expo-sqlite` [15] |
| Supabase client | Official since December 2026, version 4.0.0 [16][17] | Official [16] | Official JavaScript client [16]; Expo guide [18] |
| Official local iOS build on Linux | No: "not possible" for final Apple binaries [19] | No: the iOS setup needs Xcode [20] | No, but the vendor's cloud build is started from Linux [21] |
| Live reload on a real iPhone from Linux, vendor-supported | No | None found | Yes, with a development build [22] |
| Cloud builds | Codemagic, GitHub Actions | Codemagic, GitHub Actions | EAS Build, Codemagic, GitHub Actions |
| Reuse of the current project | Kotlin and Gradle carry over | Rewrite | Rewrite |

The repo holds only a template, so reuse should count for little.

Recognition needs a prototype whatever the stack. The Flutter plugin's Latin limit matters if Japanese cards are in scope, although a card number is Latin text.

## What needs macOS, and what does not

| Step | Needs macOS? | From Linux |
|---|---|---|
| Shared code, Android app, unit tests | No | Local |
| Compile and link the iOS app | **Yes**, under Apple's licence [23] | Cloud macOS |
| iOS Simulator | **Yes** [24] | Expo Simulators, or remote access to a Codemagic build machine |
| Certificates, profiles, device registration | No | Apple's website, or the build service through an API key |
| Upload to App Store Connect | No | `eas submit` runs on Linux [25]; Apple also has an upload API [26] |
| Install on a real iPhone | No | TestFlight or a QR link; USB with third-party tools |
| Store listing, testers, review | No | Browser |
| Native debugging with Xcode and Instruments | **Yes** | Rented Mac, simulator only (see below) |

App Store Connect accepts only apps built with Xcode 26 or later and the matching SDK [27].

## Build options

### Within Apple's terms

These run on Apple hardware. I found no Apple statement approving any vendor by name. "Within the terms" rests on Apple's macOS licence, which allows leasing Macs for continuous integration for at least 24 hours at a time [28], and on the vendors' own terms.

| Option | Stacks | Cost | Limits |
|---|---|---|---|
| **EAS Build** | React Native / Expo | Free: 15 iOS builds, listed under a monthly plan. Starter: 19 USD/month plus usage. iOS build: 2 USD (medium) or 4 USD (large) [29] | Free: low priority, 45-minute timeout [29] |
| **GitHub Actions** | All | **Free and unlimited on public repos** with standard runners [30]. Private: 0.062 USD/min against 12 USD of included usage, about 190 minutes a month [31] | Signing is yours to script |
| **Codemagic** | All | 250 free macOS M2 minutes a month on a personal account, then 0.095 USD/min [32] | Free minutes do not apply to teams |
| **Xcode Cloud** | Projects with an Xcode project | 25 hours a month included in the paid membership [33] | Whether initial setup works without Xcode on a Mac is **unverified** |
| **Rented Mac** (Scaleway, AWS, MacinCloud) | All | Scaleway M4: about 0.22 EUR/hour, from search results because the page blocked access | 24-hour minimum at Scaleway [34] and AWS [35]. MacinCloud's prices could not be read |

On GitHub, Actions may be used only to build, test and publish the repo's own project. GitHub's terms make GitHub your "authorized developer" for the Apple software on its runners [36]. If the repo becomes private, the free macOS allowance ends.

**Expo Simulators** runs a remote iOS Simulator controlled from a browser. It accepts Flutter and native apps too [37]. It needs a paid Expo plan and sessions last at most 115 minutes [38].

### Outside Apple's terms, or unclear

| Tool | What it does from Linux | Standing |
|---|---|---|
| **xtool, building** | Builds Swift apps with the SDK taken from `Xcode.xip` | **Prohibited** by the SDK licence |
| **xcross, building** | Builds Flutter, Compose Multiplatform and Swift apps the same way [39] | **Prohibited**; its own README warns about this |
| **xtool, installing only** | Signs and installs an existing IPA | **Against the literal text**, though a paid account can use Apple's public API; see below |
| **AltStore Classic, SideStore, Sideloadly** | Re-sign apps with a personal Apple account. Sideloadly offers macOS and Windows downloads only [40] | Unofficial. Not suitable for giving the app to friends |
| **macOS in a VM on a PC** | Runs Xcode | **Prohibited**: macOS may not run on non-Apple computers [28] |

The licence text:

- The Xcode and Apple SDKs Agreement, section 2.5, prohibits "separately using the Apple SDKs or attempting to run any part of the Apple Software on non-Apple-branded hardware". Section 2.7 extends this to Apple services, which the agreement defines to include "any Apple-certificate issuance services" [23]. A free account falls under this agreement.
- The paid Developer Program agreement says: "You agree not to install, use or run the Apple SDKs on any non-Apple-branded computer" [41].
- The same agreement says developer account services are accessed only through the web portal or Apple-branded products, "and only as authorized by Apple" [41]. Read literally, both texts are against signing with third-party tools on Linux. Yet Apple also publishes an App Store Connect API for automation [42]. This is not legal advice.

## xtool

[xtool](https://github.com/xtool-org/xtool) is the tool the project owner had seen. Checked at 1.26.0 (stable) and 2.0.0-beta.5, both dated 2026-12-21 [43], in docs and source.

**Can it build our stack?** No.

- The maintainer said in 2025 that it can sign KMP apps but not build them, and "same goes for Flutter, React Native, etc" [44]. That issue is still open.
- A draft pull request has a React Native example built on Linux. It has no Expo modules, Hermes, New Architecture or Fast Refresh [45].

**Does the 2.0 beta change that?** Not yet. It builds `.xcodeproj` and `.xcworkspace`, including on Linux, but the author lists gaps there: asset catalogs, app intents and storyboards [46]. Beta 5 then added asset and string catalogs [43]. The branch says it is experimental with no stability guarantees [47]. An Xcode project from KMP, Flutter or React Native also runs that framework's own build steps. I found no evidence that these work under xtool on Linux.

**Can it sign and install an IPA built elsewhere?** Yes, by design.

- `xtool install <path>` takes "a custom app/ipa", unpacks it, signs it for the connected iPhone, and installs it [48][49].
- It needs a saved login (`xtool auth`) but does not load the SDK, so this path avoids `Xcode.xip`. `xtool setup` is login plus SDK [50].
- It may ask to revoke existing development certificates [51].
- I read the code but did not test it with a cloud-built IPA.

**Free or paid account?**

| | Free Apple account | Paid Developer Program |
|---|---|---|
| xtool login | Password, through **private Apple APIs**; the docs suggest a throwaway Apple ID [52] | API key, through the public API; recommended by the docs [52] |
| App lifetime | Profile expires after 7 days, then reinstall [53] | Not limited to 7 days |
| Limits | 3 devices, 10 App IDs, 3 apps per device [53] | 100 iPhones a year [54] |
| TestFlight and App Store | No | Yes |

**Can it submit to TestFlight or the App Store?** Not in a release. The request is open, and so is the pull request for distribution signing. One user reports a Linux build reaching TestFlight with a fork that merges several unmerged changes [55][56].

**How does it get the SDK?** You download `Xcode.xip` from Apple, accepting its licence, and xtool extracts the iOS SDK from it [52]. The download is legitimate. Using the SDK on Linux is what the licence prohibits.

### Role for each stack

| Stack | Building | Installing a cloud-built IPA |
|---|---|---|
| KMP | None | Useful: test on your own iPhone without paying Apple |
| Flutter | None | Useful, same reason. Use a release or profile build; I did not check whether a debug build runs standalone |
| React Native (Expo) | None in practice | Marginal: with the paid account, EAS already installs by QR code. EAS needs that account for iPhone builds [22], so a free route means building the IPA in GitHub Actions |

### xcross, the closest variant

[xcross](https://github.com/arxdeus/xcross) began as a wrapper around xtool [44] and targets Flutter and Compose Multiplatform. It claims hot reload for Flutter on a real iPhone from Linux, plus TestFlight upload [39]. Reasons not to depend on it:

- It breaches the SDK licence, as above.
- For KMP it patches three classes inside the Kotlin compiler to enable Apple targets on Linux [57].
- The repo dates from July 2026 and had 280 stars when checked. Its distribution page still calls TestFlight signing "unreleased" and tested only against simulated Apple responses [58].
- React Native support is an open request [59].

## Testing on a real iPhone

| Route | Paid account? | Good for |
|---|---|---|
| **TestFlight** | Yes | Friends. Up to 100 internal testers and 10,000 external; no device registration. The first external build needs Apple's approval [60] |
| **Ad hoc link** (EAS internal distribution) | Yes | You and a few people. Each iPhone is registered, up to 100 a year [54], and adding one means a new build or re-signing [61] |
| **Free account + xtool** | No | Only your own iPhone, renewed every 7 days, against the literal terms |
| **App Store** | Yes | Public release |

- Ad hoc and other locally installed builds need Developer Mode on the iPhone; TestFlight does not [62].
- Without the paid programme you may not give the app to other people: Apple requires the Developer Program agreement for third-party use [23].
- Installing from your own website in the EU is not a shortcut. One qualifying route needs two years of membership and over a million installs in a year [63].

You still need access to a physical iPhone. No option here replaces one for camera testing, and Expo Simulators states it has no physical device access [37].

## Debugging iOS-only problems from Linux

1. **App logic.** React Native: React Native DevTools gives console, breakpoints, network and memory [64]. Flutter and KMP have no vendor-supported equivalent for an iPhone attached to Linux, so reproduce on Android and rely on logs.
2. **Device logs and crashes.** `pymobiledevice3` runs on Linux and reads live logs and crash reports over USB [65]. It is a third-party tool.
3. **Tester crashes.** App Store Connect shows TestFlight crash feedback and lets you download the report [66]. Keep each build's dSYM files, or native crashes will be hard to read.
4. **Layout and simulator bugs.** Expo Simulators, or SSH/VNC into a running Codemagic build machine, which has Xcode and simulators [67].
5. **Native crashes that resist all this.** Rent a Mac for 24 hours. A remote Mac cannot see an iPhone plugged into your Linux machine by USB, so expect simulator-only debugging. A camera bug that appears only on a device stays slow: add logs, rebuild, reinstall.

Item 5 is the main remaining risk. It grows with the amount of custom native iOS code, which is highest for KMP because camera and recognition are written per platform.

## Affects other decisions

- **Google as the only login blocks the App Store release.** Guideline 4.8 says an app using Google Sign-In for the main account must also offer an equivalent login that limits data to name and email, lets users hide their email, and does not track them for advertising without consent [68]. Sign in with Apple is the usual answer. Google-only is fine for Android v1 if accounts allow a second provider later.
- **Account deletion** inside the app is required if users can create accounts [68].

## Not verified

- No build, signature or install was tested with any tool.
- Accuracy of any recognition library on real cards.
- Current MacinCloud prices, and Scaleway's price from its own page.
- Xcode Cloud setup without a local Mac.
- Whether Apple enforces its terms against users of xtool or xcross. I found no evidence either way.

## Sources

1. <https://blog.jetbrains.com/kotlin/2025/05/compose-multiplatform-1-8-0-released-compose-multiplatform-for-ios-is-stable-and-production-ready/>
2. <https://docs.flutter.dev/deployment/ios>
3. <https://docs.expo.dev/submit/ios/>
4. <https://kotlinlang.org/docs/native-platform-libs.html>
5. <https://pub.dev/packages/camera>
6. <https://docs.expo.dev/versions/latest/sdk/camera/>
7. <https://github.com/mrousavy/react-native-vision-camera>
8. <https://kotlinlang.org/docs/multiplatform/multiplatform-spm-import.html>
9. <https://github.com/flutter-ml/google_ml_kit_flutter/tree/master/packages/google_mlkit_text_recognition>
10. <https://www.npmjs.com/package/rn-mlkit-ocr>
11. <https://www.npmjs.com/package/react-native-executorch>
12. <https://developer.android.com/kotlin/multiplatform/room>
13. <https://sqldelight.github.io/sqldelight/latest/>
14. <https://drift.simonbinder.eu/platforms/>
15. <https://docs.expo.dev/versions/latest/sdk/sqlite/>
16. <https://supabase.com/docs/guides/api/rest/client-libs>
17. <https://github.com/supabase/supabase-kt>
18. <https://docs.expo.dev/guides/using-supabase/>
19. <https://kotlinlang.org/docs/native-target-support.html>
20. <https://docs.flutter.dev/platform-integration/ios/setup>
21. <https://docs.expo.dev/build/introduction/>
22. <https://docs.expo.dev/develop/development-builds/create-a-build/>
23. Xcode and Apple SDKs Agreement, sections 2.2, 2.4, 2.5 and 2.7: <https://www.apple.com/legal/sla/docs/xcode.pdf>
24. <https://docs.expo.dev/eas/simulators/how-to/work-without-a-mac/>
25. <https://docs.expo.dev/submit/ios/>
26. <https://developer.apple.com/help/app-store-connect/manage-builds/upload-builds/> and <https://developer.apple.com/documentation/appstoreconnectapi/build-uploads>
27. <https://developer.apple.com/support/upcoming-requirements/>
28. macOS Tahoe licence, sections 2 and 3: <https://www.apple.com/legal/sla/docs/macOSTahoe.pdf>
29. <https://expo.dev/pricing>
30. <https://docs.github.com/en/actions/reference/runners/github-hosted-runners>
31. <https://docs.github.com/en/billing/concepts/product-billing/github-actions>
32. <https://docs.codemagic.io/billing/pricing/>; KMP guide: <https://docs.codemagic.io/yaml-quick-start/building-a-kmm-app/>
33. <https://developer.apple.com/xcode-cloud/>
34. <https://github.com/scaleway/docs-content/blob/main/pages/apple-silicon/faq.mdx>; price seen in search results for <https://www.scaleway.com/en/pricing/apple-silicon/>
35. <https://aws.amazon.com/ec2/instance-types/mac/>
36. <https://docs.github.com/en/site-policy/github-terms/github-terms-for-additional-products-and-features>
37. <https://docs.expo.dev/eas/simulators/works-with/overview/> and <https://docs.expo.dev/eas/simulators/introduction/>
38. <https://docs.expo.dev/eas/simulators/reference/usage-and-billing/>
39. <https://github.com/arxdeus/xcross>
40. <https://sideloadly.io/>; see also <https://faq.altstore.io/> and <https://docs.sidestore.io/docs/faq>
41. Apple Developer Program License Agreement, sections 2.1 and following: <https://developer.apple.com/support/terms/apple-developer-program-license-agreement/>
42. <https://developer.apple.com/documentation/appstoreconnectapi>
43. <https://github.com/xtool-org/xtool/releases>
44. <https://github.com/xtool-org/xtool/issues/28>
45. <https://github.com/xtool-org/xtool/pull/411>
46. <https://github.com/xtool-org/xtool/pull/449>
47. <https://github.com/xtool-org/xtool/blob/pre/2.x/README.md>
48. <https://github.com/xtool-org/xtool/blob/6aa880a5d767e75980f0cb7e12d02625f45809f5/Sources/XToolSupport/InstallCommand.swift>
49. <https://github.com/xtool-org/xtool/blob/6aa880a5d767e75980f0cb7e12d02625f45809f5/Sources/XKit/Integration/IntegratedInstaller.swift>
50. <https://github.com/xtool-org/xtool/blob/6aa880a5d767e75980f0cb7e12d02625f45809f5/Sources/XToolSupport/SetupCommand.swift>
51. <https://github.com/xtool-org/xtool/blob/6aa880a5d767e75980f0cb7e12d02625f45809f5/Sources/XKit/DeveloperServices/Certificates/DeveloperServicesFetchCertificateOperation.swift>
52. <https://xtool.sh/documentation/xtooldocs/installation-linux>
53. <https://developer.apple.com/help/account/basics/about-your-developer-account>
54. <https://developer.apple.com/help/account/devices/devices-overview/>
55. <https://github.com/xtool-org/xtool/issues/117>
56. <https://github.com/xtool-org/xtool/pull/326>
57. <https://github.com/arxdeus/xcross/blob/main/docs/kotlin-native.md>
58. <https://github.com/arxdeus/xcross/blob/main/docs/distribution.md>
59. <https://github.com/arxdeus/xcross/issues/21>
60. <https://developer.apple.com/testflight/>
61. <https://docs.expo.dev/build/internal-distribution/>
62. <https://developer.apple.com/documentation/xcode/enabling-developer-mode-on-a-device>
63. <https://developer.apple.com/support/web-distribution-eu/>
64. <https://docs.expo.dev/debugging/tools/>
65. <https://github.com/doronz88/pymobiledevice3>
66. <https://developer.apple.com/help/app-store-connect/test-a-beta-version/view-tester-feedback/>
67. <https://docs.codemagic.io/troubleshooting/accessing-builder-machine-via-ssh/>
68. App Review Guidelines 4.8 and 5.1.1(v): <https://developer.apple.com/app-store/review/guidelines/>

The 99 USD yearly fee is stated at <https://developer.apple.com/programs/enroll/>.
