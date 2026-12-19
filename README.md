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

| Source | Key needed | Gives | Notes |
| --- | --- | --- | --- |
| **SkipCalls** | none | verdict + category | The most reliable of the free services. No name. |
| **Tellows** | none (public partner key) | name, business category, address, carrier, score | Rate limits scrapers, so results are cached and calls are spaced out. |
| **Me** | your own account | name + **profile photo** + spam flag + verification badge | Link your own number once in Settings. |
| **Eyecon (RapidAPI)** | your RapidAPI key | name + **Facebook profile picture** + spam flag | Optional, paid tier. |
| **Device media** | root | **profile photo** of any number | Reads messenger media off disk. No network, no rate limit, no third party. |

### Linking Me (name + photo, no cost)

1. Open Settings, enter your own number in international format.
2. Tap **Get an activation code**.
3. Send `Connectme` to the WhatsApp number the app shows, or start its Telegram bot.
4. Paste the six digit code back and tap **Verify**.

The token belongs to your number. Nothing about your contacts is sent anywhere.

### Root media source

On a rooted device the app looks for profile pictures in the messenger apps' media
folders. This is the only path that produces a photo for a number that no directory
service knows about, and it needs no network at all.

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
  util/         PhoneNumbers
data/
  source/       One class per lookup backend
  remote/       HttpGateway, the only place HTTP happens
  db/           Room: cache, block rules, call events, contacts
  repo/         LookupRepository, ContactRepository
  prefs/        SettingsStore
phone/
  CallScreeningService, CallResponseCompat
  ui/           CallerCardNotifier
ui/
  lookup/ contacts/ block/ settings/ components/ theme/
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
