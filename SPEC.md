# Snoozemo

**Status:** Draft for review · **Date:** 2026-08-11 · **Platform:** Android (Pixel first, Samsung supported)
**Application ID:** `app.snoozemo`

This is the product and architecture spec: what Snoozemo does and *why* each design was
chosen. The phased plan and the hardware-verification list are in `TODO.md` (§15);
engineering conventions are in `AGENTS.md`. Nothing here is built yet.

Snoozemo puts the phone into Do Not Disturb **until you leave where you are right now**. One tap on a
Quick Settings tile arms it; walking away disarms it. No timers to guess at, no remembering to turn
DND back off.

---

## 1. Goals and non-goals

### Goals

1. **One tap to arm.** From the Quick Settings shade, with the phone possibly locked, in under a
   second, with zero prior configuration.
2. **Automatic release on departure.** DND ends when you actually leave, detected from Wi-Fi
   association plus location, without the user thinking about it.
3. **Never silently strand the user.** A hard maximum duration and an unmistakable "you are snoozed"
   affordance, so a failed sensor can't silence the phone indefinitely.
4. **Distributable on Google Play**, accepting that this means passing a background-location
   declaration (§3). A fully-functional sideload build that needs no restricted permissions once
   stood as the fallback if that declaration failed; it was accepted (§3.5), so that sideload
   fallback was retired (§3.4).
5. **Both Pixel and Samsung One UI, in that order.** Samsung is a real target, not a maybe — but
   Pixel and Play distribution lead the sequence. Where the two conflict, Pixel wins; where they
   don't, nothing should be built in a way that makes One UI support harder later.

### Non-goals (v1)

- Scheduled DND. The OS already does this well; Snoozemo is the *ad-hoc, place-scoped* case it does
  badly. The calendar is read only to offer an end time on the ongoing notification (§4.3) — the app
  never triggers itself from your calendar. Nothing watches it: no observer, no sync adapter, no
  background job, and a time already chosen does not move when the meeting does.
- Cross-device sync or accounts. Nothing about a snooze, a place, or the user's settings leaves
  the phone. The app does declare `INTERNET`, for crash reporting and Firebase
  Analytics, both behind one consent the user has to give first (§12).
- Wear OS, tablets, foldable-specific UI.
- Automatic *arming* on arrival at a place (geofence enter). Deliberately deferred — see §14.

### The one-sentence product

> Silence your phone until you leave or your meeting ends.

---

## 2. Key decisions, and why

| # | Decision | Rationale |
|---|---|---|
| D1 | Control DND via **`AutomaticZenRule`**, never `setInterruptionFilter` | Required for apps targeting Android 15+; also composes correctly with the user's other rules |
| D2 | **One build, `play`** — the Geofencing API and `ACCESS_BACKGROUND_LOCATION`, plus a `location` foreground service while something is watching (`direct`, a second flavor using a foreground service and no restricted permissions, retired 2026-09-12; see §3.4) | Play's April 2026 policy removed geofencing as an approved foreground-service use case and directs it to the Geofence API, so an FGS cannot be the *mechanism* on Play — and it is not: the fence still delivers the exit. **Amended 2026-09-08**: the fence delivering it is worth nothing with no process left to hear it (a field log: the watch closed 67 s after arming, the exit arrived to a refused service start, the snooze did not end), so `play` now holds an FGS for process survival, gated on the snooze actually watching (§3.4). **Amended 2026-10-12**: every snooze holds one, `specialUse`, so the ringer hand-back at its end is not dropped by Android 17; `location` is still added only while watching (§3.4, §5.9 rule 5) |
| D3 | The presence engine is **behind one interface** | Keeps all product behavior, DND handling, and UI above `PresenceMonitor` (§6.1) and independent of it. (Had two implementations, one per flavor; `direct` retired 2026-09-12, §3.4) |
| D4 | **Wi-Fi is a suppressor, not a trigger** | Still on the anchor SSID ⇒ definitely still here (skip location entirely). Wi-Fi dropped ⇒ *maybe* left, so escalate to a location check. Never end a snooze on Wi-Fi loss alone |
| D5 | **Implicit anchor**: the tile captures "here" at arm time | Zero setup. Saved places are a later addition, not a prerequisite |
| D6 | **Three independent exits**: departure, max duration, manual | Any one sensor can fail; the phone must always come back |
| D7 | **Fail open, always** | Every ambiguous state resolves toward ending the snooze, not extending it |
| D8 | **Build the `play` flavor first, on Pixel** | Pixel and Play are the priority targets. Nothing blocks developing `play` — the declaration gates *distribution*, not local installs — so the earlier testability argument for `direct`-first did not hold. (`direct` retired 2026-09-12; `play` is now the only build — §3.4) |
| D9 | **Ask-off: arm on tap. Ask-on: the tile opens the chooser, and a row arms** (revised 2026-09-14, §4.4) | With `Ask when to unsnooze` off the tile arms instantly (the zero-friction path, untouched). With it on the tile opens the main-screen chooser and a row commits the end and arms — choose-then-arm, because "ask when to unsnooze" should ask before committing. *Superseded:* "arm first, refine second" — the tile armed on tap and a bottom sheet refined the running snooze afterward; the sheet is now deleted, and the main-screen chooser is the one surface for choosing an end, tile-opened and app-opened alike (2026-09-14) |

---

## 3. Distribution and permissions: the decision that shapes everything

This is the section to read first, because Play policy — not Android's APIs — determines the
architecture, and the answer is less comfortable than it first appears.

### 3.1 The three technical options

| | **A. Foreground service** | **B. Geofencing API** | **C. Wi-Fi only** |
|---|---|---|---|
| `ACCESS_BACKGROUND_LOCATION` | No | **Yes** | No |
| Play Services required | No | **Yes** | No |
| Ongoing notification | **Yes** | No | No |
| Departure latency | 10–90 s (tunable) | 2–6 min | Instant, when it works |
| Battery, 4 h snooze | ~1–3% (§9) | <1% | ~0% |
| Works with no Wi-Fi | Yes | Yes | **No** |
| Survives One UI Sleeping Apps | **Best** | Poor | Poor |
| Survives reboot unattended | Needs a re-arm tap (§8.3) | Yes | Partially |
| **Publishable on Play** | **Unlikely — see 3.3** | Yes, with declarations | Yes |

C is not viable as a primary mechanism: unusable anywhere without Wi-Fi, and Wi-Fi drops for reasons
that have nothing to do with leaving. It survives as the *suppressor* half of D4, in both flavors.

### 3.2 The background-location gate (option B)

`ACCESS_BACKGROUND_LOCATION` is a Play **restricted permission**. The Permissions Declaration Form
must be completed for any active bundle carrying it, and per Play Console Help that alert applies to
releases on the **Internal, Closed, and Open test tracks**, not only production — until it is
completed you cannot publish any change at all, including store-listing edits. An internal-only
track buys **no exemption**. It asks for a written justification that background location is core to
a user-facing feature, why a while-in-use alternative will not do, and a demonstration video showing
the in-app disclosure and the permission prompt. The disclosure is a small dialog shown only before
the *background* prompt specifically — the foreground request has no dialog in front of it — stating
what location is used for, that tracking only runs while a snooze is armed, and that it never leaves
the phone (§12), before that one system prompt appears. The two platform permissions are asked for
in the sequence the platform actually honors — foreground (fine + coarse) first, then the dialog,
then background on its Continue — rather than making the user tap the settings row a second time,
because the platform will not grant background access without foreground already held. The settings
row that leads to it follows the same tri-state shape as the Do Not Disturb and notification rows
(§5.2): states the gap, offers the fix while the system will still honor it, and points at the app's
permission settings once it won't. Missing either permission never blocks a snooze — see §3.6's
fallback ladder — so the row and the disclosure are purely the repair surface, not a gate on arming.

### 3.3 Why the foreground-service route does not survive Play review

The original plan here was option A specifically to dodge 3.2. That plan does not survive contact
with the current policy.

Foreground service types are themselves declared and **reviewed** in Play Console (Policy → App
content), with a description and a demonstration video per type. The `location` type's approved use
cases are "long-running use cases that require location access, such as navigation and location
sharing" — and Android's own documentation, in the same page that defines the type, says: *"If your
app needs to be triggered when the user reaches specific locations, consider using the geofence API
instead."*

Then, in the **April 15, 2026 policy update, Google removed geofencing as an approved foreground
service use case**, explicitly directing developers to the Geofence API for it, with a 30-day
compliance window.

Snoozemo's foreground service does one thing: notice when the user leaves a place. That is
geofencing under any honest description, and it is now a named non-approved use of the type. Option
A is therefore not a way *around* the background-location declaration on Play — it is a way into a
different review that this app should expect to fail. There is no framing of it as navigation or
location sharing that is both accurate and approvable, and submitting an inaccurate declaration is
not on the table.

**A narrower foreground service is a different question, and the answer is still no — for a
different reason.** A service that does *no* location work, existing only to keep the process
resident, is not a named non-approved use of anything: it would be declared `specialUse`, which Play
reviews case by case. `location` would not apply and claiming it would be inaccurate;
`shortService` caps out around three minutes; `systemExempted` is not available to ordinary apps.

The honest justification, if one is ever needed, is **"the user has put the device into a temporary
silent state that the app has promised to end, and the service exists to guarantee the ringer comes
back"** (maintainer, 2026-08-12). That is user-initiated, user-visible and time-bounded, and it is a
materially stronger case than §3.3's, which fails on a named exclusion rather than on doubt. Written
down here so it does not have to be reconstructed later.

**Scope of the "no": not on Play, and not for v1** (maintainer, 2026-08-12) — deliberately narrower
than a permanent ruling. Such a *process-holding* service would buy nothing the Geofencing API does
not already do; it would exist only to hold a permission-revocation watch and some retry state, and
**a permission is not spent on revocation handling**. (This is distinct from the `location`
foreground service `play` now runs *while watching*, added 2026-09-08 — see §3.4.) That leaves one
door open on purpose: a later version may find core functionality that genuinely requires a
process-holding service on Play. If it does, the case above is the one to build — not a fresh one
improvised under time pressure. Until 2026-09-12 a second door stood open — the sideload `direct`
flavor had a foreground service anyway, where none of this review applied — but `direct` has been
retired (§3.4).

### 3.4 Recommendation — **agreed**

> **Settled:** option B is the primary. Accept the `ACCESS_BACKGROUND_LOCATION` declaration and
> build on the Geofencing API. §3.5's risk assessment stands, and §6.10 covers what to do about the
> API's reliability, but the direction is no longer open.

**One build, `play` — the Play Store build (§6.1).** It used to be one of two product flavors; the
retirement note after it records why the second, `direct`, was dropped.

- **`play`** — option B. Geofencing API, `ACCESS_BACKGROUND_LOCATION`, and — since 2026-09-08 — a
  **`location` foreground service while something is watching** — and, since 2026-10-12, a
  **`specialUse` foreground service for every snooze**, so the ringer can be handed back when it
  ends (see the note after the next one, and §5.9 rule 5). This is the shipping build for any
  Play track, internal included.

  > **Reversed 2026-09-08** (maintainer, from a device log). This bullet read "**no foreground
  > service**", and that was much of the point of option B: the foreground-service *type* is the
  > actual Play-policy exposure (§3.5), and the April 2026 update named geofencing as a
  > non-approved use of the location type. None of that reasoning was wrong and none of it is
  > dropped — what changed is that the alternative stopped working. A field log showed the
  > presence watch closing 67 s after arming, nothing looking for the next hour, and the geofence
  > exit finally arriving to a background service start the platform **refused**. The fence did
  > its job; there was no process left to hear it, and the snooze did not end. That is principle
  > 1's failure, and the one the app exists to prevent.
  >
  > Option B keeps its shape — the fence is still the wake-up source, and this is still not a
  > service polling a position — and gains the thing that lets the wake-up land. The type is
  > `location`, chosen with the current policy text in view, including the docs' own *"if your app
  > needs to be triggered when the user reaches specific locations, consider using the geofence
  > API instead"*: Snoozemo does use the geofence API, and the service is what survives to receive
  > what it delivers.
  >
  > **Gated on tracking, not on the flavor.** A snooze with something watching for a departure
  > takes the service; a duration-only one takes none, because its only exit is the cap alarm and
  > that is durable without a process. So the app never holds a *location* foreground service for
  > a snooze doing no location work — the honest position, and the defensible one in review.
  > **"Watching" is not the same as the mode** (2026-10-05, field log): a fenced anchor degraded
  > only by its fixes (no fix, or fixes too vague to place the user) reads duration-only while its
  > fence stays registered, its motion trigger keeps escalating, and the next good fix restores
  > full tracking. That snooze is still doing location work, so it keeps the service. Giving it
  > back is not recoverable: a background app cannot take a foreground service again, and the log
  > showed exactly that — a walk past the fence edge degraded the snooze, the watch died with the
  > demoted service, the recovery's re-promotion was refused, and the phone stayed silent 300 m
  > away. Services off keeps it too: the report can be stale, and a real outage is repaired by the
  > in-process location-mode watch. Only a lost location grant gives it back — the platform's own
  > prerequisite for the service, which nothing in process can repair.
  > §3.5's risk is unchanged in kind and larger in degree: the Console now owes a
  > foreground-service declaration beside the background-location one.
  >
  > **Amended 2026-10-12** (maintainer, from a field report): *every* snooze now holds a
  > foreground service, from the arm to its end, typed `specialUse`, with `location` added only
  > while something is watching as above. "A duration-only one takes none" was right for its
  > exit and wrong for its ringer: Android 17 silently ignores `setRingerMode` from an app with
  > neither a visible activity nor a non-`SHORT_SERVICE` foreground service, so a timer-only
  > snooze ending on its cap handed the ringer back into nothing and the phone stayed on vibrate
  > (§5.9 rule 5). Held from the arm, which runs while the tile's trampoline is on screen, so the
  > service also carries the while-in-use capability a target-37 build will need. A process that
  > died and is started again — by the cap alarm, or by `End now` — takes it before it hands the
  > record back to the controller, since either can end the snooze in that same start; from the
  > background that start may be refused, which leaves the stuck-ringer notice. A degrade now
  > drops the `location` type rather than the service, so the gate above still decides what the
  > app *claims* — no location type for a snooze doing no location work. `specialUse` is the only
  > type that describes this, and it needs its own Play Console declaration beside the other two.
  >
  > Three passages below still argue from "`play` runs no foreground service" and are marked where
  > they stand: the 10-minute cadence (§6.7), the sensor restriction (§6.8), and the Wi-Fi watch's
  > durable half (§6.10). Their conclusions are unchanged for a duration-only snooze and for any
  > moment the service is refused, which is why they stay rather than being rewritten as if the
  > process were now guaranteed.

  > **Amended 2026-08-12** (maintainer: no strong preference, decision delegated). This bullet
  > used to read "no ongoing notification", which was the wrong thing to write down. What option B
  > buys is the absence of a *foreground service* — and therefore of the mandatory,
  > non-dismissible notification the platform attaches to one, plus the
  > `foregroundServiceType` declaration that is the actual Play-policy exposure (§3.5).
  >
  > An ordinary ongoing notification is a different object: it needs no service, no
  > foreground-service type, and no permission beyond `POST_NOTIFICATIONS`, which both flavors
  > already declare. Reading the old wording literally would have forbidden it in the shipping
  > build, and §4.2 is unambiguous that a 1×1 icon-only tile leaves **nowhere else** for the
  > countdown, the degraded-mode reason, or `End now` to live. That is not a trade worth making
  > to satisfy a phrase, so **both flavors post the ongoing notification**; only `direct` posts
  > one the system requires.
  >
  > **Amended again 2026-09-08** (maintainer). That last clause no longer holds: a *watched*
  > `play` snooze now runs a foreground service too, so its card is the system-required one
  > while the watch is live — `direct`'s distinction was never the notification itself, and now
  > it is not the mandatory-ness either. Read the paragraph above as the argument it was: an
  > ordinary ongoing notification needs no service, which is why one is posted for a
  > duration-only snooze, for a refused promotion, and on `direct` before Phase 7.
  >
  > What option B still buys, narrowed but not gone: the Geofence API is what *detects* the
  > departure, so nothing here watches a position continuously, and the service is held only
  > while a snooze is actually watching rather than for the life of the app. Under option A the
  > foreground service would be the detection mechanism itself. That is the difference the
  > Console declaration turns on, and it is why the reasoning above is amended rather than
  > deleted.
> **`direct` retired 2026-09-12** (maintainer). There used to be a second flavor here —
> option A: a foreground service, no restricted permissions, no Play Services dependency, for
> sideloaded APKs and F-Droid, and the better build on Samsung. It was **insurance, not a parallel
> product**: it existed so a refused Play declaration would be a distribution setback rather than a
> dead project (§3.5), and it was never meant to hold up `play`. That insurance can be let go now
> that the risk it hedged has resolved: `play` was accepted on the internal track, so the
> background-location declaration §3.5 worried about went through. A second build that would detect
> departure by a different mechanism — option A's `ForegroundPresenceMonitor`, which was never built
> (it was Phase 7) — is now cost with no risk left to cover, and every place the two flavors diverged
> (the `PresenceMonitor` split, per-flavor manifests, the sideload attribution list, the CI matrix)
> is complexity carried for a build nobody ships. So `play` is the only build, and D8's "build `play`
> first, keep `direct` compiling" collapses to "there is one build." The reasoning above is kept
> rather than deleted because §3.5's risk was real and this retirement only makes sense in light of
> how it resolved; §3.6 records what is left of the contingency now that the sideload fallback is
> gone. The `play` flavor itself was folded into the default variant afterwards, so the build
> has no product flavors at all and its tasks read plain `assembleRelease`.

### 3.5 Will the Play declarations be approved?

Honest answer: **probably, but it is not assured, and it is the single biggest project risk.**

Arguing for approval:

- Background location is not incidental here — it is the *entire* app. Snoozemo has one feature and
  it is location-triggered. "Why won't while-in-use work" has a clean answer: the whole point is that
  the user puts the phone in their pocket and stops interacting with it.
- Google's own policy now routes this exact use case to the Geofence API, which requires the
  permission. The declaration can say so directly, and that is a strong argument to make in the form.
- **No location the background grant produces is collected, transmitted, or monetized** (§12).
  The `play` build does declare `INTERNET`, and two things use it — crash reporting and
  Firebase Analytics, behind one consent the user has to give first. Neither carries a
  coordinate, an SSID/BSSID or a place name.

  The Data Safety form **does** declare **Approximate location** (maintainer, 2026-09-01), and
  that is not a weakening of this argument as long as it is stated precisely: what is declared
  is the coarse country Google derives from the network address an Analytics request arrives
  on, which every network request carries and which owes nothing to the location permissions.
  Nothing the geofence, the SSID read or a location fix produces reaches any off-device
  channel. So the argument does not rest on the app sending only one thing, nor now on it
  declaring no location at all; it rests on **none of the declared data being derived from the
  grant this declaration is asking for**. Most background-location rejections are about
  undisclosed collection and sharing of the location a *permission* obtained; there is none of
  that here, and the form says what there is instead of understating it.
- The in-app prominent disclosure and the permission flow are straightforward to demonstrate on
  video, and the feature is visibly the app's headline function.

Arguing against:

- Reviewers reject background-location apps at a high rate, and appeals are slow and opaque.
- A first-party alternative arguably exists — Android's own Modes can be schedule-triggered — and a
  reviewer may treat location-triggered DND as a convenience rather than a necessity.
- Personal developer accounts created after 13 Nov 2023 must additionally run a 14-day closed test
  with 12 testers before production access. Irrelevant for internal-track-only use, but it stands
  between this and a public listing.

**Mitigation, as planned:** ship `direct` to your own devices immediately and prove the product works;
submit the `play` flavor to the internal track early, so the declaration outcome is known before much
is invested in polish; and if the declaration is refused, `direct` via sideload or F-Droid remains a
complete, fully-functional app — you lose distribution reach, not the app.

> **Resolved 2026-09-12** (maintainer). The internal-track submission went through — the
> background-location declaration was accepted — so the refusal this mitigation hedged against did
> not happen. With that outcome known, `direct` was retired (§3.4): the fallback existed to survive a
> refusal, and there was none. The residual risk is a *future* policy change, which §3.6 covers.

Given the answer "Play internal track at a bare minimum": be aware that this specifically does not
avoid either declaration, and the internal track is where the background-location declaration should
be exercised first, precisely to find out.

### 3.6 If a mechanism is taken away — the contingency

**Assume this ground moves.** Google removed geofencing as an approved foreground-service use case
in April 2026 with a 30-day compliance window (§3.3); background location has tightened at almost
every release; `specialUse` is reviewed case by case and could narrow. The realistic planning
assumption is that **any one of the three mechanisms may become unavailable within a few Android
versions**, and the app should degrade rather than break (maintainer, 2026-08-12).

It already can, and this is the point worth internalizing: **the contingency is the fallback ladder
the app runs anyway** (§6.10, D7), applied permanently rather than per-snooze.

| What is lost | What still works | What the user sees |
|---|---|---|
| Geofencing (or the FGS behind it) | Wi-Fi suppressor + duration cap | `Snoozing · ends when you leave Wi-Fi, or in 3h 40m` |
| Wi-Fi as well | Duration cap alone | `Snoozing · ends in 3h 40m` — an honest timer |
| — | The cap is the floor and cannot be taken away | The phone always comes back |

Three properties make that ladder hold, and each is a constraint on future work rather than a
feature to be added later:

1. **The duration cap is not a service and not a permission.** It is one
   `AlarmManager.setAndAllowWhileIdle`, which needs no declaration and no review. Every mechanism
   above it can be withdrawn and the phone still comes back on time. Nothing may be built that makes
   the cap depend on a service staying alive.
2. **The release obligation never lives *only* in a process.** Escalation is alarm-first,
   in-process second, precisely so that losing the right to keep a process alive costs latency, not
   the exit itself (§8).
3. **`PresenceMonitor` is the seam** (§3.4, §6.1). A withdrawn mechanism is an implementation swap
   below one interface, not an app rewrite.

So the plan on losing a mechanism is: drop to the next rung, say so in the ongoing notification
(§4.3 — a degraded snooze must never look like a tracked one), and ship. The product gets less
clever; it does not stop working, and it never gets less safe.

### 3.7 How a build reaches a tester

**The Play internal track is the channel this repo is building toward, and Firebase App
Distribution is deliberately not a second one.** `deploy` builds the signed AAB and publishes it
two ways — as a workflow artifact, and attached to a **GitHub prerelease** named by its
`versionCode` — and, **since 2026-09-09, uploads it to the Play internal track on every
release-worthy push to `main`**. That is the channel now; the hand seed upload described below was
the path while the upload step was wired but dormant.

**A stand-down is not an invitation to upload by hand.** When the pipeline declines to publish a
bundle it has already built, it is enforcing something — that a newer release has superseded this
one — and a Console upload defeats that rather than working around it, landing a bundle Play has
already moved past. It is also invisible to the release-notes range, which counts only what the
pipeline itself published, so the notes it should have carried stay queued and repeat on the next
release. The hand upload is therefore reserved for the one case with no API path at all — the
**seed** upload a listing needs before the Publishing API will accept anything — and for
recovery a human has reasoned about explicitly, of which **a Play-side refusal is the one this
ordering is built for**: the GitHub release is published *before* the upload is attempted, so a
flagged listing or a rejected bundle still leaves `v<versionCode>` and its signed AAB to hand.
Fixing the cause and pushing again is the route back for everything
else.

**One setting gates the upload**: `PLAY_SERVICE_ACCOUNT_JSON`, the maintainer's to add once the
Play Console declarations are filed (`docs/play-store-internal-track.md`,
`docs/play-store-declarations.md`).

**There was briefly a second, and removing it is the decision worth recording** (maintainer,
2026-09-09). A `PLAY_DATA_SAFETY_DECLARED` flag asserted that the Console's Data Safety form
covered what the build collects, because crash reporting and Analytics landed before the form was
updated and the pipeline would otherwise have automated a policy violation rather than merely a
release. It did its job for that transition and was deleted the day after it fired. The reason it
went is that it could not do the job it appeared to: once set true it stays true, so a *later*
data-collecting dependency — a new Firebase surface, a geocoder — sails straight through it. It
guarded one moment in time while reading like a standing check, which is worse than no check,
and its only remaining effect was to withhold a release when the flag was set in the wrong
place. What actually holds the line is unchanged and is not a flag: `docs/play-store-declarations.md`
as the answer of record, `DeclaredPermissionsTest` failing if `AD_ID` reappears, and the no-custom-
Analytics-events invariant that holds because no call site exists to write one (§12). Anything new
that leaves the device goes through the product gate in §12 before it ships, which is where a
declaration change belongs.

**Neither artifact is published on every push, and the prerelease answers "what is the
latest release-worthy build" rather than "what is at the tip of `main`"** (Codex, 2026-09-03) — the
two diverge exactly when the commits since the last release carry no user-visible change, which is
what a reader doing the seed upload has to know. Which pushes produce which artifact is CI
mechanics and lives in `docs/play-store-internal-track.md`, not here. The prerelease is what makes
the hand seed practical rather than a scramble: the artifact expires and is reachable only from its own
run, so "which build shipped, and where is it" had no durable answer. It is not a second distribution channel — nobody installs an AAB — but a permanent,
linkable record of what shipped, carrying the same "What's new" text the Play card will. Its
condition is the Play upload's without the service account, which is a strict subset, so the
invariant runs one way: every Play upload is preceded by a prerelease, never the reverse. That was
what a keystore-only repo bought before the service account was set; it still holds now that both
gates are live, and it is what a fork without any Play credentials gets. For that record to answer
"which build is the latest release-worthy one" it has to be read top-down, so a build whose deploy runs late — the shared
queue is not ordered by push — publishes nothing rather than landing an older `versionCode` at the
top of the list. **Nothing**, not just no prerelease: it stands its Play upload down too, since Play
accepts an older bundle whenever the newer run's own upload skipped or failed, and a Play release
ahead of the newest prerelease is the invariant above running backwards.

App Distribution is the obvious second channel and was rejected on the sibling repos' evidence
rather than in the abstract: clothescast, Simmo and Type Launcher all ran it *alongside* the
internal track, both published on every push to `main`, and both reached the same testers — so all
three have since retired it. What it cost was a second console to keep in sync, a second signing
identity (a stored debug keystore, so tester installs upgraded in place rather than colliding), and
its own secrets, in exchange for a copy of a release that was already going out. What it bought was
speed: App Distribution delivers in seconds where the internal track takes minutes to hours of Play
caching. That is the trade to re-open if internal-track latency ever becomes the thing holding
testing up — and only then; a duplicate channel is not free, and the one being duplicated is also
the route to alpha, beta and production.

**The release build goes through R8, with shrinking, optimization and obfuscation all on.**
`isMinifyEnabled` and `isShrinkResources` are on for the release build type on every machine,
not only in CI, and the debug build never runs R8 at all (see below for why not). Gating
minification on `CI=true` was the earlier decision and it was wrong: the release build is the
artifact that ships, so it has to be the artifact anyone can reproduce. A local release build
that skipped R8 meant the one build worth smoke-testing was the one nobody could smoke-test,
and it hid exactly the defects R8 introduces — reflection, serialization, and the enum
constant names this app round-trips through persistence and a reboot.

Full R8 is a **distribution requirement, not a size preference**. From February 2027 Play
requires a minimum of 25% coverage across *optimization, shrinking and obfuscation*, measured as
DEX code optimization, and an app under the threshold loses store visibility and publishing
capability. A shrink-only run — `-dontoptimize -dontobfuscate`, which is where this started —
leaves two of those three dimensions at zero, so it was never an option for the shipping build.

What that costs, stated plainly because it is a real loss:

- **Crash traces arrive obfuscated.** They are readable only if the Crashlytics mapping file is
  uploaded with the build, which `deploy` does.
- **The optimizer and obfuscator can break code the shrinker alone would not**, and it is
  reflection they break: anything resolved by name at runtime. Three stores here persist an enum
  by `name()` and read it back with `valueOf` — a renamed constant would make a snooze record
  written by one build unreadable by the next, which is D7's failure rather than a cosmetic one.
  `app/proguard-rules.pro` keeps those names, and the enums, serializers, worker class name and
  manifest components are verified against R8's mapping on every variant.

**The pull-request build job builds the release APKs, and that is where all the R8 coverage
is.** The debug build deliberately does not run R8: AGP disables optimization *and* obfuscation
for any debuggable build, so minifying it could only ever run the shrinker — a strict subset of
what the release variants run anyway, bought at the cost of a slower build and an AGP warning.
Everything that can actually break under R8, and everything Play measures, lives in the release
variants; building them on every pull request is what keeps the post-merge `deploy` from being
the first run of the code Play receives.

Worth knowing what this is and is not worth in bytes. The release APK drops by around 90%
against an unminified build — but nearly all of that is the shrinker, and against a shrink-only
run the **AABs barely move at all**, within about 2% and marginally larger. Optimization and
obfuscation are here because the threshold requires them, not because they save space.

**A build's version name says which build it is; only CI's test runs use a fixed one**
(maintainer, 2026-10-18). The `versionCode` is the commit count, which is what keeps Play
uploads monotonic. A release is named `<count>+<sha>`: an earlier `0.1.` prefix never changed and said
nothing the count doesn't, so it was dropped. A debug build is
`<count>-debug+<branch>@<sha>`, so a sideloaded APK or a shared debug log (§4.6) names the
branch and commit it came from rather than only a count that branches share. CI's unit test, lint
and screenshot runs build with a fixed version (`versionCode` 1, `test`) instead: those
tasks read the merged manifest, so a version that changes on every commit made every commit
rebuild and retest the whole app from scratch. A fixed version is a placeholder, never a release,
so packaging a release with it is refused.

---

## 4. User-visible behavior

### 4.1 States

```
        ┌─────────┐   tile tap / arm      ┌─────────┐
        │  IDLE   │ ────────────────────► │ ARMING  │  acquire fix + SSID (≤10 s)
        └─────────┘                       └────┬────┘
             ▲                                 │ anchor captured
             │                                 ▼
             │                            ┌─────────┐
             │  ◄──────────────────────── │  ARMED  │ ◄──┐ DND on, rule state TRUE
             │   departure / cap / tile   └────┬────┘    │
             │                                 │ Wi-Fi lost, or motion + fix
             │                                 ▼         │
             │                            ┌──────────┐   │ back inside / re-associated
             │  ◄──────────────────────── │ CHECKING │ ──┘
             │   confirmed outside        └──────────┘
        ┌────┴────┐
        │ RELEASED│  DND off, brief toast/notification "Snooze ended — you left Home"
        └─────────┘
```

`ARMING` failing to get a fix within 10 s does **not** block: the snooze arms in Wi-Fi-only mode if
connected to a network, or in duration-only mode if not, and says so in the notification. Arming
must never feel slow or refuse.

**While it is still capturing, the app says so rather than naming a mode** (maintainer,
2026-09-07, from a device log). The record is written before the anchor exists, so its mode read
duration-only for however long the fix took — and both the main screen and the ongoing
notification rendered that as `Timer only` on a snooze that went on to track perfectly with a
geofence. The notification is not exempt: it is posted as part of arming, before the capture is
even started, so it carried the same wrong claim for the same ten seconds. A mode on an arming
record is not a decision, it is the absence of one, so **the record carries that absence as a
mode of its own** and every surface reads it. Putting it there rather
than in a second signal is what makes them agree: they render one field, so there is no way for
one to be fixed and the others not. **One settling value, and one line: `Waiting for location`
for the whole capture** (maintainer, 2026-09-08). It was briefly two. The objection that produced
the split stands and is worth keeping: with location denied or services off the capture records
"no fix" at once and waits on Wi-Fi or the ceiling, so this line spends that window naming a
sensor that is not coming. The split answered it with a second settling value and a second line,
`Waiting for Wi-Fi`, shown once only the SSID read was left — and keyed on which half was still
*outstanding* rather than which had failed, since a cause covers only the failures somebody
enumerated and misses the ordinary case where a fix simply arrives first.

What that bought in practice was a flicker: the Wi-Fi read is near-instant, so the second line
appeared for a fraction of a second on the way to the real content, and two sentences flickering
past read worse than one that stands until the card fills in. So the objection is **accepted
rather than answered** — the line can name a sensor that has already answered, or one that never
will, for the length of the capture. What keeps that from being a silent failure is not the copy
but the ceiling: the arm gives up at 10 s and degrades with its own reason (4.1), which is where
principle 2 is actually discharged. During settling the main screen and the ongoing notification now
front the failsafe countdown: leaving cannot be detected yet, so the backstop is the only end there
is, and its time is the one concrete thing to show (`Waiting for location · 0h 5m left`, the
countdown rule below). The Quick Settings tile does not front that failsafe time
at all — it names the **exit** for a watched snooze (`Until you leave` / `Until you move`, §4.2), so
during settling it already shows `Until you leave`, the exit it is capturing an anchor for, rather
than a time. That sidesteps what the tile's tight subtitle could not otherwise mark — a bare
countdown there would read as a chosen deadline — by naming the exit instead of a deadline (this
line reverses an earlier rule that dropped the settling countdown from *every* surface: the main
screen and notification name the next end, the failsafe while settling, and the tile names the exit
— maintainer, 2026-09-13, 2026-09-14).

**The ongoing card carries the distance too, in its top row** (maintainer, 2026-09-08). The main
screen's readout answers "how is the test doing"; the card answers "how much longer", beside the
countdown the platform already ticks there — so it shows the meters still *to go* rather than the
distance away, and the two numbers fall to zero together. **The quantity and its unit and nothing
else**, since the countdown beside it carries no label either. It is shown only under `FULL`, only
from a fresh reading, and reads `Leaving?` rather than a distance once a fix already qualifies —
the one place a word appears, because there is no quantity there to print and a motionless `0 m`
would read as stuck through the thirty-second confirmation. **The question mark is the point**
(maintainer, 2026-09-08): that row is reached only in the *uncertain* case, since a fix
unambiguously beyond the radius ends the snooze without passing through it, so what it names is one
qualifying fix waiting on a second thirty seconds later — which can still revert. `Leaving?`
describes the user rather than the engine's process, stays true if the confirmation does not land,
and carries the doubt in its punctuation instead of promising an ending the countdown beside it
still says is hours away. Everything else — the distance away, the combined `±` —
stays on the screen, which has room for the sentence.

**And it reads `Wi-Fi` while the anchor's own network is associated** (maintainer, 2026-09-08).
Not a distance, because there is none to have: the engine asks location for nothing while Wi-Fi is
answering (6.7), so readings stop arriving and the row would fall silent at the freshness window
with nothing to say why — a blank at the one moment the snooze is working exactly as designed.
Naming the reason turns that into an answer, and it is the *stronger* answer: Wi-Fi association is
what settles the question, where a number only counts toward a threshold nothing is measuring any
more. It therefore outranks a distance still inside its window — but **not a qualifying one**
(Codex, PR #229): a geofence exit escalates to a location check *without* clearing the association,
deliberately, since the two subsystems disagreeing is exactly when a fix is worth taking, so a
qualifying fix can arrive while Wi-Fi still reads as associated. `Wi-Fi` there would claim the
network had settled a question the engine is in the middle of distrusting, and would hide a
departure one fix from ending the snooze. It is `FULL`-only like the rest
of the row — under a degraded mode the card already names the mode in its own line, and saying
`Wi-Fi` in both places would state one fact twice.

**The card is reposted per reading, and again when that reading expires, to keep the number
honest.** A notification is a posted object, so a distance left alone freezes at whatever it was
first built with, which is worse than showing none: it looks current. Reposting per reading covers
the walk; the expiry repost covers the rest, where the duty cycle (6.7) can put the next fix ten
minutes out against a five-minute freshness window, and the row would otherwise spend that gap
showing a distance the app itself no longer trusts. Both are silent by construction
(`setOnlyAlertOnce`), and the cadence is the duty cycle's — faster only while somebody is walking,
which is exactly when the number is worth updating.

**It never survives a process, and it says so itself rather than relying on a reader to ask.** A
capture dies with its process; the record it wrote does not, so a stored settling mode
can outlive the capture that meant it — and the readers that would show it are exactly the ones
that cannot tell, since the main screen and the tile both read the record cold, off disk, with no
view of whether the service is alive. So the state carries its own expiry, measured from the
record's start: past it the record can only have been written by a process that has since died,
and every reader resolves it to what the stored anchor supports — duration-only for a capture
that delivered nothing, which is the truth, since nothing is registered to watch until an anchor
lands.

**The window is a deliberately generous heuristic, not the capture's real deadline** — the
capture ceiling plus half a minute. The record's start is stamped before the record is saved and
before capture is even begun, so the window has to cover the arm path as well as the capture, and
a forward clock adjustment ages it faster than the capture's own monotonic timer. The two errors
are not symmetric, which is what sizes it: expiring **early** contradicts a capture that is still
running, which is the failure this whole design exists to remove, while expiring **late** only
means a record left by a dead process is believed a few seconds longer, and the next service wake
corrects it. Deriving the expiry from the capture's actual deadline would remove the guesswork and
is an open question rather than a settled decision (`TODO.md`).

**And it is only entered where something is actually pending.** A snooze that will never end by
departure — a timer-only end condition, or an anchor that supports nothing better (§6.5) — has its
answer, the cap, from the moment the tile is tapped, so an arm there says `Timer only` immediately
rather than spending the capture window claiming to check something it will never check. The backstop alarm armed before capture is what re-arms it. Giving each reader a
liveness signal to consult was the alternative, and it is the design that produced the bug three
times: a new reader is one that forgot to ask. This is the same
unread-versus-missing distinction the required-capability banners make (§4.2) — reporting a
not-yet-known value as a settled one is the failure in both places.

**A tap that cannot produce a snooze opens the app instead of doing nothing** (maintainer,
2026-09-06). Two capabilities are *required* rather than merely useful: Do Not Disturb access,
without which there is no rule to turn on, and notifications, which is where every report the app
has goes — the degraded-mode line, the ended-snooze card, `Couldn't snooze`. Missing either, the
tap previously produced no snooze and, missing the second, no explanation either: nothing happened
and nothing said why, which is principle 2's failure in its purest form. So the trampoline opens
the setup screen, whose rows repair exactly what is missing — named explicitly rather than left
to the app, which routes there on its own only for missing access, and to a main screen that
carries no notification row at all.

Four things bound it, because a gate that fires when it shouldn't is its own failure:
- **It never delays or refuses the arm.** The check is off the *synchronous* path, on the posted
  block that already carries the notification prompt and the record load, and it reads three
  things rather than doing any work of its own (§6.9). What that does not buy is ordering: the
  service start is a binder round trip and `onStartCommand` is posted from a binder thread, so
  nothing puts the arm strictly ahead of this block — which is why the check reads one channel
  off `NotificationManager` rather than constructing a `SnoozeNotifications`, whose `ensureChannels`
  would put three channel creations on that same racing block.
- **Required means "can do nothing at all", not "degraded".** No location falls back to
  duration-only and says so; no calendar drops the calendar action (§4.3). Those are working
  states, and routing on them would interrupt a snooze rather than explain one.
- **Not where a prompt is the better answer.** An askable notification permission is met with the
  system dialog — one tap, where a screen is a detour. Only a blocked one, or a switched-off
  ongoing channel, leaves settings as the single live route.
- **Not behind the keyguard**, and not on the way out. A screen started from the lock screen is not
  seen now and surfaces later with no connection to the tap that caused it, which is worse than the
  silence; and an `End now` tap is a user leaving, whom §7 says to get out of the way of.

This is what holds the line rather than the order of the welcome cards, because the tile is
reachable without the flow at all — `MainScreen`'s own add-tile banner, `SettingsScreen`, or an
install that predates the flow — and because a permission granted once can be revoked in system
settings or auto-revoked by Android for an unused app. A revocation therefore needs no record of
its own: the recorded answer governs whether the user is *asked*, and the live capability governs
what the app *does*.

### 4.2 The tile

- **Icon:** a `Zz` glyph. Quick Settings icons are 24 dp single-color vector drawables, tinted by
  the system — a clock-with-zzz has too much detail to read at that size and would turn to mush once
  flattened to one color. A bold two-character `Zz` mark, or a crescent moon with a single `z`, is
  the most legible option that still says "snooze".
- **Inactive:** label `Snooze now`, no subtitle (maintainer, 2026-09-14: `Snooze now` over
  `Snooze here`). The tile arms a snooze wherever the phone is, so `now` names the action; `here`
  read as a place the snooze was tied to, which is the *end* condition's job, not the label's. The
  welcome preview reuses this label, so the two stay in step by sharing one string.
- **Active:** label `Snoozing`; the subtitle names **how the snooze ends** — the end time itself for
  a timer (`Until 10:30`, the phone's own 12/24-hour format), or the exit for a watched snooze
  (`Until you leave` / `Until you move`) (`Tile.setSubtitle`, API 29+), plus `Tile.setStateDescription`
  for TalkBack. All three read as one `Until …` family (maintainer, 2026-09-14). A timer states an
  **absolute end time, not a countdown**, so the subtitle never shows a stale figure — the tile
  recomputes only when the shade reopens and does not tick between opens, and a stated time stays
  correct where a countdown would not. A watched snooze names its **exit** rather than a time,
  because its cap is the passive failsafe and fronting it would promise a deadline the snooze does
  not expect to reach (the countdown rule below). **Active Wi-Fi grace names neither an exit nor a
  time** — `Ending soon`, checked *first*, ahead of even a chosen time, because grace is a short
  deadline that ends the snooze on expiry whether or not the phone leaves or moves and before a
  chosen time further out, so anything else could be disproved minutes later; the screen and
  notification say `Wi-Fi lost — ending soon` for the same reason, and **count down to the grace
  deadline** (`0h 4m left`) rather than the failsafe, or to the cap if that is sooner — the end
  that will actually happen (maintainer, 2026-09-13). The deadline is live presence state, asked
  from the running service rather than stored on the record; a surface with no service to ask
  shows no time rather than the failsafe. "Active" is `effectiveMode ==
  WIFI_GRACE` (the mode *and* a departure still armed), not the raw mode: a snooze narrowed to a
  timer keeps its capability mode, so a residual `WIFI_GRACE` after a successful conversion is a
  plain timer and shows its time. **The departure exit carries the card's readout** (maintainer,
  2026-09-14): `Until you leave · 45 m to go` with the distance the ongoing card's top row shows,
  `· on Wi-Fi` while the anchor's own network answers, or `· leaving?` while a departure is being
  confirmed; nothing extra when the card has nothing to say. It is the card's answer handed over,
  not a second derivation, stamped with the snooze it belongs to, and snapshot-at-open like the
  rest of the tile — no repaint on presence updates. `Until you move` stays bare: motion has no
  distance.
- **Tap while inactive:** arm. **Tap while active:** end the snooze immediately (D6). **A second
  tap within half a second of the last one the tile acted on is ignored** — read as part of that
  tap, not as its opposite (§7).
- **Long press:** opens the app, via an activity registered for
  `android.service.quicksettings.action.QS_TILE_PREFERENCES`.
- **Locked device:** arming works locked — no `unlockAndRun()` wrapper. The whole point is a
  one-tap action from the shade. Starting, stopping, and *modifying* a snooze all work locked.
  This is bought by declaring the trampoline `showWhenLocked` (maintainer, 2026-09-15): both taps
  reach it through `startActivityAndCollapse`, and a secured keyguard otherwise holds an ordinary
  activity launch behind the unlock prompt — so on a Pixel the tile lit up but nothing silenced until
  the user authenticated. Showing over the keyguard lets the arm run at once.
  **The guardrail is sensitivity, not the verb** (maintainer, 2026-09-15): what must stay behind
  unlock is anything *sensitive* — reading the debug log, changing system settings, and seeing
  meeting/place details or rule configuration — and every one of those lives on an app screen or a
  system surface reached through `MainActivity` (or the system), which does not inherit
  `showWhenLocked` and so still waits for unlock. Starting, stopping and modifying a snooze are not
  sensitive: the trampoline draws nothing and only flips Snoozemo's own zen rule or its cap. That
  covers the ongoing notification's own actions too — `End now`, `+30 min`, and `Until <time>` route
  through the same trampoline, so all three work over the lock. `Until <time>` also switches the
  snooze to timer-only (§4.3), but reveals nothing new — the time is already on the notification the
  lock screen shows. Consistent with existing platform affordances: the volume keys and the shade's
  own DND toggle already change the ringer from the lock screen with no auth.
- **The tile tracks the snooze, not just its own taps.** A snooze can start or end with no tile tap
  behind it — the duration cap firing, `End now` or `+30 min` on the ongoing notification, a release
  from the app screen — and the notification the user taps sits in the same shade as the tile, so
  the tile has to change with it rather than at the next time the shade is reopened.

**The tile stays a *passive* tile** (2026-08-24). Android offers an opt-in "active" mode whose whole
purpose is letting an app push a tile update at will, and Snoozemo deliberately does not take it:
an active tile is bound only when it asks to be or when a tap needs delivering, and the shade-open
bind is what recomputes the countdown subtitle from the record and what warms the zen rule while a
tap may be a moment away (§4.1). Giving up a live countdown and a warm arm path to gain a push is
the wrong trade for this product. The consequence is that the platform's own
`requestListeningState` push — which the API documents as doing nothing for a tile that has not
opted in — is unavailable, so a state change reaches an on-screen tile in-process instead: `:tile`
and `:app` are one process, and a listening tile is a live object in it.

**The app screen keeps a snooze button of its own, and the tile is still the way in** (maintainer,
2026-08-13). The two are not competing front doors. The button exists so the app is self-sufficient
— a user who never adds the tile has an installed app that can still do the thing it is for, rather
than one that cannot do anything with no route back — and it replaces the Phase 1 debug control
rather than disappearing with it. But the tile is easier and is *where people already go to silence
a phone*, which is the behavior this app attaches to rather than one it has to teach; so the screen
should push toward the tile rather than presenting a symmetrical choice. Note what the button can
never be: one tap from the shade with the phone locked (§4.1). It is a fallback and an
onboarding-time convenience, not a second primary path.

This **revises** the line below rather than sitting beside it: "the tile is the arm affordance" was
written when the tile was the only one, and it stays true as a statement of which path the product
leads with — it is no longer true as a statement that the tile is the *only* way to start a snooze.

**The app is four screens, not one** (`TODO.md` Phase 4, landed 2026-08-23; the fourth,
`LicensesScreen`, arrived later — §4.7). `MainScreen` is the
tile-equivalent Arm/Release control: the app's title, a banner for each required-and-missing
capability, the tile banner below, and the Snooze/End now controls — **exactly one of Snooze and End now at a
time**, split on a confident "nothing is running" rather than on a confident "something is". End
now is the one guaranteed way back to a ringing phone (§7), so it disappears only where the
screen has actually read the record and found nothing; while that reading is still unknown it
stays, and Snooze — which could otherwise arm over a snooze the screen has not seen, costing the
user the deadline they were promised — is the one that waits. **Two capabilities are required, and each states itself** (maintainer, 2026-09-06). Do Not
Disturb access has had a banner since this screen existed — nothing here can arm without it. The
second is notifications, and it had none until the tile-tap gate (§4.1) started sending people
here for it: a user routed to the setup screen by a dead tap and then backing out to `MainScreen`
found nothing saying why it had opened. They stay separate rather than merging, because two
capabilities with two different remedies would make one banner that has to say both things at
once. Notifications sits below access: without access nothing arms at all, where a silenced app
arms and cannot report on it.

**The screen and the tile ask different questions about notifications, and the difference is
load-bearing** (Codex, PR #216). The tile skips a permission the runtime prompt can still fix,
because its own tap shows that prompt — one tap, where a screen is a detour. The screen shows no
prompt and its Snooze button arms immediately, so it asks the wider question: *is the capability
missing at all*. Sharing the tile's narrower one hid the banner in exactly the state a user
reaches by granting notifications and later revoking them in system settings — granting clears the
denial history the platform counts, so the reading is "askable" rather than "blocked" — and let
the app arm with its ongoing card and quick exit silently dropped, which is principle 2's failure.
The banner's own button routes to the setup screen, whose notifications row shows the prompt for
that state, so nothing is lost by not prompting from the banner itself. An unread reading remains
a missing capability on neither.

**"Missing" on the screen means the ongoing card cannot post, by any of its routes** (Codex, PR
#216): the permission not held, the app-wide notification switch off while the permission still
reads granted, the ongoing channel switched off, or its creation refused. The last is why the
screen and the tile differ again — on the tile's path an absent channel means the service has not
created them yet, while the screen reads after creation has already had its chance, so absent
there is a refusal and posting to it would throw. `PermissionsScreen` is the interstitial that
carries the DND, notification and location setup rows — reached automatically the first time DND
access reads as missing (so a fresh install lands there rather than on a screen whose Arm button is
disabled with nothing yet explaining why), and from `SettingsScreen`'s Permissions entry any time
after. Only that first reading routes automatically; a later revocation mid-snooze surfaces on
`MainScreen`'s banner instead (§8.2's own recovery path), so losing access never yanks the user off
whatever they were doing. `SettingsScreen` holds everything touched rarely — usually never: the
permanent tile row, the debug-log switch, the Permissions entry, and a Filters row that deep-links
straight to the system's own screen for editing which calls, messages, alarms and apps break
through Snoozemo's rule — previously reachable only by finding the rule in system DND settings by
hand (landed 2026-08-23). Filters is hidden, not shown disabled, whenever Do Not Disturb access
isn't granted or the rule doesn't exist yet — a button that opens to nothing is worse than no
button. None of the rows is gated behind another being resolved first — leaving any of them is
always one tap, on the same "fail open" principle the duration cap itself follows (D7): a setup
flow that cannot be left
without finishing it is a trap, not onboarding. `LicensesScreen` is a leaf off `SettingsScreen`'s
foot (§4.7), and the only screen reached from exactly one place — which is why Back there returns
to Settings rather than to `MainScreen`.to Settings rather than to `MainScreen`.

**Settings is a gear in the title row, not a control in the column** (maintainer, 2026-09-05).
As a full-width button it sat at the foot, *below* the exit, so a screen made long by a banner, a
large font or a short window put it behind a scroll past everything else — and it took the full
width beside the one control that has to be unmissable. In the title row it is at the top, where
the screen opens and where a user already looks for it, and the arm/end button gets the width to
itself.

The row still scrolls with the column, deliberately. Pinning it would guarantee the gear at the
cost of the scroll viewport in exactly the constrained cases — short window, large font — and this
section ranks those the other way round: the manual exit is "always available, always instant"
(§7), Settings is touched rarely and usually never. So the guarantee goes to the exit, and Settings
gets the better position rather than a reserved one (Codex, PR #202). Since 2026-09-09 that is
literal rather than notional: the exit is pinned (§4.4) and the height a pinned row costs has been
spent there, which is exactly where this section said it belonged.

The trade in the icon itself is that it says less than a word: it carries `Settings` as its
accessible name rather than a tooltip, since an icon-only control is nameless to a screen reader
otherwise.

**A welcome flow precedes the permissions screen on a fresh install** (maintainer, 2026-09-05;
built, reshaped by the 2026-09-15 overhaul — `TODO.md`, copy in `TUTORIAL.md`). The route it
replaced — a fresh install landing straight on `PermissionsScreen` — put three permission rows in
front of someone who had not yet been told what the app is for or how it is used, and the tile,
which is the whole product, was invisible until someone added it. So a short run of fixed cards
comes first, each one idea (the
2026-09-15 overhaul reshaped the set the 2026-09-05 sketch settled — cards merged, split and
reordered, its reasons kept where they still hold and replaced where they do not): **card 1, what
the app is** — led by a mock Quick Settings panel with Snoozemo's tile ringed among Wi-Fi,
Bluetooth and airplane mode (maintainer, 2026-09-07), because what the app *is* is a tile you tap,
and a user who has never seen it has no idea what a Quick Settings tile is called or where it
lives; the panel is drawn rather than screenshotted, so it follows the app's theme and text size
instead of rotting with a platform release, and the ring is what marks Snoozemo's tile rather than
a different tile style, which would teach the user to look for something the shade will never show
them. **This card also adds the tile** (maintainer, 2026-09-15): the tile is the whole product, so
the first card both shows it and offers to add it. That leads the flow rather than closing it, a
reversal of the 2026-09-08 order that put the tile last so a tile could not be added before Do Not
Disturb access — which mattered because a tile tapped without access fails to snooze. It no longer
can during onboarding: a tile tap before the flow is finished resumes the flow rather than snoozing
(below), so the failing tap the old order guarded against cannot happen while the cards are still
open. **Card 2, the rule it silences with** — *One rule, yours*: the one Do Not Disturb
rule Snoozemo creates and only ever switches on and off, the ringer choice (§5.9), Do Not Disturb
access to create the rule, and the same Filters row `SettingsScreen` offers (absent until there is
a rule to edit). The ringer control sits above the access grant (maintainer, 2026-09-15) — a live
control the user can set straight away — and the card is placed after the tile it configures and before the two cards that describe how a
snooze ends. **Card 3, ending it by hand** — a render of the ongoing notification (§4.3), whose
`End now`, `+30 min` and body-tap-for-more-options are the manual exits, plus the note that the
tile turns a snooze off as well as on (D6); the notification grant sits here, with the card that
depicts the notification. **Card 4, ending it by itself** — a render of the end-condition chooser
(§4.4), the one surface that carries every automatic ending at once (a chosen time and its
steppers, the meeting, and departure), with the calendar and location grants below it. Splitting
the manual and automatic endings across two cards (maintainer, 2026-09-15) replaces the single
"how it ends" card of the 2026-09-05 sketch: the automatic endings now get their own card, shown
on a render of the chooser rather than the notification, so each card carries one idea. The end
sheet still earns no card or control of its own — it is off by default (§4.4) and the chosen time
it would set is the chooser's, which card 4 now shows. **Last, the crash-report and analytics consent (§12) on
its own**, only on a build that collects it — the debug log is not mentioned, since a card whose
job is one question about data leaving the phone is the wrong place for a sentence about a log that
never does (maintainer, 2026-09-05). Each card offers the grant for the thing it just introduced, drawn
as the same tri-state rows `PermissionsScreen` uses (§5.2), and `Next` never waits on one — the
rows' own fail-open rule. **Tapping `Allow` on the Do Not Disturb access row opens a short help
dialog first** (maintainer, 2026-09-14): the system access screen it then launches is a list the
user has to find Snoozemo in and toggle on, a step the button alone does not explain — confirming
the dialog opens that screen, dismissing leaves the row to try again. `PermissionsScreen` then
follows only when a permission is still missing,
as the recap, and its once-only routing stays as the backstop for an install that skipped the
flow; a user who allowed everything on the cards lands on `MainScreen`. A row whose permission is
already granted is dropped from its card rather than shown with no action (maintainer,
2026-09-05) — the recap still shows it, since stating what is in place is that screen's job. The card's
title is the screen's title, in the same `SnoozemoTitleRow` every other screen uses, with
`Skip` as its trailing action (maintainer, 2026-09-06) — absent on card 1, where offering to
leave beside the one line that says what the app is invites skipping before there is anything
to skip. Along the bottom: `Back`, the progress dots, `Next`, so the two controls that step
through the flow sit either side of the thing that says where in it you are. `Back` runs the
same decision the system gesture does, and still exits card 1, so D7's way out is there
whether or not it is advertised. Once the flow is left, `MainScreen`
carries a dismissible hint pointing at the (?) icon, because a replay behind an icon is
discoverable only by someone who already knows it is there. **A tile tap before the first-run flow
is finished resumes it rather than snoozing** (maintainer, 2026-09-07; broadened 2026-09-15).
Originally only a tap that *could not* snooze redirected; now every arm tap during the unfinished
flow does, **even one that could arm** — Do Not Disturb access already granted on an earlier card —
so a user part-way through the cards is taken back to where they were rather than starting a snooze
mid-setup. The decision costs no disk read on the arm path, so it never slows arming (§6.9); where
it cannot be reached in time — a cold tap that outruns setup — it falls open toward arming, which on
a fresh install the first-run gate below then recovers by opening the cards regardless. The
tap opens the app (§4.1): the running instance takes it, and a tap arriving after the process is
gone rebuilds the flow at the card it was left on, which is remembered until the flow is left —
**including a replay**, which is neither unseen nor a fresh install, so the remembered card is what
reopens it rather than the first-run gate. The tap is not silent either (principle 2): the card it
lands back on carries a line saying to finish setup first. Outside the flow — once it is finished —
a tap that still cannot snooze lands on the recap, which is where the repair is. **The cross-process half is kept deliberately**
(maintainer, 2026-09-07), after review found edge after edge in it: resuming across process death
means reconstructing, from a breadcrumb and the ids of the two intents Android can redeliver, state
the platform itself owns. The alternative is to resume only while the process is alive — the launch
mode and the new-intent hand-off, none of the persistence — which deletes that class of edge along
with the case it exists for: a user whose process died mid-tutorial would be sent to the recap
instead. Kept for now, revisit if the mechanism keeps producing them. The flow is shown once, on
a persisted flag, and replayable from a **(?) icon in `MainScreen`'s title row** — the person who
needs it again is on the home screen wondering what to do, not in Settings. The shape is decided;
the exact words are proposed — the 2026-09-05 copy was reworked by the 2026-09-15 overhaul, so it
is to be seen on a device before any of it is translated (`AGENTS.md`, *Translations*).

**The flow runs once per install, and the flag is written when it is left rather than when it is
entered.** A flag spent on arrival would be lost to a process death mid-flow, and the user would
never see the cards they were part-way through — a flow that can be lost to a crash is worse than
one shown twice. `Skip` and the last card both write it, since both are the user saying they are
done — and answering the consent card counts as done, since it is the last card and asking the
user to then find `Done` is asking them to confirm a choice they just made (maintainer,
2026-09-05); that exit is unconditional, because an answer matching what was already stored
changes nothing to reconcile and a value-gated exit would look dead to the user who had answered
before. The help icon replays without clearing the flag, because a replay is not a fresh install. The one
automatic route to `PermissionsScreen` (§8.2's once-only decision) is **held** while the flow is
up rather than spent, so an access reading landing mid-flow cannot silently use it up and leave
the recap unreachable.

**`MainScreen`'s title row carries the icons: help, then settings** (maintainer, 2026-09-05). Both
were full-width controls at the foot of the column, *below* the arm/end button, which is the wrong
place for two reasons: reaching either meant scrolling past everything including the exit they sat
under, and each took the full width immediately beneath the one control that has to be unmissable
(§7). In the title row they are where the screen opens and where a user already looks, and the
arm/end button gets the width to itself. The row still scrolls with the column — pinning it would
buy a guarantee for the two rarely-touched controls out of viewport the exit has since been given
(§4.4), in exactly the short-window and large-font cases where that height is scarcest, and this
section ranks those the other way round. Each icon carries its label as its accessible name, since an icon-only control is nameless
to a screen reader otherwise; the help icon lands with the flow it opens, not before it.

**Both `SettingsScreen` and `MainScreen` carry the update banner** (landed 2026-08-23, extended
to the home screen 2026-08-30): when
Play has a newer Snoozemo waiting, a card offers to fetch it, tracks the download, and then offers
the **restart** that installs it. Always the *flexible* kind — background download, install on a
restart the user chooses — never the immediate kind, which would take the screen over mid-snooze.
Dismiss silences that build and only that build, and only while there is still something to tap:
once the update has downloaded, Restart is the only way to finish it, so the banner drops Dismiss
rather than let a tap strand a fetch already paid for. The check asks the installed Play Store app,
so it sends nothing of the user's anywhere and needs no permission of its own.

It sits on the home screen for the same reason the crash banner does: which screen the user lands
on is not something the feature should have to reason about, and `MainScreen` is the one they land
on by default — an update offered only behind Settings is offered only to whoever was already
going there. Below the tile banner rather than above it, because a missing tile blocks the
product's whole first impression while an update is worth acting on with nothing broken meanwhile.

The screen leads with a **banner** urging the tile, dismissed **once and forever**, above a tile
**entry that is permanent** (maintainer, 2026-08-13) — the banner lives on `MainScreen`, the entry
on `SettingsScreen`, in different screens now that the split above landed, but the relationship is
unchanged. Those go together: a banner that can be sent away for good is only safe because the entry
outlives it, and an entry that were itself conditional would put the user back in the dead end where
saying no once costs them the tile. The entry states the tile's state either way and offers to add
it only while it is missing — once the tile is there it is a statement, not an offer, because there
is nothing left to create. Its dismissal is not re-raised when the tile is later removed; the entry
is the standing route, so the banner never has to ask twice.

`SettingsScreen`'s foot carries the app version, a link to the hosted privacy policy, and the
app's own mark beside every screen's title (landed 2026-08-23) — the same shape as the sibling
Simmo repo's own Settings screen, so a user who has met one meets the same footer in the other.
None of these are settings to change; they are where the app states what it is and points at its
own policy, same as the tile row above states rather than offers once nothing is left to do.

**The tile is the arm affordance; the notification is the status surface** (maintainer,
2026-08-11). The maintainer runs the tile in its **1×1 form**, which shows the icon alone — no
label, no subtitle — so icon-only is the *expected* presentation here, not a degraded edge case.
One UI may not render `Tile.setSubtitle` at all (§10) and what does render is truncated hard, but
those are secondary: the primary case already shows nothing but a glyph.

So **nothing the user needs to know may live only on the tile.** The place, the countdown, the
reason a snooze degraded, and the way to extend or end it all live in the ongoing notification
(§4.3), which has room, is where the user is already looking, and renders the same on every device.
The tile still sets its label and subtitle for the presentations that show them; it just isn't
load-bearing. This is what principle 2 ("never fail silently") depends on in practice, and it means
the fallback of folding the remaining time into the tile label (§10) is a nicety, not a fix.

**`MainScreen` mirrors the same two facts while the app is open** (landed 2026-08-23): the mode
(`Ends when you leave` / `Wi-Fi only` / `Wi-Fi lost — ending soon` / `Timer only`) and the remaining time, reusing the exact
copy the notification and the tile already render rather than a third phrasing for the same state.
Not a live per-second countdown, unlike the notification's own chronometer — it repaints on a
record change and on a once-a-minute tick while the activity is visible, which matches the
display's own granularity (`Xh Ym left`) rather than repainting faster than the text can change. A
per-second clock here too would just be one more thing to keep in sync with the notification's for
no benefit the user doesn't already have. The record's own place name is left out of it, on
purpose: it is always literally `"Here"` today (saved/named places are unbuilt — `TODO.md`, "Saved
places"), and the notification doesn't show it either, so surfacing it here first would only read
as filler.

**The remaining-time countdown is shown only when the cap is the most-specific end the snooze
has** (maintainer, 2026-09-13). The cap alarm always fires (principle 1, §7), but on a snooze
ending on departure with a fix, or on motion, that alarm is a passive eight-hour failsafe from an
arm at an arbitrary minute — not a time the user chose or expects to reach — so fronting its
countdown announces a deadline over a snooze whose plan is to end when the phone walks out the
door. So the countdown appears in two cases, and only these:

- **A time the user chose** — a chosen timer, or a chosen deadline still standing behind an exit
  that survived a switch to `Until I move` (the fail-open of §4.4, or a process death mid-change).
  A chosen time is always shown, even after repeated `+30 min` has walked it back up to the failsafe
  ceiling, so the snooze can never end at a time the user cannot see.
- **The failsafe, when it is the only automatic end** — nothing is watching for a departure and no
  movement exit is armed. This covers a snooze degraded to duration-only *and* a snooze still
  settling with no anchor captured yet: in both, leaving cannot be detected, so the failsafe is what
  ends the snooze and its time is the only concrete thing the card can name.

A snooze still watching a departure (with a fix) or a movement exit, its cap sitting at the failsafe
ceiling, shows no time: the card names *how* it will end — `Ends when you leave`, `Snoozing until
you move` — and that plan, not the clock, is the point. The end-adjuster's top row is narrower still:
it opens only on a time that is the plan (§4.4), so a settling snooze surfaces the failsafe time
without the adjuster opening on eight arbitrary hours. The countdown always shows its hours field
(`0h 45m left`, never a bare `45m`) so it cannot be misread as the departure distance in meters. The
status line and the notification (§4.3) carry it; the **tile** shows it for a plain timer only, not
for a chosen deadline left behind an armed exit, because the shade has no room for the qualifier that
would keep the two apart — a narrowing the other two surfaces do not share. §7's guarantee that the
cap always fires is unchanged, and a degraded card still names its cause (§4.3) whether or not it
fronts a time.

**The status block is the screen's headline, centered and larger** (maintainer, 2026-09-05).
Whether a snooze is running is the one thing this screen exists to say, and at body size across
the full column it read as another paragraph rather than as the answer — so it steps up two
type roles, above every other line of content, and sits in the middle where a glance lands. The
app's own name in the title row stays larger still: this is the loudest thing the screen *says*,
not the loudest thing on it. Idle says `Not snoozing`;
running prefers the whole thing as one sentence, `Snoozing until you leave`, and falls back to
the title over its condition — `Snoozing` above `Ends when you leave` — only where that sentence
will not fit. The fallback is a **deliberate** split rather than a wrap, so the width is measured
before the text is composed; a wrap would break it wherever the words happened to land. The
one-sentence form is taken by every state whose whole statement fits on the line — full tracking,
and the motion and plain-timer snoozes below; a degraded snooze always takes the two-row shape and
states its mode — and its reason — on the second row, since `Snoozing, Wi-Fi only` and `Timer only —
no location` do not compose. **A snooze started with `Until I move` gets its own sentence**, `Snoozing until you
move` (maintainer, 2026-09-11 — tapping `Until I move` changed nothing this screen said). It
names the exit that was tapped and only that one: significant motion is the stricter trigger,
so it already covers leaving, and enumerating both spends a line to say what one says.

**A watch the process may not survive says so here too**: `Ends when you leave — tracking may
pause`, the card's clause (§4.3) on the card's own condition. It applies when the foreground
service a watch needs was refused and the snooze makes a promise a killed process would break: a
watch still running in process (a watched mode, or a fenced snooze degraded by a cause it recovers
from), a motion exit, or a capture still out — exactly what the service asks protection for. The notification can be swiped away or never
looked at, and this is the screen a user opens when a snooze did not end. A warning is never part
of the one-sentence form, so this state always takes the two-row shape. The screen asks the
running service rather than reading the record, which must not carry a copy of live service state.

**A plain timer-only snooze names its end time**, `Snoozing until 4:30 PM` (maintainer,
2026-09-12) — the fold the notification does (§4.3), applied here for the same reason: `Snoozing`
over `Timer only` said nothing the cap's own time does not say better. Only the *plain* case, with
no degraded reason to carry and no movement exit: a timer-only snooze that is also degraded keeps
`Timer only — <reason>` on the second row, since the reason cannot fold into the headline. Where
the sentence will not fit — a narrow screen, a large accessibility font — the split names the same
time, `Snoozing` over `Until 4:30 PM`, the way the motion and full fallbacks name their exit, so the
end time survives the narrow layout rather than reverting to `Timer only`. The time is the cap,
formatted through the same phone helper as the chooser and the notification.

**The sentence is offered only where it is the whole statement.** It *replaces* the condition
line rather than sitting above it, so anything the condition carries and the sentence does not
is hidden rather than moved — which is the rule full tracking was always really meeting, since
it carries no degraded reason and its mode word *is* the exit. Where the sentence will not fit
— a narrow screen, a large accessibility font — the two-row fallback names the same exit,
`Ends when you move` rather than `Ends when you leave`: a split rendering of one statement must
not quietly become a different one.

**A motion snooze reports its own exit and nothing else** (maintainer, 2026-09-11), so it meets
that bar in every mode but one: the degraded mode and its cause are not withheld behind the
sentence, they are not reported at all. The reasoning is that they describe how *departure* is being
watched, and a location fix — or the lack of one — has no bearing on whether the significant-
motion sensor fires; what `Until I move` does need, the location grant for the `location`-typed
service it rides on, is already checked at the tap rather than reported as a running
degradation. **What it costs, stated plainly:** today the motion exit is *additive*, so
departure is still a live exit underneath, and its degradation stops being visible on this
screen while remaining able to end the snooze. That cost ends when tapping a row replaces the
other exits rather than adding to them — the open question `TODO.md` records as *Decide what
tapping an end condition means* — and this copy is deliberately written for that destination.
The same rule takes the departure readout down with it: a distance to the departure threshold is
departure information, so a card reading `Snoozing until you move` does not then put a number on
an exit it is not reporting.

**`WIFI_GRACE` is the one mode it does not take over**, and the distinction is deadline versus
description. Every other mode says how departure is being *watched*; this one is a five-minute
countdown that ends the snooze on expiry whether or not the phone ever moves. So a motion snooze
in grace keeps `Wi-Fi lost — ending soon`. It is not shown *alongside* the motion wording, for
the same reason no card enumerates two endings: the grace deadline is both the nearer exit and
the certain one, so motion firing first would change which reason ended the snooze, not whether
it is about to end. The urgent line is the one the card has room for.

**Including the degraded reason, on the same line and in the same words** (landed 2026-08-30). The
mode line joins its cause exactly as §4.3's card does — `Timer only — no location` — from the same
mapping, so the two surfaces cannot drift into phrasing one snooze two ways. Reason enough on its
own: the ongoing notification is swipeable, silenceable by the user's own channel settings, and
sometimes simply not the surface they opened, so a screen that showed only `Timer only` would read
as a setting somebody chose rather than as the thing that went wrong. The same three causes earn a
line and the same modes append it — `FULL` carries no cause by construction, `WIFI_GRACE` already
names what matters — which is stated once in §4.3 and holds here.

**And it says so when no snooze is running** (landed 2026-08-25): the same line reads `Not
snoozing`. Idle used to render as an empty gap, which made "nothing is running" and "the record
hasn't been read yet" look identical — the only thing separating them was whether the Snooze
button happened to be enabled, which is principle 2's failure in miniature: the app's actual state
knowable only by inference. The unread case keeps the gap, deliberately: an idle claim over a
snooze this screen has not finished reading is the one wrong thing the line could say, and it is
the wrong direction to be wrong in.

**A tracked snooze shows how far there is left to go** (landed 2026-09-06). Under the full
tracking mode, and only there, a line under the status block reports the departure test's own
arithmetic for the last fix: `200 m away ±22 m · 23 m to go`, or `400 m away ±25 m · confirming`
once a fix has cleared the band and the second one is what remains. The `±` is the combined
uncertainty the test itself thresholds (§6.6) — both endpoints' accuracies, not just this fix's. It exists because the threshold is
otherwise invisible. "Ends when you leave" does not say how far leaving is, so a user standing
in the garden, or one watching a snooze survive a walk to the corner shop, has no way to tell a
working app from a broken one — which is principle 2's failure, arrived at by omission rather
than by silence. It is also the only way to *see* the mechanism work without walking out of
range, which makes it the honest demonstration a screen recording can be made from.

**Distance and how much further, not distance and a fixed edge.** The test subtracts the
combined uncertainty before comparing (§6.6), so the meters still to go belong to *this reading*
rather than to the anchor: a vague fix genuinely needs more distance than a sharp one, and naming
the nominal radius would promise a departure the current fix could not deliver. One `±` figure
rather than two, on purpose — the anchor's half is fixed for the whole snooze while the fix's
moves every reading, so the split is diagnostic where the total is what the threshold is against,
and this is the tightest copy surface in the app. Three consequences follow, and
each is the safe direction. The number is the engine's own, taken from the step that acted on the
fix rather than re-derived — two numbers that could disagree is worse than one. A reading a step
*refused* to act on carries none: a stale fix's presence half is discarded (§6.1), so showing its
distance would put a number the engine did not believe in front of the user as though it were
live. And a reading ages off the screen after five minutes rather than sitting there, because a
distance from a tracking gap describes where the phone *was*.

**In whichever units the phone is set to** (landed 2026-09-06). Only the US measurement system
takes feet; the UK's is `UK` rather than `SI` — it keeps miles for road distance — but a walk down
the street is read in meters there, so it falls in with everyone else. The distance and its unit are
formatted together and interpolated as a single placeholder, so there is one pair of sentences
rather than a metric and an imperial copy of each — which is also the shape a translator needs,
since where a unit sits in a sentence is not the same in every language.

**Rounded no finer than the fix itself** (maintainer, 2026-09-09). One rule — *never show a step
finer than your uncertainty* — replaces the whole-unit rounding the meters-only version shipped
with, which was never a decision anyone made and put four significant figures in front of a `±`
that denied them. The step is the smallest rung **at least** as coarse as the combined confidence
radius; a rung below it would be precisely what the rule forbids, so the ladder rounds up. Metric
climbs `5 · 10 · 25 · 50 · 100 · 250 · 500 · …`, imperial `15 · 25 · 50 · 100 · 250 · 500 · 1000 ·
…`, and above the floor they agree. **Neither has a top a reader can reach**: each repeats its shape by
decade, because the `±` is printed *as* the step, so a ladder that stopped would state an
uncertainty smaller than the real one — the very failure this rule exists to prevent. It is
reachable, too: the anchor is capped at 200 m but a fix's own accuracy is not, so a cell-tower fix
combines past 500 m with nothing refusing it. A ladder returning a whole number has to stop
*somewhere*, so the two questions are kept apart — how far the numbers can go is about the type,
and how wide an uncertainty is worth describing at all is about the product. The second is the
readout's ceiling, set well inside the first, so a step always exists for any reading a surface
will show. **Two ladders rather than one converted**: snapping in meters and
converting yields steps nobody recognizes (25 m is 82 ft), and the floors differ because a floor is
a claim about resolution — 5 ft is 1.5 m, sharper than the metric ladder refuses to claim.

The separation and the `±` ride that step, and the `±` is printed *as* it, so the pair describes
one reading consistently. **So do the meters still to go**, rounded *down* rather than to
nearest — the reader is asking "am I nearly there?", and rounding up would answer by over-stating
what is left, the wrong direction for an app whose ambiguity resolves toward ending the snooze
(D7). An earlier draft left that figure at whole units, arguing that its deficit already has the
uncertainty subtracted; that confused subtracting uncertainty with choosing a display resolution,
and left the number the whole rule was written for showing a one-meter step. **Below one step the readout gives a bound rather than a
number** — `< 5 m`, the step itself — because that is the one true thing a fix that coarse can say;
`0 m` contradicts a snooze that has not ended and `1 m` is a rounding artifact wearing a unit.

**A reading whose numbers are not numbers has no readout at all.** A non-finite coordinate or
accuracy poisons the whole observation rather than one field of it, so both surfaces ask one
question — is this reportable — before formatting anything. The observation itself is deliberately
kept: a fix like that must still fall out inconclusive, still count toward degradation and still
write its `distance=unknown` line (§4.6), because a throw on the fix path leaves the snooze armed
with nothing running to end it. So the guard is a question a formatter asks, not a rejection where
the reading is built.

**In memory only — and, since 2026-09-08, no longer only on the screen.** It is never written to
disk, and it lives in memory for as long as the process does, which means a snooze that outlives a
process death comes back with no number until the next fix — the truth, rather than a stale one.
See §12 for why a distance is a different kind of value from a position.

What reversed is *where it may be shown*. This read "nowhere but the screen", on the grounds that
fixes arrive every 90 s while a departure is being tested (§6.7), so a notification reposting per
fix would be exactly the flapping the restated-level design exists to prevent. The maintainer asked
for it on the card anyway, and the objection turned out to be answerable rather than fundamental:
`setOnlyAlertOnce` makes every repost after the first silent, so one costs a builder and a binder
call and never sounds, vibrates or re-sorts the shade. The flapping that design guards against is
*alerting* flapping, and this is not that. The other half of the original decision stands
unchanged — the reading is still never counted as news: no event, no transition, no tracking
report. §4.6 carries what the card shows and when it is reposted.

**The active tile inverts, and that is the platform's doing, not ours.** A Quick Settings tile
cannot specify a background: the system draws it from `Tile.state`, so `STATE_ACTIVE` while a
snooze runs gives the same light-when-off / dark-when-on treatment as the system's own Do Not
Disturb tile (maintainer, 2026-08-12). Matching it is deliberate — a user reading the shade for
"why is my phone quiet" sees the two tiles agree — and it is free, so nothing here is worth
hand-rolling. What it costs is a constraint on the icon: the system tints the glyph to contrast
with whichever background it just drew, so the *same* asset is rendered dark-on-light and
light-on-dark, and it has to hold up both ways.

Two consequences for the icon itself. It carries the armed/inactive distinction alone, so the
tinted-silhouette treatment (§4.2's icon note) has to read at a glance in both states with no text
beside it — and in both tints, which is the sharper half of that requirement, since a mark can
survive one and fill in on the other. And the countdown is *only* in the notification **as ambient
status** — visible without the user doing anything, which is what a status bar icon and an ongoing
card both are. `MainScreen` mirrors the same two facts now (landed 2026-08-23, above), but only
while the user has already opened the app to look; a snooze whose notification the user has never
granted permission for still has no *ambient* status at all — nothing on screen, nothing in the
status bar — until they think to check. That gap is why `POST_NOTIFICATIONS` is requested rather
than merely declared (§5.2), not the mere existence of a countdown somewhere in the app.

### 4.3 Notification (while armed)

Channel `snooze_active`, `IMPORTANCE_DEFAULT`, ongoing, not dismissible while the service runs.

```
🌙  Snoozing
    Ends when you leave
    [ End now ]   [ Still here ]   [ Until 17:00 ]
```

**The second action keeps the snooze going, in the terms of whatever ends it** (maintainer,
2026-10-13). A snooze ending on a time gets `+30 min`, which matches the chooser's step (§4.4), so
extending uses the same mental unit as choosing. A snooze ending on leaving gets `Still here`, which
is `Until I leave`'s own retake (§4.4): the place stretches to cover where the phone is now
(`AnchorRetake`) and departure goes on being watched from there. This replaced `+30 min` on those
cards because the step could never move them — a departure snooze arms with its failsafe already at
the ceiling `+30 min` clamps to, so the button only ever answered `Already at the time limit`, and
even below the ceiling a later cap does nothing about a departure. The user asked for "a way to
extend the snooze from the notification" and, for a location snooze, for "the existing extend
radius logic"; this is both. **Absent when neither would do anything** — a snooze degraded to its
timer with the cap at its ceiling carries `End now` alone — on the rule the calendar action follows
below: a button that can only fail is worse than no button. Which of the two applies is one pure
decision (`EndingSoon.keepSnoozing`), shared with the "ending soon" card below, so the two cards
cannot offer different answers for the same snooze.

**The third action is the next meeting's end, and it is there only when there is one worth
offering** (maintainer, 2026-08-31). The idea is the case the app is most often used for: a snooze
taken *for* a meeting should be able to end when the meeting does, without the user working out
the time and stepping to it. Snoozemo reads `READ_CALENDAR` for event **end times only** —
bounded by the snooze's own cap, since nothing past it can be offered — and shows the earliest end
that is both later than the 30-minute floor and earlier than the cap. Anything else is a button
that can only fail or that would change no deadline at all, and either is worse than two buttons
that work.

**Absent, never disabled, and never a promise.** No calendar permission, no meeting, nothing
inside the cap: the card carries its usual two actions and says nothing about a capability the
user did not ask for. That is also why this is the one permission whose absence costs a single
action rather than a mode — it is stated on the permissions screen as a gap in what is *offered*,
not a degraded snooze.

**The time is formatted by the phone, not by Snoozemo**, through the same helper the chooser uses —
so the button reads `17:00` or `5:00 PM` exactly as the rest of the device does, and the two
surfaces cannot render the same instant two ways.

**The read happens after the card is posted, never before it.** A `ContentResolver` query into
another app's provider is precisely the kind of call §6.9 keeps off the arm path, so the
notification goes up with the two actions it has always had and gains the third a moment later if
there is one — the same show-now-fill-in-later trade every screen here makes. The answer is cached
against the snooze's identity *and* its current cap, so a `+30 min` re-asks and a card reposted on
every state change does not. Once the offered time comes within the 30-minute floor, the card drops
it and offers the next meeting's end, if there is one.

**The action carries the snooze it was offered for, and the service declines a claim that no
longer matches** (§4.4's identity check). A notification is exactly where that matters: the card
sits in the shade while the phone is in a pocket, and a snooze that ended and was replaced in
between must not take a time chosen for the previous one. A refusal this action meets — an offered
time that has since fallen inside the floor — is said in the shade, because unlike a chooser row it
has nowhere to say it inline.

Tapping the card itself, rather than one of its actions, opens `MainScreen` (landed
2026-08-23) — the notification is the one thing a snoozing user is already looking at, so it is
also the natural route back into the app for anyone who wants more than `End now` or a way to keep
going.

**Tap-to-open is a plain foreground activity launch, not routed through the trampoline the
actions use.** `End now`, `+30 min` and `Still here` fire `PendingIntent.getService` indirectly through
`TileTrampolineActivity`, because a background service start the platform or an OEM refuses is
*consumed silently* — no app code ever learns it was refused — and the trampoline is what notices
and recovers. An activity launch from a notification tap carries no such refusal case: the platform
always honors it, so there is nothing here for a trampoline to catch.

**The countdown is the platform's chronometer, not text Snoozemo formats.** A notification is only
rebuilt on a state change, so a remaining time written into the body is the value it had when the
snooze was armed — still reading `8h 0m left` seven hours later, which is worse than showing nothing
because it looks current. `setUsesChronometer` against the absolute cap ticks by itself and cannot
go stale. It also means the body says only what *kind* of snooze this is — `Ends when you leave`,
`Wi-Fi only`, `Wi-Fi lost — ending soon`, `Timer only` — which is the part that actually needs words.
The chronometer is set only when the cap is the most-specific end (§4.2) — a time the user chose, or
the failsafe when nothing watches a departure (a degraded or still-settling snooze); a snooze still
watching a departure or a movement exit, whose cap is the passive failsafe, shows no time at all,
since that cap is not the plan.

**A plain timer-only snooze folds those two lines into one** (maintainer, 2026-09-12). When the body
would say exactly `Timer only` — duration tracking with no degraded reason, no ringer shortfall, no
unprotected watch, and no `, or when you move` exit — `Snoozing` over `Timer only` said nothing the
cap's own end time does not say better. So that card drops the body and names the end time in the
title instead: `Snoozing until 4:30 PM`. The moment there is anything the title cannot carry — a
degraded reason, a ringer or watch caveat, a movement exit — the title returns to `Snoozing` and the
mode line reappears below it, exactly as before. The time is the cap, formatted by the phone through
the same helper as the `Until 17:00` action, so the surfaces never render one instant two ways.

**A degraded card names the reason, not just the mode** (maintainer, 2026-08-30). The mode alone
cannot carry it: `NO_LOCATION_FIX` and `FIXES_TOO_VAGUE` collapse to the same mode and mean
opposite things to a user — location is broken, versus location is working and simply cannot place
you where you are standing, which is not a fault at all. A line that reads identically either way
is the degraded report failing at the one job §8.1 gives it. So the reason is appended to the mode:
`Timer only — weak location signal`.

Four causes earn a line — `location is off`, `no location`, `weak location signal`, `background
location off`. `NOTHING_WATCHING` does not, and that omission is deliberate: it is the app's own
wiring, not anything the user did or can act on, and `Timer only` already says everything true
about it. `WIFI_GRACE` is excluded as a mode for the same kind of reason: `Wi-Fi lost — ending
soon` already names what matters, and a second clause on a state that resolves in minutes costs
length for nothing.

**`NO_LOCATION_IN_BACKGROUND` was the fifth, and its silence was reversed** (maintainer,
2026-08-30). It had been held back on the rule that naming a state without its way out is worse
than the mode alone — this one recovers only through a `Resume tracking` affordance no UI offers
yet. What that reasoning missed is that *naming the missing permission is itself most of the way
out*: a user told `background location off` knows what to grant, where `Timer only` alone tells
them nothing and reads as a choice somebody made. The rest of the way out is still owed, and
honestly so — granting the permission does not restart tracking until `Resume tracking` exists
(`TODO.md`), so the line is a true diagnosis with an incomplete remedy rather than a false one.

The reason travels **on the snooze record**, not beside it, because the card is reposted from a
restored record after every process death — a reason held only in memory would come back missing
while the mode it explains came back intact, which is the exact half-told state this exists to end.
It follows that a *cause* change is news even when the mode does not move; the alternative leaves
the card asserting the wrong reason until the mode happens to change.

**This card only alerts once.** It is reposted on every ARMED/CHECKING transition while a snooze
runs — routine presence re-checks, not events the user needs alerted to — and the channel bypasses
Snoozemo's own Do Not Disturb (§5.7), so a repost that re-sounded or re-vibrated on every re-check
would be genuinely noisy rather than merely a latent one DND used to catch by accident. Only the
first post of the card alerts; later ones update the countdown and text quietly.

#### Ending soon

**A snooze about to end says so first, with a buzz** (maintainer, 2026-10-13: "We should vibrate
when the snooze is ending, e.g. when there's 5 minutes left or we're confirming the geofence").
The phone coming back to life unannounced can startle in the wrong room, and a warning a little
ahead of it lets the user keep the snooze going, end it on their own terms, or step out first.
Nothing alerted near the end before this; the ongoing card only alerts once (below).

**Three moments warn, each the near end of a different exit:**

| Moment | Warning | Way to keep going |
|---|---|---|
| The cap is 5 minutes away — a chosen time *or* the failsafe | `Ends at 4:30 PM`, counting down | `+30 min`, while there is room under the ceiling |
| Wi-Fi grace starts (§6.6) — the snooze ends in 5 minutes unless something answers | `Wi-Fi lost`, counting down | `Still here` |
| A departure is confirming — one qualifying fix is outside the place and the next, 30 s on, ends the snooze (§6.6) | `Looks like you're leaving` | `Still here` |

All three carry `End now` too, and the title `Snooze ending soon`. **The failsafe is included**, not
only a time the user chose: a passive eight-hour cap reaching its end is exactly the surprise this
exists to soften, and it settles the separate "surface the time-based failsafe" to-do the same way.
At its ceiling it has no way to keep going — the backstop is the one bound nothing here moves (§7)
— so that warning offers `End now` alone.

**What does not warn is as deliberate.** A Wi-Fi drop or a geofence exit on its own *starts* the
departure test rather than concluding it, and a warning there would buzz on every router blip.
`When I move` ends on the motion event itself, so there is no moment before it to warn in. And a
snooze narrowed to its timer is never warned about a departure, since a departure no longer ends it.

**A buzz, not a sound, on a channel of its own.** `snooze_ending` is `IMPORTANCE_DEFAULT` — posted
visibly, no heads-up — with vibration on and no sound, because the user is still somewhere they
chose quiet for: a beep five minutes before the meeting ends is the interruption the snooze was for.
It bypasses Do Not Disturb (§5.7), because the Do Not Disturb it has to reach through is Snoozemo's
own. Its own channel rather than the ongoing card re-alerting, so the warning can come and go — a
confirmation that turns out to be a GPS jump takes it down — without the status card flickering,
and so a user who does not want it switches off this one channel and loses nothing else. That
per-channel switch is the off switch for now; an in-app setting is not built (`TODO.md`).

**The ringer ceiling still applies to the buzz.** Under the default `Vibrate` ceiling (§5.9) a
notification vibrates if the user's own vibrate setting is on; under `Silent`, nothing does, so the
warning posts without buzzing. That is the user's own choice of silence, not something this card
overrides — and the card is still in the shade.

**The warning comes down the moment it stops being true**: the condition clearing (a fix back
home, Wi-Fi back, the cap moved out), the snooze narrowed to a time, `Still here` tapped, or the
snooze ending, whose one takedown removes it with the ongoing card. A restart reposts a warning
still standing without buzzing again (`setOnlyAlertOnce`) and takes down one an earlier process left
up for a cause that has since cleared. A presence warning's levels are believed only from a watch
that is running: `Still here` takes the watch down while the new place is captured, and the
previous watch's open window is stale, not news. So taking a watch down takes its warning down
with it, whichever process posted the card. And the warning is decided once per presence update,
after every level of it is in — never on one level's change alone, which on a restart read a
still-true warning as cleared and buzzed it a second time (Codex, PR #330).

**The timed warning rides on the cap alarm.** Every path that moves a deadline already re-arms the
cap, so arming the warning beside it, 5 minutes earlier, moves the warning with every `+30 min`,
chosen time, restore, clock change and reboot without teaching each of them. Inexact, so it is
"about five minutes": it never fires early, it is dropped if the snooze it was armed for has ended
or its deadline has moved, and a restore inside the last five minutes arms nothing rather than buzz
twice. A card already showing is rebuilt in place on a clock or time-zone change, so its `Ends at
…` follows the new reading instead of naming the old deadline.

**But a plain alarm, never the cap's allow-while-idle kind** (Codex, PR #330). Android rate-limits
allow-while-idle alarms per app — "such as 15 minutes" in idle, by `AlarmManager`'s own reference —
so a warning spending that budget five minutes ahead could hold the cap itself back past its
deadline. The trade is stated rather than hidden: in deep Doze the warning waits for the next
maintenance window, so it can arrive late or after the snooze has ended (and then says nothing).
A missed courtesy is the right price; a late cap is principle 1's failure. It is armed after the
rule goes on, never between the tap and `STATE_TRUE` (§6.9). Battery: one more inexact alarm per
cap change, and nothing for presence — those warnings ride on levels the engine already reports.

**Not yet verified on a device**: that the buzz reaches through Snoozemo's own rule, and what it
does under an unrelated Do Not Disturb (`TODO.md`, hardware verification).

**Not `IMPORTANCE_LOW`, deliberately** (maintainer, 2026-08-12) — this started low, on the reasoning
that an ongoing status card should stay out of the way, and that was wrong for this particular card.

Low importance groups it, which costs two things this notification cannot afford: it is **less
discoverable**, and both `End now` and `+30 min` sit behind an extra tap to expand the group. That
is the wrong shape for a product whose whole claim is one tap to arm and one tap to end. It also
has real work to do beyond looking tidy — it is what tells the user the snooze **is** working, and
what explains why their other notifications have gone quiet. A card that answers "why is my phone
silent?" is worth nothing filed where it isn't found.

The usual cost of raising importance doesn't apply here either: during a snooze the premise is that
the user **isn't looking at their phone**, and the phone is in Do Not Disturb regardless, so a more
prominent card interrupts nothing. The trade is discoverability against adjacency to the system's
own entry, and discoverability wins.

One practical consequence: **a channel's importance is fixed at creation.** Once the user can see a
channel the level is theirs, and later calls with a different value are ignored — so a device that
already ran a build at the old level keeps it until its app data is cleared. Pre-release that is a
testing note and nothing more. After release the same change would need a new channel id, and by
then leaving existing users where they are is the *correct* behavior, not a workaround.

Endings and failures are unaffected: they stay on `snooze_ended` (`IMPORTANCE_DEFAULT`), which they
already were.

**The status bar carries the mark for free.** An ongoing notification puts its small icon in the
status bar, so the tile's glyph is on screen for the whole snooze — a persistent, always-visible
"this is why your phone is quiet" that costs nothing extra and survives the shade being closed.
That makes it a third place the same 24 dp silhouette has to read (§4.2's tile, both tints, and
here), at the smallest size of the three and tinted to a single color by the system. It is also the
one status surface that disappears entirely if `POST_NOTIFICATIONS` is denied, which is the other
half of why the permission is requested rather than merely declared (§5.2).

Endings and failures are not part of that question: they stay on `snooze_ended`
(`IMPORTANCE_DEFAULT`), because those have to be *noticed* rather than filed.

The cost is that the silent section collapses, so the countdown and `End now` / `+30 min` may need
an expand to reach. On a 1×1 tile that carries no status (§4.2) this notification is the only place
the snooze is legible, so how much survives collapsing is a real question and a device check
(`TODO.md`) — including whether the shade ever bundles the two cards together.

### 4.4 Choosing an end condition

"Until I leave" is the thesis, but it is not always the *best available* answer. If you are in a
meeting that ends at 14:00, "until 14:00" is sharper than "until I walk out" — you might not walk out
for another hour. So the chooser offers a time as well as a place, without taxing the common case.

**The rule (D9, revised 2026-09-14): with `Ask when to unsnooze` off, the tile arms immediately with
a sane default — goal 1, untouched. With it on, the tile opens the main screen as the end-condition
chooser and arms *nothing* until you pick a row (choose-then-arm).** This replaces the earlier D9,
where the tile armed first and a bottom sheet refined the running snooze afterward. That sheet is now
deleted; the main-screen chooser is the one surface for choosing an end, and it serves both cases —
opened from the tile and opened from the app. The reason for choose-then-arm is what "ask when to
unsnooze" should mean: a question asked *before* committing, not a refinement of a snooze already
running. A user who has opted into being asked has opted out of the instant one-tap arm for that
tap, so the choose-then-arm delay is theirs to have asked for; the off default keeps the one-tap
path exactly as it was.

**An end-condition row choice finishes the view, in both cases** (maintainer, 2026-09-14).
Tapping a row that commits an end condition collapses the screen back to where the user was —
whether starting a snooze from idle or adjusting one already running. Closing on a row is
`applied`-only: a `gone`, `partial`, or `refused` outcome (below) keeps the screen up, because
each is something the user still needs to see. What makes the close safe is that a row carries an
`EndChoiceOutcome`, so the screen closes on the service's *confirmed* answer, never on the bare
service start.

**The plain `Snooze` button and `End now` do not close.** Both are committing actions, but neither
carries an `EndChoiceOutcome`: the plain `Snooze` is the unqualified one-tap arm, and `End now`
releases asynchronously (its start returns before the zen rule is actually off). With no confirmed
signal to close on, closing on the bare service start would drop the only in-app surface for a
failure the platform reports late — an arm that is refused after it was accepted, a release the
service rolls back and reschedules — which is invisible where notifications are denied. So they arm
or end and leave the screen up; the store observer flips it to the new state when the record lands.
The `−` / `+` time steppers never commit or close either: they only adjust the time row, and
committing a time takes a row tap.

**The chooser is the main screen's own idle end-condition rows** — the same rows the app screen shows
when nothing is running, now reachable from the tile. A row that needs a permission (location for
`Until I leave` / `Until I move`) prompts for it on the tap and arms once granted; without it, only
the time-based rows arm. Missing Do Not Disturb access surfaces as the screen's banner rather than a
silent refusal.

**Reading which mode the tile is in stays off the arm path** (§6.9). The setting is read from an
in-memory cache (`EndSheetStore`), never disk, and defaults to *off* until the warm-up lands — so a
tap that overtakes a cold start arms instantly rather than waiting, the arm-preserving fallback.

**The chooser does not check the keyguard**, because it cannot: telling a locked tap apart would
need `isKeyguardLocked` before `startService`, and §6.9 keeps that system call off the arm path.
So with the setting on, an arm tap opens the chooser whether the phone is locked or not — it shows
once the user unlocks. The **instant locked arm (§4.2) stays the off default**, where this branch
never runs: a user who has opted into being asked cannot be asked behind the keyguard, and
unlocking to answer is inherent to having opted in. (Losing the instant locked arm for opted-in
users is a trade of §4.2 against §6.9; noted for the maintainer.)

#### v1

```
    🌙  Snoozing at Home

        ⏰  until 14:00          [ − ]  [ + ]
        📍  until I leave
```

- **Off by default, behind `Ask when to unsnooze` in Settings — and it governs the tile.** One tap
  from the shade with nothing in the way is goal 1, and the chooser — however cheap — is something
  between the tap and getting on with what you were doing. A user who wants to be asked says so once;
  a user who doesn't never has to. So on a default install the tile still arms in one tap and the
  trampoline draws nothing at all, finishing as soon as the service start is queued, exactly as it
  did before the chooser existed; the chooser is what you opt the *tile* into. This inverts the debug
  log's own default (§4.6) on purpose: that one is off-by-default's mirror because an uncaptured
  failure is unrepeatable, while a chooser not opened from the tile costs nothing that can't be had
  by turning it on.
- **A sane default, no inference.** The time is seeded at **one hour from now, rounded to the
  nearest half hour** — a tap at 13:12 offers 14:00, not 14:12. Ragged times look like a bug and
  invite pointless fiddling.
- **`−` / `+` adjust in 30-minute steps** without committing — the steppers only move the time row,
  and committing takes a choice-button tap. Floor is 30 minutes from now; ceiling is the 8-hour
  backstop (§7). Two taps covers 13:00–15:00, which is most meetings.
- **Two rows, both live.** Tapping a row commits that end condition
  and finishes the screen. `until I leave` ends the snooze on departure, and the build tracks
  departure, so the chooser always offers it.
- **Choosing a time makes the timer the only exit** (maintainer, 2026-09-11: "The Until (time)
  button should start/switch to a timer only snooze"). It *moves the cap* and it also takes the
  other end conditions off — the movement exit and departure tracking both — so a snooze told to
  end at 14:00 ends at 14:00 and not when the user walks out at 13:40. This reverses the earlier
  reading, where a chosen time added a deadline beside whatever was already armed and the rows
  "differed only in whether there is a time bound below the backstop": that made a row name one
  thing while the snooze did another, which is the confusion the rows exist to remove.

  **A chosen time is mutually exclusive with the event exits, both directions** (maintainer,
  2026-09-13). A chosen time already clears both exits (above); the reverse now holds too — tapping
  `Until I move` (like restoring `Until I leave`) drops any chosen time *and* restores the cap to
  the 8h failsafe. So `Until I move` carries the failsafe,
  never a parallel user-chosen end that would otherwise end the snooze at a time behind
  `Snoozing until you move` — "Until I move should have a failsafe but not a parallel user-chosen
  end time."

  **The exclusivity is the normal case, not an absolute the display can rely on** (maintainer,
  2026-09-13, "A"). Two failure paths leave a shortened chosen cap behind an armed exit despite the
  replacement: a `PARTIAL` end-choice where an exit removal could not persist (below), and a process
  death mid-replacement. So the countdown gate is `capCountdownShown`, not `capIsEffectiveEnd` — it
  also shows a cap shortened below the ceiling (`capExpiresAt < capCeilingAt`, which only a chosen
  time does), so a chosen deadline is shown even behind an exit and the snooze can never end at a
  time the user cannot see (§4.2; Codex, PR #278). The **seed** stays on `capIsEffectiveEnd`: the top
  time row opens on the plan, not on a failure-state cap.

  **The `Until I move` cap restore is ordered to fail safe, and surfaces a failure rather than
  unwinding** (maintainer, 2026-09-13; Codex, PR #278). It *lengthens* the cap (a shortened chosen
  time back to the ceiling), and its durable writes are ordered so that any interruption leaves the
  enforced wake *earlier* than the recorded deadline, never later — the mirror of how a *shortening*
  change is ordered. So the worst an interrupted restore can do is fire early and reschedule to the
  ceiling; it can never leave the phone quiet past the deadline the record promises. The timer-only
  intent is cleared in that same durable write, so a retry over an already-armed exit cannot leave a
  chosen-time flag beside a restored ceiling. And a restore that cannot persist the ceiling **keeps
  the armed exit and surfaces the failure for a retry** rather than rolling a good exit back off: the
  exit the user asked for is real, its shortened cap stays visible (the §4.2 display rule) so the
  snooze is safe and ends early at worst, and the unwinding machinery was itself a source of
  partial-failure states.

  **What stays open is exit-vs-exit exclusivity.** `Until I move` still leaves departure tracking
  armed, so a leave+motion snooze ends on either over the failsafe; whether tapping one exit should
  also clear the *other* exit — and how the user would switch back — is the remaining half of the
  replacement model, unanswered here. What unblocked the chosen-time half was making departure a
  flag: `ActiveSnooze.endsOnDeparture` is user intent, kept apart from `mode`, which stays the
  machinery's capability and is recomputed from the anchor on every presence update. `effectiveMode`
  is where the two meet for anything that renders.

  **Keeping them apart is what lets the card stay honest.** A snooze reading `Timer only` because
  the user chose it and one reading `Timer only` because location died are different situations,
  and principle 2 is that the user can tell — so the choice never overwrites the mode, and the
  debug log records both.

  **The cause is narrowed with the mode, not beside it.** A degradation explains tracking that is
  still *trying*, so it survives exactly as long as something is watching: `effectiveDegradation`
  is null once the user has chosen a timer, and the card reads a plain `Timer only`. Narrowing
  only the mode broke the distinction the paragraph above exists for — a snooze that had been
  `Wi-Fi only` for a weak signal and was then given a time rendered `Timer only — weak signal`,
  reporting the user's own choice as a failure of the machinery. The pair travels together for
  the reason `effectiveMode` exists at all: two halves at a call site is a pair somebody
  eventually takes one of.

  **Every surface reads the choice, the shade included.** The Quick Settings tile derives its own
  `Timer only` qualifier by reading the record off disk rather than binding a service (§6.9), so
  it has to narrow the mode by the choice for itself. Reading the mode alone left the tile showing
  an unqualified countdown, as though a departure were still watched, while the screen and the
  notification said `Timer only`: one record, two answers.

  **`Until I leave` is the way back**, and it is offered from the *capability* rather than from the
  current choice: a snooze narrowed to its timer is exactly the one whose row has something to do.

  **Which half moves first is decided by which failure ends the snooze earlier.** A chosen time
  *removes* exits, and removing one can only ever make a snooze outlast something — so the
  narrowing runs **after** the cap is actually in place. Done first, a refused cap alarm left an
  eight-hour snooze with its eight hours and nothing watching for a departure, which is a phone
  quiet all afternoon after the user walked out. `Until I leave` is the mirror: it *adds* an exit
  and lengthens the cap, so its exits go first. Neither ordering is the general rule; the rule is
  that the dangerous half goes last.

  **It holds within the exits too, not only between the exits and the cap.** `Until I leave` over a
  snooze that has taken a movement exit has two writes to make — departure on, movement off — and
  the removal is again the one whose failure can leave a snooze outlasting something. Done the
  other way round, a movement clear that landed over a departure write that did not left *both*
  exits off under a still-shortened cap: nothing watching at all, produced by the control the user
  reached for to put an exit back.

  **An exit that will not come off is said, not swallowed** — and what says it is the ongoing
  card, not a card of its own. The time the user picked is already in place and a surviving exit
  only ends the snooze *sooner*, so the choice is neither applied nor refused but **partial**:
  the deadline is set, and something can still stop the snooze before it. Refusing would
  misdescribe a deadline that is genuinely set; reporting plain success would hide an ending the
  user cannot predict. **Both removals are attempted whatever either does**: they are
  independent, and abandoning the second because the first failed left a snooze ending on an exit
  nothing had mentioned.

  **Whether the snooze was narrowed to its timer is on the record, not held in UI state**
  (maintainer, 2026-09-12). It used to be a flag held by the chooser, on the reasoning that a
  chosen time over a snooze that also ends on movement is a combination the rows offer
  deliberately — so a record carrying a chosen cap and an armed exit looked the same whether the
  removal failed or the combination was asked for, and only the UI knew which.
  `ActiveSnooze.timerOnlyRequested` now records the intent — *a fixed time and nothing else* — set
  when a time is chosen and cleared when an exit is put back, so `isPartialTimer =
  timerOnlyRequested && (endsOnDeparture || endsOnMotion)` tells the two apart from the record
  alone. Partial then survives a rotation, a process death and a reboot because the record does,
  and shows on the chooser even where notifications are denied and the ongoing card cannot; the
  flag no longer lives in view state at all. The signal to move it was the rate rather than any one
  finding — five consecutive review rounds, each adding a *preserve this flag across that
  transition too* rule to a piece of view state.

  **The durable half of that report is the ongoing notification, and it needs no machinery to
  keep it true.** That card is rebuilt from the record every time it is posted, and it already
  names every armed exit — so an exit that stayed armed goes on being named for exactly as long
  as the record carries it, and stops the instant the record does. The chooser can show it inline —
  a partial choice keeps the screen up rather than finishing it (the close rule above) — but that
  lasts only as long as the screen does, so the notification is the copy that carries the partial
  state once the user has moved on.

  A separate warning card was tried first and removed (maintainer, 2026-09-12). Being a claim
  about the *snooze* rather than about the attempt, it had to be retired by every operation that
  removes an exit, ends a snooze, replaces one, or discards a record — nine review findings in a
  row landed on that set of sites, several of them caused by the previous fix — and where
  notifications are denied it was never seen at all. Deriving the same statement from the record,
  on a card that already exists, deletes the class rather than the instances.

  **Nothing may still be watching, and that is a stronger claim than "nothing was started".** A
  geofence outlives the process that registered it, so a snooze narrowed to its timer has to have
  any existing watch *taken down* — including on a cold restore, where the record says timer-only
  and a fence registered before the last process died may still be running.

  **And no presence evidence ends it — a confirmed departure and a loss of tracking capability
  alike.** Fail open (D7) answers "is it safe to stay armed on state nothing can verify", and a
  snooze narrowed to its timer is verifying nothing: its cap is armed and is what guarantees it
  ends, so ignoring a late report costs nothing the cap does not already cover. Ending on one
  would end the phone's silence early on a condition the user had just replaced. **One place
  decides whether an event ends a given snooze**, because two sites act on these reports — the
  controller, which ends, and the service, which escalates an end the platform refused — and a
  gate taught to only one of them was worse than no gate: the controller ignored the departure
  and the service escalated it a moment later, since a snooze that is still running is the same
  shape as a refused release.

  **The choice takes effect on every surface at once**, including during the arm's anchor-capture
  window, which is where a choice made from the chooser ordinarily lands. The card and the
  tile both say what the snooze now ends on rather than what it was armed for.

  **A pending anchor capture is allowed to finish**, and the process is kept alive until it does.
  Its anchor is what `Until I leave` goes back to, so cancelling it — or losing it to a kill —
  would make the choice a one-way door, which §4.4's replacement model exists to avoid.

  **What stops running.** The geofence comes off and the location requests end, so an eight-hour
  timer-only snooze costs about what a duration-only one costs (§9). The §6.10 backstop stays —
  it re-arms the cap, re-asserts the zen rule and reconciles policy access, none of which a
  timer-only snooze needs less than any other, and all of which matter more when the timer is the
  only thing left ending it.
- **The chooser does its own arithmetic; the service has the final word.** §6.9 forbids *waiting*
  on the service, not reading what it has already written: over a running snooze the chooser reads
  the record to learn the backstop the snooze actually carries and offers nothing later. It seeds
  and steps against the clock from there, and the service re-clamps whatever is committed. Two
  clamps rather than one, on purpose: the chooser's keeps the steppers from offering times the
  service would refuse, and the service's keeps a value chosen against a stale reading from
  outliving it. The ceiling has to be **that record's own `capCeilingAt`** and not a fresh eight
  hours from now,
  because a duplicate arm from a stale tile snapshot keeps the snooze already running (§4.2) —
  offering eight hours over a snooze with one left would promise time the service would clamp
  away. It is the backstop rather than the current cap because a chosen time moves the cap either
  way, so the cap is no longer the edge of what can be chosen.
- **`until I leave` commits — it arms from idle, and restores over a running snooze.** From the
  idle chooser it starts the plain snooze the tile's instant arm makes: departure tracking on, the
  backstop as the cap. Over a snooze already running — narrowed to its timer, or shortened — it is
  the way back, putting departure on and restoring the cap to the backstop. Either way it is a real
  commit; it stopped being a no-op when a chosen time began replacing the other exits (2026-09-11),
  and with no sheet to dismiss instead it is a plain commit everywhere now. It is offered on the
  strength of what the *build* tracks, which is not the same question as what this snooze ended up
  tracking: a `play` anchor that degrades to duration-only (§6.5) still gets the row. The
  degradation says so where the user is looking, but the row is a promise made before the answer is
  known — see `TODO.md`.
- **A step that would land inside the floor disables its button rather than clamping onto it.**
  Rounding the seed onto the half hour can leave less than a step of headroom, and a control
  whose promise is half-hour steps must not answer a tap with a ragged time.

#### The same choices on the main screen

**The chooser rows serve a running snooze too, not only an idle start** (maintainer, 2026-09-08).
The rows answer "how should this snooze end?", and a user who works that out an hour after arming — a
meeting appears, plans change, they simply forgot to pick — needs somewhere to say so; opening the
app used to show the snooze and offer exactly two things, end it or nothing. So the same rows sit on
the main screen, under the status line and above `End now`, whenever a snooze is running and there is
a time the service would accept (§7's `MIN_CAP`) — the one surface, used to start from idle and to
refine what is running alike.

Over a running snooze, three things about the rows are worth stating, all behavior rather than
layout:

- **`Until I leave` restores here.** From the idle chooser this row starts a plain snooze; over one
  already running the snooze may have been shortened half an hour ago, so choosing it has to put the
  cap **back** — no longer the *only* choice that lengthens one, since a chosen time moves the cap
  in whichever direction it lies, but still the only one that names no time. It is bounded by the
  same ceiling
  `+30 min` is (§4.3), the snooze's own `capCeilingAt`, so it can never run past the backstop the
  snooze started with. The service is what names that instant, not the screen: a clock change moves
  the ceiling under a fixed `startedAt`, so a time computed on this side would be a guess about a
  moment only the record knows. **The service also re-checks that the snooze still tracks a
  departure at all** and declines otherwise — a snooze that degrades mid-flight keeps its
  `startedAt`, so the identity check passes and the screen's own reading is by definition a moment
  behind. Restoring anyway would put an eight-hour cap on a snooze with nothing watching for the
  departure the row named.
- **`Until I leave` means *still here, and here is big*: it retakes the anchor where the phone
  is now and keeps the old place inside it** (maintainer, 2026-10-11). Over a snooze already
  ending on departure it used to change nothing, so a snooze armed in one spot and carried to
  another kept measuring against the first. The capture is the arm's (§4.1); what it brings back
  is merged with the old place into **the smallest circle containing both circles whole** —
  centred between the two fixes, radius half their distance plus the radii — so the geofence and
  the departure test keep one centre and one radius, and each later retake folds the next spot in
  the same way. **Capped at 500 m**: the radius only grows, and a wild fix or a tap made after
  really leaving would otherwise draw a fence nobody walks out of, so past the cap the fresh spot
  stands alone. The rejected options were growing the radius around the new spot alone (it cuts
  through the old place's own circle) and keeping two circles (two fences, two tests, for little
  gain).
  **The old place's watch is paused while the capture runs**: left running, it could end the
  snooze during the very tap meant to keep it. The gap is the arm's own ten seconds, under the
  cap. A capture that comes back less watchable than the old anchor — no fix where it had one —
  is dropped, the old place and its watch come back, and the shade says so, since the tap
  already reported success. A retake that lands retires what was pending about the old place —
  a held exit, a running grace period — before watching the merged one. A newer tap replaces a
  retake still out; while the arm's own capture is still out there is nothing to retake.

  **Two checks, because the record cannot answer the second** (maintainer, 2026-09-12). The
  record's own mode says what *this snooze's* watch degraded to, including failures nothing can
  re-derive from an anchor — a refused geofence registration, a fix that went bad. What it cannot
  say is whether the app may still act at all, because a mode is only ever recomputed from a
  presence update and a snooze narrowed to its timer has stopped its watch: revoke location in
  that window, or turn the setting off, and the record goes on claiming a capability that is
  gone. Neither loss announces itself to a stopped monitor — Android broadcasts no permission
  change, and the location-mode broadcast reaches only a registered receiver. So
  `PresenceMonitor.supportedModes` reads the grants and the location setting live and is asked
  again at the moment the restore is acted on. It is an **as-of-now** answer, and the controller's
  copy of it is a snapshot refreshed at arm and restore — right for keeping a running watch's
  claims honest, wrong for deciding whether a capability is available, which has to ask again.
- **Meeting ends are rows here, not just a notification action.** §4.3's card offers the next
  meeting end; the screen offers the next two, on the same rules — later than the floor, earlier
  than the **backstop**, times only and never a title. The backstop rather than the cap for the
  reason the stepper's ceiling is: a meeting between a shortened cap and the backstop is a time
  the service will take. That bound is part of the calendar *query* and not a filter over its
  answer, so the window `docs/PRIVACY.md` promises moves with it — never further than the snooze
  could reach, which is now as far as the stepper can push it. Two rather than one because a screen has room for the
  choice a card has to pick between, and because "the meeting after this one" is the common answer
  when the current one is nearly over.
- **The rows are dropped, not disabled, where they cannot be honored.** A duration-only snooze
  (§6.5) gets no `Until I leave`, because nothing is watching for a departure and the row would name
  an end that cannot arrive. A calendar that cannot be read, or has nothing inside the window,
  contributes no meeting rows.
- **The time row opens on the snooze's own end when time is what ends it, else an hour out**
  (maintainer, 2026-09-13). The idle offer to start seeds an hour out because it answers "how should
  this *new* snooze end?"; over a running snooze the top row's job is to show what the snooze is set to
  end at, so a user can read it and step from it. But only where *time* is the effective end: a
  chosen timer, or a backstop **promoted** to the effective end because departure lost its location
  fix (`effectiveMode` is `DURATION_ONLY` and no motion exit). A snooze still ending on departure
  with a fix — or on motion — keeps the hour-out seed, because its `capExpiresAt` is a passive
  eight-hour **backstop** (`startedAt + DEFAULT_CAP` from an arm at an arbitrary minute), not a time
  the user chose; opening the row on it would front the failsafe as if it were the plan. The idle
  offer to start keeps the hour-out seed too: there is no snooze end to open on. When it does open on
  the end it seeds on `capExpiresAt` — the same instant the countdown targets — **not** rounded to
  the half hour the way the hour-out seed is: a chosen timer is already on a half hour, and a
  promoted backstop or a chosen meeting end is a real value the snooze holds that rounding would
  misreport, so the row shows it honestly ("Until 4:52 PM"). Two edges keep it honest under a moving
  clock: an end that has fallen within `MIN_CAP` is unsettable, so the row falls back to the hour-out
  seed rather than clamping onto the floor the service would then refuse; and an untouched row
  tracks what the snooze effectively ends on — following a moved end (a `+30 min`), taking on a
  backstop a degradation promotes, and reverting to the hour-out seed when departure recovers — while
  a stepped value is the user's and is left alone.

**The offer is decided against the clock, not against the moment the record was
read.** The rows sit there for as long as the snooze does, so the snapshot they
were built from goes stale under them — a meeting end slides inside the floor, or
the backstop itself crosses inside it — and the service declines a time inside the
floor. A row left standing over one of those fails on every tap, and the refusal
cannot recover it: the offer the controller would rebuild from no longer offers a
choice. So the whole offer is withheld the moment the running record stops being
refinable, and the meeting rows are re-chosen from *every* candidate the calendar
returned rather than from a pair fixed when the record was read. The same gate
answers a record that has not been read yet: an offer that cannot be confirmed
against a running, refinable snooze is one the screen must not solicit taps on.

**The order is the adjustable time, then the meeting ends, then `Until I move`, then `Until I
leave`, then `End now`** (maintainer, 2026-09-10: "Until time / Until I move / Until I leave").
That reverses 2026-09-08's `Until I leave` first, which led because it is what the product is for
and what an arm already does, and read wrong sitting underneath two ways of narrowing it. With a
second event-shaped row beside it (§4.4) the list reads better as *when*: the clock times a user
can adjust, then the things that can happen — and the row the product is for closes the list
rather than opening it. `End now` keeps the last word, below every refinement, because the order
is what says which of them is the terminal answer.
**A `?` beside `Until I move` and `Until I leave` opens a card saying what each means**
(maintainer, 2026-09-11). Both rows are named after what the user does, and neither name says how
much of it. The card states the scale: "Ends when you get up and move, like walking to another
room" and "Ends when you leave the current Wi-Fi and area." The move example is deliberately the
demanding one — the sensor's sensitivity differs by phone, and a snooze that ends sooner than the
copy implies fails in the safe direction (principle 1) while one that runs on past it does not.
The `?` sits beside the card rather than inside it, the shape the steppers already use, so the row
keeps its whole surface as one target and a screen reader names each. It is tappable even where
the row is not: a row held by a missing location reading is the one most worth explaining, and the
card commits nothing. `Until time` needs none, and neither does the instant tile arm — that is the
fast path and stays bare.

**The leave card names only the signals that snooze actually has** (maintainer, 2026-09-11). An
anchor can carry one without the other — `supportedModes` enables the full mode from a usable fix
alone and Wi-Fi-only from an SSID alone (§6.6, §8.4) — so a snooze can be watching the area with no
network captured, or the network with no fix worth testing against. Naming both regardless tells
the reader most likely to open this card, the one whose snooze ended while they were still on their
Wi-Fi, the one thing that was not true of it. Whichever noun is not in play comes out and the
sentence is otherwise unchanged: "…the current Wi-Fi and area", "…the current Wi-Fi", "…the current
area".

**It is read from the live mode and the anchor together, because neither answers it alone.** The
mode does not name signals — it is a capability tier, and the full mode is reachable from a fix
with no network. The anchor does not say what is still working — it is captured once and never
rewritten, so one that had both still reads as both after location stops producing fixes and the
snooze is lowered to Wi-Fi-only under it. So each answers the half it is entitled to: the mode says
whether the area is still being tested, since the full mode is the only one that tests it, and the
anchor says whether there is a network to leave. A settling capture, and a snooze the screen has
not read yet, assume both rather than narrowing — a card that narrowed mid-capture would flip its
sentence as the fix landed seconds later. A snooze with genuinely neither never reaches the card:
it is duration-only and the row is dropped.

**A meeting row is marked as one**, by a calendar glyph after its time rather than before it: every
row's label starts at the same x and the eye scans the times, so the mark qualifies the answer
instead of categorizing it, and it is named for a screen reader because the label alone reads
identically to the adjustable time.

**`End now` is the same size as the choices and drawn as an outline** (maintainer, 2026-09-08). The
size is not negotiable — it is the one guaranteed way back to a ringing phone (§7) and may not
become the hardest thing on the screen to hit. The outline is what distinguishes it without
shrinking it: every filled row *schedules* an end, this one *performs* one, and a stack of identical
cards ending in the irreversible one is the arrangement a hurried tap gets wrong. It shares the
ongoing notification's own `End now` wording, so one action carries one name wherever the user meets
it (§4.3).

**`End now` is pinned below the scroll; everything above it scrolls** (maintainer, 2026-09-09).
The status line and the refinements scroll within whatever height the exit leaves them; the exit
does not scroll and is drawn on the first frame at the same place every time, whatever the calendar
contributed. That is what §7's "always available, always instant" asks for and what merely being
*last* could not deliver, since up to four rows stood above it and on a short window carried it off
the bottom of the screen.
**`Snooze` is pinned in the same slot** (maintainer, 2026-09-10), so the footer shows whichever of
the two applies and nothing else moves. That reverses 2026-09-09's "`Snooze` is not pinned", which
reasoned that only the exit carries §7's guarantee, that arming is something the user came here to
do and can hunt for, and that bottom-anchoring `Snooze` would put it at the foot of an otherwise
empty idle screen. The first two are still true and are not what decided it; the third stopped
being true when the idle screen gained the rows below. With something above it, `Snooze` at the foot
is the plain arm under the chosen ones — the same shape the running screen has, where the plain
exit sits under the refinements — and one slot for both is what makes the screen read as one
control changing state rather than two controls trading places. §4.2's asymmetry is untouched:
`End now` shows on anything but a confident "nothing is running", `Snooze` only on that.

**Idle, the same rows are a way to start** (maintainer, 2026-09-10). The screen used to offer one
thing when nothing was running — arm — and the choice of how it ends only afterwards, in these
rows. That is "arm, then refine", and the refine step existed only because arming had to
come first. So the idle screen shows the rows too, and **a tap on one arms immediately with that
end**: `Until 2:30 PM` starts a snooze that caps there, a meeting row starts one that caps at the
meeting's end, `Until I move` starts one that also ends on movement. **`−` and `+` are the
exception, and always were the odd one out**: they arm nothing, they move the time row, and the
time row is what starts the snooze (maintainer, 2026-09-12). They armed at the stepped time until
then — "on the idle screen every tap starts", taken literally — which made one control mean two
different things on the two screens, since over a running snooze the same buttons had always moved
a row the user then tapped. A stepper that commits is also one whose tap cannot be taken back: `−`
started a snooze. Three things follow:

- **The offer comes from the clock, the default cap and the calendar**, since there is no record to
  compute it from: the time row is seeded an hour out and rounded to the half hour, its ceiling is
  the cap a snooze started now would carry (§7's default), and the meeting rows are the calendar's
  ends inside that window on the same rules as the running rows. It is derived from the clock alone
  — its time, its floor, and a ceiling that has to equal the cap the service would set — so the
  clock is the only thing that stales it, and it is rebuilt whole on every minute tick rather than
  patched once its time falls inside the floor: a ceiling left where it was seeded falls a minute
  behind the service's each minute, and lands ahead of it across a backward clock change, either
  way letting a row show a time the arm would then bring in silently. **Except a time the user has
  stepped to**: the bounds are still rebuilt every tick, and the time with them until it is moved,
  but once moved it is kept — reseeded only when the clock carries it inside the floor, where the
  service would decline it anyway. `−` and `+` mean the same thing on both screens now (maintainer,
  2026-09-12): they move the row, and the time row is what applies it. They armed on the step here
  until then, collapsing "arm, then refine" into one tap — reversed because one control meaning two
  different things on two screens is the surprise, and because a stepper that commits is a stepper
  whose tap cannot be taken back. The calendar's candidates are re-read once the
  window has moved by the floor, which keeps the far edge within half an hour of true and bounds
  the cross-process query to twice an hour on a screen left idle. And they are read only while the
  idle rows can show — the rows exist only under Do Not Disturb access (§8.2), so with access
  missing or not yet read the calendar is not asked at all rather than asked and hidden: the grant
  that makes the rows showable reads it, and a revocation takes the times off the screen, the read
  in flight included. A tap is matched against the offer
  the controller holds at that moment, not the frame that drew it: the tile can arm a snooze under
  the idle rows, and the record read that moves the offer onto it lands a frame before the redraw,
  so a tap in that gap is dropped rather than sent as a refinement of a snooze it was never offered
  over.
- **`Until I leave` is on the idle screen too** (maintainer, 2026-09-11). It reverses the first
  cut's "no `Until I leave` on the idle screen; the pinned `Snooze` is that choice, one control per
  answer": the rows are the one set of end conditions the app has, and the idle screen offers
  every one of them as a way to start, so the row's absence read as a missing option rather than
  a deduplicated one. It starts the plain arm the pinned `Snooze` makes — the default cap, ending
  on departure — carrying the row's request so a refusal shows where the tap happened; the
  footer's `Snooze` stays as the unqualified arm for now — with every row a way to start, it
  duplicates `Until I leave`, and whether it stays, goes, or becomes a configurable default in
  step with the tile is an open decision (`TODO.md`). Withheld only on a build that cannot track a
  departure at all, and gated on the same location grant the running
  row needs, since a departure nothing can watch for is not what the row names.
- **The arm path's guarantee still governs** (§4.1, §6.9): a row that arms waits on nothing. The
  chosen end goes into the same cap alarm the plain arm sets, bounded by the same ceiling; a time
  that has fallen inside the floor is declined *before* anything is armed, not moved. What the row
  is told is therefore simpler than over a running snooze: `applied` means the snooze it asked for
  is running now; `gone` means the offer is over — a snooze is running (one was already running,
  the tile got there first; or the snooze started but the exit it asked for could not be kept), or
  one came and went since the offer was drawn (a tap that waited on its location grant while the
  tile armed and ended a snooze underneath it — the offer was made over a "nothing running" that
  has passed, and starting on it would silence a phone the user last saw quiet), and the screen's
  next record read draws what there is; `refused` means none is running, and the rows stand for a
  retry saying `Couldn't snooze`. `Until I move` is the one choice that
  can be declined *after* the arm, when the platform will not register the sensor; by then the rows
  have moved on to the running snooze, so that refusal goes to the shade as a tap with no row behind
  it does.

**What it costs, stated rather than hidden**: a pinned row spends viewport height permanently, so
the scrolling half is shorter than the screen in every state, and on a tall phone with few
refinements there is now visible space between the last row and the exit. That is the same trade
§4.2 declines for the title row, taken the other way here on purpose — §4.2's own reasoning is that
the height belongs to the exit, and this is that height being spent on it. The result the maintainer
asked to try; a device pass is what confirms the gap reads as deliberate rather than as an unfinished
screen.

**The stepper reaches both ways** (maintainer, 2026-09-11: "the plus button should always be
available to increase that time"). Its ceiling is `capCeilingAt` — the §7 backstop the snooze armed
with — rather than the cap it currently carries, and a chosen time moves the cap in whichever
direction it lies. Read from the cap, the ceiling came down with every `−`, so one tap down was
permanent and the only way back was `Until I leave` followed by stepping down again: a stepper with
a one-way half is not a stepper. Nothing new becomes reachable, because the backstop is where the
snooze was always going to end, and it is the same ceiling `+30 min` (§4.3) clamps to.

For the same reason the rows are offered while the *backstop* is still more than `MIN_CAP` away
rather than while the cap is: asked of the cap, a snooze stepped down to half an hour lost its rows
exactly where the way back out is the thing the user wants.

**The sheet did not survive: it was deleted** (maintainer, 2026-09-14). The main-screen chooser does
everything the sheet did and more, and D9 now routes the tile-first user to it as well — with `Ask
when to unsnooze` on, the tile opens the chooser rather than arming and then refining in a sheet — so
the one refinement surface a tile user could reach is the chooser too. There is no longer a second
surface to keep in step.

#### Candidates considered

| End condition | Signal needed | Verdict |
|---|---|---|
| **I leave here** | §6 presence engine | **v1.** The build tracks departure, so the chooser always offers it |
| **A time, adjustable** | none | **v1.** Seeded at now + 1 h; also the §7 cap |
| **Whichever comes first** | both | **v1 as designed, reversed 2026-09-11.** Setting a time used to leave departure armed so whichever came first won; a chosen time now *replaces* the other exits (§4.4), so the timer is the only one. `Until I leave` is the way back |
| **This meeting ends** | `READ_CALENDAR` | **Landed 2026-08-31** as a notification action, later as chooser rows too — see below |
| **My next alarm** | `AlarmManager.getNextAlarmClock()` | **Explore.** No permission at all, and a natural fit for a bedtime snooze. Offer only when the next alarm is 3–12 h out, so it doesn't propose a 4-minute snooze |
| **Wi-Fi goes** | `NetworkCallback.onLost` | **Fallback only, if §6.10 measurement forces it.** Instant and free, but it inverts D4 — it *is* the failure mode we designed around |
| **I start moving** | `TYPE_SIGNIFICANT_MOTION` | **Fallback only, same condition (§6.10).** No permission, already wired for §6.7. But "moved" is not "left" — standing up for coffee would end it |
| **I get home** | reverse geofence on a saved place | **Deferred.** Needs saved places (§14) plus background location |
| **Sunset / bedtime window** | none | **Rejected.** The OS's own scheduled Modes do this properly |
| **Screen unlocked N times** | none | **Rejected.** A proxy for attention, not place or time, and wrong in both directions |

#### Calendar: deferred past v1, then reversed

The obvious next step is seeding that time from the meeting you are actually in — `until 14:00 ·
Design review` — with a small **Use my calendar** button on the card triggering the `READ_CALENDAR`
runtime request in place, re-seeding the sheet on grant without re-arming, and disappearing once
answered. That is the right shape when it lands, and it is deliberately a plain button rather than a
designed promo: the permission has to earn itself, and if nobody taps it, that is the answer.

**But I would keep it out of v1**, for two reasons:

1. **It adds a second sensitive permission to the same Play review.** §3.5 already puts the
   background-location declaration at the top of the risk list. Presenting a reviewer with an app
   that wants background location *and* calendar access, for a feature the app visibly works without,
   is unforced risk on the one thing that can sink the project. Get the hard permission approved, then
   add the easy one.
2. **The `−`/`+` already covers it.** Meetings end at :00 and :30. From a default of 14:00 you are at
   most a tap or two from any realistic meeting end. The calendar saves those taps and the small
   effort of knowing what time it is — real, but not v1-shaped.

The v1 sheet is forward-compatible with it: the calendar only changes what the time is *seeded to*
and adds a subtitle. No new rows, no new exits, no state-machine change.

**Reversed, and built now** (maintainer, 2026-08-31, asked directly and answered "build it now,
`READ_CALENDAR` and all"). The two arguments above are answered rather than overturned:

1. The Play-review argument was about **ordering**, and the order is the maintainer's to set. The
   declarations are not filed yet (`docs/play-store-declarations.md` still owes all three of its
   "do these first" items), so this is a decision to present both permissions together, taken with
   §3.5's risk in view rather than in spite of it. Nothing about the Data Safety answers moves:
   the calendar is read on the device, one column, and no part of it is transmitted, written, or
   put in the debug log — so it is not *collection* in the form's sense, and §12's floor is
   untouched.
2. The `−`/`+` argument was right about *effort* and wrong about *knowing*: the taps are cheap,
   but they still require the user to work out what time the meeting ends. A button that already
   says `Until 17:00` removes the part that was never about tapping.

**Two things changed shape in the building**, and both are improvements on what is written above
rather than concessions:

- **It is a notification action, not a sheet seed.** The maintainer's own framing was
  `[End now] [+30 min] [Until 17:00]` — a third button on the card §4.3 already puts in front of a
  snoozing user, rather than a change to a sheet that only appears at arm time and only for a user
  who opted into it. It is also the surface where the answer is still useful an hour in: the sheet
  is gone by then, and the card is not. The `Use my calendar` button described above was never
  built; the permission is asked for from the permissions screen's own row instead, where every
  other capability is.
- **The soonest end after the floor, not the meeting overlapping *now*.** The overlap filter loses
  the case the feature is most for: a snooze armed at 13:55 for a 14:00 meeting overlaps nothing
  yet, and would be offered nothing. The floor and the cap already bound it to ends that would
  actually change something, so no third rule is needed to keep it sensible.

**And one thing did not change**: the read is still stateless, still nothing watched, and still
ends at one event without chaining into the next.

#### As built

`READ_CALENDAR`, queried against `CalendarContract.Instances` between now and the snooze's own cap
— or, for the idle screen's offer to start (§4.4), the cap a snooze started now would carry, which
is the same window a plain arm opens a moment later — the cap bounds it because the service honors
a time at or past the cap by doing nothing, so a wider window would read more of the user's calendar
than the feature could ever use. The bound is
asked for, not filtered for: a range URI selects instances that merely *overlap* it, so a meeting
straddling the cap would otherwise have its end read and then discarded, which is weaker than what
`docs/PRIVACY.md` promises. Rows from a calendar the user has
switched off are excluded, along with all-day rows, declined invitations, canceled meetings and "free"/FYI blocks; the earliest remaining end that clears the
30-minute floor is the one offered. **Ends only** — one column, no title, organizer, location or
event id, because a time is the whole of what the button needs and a title would put a meeting's
name on a lock screen.

The read runs off the main thread and **after** the card is posted, not before it: a
`ContentResolver` query into another app's provider is exactly what §6.9 keeps off the arm path.
The answer is cached against the snooze's identity and its current cap, so a `+30 min` re-asks and
a card reposted on every state change does not.

**A timezone change reposts the card.** The offer is held as an instant, which no timezone
touches, but the button's *label* is a local time formatted once and then left on screen for hours
— so flying with a snooze armed would leave it naming a wall-clock time the phone no longer agrees
with, over an end that is in fact correct. Rebuilding re-formats it in the zone now in force.
Nothing else here moves on a timezone change: every alarm counts in elapsed realtime and every
stored time is absolute.

**The cache is keyed on calendar access as well as the snooze.** "No permission" is cached as
firmly as a time, so without that key a grant arriving mid-snooze would be answered from the denied
entry for the rest of it — the third action never appearing for the snooze the user granted access
*for* — and a revoked permission would leave its offer standing. A repost follows any change in
whether the calendar can be read — the in-app grant, a grant or revocation taken in Settings, which
has no result callback of its own, and the app's first look at a snooze the tile armed without it.

**An answer that outlives its snooze is dropped, not posted — and the check is atomic with
teardown.** The query is long enough for the snooze to end or be replaced while it is out, and the
answer *reposts*, so a calendar read could otherwise put `Snoozing` back over a phone that had just
been let ring, with nothing scheduled to take it down. Checking the record's *identity* before posting is
not enough on its own, twice over: teardown is free to cancel the card before erasing the record,
and in that order the record still reads as a snooze running; and a snooze whose tracking has since
degraded keeps its identity, so posting a card built before the degradation would put `Ends when you
leave` back over what is now only a timer. So the check and the post are serialized against taking
the card down, and what they check is the record's identity and cap (an
extension makes the answer stale rather than wrong), everything else the card is drawn from, and a
counter the takedown bumps — every takedown, the ordinary ending as much as an aborted arm, since
the ordinary one is the teardown a stale answer is most likely to race. Calendar access is re-read
there too, so a permission taken back mid-query cannot be overwritten by the answer it authorized. A change to any of it drops the *stale* card but keeps the answer, and
rebuilds from the record as it now stands — dropping it outright would leave a snooze that degraded
mid-query sitting on two actions until some unrelated transition, which on a duration-only snooze
may be the cap. Nothing on the arm path pays
for this: the lock covers a preferences read and a `NotificationManager` call, with the card built
outside it.

The shape originally written down, for the record:

```kotlin
val now = System.currentTimeMillis()
CalendarContract.Instances.query(contentResolver, PROJECTION, now, now + 12.hours)
    .filter { it.begin <= now && it.end > now }
    .filter { it.availability == Instances.AVAILABILITY_BUSY }   // ignore "free"/FYI blocks
    .filter { !it.allDay }                                       // an all-day event is not a meeting
    .minByOrNull { it.end }                                      // the soonest-ending overlap
```

**There is no calendar "trigger."** Worth stating plainly, because it removes a lot of imagined
machinery: nothing watches the calendar. No observer, no sync adapter, no background job, no
broadcast. The query is a single `ContentProvider` read against a local database, and the answer is
cached for as long as the process lives. Meeting end is just a number on a button.

**The cache is per-process, and a re-read after process death is correct rather than a gap.** The
offer commits nothing: it is a suggestion the user may tap, and until they do, the snooze ends
where it always would. So a restored snooze asking again — and possibly offering a different end,
because the meeting moved — is the button being *right*, not the app re-timing anything behind the
user's back. What would be wrong is the opposite: a durable record of an old answer, outliving the
process to offer a time that no longer matches the calendar.

**A time the user has actually chosen is a different thing, and that one does not move.** Tapping
`Until 17:00` sets the cap and is done with the calendar; if the meeting is later moved to 18:00,
Snoozemo neither notices nor cares. A snooze that silently re-times itself under you is worse than
one that is occasionally stale, and `+30 min` (§4.3) covers the overrun.

Remaining constraints: read-only, never written, never leaves the device (nothing transmits it —
crash reporting and Firebase Analytics are what use the network, and neither carries calendar
data, §12); nothing
calendar-derived reaches the debug log either (§12's floor); and the offer ends at one event and
does **not** chain into the next one — chaining is how you end up silenced all afternoon by a
calendar you forgot about.

#### "When I move" — on trial, off by default

**The problem it exists for is the meeting room.** A room is smaller than everything else Snoozemo
can measure. The office Wi-Fi covers the whole floor, so association says nothing about which room
you are in; §6.6's departure test works against a 100 m radius, so walking out of a meeting and
down a corridor never clears it. A snooze armed to cover a meeting therefore has no *place* answer
at all — only a time, which is the thing the user has to guess in advance and the thing this whole
product exists to stop them guessing.

**The rule: a snooze may additionally end the moment the phone moves, if the user asks for it on
that snooze.** Off unless chosen, chosen per snooze rather than as a setting, and it *adds* an exit
rather than replacing one — the cap still bounds the snooze (§7) and the departure test still runs
where there is one, so whichever comes first wins, exactly as the three existing exits already do.
Unchanged by the time row becoming a replacement (§4.4): a chosen time takes this exit *off*, but
choosing this one takes nothing off, and whether it should is still open. "Where there is one" now
covers the case of a snooze narrowed to its timer, which has no departure test to run.

**The signal is `TYPE_SIGNIFICANT_MOTION`, and the honest description of it is "coarse".** The same
sensor already feeds §6.7's duty cycle, and there it is deliberately *not* a verdict: motion is a
reason to take a location fix, because standing up for coffee is not leaving. Here the user has
said, for this one snooze, that moving is what they mean by leaving. Nothing about the automatic
path changes; what changes is that one snooze has opted into a cruder test because the crude test
is the only one that can see the thing it cares about.

**Why it is safe to try before it is known to be good** (maintainer, 2026-09-10). The worry is that
it is too eager — that it ends a snooze when the user shifts in their seat or walks to the
whiteboard, not when they leave the room. That is a real risk and it is unmeasured. But it fails in
the *annoying* direction rather than principle 1's: an over-eager sensor rings a phone early, which
is a small cost, where the failure this app cannot afford is a phone that stays silent. Combined
with being off by default and chosen per snooze, that makes it cheap to put on a device and find
out, which is what `TODO.md`'s trial item is for. **It is not established, and the decision to keep
it is not made.**

**It requires the foreground service, and takes one of its own** (maintainer, 2026-09-10).
Android delivers no one-shot sensor events to a background app, and the remedy the platform names
is a foreground service. Snoozemo already holds one while a snooze is tracking (§6.10) — but
gating the row on *that* put the exit out of reach exactly where it is most useful, since a
meeting room is where location can see nothing and the snooze is duration-only. So an armed motion
exit keeps the process resident on its own account: `wantsForeground()` is true whenever the
snooze carries the flag, whatever the tracking mode says. The row is offered on every snooze.

An earlier version instead *cleared* the flag when a snooze degraded below a mode that holds the
service. That is rejected: it took an exit away mid-snooze for a reason the user never asked
about. The exit now outlives the tracking it never depended on.

**The service is typed `location`, and on a motion-only snooze that is an approximation**
(maintainer, 2026-09-10: "correct for when I leave and near enough for when I move"). It is
accurate while something is tracking; on a snooze doing no location work it names a capability the
service is not using. The alternative — declaring `location|specialUse` and promoting with the
accurate one per snooze — is honest but buys a Play-reviewed justification, and the compromise was
taken deliberately with that trade in view rather than by omission.

**That choice is why both end conditions now check the location grant at the tap.** A
`location`-typed foreground service has platform prerequisites, and a missing or withdrawn
location grant is one of them — the promotion simply throws. So a motion exit armed without the
grant would be a promise the platform declines to let us keep. `Until I leave` needs the grant
substantively; `Until I move` needs it for the service it rides on. Tapping either asks for it
where the system will still ask, and says `Needs location access` where it will not.

**No new permission for the sensor itself, and none is authorized.** `TYPE_SIGNIFICANT_MOTION` needs none, which is most
of why this is the cheap thing to try first. Play Services' activity-recognition transitions would
discriminate "started walking" from "the phone moved" far better and would survive a dead process —
but they need the `ACTIVITY_RECOGNITION` runtime grant and a Data Safety answer, which is a
distribution decision and §3's kind of question. It is **not ruled out and not decided**; the trial
is what would justify asking. The code is shaped so that swapping the signal source is a different
`TriggerRegistrar`, not a redesign.

**Where the row cannot be offered, the log says which reason it is** (maintainer, 2026-09-10).
Absence is not an explanation: a phone with no
significant-motion sensor and a version of Snoozemo that
predates the feature look identical from the outside. The screen has nothing useful to draw in that state — there is no row to
disable, and a permanent notice about hardware the user cannot change is noise on the one screen
they open to act — so the answer goes where an unexplained snooze is already explained. It names no
device and reads nothing from the sensor (`docs/PRIVACY.md`). Principle 2 applied to a *capability*
rather than to a snooze: the app knows why, so it should not be the user's job to guess.

**It rides with the run context, not with the screen** (Codex, PR #253). Said once per process
where the screen asks the question, it is spent by a run that starts with recording off — the gate
empties the buffer — so a user who then turns logging on precisely because the row is missing gets
a log that still cannot say. It is a property of this build and this phone, like the app version
and the device the run context already carries, and it is restated on a re-enable for the same
reason that line is (§4.6).

**It is a choice among the others, not a switch** (maintainer, 2026-09-10: "When I move means
just that, same as when I leave means just that"). The first version drew it as a toggle with its
own card shape and kept it outside the time offers, on the argument that it carried a state the
user had to be able to revoke for as long as the sensor was armed. That argument answered a
question the user had not asked. `Until I leave` is not revocable either — you choose a different
row — and this is the same kind of answer: an end condition, chosen by tapping, adding an exit the
cap still bounds. So the row reads `Until I move`, matching its sibling, is drawn as the same card,
and sits in the same group, which it leaves with the others once the backstop comes inside
`MIN_CAP` (§7). Tapping it on a snooze that already ends on motion changes nothing. Where it sits in the
group is §4.2's order.

**`Until I leave` takes the movement exit off** (maintainer, 2026-09-11: "if I tap until I move
then tap until I leave it should switch to until I leave and forget the until I move"), which is
what makes "you choose a different row" true rather than merely said. Until this, the row above
had no way back: a tap on `Until I move` was permanent for the life of the snooze, and the status
went on naming it. So the departure row now takes the movement exit off as well as putting the cap
back — one tap, one answer — and the card reads `Snoozing until you leave`.
**Half of it landing alone is a D7 question, and it is answered the D7 way**: the departure exit
goes back on *first* and the movement exit comes off after, so a half that lands alone leaves the
snooze with an exit rather than none. Written the other way round — the removal first — a movement
clear that landed over a departure write that did not left both exits off under the still-shortened
cap, which is nothing watching at all, from the one control the user reached for to put an exit
back. The rule is the one §4.4 states for the chosen time in mirror image: whichever half is done
first has to be the one whose failure leaves the snooze ending *earlier*, so the addition leads and
the removal goes last.
**This is one direction of the replacement model, not the whole of it.** The reverse — `Until I
move` over a departure snooze — stays open (`TODO.md`, *Decide what tapping an end condition
means*). It used to be the harder half because departure was the tracking mode rather than a flag;
`ActiveSnooze.endsOnDeparture` removed that obstacle, so what remains is the product question
alone. A **chosen time** does now replace both exits (§4.4) — it is the one row that has been
settled.

**A refused choice says so where the tap happened, like a declined time** (Codex, PR #255). The
switch answered only through the record the screen observed, which was enough while a refused tap
left it visibly off. A plain choice has no state to fall back on, and two things can refuse it that
the screen cannot see — the record write, and the service rolling the choice back when the platform
will not register the sensor — so it goes through the same commit lifecycle as every other row:
inert rows while the service is asked, the refusal shown on them, and the rows left standing for a
retry. A tap with no row behind it says so in the shade instead, as a chosen time does.

**The user can always see it.** The ongoing notification names the second exit alongside the first
(`Ends when you leave, or when you move`), and **the main screen says `Snoozing until you move`** —
one sentence naming the exit that was tapped, not two endings enumerated (maintainer, 2026-09-11:
"when you move is a more strict form of when you leave"). The screen is the surface a user opens
*to check*, so it was the worse of the two to leave reading `Snoozing until you leave` after the
other button was pressed — a committed choice that looked like a no-op. The ending says which one fired (`Snooze ended — you moved`, never "you left"). Principle 2: an exit the user cannot predict is one they cannot trust,
and telling a movement-ending apart from a departure is also the only way an over-eager firing is
legible as one.

### 4.5 Ending

When a snooze ends by departure or by cap, post a one-shot dismissible notification:
`Snooze ended — you left Home` / `Snooze ended — 8 hour limit reached`. This is how the user builds
trust that the mechanism works, and how they notice when it fires wrongly.

### 4.6 The debug log, and sharing it

Matches the sibling repos' diagnostic (Simmo's `Share debug logs` and post-crash banner), because
this app has the same problem in a worse form: **the entire mechanism runs while nobody is
looking.** A snooze that ended in the user's pocket at 14:40, or one that never ended at all, leaves
no trace the user can read, and "it ended early" is not a reproducible bug report. Without a log,
the two failures that matter most — an early release and a stuck snooze — are exactly the two that
cannot be diagnosed.

**An on-device log, on by default** (maintainer, 2026-08-11), with a setting to turn it off.
Nothing in it leaves the device unless the user hands it over: it is attached to neither of the
things that transmit — a crash report or an Analytics event (§12) — so sharing goes through the
system share sheet (and a
copy-to-clipboard fallback), which makes every send an explicit act with a visible destination. Retention is bounded — the current
run plus a few recent ones, rotated at start, in `cacheDir`, which is excluded from backup.

On-by-default is the decision because off-by-default has a cost that only looks small: the failures
worth diagnosing here — an early release, a stuck snooze, a crash — are **unpredictable and
unrepeatable**, so a log that starts off guarantees the *first* occurrence of each is the one nobody
captured, and asks the user to reproduce a bug that happens once a week in their pocket. The
conservative-looking default is the one that makes the product undebuggable in practice.

What it costs is bounded and stated: a handful of recent runs of coarse state and reasons, on the
user's own device, under the floor below, behind a setting, and shared only by an explicit act. The
count is a retention setting, not a promise — it is the shared logger's, one number for every app
using it — and the protections that carry the weight are the floor, the device boundary and the
explicit share, none of which move with it. Simmo's log is always-on for the same reason. The
alternative — a privacy gain measured in "a few files that never leave the phone" — buys less than
it gives up.

**Turning the setting off deletes what was kept**, immediately: the current run and every earlier
one still held, pinned crashes included. Stopping new writes while leaving the old files sitting in `cacheDir` would be
a privacy control that doesn't do the thing its name promises — and worse, those files would no
longer rotate, so they would outlive every log the feature normally keeps. The cost is real and
accepted: an unshared crash report is lost at that moment. That is the right way round, because the
user has just said they don't want this kept.

**What it records.** Enough to reconstruct a snooze's life, and nothing about where that life
happened:

- Every state transition (§4.1) with its reason, and the `EndReason` a snooze ended on.
- Which of the three wake-up sources fired (§6.10) — geofence exit, Wi-Fi loss, periodic backstop —
  and, for each, what the departure test concluded.
- The departure test's arithmetic: **distance from the anchor in meters, both accuracies in
  meters, whether the accuracy gate passed, and which confirmation rule matched** (§6.6). Both
  accuracies, because since the anchor's entered the arithmetic (§6.6) the same fix at the same
  distance is a departure against a sharp capture and inconclusive against a vague one — a record
  naming only the fix's cannot reconstruct the decision it exists to explain. They arrive from
  different places and neither needs repeating: the fix's accuracy rides its own departure line,
  and the anchor's is in the snooze summary `logSummary()` renders on every transition, where it
  is constant for the whole snooze. An accuracy is a precision, not a place: this is the
  diagnostic value, and the position is not.
- Whether the anchor SSID was associated — the boolean, never the SSID.
- Tracking-mode changes and their cause (§8.1), so a snooze that quietly degraded to duration-only
  is visible after the fact.
- The cap: that it was armed, that it fired, and whether the alarm or the in-service timer got there
  first.
- **Which control a tap came from** — the tile, an action on the ongoing notification, a button
  in the app, or a chooser row choosing an end — and whether the service accepted the
  start. `MANUAL` names a person and not a place,
  and the two controls that produce it are the app's `End now` and the tile, which ends a snooze
  whenever it believes one is running. Those are exactly the pair a user cannot tell apart
  afterwards, so a tap that toggled a state they thought was something else reads identically to one
  they meant. Only the surfaces that carry a tap say so: an ending with no such line is the app's
  own, which is why the automatic ones name themselves too.
- **What the restore read saw**, on every wake-up that takes it: which start ran it, what the
  rule read as, what lifecycle the record was in, and what those two together were taken to
  mean — including "nothing to do", since a snooze that survives a read is as informative as
  one that does not. This is the *second* producer of a `DND_TURNED_OFF` ending and the one
  that explained nothing: its decision went to logcat, which no shared report carries, so a
  capture could not tell it from the rule-status broadcast. The verdict is named as a
  classification rather than an ending, because whether one followed depends on what was
  running when it was acted on, and the transition line already records that.
- **How a `DND_TURNED_OFF` ending was decided**, and only while a snooze is running: the
  broadcast is not filtered to our own rule, so an idle line would timestamp some other rule's
  transition while explaining no ending — a user's bedtime schedule is not this log's business.
  What the platform reported, whether the rule was ours — **or that the broadcast named no
  rule at all**, which is a third answer and not the same as somebody else's — what
  reading the rule back said — distinguishing "not asked" from "unreadable" — how long the snooze
  had been running, and what Snoozemo did about it, including the times it did nothing. That
  read-back is the veto against acting on news that has already been overtaken (§5.8), and the case
  it exists for is a snooze ending seconds after being armed on the *previous* snooze's
  deactivation. Whether the veto held is the whole question there, and it was unrecorded. The
  decisions that change nothing are kept because a snooze surviving a broadcast is as informative
  as one that does not. Never the rule's identifier: whether it was ours is the diagnostic, which
  one it was is not.
- **The rule's state either side of the ringer write** was a field with a stated expiry — "it
  exists to settle one question, and comes out once that question is settled" — and the question
  is settled, so it is out (2026-09-11). It read the rule immediately before and immediately
  after an arm's ringer write, with a count of how many times the platform's ringer setter was
  actually called across that window, to part two explanations of a snooze that died seconds
  after the tap: our own write knocking the rule down, against something making a fresh rule slow
  to take effect. A device capture on API 37 read `ACTIVE` then `INACTIVE` across a single setter
  call on both arms, and the control that assigns the split by hand — setting the ceiling to
  `Ring`, which imposes nothing and never writes the ringer, and watching the snooze hold —
  answered it: the write is the cause (§5.9). Retired with the fix, because after it the first
  read is always `INACTIVE` and the line would report a window that no longer means anything. It
  also cost what it measured: the first read sat between the rule write and the ringer write and
  delayed the latter by a binder round-trip, which is exactly the kind of thing the arm path does
  not carry for free.
- Permission and capability state at each decision — notification-policy access, location permission
  and its precision, whether location services are on system-wide, battery-saver state. A denied
  permission is often the whole answer to "why didn't it end".
- **Why the previous processes ended**, read from the platform at startup: Android's own exit
  reason, the process importance at the time — the priority Android had assigned the process, which
  says whether the system counted it as work the user was aware of (a visible screen, but equally a
  running receiver or foreground service) rather than a background reclaim — the exit status and
  time, and the platform's free-text description. Plus this package's install and last-update times,
  which is what an exit reason is read against — an exit whose timestamp sits beside the update time
  is the installer replacing the APK, not a failure. This closes the one blind spot the rest of the
  log cannot cover: an uncaught exception is the only death the app can observe from the inside, so
  an ANR, a native crash, an out-of-memory reclaim, an OEM's app standby, or an update all leave the
  log simply restarting with no explanation. A snooze that never ended because the process was killed
  and nothing restored the watch is principle 1's failure, and it is indistinguishable from a bug in
  the state machine without this. The description is system-composed and can name the component that
  stopped us; it stays on the device like the rest of the log.
- **The error, when something fails**: the exception's type, its stack frames, and the sentence
  describing it, for each link of the cause chain. The type says what broke and the frames say
  where, but on the paths this log exists for the message is routinely the whole answer — which
  precondition failed, which setting was refused — and the two either side of it are useless
  without it. The message is composed by whoever raised the error, not always the framework: a
  refused worker submission comes from the Java runtime, a failed opt-out write from the crash
  reporter. It carries the same consequence as the exit-reason description above: **Snoozemo does
  not write that text, so it can quote what the app handed the API it came from.** See the floor below, which this narrows. It is bounded
  and flattened — a few hundred characters, newlines collapsed — so one throw cannot push out the
  frames or forge a line that reads like the log's own.
- Build, device, and Android version.

**Entries carry real timestamps, in local time** (maintainer, 2026-08-11). Times are diagnostic, not decorative:
an inexact cap alarm (§7) that fires late because it landed outside a Doze maintenance window, cap
arithmetic that goes wrong across a DST boundary (§13), or a user who reports "it ended around 3am"
— none of those can be reconstructed from intervals alone, and a log that cannot answer *when* is
not worth keeping. The times of a user's snoozes are listed as user data in AGENTS.md's *Privacy*
rule, which is why the log's other protections carry the weight instead: it stays on the device,
keeps only recent runs, and reaches nobody without an explicit share. That is what the "one sanctioned
exception" in §12 is for.

Timestamps carry the local date, time and zone offset, and no year: `08-28
19:00:00.123`. The year says nothing a log this short-lived needs.

The offset is announced as its own marker line — at the head of the log and again wherever it
changes — rather than repeated on every entry. **That reverses `PR #128`, which tried the
marker and reverted it**, and the reason the reversal is safe is that the mechanism is not the
one #128 tried. There the marker was a stored line like any other, so every truncation point
the log has could drop it and orphan the local timestamps beneath it. In the shared logger
(`mikelward/androidlog`) the offset is a property of each retained line, and the markers are
**synthesized at render time** — one ahead of the oldest surviving line and one at every change
within the window — so no amount of eviction or trimming can leave timestamps without an offset
to read them against. The trim is anchor-aware and charges each marker against its own budget,
which is what keeps that guarantee true of the persisted file and not just the buffer.

The cost #128 was paying for is gone with it: a line read in isolation — grepped, or quoted
into a bug report — no longer carries its own offset. That is the deliberate trade. This log
is read as a run far more often than a line is lifted out of one, and the
per-line offset was being paid on every entry to serve the rarer case.

**The floor governs what Snoozemo writes, and it is not a matter of judgment**: the app never puts
a raw coordinate, a full SSID or BSSID, or a user-typed place name into the log. Distance and
accuracy answer "did the test fire correctly"; the position answers "where do you live", which no
bug report needs. `ActiveSnooze.logSummary()` is the one sanctioned way to render a snooze and its
own test pins this; every other value reaches the log as an enum, a boolean, a number or a time.

**One text is not Snoozemo's to write, and that is the floor's single exception** (maintainer,
2026-08-31): a thrown error's own message, and the exit-reason description beside it. Neither is
composed by Snoozemo — the exit reason is Android's, and a message belongs to whoever raised the
error, which is not always the framework: a refused worker submission comes from the Java runtime
and a failed opt-out write from the crash reporter, and both are logged this way. An error can
quote what it was given — the Wi-Fi and location stacks are
handed exactly what the floor above keeps out — so it is possible in principle for one to surface
in the log. It is accepted for the reason the rest of the log is: the message is frequently the
only thing that explains a failure, dropping it leaves a type and frames that answer nothing, and
this log stays on the device and reaches nobody without an explicit share. **Snoozemo does not
scrub it**, because scrubbing rendered text is a net that is only ever correct for the categories
it has been taught — the design the shared logger (`mikelward/androidlog`) exists to replace.

This is the same rule in all four apps using that logger, deliberately: the device's own copy is
whole, and the reduction applies to anything leaving without the user in the loop. Snoozemo has no
such channel today. A per-app opt-out was considered and rejected — four loggers that behave
differently is the divergence the shared library was extracted to end.

Anything above the floor is added only with a specific failure it makes diagnosable, and
`docs/PRIVACY.md` describes what the log carries before it ships (AGENTS.md, *Privacy*).

**A crashed run says so, and survives rotation.** When a previous run ended in an uncaught
exception, **every screen** raises a banner — above everything else on it — offering to share that
run or dismiss it, rather than relying on the user to remember a Settings action (maintainer,
2026-08-23). Every screen, rather than "the one the user lands on", because which screen that is
turns out not to be knowable from any one place: it is usually `MainScreen`, but a cold start with
Do Not Disturb access still missing routes straight to `PermissionsScreen` (§4.2), and a process
killed while the user was in Settings is restored *there* from saved state. Both of those were
found as separate bugs against a rule phrased around the landing screen (Codex, PR #89), which is
the argument for the exhaustive rule: every screen a cold start can *land* on shows it, and no
future routing change can reintroduce the gap.

**`LicensesScreen` is the one deliberate exception** (maintainer, 2026-08-25). It is a read-only
reference list reached by one deliberate tap, and a crash banner over it is noise rather than the
thing its reader came for. The cost is real and was accepted rather than argued away: `screen` is
restored from saved state, so a process killed while the licenses were open comes back there with
the banner not yet raised. One Back returns to Settings, which raises it — the banner is deferred
by a tap, never lost. This is the boundary the rule above draws: every screen a run can *start* on,
not every screen that exists. Only a crash raises it — an ordinary process death, a
force-stop, or an app update does not, since those runs' logs stay shareable without nagging.

A crashed run is **marked, not overwritten**: the crash handler leaves a marker, the next start
moves that run aside under a crash-suffixed name, and ordinary rotation never writes over it.
Without that, a restart between the crash and the user's tap would leave the banner offering a log
that had already gone — and this app restarts a lot, since a snooze can outlive several process
deaths.

**A crashed run does not displace an ordinary one.** Prior runs are kept side by side up to the
shared logger's retention count, so a crash and the uneventful restarts after it coexist and a
report carries them oldest-first. That replaces an earlier single-slot design in which an ordinary
run was *discarded* while a crash was pinned, to hold a two-run bound; nothing needs discarding
once there is more than one slot. **Sharing and Dismiss both lower the banner, and neither deletes
anything** (maintainer, 2026-09-30): the run comes off the crash-suffixed name and is an ordinary
prior run, shareable from settings and pruned by age like any other. A later crash marks again.
A share lowers it for every crash once the clipboard copy lands, a crash too old for the report
included (maintainer, 2026-10-11): the share is the user acting on the banner, and that crash's log
stays on disk, still shareable. The report is built and delivered by the shared logger, `mikelward/androidlog`, the same way in every
app that uses it (maintainer, 2026-10-11): what is kept on disk and what a report carries are
separate rules, and whether a report was actually sent is not something any app can know.
Sharing used to delete the runs its report carried, which cost the logs whenever the share failed
after the clipboard copy or the user changed their mind about where to send it, and — to avoid
deleting a crash the report had not carried — left the banner up for good over any crash too old to
fit the report. The cost of not deleting is a narrow one: a crash followed by enough uneventful runs
falls out of the report's newest-first budget, and is on the phone but not in what was sent.

**An empty crash log raises no banner.** A crash marker can land without the run's own content ever
reaching disk — process death between the two writes — and a banner offering a report with nothing
in it is worse than silence. The cost is real: a crash that left no content is not announced. It is
accepted because the banner's whole promise is that there is something to send.

The log lives in `cacheDir`, which the system may reclaim under storage pressure, so a pinned crash
can disappear before the user acts on it — and a user who switched logging off has none to begin
with. **The banner checks the file is still there and stays silent if it isn't** — offering to share
a log that no longer exists is worse than saying nothing.
Persisting it outside the cache (`noBackupFilesDir`) would close that window, and is deliberately
not done: a disposable diagnostic belongs in the cache, eviction costs a nice-to-have rather than
anything the user relies on, and the alternative keeps crash logs alive past the retention this
section promises.

**Sharing is repeatable, so only one share runs at a time** (2026-08-23). Both Share affordances —
the permanent Settings row and the crash banner's own button — are disabled while a share is
resolving, and say *Sharing…* rather than silently refusing the tap. The alternative, letting a
second tap start a second concurrent share and working out afterwards which one the user meant, was
built first and removed: reconciling two in-flight deliveries needed a completed-delivery counter,
the last delivery's outcome and pin-safety, and a map of per-attempt snapshots, and that machinery
was itself the single largest source of defects in this feature (PR #89). Coalescing at the tap
deletes the question instead of answering it, and reads better besides — a disabled button that says
what it is doing beats a tap that resolves into some other attempt's outcome. The delivery path stays
serialized underneath as a floor, so the guarantee does not depend on every caller honoring the gate.

### 4.7 Open-source licenses

The Settings foot carries a **Licenses** row, beside the privacy policy, opening a page that lists
every third-party component this build bundles and the license each ships under. Names only, one
row each — the list runs to around ninety entries, and a version and license on every row turns a
scannable index into a wall; tapping a name opens the version, who wrote it, and a link out to the
full license text.

**The authors are part of the attribution, not decoration.** Apache-2.0 §4 asks that attribution
travel with the code, and almost everything bundled here ships under it; a page naming only the
license has stated the terms without stating who they are for. So the details dialog names the
component's declared developers, or the organization that published it where no developer is
named, and omits the line entirely where the component's own metadata names nobody — an empty
"By" would be a claim about authorship the export cannot support. Names only: the export also
carries organization URLs, and a second link per component would bury the license link the dialog
exists for.

**The attribution list names what the APK actually bundles.** The build ships Play's in-app update
library and the Play Services stack beneath it, and the list names what the APK actually
bundles rather than what the dependency graph mentions. It is kept current by the build rather
than by hand, so a dependency bump cannot quietly leave it stale.

**A link that cannot open says so.** On a device with nothing able to handle a web link, the tap
would otherwise be absorbed and read as the app being broken — principle 2's failure, not a
graceful degradation. The dialog states the failure instead, and clears it on the next attempt. No
fallback route to the URL is offered: where there is no browser there is nowhere to send it, and a
copy control would be more chrome than a two-line metadata dialog earns.

**Rows are ordered by the name shown, not by dependency coordinate.** The coordinates are hidden
and there is no search, so the displayed name is the only thing a reader can scan by. The ordering
is the page's own guarantee rather than a side effect of how the list happens to be parsed.

### 4.8 Text size

Snoozemo's own text can be sized from Settings. The setting is a **multiplier applied on top of
the system font scale**, not a replacement for it: a user who has already enlarged text system-wide
keeps that, and this only says how much bigger or smaller Snoozemo should be than everything else.
80%–160%, **continuous**, **defaulting a notch above the system's own size** (115%). It defaulted to
the system's size at first, on the argument that Snoozemo's screens are read at leisure and should
look like the rest of the system until the user says otherwise; reversed on seeing it (maintainer,
2026-09-07), because this app's screens are short — a card, a row of settings, a chooser with a few
rows — and matching the system left space unused and the text smaller than it needed to be. The
setting is still an adjustment rather than a correction: 100% is one drag away and is stored like
any other choice, and only the starting point moved, so a size already chosen is read back
unchanged. Only text scales; paddings, icons, and touch targets keep the layout the 4dp grid
describes.

Two ways to change it, both moving the same value:

- **The Settings slider**, which resizes the page as it is dragged — the settings screen is its own
  preview — and persists once on release. A **`−` and a `+` button** either side of it step the size
  by one percent per tap, persisted at once, for landing on an exact size a drag only gets near
  (maintainer, 2026-10-24); a size between two percents steps to the next whole one, and each
  button turns off at its end of the range. The buttons and slider hold still on screen while they
  resize Settings: the page scrolls by however much the rows above grow or shrink, so tap after tap
  (or the rest of a drag) lands on the same control, until the user scrolls the page themselves
  (maintainer, 2026-10-25).
- **A two-finger pinch anywhere in Snoozemo** — every screen, the welcome flow, both dialogs and the
  ringer menu included — tracking the fingers as they
  move and persisting where they stop. *Anywhere* is meant literally (maintainer, 2026-09-07):
  each popup the app opens is a window of its own that neither the chosen size nor a gesture
  reaches on its own, so every one of them re-establishes both. A dialog hosts the pinch on its
  surface rather than over its whole window, so one gesture spans title, body and buttons while a
  tap on the scrim still dismisses it.

The gesture is **continuous, not stepped**: the text lands wherever the fingers put it, and the
slider is continuous for the same reason — a stepped slider beside a continuous pinch would round
the user's size away the next time they touched it. It is also **amplified rather than 1:1**: the
offered range is only 2× wide, so fingers tracked exactly would need a screen-wide spread to cross
it and an ordinary pinch would be worth almost nothing, which reads as the gesture not working. A
comfortable one-hand spread covers most of the range instead.

**A small gesture does nothing at all.** The fingers must change their *separation* — not merely
travel — by a threshold well above the platform's own touch slop before anything resizes, and the
movement that crosses it is spent rather than applied, so the size starts moving from where the
gesture became a pinch instead of jumping by it. Both halves of that are the point: a two-finger
scroll, or a phone picked up by its screen, changes nothing and leaves the user no setting they
never knew they changed, while anyone deliberately trying a pinch crosses the threshold in the
first moment, which is what keeps a gesture nobody documented discoverable. Below it the events are
not claimed either, so a two-finger scroll still scrolls the page; a real pinch takes them, so a
list does not scroll under the fingers. Single-finger taps, drags, and scrolling are never
affected. The distance itself is a tuning value and lives in the code, not here: the device check
`TODO.md` carries may move it.

A **Pinch to resize text** switch turns the gesture off for users who trigger it by accident. It is
on by default, because the gesture is how most people will discover the setting at all.

The stored size is clamped on read, so a value written by a build with a wider range can never size
a screen past what this build lays out. Every screen renders from the size held in memory, warmed
at startup (§4.1), so no screen waits on disk to draw. **That narrows the window rather than
closing it**: the warm-up cannot block startup, because a cold tile tap runs through
`Application.onCreate` on its way to arming and nothing may sit in front of that (§6.9) — so a
screen composed in the first instant of a cold process can still draw at the default and correct
itself when the read lands. Blocking the first frame on it instead would trade a rare one-frame
resize for a guaranteed wait, which is the worse of the two (principle 5). A refused save says so
on the setting — per field, since the size and the pinch switch can be saved in the same breath and
only one of them fail — rather than letting either springing back read as a missed tap (principle
2).

The range, the default, the pinch and the way a popup window re-establishes the size are shared
with the sibling apps through `mikelward/androidzoom` (maintainer, 2026-10-11), because the
hand-kept copies had drifted apart. Where the size is stored, how a refused save is reported, and
how the Settings rows are worded stay Snoozemo's own.

---

## 5. Do Not Disturb mechanism

### 5.1 Why `AutomaticZenRule`

Apps targeting Android 15 (API 35) and above can no longer change the global DND state or policy.
`setInterruptionFilter()` and `setNotificationPolicy()` still compile, but the platform now silently
redirects them into an *implicit* `AutomaticZenRule` it manages on the app's behalf. Contributing an
explicit rule instead means:

- The rule appears by name in Settings → Notifications → Do Not Disturb (and in the Android 16
  **Modes** UI), so the user can see and disable Snoozemo's influence without uninstalling it.
- It composes with the user's other rules under the platform's most-restrictive-wins merge, rather
  than fighting them.
- Turning it off can't accidentally clobber a DND state some other app or schedule turned on.

### 5.2 Permission

`android.permission.ACCESS_NOTIFICATION_POLICY` — manifest-declared, but granted by the user through
a settings screen, not a runtime dialog:

```kotlin
val nm = getSystemService(NotificationManager::class.java)
if (!nm.isNotificationPolicyAccessGranted) {
    startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
}
```

Listen for `NotificationManager.ACTION_NOTIFICATION_POLICY_ACCESS_GRANTED_CHANGED` to react when it
is granted or revoked. Revocation mid-snooze ⇒ end the snooze and tell the user (D7).

#### How the app screen presents this, and `POST_NOTIFICATIONS` beside it

Snoozemo asks for three things on this screen, and they are not all the same kind of thing. Do Not
Disturb access is the settings screen above — tapping `Allow` shows a short in-app help dialog first
(§4.2), then `Open settings` from it leaves the app, the user flips a toggle, and comes back; the
toggle itself has no result callback. `POST_NOTIFICATIONS` (§4.3) and location (§3.2)
are both genuine runtime prompts that appear in place — location's own disclosure-then-permission
sequence is described there rather than repeated here. They sit next to each other on the same
screen, so the same rules apply to all three:

- **The action is the target, and it is a verb.** Each capability is one row carrying its name, its
  state, and — while something is actually left to do — a button that does it: `Allow`, `Add`. Two
  earlier shapes are ruled out by that sentence. A status line that names a problem and
  does nothing when tapped is the original defect. Making the *whole row* the target fixed it but
  spent the fix on a second problem: the action then had to be described rather than offered
  (`Opens Settings`, `Tap to add`), which reads as a note about what is going to happen, and a row
  that stayed tappable once granted kept offering something to a user with nothing to do (revised
  2026-08-13, maintainer).
- **No row offers an action the platform will ignore.** The system shows the notification prompt
  until it has been denied twice and then silently drops every later request, so past that point the
  row stops offering a prompt and points at the app's notification settings instead. Telling the two
  states apart needs a persisted flag, because `shouldShowRequestPermissionRationale` reports `false`
  both before the first denial and after the last. What it records is an **observed denial**, not a
  request: a dialog the user dismisses without answering costs nothing, so counting launches would
  strand that user in the settings-only state with a prompt still available. A grant clears the flag,
  since granting resets the history the system counts. Both surfaces that ask record what they
  learn, the tile trampoline included — the two prompts are the app's in total, not each surface's,
  and a tile-first user can be through both without opening the app — but only from the **answer**
  to a request, never before one, because nothing on the arm path may read or write a preferences
  file or call the package manager. The tile therefore does not make this distinction at arm time
  at all; it asks whenever the permission is missing, and the system drops the request if the
  prompts are gone.
- **One state is knowingly not covered.** An install whose prompts were already exhausted before
  the flag existed reads as never-denied and cannot correct itself: the platform reports no
  rationale from then on and exposes no permission-state API to an ordinary app. That row keeps
  offering a prompt that will not appear — the defect this design exists to remove, on the one
  install that cannot report it. It costs nothing today, since the app is unreleased and no install
  predates the flag, and closing it needs a device to choose between the candidate signals
  (`TODO.md`) rather than a guess. An unverifiable inference was tried and withdrawn.
- **A capability that is in place offers nothing.** The button is absent once the row has nothing to
  fix, so the row is then a statement — of what snoozes can now do — and the screen's remaining
  controls are the ones that snooze. Turning either capability back *off* is Settings' job, reached deliberately, not a
  button that looks like setup on a screen where setup is finished. The cost is real and accepted:
  there is no longer a route from this screen to the Do Not Disturb access toggle for a user who
  wants to revoke it.
- **Every row uses the same verb, regardless of mechanism.** `Allow` while something is left to do,
  and no button once it's in place — for the Settings toggle and a runtime prompt alike. An earlier
  revision split them (`Grant`/`Granted` for the toggle, `Allow`/`Allowed` for a prompt) to flag
  which was which; that distinction cost the user two words to track and told them nothing they
  needed to act on the row, so it was dropped in favor of one consistent pair (revised 2026-08-24,
  maintainer).
- **The status line names the capability, not the grant** (revised 2026-09-01, maintainer). Each row
  reads `Snoozes can …` when the permission is held and `Snoozes can't …` when it is not — the same
  sentence either way, differing by one word. This **replaces** `Allowed` as the granted-state
  status, which the 2026-08-24 revision above had standardized across every row.

  The reason that standardization is no longer right: `Allowed` answers "did the grant land?", which
  the user already knows because they just did it, and says nothing about what it bought. The screen
  then reads as a checklist to clear rather than a description of what the app can do — and the cost
  falls hardest on the one permission that gates nothing, where "Allowed" left a user with no way to
  tell what they had gained by granting it or would lose by declining. Naming the capability in both
  states makes the row answer the question the user actually has at that moment, and makes declining
  an informed choice rather than an unexplained gap.

  The verb pairing above is unaffected — that rule governs the **button**, which still reads `Allow`
  and still disappears once there is nothing to fix. What changed is the line beneath it.

  **A capability claim waits for everything it rests on to be read** (Codex, PR #171). The
  grant and the rule are read separately, the second answering after the first, so a row that
  rendered on the grant alone would claim the capability for that window and take it back when
  the rule turned out to be off. Every row here is already absent until its own state is read;
  a row that depends on two waits for both. A row whose *missing* state needs nothing further —
  no grant, so no rule to be in the way — still renders immediately.

  **A verified answer is kept and marked stale, never thrown away.** A re-check stops the
  screen claiming the old answer, but the answer itself survives, so a check that ends without
  producing a new one — a refused binder read, a rule lookup that throws — leaves the row
  saying what was last known rather than vanishing. The alternative, clearing and restoring,
  needs a restore on every path that can end without an answer and still loses a race between
  two overlapping re-checks.

  **A row that reports a problem carries the button that fixes it, whatever the problem is**
  (maintainer, 2026-09-01). The access row keeps `Allow` when the grant is held but Snoozemo's
  own mode is switched off, and that button opens the mode's settings screen rather than the
  policy-access one the grant already cleared. The verb does not change with the target: it
  reads correctly against the switch it reaches. A rule Snoozemo could not create at all keeps
  no button — there is nothing there for the user to do.

  **A row names what its own permission buys, and hedges nothing else** (maintainer, 2026-09-01).
  Every capability has runtime prerequisites — the meeting has to be running, you have to actually
  leave the house — and they are obvious to the user, so qualifying the copy for them ("can offer
  to end with a meeting") buys nothing and costs the plain sentence. Prerequisites carried by
  *another row* are visible in that row: whether the notification the meeting's end time arrives on
  can reach the user is what the notifications row says. What does get its own status is a
  capability the build genuinely lacks, because no other row says so.

### 5.3 Rule lifecycle

Create **one** long-lived rule at first successful onboarding, not one per snooze — rules are
user-visible objects and churning them would litter the DND settings screen. Persist the returned id.

```kotlin
val rule = AutomaticZenRule.Builder("Snoozemo", CONDITION_ID)
    .setType(AutomaticZenRule.TYPE_OTHER)
    .setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
    .setZenPolicy(defaultPolicy)
    .setConfigurationActivity(ComponentName(ctx, SettingsActivity::class.java))
    .setTriggerDescription("While you're at a place you snoozed")
    .setManualInvocationAllowed(true)
    .setIconResId(R.drawable.ic_snooze_mark)
    .setEnabled(true)
    .build()
val ruleId = nm.addAutomaticZenRule(rule)   // requires ACCESS_NOTIFICATION_POLICY
```

`CONDITION_ID` is a stable app-owned URI, e.g. `Uri.parse("snoozemo://snooze")`. This `Builder` is
API 35+ only; minSdk is 35 (raised from 34, PR #88 — §11), so there is no older-constructor fallback
to carry.

**The icon is the `Zzz` mark** (§4.2), so the Modes list and the mode's own screen show Snoozemo's
glyph rather than the platform's generic default for `TYPE_OTHER`. The rule is long-lived, so a phone
that made its rule before the rule carried an icon is given it the next time the app prepares the
rule, and **only while the rule is off**: the platform drops the condition of any rule an app
updates, so updating a running snooze's rule would switch its Do Not Disturb off under it — the
phone ringing while the tile says `Snoozing` (principle 1). An icon the user picked in the Modes UI
is theirs, and is kept.

### 5.4 Turning the rule on and off

```kotlin
fun setSnoozed(on: Boolean, reason: Reason, placeName: String) {
    val state = if (on) Condition.STATE_TRUE else Condition.STATE_FALSE
    val summary = if (on) "Snoozing at $placeName" else "Left $placeName"
    val condition = Condition(CONDITION_ID, summary, state, reason.toConditionSource())
    nm.setAutomaticZenRuleState(ruleId, condition)
}
```

The `source` argument is worth setting correctly: `Condition.SOURCE_USER_ACTION` when the user
tapped the tile, `Condition.SOURCE_CONTEXT` when the presence engine decided. The platform surfaces
this in the Modes UI so the user can tell "I did this" from "my phone did this."

### 5.5 Zen policy

Default to `INTERRUPTION_FILTER_PRIORITY` with a `ZenPolicy` allowing alarms, media, system sounds,
and calls from repeat callers — the shape most people already expect from DND, and one that keeps a
genuine emergency reachable. Total silence is available in settings but is not the default, because
defaulting a location-triggered mechanism to "nothing gets through" is how you miss something that
matters.

Optionally attach `ZenDeviceEffects` (`setShouldDimWallpaper`, `setShouldUseNightMode`,
`setShouldDisplayGrayscale`) as an opt-in "make the phone boring too" setting. Nice-to-have, not v1
scope.

### 5.6 Pre-existing DND

If DND is already on when the user arms, Snoozemo still turns its own rule on. Because the platform
merges most-restrictive-wins, this is safe and idempotent. On release, Snoozemo turns off *only its
own rule* — whatever else was making the phone quiet stays. This is the concrete benefit of D1 over
`setInterruptionFilter(INTERRUPTION_FILTER_ALL)`, which would have stomped the other rule.

### 5.7 Bypassing our own DND

Three of the app's four notification channels — `snooze_active` (§4.3), the emergency-only
`snooze_urgent`, and the "ending soon" warning's `snooze_ending` (§4.3) — bypass Do Not Disturb. Without that, arming a snooze puts the phone into the very
interruption filter that would silence the ongoing "Snoozing" card telling the user it worked, and
the one alert that exists to hand back a phone that may still be stuck silenced by Snoozemo's own
rule (`showStuckRule()`, §4.5) — which cannot itself be a casualty of that silence.

`snooze_ended` deliberately does **not** bypass (maintainer, 2026-08-23). A channel's bypass flag is
honored by the platform's DND filtering regardless of which source is currently imposing DND, so a
bypassing channel would let a routine notice — `showEnded()`'s departure/cap card, an interim
"couldn't end the snooze, trying again" — sound through an unrelated DND that has nothing to do with
Snoozemo, such as a Bedtime schedule or another app's rule. That is the user's own choice to be
quiet, and not this app's to override on their behalf (§5.5's "total silence is the user's choice"
is the same instinct). Only the genuine emergency exit needs to survive an unrelated DND source, so
only `snooze_urgent` — carrying `showStuckRule()` alone — claims that exemption for that reason
(`snooze_ending` claims it for a different one: it exists only while a snooze runs, and the DND it
must reach through is Snoozemo's own; a vibration-only warning, it costs a buzz through an
unrelated source at worst, which the user can switch off per channel); everything else
that used to share `snooze_ended`'s bypass now respects whatever else is silencing the phone, same
as any ordinary app's notifications would (Codex, PR #92, raised the mechanism; the split itself is
the maintainer's call).

The platform only honors a channel's bypass flag from a caller that currently holds
`ACCESS_NOTIFICATION_POLICY` (§5.2) — which arming requires, but channel *creation* can happen
earlier than that, at first app launch, well before onboarding can have granted anything. So the
bypass is kept correct across every point where access can turn up afterward: the ordinary
access-granted flow, an out-of-band grant made directly in system Settings while the app was not
running to notice, and — the case that matters most — an arm that gets refused after the rule has
already gone `STATE_TRUE` and cascades straight into the stuck-rule alert without ever reaching the
success path (§7.1). None of this adds policy IPC ahead of the tap; it rides on IPC the arm path
already pays for once the zen write itself has been attempted (Codex, PR #92).

It is a per-channel importance flag, not a zen-rule change, so it does not touch §5.6's "Snoozemo
touches only its own rule" invariant. The user can still switch it off per-channel in Settings
(`ACTION_CHANNEL_NOTIFICATION_SETTINGS` → "Override Do Not Disturb"); that is their explicit choice
to make, not a default Snoozemo takes on their behalf.

### 5.8 The user turning Do Not Disturb off

**Turning DND off from the shade ends the snooze**, as if the user had tapped the tile.

**Two mechanisms, because one of them can fail quietly.** The *timely* answer is a broadcast:
`ACTION_AUTOMATIC_ZEN_RULE_STATUS_CHANGED` carries `AUTOMATIC_RULE_STATUS_DEACTIVATED` for a rule
the user switched off, so this needs no polling and no inference from the interruption filter. The
*reliable* answer is reading `getAutomaticZenRuleState` back on every wake-up: a receiver can be
refused registration, and this process only lives between wake-ups, so a snooze can outlive the only
thing watching it. Re-asking turns that failure into **late rather than never** — the same bargain
§5.2's policy-access reconcile already strikes. Neither adds a wake-up of its own.

**The two paths must agree.** The broadcast and the read-back describe the same platform states, one
promptly and one late, so they resolve to the same reasons — a rule that is **disabled** or
**removed** is a lost capability either way. That needs saying because the platform makes it easy to
get wrong: a disabled rule reports the same `STATE_FALSE` as one the user just switched off, so the
condition alone would tell the user they turned Do Not Disturb off when in fact Snoozemo can no
longer enforce anything. Which explanation they get must not depend on whether our process happened
to be alive.

**"Cannot tell" is never "off", and "deleted" is not "turned off".** The read answers four ways, not
two, because collapsing them loses a distinction the user can see. Only an explicit *inactive* ends a
snooze as the user's own doing; a rule that has been **deleted** ends it as a lost capability, which
says why (§4.5) rather than ending in the silence appropriate to something the user just did. And
*unreadable* ends nothing at all — a failed binder call reading as "the user turned it off" would
turn the phone back on in the middle of a meeting, which is the failure the whole app is arranged
against.

**The record carries its own lifecycle, and that is what a read-back asks about** (maintainer,
2026-09-05). A snooze record is in exactly one of four states — **arming** (written, rule not yet
confirmed on), **armed**, **releasing** (an ending Snoozemo decided on is being attempted, and the
reason is part of the state), **released** (over, and the record is refused). They used to be three
independent flags, and every wake-up that read the rule back re-derived from them what a live record
beside an off rule meant. Independent flags can disagree, and a derivation repeated at each call
site drifts — both happened, repeatedly, and a fix would reach one caller and leave the rest saying
something else. So the state is recorded, and **every read-back asks one shared function what the
ending is** rather than each deriving its own answer.

The states are **ordered, and a record only moves forward through them**: an ordinary rewrite of a
live record — a clock rebase, an extension, a tracking change — promotes and never demotes, so it
cannot erase a release another process recorded a moment earlier. Only a **new arm** starts over,
and only the **user's own ending** steps back, superseding a release of ours that was refused. What
had been a rule each caller was expected to remember is now a property of the one place records
reach disk.

**An off rule with a live record has two explanations, and the platform reports only one of them.**
`STATE_FALSE` says the rule is off, not *who* turned it off — so a process that died between turning
the rule off itself and clearing its record would come back, find exactly that, and blame the user
for an ending it decided on. Because the user's own ending is the one deliberately kept silent
(§4.5), the real reason would disappear along with the notification explaining it. Snoozemo
therefore records **why** a release is being attempted before attempting it, and prefers that
recorded reason over the inference — on both read-backs, the service's and the no-service
fallback's — but only for the endings *it* decided on. A manual ending needs
no marker: losing one to a crash falls back to "the user turned Do Not Disturb off", which is
equally silent and equally the user's, so nothing observable changes. It does **retire** one it
finds, though — the user's own ending is the one thing that supersedes a pending release rather
than continuing it, and that fallback holds only while there is nothing else on disk to be read
instead. Read before written, so the tap pays a lookup rather than a write unless a refused release
really did leave a reason behind — and that write does not block, unlike the marker's own, which
has to be durable before the rule goes off. This one only has to beat a process death inside that
same window, and the ending's own record erase writes the file without it. That is what keeps the tile-tap
path free of disk work, and it is a consequence of the design rather than a concession to it. Every
release path Snoozemo decides on writes it, the no-service fallback included, and only a **new
arm**, a completed release, or an abandoned one clears it: a rewrite of the live record — a clock
rebase, an extension, a tracking change — leaves it alone, because the reason it would erase may
belong to a release of that very snooze still in flight. A refused release on any of the app-decided
endings re-arms the cap and escalates rather than waiting, since neither a status broadcast nor a
restoring wake-up is guaranteed to repeat — and it **keeps its marker** while it does (maintainer,
2026-09-05, reversing the earlier rule that a marker whose release failed was discarded). A
retryable refusal is not an abandoned ending: the retry re-enters the same ending with the same
reason and rewrites the marker with it, so a marker that outlives a refusal names the ending the app
is still pursuing, not a stale one. If the user turns Do Not Disturb off before the retry lands, the
snooze is reported as ending for the reason the app had already decided on — the cap had fired, the
departure had been detected — which is louder than the silent user ending, never quieter
(principle 2). Discarding it bought nothing that keeping it costs, and was itself a disk write that
could fail, leaving a class of "stale marker" to guard at every later read-back; keeping it deletes
the class. A restoring wake-up that finds a marker beside a rule still **on** therefore leaves it
alone: the release it belongs to is still owed, and the cap it re-armed will complete it. It is not
the same as marking the record released: that marker suppresses the record, and writing it before a
zen write that can still fail would strand a live snooze with Do Not Disturb on and nothing left to
turn it back off.

**Only where it can act, and never over an unfinished arm.** The read-back runs on the wake-ups that
restore, not on the explicit endings — those are already on their way to turning the rule off, so
reading its state first buys nothing and puts policy IPC between the user's tap and their phone
making noise again. And because the record is written *before* the rule (§4.1), a record over an off
rule is ambiguous in a second way: the arm may simply never have completed. Snoozemo records that
the rule went on **the moment it goes on** — not when the anchor later arrives, which can be the
full 10 s ceiling away — and **on the record itself**, so the two can be told apart — an interrupted arm is
**finished** rather than read as a deactivation and silently discarded. On the record and not beside
it, because a marker stored separately is wiped by the next ordinary update of the record it
describes, and a running snooze that reads back as an unfinished arm gets its rule re-asserted over a
Do Not Disturb the user switched off.

**And never on a snooze the app has been holding all along** (maintainer, PR #243). The read exists
for exactly two situations, both of which are about *not having heard the broadcast*: the receiver's
registration can be refused, and the process only lives between wake-ups, so a snooze can outlive
the only thing watching it. Where neither holds — the service still holds the snooze it picked up,
and its receiver is registered — a status change would already have arrived as a broadcast, and the
read can only repeat that or contradict it. It contradicted it: every wake-up that is not an arm or
an explicit ending took the read, and *choosing an end time* is one of those, so refining a running
snooze asked the platform whether the user had reached the Do Not Disturb switch and ended the
snooze when the answer was no longer "on". Liveness alone is not the test — a process whose
registration was refused is awake and blind, which is the first situation, so the read still runs
there.

**The read has to happen before the restore.** A process that died before the user turned Do Not
Disturb off never heard the broadcast, so the next wake-up's state read is the only thing that can
notice — and restoring a persisted snooze re-asserts the rule, which overwrites exactly that
evidence. Reading first is what stops Snoozemo re-silencing a phone its user deliberately
un-silenced; a snooze whose rule is already off is picked back up only to be ended, never to be
re-asserted.

Both are API 35, and so is the floor this app installs on (§11), so every device that can run
Snoozemo has them. An earlier draft here recorded a gap on API 34 — true when written, and made
moot by the minSdk raise that followed it.

Ending is not merely tidier than letting the snooze run on; **it is what makes the next snooze
work**. A deactivated rule stays deactivated until its owner sets it back to `STATE_FALSE`, so a
snooze left running here would leave the *following* tap turning on a rule the platform ignores —
the tile reading `Snoozing` over a phone that still rings, which is principle 1's failure reached by
doing nothing. Ending the snooze issues exactly that `STATE_FALSE`.

It gets its own `EndReason` so §4.5's "every ending has a reason" holds, but **no notification**: the
user turned DND off because they wanted the phone back, and a card telling them the phone is back is
worse than silence. Two related statuses fail open (D7) instead, because a rule that is `REMOVED` or
`DISABLED` can no longer enforce anything: a running snooze ends as `LOST_CAPABILITY`, and a removed
rule is recreated only when nothing is running. A **disabled** one is never re-enabled behind the
user — they did that deliberately.

Every one of these is gated on the rule being *ours*, and **ours means the rule this snooze was
armed with** — recorded on the snooze the moment the rule goes on, and again on every re-assertion
(2026-09-05), as the rule the state write itself reports rather than one read back after it, since
a replacement can be minted between the two. §5.6's "only its own rule" governs reading as well as writing: another app's mode
ending, or a user schedule's, must never end a Snoozemo snooze. The comparison is against the
recorded rule rather than the id the app holds *now*, because the two part company in one ordinary
sequence — the user deletes the rule, and the tile's next shade-open mints a replacement. Judged
against the current id, that sequence went silent twice over: the original's `REMOVED` broadcast
named an id the app no longer held and read as somebody else's, and the next wake-up's read-back
inspected the replacement — enabled, and off — and reported the user turning Do Not Disturb off. A
lost capability, which explains itself, hidden behind the one ending kept quiet. Remembering the
displaced id instead of recording the rule was rejected: ownership inferred from a value that moves
needs a new guard for every way it can move. A record written before it named its rule falls back
to the current id, which is the behavior this replaces.

Two neighboring cases are deliberately out of scope: the user turning DND *on* while we are idle
(at worst the tile reads `not snoozing` beside a quiet phone), and another app's rule ending while
ours is on (nothing to do).

### 5.9 How loud a snooze may be

Do Not Disturb decides **who** reaches you during a snooze; it says nothing about **how loudly**
they arrive. §5.5's policy lets calls and messages from the senders the user has chosen through, and
those then ring at the normal ringer volume — which is the wrong answer for the commonest reason to
reach for a snooze. Neither `ZenPolicy` nor `ZenDeviceEffects` carries a ring-or-vibrate choice, and
the platform's own Modes UI offers none: the ringer is a separate axis, and the global ringer mode
is the only thing that can express it.

So Snoozemo carries a **ceiling** — `Ring`, `Vibrate`, `Silent`, defaulting to `Vibrate`
(maintainer, 2026-09-02) — and lowers the ringer to it for the duration of a snooze. Settings
offers it as one sentence completed by a dropdown: *When snoozing set the phone to* `Vibrate`.

**A ceiling, not a value forced on the phone** (maintainer, 2026-09-02), which is the same thing the
volume panel's own bell / vibrate / mute control is, so it is what a user already expects. Two
consequences follow, and both are deliberate:

- A phone **already quieter** than the ceiling is left alone. Silent under a `Vibrate` snooze
  stays silent; raising it would be the app making a phone louder than its owner set it, which is
  not this setting's job in either direction.
- `Ring` is not "force audible" — it imposes nothing and never touches the ringer, so a
  phone its owner keeps on vibrate goes on vibrating.

`Vibrate` is a ceiling on the platform's terms too. `RINGER_MODE_VIBRATE` always vibrates the
*ringer*, but a notification vibrates only if the user's own vibrate setting is on — so an allowed
*message* may arrive with no buzz at all. Accepted rather than worked around: there is no API to
force it, and forcing it would assert a floor this setting deliberately does not have.

**No new permission.** `AudioManager.setRingerMode` is documented as disallowed, from API 24
onward, for adjustments that would toggle Do Not Disturb unless the app holds Notification Policy
Access — which is §5.2's `ACCESS_NOTIFICATION_POLICY`, the grant without which there is no snooze to
be quiet for. Android 15's restriction on changing global Do Not Disturb names `setInterruptionFilter`
and `setNotificationPolicy` only; the ringer is untouched by it.

**The ceiling is applied before the rule goes on, because that same sentence cuts the other way**
(device capture, API 37, 2026-09-11). Holding Notification Policy Access does not exempt Snoozemo
from the coupling — it is what *permits* it. A ceiling written while our own rule was active turned
Do Not Disturb off, the platform deactivated the rule within milliseconds, and §5.8 read that
deactivation as the user reaching the shade: the snooze ended about 180 ms after it started, with no
notification, because §5.7 deliberately says nothing for a user-initiated ending. Tapping the tile
appeared to do nothing at all. The volume panel's own bell / vibrate control does **not** do this —
it is the system's internal ringer path — but no app can reach that path, so the order is the fix.
Written first, there is no zen of ours for the coupling to turn off.

**What the ceiling costs the arm, counted rather than assumed.** On a fresh arm it is a loan
read, **two synchronous preference commits before the mode write** — rule 1 requires the way
back on disk before the ringer moves, and declines the borrow outright if it cannot be written
— and one after, plus a fixed-volume check and a mode read. Both stores are warmed at startup,
so none of it pays for a cold file load. A re-assertion normally writes nothing, since an
outstanding loan is never overwritten; the one exception is a loan whose own write never landed,
which it finishes. A `Ring` ceiling imposes nothing and returns before any platform call at all.
The un-stick record below adds one more read, from the same warmed file the rule id uses, and
writes only where the signal is new — the finishing branch, an arm that confirms the rule on,
and a release.

**An arm always has priority over startup reconciliation.** The ringer's lock is
process-wide, and the recovery check that hands back a loan a dead process left behind wants
it too — so on a cold tap the arm could queue behind a hand-back ladder, which under this
order means queuing in front of Do Not Disturb. **Every arm is counted from before it asks
for the lock**, and reconciliation yields to that count at every point it can: before asking
for the lock, again the moment it holds it and before any recovery work, and between writes
when an arm turns up mid-hand-back. Standing down leaves the record exactly as it found it —
the loan and the ceiling it was taken for both stay, since dropping one without the other
carries a stale borrow into the next snooze with nothing recording what the phone is owed. Timing is not what the
guarantee rests on — a fixed wait only moves the race, since whoever starts the recovery
thread, a tap can land just as the wait expires. A short wait before it runs at all is kept
anyway, because it removes even the one-write pause in the ordering that is most common: a
cold start, where the tap is what started the process. Yielding costs nothing that matters —
it decides whether the phone is audible again now or shortly after, in a rare recovery case,
and the loan stays on disk throughout for the next start, the next release or the next time
the app is opened. The retry alarm's own path still waits on the lock, because its one-shot
alarm is already spent and a stand-down there would leave a stranded loan with nothing
scheduled.

**A re-assertion is the one arm the order cannot help, so there the rule is un-stuck**
(maintainer, 2026-09-11). A cap re-arm or a restore after process death runs with the rule
already active, and rule 1's own recovery writes the ringer on one of those: the case where a
loan was recorded but its write never landed, which the next arm *finishes*. That write trips
the coupling like any other, and `STATE_TRUE` cannot undo it — a deactivated rule stays
deactivated until its owner sets `STATE_FALSE` first (§5.8). Left alone, the re-assertion
would report itself applied over a rule the platform is ignoring and then end the snooze as a
user-initiated ending, which is this whole section's bug reached by the one path reordering
cannot reach. So that arm turns the rule off and on again.

The cost is stated rather than hidden: Do Not Disturb is genuinely off between those two
calls, so a call arriving in that window rings. It is accepted **only here** — the same
off-and-on cycle was rejected as the general design, because on every arm it is a visible
flicker for no gain, where this is one rare recovery path, mid-snooze, against a snooze that
silently stops being one. The alternative, skipping the finish while the rule may be active,
is worse: it restores the failure rule 1's finish exists to prevent, leaving the phone above
its ceiling for the snooze's whole length.

**If the rule will not go back on, the snooze ends and says so.** The ceiling write is what
leaves the phone audible here — it turned Do Not Disturb off — so a re-assertion that then
cannot get the rule back on reports an ending rather than a refusal worth retrying. Keeping
the snooze armed on the platform's "refused, may work next time" would ring until the
duration cap under a card reading `Snoozing`, which is principle 2's failure.

Only one refusal needs saying differently: every other reason already means nothing is left
to release. That one, though, arrives from two places with opposite needs — this one, and a
rule the user disabled whose condition could not be reset, where the record is what will
eventually drive that condition off, and ending would leave a trap that silences the phone
the day they switch the rule back on. **What parts them is what was actually written**: the
trap needs a state change the platform *accepted*, since that is what sets the condition and
the refusal comes afterwards, from the arm's own confirmation noticing the rule is off. A
refusal over a write that never landed cannot have armed anything, so only that kind is ever
called an ending. Beyond that the platform is asked — the rule's live activation, read only
after a refused re-assertion on the branch that finished a loan — and where it will not say,
which is always below API 35 (§5.8), the reset's own result stands in: one that landed means
we turned the rule off ourselves and nothing is enforcing.

**The trap's own retry is kept only while a condition is actually left set.** A rule the user
disabled keeps the record because that record is what will eventually drive its condition off
— but where our own reset landed and no re-arm was accepted, the condition is already clear,
so there is nothing to come back for and a disabled rule enforces nothing. Keeping the snooze
there would read `Snoozing` over a phone that is not quiet, so the arm ends and names the
disabled rule.

**The requirement to un-stick outlives the arm, so it is written down** (maintainer,
2026-09-11). The signal that starts an un-stick is one-shot: the finishing ceiling write marks
the loan applied, so the next `quiet` reports nothing and the next arm sees an ordinary
re-assertion. That matters because this path can end *unconfirmed* — always, below API 35 —
which keeps the snooze for the cap to retry, and the retry would otherwise report `Applied`
over a rule the platform is still ignoring. So an arm that cannot point at a live rule records
that the rule still needs the cycle, every arm reads that record, and **only a rule confirmed
on clears it** — an arm that ends up `Applied`, or a release whose own `STATE_FALSE` lands.
Every other answer leaves it, deliberately: it is also what tells a *refused* release that
nothing is enforcing, so clearing it on an ending — which looks right, since the reset that
produced the ending did land — takes that away exactly where it is needed. A record that
cannot be read is treated as set, the same direction: an unreadable one says nothing, and
reading it as clear would skip the cycle on exactly the retry it exists for. It is not,
though, treated as one already on disk — an arm whose signal is new still writes it, since a
guess lives only in this process and a read can fail where the commit after it lands. It is written **before** the cycle
for the reason rule 1 writes the way back before the ringer mode: a process that dies between
the two calls leaves a rule the platform is ignoring, and the record is the only thing that
would know.

**And it is what a refused release reads.** Rule 3's re-quiet rests on the snooze still being
*enforced*: the rule exists, the platform may accept the change next time, and the phone is
quiet meanwhile. A rule recorded stuck is one the platform is ignoring, so lowering the ringer
again there would leave the phone under a ceiling with nothing silencing it until a retry or
the cap — principle 1's failure. The release reads the record before its own write, since the
refusal itself cannot tell the two apart, and leaves the phone as the hand-back left it.

The alternative was cycling on *every* re-assertion, which needs no record at all — and pays
the flicker above on every cap re-arm and every restore rather than on the rare finishing arm.
A stale record is bounded the other way: it costs exactly one extra cycle, since the next arm
does it, confirms, and clears — and on a fresh arm that cycle is not even visible, because Do
Not Disturb is off before it anyway. The residual is narrower than the one it replaces: a
process that dies between the ringer write itself and the record.

**An unconfirmed arm's retry is only as good as the record behind it, and that is open.** The
retry is the next arm reading this record, so a write of it that did not land leaves the
promise unbacked: a process dying there leaves a rule the platform ignores, a loan already
marked applied so nothing re-derives the signal, and a restore reporting `Snoozing` over an
audible phone. Ending the snooze instead is not the answer it looks like — `RULE_TURNED_OFF`
is `nothingLeftToRelease`, and callers take that at its word, discarding the record and the
cap **without** a release, so an ending claimed over a rule that was in fact active leaves it
on with nothing left to turn it off, which is principle 1's failure rather than principle 2's.
Both ways out were tried in review and each broke the other's case; the residual and the
candidate designs are in `TODO.md`.

**A refused arm gives back only what it took itself.** Under this order a *fresh* arm has already
taken the ringer by the time the rule write is refused, so it hands it back and leaves the phone
where the user had it. A re-assertion has not: an outstanding loan is never overwritten, and one
whose write never landed is *finished* rather than taken, so both belong to the snooze that is
still running — and that refusal is the retryable one, which keeps that snooze armed. Handing back
there would drop a live snooze's ceiling for the rest of it. The ceiling record stays either way,
since a live snooze that has forgotten it could not report the shortfall it is now having.

Two things that order does not fix, both recorded rather than assumed away:

- **Arming on a phone that already has another Do Not Disturb source running** — a bedtime
  schedule, another app's rule — still writes the ringer with zen on, and turns *theirs* off. That
  breaches §5.6, and it is the same exposure the `Silent`-ceiling hand-back has always carried.
- **The release path keeps the opposite order** (ringer back, then rule off) for the reason rule 1
  gives: the loan record is what a retry reads, and undoing the quiet after a release that cleared
  the record would leave a phone on vibrate with nothing left that knows better. The hand-back is
  an audible-direction write, so it trips the coupling too — harmless for our own rule, which is on
  its way off regardless, and the same §5.6 exposure for anyone else's.

Both wait on the device check `TODO.md` already specifies rather than a guess about how manual Do
Not Disturb and other apps' rules are represented on current API levels.

**The ringer is borrowed, and the loan is what gives it back.** Ringer mode is global device state
that outlives the process and the reboot, so a snooze that quiets the phone and then loses the way
back leaves it quiet with nothing anywhere that knows better — principle 1's failure, in its most
literal form. Six rules keep that from happening, and each one prefers the audible mistake:

1. **The way back is recorded before the ringer moves**, durably, and the borrow is *declined* if
   that record cannot be written — and the *cached* record is dropped with it, because a `commit`
   that returns false has still updated this process's own copy. Left there, a service recreated
   without the process dying would finish that phantom borrow and quiet the phone, and the next
   process death would reload a disk with no loan at all. Ringing through one snooze is the cheaper
   error. That ordering
   leaves a window — a loan on disk and a ringer that has not moved — so the record carries whether
   the change was **applied**, and a snooze re-asserted with an unapplied loan *finishes* it rather
   than skipping it. Skipping was the failure: a process death in that window left the phone loud
   for the snooze's whole length, with rule 2 politely declining to touch it. Both halves of that
   marker are evidence rather than assumption: it is set only by a write that could be **read
   back**, since a setter that silently did nothing while the read-back failed would otherwise be
   recorded as applied and every later re-assertion would take no action at all; and finishing an
   unapplied loan requires the live mode to be exactly where the record says it was **found**,
   since anything else means somebody else moved it first and finishing would raise a phone its
   owner has since quieted.
2. **The loan is never overwritten, and neither is the choice.** An arm re-asserted after process
   death, or by the cap alarm's own re-arm, finds a loan outstanding and takes nothing — a second
   borrow would record the quiet mode as the way back and no later release could make the phone
   audible again. The *choice* the snooze is running under is captured once, at its first arm, and a
   re-assertion reuses it rather than reading the setting again: otherwise a ceiling changed
   mid-snooze would be applied by the next restore, which is precisely what this design defers.
   The record names the snooze it belongs to — its start instant, the one field a snooze carries
   unchanged from first arm to last re-assertion — and is honored only for that snooze. Without
   that, a record one snooze left behind (a clear that never reached disk, a retry that lost its
   race to the next arm) was read as the next snooze's own, and a stale `Silent` could quiet a
   snooze the user had configured as `Ring`. A record naming another snooze is read the audible
   way: the setting is read afresh and the record becomes this snooze's. A record naming no
   snooze predates owners and may be either a snooze restored across that upgrade or a stale
   one, so the **more audible** of it and the setting is taken — right in both cases — and it
   becomes this snooze's from then on. A loan still outstanding under a record being replaced —
   another snooze's, or an owner-less one adopted at a louder ceiling — is handed back first:
   left standing it would block a second borrow and keep the phone at the old ceiling with
   nothing to report. A hand-back that is refused declines the replacement altogether, leaving
   the old record in place for its retry ladder, so nothing ever claims a ceiling the phone is
   not at — and says so at once through the stuck-ringer notice (rule 5), because that ladder's
   retries leave a loan alone while a snooze is live and this snooze's own release is the next
   thing that hands it back.
3. **The ceiling is forgotten only once the release is confirmed.** The ringer is handed back
   *before* the zen rule goes off, so that a refused rule write cannot leave a quiet phone with no
   loan — and a refused rule write **keeps the snooze running**. Clearing the record with the
   hand-back would then leave a live snooze whose ceiling nothing remembers: the card could not
   report the shortfall it is now certainly having, and the next restore would adopt the choice
   meant for the following snooze. Confirmed does not only mean the rule was turned off: a release
   that finds no policy access, no rule, or the rule already disabled has established that nothing
   of Snoozemo's is silencing the phone, which is the same thing the ceiling was recorded to
   outlast. Only a platform that *refused* the write leaves something still to release, and only
   there is the record kept. An **arm** reaching those same readings ends the snooze rather than
   starting one, so it hands the ringer back and forgets the ceiling exactly as a release does —
   because nothing else would. A re-assertion that finds nothing to silence is finalized without a
   second zen call, which would otherwise leave a loan taken before the process died holding the
   phone quiet with no retry scheduled. A *refused* arm is deliberately not in that set: it keeps
   the snooze armed for the cap to retry, so the loan is still owed to a snooze still running. And
   a refused *release* is the mirror of it — the snooze keeps running, so the ringer handed back
   before the rule write goes back down again. That hand-back is unconditional on purpose, and the
   window it buys is microseconds wide only when the release succeeds; on a refusal it would
   otherwise stay open, phone above its ceiling, until some later re-assertion. The idle check below drops it on its own terms: having established
   that no snooze is running, it clears the ceiling on **every** path out — loan or no loan, handed
   back or not — because nothing calls the release path's forget for a snooze that ended without
   one, and a record left there is read by the next arm as its own.
4. **A ringer the user raised above the ceiling is theirs, observed as it happens.** The signal is
   whether the user *raised* the ringer above the ceiling while the snooze held it — recorded on the
   loan by a `RINGER_MODE_CHANGED` receiver, not inferred at give-back time. The give-back runs while
   Snoozemo's own rule is still active, and an active rule makes `getRingerMode` report *quieter* than
   the ceiling that was set; a comparison taken then mistook the platform's own coupling for the user
   and disowned a loan it should have handed back, leaving the phone quieter than the user left it
   (device report, 2026-09-12). So only the one direction that neither a ceiling write nor the
   coupling can produce is claimed — **louder** than the ceiling, which only the user can reach.
   The receiver reads the **live** mode against the **current** loan, not the mode the broadcast
   carried: a change handed to a background worker is acted on whenever it runs, so the carried mode
   is a fact about a past instant, and judging it against now's loan would let a hand-back's delayed
   `NORMAL` mark the *next* snooze and leave that one quiet. The live read asks "is the ringer above
   this loan's ceiling right now", which the next snooze's own quieter ceiling answers no. The flag
   is the **last observed** state, not a one-way latch: a raise the user takes back before the snooze
   ends clears it again, so the give-back hands the ringer back rather than disowning a loan the user
   no longer holds raised. An observation is trusted only within the run that made it: a raise a later
   process cannot confirm it saw — a restart, a cold reconcile after a death — is handed back like any
   other unconfirmed one, the safe direction, at the cost of undoing a raise the user did keep. When the
   loan carries a raise, the record is dropped and the mode left alone; and it *stays* alone, because
   the hand-back reports the disown, so a release the platform then refuses does not re-apply the
   ceiling over it. Every other case — no raise seen, a raise the platform hid behind the active rule
   or that a dead process could not observe, a user *lowering* the ringer — hands it back, which is
   the safe direction: a phone put back to how the user had it before the snooze is a gesture to undo,
   where one left quiet after a snooze it was told had ended is the worse of the two.
5. **A refused hand-back is retried, not finalized.** The release path retries the write a bounded
   few times — a borrow that succeeded proves the device accepts the call, so a refusal there is
   almost certainly transient. Where all of them fail it asks for a **durable successor**: an
   `AlarmManager` wake-up whose receiver re-runs the hand-back with no service and no snooze to
   resolve, since the loan is its whole subject. That alarm exists because a completed release
   erases the record and cancels every other alarm, so the loan on its own schedules nothing — and
   the checks at process start and app-open are likely rather than guaranteed. It is armed only
   after those refused writes, so in the normal case it wakes nothing (§9). A tally that cannot be
   stored **ends** the sequence rather than restarting it: each firing may wake a fresh process, which
   would read the same stale count and schedule the same first delay forever, which is the unbounded
   wake-up the pacing exists to prevent. **The first round refused with no snooze running tells
   the user**, not the last (on the release path itself a refused rule write can keep the snooze
   armed, so the notice waits for the first retry, a minute later) — a notification (`Ringer not restored` / `Tap to restore.`), because the
   snooze has ended and taken the ongoing card with it, the loan alone is not something a user can
   read, and the ladder spans about five hours: telling them only when it ran out left a phone on
   vibrate for hours after a snooze it was told had ended (field report, 2026-10-12). The retries
   go on behind the notice, which comes down again the moment any later hand-back succeeds or the
   user's own change disowns the loan. **Tapping the notice puts the ringer back**: it opens the app,
   which hands it back at once while visible. On Android 17 that is the path that works — background
   audio hardening silently ignores `setRingerMode` from an app with neither a visible activity nor a
   foreground service, whatever its target SDK, so the retries from the alarm and a release made with
   no service running are dropped without an error (field report, 2026-10-12). So every snooze
   holds a foreground service from its arm to its end (§3.4, amended 2026-10-12), and the release
   at the end hands the ringer back from inside it; the tap is what is left for a snooze whose
   process died anyway. Starting one from the end-of-snooze alarm instead was rejected: a
   background start needs an exact alarm, which this one deliberately is not, and would not carry
   the while-in-use capability a target-37 build needs. **Its interval doubles
   and its sequence ends** — a minute, then two, up to an hour, for ten rounds — because a refusal
   can also be *permanent* (a fixed-volume policy appeared, notification-policy access was revoked),
   and nothing about the next attempt would be different: a fixed interval would buy a wake-up a
   minute, indefinitely, for a write that cannot land. The tally lives on the loan, so an alarm
   waking a fresh process resumes the sequence rather than restarting it. Ending the *scheduling* is
   not giving the ringer up: the loan stays, and the two checks below plus the next snooze's release
   still retry from it. A record that cannot be **read** takes the same ladder rather than being
   mistaken for a finished hand-back: there may be a loan under it, and the release that reaches
   it would otherwise turn the rule off and forget the ceiling with nothing left watching. The
   idle check takes it too, and more sharply: that is what the retry alarm's own receiver runs, so
   a one-shot alarm reaching an unreadable record is already spent and returning without a
   successor would leave nothing scheduled at all. A **record that will not go away** takes the
   ladder as well: `commit` returning false leaves the row on disk while this process reads it as
   gone, so the next process finds it back — a stale ceiling can quiet a snooze configured as
   `Ring`, and a stale loan whose set mode the user happens to pick becomes a hand-back that
   overrides them. So does an unreadable answer to *whether a snooze is running*: that resolves to
   "running", which keeps a phone meant to be quiet quiet, but it is not an answer — and reached
   from the one-shot alarm it would otherwise spend that alarm and schedule nothing over a loan
   that may be genuinely stranded. With nothing borrowed it asks for nothing, since there is
   nothing to come back for. Those retries carry no notice at either end, since the ringer itself is already
   where it belongs. Where
   even the tally cannot be written there the wake-ups stop *silently* — a store that cannot be
   read cannot say a loan exists, and a stuck-ringer notice over a phone nothing ever touched is a
   false alarm. Where the *alarm itself* is refused there is one rung below it — this process is
   alive, since it is running that very callback, so its own delayed handler is a real successor.
   Its budget is per episode rather than per process — a rung that succeeds clears the count, or it
   would be spent on behalf of the next stranded loan — and the work happens **inside** that
   callback rather than on a thread it starts: with no alarm
   scheduled and possibly no component owning the process, a thread started and abandoned there can
   be killed before it writes, and this rung exists precisely because it is the last thing left.
   Alongside it: the loan
   is re-checked at process start and whenever the app is opened, and the next snooze's release is
   the last backstop, since its arm declines to borrow over a stale loan.
6. **The loan's decisions are serialized process-wide.** Reading the loan and reading whether a
   snooze is running have to be one atomic decision, not two ordered reads: a cold tile tap runs an
   arm alongside the start-up check, and separately they can interleave into the check handing back
   a stale loan just after the arm declined to borrow over that same loan — a running snooze with no
   ceiling at all. So the hand-back check evaluates "is a snooze running" inside the same lock the
   borrow takes.

**A ceiling that does not hold is said out loud.** Refusals are rare — a fixed-volume device, a
loan that could not be written, a platform rejection — but the user *hears* the difference, so the
ongoing notification carries it as its own clause beside the tracking mode (`Ends when you leave —
still ringing`). It is **observed, not remembered**: the card re-reads the live mode against the
ceiling on every post, which covers a refused borrow and a ringer the user turned back up
mid-snooze with one mechanism, and clears itself when either is put right. The ceiling it is judged
against is the one **in force for the running snooze**, from the choice recorded when that snooze
armed and forgotten when it ends. Its own record rather than the loan's: a ceiling can be in force
with nothing borrowed — a phone already quiet enough is left alone, and a refused change is exactly
the case worth reporting — and the live setting cannot stand in for it either, since a choice changed
mid-snooze governs the *next* snooze and reading it would make the card lie in both directions. It
records the **choice**, not the mode it implies, so that `Ring` — which has no ceiling — is still a
record: without one, a re-assertion would find nothing and adopt whatever the setting said by then.
An outstanding loan is not a substitute for that record in either direction, because it does not say
*whose* snooze it is: one left behind by a refused hand-back would otherwise become the next
snooze's ceiling, running it quieter or louder than the user chose and reporting no shortfall.

A live mode that cannot be read at all is a third answer rather than silence (`may still ring`):
arming faced the same unreadable mode and declined to borrow, so a ceiling in force is certainly not
holding — and *which* mode the phone is in is precisely the unknown, so the clause hedges instead of
naming one.
The two clauses are independent because they answer different questions — whether the snooze will end correctly, and
whether it is as quiet as was asked.

**Driven from the zen controller, not from each caller.** `setSnoozed` is the one call every arm and
release in the app already passes through — the service, the cap alarm, the release backstop, the
restore path — so the ceiling is applied there and no path can forget it. The order is nested:
arming sets the rule first and lowers the ringer only once the rule is confirmed on (nothing may
come between the tap and `STATE_TRUE`, and a refused arm has taken nothing to give back), while
releasing hands the ringer back *before* the rule goes off, so a failed release still has the loan
and every retry path intact. A failed ringer change never fails the snooze; it is reported and the
snooze stands.

**One thing about `Silent` is unresolved and flagged rather than guessed at** (`TODO.md`).
A `Silent` ceiling is the only one whose hand-back leaves `RINGER_MODE_SILENT`, and
`setRingerMode`'s reference says an adjustment that *would toggle* Do Not Disturb is permitted
precisely when the app holds notification-policy access — which Snoozemo does. If that coupling is
still live on API 35+, such a hand-back could turn off a manual Do Not Disturb or another app's
rule, which §5.6 forbids outright. The premise could not be settled from the documentation, and
each candidate mitigation trades that possible breach for a likely breach of principle 1, so the
option ships as the maintainer asked for it with the decision and the device check recorded.

The choice governs the **next** snooze, not one already running. Retargeting a live loan has no
ordering that survives a process death in the middle — the record can name the old mode over a phone
in the new one, or the reverse, and a later release then cannot tell a stale loan from the user's own
change. Deferred rather than guessed at (`TODO.md` Phase 4).

---

## 6. Presence: deciding when you have left

### 6.1 Interface

```kotlin
interface PresenceMonitor {
    fun start(anchor: Anchor, sinceElapsedRealtimeMs: Long): Flow<PresenceUpdate>
    fun stop()
    fun supportedModes(anchor: Anchor): Set<TrackingMode>
}
```

**The evidence seed is the caller's to supply, and it is the arm moment, not "now".** The engine
refuses observations older than evidence it has already accepted, seeded so that nothing from
before the snooze can steer it. A monitor seeding with its own start time gets that right at arm —
they coincide — and exactly wrong at restore: there, "now" post-dates the very exit the restart was
woken to collect, so the one observation that mattered would be dropped as stale. Only the caller
holds the record whose stored clock frame can restate the arm moment, so the seed rides in through
`start`.

**`supportedModes` is the mode's warrant, and it belongs to the monitor** (added while wiring the
monitor into the service, 2026-08-22). A `TrackingMode` is a claim about what is *watching*, and
the anchor's fields alone cannot back it: an anchor with an SSID reads as Wi-Fi-trackable, but
whether anything actually watches that SSID depends on which of the monitor's slices exist for it.
So the monitor states the
modes it can honestly run for a given anchor, and the controller lowers every mode it ever
computes — at arm, on restore, and on every update — to the nearest supported one. Without that,
the first presence report's null degradation would silently promote the mode back to the anchor's
paper capability, undoing the arm's honesty one update later.

A **set**, not a single best-mode ceiling, and the shape was forced in review: degradation moves
*through* modes a ceiling cannot vouch for. A fenced anchor's best mode is full tracking, but when
location degrades, the fallback claim is Wi-Fi-only — and whether that is honest depends on
whether anything watches Wi-Fi, which a ceiling of "full" cannot say. Duration-only is always
treated as supported: the cap needs no sensor.

Each `PresenceUpdate` carries two things of deliberately different shapes: an **event**, which is
news and usually absent, and a **tracking health level**, restated every time whether it moved or
not.

`PresenceEvent` is `StillHere`, `ProbablyLeft`, `Departed`, and `CapabilityLost(cause)` — the four
things that can *happen*. `CapabilityLost` must stay a type of its own rather than a value the
controller interprets: **a degraded level keeps the snooze armed** in a lesser tracking mode with the
notification saying so (§8.1), while **`CapabilityLost` ends it** with `EndReason.LOST_CAPABILITY`
(§8.2, D7). A monitor that reported a revoked location permission as mere degradation would leave
the phone silent with nothing left to end the snooze — principle 1's failure — so a fatal cause is
never reported as a recoverable one.

**A `CapabilityLost` ending survives a process death or a reboot in the window before it is
consumed**, not only handed off in-process (`GeofencePresenceMonitor`). Reporting the
event alone is a `Flow` send with nothing behind it — if the process dies between that and
`SnoozeService`'s collector actually acting on it, the decision is lost, and a restore starts fresh
believing the snooze is still healthy, which is exactly the failure the grace deadline's own
persistence (below) exists to close for the other ending path. The cause is written to disk before
the event is sent, and a near-immediate platform alarm is armed as the wake-up — a persisted decision
with nothing scheduled to act on it would otherwise wait for whatever *next* restarts the process,
worst case the duration cap. A restore reads the record directly and ends immediately, independent of
whether the alarm ever fires.

**Health is a level and not an event, and that is a decision with a history.** It was originally
reported as a pair of events, one for degrading and one for recovering, and every ordering question
then became *did the announcement survive?* — through an escalation that outranked it, through a
Wi-Fi association that suppressed location before it could be said again, through a second fix that
overwrote it, through a staleness gate that dropped it. A level cannot be lost in transit, so none
of those questions exist. The controller compares what it is told against what it believes and acts
on the difference, which also makes "report it once, not once per bad fix" a property of the
comparison rather than a rule the engine has to remember.

**A degradation must be withdrawn once tracking recovers.** One the app announced and then never
took back is a false statement about its own state, and the kind that teaches the user to disbelieve
the line that matters when it is true (principle 2).

**The recorded cause tracks the failure happening now, not the one that started the run**
(revised 2026-08-30; it used to hold whichever cause crossed the threshold first). The original
rule froze it deliberately, reasoning that the two causes lowered tracking identically and read the
same to the user, so restating a changed one bought a rewritten notification for nothing. That
stopped being true the moment the card began rendering them as different sentences (§4.3): frozen,
a walk from a weak-signal spot into one with no fixes at all leaves the card saying `weak location
signal` for the rest of the run, which is the stale reason §8.1 exists to prevent. The flapping
that argument was guarding against is real and is accepted rather than denied — alternating
failures now restate an alternating cause — but it stays a *level* and never an event, so the card
is reposted silently and nothing alerts.

**Health is about location, and Wi-Fi is not evidence about location.** Rejoining the anchor's
network proves Wi-Fi works and says nothing whatever about whether location started working, so it
does not clear a degradation — which is what stops a snooze claiming `FULL` while nothing is
watching for a departure. Replacing a stale degraded line with a false healthy one is the same
failure in the more dangerous direction.

**The two halves of a fix go stale at different rates.** *Where the user was* expires as soon as
newer evidence lands (§6.6's staleness rule). *That location managed a reading good enough to
measure with* does not expire at all — the subsystem either did or it didn't. So a reading too old
to say where anyone is can still be the thing that says location is working again — which matters
because the next thing that happens may be rejoining the anchor's network, and that suppresses
location entirely (§6.7).

**A restart resumes the degradation it left, rather than starting healthy.** The monitor's own
levels live in the process, and the process is reclaimed between wakes — so a
rebuilt watch that began at "nothing is wrong" would send a first update saying exactly that, and
the card would drop from a degraded line to a plain one moments after being reposted, on no
evidence at all. Worse than a moment's optimism: the engine infers `NO_LOCATION_FIX` by counting
misses, so re-deriving the truth costs a whole fresh run of failures, not one probe. The snooze
record carries the cause across the restart and the monitor seeds it back — each cause into the
slot whose refutation actually fits it, since a services-off fact and an inference from counted
misses are answered by different evidence.

**The floor a restored degradation gets is the restart, not the arm**, and the difference is the
ordinary case rather than a corner of one: a snooze that arms healthy, banks a good reading ten
minutes in, and only then starts failing leaves a cached fix that post-dates the arm and pre-dates
the trouble. A restarted process cannot vouch for a reading it never saw arrive, so only one that
does arrive to it can retract the failures. Two boundaries therefore separate at a restart — what
counts as *fresh evidence* is still the arm moment, because raising it would discard the held
departure the restart was woken to deliver — which is why the rule below has to hold on both the
stale and the fresh path, and not only where a reading is old enough to be obviously suspect.

Two smaller consequences follow from the same "what does this process actually know" question. The
**run of failures continues across the restart** — only the process ended — so a resumed
degradation resumes with its threshold already crossed, or the reason would keep naming the cause
that failed *before* the restart while a wake that manages one probe can never re-cross it.

**Only the engine's own inferences are resumed; a platform-layer cause is not.** The record carries
the cause without its origin, and "location services are off" can come from either of the two
mechanisms whose different refutations §6.1 keeps apart — so a resumed one can claim neither, and
every way of resolving that ambiguity toward recovery overstates. Such an outage therefore loses
its *reason* across a process death and the engine re-derives what it can, which is the
understating direction and what the app did before. Resuming it safely needs the origin recorded
alongside the cause (`TODO.md`).

**Evidence of health must be newer than the failure it claims is over.** The same cached and batched
delivery that makes the rule above necessary can also hand over a reading captured *before* the
trouble started; accepting that would restore full tracking on evidence older than the problem, and
hide a degradation while departure tracking is still broken. That is the overstating direction, so the
boundary is explicit: capability evidence counts only if it post-dates the last unusable
observation.

One implementation: `GeofencePresenceMonitor` (§3 option B). Everything above this line is
monitor-agnostic — the state machine, the DND handling, the tile, and the §4.4 chooser are all shared,
and independent of it. (`ForegroundPresenceMonitor`, option A's foreground-service detector, was
never built — it was Phase 7, cancelled when `direct` was retired; §3.4.)

**The judgment lives above the interface, not inside a monitor.** A monitor's job is to deliver what
its sensors said — a geofence fired, Wi-Fi went, here is a fix — and nothing else. Which signals are
worth escalating for, how hard location should be running (§6.7), when to admit tracking has
degraded (§8.1), and when an unverifiable state has gone on long enough to end the snooze (§6.6) are
all decided once, in one place, from those signals. The load-bearing reason is testability: every
rule that lives in
a monitor can only be tested on a device, where the sequences that break it — a router rebooting, a
provider emitting junk for ten minutes, an alarm arriving after the reason for it went away — cannot
be replayed on demand.

### 6.2 The anchor

Captured once at arm time:

```kotlin
data class Anchor(
    val lat: Double?, val lon: Double?, val fixAccuracyM: Float?, val capturedAt: Instant,
    val ssid: String?,          // the SSID we were associated with, if any
    val bssid: String?,         // recorded for diagnostics only — see below
    val radiusM: Int = 100,     // default; per-place override later
)
```

**SSID, not BSSID, is the anchor.** In any building with a mesh or multiple APs, the BSSID changes
as you roam between access points while you have obviously not gone anywhere. Anchoring on BSSID
would produce constant false departures in exactly the large venues the app is most useful in.

**`bssid` stays, and it has a use: the meeting room** (maintainer, 2026-08-13). Codex asked in PR
#23 whether the field earned its place — carried "for diagnostics", but §4.6's log may not record a
full BSSID and the field dies with the anchor, so nothing could consume it. The answer is that
diagnostics was never the interesting use: **a room is smaller than an SSID**. In an office the
whole floor is one network, so SSID loss cannot tell you that you left the room you were sitting
in, and room-scale is exactly the case a "quiet until I leave here" snooze is for.

What the platform will and will not give us, because it bounds the design:

- **The connected AP is cheap.** `WifiInfo.getBSSID()` costs one read, needs no scan, and rides the
  `ACCESS_FINE_LOCATION` we already hold for the SSID (§6.4). Signal strength on that AP
  (`getRssi()`) is equally cheap.
- **"Still in range" is not directly askable.** That needs scan results. `startScan` is throttled
  to 4 calls per 2 minutes (§6.4) and costs real battery; cached `getScanResults` is free but its
  freshness depends on whatever else on the phone happened to scan, so an absent AP means "nobody
  has seen it recently", not "you left". Usable as corroboration, never as the trigger.
- **A BSSID change does not mean you moved.** Phones roam between APs while sitting still, and band
  steering moves a phone between the 2.4 and 5 GHz radios of *the same* AP, which present different
  BSSIDs. This is the original reason SSID is the anchor, and it does not stop being true. The
  maintainer's framing is the more general one (2026-08-13): *"we could switch networks without
  moving"* — a hop to a guest SSID, or off Wi-Fi and back, reaches the same place without roaming
  being involved at all.

**One BSSID, the connected one, captured at arm time.** `Anchor.bssid` is a single value, not a
list: nothing scans, so Snoozemo knows which AP it is associated with and nothing else about the
room. The check that follows is correspondingly narrow — compare the currently-connected BSSID
against the anchor's, and act only on a difference.

So the rule is D4's asymmetry again, one level down: **a BSSID change is a hint that triggers a
check, never a departure on its own** (confirmed by the maintainer, 2026-08-13: *"keeping it as a
check again event is good for now"*).

**But the check it triggers cannot be §6.6's** (Codex, PR #24), and an earlier draft of this
section said it could, which was wrong in a way worth keeping written down. §6.6 is a *location*
test: a fix outside the anchor's 100 m radius, plus hysteresis and confirmation. Walking out of a
meeting room and down the corridor is ten meters. **§6.6 as it stands cannot resolve a room** —
that much is true by construction, not by argument. Reusing it here was a plausible-sounding
shortcut that quietly made the feature impossible.

**Whether *some* location test could contribute is open, and an earlier draft closed it too
early** (Codex, PR #24). That draft reasoned from `MAX_ANCHOR_ACCURACY_M = 200f` to "location
cannot resolve a room, at all" — but that constant is the *rejection ceiling*, the worst fix the
capture will accept, not the accuracy a fix actually has. A qualifying fix can be far better than
200 m, so the ceiling proves nothing about the best case. What §6.6 actually rules out is its own
100 m radius and its balanced-power request; a tighter gate with a higher-accuracy request is a
different test that has not been evaluated.

It should be evaluated **before** the D4 question below, because if location can corroborate at
room scale then D4 survives untouched, which is a better outcome than an exception to it. Two
things decide it, and both are measurements rather than arguments: **how accurate an indoor fix
actually is** in the buildings this is for, and **what a higher-accuracy duty cycle costs** against
§9's budget — plausibly affordable here, since a room snooze is a meeting rather than eight hours,
but that is a guess until measured. The office walk `TODO.md` already asks for should record fix
accuracy alongside AP roaming, since one trace answers both.

Failing that, the room case needs **its own exit criterion resting on Wi-Fi alone**: the connected
BSSID differing from the anchor's, held for a dwell (the maintainer's "5 minutes or something"),
possibly corroborated by signal strength on the anchor AP falling away first (`getRssi()` is as
cheap as the BSSID read) or by the anchor AP's absence from cached scan results. It is **not
designed yet**, and this section deliberately does not pretend otherwise.

**That criterion contradicts D4, and reconciling them is the maintainer's call, not this
section's** (Codex, PR #24). D4 and §6.3 are unambiguous: Wi-Fi is a suppressor and an escalation
hint, and a snooze never ends on Wi-Fi loss alone — because routers reboot, bands drop in far
rooms, and phones hop to captive portals, any of which would end a snooze wrongly. A room-scale
verdict resting on Wi-Fi alone does exactly what D4 forbids. Whether that is *unavoidable* depends
on the measurement above: if a tighter location test can corroborate at room scale, D4 is satisfied
and none of this arises.

The argument for a scoped exception is the **failure direction**, which is not symmetric at the two
scales. A false "you left" rings a phone in a meeting that had a minute to run — an annoyance. A
false "you're still here" leaves someone silently unreachable, which is principle 1's failure. The
cheap signal errs toward the first, and the duration cap backstops both. D4's rationale is written
about the place-scale snooze, where a spurious end wastes the whole feature; it may or may not
survive being applied to a room the user opted into.

So v1.1 needs, in order: **measure indoor fix accuracy** and see whether a tighter location test
corroborates a room exit; and only if it does not, **D4 amended with a room-scoped exception**
(stated as a decision with its reasoning, per the way every other reversal in this document is
recorded) or the feature dropped. The amendment is not made here — autopilot does not get to
quietly widen a numbered decision, and "the room case needs it" is an argument for the maintainer
to weigh rather than a licence.

Scoped as **v1.1 or later**: v1 keeps capturing the field and does not act on it. `docs/PRIVACY.md`
describes it as captured-and-unacted-on until the feature lands, which is honest and becomes wrong
the moment it does — so the feature's PR updates the policy in the same change.

### 6.3 Signals and their asymmetry (D4)

| Signal | Meaning | Action |
|---|---|---|
| Associated with anchor SSID | Strong evidence **still here** | Suppress location updates entirely |
| Anchor SSID lost | Weak evidence of leaving | Escalate to `CHECKING`, do not end |
| Significant motion fired | Might be moving | Escalate to `CHECKING` |
| Fix outside radius + hysteresis | Evidence of leaving | Confirm, then end |
| Fix inside radius | Still here | De-escalate to `ARMED` |
| Fix that places nobody | Nothing either way | Stay where we are; report if it persists |
| Geofence exit while still associated | The two subsystems disagree | Escalate anyway; a fix settles it |

Two rows there are easy to get wrong in the same direction. A reading whose uncertainty swallows the
whole question — 400 m out with ±500 m of accuracy — is not weak evidence of presence, it is no
evidence at all, and folding it into "still here" would have the duty cycle back off precisely when
tracking has stopped working. And a geofence exit that arrives while the phone is still on the
anchor's network is worth one location request rather than a shrug: the cost of checking is a fix,
the cost of trusting Wi-Fi blindly is a departure the app never notices.

The asymmetry matters. Wi-Fi dropping is a terrible departure signal on its own — the router
reboots, the user toggles Wi-Fi off to save battery, the 5 GHz band drops in a far room, the phone
switches to a captive-portal network. Any of those would end the snooze wrongly. But Wi-Fi *staying
associated* is excellent evidence of presence, and it is free. So it earns its place as a
power-saving suppressor and an escalation hint, never as the thing that ends a snooze.

### 6.4 Wi-Fi API

`WifiManager.getConnectionInfo()` is deprecated since API 31. Use a network callback:

```kotlin
val request = NetworkRequest.Builder()
    .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
    .build()
// FLAG_INCLUDE_LOCATION_INFO is not optional here — see below.
cm.registerNetworkCallback(
    request,
    object : ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO) {
        override fun onCapabilitiesChanged(n: Network, caps: NetworkCapabilities) {
            val info = caps.transportInfo as? WifiInfo ?: return   // API 31+
            onSsid(info.ssid.trim('"'))
            onBssid(info.bssid)                                    // §6.2, captured only
        }
        override fun onLost(n: Network) = onWifiLost()
    },
)
```

**The flag is load-bearing, and an earlier version of this snippet omitted it** (Codex, PR #24).
A `NetworkCallback` built with the no-argument constructor requests no location-sensitive data, so
the `WifiInfo` reached through `transportInfo` comes back *redacted* — the SSID as
`WifiManager.UNKNOWN_SSID` and the BSSID as `02:00:00:00:00:00` — regardless of the permissions
held. The failure is quiet: real objects, plausible strings, an anchor that never matches anything.
Note this is not a room-feature problem that arrived with §6.2's BSSID; **it breaks the SSID
anchor, which is v1's mechanism**. The flag needs `ACCESS_FINE_LOCATION` and location services on
to actually deliver the fields, which is the same gate the next bullet describes.

**Confirmed against the platform reference**, quoting the two pages that decide it:

> **`ConnectivityManager.NetworkCallback.FLAG_INCLUDE_LOCATION_INFO`** (API 31) — "In Android 12
> and above, by default the sent objects do not contain any location information, **even if the app
> holds the necessary permissions** […] Without this flag any `NetworkCapabilities` provided via the
> callback does not include location sensitive information."

> **`WifiInfo`** — "In the connected state, access to location sensitive fields requires the same
> permissions as `WifiManager.getScanResults`. If such access is not allowed, `getSSID()` will
> return `WifiManager.UNKNOWN_SSID` and `getBSSID()` will return `"02:00:00:00:00:00"`."

The "even if the app holds the necessary permissions" clause is the whole trap: holding
`ACCESS_FINE_LOCATION` is not sufficient, so a permission audit finds nothing wrong.

**Still owed a device**, but for a narrower question than before: that the flag *plus* our
permissions and location-services state actually yields a real SSID on a handset.
The platform contract is settled; the end-to-end path is not. A test that accepts `UNKNOWN_SSID` as
a value would hide exactly this, so Phase 3's assertion rejects the placeholders rather than
tolerating them.

Two further constraints worth stating plainly:

- Reading SSID requires `ACCESS_FINE_LOCATION` **and** location services enabled, on all current
  versions. `NEARBY_WIFI_DEVICES` with `neverForLocation` does *not* remove that requirement for
  these APIs — it is for apps that manage Wi-Fi connections without deriving position. We are
  literally deriving position, so we declare `ACCESS_FINE_LOCATION` and do not declare
  `NEARBY_WIFI_DEVICES` at all. There is no permission saving available from the Wi-Fi route.
- `ACCESS_FINE_LOCATION` is a while-in-use permission. SSID reads from a true background state
  return a redacted `<unknown ssid>`. This is fine while our location-typed foreground service is
  running; it is the crux of the reboot problem in §8.3.

We do **not** scan for nearby networks (`startScan`/`getScanResults`). Scanning is throttled to 4
calls per 2 minutes for foreground apps since Android 9, costs meaningfully more battery, and the
connected-network signal plus location already covers the cases we care about.

### 6.5 Location API

Used for the build's location work off the geofence path — the §6.7 duty cycle, and the degraded
rung where a snooze cannot rely on a geofence (§6.10). Primary departure detection is the
Geofencing API (§6.1), which needs none of this.

```kotlin
LocationRequest.Builder(Priority.PRIORITY_BALANCED_POWER_ACCURACY, 90_000L)
    .setMinUpdateDistanceMeters(50f)
    .setMinUpdateIntervalMillis(30_000L)
    .setWaitForAccurateLocation(false)
    .build()
```

`BALANCED_POWER_ACCURACY` is roughly city-block accuracy from Wi-Fi and cell, without waking GPS —
correct for a 100 m decision boundary, and still correct after that boundary moved in from 150: a
vaguer fix is subtracted rather than believed (§6.6), so it departs *later* rather than wrongly. `HIGH_ACCURACY` would burn GPS to answer a question that does
not need GPS.

If Play Services is absent (unlikely on Pixel or Samsung, but the app should not hard-crash), fall
back to `LocationManager` with `PROVIDER_FUSED` on API 31+, or `NETWORK_PROVIDER` below that.

### 6.6 The departure test

Never compare raw distance to radius; a 500 m-accuracy cell fix "outside" a 100 m radius means
nothing. Gate on how wrong the separation could be — **both** endpoints are reported points, so both
accuracies count (see *Both endpoints are reported* below):

```kotlin
fun uncertainty(fix: Location, a: Anchor): Double =
    hypot(fix.accuracy, a.fixAccuracyM)                     // quadrature, not a sum

fun isOutside(fix: Location, a: Anchor): Boolean {
    val d = haversine(fix, a)
    return d - uncertainty(fix, a) > a.radiusM + HYSTERESIS_M   // HYSTERESIS_M = 50
}
```

Then require **confirmation**: two consecutive qualifying fixes at least 30 s apart, *or* one fix
where `d - uncertainty > radiusM + 500`. The first rule kills GPS-jump false positives; the second
means that when you are unambiguously a kilometer away, the phone comes back immediately rather than
making you wait out a debounce.

**The radius is 100 m, moved in from 150** (maintainer, 2026-09-06). It is not a jitter setting:
the hysteresis band, the uncertainty subtraction and the two-fix confirmation above are what absorb
a wandering fix, and none of them move with it. What it decides is how far you can walk *inside*
somewhere before this counts as leaving, so the floor is a large building rather than a room —
shrinking it much further ends a snooze while the user is still in the venue, which is principle 1's
failure direction rather than principle 2's. It was moved in because the departure was further out
than users expect, and because the on-screen readout (§4.2) made that distance visible for the first
time.

**What it costs is the confidently-inside zone, and that is a real trade rather than a free win.**
`STILL_HERE` needs `d + uncertainty <= radiusM`. **Two separate changes have narrowed it, and they
are worth keeping apart** (Codex, PR #223):

| | confidently inside, 10 m fix | ambiguous band |
|---|---|---|
| 150 m radius, fix accuracy only | up to 140 m | 70 m (`2 × 10 + 50`) |
| 100 m radius, fix accuracy only | up to 90 m | 70 m — same width, moved in |
| 100 m radius, combined uncertainty (20 m anchor) | up to ~77 m | ~95 m (`2 × 22.4 + 50`) |

The **radius** move (2026-09-06) slid the band inward without changing its width, because both edges
shifted by the same amount. Charging the **anchor's** accuracy is different in kind: the band is
`2 × uncertainty + HYSTERESIS_M`, so a larger uncertainty makes it genuinely *wider* as well as
moving its inner edge in — ~95 m against a 20 m anchor, and wider still against a vaguer one. So a
phone parked 120 m from where it armed produces inconclusive readings where it used to produce
confident ones, and a bigger span of distances now resolves neither way.

Three inconclusive readings in a row used to degrade tracking (§8.1), which landed on exactly the
large-venue case this app is aimed at: a different floor, the far end of a site. **Since 2026-10-05
only a *vague* inconclusive reading counts** (field log). An inconclusive reading is one of two
opposite things: a fix whose uncertainty is as wide as the fence could place nobody anywhere, and
location is failing; a fix precise enough to fit inside the fence that still could not decide is a
user standing in the band, and location is working fine. The log showed the second kind — three
readings about 70 m out on 34–82 m fixes — reported as `weak location signal`, degrading the snooze
and, with the foreground service it then released, ending all watching. So a precise
in-the-band reading now counts as health: it clears a standing degradation, keeps a running check
going so a user walking out is still confirmed, and after three in a row stands the check down to
resting rather than asking for a fix at the checking rate for as long as the user stays put. Resting
is not a verdict of presence: motion, the fence and the backstop start the next check, and the cap
still bounds the snooze. A precise reading taken while resting starts nothing, as an inconclusive one
never has. The bill for a wide band is still paid in *answers* — someone 120 m away gets no verdict
until they move further — and the way to a narrow band is still a sharp anchor, not a smaller
subtraction. `DefaultRadiusTest` asserts both halves so
the next person to move either number sees it as well as the benefit.

Anchor with no location fix at all (arming indoors with no signal): Wi-Fi-only mode. Losing the
anchor SSID escalates, but with no location to confirm with, resolve after a 5-minute grace period
in which Wi-Fi does not return — then end (D7, fail open).

**The same grace period covers a snooze that *becomes* unverifiable, not only one that armed that
way.** A snooze can arm with good coordinates and then lose both signals — walk out of a building,
the anchor's network goes, and every fix since has been too vague to place anyone. That state is
indistinguishable from the Wi-Fi-only one in the only respect that matters: nothing left can confirm
a departure. Without this, the ordinary route into the worst case would be silence until the
duration cap, hours later, for a user who left the building five minutes in. So the grace period
starts when location gives up rather than only when it never started, and it is called off the
moment either signal answers again.

**The bar is a threshold in reported coordinates; everything else is uncertainty and latency**
(2026-09-07).
A departure needs `distance - uncertainty > radius + HYSTERESIS_M`, where `distance` separates two
*reported* points — the stored anchor and the current fix — and `uncertainty` is how wrong that
separation could be. So 150 m is the threshold on the **uncertainty-adjusted margin**, not on the
separation itself.

**Both endpoints are reported, so both accuracies count** (maintainer, 2026-09-07). The fix's
accuracy was always subtracted; the anchor's never was, which treated the origin every distance is
measured from as exact while accepting it at up to `MAX_ANCHOR_ACCURACY_M`. A capture that vague can
put the origin further from the phone than the whole bar is worth, with nothing downstream able to
see it. They combine **in quadrature** — `√(anchorAccuracy² + fixAccuracy²)` — because two fixes
minutes-to-hours apart are close enough to independent for that to be the honest combination, where
adding them would be a higher-confidence bound arrived at by accident and paid for in walking
distance. Against a 20 m anchor a 10 m fix now needs more than 172 m of reported separation and a
40 m fix more than 195 m; against a sharp anchor the change is a few meters, and against a vague one
it is large — which is the point, since that is the case the old form was silently wrong about. The
way to a shorter bar is a sharper anchor, not a smaller subtraction.

`HYSTERESIS_M` stays at 50 through this change, deliberately: it is anti-flap rather than geometry,
and moving both at once would leave the handset traces unable to say which one moved the walk.

The mirror test for presence moves the same way — `distance + uncertainty <= radius` — so counting
the anchor narrows the confidently-inside zone too. That is the honest reading of a vague capture
rather than a regression; the app never knew where the origin was to the old precision.

**The same number is what the screen shows.** `DepartureObservation.uncertaintyM` is the value the
test thresholds, rendered as `212 m away ±34 m`, so the readout quotes the decision instead of
describing one term of it. One figure rather than two on purpose: the components are diagnostic —
the anchor's is fixed for the whole snooze while the fix's moves every reading — and the card is
the tightest copy surface in the app.

The ground someone actually covers before that is crossed is a separate quantity the app never
measures, and the two differ in **either** direction. The confirmation gap does not move the
crossing — the first qualifying fix has already cleared the threshold — but it delays the verdict,
and admits whatever ground is covered before the second fix confirms it; a margin past
`UNAMBIGUOUS_MARGIN_M` skips it entirely. The anchor may sit off where the phone really was — its
error is now charged against the bar, but its reported accuracy is a 68% confidence estimate rather
than a cap, so the true offset can be larger still — which moves the crossing either way, or not at
all. Measured against a 100 m anchor, one walk came to about 200 m; what the same threshold produces
on the next walk is not fixed by it.

**The contributors are not a closed list**, and writing them as one got three of them wrong in a
row. The ones known to matter: the departing fix's own accuracy; the ground covered during the
confirmation gap; **the anchor's own accuracy** — a reported 68% confidence radius, not a known
error, accepted up to `MAX_ANCHOR_ACCURACY_M`; it is now subtracted alongside the fix's, which
prices it into the bar but does not make it known, so a vague capture *may* still have put the
origin the whole walk is measured against further out than that radius, in an unknown direction, or
may have been exact; and the delay before the first confirming fix is even requested — a
geofence-escalated check can start after the phone is already past the bar (§6.10), and so can one
waiting on a Wi-Fi loss, since an SSID's coverage can reach further than the bar and `onLost` is
not instant.

**The radius is the venue-size lever**, and moving it moves the *threshold* one for one. Whether
that carries through to ground covered depends on the trace: on a check that starts before the
boundary and takes fixes often enough to catch the crossing, roughly yes; on one that starts late
enough that the first fix already clears both the old threshold and the new, the change is worth
nothing, and 30 s between fixes makes the outcome jump rather than slide either way.

What stops another 50 m coming off is not arithmetic but the floor the trim above already names —
a smaller "here" ends a snooze while the user is still inside a large venue, which is principle 1's
direction.

It is not the only *decision* in the total, and saying so would hide the others: `HYSTERESIS_M`,
the confirmation gap and the request cadence are all chosen numbers with their own reasons, and
each of them is tunable. Two of those three are now **one** number: on `play` the burst asks at
the confirmation gap rather than at a rate of its own, so shortening the gap shortens the wait
between fixes instead of leaving the shorter gap inert. **The burst backs off when its answers stop
being useful** (2026-10-05): three requests in a row that came back with nothing, or with a fix too
vague to place anyone (§8.1's `weak location signal`), counted as the engine counts them so a cached
repeat moves nothing, drop it from the confirmation gap to half the
grace window, until a fix that can say something, or that proves location recovered, restores the gap. A vague spot used to be asked
twice a minute for as long as the check ran, which the foreground service now held through a
degraded snooze would have paid for all day; half the grace window, not the whole of it, so that a
signal recovering at once can still answer before a running grace period ends the snooze — and
no backoff at all while a grace period runs, since its deadline is dated from a fix's capture and a
backoff from its delivery, so no fixed spacing is certain to fit inside it. What separates them from the rest of the list is what they answer to —
a product judgment, rather than how good a reading the platform happened to return. **The
measurement half is unmeasured**, which is why nothing here ranks the levers against each other:
that ordering is what the handset traces in `TODO.md` are for.

**The confirming burst asks for no better a fix than the resting probe does.** Both take whatever
the platform returns by default, so the accuracy term above is whatever the platform felt like
giving. Whether a check should spend a better fix — where someone is waiting on the answer and the
phone is already awake doing active location work — is open, and tracked in `TODO.md` rather than
settled here.

**A dead location grant calls grace off rather than running it** (landed 2026-08-30). The grace
period is a bet that Wi-Fi's silence means something, and under a missing location grant it does
not: reading an SSID needs `ACCESS_FINE_LOCATION` too, and a background read without it comes back
redacted, which the Wi-Fi watch reports as the anchor's network having gone away. So a snooze whose
permission was revoked — or which never had the background grant — would be told the network
vanished whether or not the phone moved, and would end five minutes after the *permission* changed.
That is the ending §8.2's degrade-to-timer decision exists to prevent, arriving by another door. The
monitor therefore tells the engine outright when it classifies a grant-shaped refusal, which clears
any running deadline, cancels the real alarm, and arms no further one until something proves the
grant is back. That proof is a geofence registration the platform accepts, and only that: it
requires `ACCESS_BACKGROUND_LOCATION` outright on API 29+, so it cannot succeed unless both grants
are genuinely held. The two proofs the engine could see for itself were tried and are both wrong —
a delivered fix can be cached from before the revocation, and a nameable SSID proves a *revoked*
grant is back while proving nothing about a missing background one, since the app reads the SSID
fine in the foreground under a while-in-use grant and redacted again the moment it is not. One
proof, refuting the same level the monitor already withdraws on it. The snooze runs on the duration cap in the meantime, which is mandatory, so
the fallback is bounded by construction. The mode says `Timer only` and names the missing grant;
without the cancellation it would say that while an alarm quietly ended the snooze anyway, which is
why the two land together.

**The deadline survives the process dying, which it does routinely with no foreground service**
(landed 2026-08-23). The real countdown is a platform `AlarmManager` alarm, which is durable on
its own; what is not is the engine's own memory of *why* — a service killed mid-grace and
restarted comes back with no record of the deadline unless something persisted it, and without
that a due alarm reads as a stale one and the snooze runs to the duration cap instead, silently
losing exactly the five minutes this section promises. The deadline is written to disk as a
wall-clock instant on every change and read back translated into whichever boot is asking,
resuming the original countdown rather than restarting a fresh one — the same failure the earlier
mitigation (re-arming a fresh five minutes on every restore) only bounded rather than closed.
Deliberately **without** the duration cap's defense against a backwards clock change (§7,
`ActiveSnooze.bootReference`): the cap is the backstop with nothing above it and needs that
defense; the grace deadline is a softer mechanism the cap already bounds regardless, so a clock
wound back during an outage can make grace run longer than five minutes, but never longer than
the cap itself.

**A grace alarm that restores the snooze must not end it before the Wi-Fi watch can say the user
came back** (landed 2026-08-24). When the grace alarm is what wakes a dead process, the restored
monitor rebuilds the Wi-Fi watch and replays the due deadline in the same breath — but the watch's
synchronous seed cannot name the network (`getNetworkCapabilities` redacts the SSID; only the async
callback sees it), so a user who returned to the anchor's Wi-Fi during the outage is not yet known
to be back at the instant the deadline resolves. Left alone, the replay ends a snooze the user
returned to. So the seed reports a third state beside present/absent — *Wi-Fi is up but unnamed* —
and a due deadline meeting it **defers once** for a short confirmation window (30 s, measured from
when the restored monitor actually handles the firing — not the alarm's fire time, which a slow
restore can leave tens of seconds stale) rather than ending, giving the async callback time to
confirm the return and call the deadline off. If the
callback instead names a different network, or none comes, the window's own firing ends the snooze:
fail-open is preserved (D7), delayed by the window, never lost. This closes a race that predated
the durable Wi-Fi watch — the phone rejoining its own network mid-outage silently ended the
snooze — surfaced when that watch made the redaction limit explicit. **"Once" is durable, not
per-process:** whether the deferral has been spent is persisted beside the deadline, because a
process death inside the window would otherwise let the restored seed grant a fresh deferral and
extend the deadline again on every reclamation — holding DND to the cap, the opposite failure. The
bound resets only when the deadline itself clears (a genuine recovery), so a later outage is a new
episode that earns its own single deferral.

**The notification says so while grace runs, not just once it ends** (landed 2026-08-23, Codex, PR
#31). `TrackingMode.WIFI_ONLY` means "Wi-Fi is what's tracking this" — but the grace period exists
precisely because Wi-Fi just stopped being able to say that, and reusing the same label for both
told a user mid-outage that something was watching when nothing was. `TrackingMode.WIFI_GRACE`
(`Wi-Fi lost — ending soon`) is the distinct claim for exactly that window: unverifiable, and ending
automatically unless Wi-Fi or location recovers first. It is not a new capability tier — nothing
watches it that does not also watch `WIFI_ONLY` — so `SnoozeController.honest()` treats the two as
standing or falling together rather than degrading the grace label to `DURATION_ONLY` for want of a
monitor that names it explicitly. The engine reports whether grace is running as a level
(`PresenceUpdate.graceActive`), restated on every update exactly like `degradation` and for the same
PR #33 reason: an announced-once event is a race waiting to lose to whichever ordering swallows it.
Restated levels never go backwards either (2026-09-04): the monitor's platform callbacks arrive on
more than one thread, so two transitions can be computed in one order and reach the controller in
the other, and a superseded update publishes its **event** on the newer levels rather than its own
— a departure decided a moment earlier is still a departure, while the grace and suppressor state
the controller already holds is never rewound to what an older signal saw.

**A run of readings that place nobody is reported, not absorbed.** One vague fix is ordinary —
walking past a lift shaft produces one. Several in a row means location has stopped answering, and
the user is owed that in the notification (§8.1) rather than left with a snooze that looks tracked
and is not. The count is what distinguishes the two; reporting the first would make the line noise,
and noise is how a user learns to ignore the line that matters.

### 6.7 Duty cycle

This is where the battery budget is won:

- **Associated with anchor SSID** → no location updates at all. Sleep on the network callback.
- **Not associated** → register `Sensor.TYPE_SIGNIFICANT_MOTION` via
  `SensorManager.requestTriggerSensor`. It is a hardware-backed one-shot trigger, requires **no
  permission**, and costs approximately nothing. While it has not fired, the phone has not moved, so
  poll location slowly, purely as a sanity check — at the resting cadence below. **The
  firing is not something to count on** — see the second note below.
- **Significant motion fired** → switch to the 90 s request above until the state resolves, then
  re-arm the trigger.

A phone sitting on a desk for four hours therefore does essentially no location work.

**The resting cadence is the §6.10 backstop's** (maintainer,
2026-08-30). This section was written for the foreground-service design, where the process stays
alive and an in-process 10-minute timer is exactly right. `play` runs no foreground service for a
duration-only snooze, or one whose service the platform refused (§3.4, reversed 2026-09-08 — a
watched snooze now holds one): the process is reclaimed
within about a minute of each wake, so an in-process timer would almost never fire, and the only
mechanism that would actually deliver a 10-minute cadence is a repeating alarm — roughly **6 wakes
an hour against the backstop's 2**, each one a service start and a location request, for a snooze
that can run eight hours. That is a real charge against §9's budget, and the resting state is
precisely where §9 is meant to be won.

So `play` schedules no resting poll of its own: the backstop's own wake carries the resting probe,
and the resting cadence is therefore ~30 minutes. **This holds whether or not the device has a
significant-motion sensor** — the maintainer's call, and the point worth stating, because the
tempting middle option is to schedule the alarm only where the sensor is missing. That was
declined: the sensor is nearly universal, so the alarm would exist for a rare device while
complicating the duty cycle for every device, and a resting snooze on such a device is still
bounded — the geofence and the Wi-Fi watch are both unaffected, since the poll is a *sanity check*
behind them, not the mechanism. What such a device loses is escalation latency while resting away
from the anchor's Wi-Fi: it waits for the backstop rather than for motion. The duration cap is
unchanged and remains the only hard bound (D7).

**On `play`, plan as though the trigger never fires in the background** (2026-09-06, PR #212).
Android 9 gives a background app no events from continuous *or* one-shot sensors and names a
foreground service as the remedy; `minSdk` 35 puts every supported device inside that restriction,
and `play` ran no foreground service (§3.4, reversed 2026-09-08 — a watched snooze now holds one,
so this restriction bites on the duration-only case and on a refusal). An earlier reading granted
`play` a live window of
roughly the minute after each wake, on the grounds that `requestTriggerSensor` stays registered
while the process is alive — but that argued from process lifetime rather than importance. A
geofence broadcast does reach foreground importance, only while its receiver runs; the trigger
fires later, when the user moves, and by then just the started service was left. **A handset could
not settle it either**: a device that delivered the event would be showing undocumented leniency,
not a guarantee, so a positive result licensed nothing.

**That conclusion now splits, and the split is the foreground service** (2026-09-08, Codex,
PR #230). The restriction's own documented remedy is a foreground service, and a *watched* `play`
snooze holds one — so while it does, the app is not a background app and the trigger is expected to
fire as this section intends. Escalation for those snoozes is motion latency, not the backstop's
~30 minutes. It also becomes device-verifiable, which it was not before: a positive result is now
the documented behavior rather than leniency, so a handset check means something. What keeps the
old conclusion is everything outside that: a `DURATION_ONLY` snooze asks for no service and has no
escalation to be late, and a snooze whose `startForeground` was **refused** is exactly the old
position — background, no sensor events, resting on the backstop — which is why the refusal is
said on the card (§4.6) rather than only in the log. §6.10's three wake-up sources are untouched — what is at stake here is escalation latency, never whether a departure is detected.

### 6.8 Foreground service

```xml
<uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE_LOCATION" />
<uses-permission android:name="android.permission.ACCESS_FINE_LOCATION" />
<uses-permission android:name="android.permission.ACCESS_COARSE_LOCATION" />
<uses-permission android:name="android.permission.POST_NOTIFICATIONS" />
<uses-permission android:name="android.permission.ACCESS_NOTIFICATION_POLICY" />
<uses-permission android:name="android.permission.RECEIVE_BOOT_COMPLETED" />
<!-- Landed 2026-08-31 (§4.3). Requested from the permissions screen's own
     row, never during onboarding; the feature hides itself if denied. -->
<uses-permission android:name="android.permission.READ_CALENDAR" />

<service android:name=".presence.SnoozeService"
         android:foregroundServiceType="location"
         android:exported="false" />
```

`startForeground(id, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)`. The `location`
type has **no Android 15 timeout** (unlike `dataSync`, which is capped at 6 hours) and is **not** on
the Android 15 list of types banned from `BOOT_COMPLETED` receivers. Both facts matter for a service
that may legitimately run for the 8-hour cap and needs to survive a restart.

### 6.9 Starting the service from the tile — a real constraint

`TileService.onClick` is **not** on the documented list of exemptions for starting a foreground
service from the background. In practice the tile's process is bound at foreground importance and a
direct `startForegroundService` usually works, but "usually" is not a design.

**Use an invisible trampoline activity.** Activities *are* a documented exemption, for both the FGS
background-start restriction and the while-in-use permission restriction:

```kotlin
// TileService.onClick
val pi = PendingIntent.getActivity(this, 0, Intent(this, TileTrampolineActivity::class.java),
    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
startActivityAndCollapse(pi)   // PendingIntent overload, API 34+; Intent overload deprecated in 34
```

`TileTrampolineActivity` starts `SnoozeService` in `onCreate` — before any UI — so arming never waits
on rendering. The FGS start and the subsequent location access are then both squarely inside
documented exemptions.

**Ending goes through it too.** An earlier version routed `End now` straight to the service on the
grounds that stopping work is unrestricted — which confused *stopping* a service, something the app
may always do, with **starting** one to ask it to stop, which is what an end tap does once the
system has killed the service mid-snooze. That start is subject to the same background restriction
as the arm's, and a refusal there is not a slow exit but no exit: the tap the user reaches for to
get their phone back is the one that must never fail (§7).

**Anything else this activity does is queued, not called.** `startService` does not run the service:
it is a binder round trip into `ActivityManagerService`, which comes back through a oneway
`IApplicationThread` callback that posts `onStartCommand` to this looper from a binder thread. So
work done synchronously after that line — including the binder call inside a permission request —
runs *before* the arm rather than after it. The converse does not follow: nothing orders the arm
ahead of a block this activity posts, so a later read of the snooze record is a best-effort one. The arm keeps
the thread; everything else takes what's left.

**On the instant-arm path, the trampoline is where the tile-first user is asked for notification
permission.** The tile can be added straight from the Quick Settings editor, so someone may arm many
times without ever opening the app. Given §4.2 — the tile is 1×1 and icon-only, so it carries no
status — that user would otherwise have an armed snooze with no visible state anywhere, and a failed
arm with no explanation. It is skipped on the lock screen, where a dialog can't be answered and
arming locked is a supported case, and the platform's own two-refusal cap stops it becoming a nag.

**On the chooser path (`Ask when to unsnooze` on) the ask moves to the main screen**, because the
tile no longer arms — it opens the chooser, which arms and then finishes, so the notifications banner
a launcher-opened app relies on is never dwelt on. `MainActivity.maybeAskChooserNotifications` makes
the same request there, once per tile-chooser launch and only when askable, deferred past the first
frame (§6.9). So which surface asks depends on the branch: the trampoline for an instant arm, the
main screen for a chooser arm.

It uses a **transparent** theme (`Theme.Material3.DayNight.Dialog` over a translucent window), not
`Theme.NoDisplay`, because it still hosts the notification-permission dialog — impossible from a
no-display activity. It hosts no end-condition sheet any more: with `Ask when to unsnooze` on, an arm
opens the main-screen chooser instead (§4.4), which it launches and then finishes. It issues no other
runtime permission request of its own: the `READ_CALENDAR` request belongs to the permissions screen
(§4.3), deliberately off the arm path. It finishes as soon as its decision is made — the chooser
launched, the permission dialog answered, or nothing owed.

This activity is on the critical path of the app's only interaction, so it carries a hard budget:
service started within one frame of `onCreate`, any content it hosts rendered without a visible flash
of a blank window, and correct behavior when launched over the lock screen (§4.2).

---

### 6.10 Geofencing quality, and the fallback ladder

The build's departure detection rests on the Play Services Geofencing API, so it is worth
being precise about what that API is and is not good at — this is the difference between the app
feeling reliable and feeling haunted.

#### Battery: genuinely cheap

Low, and for a structural reason rather than a tuning one:

> "On most devices, the geofence service uses only network location for geofence triggering. The
> service uses this approach because network location consumes much less power, it takes less time
> to get discrete locations, and most importantly it's available indoors."

No GPS wakeups. Registration is handed to a system process that is already computing network
location for other reasons, so an idle geofence is close to free — well under 1% for a 4-hour snooze,
and materially cheaper than a continuously-running foreground service. `setNotificationResponsiveness`
trades latency for power on top of that; at our 100 m radius the default is already fine and there is
little left to win. Battery is **not** the reason to worry about this API.

#### Reliability: the actual risk

The same design choice that makes it cheap makes it fragile, and the documentation is candid:

- **Wi-Fi off** — "your application might never get geofence alerts", depending on radius, device
  model, and Android version.
- **No data connection inside the fence** — network location needs one, so "alerts might not be
  generated."
- **Latency** — usually under 2 minutes, but 2–3 minutes under Background Location Limits, and up to
  ~6 minutes if the device has been stationary.
- **OEM battery management** — One UI's Sleeping Apps degrades this further (§10).

And the field reports are worse than the documentation: geofence transitions firing hours late, or
not at all, with Samsung on Android 12 singled out repeatedly. Assume some of this is still true.

The irony is exact: geofencing is least reliable when Wi-Fi is off, which is precisely when
Snoozemo most needs it, because our Wi-Fi suppressor (D4) has nothing to work with either.

#### Do not rely on the geofence alone

Treat the geofence as **one wake-up source among three**, not as the mechanism. All three are cheap,
and they fail independently:

1. **Geofence exit** — primary. Also a documented exemption for starting a foreground service from
   the background, so its callback can start a short-lived service to confirm.
2. **Wi-Fi loss** (`NetworkCallback.onLost`) — free, instant, and completely independent of Play
   Services. We already hold `ACCESS_BACKGROUND_LOCATION`, so this can trigger a
   one-shot `getCurrentLocation()` and run the §6.6 departure test directly, without waiting for the
   geofence to notice. This is the single highest-value addition, because it covers the common case
   (leaving a Wi-Fi place) with no reliance on the flaky path at all.
   **Built**, as D4's watch in the monitor: a `NetworkCallback` on the Wi-Fi transport
   feeds the association and its loss into the engine — association suppresses location work
   entirely (including the backstop's resting probe), loss escalates into the same §6.6
   confirmation as every other source, with the checking burst's one-shots as the fix request.
   The §6.6 **grace alarm** landed with it, because a Wi-Fi-only mode is dishonest without it:
   the engine sets the deadline but cannot wake a phone, so the monitor arms a real alarm —
   inexact (`setAndAllowWhileIdle`), like the cap and for the same reason: exactness costs the
   `SCHEDULE_EXACT_ALARM` permission, a distribution question, and the deferral concentrates
   while stationary. A watch that fails to register reports itself as a loss rather than
   holding a snooze on an unwatched claim — the fail-open direction. `WIFI_ONLY` is therefore
   a *watched* mode at last: an SSID-only anchor gets a real watch, and a fenced anchor that
   loses location degrades to Wi-Fi rather than to the bare timer.
   **The watch is in-process, and that needed a durable half** (landed 2026-08-24, from a field
   report). A `NetworkCallback` lives in a process; the build ran no foreground service (§3.4,
   reversed 2026-09-08 — this paragraph is a large part of what reversed it),
   and Android stops the snooze's ordinary service within about a minute of the app going to the
   background — so the watch closes with it. A fenced anchor loses nothing, because the fence is
   registered with the system and outlives the process. An anchor with **no usable fix has no
   fence**, so its snooze was left with nothing listening at all: the user walked out, the phone
   moved to mobile data, and nobody noticed until the 30-minute backstop happened to wake — or,
   deferred in Doze, until the duration cap. Nothing event-driven closes this. Android delivers no
   implicit Wi-Fi or connectivity broadcast to a manifest receiver, and the `PendingIntent` form of
   `registerNetworkCallback` corresponds to `onAvailable` only, so there is no durable "this network
   went away" to subscribe to. The stand-in is therefore a repeating alarm (15 minutes,
   `setAndAllowWhileIdle`, which tends to fire sooner than the `WorkManager` period Doze defers to
   a maintenance window) that restores the service and rebuilds the watch to re-read the
   association — armed only where there is no fence, canceled when the snooze ends, and
   self-retiring, since only a running monitor arms the next one. For these snoozes §6.6's promise
   becomes *typically noticed within about 15 minutes, ended 5 minutes later*, where a live watch
   ends them 5 minutes after the loss itself. **Typically, not guaranteed**: a while-idle alarm's
   cadence is best-effort like the backstop's — deep Doze, a restricted standby bucket, or OEM
   battery management can push a firing well past the period — so the duration cap stays the only
   hard bound, and this shortens the common-case latency rather than bounding the worst case.
3. **A periodic backstop** — a coarse `WorkManager` check on the order of 15–30 minutes while armed,
   purely to catch a geofence that never fired. Cheap, and it keeps typical staleness to its
   cadence — best-effort, not a hard bound (see below); the duration cap remains the only
   absolute one.

Confirmation still runs through the one §6.6 test, so no source can end a snooze on its own evidence.
This layering is why departure latency should stay low in
the common case, despite the geofence's own numbers.

**A false alarm must not spend the fence** (field log, 2026-10-05; maintainer, 2026-10-13). The
fence fires on an inside-to-outside crossing. When an exit fires and the §6.6 test rejects it, Play
Services already believes the phone is outside, so the real departure that follows crosses nothing
and fires nothing — a snooze outlived a 300 m walk this way. So a rejected exit registers the fence
again with an **initial exit trigger**, which fires at once if the platform still believes the phone
is outside, and a fresh check answers that. A restore, and a repair of a failed registration, ask
for the same trigger, since the platform may believe in an exit nothing heard; the arm itself and a
retake do not, because a capture moments ago just placed the phone inside. The service says which
start that is, rather than the monitor guessing from the anchor's age: a restore minutes after the
arm may follow a brisk walk out of the fence, and anything it does not mark as just captured gets
the trigger. **Bounded at three false
alarms per snooze**, persisted across process death: each re-fire costs a checking burst, and a
platform stuck believing the phone is outside while fixes keep placing it inside would otherwise
spend one per round. Past that the fence is left as it is, the debug log says so, and the motion
trigger and the backstop are what catch the departure.

**The backstop (3) is built**, and its design is deliberately thin: a `WorkManager` periodic wake
(30 minutes — the coarse end of the range, matching §9's budget) that repairs nothing itself.
The period is a cadence, not a guarantee: `WorkManager` defers in Doze and under battery saver,
so the staleness bound is best-effort rather than hard. The deferral concentrates where it costs
least — Doze requires a stationary device, so the wake runs late precisely while the user is
still there, and the motion of actually leaving is what ends Doze and flushes the deferred work.
Battery saver and OEM throttling can stretch it further; the duration cap remains the only
absolute bound (D7).
Each wake restores the service. A cold restore — the process died — runs every repair a wake
performs: re-arm the cap, re-assert the rule, reconcile policy access, re-register the fence,
collect any held exit. A warm one re-checks the cap against the clock, re-registers a fence whose
registration failed, re-posts the ongoing card from the running record, and re-enqueues the
backstop itself; it deliberately does not touch the zen rule, which a running service already
owns. The re-post is what bounds two things the card otherwise had no wake for (2026-09-04): a
`notify` the platform refused, which on a duration-only snooze nothing else would retry before
the cap, and the ringer-shortfall clause (§5.9), which is read at the post and which nothing
listens for — so a phone turned back up above its ceiling now reads correctly within a wake,
warm or cold. It is a plain rebuild at about four binder calls, and the card is ongoing,
alert-once and stably timed, so nothing in the shade moves — and it is posted silently outright,
because after a refused post it is the platform's *first* sight of the card, which alert-once
does not cover, on a channel that bypasses Snoozemo's own DND. The same holds for every post
of the card but the arm's own: a restore's transition, a clock or tracking change, a late
notification grant — each can be the first post after a refusal or a reboot, and none of them
is the moment the user tapped. Either way the wake asks
the presence monitor for **one resting fix**, so a departure the geofence never reported gets
tested by §6.6 rather than waited out until the cap. The probe re-checks the location grants on
the way, which is what makes a mid-snooze permission revocation detectable at the backstop's
cadence: revocation kills the process, so no in-process watcher can exist, and a scheduled wake
is the only detector Android leaves. **When the restore is refused, the wake runs the test itself** (2026-10-05, field log). A
`WorkManager` worker is a background caller, and Android refuses it a service start: the log showed
every backstop restore refused, and every retry alarm's too, three wakes running while the user
walked well clear of the anchor. So a refused wake takes the fixes in the worker — the snooze
already holds background location — and runs §6.6 on them: one fix past the unambiguous margin, or
two qualifying fixes a confirmation gap apart, at most three per wake. A confirmed departure ends the
snooze through the same no-service release the cap's fallback uses; anything less ends nothing, arms
the retry alarm as before, and leaves the question to the next wake. The retry comes *after* the
probe, because the probe can outlast its delay and a service it started mid-probe would be running
under the worker's release. D4's suppressor holds here too:
an SSID anchor's association is watched for the whole probe, and only a positive report suppresses
it — association at any fix stops the probe as present, and a change in association restarts the
two-fix window, so no confirmation spans one. Background location limits may throttle these fixes; `TODO.md` carries what to try if
the field says they do. **What the probe learns about location itself goes on the card**, since
the service that would say it is the thing that could not start: a request that reports the grant
gone or location off records that cause as the snooze's degradation (duration-only, as the
controller maps it) and reposts the card — **posting it if it is missing**, since a reboot clears
the card and a refused restore never puts it back, and a lowered mode nobody can see is the silent
failure principle 2 rules out. That post cannot revive a snooze that is ending, because every ending
stops the record reading as live before it takes the card down. It only ever lowers the card: a later probe's fix proves location answers,
not that the fence or Wi-Fi watch was rebuilt, so lifting it again is left to a restore whose watch
actually comes back. Any other wake whose start was refused and whose probe could run the test says
the card is **`Checking less often`** in place of its mode line (maintainer, 2026-10-05): no fence or
Wi-Fi watch is up, so a departure is caught only at the backstop's pace — still caught, so not
`Timer only`, and not a location fault either, since one throttled wake is not evidence location is
broken. It never replaces a stated cause, and the next restore drops it, since a running service is
the thing it says is missing. The backstop is never load-bearing — the cap alarm is the
floor and is armed independently — and it retires itself on a wake that finds no snooze, so a
cancel lost to process death costs one empty wake, not a standing drain.

**Recovering from a location-services outage is prompt where it can be, and the backstop's
otherwise.** When location is switched off mid-snooze the fence stops being monitorable and
fixes stop arriving (§8.4); the app says so and degrades, and the repair — re-register the
fence, take one fix — is exactly what a backstop wake already performs. What was missing was
anything listening for the outage *ending*, so a user who turned location back on waited up
to the backstop's cadence to be properly watched again. Snoozemo now watches the
location-mode broadcast while, and only while, it is holding such a degradation — sampling the
setting once as it starts, since the broadcast is not sticky and an outage reported late leaves
a change that has already happened — and pokes
that same repair the moment the setting comes back on — the fence unconditionally, since the
outage whose existence argued against re-registering into it has provably ended, and a
`GEOFENCE_NOT_AVAILABLE` broadcast otherwise leaves a fence unregistered with only the
services level to show for it. It decides nothing new: a re-registration that succeeds is what
clears the registration level, and only a delivered fix clears services-off, so the watch can
never promote a snooze on its own say-so.

**It does not force a fix past D4's suppressor, deliberately.** On the anchor's Wi-Fi the duty
is `NONE`, so no fix is taken and the services level stands until real evidence arrives — the
snooze reports degraded tracking while it is in fact watched, which is over-reporting in the
safe direction, and the backstop's own restore clears it. The alternative — one fix taken
purely to clear the label — is not a battery quibble but a correctness one: §6.6's test runs on
every fix whatever the association says, and its unambiguous shortcut ends a snooze on a
*single* reading beyond radius + 500 m. On a network covering more ground than the anchor's
radius that fix could end the snooze outright, with nothing having suggested a departure. D4
exists to refuse exactly that trade, and a housekeeping probe is the weakest possible reason to
make an exception to it. The broadcast
is implicit and so undeliverable to a dead process, which sets the honest limit:
this covers the window where the app is actually running — an arm with location off, or a
user reaching for the setting on the strength of the notification — and the backstop
covers the rest. It costs nothing while a snooze is healthy, because a healthy snooze registers no watch at
all.

#### To-do: explicit fallback end conditions

If, after measuring on hardware (see `TODO.md`, hardware verification item 2), geofencing is still unacceptable on Samsung, expose the two signals that
do not depend on it as end conditions the user can pick outright:

| Row | Mechanism | Honest assessment |
|---|---|---|
| **until Wi-Fi goes** | `NetworkCallback.onLost` on the anchor SSID | Instant, free, no Play Services, no location fix. But it inverts D4 — it *is* the failure mode we designed around, and it will end snoozes when the router reboots or you toggle Wi-Fi. Only defensible as an explicit user choice, where the user knows Wi-Fi is the real boundary for that place |
| **until I move** | `TYPE_SIGNIFICANT_MOTION`, no permission | Instant, free, works with no Wi-Fi and no data. But "moved" is not "left" — standing up ends it. Genuinely useful for "quiet while I'm sitting here", which is a real and different intent |

**Preference, in order.** First, fix it invisibly: the three-source layering above should absorb most
geofence flakiness without the user ever choosing a mechanism. Second, if a place is reliably bad,
have the app pick the fallback itself and *say so* in the chooser — `until Wi-Fi goes` shown in place of
`until I leave`, because the geofence has proven unreliable here — which keeps the user's mental model
about places rather than sensors. Only third, and only if both fail, expose them as standing options.

The reluctance is not aesthetic. Asking "until Wi-Fi goes, or until you move?" pushes an
implementation detail the user cannot evaluate onto the user, and the answer they want is always
"until I leave." But you are right that it may be needed, and the state machine already treats every
exit as a cap-lowering condition (§7), so adding these rows is UI work rather than architecture work.
Nothing here has to be decided now.

## 7. Exits

Every exit converges on one `endSnooze(reason)` path that sets the rule state `STATE_FALSE`,
stops the service, unregisters callbacks, cancels the cap alarm, and posts the ended-notification.
Idempotent; safe to call twice.

| Exit | Trigger | Notes |
|---|---|---|
| **Departure** | §6.6 confirmation | The intended path |
| **Duration cap** | Default 8 h, configurable 30 min – 24 h | Backstop for every sensor failure |
| **Manual** | Tile tap, notification action, or in-app | Always available, always instant — bar a quick second tile tap (below) |
| **Movement** | `TYPE_SIGNIFICANT_MOTION`, opt-in per snooze | §4.4's `When I move`; on trial, off by default |

**A quick second tap on the tile is read as part of the first** (maintainer, 2026-10-13). The tile
flips meaning under the finger — one tap arms, the next ends — and paints the flip before the
service has answered, so a fast double tap meant as one would arm a snooze and end it at once. That
is one candidate for the snoozes a device capture (2026-09-09) showed ending `MANUAL` seconds after
they armed (`TODO.md`). So a tile tap within half a second of the last one the tile acted on is
ignored, and the debug log records that it was. **Half a second, not longer:** two taps meant as
one land about 300 ms apart, so 500 ms covers them, and every millisecond past that only ignores
taps the user meant. The window runs from the last tap that *acted*, so tapping repeatedly cannot
hold the tile inert, and an ignored tap leaves the tile showing what the first one asked for — the
phone is never quiet without the tile saying so.

**It is the tile's exception alone.** `End now` on the notification and in the app mean only
"end", so a tap on either is deliberate, and both stay instant. Making every control inert while a
change is in flight was the broader fix on the table, and it was set aside for exactly that reason:
it would have delayed the exit the user reaches for when the phone has to ring again, which this
section ranks above a stray end. The window is in memory, so a tap pays no read for it, and a
process that died in between forgets it — which accepts the next tap, the side that acts.

**Movement is opt-in, and it adds to the event exits but replaces a chosen time.** Arming
movement never turns departure off or on — a leave+motion snooze ends on either — but it *is*
mutually exclusive with a chosen time: tapping `Until I move` drops any chosen time and restores
the cap to the failsafe (§4.4), so the snooze ends on movement over the 8h backstop, never at an
old chosen time hidden behind it. A snooze that has not asked for movement behaves exactly as this
table read before.

**"All four" is therefore a claim about a snooze whose departure exit is still enabled**, not
about every motion snooze. A chosen time takes departure off (below); `Until I move` over such a
timer-only snooze replaces the timer — dropping the chosen time and restoring the failsafe cap — so
it then ends on movement over the failsafe, not at the old timer and not on leaving. Whichever of
the exits a snooze actually has, the first to fire wins.

A time chosen in the §4.4 chooser adds no exit — it *moves the cap* and **takes the others away**.
Picking 14:00 sets `capExpiresAt` to 14:00, clears the movement exit, and takes departure tracking
off, so 14:00 is when the snooze ends and leaving at 13:40 does not (maintainer, 2026-09-11). There
is then one exit rather than four, which is what "timer only" means. `Until I leave` puts departure
back; `Until I move` re-arms movement.

The move is in whichever direction the chosen time lies: a time later than the current cap pushes it
out, which is what makes `+` a stepper rather than a one-way door. The 8-hour default remains an
absolute backstop above any chosen value, and neither a chosen time nor `+30 min` may push past it —
so the longest a snooze can run is still the one it armed with, whatever the chooser is used to do in
between. **That is what keeps the narrowing safe**: taking exits away can only ever make a snooze
outlast a departure it would have ended on, never outlast its cap, and the cap is the layer §7
exists to guarantee.

The cap uses `AlarmManager.setAndAllowWhileIdle` — **inexact on purpose**. Exact alarms need
`SCHEDULE_EXACT_ALARM`, which is no longer auto-granted on Android 14+ and carries its own Play
policy scrutiny, and a cap that fires at 8h04m instead of 8h00m is indistinguishable to the user.

**The alarm is the cap; there is nothing behind it.** An earlier draft here described a coroutine
timer inside the service handling the normal case with the alarm as belt-and-braces. That timer was
never built and should not be: it dies with the process, so it would only ever cover cases the
alarm already covers, while making the alarm look optional. The consequence is a rule the code has
to hold: **a snooze whose cap alarm could not be scheduled does not arm**, and a reboot that cannot
reschedule it ends the snooze instead of restoring it (§8.3). A snooze with no time bound is the
one state this app must never reach.

**The cap check reconciles; it does not depend on who woke it.** The one alarm is poked from three
directions — the fired cap alarm itself, a duplicate delivery of one, and the periodic backstop that
pokes while the real alarm is still scheduled — and a redundant poke must never be mistaken for a
lost cap. So the check re-arms the wake whenever the record's cap is not covered by a live one, and
ends the snooze (fail open, above) only when that cap cannot be scheduled at all — never merely
because a re-arm was refused while a scheduled wake still stands. A check that instead keyed on
*which* caller woke it could not tell a duplicate alarm delivery from a genuine one, and a transient
scheduling refusal on the redundant re-arm then ended snoozes whose cap was never lost — the failure
this reconcile-don't-ask design removes (Codex, PR #278).

**The cap is measured against the clock the user cannot move.** Both of its enforcers originally
rode wall time — an `RTC_WAKEUP` alarm at the record's expiry, and an expiry test reading
`Clock.systemUTC()` — so winding the date back in Settings moved both out together and kept Do Not
Disturb on past the 24 h backstop, indefinitely. That is principle 1's failure, two taps away. The
asymmetry matters, and it is about which direction is *dangerous* rather than what either one does:
a backwards change extends a snooze, which is the failure above; a forward change can only shorten
one, so it needs no defense. Only backwards is worth defending against.

Neither clock alone can fix it. `SystemClock.elapsedRealtime` counts from boot across sleep and
nothing can move it, but it resets on every boot, so nothing written in it survives one — and the
record must survive reboots (§8.3). Wall time is the only frame that does survive, and it is the
frame the user can move. So the record stores its deadline in wall time **and** the offset between
the two clocks (`wall − uptime`) that was in force when it was written, and every cap decision takes
the **smaller** of what the two clocks then say is left. That single rule is exact whenever either
clock is trustworthy — uptime is exact when the clock has moved, wall time is exact across a reboot,
and across a reboot the uptime answer can only ever *overestimate* what is left, so it never wins
the comparison wrongly — and where neither is trustworthy it errs toward ending the snooze (D7).

**Every reboot restates the offset**, and the minimum rule depends on it. A reboot resets uptime, so
the stored offset describes a boot that no longer exists and the deadline has only wall time left to
be read against — which holds until the wall clock moves, and then nothing catches it: reboot first,
wind back second, and *both* answers are too high, so their minimum is too high as well. The boot
receiver therefore writes the new boot's offset back to the record before it re-arms anything. The
deadline itself is untouched, since wall time is the trustworthy frame at that moment and
recomputing it would make an already-overdue cap look fresh.

**A restate that cannot be written ends the snooze**, the same answer as a cap that cannot be
scheduled. A stale offset is not a harmless degradation to wall-clock-only — it is still *believed*
by every later reader, so a backwards change afterwards leaves both answers too high and any re-arm
off that record schedules the cap past its own deadline rather than at it. Nothing after the fact can
restore a trustworthy frame; the write is the only way to keep one. So the snooze ends rather than
running on a bound nothing can rely on (D7).

What that cannot cover is a clock moved *while the phone was off*, or a phone rebooted and left
locked so the receiver never runs (`TODO.md` tracks the latter with the direct-boot work it shares a
cause with). Wall time is then already wrong when it arrives and there is no second frame left to
check it against; the 24 h ceiling is the only remaining backstop, and a smaller shift is not
detectable at all.

**A clock change is itself a wake-up, and it may only end a snooze — never extend one.** Counting in
elapsed realtime is what stops a backwards change pushing the alarm out, and the price is the other
direction: a clock moved *forward* past the deadline does not move the alarm either, so the snooze
would run to its original real duration while the ongoing notification — which ticks against wall
time — sat at zero. A countdown that finished over a phone that is still silent is principle 2's
failure, so `TIME_SET` re-checks the cap and ends the snooze if it is due. It fires only when
something actually sets the clock, so it adds nothing to §9's battery budget on an undisturbed
phone.

It also **writes the record back**, and that is the half that is easy to miss. A backwards change
leaves uptime as the only frame that knows how long is really left — and that knowledge lives in
memory, as the gap between the stored offset and the current uptime, which the next boot destroys.
The boot would then find an untouched, now-inflated wall deadline, adopt it, and hold Do Not Disturb
open by exactly the size of the shift. So the remaining time is folded back into wall time while wall
time can still be read. A forward change is a no-op here by construction, since wall time is already
the smaller of the two.

**The 8-hour backstop moves with the deadline**, which is why the record carries it rather than
measuring it from the moment the snooze started. The start time is the snooze's identity — every
queued retry names it — so it stays where it is when the deadline is restated, and a backstop
derived from it would be left in the frame the user just left, holding the whole shift as slack for
`+30 min` to spend. Wound back three hours, an eight-hour snooze could then be extended to eleven,
which is the backstop failing at exactly the button §4.3 bounds.

**The change is performed through the running service wherever one will start**, and only performed
by the broadcast receiver itself when the service refuses. The record and the controller are two
copies of the same snooze: writing only the first repairs the record and leaves the running snooze
carrying the pre-change deadline, which the next thing to write from memory — `+30 min` — puts
straight back on disk. A repair the button beside it undoes is not a repair. What a clock change
*means* is therefore decided in one place and performed in two, so the no-service path, which no
device reaches on purpose, cannot drift from the one that matters.

**A record with no stored offset does not survive a clock change.** Such a record is read against
wall time alone, and wall time is exactly what has just moved — by an amount and in a direction
nothing can recover, since there is no second clock left to compare against. Restating it would only
stamp the moved reading as though it had been measured, handing every later reader a deadline that
*looks* framed and is not; the 24 h ceiling catches a shift big enough to make the deadline
implausible, and a three-hour one sails past it. So the snooze ends instead (D7), which is the same
answer the boot receiver gives when it cannot restate its offset. Only records written before the
offset existed can reach this, and only at the moment the clock is set.

It deliberately does **not** re-arm from the record as found. Recomputing the delay is only
trustworthy while the record's offset describes the current boot, and the two cases above are
exactly when it does not — so against a stale offset a backwards change would produce a *longer*
delay than the one already armed, and re-arming would replace a correct alarm with an overlong one,
reintroducing the overrun. Leaving the existing alarm alone cannot do that: it was armed in elapsed
realtime and nothing since has moved it.

**Amended 2026-08-21: the cap is re-armed immediately after a successful restate — that is the one
moment the rule above does not apply, and it closes the precision this section previously gave up.**
A forward jump that did not clear the deadline used to leave the countdown reading short of what
the alarm would honor: the record and notification showed the shortened wall answer while the alarm
still counted the original elapsed delay, so the countdown hit zero over a phone that stayed silent
until the alarm fired. Once the restated record has reached disk its frame is provably fresh — the
write is this instant's — so a delay recomputed from it is the true remaining, and re-arming pulls
the alarm in to the moment the countdown now names. The stale-offset trap cannot reach this: an
armed alarm implies an offset restated for this boot (every armer writes the frame it uses, and a
boot that cannot restate ends the snooze), and where the offset really is stale no alarm survived
the reboot at all, so even an overlong re-arm adds a bound where none existed. A restate that fails
to write still ends the snooze, and so does a re-arm the platform refuses, for the same reason: the
record would then promise a deadline the scheduled alarm will not honor, and after a forward jump
the countdown would sit at zero over a silent phone for the size of the shift. A cap that cannot be
scheduled where it is promised ends the snooze, and the ended notification is the account the user
gets of it.

A process-wide anchored clock — wall time sampled once at process start and advanced by uptime —
reads as the obvious fix and is a trap worth recording, because it was tried. The record outlives
the process, so a deadline stamped in one process's anchored frame is read by the next process
against a different anchor, and the mismatch is a cap that overruns by however far the clock moved.
Anchoring hides the clock change instead of measuring it.

Records written before the offset existed carry none, and fall back to wall time alone — the
behavior they were already relying on. For those, a deadline further off than the 24 h ceiling is
treated as already fired: no snooze can legitimately have more than the maximum cap left, so a
record claiming more is a clock that moved while nothing was alive to notice, and how much real time
actually passed is unknowable.

**A release the platform refuses keeps the snooze — unless there is nothing left to release.** The
record is what retries: it holds the cap alarm, the notification, and the tile's `Snoozing`, so the
next cap check or tap tries again, and clearing it would leave the rule on with nothing that knows
to retry. But that reasoning only holds while a rule still exists to drive. Where the failure says
otherwise — policy access revoked (the platform deletes the app's rules), the rule missing, the
rule switched off — every retry would fail identically forever, and keeping the record strands the
app claiming `Snoozing` over a phone that is already ringing. So those complete the end. Only a
platform refusal of a rule that still exists is worth retrying.

Not implemented: the screen-unlock check-in from the original options. It is a worse version of the
location check — same information, more false positives, more code.

### 7.1 The escalation ladder is one decision, not five copies

> **Status: built.** `ReleaseEscalation` in `:core`, with the service and the no-service
> receiver path as its two performers.

When a release is refused, the app escalates: store the obligation, schedule an alarm, retry in
process, tell the user, give up. That sequence used to be written out **separately in five entry
points** — the service's recordless and recorded escalations, the cap alarm's receiver, the boot
receiver, and the trampoline's no-service fallback — because each is reached when a different
mechanism has failed and none can assume the others are available.

That duplication is the design problem. Every copy has to independently remember the same
non-obvious rules, and over one review pass of this code, nine separate findings were instances of
one of them being forgotten: persisting *before* yielding rather than at the give-up, checking
whether a write or a post actually took rather than that it was attempted, retiring the previous
successor before arming a new one, clearing the obligation when the rule is confirmed off. Four of
those were introduced by the fix to the previous one. A ladder whose whole purpose is "never leave
the phone silently quiet" cannot be a shape where each site is trusted to remember.

**So the ladder becomes a pure decision in `:core`** — the current state of what has actually
succeeded in, the next step out — with each call site reduced to *advance, perform, report the
result*. Three properties make it worth the move:

- **The ordering is stated once.** The obligation is durable and everything after it is not: an
  alarm can be canceled by an unrelated cleanup, and an in-process retry dies with an ordinary
  started service. So it is written first, always, and the ordering is a property of the decision
  rather than a comment repeated five times.
- **The inputs are "did this take", never "did we try".** A refused `commit`, an alarm the platform
  declined and a `notify` that threw are all *not done*, and each one has to move the ladder on
  rather than be assumed.
- **Running out is a named state.** `Exhausted` is reachable and explicit, so no path can fall off
  the end while still telling the user something is trying — which is the specific dishonesty
  §4.5's copy rules exist to prevent.

The testing argument is the strongest one. **None of these branches is reachable without a platform
that refuses a zen write**, so no device test and no emulator can exercise them; as prose spread
over five files they were argued rather than executed, and review was the only thing checking them.
As a pure function over a state, the whole ladder is reachable from a JVM test, which is exactly the
reasoning §11 already applies to `SnoozeController`.

**Two performers, not five.** The service walks the ladder with a delayed callback as its
in-process rung; the receiver path walks the same ladder with *starting the service* as that rung,
one attempt rather than ten, because a broadcast receiver has neither the budget nor the lifetime
for more. Everything else — which alarm, when the user is told, when to stop — is the decision's,
not theirs.

**One input changes what a caller does rather than when**: whether a record still describes the
snooze. With one, the ladder asks for the identified "end it, whatever the clock says" alarm; with
none, the plain wake-up that can drive off a rule nothing on disk describes. Asking for the wrong
one is silent — a plain cap check on an early refused end restores the snooze, finds it unexpired,
declines to act, and has spent the retry.

---

## 8. Edge cases and failure modes

Every one of these resolves toward **ending the snooze** (D7). A phone that rings when it should have
been quiet is a small annoyance. A phone that stays silent through something important is the
failure that gets the app deleted.

### 8.1 Service killed by the system

Return `START_STICKY`. On recreate with a persisted active snooze: re-assert the zen rule state, and
attempt to resume presence monitoring. If location comes back denied — a while-in-use grant with
no background grant behind it — degrade to duration-only and say which grant is missing:
`Timer only — background location off`.

**Both anchor shapes get that, and reaching the Wi-Fi-only one takes a different instrument**
(2026-08-31). An anchor with a fix registers a geofence, so a revoked grant announces itself when
`addGeofences` is refused and a restored one when a registration succeeds. A Wi-Fi-only anchor
never calls either, so nothing told it — and the consequence was worse than silence, because D7
has a redacted SSID read as *not associated*: the same revoked grant that merely degraded a
fix-having snooze made a Wi-Fi-only one report a departure the user never made and end on the
five-minute grace. The monitor therefore asks the permission directly for that shape: when Wi-Fi reports a loss,
before that loss is spent; at restore; and again on each 15-minute Wi-Fi recheck, which is also
what refutes it — a latch nothing could
lift would silence a user who really did leave, the one direction principle 1 refuses. A live
permission read proves only that the two grants are held, so it clears a grant cause and never a
location-services outage; that stays for the fix that refutes it.

**Asking when the loss is reported is what covers a live snooze.** The recheck owns the periodic
case and the restore the cold one, but a user who revokes location while a snooze is running is
served by neither: the callback arrives redacted within moments, and a grace deadline armed on it
ends the snooze about ten minutes before the next recheck. The question is therefore asked on the
transition itself, and only in the latch direction — a loss is not the moment to declare a
restoration.

Restoring the grant **rebuilds the Wi-Fi watch**, because the grant returning does not repair what
its absence wrote: every redacted callback left the watch holding a placeholder for the network and
its tracker holding *not associated*, and no callback is dispatched merely because a permission was
granted. A real departure would then read as a repeat of the loss already reported and say nothing.
Re-registering is what fixes it — a fresh registration dispatches the current networks, unredacted,
into a tracker whose first report is a transition by definition (D7).
That holds for both anchor shapes (2026-09-04): a fenced anchor with an SSID carries the same watch
as D4's suppressor, the revocation poisons it the same way, and the registration that proves its
grant back dispatches no callback either — so the registration-success path runs the same
restoration, rebuild included, as the recheck does.

**A grant landing in the app is noticed by the app** (2026-09-04). Android broadcasts no
permission change, and a revocation kills the process, so nothing in the monitor can watch a
*permission* move; a restored grant was noticed only by the backstop's next wake or the 15-minute
Wi-Fi recheck, and with §6.6 grace shut for that whole window a user who left inside it stayed
quiet to the cap. Re-granting almost always happens in the app — the prompt, or Settings and back
— so the main screen's own permission reading is the detector: when either grant rises while a
snooze is running (an unread first reading counts, as the calendar's does — and a fine grant with
the background half still denied counts, since it turns "permission off" into "background
location off" on the card), it asks the service to re-check, and the running monitor re-asks each anchor shape the way it learned of
the loss — a fence through a registration whose latched refusal it can refute, a Wi-Fi-only
anchor through the permission read. It decides nothing new: the same refusals and reads that lift
the latch on the periodic paths lift it here, only sooner, and a cold start restores on the way
in instead. The limit is the location-mode watch's: a grant taken in system App info with the
app never opened again reaches nothing until the backstop, which stays the bound.

**There is no `Resume tracking` action, and the earlier design for one was wrong** (2026-08-30).
It reasoned that a notification-action tap is a documented while-in-use exemption and so "fully
restores tracking". The exemption is real but buys *location fixes* for its window, not a
geofence: geofencing requires `ACCESS_BACKGROUND_LOCATION` outright on API 29+, with no
foreground-context carve-out. Under a while-in-use grant the fence cannot register from any
context, so no tap could have restored it. Naming the missing grant is what the user can act on;
granting it is the fix, and there is nothing for the app to offer alongside.

**Re-asserting is for resuming, never for ending.** A wake-up whose purpose is to *end* the snooze —
the user's `End now`, or a boot that could not reschedule the cap — takes over the persisted record
without touching the zen rule, then turns it off. Re-asserting first would silence the phone for the
moment before the release, and a release refused after that leaves it silenced behind the very exit
the user chose. Ending needs the record, not the rule, and it never assumes what state the platform
was in.

**A released record says so on disk, because erasing it can fail.** The record is the app's evidence
that a snooze is running, so when a release succeeds but the erase doesn't, what is left behind is
evidence for something that is over — and every wake-up that isn't the erase retry restores from it,
re-asserting the rule and taking the phone quiet again until the old cap, with nothing the user did
behind it. So the record carries a released marker, written *before* the erase is attempted, and a
marked record reads as absent everywhere: restoring, adopting, refusing a duplicate arm, and the
tile. The marker is not a guarantee — it is another write to the same store that just refused one —
but it turns a likely wrong state into an unlikely one, and the cap still bounds whatever survives.

### 8.2 Permission revoked mid-snooze

`ACCESS_NOTIFICATION_POLICY` revoked: end the snooze, notify with the reason. Nothing is silencing
the phone any more, so there is nothing left to keep running.

**Location revoked or downgraded to coarse no longer ends the snooze** (maintainer, 2026-08-30).
It degrades to duration-only and says `Timer only — location permission off`. The old rule ended
it, reasoning from D7 that tracking we cannot do is the ambiguous state to resolve toward ending.
What that reasoning left out is the **duration cap**: it is mandatory and user-set (§4.4), so
duration-only is bounded by construction — the backstop principle 1 names is already in place.
Ending on top of it bought no safety the cap did not already give, and cost the user the snooze
they asked for. The card names the missing grant, so this is a degradation the user can act on,
not a silent limp.

**Wi-Fi is not the fallback here, and cannot be.** Reading an SSID needs `ACCESS_FINE_LOCATION`
and location services on (§6.4) — there is no separate Wi-Fi permission — so a revoked grant takes
Wi-Fi with it, and a background read under a while-in-use grant returns the redaction placeholder,
which the tracker reads as *not associated* by design. A `WIFI_ONLY` claim in either state would
report a departure on every wake with the phone sitting on its own network. Both grant-shaped
degradations therefore go straight to duration-only, whatever the anchor holds.

**A withheld network name is the detection, not a probe for why** (maintainer, 2026-08-31).
Every route to an unreadable SSID — a revoked grant, a while-in-use grant read from the
background, the system location switch off — hands back the same placeholder, and each one
blocks location fixes too, so none of them leaves a signal to fall back to. Asking *which*
means keeping a list of platform gates current, and the list was already incomplete: a
services outage held both grants, so the permission probe found nothing wrong and let the
loss through as a departure. So Snoozemo reads the refusal itself. A redacted read declares
that location access is gone, which shuts the §6.6 grace period; naming the cause is a
separate, best-effort step that only decides what the card says, and it always names
something. The snooze then runs duration-only and says so, which is what it was already
owed — the change is that nothing has to explain the outage before that can happen.

**The declaration follows the loss it explains, and must.** The obvious order is the wrong
one: reporting the refusal first runs the whole recovery path — including the checks that
can immediately declare the outage over — ahead of the departure that motivated it, so the
latch is raised and dropped and only then does the loss arrive, with nothing left
suppressing grace. Declaring afterward is safe because the engine *withdraws* a deadline
rather than declining to arm one, so the loss arms grace and the declaration cancels it,
durably. Every path that records one of these causes must deliver that declaration —
a path that merely records it leaves an armed deadline with nothing to cancel it, which
is the same failure by a different route.

**So the line that matters is "location data is withheld", not "a grant is missing".** Both
questions that turn on it — what mode the card claims, and when an outage is over — ask
about the reads, and the system location switch withholds an SSID exactly as a dead grant
does. For the *mode* the line is drawn one step further in: the card follows the
suppression the engine is actually applying, not the cause recorded beside it. The two
come apart in both directions — a cause left on the grant side claimed `Wi-Fi only` with
every grace path already shut, and a cause recorded without a suppressor (a stale
unavailable-fence observation arriving after the switch is back on) claimed `Timer only`
while a grace period could still end the snooze at the anchor. Only the suppressor answers
what is running. Left on the grant side, a services outage claimed `Wi-Fi only` while every grace path
was already shut, and on a Wi-Fi-only anchor it could never be declared over at all: there
is no geofence registration to succeed and lift it, so a real departure afterward ran
silently to the cap. A restoration still needs both grants *and* the switch, so nothing is
declared repaired on a guess.

**A restoration needs the proof that covers the outage.** A geofence the platform accepts is
proof of the two grants, because geofencing requires them outright — but it is not proof the
system location switch is on, since the platform will accept a fence it cannot then monitor.
So a registration success lifts a withholding cause only once the switch answers too;
otherwise the refusal stands, which keeps the recovery watch armed and leaves the outage to
be declared over by the thing that can actually see it end. This is a demand for *more*
proof, never a test of which cause happens to be latched: a grant restored during a services
outage is still restored, by that watch, the moment the outage ends.

**A while-in-use grant is not an edge case here.** With no foreground service
(§3), every read Snoozemo makes runs from the background, so an install that granted location
but not *all the time* has no working presence signal at all — its snoozes always run to the
timer. That is a state the user chose and can undo, so the app says so where they will see
it: a dismissible banner on the home screen naming the consequence rather than the permission
— the permanent location row already names the permission — and worded as an offer rather
than a warning, since nothing is broken and there is a capability to switch on.

**What still ends the snooze is the failure we cannot name.** A geofence refused for a reason this
build cannot classify, or a monitor that will not restart, stays fatal: there is no reason to put
on the card and nothing for the user to act on, which is exactly the shape D7 is about.

Revocation is the case that makes §7's release rule matter. Turning the rule off is itself refused
once access is gone — the platform has already deleted the rule — so a release path that retried on
every failure would never complete this ending, and the promise above would go unkept while the app
sat showing `Snoozing`. The failure means there is nothing left silencing the phone, so the snooze
ends on it rather than retrying against it.

### 8.3 Reboot

`BOOT_COMPLETED` is an exemption for *starting* a location foreground service, but it is **not** on
the while-in-use exemption list — so a service started from boot gets no location, and no unredacted
SSID. There is no way around this without `ACCESS_BACKGROUND_LOCATION`.

Behavior on boot with an unexpired snooze: **re-arm the cap alarm first**, then re-assert the zen
rule (this needs no location and works fine), and start the service in degraded mode, naming the
missing grant exactly as §8.1 does. (Earlier revisions posted a `Resume tracking` action here too;
§8.1 records why that design does not work.) The duration cap continues from its original start time —
reboots do not extend a snooze.

The cap comes first and is armed straight from the persisted record, without going through the
service, because it needs only an `AlarmManager` handle — so it still lands if starting the service
from `BOOT_COMPLETED` is refused.

**Nothing on the release side may depend on the service starting.** The cap alarm is one-shot, so by
the time its receiver runs the alarm is spent: if the service cannot be started there, no scheduled
thing is left to end the snooze. Same for the boot path once its cap has failed to reschedule. So
both release the rule directly from the receiver — a few binder calls, well inside a receiver's
budget, driving Snoozemo's own rule off exactly as the controller would (§5.6, never anyone else's)
— and reschedule a short retry if even that is refused. A cap that fires late is a far smaller
failure than one that never fires; and when nothing schedulable is left at all, the user is asked to
end it by hand rather than left with a quiet phone and no explanation.

**An unknown state is retryable; only a state known to be safe ends a snooze.** The two are easy to
conflate and the cost is asymmetric. "The rule is gone" ends the snooze and erases the record; "we
could not find out" must not, because the rule may still be silencing the phone and the record is the
only thing that could ever turn it off. So a failed *lookup* is a platform refusal, not a missing
rule, and a refused re-assertion on restore keeps the snooze rather than declaring it over.

**A record whose cap has passed is released, never re-asserted.** Restoring one that already expired
would silence the phone again on the way to ending it — briefly if the release works, indefinitely if
it doesn't. The clock is checked before the rule.

**A scheduled wake-up carries its own purpose.** The cap and the record-erase retry are separate
alarms with separate actions, because a recreated service reads them oppositely: a cap wake-up picks
the record back up and re-asserts the rule, while an erase retry exists to dispose of a record whose
snooze already ended. Sharing one alarm meant a retry could restart the process, be read as a cap,
and silence the phone again over a snooze the user had ended. For the same reason, restoring happens
in `onStartCommand`, where the action is known, and not in `onCreate`, where it isn't.

**A spent cap alarm always leaves a successor.** The alarm is one-shot, so once it has fired,
anything it left undone — a release the platform refused, a record that wouldn't erase — would
otherwise never be revisited. Every path that consumes the alarm without finishing the job schedules
a short retry, and restoring a snooze re-arms the cap from the record unconditionally rather than
trusting an alarm that may have been the very thing that woke the process.

**The cap is one absolute instant, settled before anything is scheduled or recorded.** The alarm and
the record must name the same moment. Deriving it twice — once for the alarm, once again from a
later clock reading for the record — puts them milliseconds apart, and an alarm that fires just
*before* its own record counts as expired is a spent alarm and a snooze with no duration exit left. And if the cap itself cannot be rescheduled, the snooze **ends**
rather than being restored: restoring would re-assert the rule with no guaranteed exit behind it,
which is §7's one forbidden state. The rule is driven off explicitly rather than assumed cleared by
the reboot.

Alternative considered and rejected: end the snooze on every reboot. Simpler, but an OTA update
rebooting the phone at 2 a.m. would unsilence a bedtime snooze, which is the exact harm the app
exists to prevent. Make this a setting (`On restart: resume / end`), defaulting to resume.

### 8.4 The system putting us in the sin bin

The failure this section exists for is **not** the user revoking a permission. That one fails safe:
§8.2, the platform deletes the rule, so nothing is silencing the phone and calls ring through. The
dangerous direction is the opposite one — **the rule stays active while the thing that would turn it
off stops being allowed to run.** Then DND holds and nothing in the app is scheduled to end it,
which is principle 1's failure arriving through no fault of the user.

Three mechanisms can do that, and they are not equally survivable:

| Mechanism | What it does to us | Survivable? |
|---|---|---|
| **App Standby Buckets** — `restricted` | `setAndAllowWhileIdle` and jobs throttled to roughly once a day | Yes, but the cap can be a day late |
| **OEM battery management** — One UI Sleeping Apps and friends (§10) | Alarms and jobs cancelled, process not restarted | Partially — §10's mitigations |
| **Force-stop** by the user | Alarms cancelled **and** broadcasts no longer delivered, including `BOOT_COMPLETED`, until the app is next launched manually | **No in-app recovery** |

**Buckets are the one to keep in proportion.** Arming is a tile tap, and app interaction is the
primary signal that promotes an app toward the active bucket, so a user who armed minutes ago is
very unlikely to be sitting in `restricted`. The exposure is long snoozes on a phone where Snoozemo
is otherwise unused. Measurable with `adb shell am set-standby-bucket`; on the hardware list.

**Force-stop has no fix, and the honest mitigation is the one the platform already provides.** A
force-stopped app cannot schedule, cannot receive broadcasts, and cannot be woken by anything short
of the user opening it. But force-stop also removes the ongoing notification, so the user is left
looking at DND on with no Snoozemo card, and the system's own DND toggle turns it off. Snoozemo
should not pretend to recover from this; it should be sure it never *needs* to, which is what §8.1's
alarm-first escalation is for.

**Doze deferral is the mild case, not one of these.** An inexact alarm held by Doze is not dropped —
it fires at the next maintenance window or when the device leaves Doze, and ordinary activity (an
incoming call, the user unlocking) ends Doze. So a cap that misses its moment fires shortly after
the phone next does anything, and the staleness is bounded by device use rather than open-ended.
Worth stating because it is easy to read §7's "inexact on purpose" as a much weaker guarantee than
it is.

### 8.5 Others

| Case | Behavior |
|---|---|
| Airplane mode / Wi-Fi off mid-snooze | Wi-Fi signal goes unavailable, not "lost". Fall through to location; if location is also unavailable, degrade to duration-only and say so |
| Location services disabled system-wide | Degrade to duration-only, update notification |
| Arm twice at the same place | Idempotent; second tap ends it (§4.2), unless it lands within 500 ms of the first (§7) |
| Move a short distance and return | Hysteresis plus two-fix confirmation absorbs this |
| Anchor captured with a bad fix (accuracy > 200 m) | Discard the coordinates, run Wi-Fi-only if associated, otherwise duration-only. Never anchor on a fix too vague to test against |
| Battery saver on | Location updates throttle. Accept the added latency; the cap still holds |
| User uninstalls while snoozed | The platform removes the app's zen rules with the app |

---

## 9. Battery

Rough budget for a 4-hour snooze on a modern Pixel. These are estimates from the mechanisms involved,
not measurements — `TODO.md`'s hardware-verification list says to measure them.

**Geofencing API** — negligible in every case, well under 1%. A registered geofence
is monitored by a system process using **network location only**, never GPS (§6.10), so an idle
geofence rides on location work the device is already doing. Our additions are a Wi-Fi network
callback (event-driven, free) and a 15–30 minute `WorkManager` backstop (a handful of wakeups over a
4-hour snooze). **A Wi-Fi-only anchor costs more, and knowingly**: with no fence to outlive the
process, its snooze also carries the §6.10 recheck alarm at 15 minutes — 16 extra wakeups over a
4-hour snooze, each a service start and a network-state read, no location request and no radio. That
is the price of the alternative being a snooze that never ends (principle 1), and it is paid only by
the degraded anchor: a snooze with a usable fix arms no such alarm. There is no foreground service
and no process of ours running between events — the
ongoing notification it does post (§3.4) costs nothing, since a posted notification holds
no process up and wakes nothing.

So battery is not a reason to fear the geofencing approach: its problem is reliability (§6.10),
not power, and the three-source layering that fixes the reliability is itself nearly free.

---

## 10. Pixel and Samsung

### Pixel

The reference target. Android 16 Modes UI will surface the Snoozemo rule as a first-class Mode.
Nothing OEM-specific required.

### Samsung One UI

A real target, sequenced second (goal 5). Validated at M8 rather than M1 — not descoped, just not
allowed to gate the Pixel release. Deferring is safe because everything below is verification or
settings guidance rather than architecture: nothing here, if it fails, sends the design back to the
drawing board.

One thing this does buy: keep the OEM-specific work — battery-optimization guidance, tile-rendering
fallbacks — behind a small seam from the start, so M8 is additive rather than surgery.

Three areas need real-device verification, not assumption:

1. **Sleeping apps / Deep sleeping apps.** One UI's Battery → Background usage limits will put
   infrequently used apps to sleep, which breaks background work. A foreground service is much more
   resistant to this than a geofence registration would be, but it is not
   immune. Onboarding should include a Samsung-detected step explaining how to add Snoozemo to
   *Never sleeping apps*.

   Deep-link with `Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS`, which opens the list
   without requiring any permission. Do **not** declare
   `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` — Play restricts its acceptable use, and the direct
   `ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` dialog it enables would be a policy risk for a
   marginal UX gain. Guide the user, don't automate it. Avoid deep-linking into
   `com.samsung.android.lool` internals; those component names change between One UI versions.

2. **Modes and Routines.** One UI has its own DND/Modes layer over AOSP's. Third-party
   `AutomaticZenRule`s have historically appeared under DND schedules, but One UI 8 reorganized this
   UI substantially. Verify that (a) the rule is created, (b) `setAutomaticZenRuleState` actually
   silences the device, and (c) the rule is discoverable and disableable in Samsung's Settings.

3. **Quick Settings.** One UI's tile rendering differs — in particular, verify that
   `Tile.setSubtitle` is displayed at all, since the countdown text lives there. Have a fallback
   that folds the remaining time into the label if not.

`StatusBarManager.requestAddTileService()` (API 33+) works on both, and is how the tile gets added
— never by telling the user to go edit their shade by hand. It requires the app to be in the
foreground and the tile service to be `exported="true"`, and the system auto-denies after repeated
dismissals.

**It is offered from a row on the app screen, not fired automatically at launch** (revised
2026-08-13; the original text here said to ask once during onboarding and never again). Three
things moved the decision:

- The setup rows exist now (§5.2), and mixing an unprompted dialog with a permanent row is the
  precise pattern that had to be removed from the notification permission — the dialog pre-empts
  the row's own affordance and fires over a choice the user may have just made.
- Google's guidance is to call it in response to a user action rather than on launch, which is also
  what keeps the system's auto-deny out of reach: a request that only ever follows a tap is not
  one the user can accumulate dismissals against.
- "Ask once and never again" needs a persisted asked-flag and leaves a user who declined with no
  route back. The row needs no flag and stays available.

The row is **permanent** and states the tile's presence either way, offering to add it only while
it is missing (§4.2 — it was conditional when first built, and became permanent when the banner
above it gained a forever-dismissal that needs something to outlive it). Nothing can *ask* whether
the tile is there, so its presence is tracked from the three moments the platform volunteers it —
the tile being added, being removed, and the result of a request.

Until one of those has answered, the row renders **nothing**. A permanent row cannot carry a
default: it would assert `Added` on the first frame of a cold launch and then correct itself, which
is the same unread-state discipline the access and notification rows follow (§5.2). The *store*
still defaults to missing, so a fresh install is offered the tile — the durable wrong answer must
offer rather than hide, since a false positive would conceal the route to the product's whole
interaction.

---

## 11. Architecture

```
:app          UI (Compose), onboarding, settings, trampoline activity
:tile         SnoozeTileService — thin, delegates to :core
:core         SnoozeController (state machine), Anchor, exits, persistence,
              and the interfaces the controller is injected with
:dnd          the device's quiet state — all NotificationManager/AutomaticZenRule
              contact, and the ringer ceiling (§5.9) driven with it
:presence     PresenceMonitor implementations
              └── geofence/    GeofencePresenceMonitor
```

**Contracts live in `:core` with their consumer; implementations live in the Android
modules.** `PresenceMonitor` is defined in `:core`, not `:presence`, because the controller
takes one by injection while `:presence` needs `:core` for `Anchor` — defining it the other
way round is a dependency cycle, not a style preference. The same holds for the DND
interface `:dnd` implements.

`SnoozeController` is a plain Kotlin state machine over the §4.1 diagram, with no Android
dependencies beyond a clock and the two injected interfaces — so it is fully unit-testable, which is
where most of the real complexity lives.

**The core is split from the UI in the scaffold itself, not once the app grows** (maintainer,
2026-08-11). That seam is what keeps Android types — `Context`, `Location`, `TileService`, a
composable's state — out of the state machine; introduced later it stops being a boundary and
becomes a refactor nobody has time for, and the decision logic ends up in a `Service` where only a
device can test it.

**Where decision logic genuinely cannot leave an Android component, the component gets a
seam instead** (maintainer, 2026-08-12). The escalation behind a refused zen write (§7.1) is
the case that forced this: its ladder moved to `:core` and is covered there, but *performing*
each rung — which alarm is armed, what reason it carries, what the user is left reading — can
only happen in the service. Every one of those branches is reached only when the platform
**refuses**, which no device and no emulator will do on demand, so the whole area was
reachable by review and nothing else. Five real defects shipped into review from it in a
single change. The service therefore builds its DND controller through an overridable factory
rather than a constructor call, which is enough to make refusal expressible; everything else
those tests observe — notifications, alarms and the extras inside their pending intents — is
the real thing under Robolectric. Faking those would have hidden two of the five, which were
*in* an intent extra and a notification id.

The module tree above is the starting shape, not the requirement. What is required is a seam that
keeps the core **functional, testable, and buildable on its own** — a Gradle module boundary is the
version of that the build enforces for you, so it is the default, but the scaffold may cut the
modules differently (fewer, or drawn elsewhere) if that serves the same end better. What it may not
do is leave the core reachable only through the UI or an Android component.

### Stack

Kotlin · Compose + Material 3 · coroutines/Flow · Hilt · DataStore (settings, active-snooze record)
· Room (saved places and snooze history, once §14 lands — not needed for v1's single implicit anchor)
· Play Services Location (`play-services-location`, for fused location and the geofencing surface,
§6.5).

**Every window is drawn edge to edge, and that is a description before it is a choice.** Android 15
made it the behavior for anything targeting SDK 35 and up, and Android 16 removed the opt-out, so
the only decision left is whether the app handles the consequences. It does, in three places: the
activity declares it (`enableEdgeToEdge`), which is also what makes the bars transparent and picks
icon contrast to sit over what the app draws; every screen pads itself by **`safeDrawing`** — system
bars *and* display cutout, outside any scroll container, so a row cannot slide under the status bar
as the user scrolls; and the XML themes are DayNight, including the trampoline's transparent one,
because with the bars transparent the background showing through them is the app's own.

Application ID `app.snoozemo`; module packages hang off it (`app.snoozemo.tile`,
`app.snoozemo.dnd`, `app.snoozemo.presence`). The zen rule's condition URI is
`snoozemo://snooze` (§5.3).

**minSdk 35** (Android 15) — gives `requestAddTileService`, `POST_NOTIFICATIONS`, and modern Wi-Fi
APIs without version branches, and Modes UI, the AOSP feature that makes the `SettingsScreen`
Filters row's target resolve (§4.2's screen split).

The floor started at 33 for the first three of those reasons, and was raised to 34 by the
maintainer once the tile landed (2026-08-11). API 33's `startActivityAndCollapse` takes an
`Intent`; the overload that takes a `PendingIntent` — the one that isn't deprecated, and the one
every current example uses — is API 34+. Carrying 33 meant a version branch plus a deprecation
suppression on the single hottest path in the app, the tile tap that arms a snooze (§4.1, §6.9),
which is the last place that should carry a rarely-exercised second code path. Android 13 devices
were the cost; a correct, single-path arm was the benefit, and the arm path is goal 1.

Raised again, to 35, by the maintainer once Filters landed (2026-08-23, PR #88). Its deep link —
`Settings.ACTION_AUTOMATIC_ZEN_RULE_SETTINGS`, confirmed against AOSP Settings' own manifest and
source — is declared behind the `android.app.modes_ui` feature flag, which AOSP ties to API 35 and
has no lower-API equivalent that reaches the same per-rule screen: unlike the 33→34 move, there was
no version branch to write instead, only Android 14 devices to carry the row without or drop
entirely. Dropped, since a permanently-hidden row on part of the install base is a worse trade than
the same floor bump goal 1's `startActivityAndCollapse` already crossed once for a smaller reason.
Covers every Pixel and Samsung flagship still receiving updates in 2026.

**targetSdk 36** (Android 16) — Play requires 36 for new uploads and updates from 31 Aug 2026, so
start there. minSdk 35 means the `AutomaticZenRule.Builder` / 4-arg `Condition` paths (§5.3, §5.4)
need no version branch at all — the last significant one, the SDK-34 `AutomaticZenRule` constructor
fallback, was deleted along with the minSdk raise (PR #88).

### Data

```kotlin
data class ActiveSnooze(
    val anchor: Anchor,
    val startedAt: Instant,
    val capExpiresAt: Instant,
    val placeName: String,          // "Here" until saved/named
    val mode: TrackingMode,         // FULL, WIFI_ONLY, WIFI_GRACE, DURATION_ONLY
)
```

Persisted on every state transition so a process death is fully recoverable.

---

## 12. Privacy

The user-facing statement of everything below is `docs/PRIVACY.md`, which backs the hosted policy
Play links to. It is written from the manifests and the stores rather than from this section, so it
is a check on the section as much as a restatement of it: a store that keeps something this list
doesn't mention shows up as a row with no rationale behind it.

- **No `INTERNET` permission, today.** Nothing can be exfiltrated, and the Play Data Safety
  declaration is "no data collected, no data shared" — trivially true and trivially auditable.
- **Correction: this is not read as a permanent architectural constraint** (maintainer,
  2026-08-23). The original framing treated the absence of `INTERNET` as a standing guarantee
  this app defends — AGENTS.md required any proposal to add it be brought to the user as a
  distribution decision before landing "in passing". That guarantee is retired: a crash
  reporter (Crashlytics or similar) is expected in a later change, gated by a user-facing
  opt-out so a user who wants zero network activity still gets it, on by default so the common
  case gets reliable crash visibility without an extra step. What does not change is the floor
  the rest of this section states: location data and the user's own configuration stay off any
  channel that leaves the device unless the user has been told plainly and agreed — a crash
  reporter answers "did Snoozemo crash and why", not "where is this person and what did they
  configure". When it lands, the Play Data Safety declaration, `docs/PRIVACY.md`, and the
  `AndroidManifest.xml` comment above the (then-present) `INTERNET` permission all need to
  change together, not just the code.
- **That is now what happened: Crashlytics is in** (2026-08-25). The bullet
  above is the decision; this is its resolution, and the two bullets are the pair to read
  together. Firebase Crashlytics reports crashes from the build, which therefore
  declares `INTERNET`. `docs/crashlytics.md` carries the operational detail (cost — $0/month,
  no metered tier; setup; how to verify it on a device).

  Four things about the shape of it are decisions rather than implementation:

  - **The reporter ships in the build.** Firebase Crashlytics and the `INTERNET` it needs
    ship in the single `play` build (§3.4). `DeclaredPermissionsTest` pins what the build
    declares, and a release build refuses to package a merged manifest that breaks it: the
    build must carry `INTERNET` and `ACCESS_BACKGROUND_LOCATION` and nothing Play would
    review (§3.3).
  - **Analytics joins it, and the two share one consent** (maintainer, 2026-08-31; all four
    sibling apps are going the same way). Firebase Analytics ships on `play` alongside
    Crashlytics, collecting only what the SDK collects automatically — app opens, session
    length, screen views, app and OS updates, clear-data and uninstall, and the engagement
    time attached to each — with **no custom events and no custom user properties**, which is
    what keeps §12's floor intact: there is no call site that could
    attach a coordinate, an SSID or a place name. The qualifier is load-bearing (Codex,
    PR #166): the SDK derives user properties of its own — device model, coarse country —
    so an unqualified "no user properties" would claim more than is true and contradict the
    automatic collection described in the same breath. **State that invariant, not the SDK's
    event list**: Google decides what Analytics collects automatically and can add to it,
    so a spec or policy written as a closed enumeration goes stale without anyone touching
    this repo, while "no custom events, no custom user properties" is a fact about Snoozemo
    that a reader can check against the code. The automatic screen view is worth naming
    for what it is *not* (Codex, PR #166): Snoozemo is a single activity with every screen
    a composable inside it, so that event names the activity on every install and reports
    nothing about which part of the app was used. Making it mean something would take
    logging screen events deliberately, which is adding collection — a decision to take on
    its merits, not a gap to close so a sentence comes true.
    One switch governs both, because the user is asked one question: no build offers them
    separately, and no answer turns on only one of them. **That is not a promise that the
    two are always live together** (Codex, PR #166). A failed opt-*in* deliberately leaves
    Crashlytics on with Analytics off until the next launch — reverting would discard an
    answer the user gave, and holding crash reporting off would punish their yes for an
    unrelated SDK failure — so the gap is named in the debug log and closed by the startup
    gate re-applying the stored preference. The opt-*out* direction has no such gap: **a
    "no" is not finished until it is durable in both** (Codex, PR #166): each SDK persists
    its own override with `apply()`, so the app waits for that override to reach disk
    before recording the answer, and says the opt-out is incomplete rather than silently
    showing a switch off over an SDK still allowed to collect. Analytics is the sharper
    case of the two — it collects on its own, so a stale "on" surviving a process death has
    no gate of ours left to shut, and its setter returns before the SDK has even queued the
    write.
    `docs/PRIVACY.md` and `docs/play-store-declarations.md` moved with it — the declaration
    gains **App interactions**, since declaring only crash logs once Analytics is in the
    build would be an under-declaration.
  - **Asked once, on the main screen, and nothing is collected until the answer is yes.**
    Off-by-default is only half a decision: an install that never opens Settings has
    decided by default, and the default loses every crash. So the question is put where the
    user already is, both answers are recorded — a decline is a recorded "no", not an
    absence, so it is never re-asked — and the card is retired the moment it is answered.
    simmo's `AnalyticsInviteCard` is the prior art and Snoozemo follows it, so the apps
    read alike.
  - **Off until the user turns it on** (maintainer, 2026-08-28, across all four sibling
    apps; reverses the on-by-default decision in the bullet above). Crash reporting sends
    data off the device, and that needs the user's explicit agreement first — an install
    that has never been asked has not given it. The original reasoning was that a reporter
    starting off loses the first, unrepeatable crash; that is true and is not something the
    app weighs against consent. §4.6's identical argument for the debug log is untouched,
    since that log never leaves the phone.

    The mechanism was already here: the `play` manifest starts Crashlytics with collection
    **off** and the app applies the stored choice at startup. Only the stored default
    changed — absent now reads as "not agreed".

    **That question is now settled: a card, not just a switch.** It asks once, in the wording
    the sibling apps share, and until it is answered nothing is collected. Both halves are
    required — the stored preference *and* a recorded answer — because an install upgrading
    from the switch-only build carries a yes about crash reports that was never a yes about
    anything else. Moving the Settings switch counts as answering too: it is the same
    decision reached from a different screen, and treating it otherwise let a fresh install
    turn collection on with the card still standing.

  - **Analytics ships, and the `AD_ID` question was decided rather than avoided.** The
    earlier position was Crashlytics *without* Firebase Analytics, on the understanding that
    Analytics is what brings the `AD_ID` permission in and that Play's "Advertising ID: not
    used" answer was worth more than the console's crash-free-users percentage. That
    understanding held: adding Analytics failed `DeclaredPermissionsTest`'s `AD_ID`
    assertion, exactly as that test was written to do.

    What changed is the conclusion, not the reasoning. Rather than choose between Analytics
    and the declaration, the `play` manifest removes the permission outright
    (`tools:node="remove"`) and switches `google_analytics_adid_collection_enabled` off, so
    the answer stays "not used" and Analytics reports against the per-install app-instance
    ID — specific to this app, unjoinable with activity elsewhere, reset on clear-data. The
    cost is the ads-adjacent surface (audience export, inferred demographics), which
    Snoozemo has no use for. `DeclaredPermissionsTest` still asserts `AD_ID` absent, and now
    also asserts every Firebase collection switch is declared and off on `play`.
  - **The floor is unchanged, but the reason it holds has changed, and that is worth stating
    plainly.** A crash report is a stack trace, a device model, a version — and, since
    Analytics joined the build, a **breadcrumb trail**: Crashlytics picks up Analytics' events
    automatically once the SDK is present, which is Firebase's behavior and not something this
    app opts into (Codex, PR #166; maintainer accepted it, 2026-08-31).

    Snoozemo attaches no custom keys and logs no custom events, so what rides that trail is the
    SDK's automatic events — `screen_view` naming the single activity every install has, and
    its siblings — and none of them carries a coordinate, an SSID or BSSID, or a user-typed
    place name. So the floor holds; what it rests on is now *nothing that goes down the channel
    is forbidden* rather than *there is no channel*.

    **That is a weaker guarantee, and it makes one thing a decision rather than a detail:**
    adding a custom Analytics event would put its parameters into crash reports as well as into
    Analytics, so it needs checking against this floor at the point it is added — not assumed
    safe because the reporter attaches nothing. The debug log stays on the phone and still
    leaves it only when the user shares it by hand.

  **What the off switch means: the feature, not the network** (maintainer's reading, 2026-08-25 —
  `TODO.md` carries it as the working direction awaiting confirmation, not a closed decision).
  Turning
  crash reporting off stops crash reports. It does not claim the process opens no connection at
  all, and it does not need to: **the permission is not the invariant — user data leaving the
  device is.** Most Play apps hold `INTERNET`, and treating its presence as a problem in itself
  costs the product without buying the user anything.

  So the line this section defends is unchanged and is the one worth testing: nothing derivable
  about where the user lives, works or sleeps leaves the phone, and what does leave is under the
  user's control. A crash report carries a stack trace, a device model and a version — no
  coordinate, no SSID/BSSID, no place name, no snooze timing, no debug log — and the user can
  switch it off. The corollary is that **the question to ask is whether a feature is on, not
  whether a permission is held** — a manifest entry says what the app may do, not what this
  build does. (The release pipeline briefly enforced that with a Data Safety gate keyed on
  whether crash reporting was enabled; §3.7 records why the gate went and what holds the line
  instead. The question it asked is the part worth keeping.)

  **Play Data Safety moved with it**, as the bullet above required: from "no data collected,
  no data shared" to **crash logs, diagnostics, device or other IDs, app interactions, and
  approximate location — collected, not shared, optional**. The fifth is the coarse country
  Google derives from the network address an Analytics request arrives on: the app transmits
  no location, but Android's *Declare your app's data use* names deriving location from an IP
  address under Location and draws no line between what the app collects and what a processor
  derives, so declaring is what matches the guidance (maintainer, 2026-09-01, reversing an
  earlier leaning not to). The third type is the Crashlytics installation
  identifier, which
  `docs/PRIVACY.md` describes: it is what lets repeat crashes on one phone be told apart, and
  omitting it from the form would under-declare (maintainer, 2026-08-25, on Codex's reading in
  PR #113). It is app-scoped and is **not** an advertising identifier — the separate
  Advertising ID declaration stays "not used", and that answer is checked rather than asserted,
  by `DeclaredPermissionsTest`. The fourth type is Analytics' automatic events, which
  Play's taxonomy files under **App interactions**; it arrived with the analytics bullet
  above and by the same rule, since declaring only crash logs once Analytics is in the
  build would under-declare exactly as omitting the installation identifier would. `docs/play-store-declarations.md` carries the field-by-field
  answers; updating the Play Console form is a maintainer action the code cannot do.
- Coordinates never leave the device. The v1 anchor is discarded when the snooze ends.
- **A distance is not a position, and the on-screen readout (§4.2) rests on that.** How far the
  phone is from an anchor locates nobody: the same 200 m describes every point on a circle, and
  the circle's own center is never shown, stored beyond the snooze, or sent anywhere. It is the
  same value the debug log has recorded since §4.6 was written, on a surface only the phone's
  owner can see, computed on the device from a fix the app already had. So it collects nothing
  new, needs no permission it did not already hold, and adds nothing to what leaves the device —
  which is still nothing. The reason to show it is that a threshold nobody can see cannot be
  trusted; the reason it is safe to show is that the number says *how far*, never *from where*.
- Snooze history (if added) is local, off by default, and clearable.
- **The debug log (§4.6) is the one sanctioned exception, and a narrow one.** It is on by default
  (maintainer, 2026-08-11) with a setting to switch it off, on-device, holding only recent runs, and
  leaves the device only when the user shares it through the system share sheet — the default is
  about what is recorded *on the user's own phone*, not about anything leaving it. Its floor is
  what Snoozemo writes: coarse state, reasons, distance from the anchor in meters, and fix
  accuracy — never raw coordinates, never a full SSID or BSSID, never a place name the user typed.
  The one exception is text Snoozemo does not author, a thrown error's own message — whoever
  raised it, framework, runtime or bundled library — and Android's exit-reason description, which
  §4.6 states in full. It exists because the alternative is worse for the user, not better: a snooze that
  misfires while the phone is in a pocket is otherwise undiagnosable, and "it sometimes ends early"
  is a bug that never gets fixed.
- In-app prominent disclosure before the location permission prompt, explaining the *place* use and
  the fact that tracking runs only while a snooze is armed.
- `android:allowBackup="false"` — a backup of location anchors is not worth the exposure.
  **This is a starting position, not a permanent one.** It is the right default while the
  only thing the app stores is a transient anchor; it stops being obviously right once
  there are saved places, per-place policies, and caps — settings the user built and cannot
  reproduce, where losing them on a phone swap is its own failure. The two questions are
  separable, and Android lets them be answered separately (`dataExtractionRules`, API 31+):
  **device-to-device transfer is not cloud backup**, so "your settings survive a new phone"
  does not have to mean "your places are in Google's cloud". Settled before the first
  release that has settings worth keeping (`TODO.md`).
- **Correction: today's config does not actually decide the migration question** (Codex,
  PR #23). The premise that a device migration currently loses settings *by design* does
  not hold. For apps targeting API 31+, Android documents that `allowBackup="false"`
  disables cloud backup but, **on devices from some manufacturers, does not disable
  device-to-device transfer**. Snoozemo targets 36, so what happens on a phone swap was the
  OEM's choice rather than ours — not "off", and not knowably "on" either. It changes what
  the decision *costs*: choosing D2D-transfer-yes is not a new exposure so much as writing
  down what may already happen, and choosing no requires a `<device-transfer>` exclude
  rather than the absence of a setting.
- **The runtime state now carries that exclude; the settings question is still open.**
  `res/xml/data_extraction_rules.xml` names `active_snooze`, `pending_failure` and
  `notification_prompt` under `<device-transfer>`, because each of those *acts* on the new
  phone rather than merely existing there (the bullet below). It deliberately excludes by
  name rather than in bulk: saved places, per-place policies and caps are what principle 3
  says must survive a phone swap, so they stay transferable and the migration decision
  stays exactly as open as it was. Adding a file to that list is a decision that the user
  loses it on a new phone.
- **The active snooze record is the part of this that is urgent, and it is a principle 1
  problem rather than a settings one** (Codex, PR #23). A first pass at the correction
  above called migration non-urgent "while the only durable state is a zen rule id and
  three flags". That is wrong: `active_snooze` is durable too, and it is the one record
  that *does something* when it lands somewhere new. `BootReceiver` loads whatever record
  it finds and, if the cap can still be armed, re-asserts the zen rule (§8.3) — so on an
  OEM that transfers app-private data, a snooze armed on the old phone can silence the new
  one on its first boot, with nothing the user did behind it. The absolute wall-clock cap
  bounds it, and a swap slower than the remaining cap makes it moot, but a swap is usually
  faster than that. **Neither branch of the settings decision fixes this**, which is why it
  did not wait on it.
- **Both halves of that fix are in, and they are not redundant.** The `<device-transfer>`
  exclude above is the declarative half and does the real work; the record also carries a
  **device stamp**, and a restore that finds a stamp other than this device's ends the
  snooze instead of asserting the rule. The exclude is the better mechanism — it means the
  record never arrives — but it is only as good as the transfer tool's respect for it, and
  the very sentence that makes this bug possible says OEM behavior "varies". A tool that
  ignores `allowBackup` may equally ignore `dataExtractionRules`, and there is no way to
  enumerate which. So the stamp is the backstop for the case the declaration does not
  reach, which is the same fail-open discipline D7 applies everywhere else: the ambiguous
  state resolves toward ending the snooze. The stamp is a salted hash, never the raw
  identifier, and Snoozemo never transmits it — §12's floor is unchanged. It does travel on
  the one path that copies the record itself, which is not a leak but the mechanism: if a
  transfer carries the snooze across, the stamp has to come too, or the new phone has
  nothing to compare against.

---

## 13. Testing

**Unit** — `SnoozeController` transitions; the §6.6 departure test against recorded fix traces
including bad-accuracy jumps; cap arithmetic across DST boundaries.

**Instrumented** — mock location provider to drive synthetic departure traces; `ZenRuleManager`
against a real `NotificationManager` with policy access granted.

**Release publishing** — driven against a stubbed release API on every pull request, because the
release job runs only on `main` and would otherwise first be exercised by the merge that ships it.
Its logic exists for publications that have already partly failed, which is the worst place to
find a mistake, and the invariants it holds are ones no reader can check by inspection: a release
never becomes visible without its bundle, and a superseded run publishes nothing, so the newest
publication is always the newest build.

**Screenshot** — every state a screen can reach, recorded with Roborazzi under Robolectric and
committed to the repo. The point is the *states*, not the pixels: the surfaces this app has are
mostly about what it knows and doesn't yet know — access unread, record unread, degraded — and
those are exactly the states a refactor silently collapses into a plausible default. A committed
image is the only artifact that makes such a collapse show up in review. The tile mark is
recorded the same way and for a sharper reason: the system tints it per tile state, so it must
be checked in both directions, at its real size, or the failure only appears on a device
(§4.2).

**Store graphics** — the Play listing's app icon and feature graphic are *recorded*, by the same
Robolectric-with-native-graphics machinery, drawing the launcher drawables through Android's own
renderer. They are deliverables rather than assertions, and they live under `docs/play-store/`
rather than in the snapshot tree, but the reason they are tests is the invariant they enforce: the
store icon must be *drawn the way a launcher draws it*, by the platform's own rasterizer, so it
cannot disagree with the installed icon about shapes, strokes or color. Any transcription — an exported PNG, an HTML facsimile, a renderer of our own
— can be reviewed indefinitely and still differ, because "does this match Android" is not a
question it can answer about itself; this repo tried the first two and measured the third still
differing inside the mark. Framing follows from the same principle: the icon is cropped to the part
of the adaptive layers a launcher actually shows rather than to the whole layer canvas, so the mark
is the size a person sees on their home screen — the store listing sits beside the installed icon in a user's mind, and
a mark a third smaller in one than the other reads as carelessness. Recording them in CI is also
what keeps them fresh: a launcher-drawable
change with no re-render fails the build rather than leaving artwork that quietly stopped matching
the app.

**What that guarantee covers, and what it does not** (maintainer, 2026-10-13). The graphics are
drawn from the debug build's resources while Play ships release, so a release-only icon override
would leave them matching artwork nobody installs; scans of the project's resource folders stand in
for recording from release, refusing anything that could make the two builds' icons differ. They
leave two cases open: a density-specific icon file, which Android does not require to match the
others, and an icon differing only in its monochrome layer, which themed launchers draw. Closing
them for real means recording from the release build, which adds a release compile to every PR's
CI, and the maintainer chose not to make CI longer or heavier for it. So the invariant holds for
the icon a launcher draws at the default density in color, and those two cases rest on review
(`TODO.md`).

Insets are dispatched by the test rather than assumed: Robolectric reports none of its own, so a
screen that ignores the status bar and one that pads for it render identically, and the defect that
prompted the edge-to-edge work would have been invisible to every snapshot in the suite. The
edge-to-edge tests hand the window a phone's worth of bars and a cutout, then assert positions —
the first row below the status bar, the way out above the gesture bar, scrolled to the end.

CI records rather than verifies, and commits the recording back to the branch. Rendering differs
between a laptop and a runner — fonts, renderer version — and a verify-only job makes that
difference indistinguishable from a UI change; recording on one machine makes the committed
images mean "what CI draws", which is the only claim a snapshot can honestly make. The
trade-offs this buys are recorded with the decision (`TODO.md`): the refresh commit is pushed
with a token that cannot trigger CI, and the job records against the branch rather than the
merge result.

**Manual matrix**, per device (Pixel + a Samsung):

| Scenario | Expected |
|---|---|
| Arm at home on Wi-Fi, walk 500 m | Ends within ~2 min |
| Arm, toggle Wi-Fi off, stay put | Does **not** end |
| Arm, router reboots | Does **not** end |
| Arm somewhere with no Wi-Fi, drive away | Ends within ~2 min |
| Arm, leave phone stationary 8 h | Ends at cap, not before |
| Arm, reboot phone | Still snoozed, degraded-mode notification, resumes on tap |
| Arm, force-stop app | DND state resolves; no permanently stuck silence |
| Arm on Samsung with Sleeping Apps on, wait 4 h | Still tracking |
| Arm while DND already on from a bedtime schedule, then leave | Snoozemo's rule off, bedtime rule untouched |
| Arm with no meeting in progress (ask off) | Armed in one tap; no chooser opens |
| Arm during a meeting, tap `Until <time>`, then leave early | **Stays snoozed until that time** — a chosen time replaces the other exits (§4.4). Reversed 2026-09-11; this row used to expect a departure |
| Arm during a meeting, tap `Until <time>`, then tap `Until I leave` | Ends on departure again — the way back is one tap |
| Arm in one room, walk to another, tap `Until I leave` | Ends on leaving the area holding both rooms (radius up to 500 m); a spot further than that starts over on its own |
| Arm during a meeting, tap `Until <time>`, stay put | Ends at the meeting end |
| Arm during an all-day event or a "free" calendar block | Not offered as a meeting |
| Arm minutes before a meeting starts | Its end is offered, since the offer is not gated on overlapping now |
| Arm with the next meeting ending past the cap | No third action; the cap already ends the snooze sooner |
| Tap `Until <time>` on a card left in the shade past the offered time | Refused, and said in the shade |
| Deny `READ_CALENDAR` | Third action absent everywhere; nothing else changes |

The force-stop and Samsung rows are the ones most likely to find something. Run them first.

---

## 14. Deferred

- **Saved places.** Name an anchor ("Cinema", "Work"), give it its own policy and duration cap.
  Turns the tile long-press into a picker. The `Anchor` type is already shaped for this.
- **Auto-arm on arrival.** The obvious sequel, and the one that genuinely needs background location
  and the Play declaration — already paid for by the build, so the *permission* is free.
  **The battery is not** (2026-09-03): auto-arm would be the first thing watching geofences
  while nothing is snoozed, a standing cost §9's budget has never measured, so it is gated on a
  hardware measurement rather than assumed cheap. `TODO.md` carries that gate.
- **`ZenDeviceEffects`** — grayscale, dim wallpaper, night mode while snoozed (§5.5).
- **"Until I get home"** and other saved-place reverse geofences (§4.4), which follow from saved
  places plus background location.
- **Chaining back-to-back meetings** (§4.3), if using the app shows people actually want it. The
  offer deliberately ends at one event: a card that walked itself forward through a packed
  afternoon would keep the phone quiet for a stretch nobody asked for.
- **Wear OS tile.**

---

## 15. Plan and open verification

The phased plan lives in `TODO.md`, which defines milestones **M1–M8** — every reference to
a milestone in this spec resolves there. So does the list of things that can only be
settled on real hardware: the background-location declaration, measured geofence exit
latency, and the One UI questions in §10. Nothing in this document has been verified on a
device yet, so read every number in §9 and every reliability claim in §6.10 as reasoning
from mechanism, not measurement.

Two of those are worth restating here because they can change the design rather than tune
it: the **background-location declaration** (§3.5) is binary and is the single biggest
project risk, and **measured geofence exit latency** (§6.10) is what decides whether the
fallback end conditions are ever needed.
