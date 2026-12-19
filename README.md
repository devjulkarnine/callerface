# CallerFace

An open source caller ID app for Android that combines the two things Truecaller
and Eyecon do well, without either company's closed data or ads.

- **Truecaller half** — live caller ID, spam and scam verdicts, crowd sourced
  blocking, call screening, a blocklist and a reverse number search.
- **Eyecon half** — a visual identity for every number: a real photo when one is
  known, a generated avatar when one is not, and the source of every piece of
  information shown.

Everything runs on your phone. No account is required to look numbers up. No
address book is uploaded anywhere.

---

## What it does

| Feature | Where |
| --- | --- |
| Reverse number search with name, photo, verdict, carrier and location | Search tab |
| Live caller card as the phone rings | `CallScreeningService` |
| Spam, scam, harassment verdicts from multiple sources | Merged in `IdentityMerger` |
| Blocklist with exact numbers and regex rules | Blocklist tab |
| Contact mirroring with generated avatars | Contacts tab |
| Source health, with a circuit breaker per backend | Settings tab |
| Photo lookup for numbers no directory knows | Root media source |

---

## Lookup sources

The app never depends on one service. Every source is independent, and a dead one
is skipped rather than allowed to break the lookup.

| Source | Credential | Gives | Notes |
| --- | --- | --- | --- |
| **SkipCalls** | none | verdict + category | The most reliable of the free services. No name. |
| **Tellows** | none (public partner key) | name, business category, address, carrier, score | Rate limits scrapers, so results are cached and calls are spaced out. |
| **Me** | your own account | name + **profile photo** + spam flag + verification badge | Link your own number once in Settings. |
| **Truecaller** | your own installation id | name, carrier, spam score, fraud flag, tags | Speaks the app's own protocol. See below. |
| **Eyecon** | your own client id | name + **profile photo** + spam level | Speaks the app's own protocol. See below. |
| **Eyecon via RapidAPI** | your RapidAPI key | name + **Facebook photo** + spam flag | Paid tier, no reverse engineering needed. |
| **Device media** | root | **profile photo** of any number | Reads messenger media off disk. No network, no rate limit, no third party. |

### The Truecaller and Eyecon protocols

Both apps were studied at the protocol level, and CallerFace speaks the same
requests they do.

**Truecaller** — the app's search client calls:

```http
GET https://search5.truecaller.com/v2/search
    ?q=%2B<e164 digits>
    &countryCode=<ISO2>
    &type=2
    &encoding=json
Accept: application/json
Authorization: Bearer <installationId>
```

* `q` carries the number **with** a leading `+`.
* `type=2` is caller ID; `type=4` is the wider global search.
* `encoding=json` is added by the app's own auth interceptor.
* The host is regional: `search5`, `search5-eu`, or `search5-noneu`.
* The bearer value is the account's **`installationId`** — a server issued
  identifier that lives about 72 hours. It cannot be derived from anything on the
  device, so it is copied from the signed-in app. There is no leaked key that
  works, and the public ones that circulate return `45101 Unavailable for legal
  reasons`.

**Eyecon** — the app's own network layer calls:

```http
GET https://api.eyecon-app.com/app/getnames.jsp
    ?cli=<e164 digits>
    &lang=en
    &is_callerid=true
    &is_ic=false
    &apsversion=<app version>
    &requestApi=okHttp
    &source=callerid-web
Accept: application/json
e-auth:   <client id>
e-auth-c: <checksum>
e-auth-k: PgdtSBeR0MumR7fO
e-auth-v: e1
```

* `e-auth-c` is a checksum the app computes over its own client id: for each
  dash separated segment, add the numeric value of its first character, where
  `a` to `f` count as 10 to 15.
* The **photo** endpoint is separate and returns an image rather than JSON:

```http
GET https://api.eyecon-app.com/app/pic
    ?cli=<e164 digits>&is_callerid=true&size=big&type=0&cancelfresh=0&cv=<version>
```

Both credentials belong to the account holder. The app can therefore look up
names for whoever signs in, and nobody else. Nothing is cracked, no premium
tier is bypassed, and no third party's address book is touched.

### Linking Me (name + photo, no cost)

1. Open Settings, enter your own number in international format.
2. Tap **Get an activation code**.
3. Send `Connectme` to the WhatsApp number the app shows, or start its Telegram bot.
4. Paste the six digit code back and tap **Verify**.

The token belongs to your number. Nothing about your contacts is sent anywhere.

### Linking Truecaller or Eyecon

Both need a credential that only the signed-in app can produce.

