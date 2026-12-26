# What Google Play and the law ask of Communities

Research for [issue #109](https://github.com/Vukio-dev/Mazzo/issues/109). Checked on 2026-12-26. This is not legal advice: what needs a lawyer is under [Unclear](#unclear).

**Read** means that the linked text says it. **Inferred** means that it is our reading of that text applied to Mazzo.

## Conclusion

Private groups that show only names and card lists are not exempt. Google Play's rules on user-generated content (UGC) cover them, and so does the GDPR. The smallest set that complies:

1. **Terms of use**, on a page apart from the privacy policy, accepted before a player can create anything others see. They cannot be skipped.
2. **Report** a player or a Community, from inside the app.
3. **Block** a player, from inside the app.
4. **Someone who answers the reports**: the maintainer, able to remove a name or a Community and to suspend an account.
5. **A notice before creating or joining** that says exactly what the other members will see.
6. **Privacy policy, Data safety and content rating** updated before the release.

Neither chat filters, nor identity checks, nor an age check are required by what was read.

**Two of these are missing without Communities.** Friends already see each other's display name, which is free text of up to 40 characters, and the Collection. Play's definition has no exception for Friends, so points 1 to 4 apply to the version about to be published (inferred). The app also has no link to the privacy policy, which Play requires. See [Before the first release](#before-the-first-release).

## Required by Google Play

| Rule, as read | What it means for Mazzo (inferred) |
|---|---|
| UGC is "content that users contribute to an app, and which is visible to or accessible by **at least a subset of the app's users**" ([policy][ugc]) | Display names, Community names, Spares and Card requests are UGC. Being private does not matter |
| It applies to "any app that hosts UGC, **whether a small fraction or the whole app itself**" ([guidance][ugc2]) | Being a tool for collections does not matter either |
| The app "requires users accept the app's terms of use and/or user policy **before users can create or upload UGC**" ([policy][ugc]). "This process cannot be skipped by the user", and the terms are "separate from your Privacy Policy" ([guidance][ugc2]) | One step at sign-in, before the player chooses a name. Accounts that already exist need it too |
| The terms define "objectionable content and behaviors" and prohibit them ([policy][ugc]) | Offensive names, impersonation, harassment, anything sexual or that endangers minors, and scams |
| Moderation includes "an **in-app system for reporting and blocking** objectionable UGC and users, and taking action against UGC or users where appropriate" ([policy][ugc]) | Report and block on each member; report on the Community |
| "UGC features that enable **1:1 user interaction with specific users** (for example, direct messaging, tagging, mentioning, etc.) must provide an in-app functionality for **blocking users**" ([policy][ugc]) | A Card request is that kind of interaction. Blocking has to stop them |
| Apps with "a specified set of users through means such as user verification or offline registration (…a specific school or company…)" must let users "report content and users" ([policy][ugc]) | The lightest case, but it does not fit: anyone can install Mazzo. Even it needs reports |
| "Appropriate actions are taken on reported users or content **in a timely manner**" ([guidance][ugc2]) | No number of days is given. An app that "continually" ignores complaints is a listed violation |
| If features change the answers, "you **must submit a new content rating questionnaire**" ([policy][rating]) | Answer it again for 1.1.0: users who do not know each other can interact and share content |
| Data safety must match the privacy policy ([policy][userdata]) | See the next section |

The guidance also asks that report and block be "readily accessible" and advises "separate and clearly-labeled functions" for each.

Expelling is not a replacement for either: only the creator can do it, and it does not protect a member from the creator (inferred).

### Data safety

- "Other user-generated content" covers "any other user-generated content not listed here", and "Contacts" covers "social graph information" ([form][safety]). Both are already declared. Their descriptions in `docs/play-store.md` must add Communities, Card requests, blocks and reports (inferred).
- "Other in-app messages" covers "any other types of messages. For example, instant messages or chat content" ([form][safety]). A Card request **without free text** fits better under user-generated content. With a note written by the player, declare messages (inferred).
- "Not shared" can stay. A transfer need not be declared if it is "based on a specific user-initiated action, where the user **reasonably expects** the data to be shared" ([form][safety]). That depends on the notice before joining (inferred).

### What does not apply

- **Child Safety Standards**, with published standards and a named contact: only for "Anonymous and Random Chat apps, and apps in the Social and Dating categories", and a Social app is one "that declares itself as a 'Social' app in Play Console" ([guidance][childsafety]). **Keep the category Tools.** The general ban on endangering children applies to every app ([policy][childendanger]).
- **Families policy**: only if the target audience includes children ([target audience][target]). The declared 16 and over keeps it out (inferred).
- **Blocking minors**: only for gambling, dating, random chat and anonymous chat as the core of the app ([policies in force since 9 December 2026][dpp]).

## Required by data protection law

### Does it apply to a free app made by one person?

Yes. The exemption is for "a natural person in the course of a **purely personal or household activity**" ([GDPR][gdpr], art. 2(2)(c)), and recital 18 adds: "However, this Regulation applies to controllers or processors which **provide the means** for processing personal data for such personal or household activities". The players may be exempt; whoever runs Mazzo is not (inferred, but the recital is close to literal).

### What it asks of Communities

- **Nothing visible without an act of the player.** "By default personal data are **not made accessible without the individual's intervention to an indefinite number of natural persons**" (art. 25(2)). So nobody is put in a Community by someone else, and joining comes after the notice (inferred).
- **Only what is needed.** Data must be "limited to what is necessary" (art. 5(1)(c)). Name, Avatar and unkept Spares fits that. Decks, the whole Collection, email, Friend code and Google's picture must not reach other members, **nor travel to their phones** (inferred).
- **Information, "at the time when personal data are obtained"** (art. 13): among others, purposes **and legal basis**, recipients, how long data is kept, rights, and the right to complain to the authority. In Spain it can go in two layers, with the basics in the app and a link to the rest ([LOPDGDD][lopd], art. 11). The AEPD wants the policy "tanto en la propia aplicación como en la tienda", at most two taps away if possible ([technical note][aepd-apps]).
- **A legal basis** (art. 6). For what a member asks Mazzo to do, "performance of a contract", the terms, looks like the natural one. For blocks and reports, "legitimate interests" (inferred). Consent is possible, but would have to be asked for and withdrawn separately.
- **Erasure** (art. 17). Deleting the account must also delete memberships, Card requests and blocks made. Leaving a Community must hide the player's Spares at once (inferred). If a report is kept after deletion, the policy must say why and for how long.
- **Security** (art. 5(1)(f)). Friend codes have five characters after `MZ-`, and `supabase/migrations/20261224120000_friends.sql` notes that a player could try them all and that tries should be limited "if Mazzo ever leaves the small group it is for". Google Play is that moment. A Community code that shows a list of members needs to be long, replaceable, or limited in tries (inferred).
- **A record of processing** (art. 30). The exemption for fewer than 250 employees does not cover processing that "is not occasional". A one-page internal note is enough (inferred).
- **Personal data breaches** go to the authority within 72 hours, unless a risk is unlikely (art. 33).

An impact assessment does not look compulsory. The AEPD expects one "en la mayoría de los casos" when two criteria of [its list][aepd-dpia] are met, and Mazzo does not clearly meet two: it does not profile, track or handle special categories, and is not for people under 14 (inferred).

### Minors

- The GDPR sets consent at 16 and lets each country go down to 13 (art. 8). **Spain sets 14**: "únicamente podrá fundarse en su consentimiento cuando sea mayor de catorce años" ([LOPDGDD][lopd], art. 7, in the BOE's consolidated text, last updated on 27 December 2025).
- **The declared 16 and over is therefore enough in every EU country** (inferred). Say it in the terms as well. A target age in Play is a declaration and does not stop anyone younger from installing it.
- Article 8 only governs consent. With another legal basis, a minor's interests still weigh more: legitimate interests give way "in particular where the data subject is a child" (art. 6(1)(f)).
- LOPDGDD art. 92 asks anyone whose activities involve minors to protect their best interests when publishing their data, and asks for consent when it happens through "servicios de redes sociales o servicios equivalentes". Whether a Community is one is unclear.
- **This may change.** A bill to raise the age from 14 to 16 was [sent to Congress in April 2025][bill]. No sign of its approval was found, and the LOPDGDD still says 14. Congress's website refused the automated reading, so its current state was not checked. At 16 and over, Mazzo would already meet the new age (inferred).

## The Digital Services Act

**Does it apply?** It covers services "normally provided for remuneration" ([DSA][dsa], recital 5). Spain's LSSI also covers free ones "en la medida en que constituyan una actividad económica para el prestador" ([LSSI][lssi], annex). Mazzo has no ads, sales or income, so there is a good argument that neither applies, but no source read settles it. The table is what applies **if it does**; it costs little beyond what Play already asks.

| Obligation | Small-company exemption? |
|---|---|
| A public contact for users, not only automated (art. 12), and one for authorities (art. 11) | No |
| Terms that explain the restrictions and the moderation, and notice of significant changes (art. 14) | No |
| A way for "any individual or entity" to report illegal content electronically, confirming receipt and telling them the decision (art. 16) | No |
| A statement of reasons to whoever has content removed or the account suspended (art. 17) | No |
| Telling the police of a suspected crime that threatens someone's life or safety (art. 18) | No |
| Annual moderation report (art. 15) | Yes, micro and small |
| Extra duties of "online platforms", such as internal appeals and protection of minors (section 3, art. 28 included) | Yes, except art. 24(3): user numbers if asked |

A micro-enterprise is one with fewer than 10 people and up to 2 million euros ([Recommendation 2003/361][sme]).

There is no duty to monitor everything (art. 8). A host is not liable for what it does not know about, if it "acts expeditiously" once it does (art. 6).

**How players join decides whether a Community is public.** Recital 14: information in a group counts as disseminated to the public "only where recipients of the service seeking to access the information are **automatically registered or admitted without a human decision** or selection of whom to grant access".

- If **the creator approves** each member, it is clearly a closed group.
- If **the link lets anyone in**, a link posted on the internet makes it look like a public group, and Mazzo like an "online platform". Handing the link to chosen people may count as that human decision, but the text does not say so (inferred). Today the small-company exemption would cover most of the difference.

## Smallest set of features

### Required

| Feature | Asked by |
|---|---|
| Terms, accepted once at sign-in, and links to them and to the privacy policy inside the app | Play; GDPR art. 13 |
| "Report" on a member, a Community and a Card request, with a reason. It is stored on the server and reaches the maintainer | Play; DSA art. 16 |
| "Block" on a member. Neither sees the other's Spares nor can send Card or Friend requests, in any Community | Play. The exact effects are inferred |
| A way for the maintainer to remove a name, close a Community and suspend an account. SQL is enough: no screen is required | Play; DSA arts. 6 and 17 |
| Before creating or joining: "The members will see your name, your Avatar and your Spares that are not Kept", also those who join later | GDPR arts. 13 and 25; Play |
| Leaving at any time, with immediate effect | GDPR art. 25 (inferred) |
| Account deletion that covers all of the above | Play; GDPR art. 17 |
| No Friend code, email, Collection or Deck in what the server sends to members | GDPR art. 5 |

A report by email alone is a risk: it leaves the app, and the policy asks for "an in-app system" (inferred).

### Advisable

- **The creator approves who joins.** It settles recital 14, protects minors and makes a leaked link harmless.
- A link that can be replaced, and a limit of members.
- **No free text in Card requests**, and no description or picture of a Community. The only texts to moderate are then two names. This is the cheapest measure of all.
- A limit on pending Card requests per player, against harassment.
- Offering to block after reporting, and not telling the blocked player.
- A template for the decision on a report and for the statement of reasons, and a deadline of our own, such as 7 days.

### Not needed

Chat moderation, word filters, identity checks, an age screen, a data protection officer or a transparency report. Nothing read requires them for this design (inferred).

## Before the first release

These do not wait for Communities (inferred from the rules above and from the code on `main` at `f1ecf6b`):

1. **A link to the privacy policy inside the app.** Play asks for it "in both the app's store listing and within the app itself" ([User Data][userdata]). A search of the app's code and texts found none.
2. **Terms, report and block for Friends.** A Friend sees a name in free text, and anyone with the code can send a request. Play could reject the app or ask for this in the review.
3. **The privacy policy.** It still says that Mazzo is for "a small group of friends". It lacks the legal basis, the minimum age, most of the rights and the right to complain to the AEPD. Art. 13 asks for all of them except the age.
4. **Where to publish.** Outside the EU, other laws on minors appear. Play already verifies ages and gives age ranges to apps in Texas, and will do it on a mandatory basis in Brazil and California [from January 2027][regional]. It says of the US laws that "it is your responsibility to determine whether and how these laws apply to your app" ([US states][us]). Publishing only in the EU, or only in Spain, avoids that research.

## Unclear

For a lawyer, or for Google:

1. Whether a free app without income is an "information society service". It decides whether the DSA applies, and also LSSI art. 10, which asks for the provider's **name, address, email and tax number** in public.
2. Whether a link shared by hand counts as "a human decision" in recital 14. Approval by the creator avoids the question.
3. Whether a contract, the terms, is a valid legal basis for players aged 16 and 17, and whether LOPDGDD art. 92 asks for their consent as well.
4. Whether Play's reviewers see Friends alone as UGC. The definition says yes, but only a review confirms it.
5. How the content rating changes. The questionnaire is only seen inside Play Console.

## What was read, and what was not

- Read, at least in the parts that apply: every page linked here except the bill. The GDPR and the DSA were read in English in the EU Publications Office's copies of the original texts, because EUR-Lex did not respond. Later amendments were not checked. Recommendation 2003/361, the LOPDGDD and the LSSI were read in Spanish in the BOE.
- The bill's date comes from a search result that cites the official gazette, not from the document itself.
- Not read: court rulings, AEPD sanctions and the laws of other countries.

[ugc]: https://support.google.com/googleplay/android-developer/answer/9876937?hl=en
[ugc2]: https://support.google.com/googleplay/android-developer/answer/12923286?hl=en
[rating]: https://support.google.com/googleplay/android-developer/answer/9898843?hl=en
[userdata]: https://support.google.com/googleplay/android-developer/answer/10144311?hl=en
[safety]: https://support.google.com/googleplay/android-developer/answer/10787469?hl=en
[childsafety]: https://support.google.com/googleplay/android-developer/answer/14747720?hl=en
[childendanger]: https://support.google.com/googleplay/android-developer/answer/9878809?hl=en
[target]: https://support.google.com/googleplay/android-developer/answer/9867159?hl=en
[dpp]: https://support.google.com/googleplay/android-developer/answer/18977446?hl=en
[us]: https://support.google.com/googleplay/android-developer/answer/16569691?hl=en
[regional]: https://developer.android.com/distribute/age-appropriate-experiences/regional-protections
[gdpr]: https://eur-lex.europa.eu/eli/reg/2016/679/oj/eng
[dsa]: https://eur-lex.europa.eu/eli/reg/2022/2065/oj/eng
[sme]: https://www.boe.es/buscar/doc.php?id=DOUE-L-2003-80730
[lopd]: https://www.boe.es/buscar/act.php?id=BOE-A-2018-16673
[lssi]: https://www.boe.es/buscar/act.php?id=BOE-A-2002-13758
[aepd-apps]: https://www.aepd.es/guias/nota-tecnica-apps-moviles.pdf
[aepd-dpia]: https://www.aepd.es/documento/listas-dpia-es-35-4.pdf
[bill]: https://www.congreso.es/public_oficiales/L15/CONG/BOCG/A/BOCG-15-A-52-1.PDF