**Truecaller** — the installation id lives in the app's own storage:

```bash
adb shell run-as com.truecaller cat shared_prefs/account.xml
# <string name="installationId"><value>…</value></string>
```

Paste it into Settings. It expires after roughly 72 hours, so paste a fresh one
when it stops working.

**Eyecon** — the client id is the `e-auth` value the signed-in app sends. Take it
from a request the app makes, or from its own storage. The matching `e-auth-c`
checksum is computed by the app automatically.

Both are stored in the app's private DataStore, excluded from backups, and never
written to logs.

### Root media source

On a rooted device the app reads profile pictures straight off the disk. This is
the only path that produces a photo for a number that no directory service knows
about, and it needs no network at all.

Each messenger stores pictures differently, so each one has its own resolver:

| App | How it finds the picture |
| --- | --- |
| **WhatsApp** | Pictures named after the number under a `Profile Pictures` folder, in both the full and the national form. Newer versions key the picture by a row id, so the contacts database is copied out with root and read to map the number back. |
| **Telegram** | The account database's `users` table holds a photo file name that lives in the public Telegram images folder. The number is matched on its trailing digits, because Telegram stores phones without a country code. |
| **Signal** | Pictures under the app's private `media/profile` folder, found by file name. |
| **Viber** | Pictures under the app's private `media/Profile Pictures` folder. |

The shell layer is bounded on every call: a `su` binary that waits for a prompt,
or a root manager that never answers, cannot stall the caller card. The database
copy is cached for thirty minutes so a lookup does not thrash the storage.

Settings shows whether root was detected and how much photo cache is stored.

---

## How the merge works

Each source answers with what it knows. The merger then applies fixed rules:

1. A name from a higher trust source wins. Trust order: your contacts → a
   registered user → a verified business → a directory → a community label.
2. A photo from any source is kept; the higher trust one wins.
3. The strongest spam verdict wins. `UNKNOWN` never overrides a real verdict.
4. Report counts add up.

The card shows where every piece of information came from, so a scraped guess is
never presented as a fact.

### Failure is not "clean"

This is the single most important rule in the app. A lookup that fails is reported
as a failure, never as "this number is safe". Each source has a circuit breaker:
after three consecutive failures it is skipped for five minutes, then one probe is
allowed through. The Settings tab shows the live state of every source.

---

## Build

```bash
./gradlew :app:assembleDebug        # debug APK
./gradlew :app:assembleRelease      # minified release APK
./gradlew :app:testDebugUnitTest    # unit tests
./gradlew :app:testDebugUnitTest --tests '*LiveSourceTest*'   # tests against the real services
```

Requirements: JDK 17, Android SDK with platform 36.

The release build is signed with the debug key so it installs without extra setup.
Replace the signing config in `app/build.gradle.kts` before publishing.

---

## Architecture

```
core/
  model/        CallerIdentity, LookupOutcome, LookupSource
  lookup/       LookupEngine, IdentityMerger, SourceHealthMonitor
  block/        BlockEngine, ScreeningDecision
  root/         RootShell, MessengerProfileResolver
  util/         PhoneNumbers
data/
  source/       One class per lookup backend and per messenger resolver
  remote/       HttpGateway, the only place HTTP happens
  photo/        PhotoStore, the on disk photo cache
  db/           Room: cache, block rules, call events, contacts
  repo/         LookupRepository, ContactRepository
  prefs/        SettingsStore
phone/
  CallScreeningService, CallResponseCompat
  ui/           CallerCardNotifier
ui/
  lookup/ contacts/ block/ settings/ components/ theme/ SetupBanner
```

Two rules hold the design together:

- **The network is never on the critical path.** The screening decision is made
  from local rules inside the platform callback; the network only enriches the
  card afterwards.
- **A source can never lie.** Not-found, failed and timed-out are three different
  outcomes, and they stay different all the way to the screen.

---

## Permissions

| Permission | Why |
| --- | --- |
| `READ_PHONE_STATE`, `READ_CALL_LOG` | See the incoming number |
| `POST_NOTIFICATIONS` | Show the caller card |
| `READ_CONTACTS` | Tell your contacts apart from strangers |
| `INTERNET` | Look numbers up |
| `MANAGE_OWN_CALLS`, `ANSWER_PHONE_CALLS` | Block calls before they ring |

Caller ID needs the **Caller ID & spam** role. Android grants it here:

```bash
adb shell cmd role add-role-holder android.app.role.CALL_SCREENING app.callerface
```

---

## License

Apache 2.0. See `LICENSE`.
