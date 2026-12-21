# TODO

Phased plan toward the product in `SPEC.md`. Each phase should land as its own PR (or small
stack), fully unit-tested, with `./gradlew test` and `./gradlew lint` green.

Phases map one-to-one onto the milestones `SPEC.md` refers to by letter (M1–M8), so a
reference like "validated at M8" in the spec resolves here. Everything is **Pixel and the
`play` flavor** unless stated; Samsung ships too (goal 5), sequenced after the Pixel
release rather than dropped.

## Phase 0 — Repo scaffold

- [x] `AGENTS.md` (+ `CLAUDE.md` / `GEMINI.md` symlinks), adapted from the sibling
      `mikelward/typelauncher` and `mikelward/simmo` repos.
- [x] `SPEC.md` — the design, renamed from `DESIGN.md` to match the sibling repos'
      convention (`SPEC.md` = product and architecture decisions, `TODO.md` = the plan).
- [x] `TODO.md`, `README.md`, `.gitignore`.
- [x] Claude Code web session hook to provision the Android SDK
      (`.claude/hooks/session-start.sh` + `.claude/settings.json`).
- [x] Gradle + AGP + Compose skeleton, buildable in CI: application ID `app.snoozemo`,
      minSdk 33 (raised to 34 in Phase 2, below), targetSdk 36, `versionCode` derived from
      the `main` commit count.
- [x] Split the core from the UI in the scaffold itself (maintainer, 2026-08-11), starting
      from `SPEC.md` §11's shape: `:app`, `:tile`, `:core`, `:dnd`, `:presence`. The
      requirement is a seam that keeps the core functional, testable, and buildable on its
      own — a Gradle module is the version the build enforces, so it is the default, but
      the modules may be cut differently if that serves the same end better. Prove it by
      building and testing `:core` alone (`./gradlew :core:test`) with no Android
      dependencies pulled in.
      **Landed as a plain Kotlin JVM module** — the Android SDK is not on `:core`'s compile
      classpath at all, so the seam is enforced by the build rather than by discipline, and
      CI runs `:core:test` on its own as the check that keeps it that way.
- [x] Two product flavors, `play` and `direct` (`SPEC.md` §3.4), differing only below
      `PresenceMonitor`. `play` was the default; CI's `assembleRelease` built both on a
      pull request, since a change that compiled in one could break the other. On main
      only `play` was built, by `deploy`'s `bundlePlayRelease`. **`direct` retired
      2026-09-12 (`SPEC.md` §3.4); `play` is now the only flavor and CI builds it alone.**
- [x] CI workflow (`.github/workflows/ci.yml`): build the flavor(s), `:core:test` on
      its own, unit tests with failing-test PR comments, lint. The Roborazzi screenshot job
      lands with the first real UI (Phase 2/4) and the `deploy` job with the release
      plumbing (Phase 6) — an empty screenshot allow-list is only a check nobody reads.
      (Built both flavors until `direct` was retired 2026-09-12; `play` only since.)
- [ ] **Check `AGENTS.md` < 24,000 bytes in CI** (as mikelward/stopdash#932 tracks there): add
      `test "$(wc -c < AGENTS.md)" -lt 24000` to `.github/workflows/ci.yml` on the docs/classify
      path, so `AGENTS.md` cannot silently grow past Antigravity's 24,000-byte rule-file cap.
- [x] Roborazzi screenshot job, now that there is a screen to record (`DebugScreen`, Phase 2).
      Eight snapshots — every state the screen can be in, light and dark, including the two
      *unread* states, since what this screen must never do is answer a question it hasn't
      asked the platform yet. Recording is opt-in via `-Proborazzi.test.record`, so
      `./gradlew test` still runs them as ordinary render-and-assert tests rather than
      rewriting the committed PNGs on every machine.
- [x] Copy the sibling repos' diff-comment upsert as it
      stands *now*, not as it was: all four repos post through `gh api`, which exits
      non-zero on both an HTTP error and an unparsable body, so the lookup needs no
      hand-rolled status test. Two rules carry over regardless of transport. The lookup
      must **skip, not guess** — failing it open posts a duplicate comment instead of
      updating the existing one, and every later run duplicates again. And it must
      paginate (`--paginate`), or past 100 issue comments the marker falls off page one
      and produces that same duplicate from a different cause.
- [x] Launcher icon and tile mark — three descending `Z`s, one geometry shared by the tile
      drawable, the launcher foreground, and the monochrome layer, so the shade and the home
      screen show one app. Recorded in both tints by `TileMarkScreenshotTest` at the tile's
      real size, since light-on-dark is the direction that fills in. **Still owed a device:** how
      it masks on a round launcher, and how One UI draws it. **Good enough for now, not
      finished** (maintainer, 2026-08-12): the mark ships as it is and gets another pass
      later, so treat it as the current answer rather than the settled one. What follows is the reasoning
      it was drawn against. The tile icon is **any drawable the app
      supplies** — there is no system catalog to pick from — declared as `android:icon` on
      the `TileService` and swappable at runtime via `Tile.setIcon`. What is fixed is the
      *treatment*: the system tints it per tile state, so only the alpha channel survives
      and the asset is effectively a silhouette.
      - **Draw it for both tints, and check it in both** (maintainer, 2026-08-12). The
        active tile inverts — light background when off, dark when on, matching the system
        Do Not Disturb tile — and the system tints the glyph to contrast with whichever it
        drew. So the same asset is dark-on-light *and* light-on-dark, and the failure mode
        is one-directional: thin strokes and tight counters read cleanly as dark-on-light
        and fill in as light-on-dark. On a 1×1 tile this mark is the whole of the
        armed/inactive signal (`SPEC.md` §4.2), so a glyph that survives only one tint
        loses the state outright.
      - **The placeholder's single `Z` is gone** — three `Z`s, per the maintainer, who
        rejected a two-glyph `Zz` draft on sight (2026-08-12): *"it's zaggy and only has
        two z's, I think it should have 3"*. Both halves of that mattered. The count is
        literal; **zaggy** was the filled-wedge construction — a Z built as two bars and a
        hard diagonal reads as a lightning bolt at 24 dp. The mark is now **stroked with
        round caps and joins**, which reads as handwriting, and it is what makes three
        glyphs fit at all: an even-weight stroke costs less area than a filled wedge, so
        the smallest `z` keeps its counters open under the tint that blooms.
- [x] `docs/PRIVACY.md` backing the hosted privacy policy, plus the Play Data Safety
      answers it has to agree with — "no data collected, no data shared" when this landed,
      since superseded by crash reporting (`SPEC.md` §12; the current answer is the Phase 6
      item below).
      Written from the manifests and the five `SharedPreferences` stores rather than from
      the spec alone, so the "what Snoozemo keeps" table lists what the code actually
      writes and when it is erased. Two things it deliberately does **not** do:
      - **It does not describe the debug log (§4.6)** — *true when this item landed, since
        superseded* (Codex, PR #102). At the time the log wasn't built, and a policy
        describing a feature the app doesn't have is inaccurate in the direction that costs
        trust; the gate was Phase 5's "must describe what the log carries **before** the
        sharing surface ships". Both have since happened: the sharing surface is in, and
        `docs/PRIVACY.md` has a complete `The debug log` section. Nothing here blocks
        hosting the policy.
      - **It is not published by this commit.** Hosting it, and the Play Data Safety form
        it has to agree with, belong to Phase 6's release plumbing — which is the
        *internal-track* release, so both are due before the first build reaches a tester,
        not at some later public launch.
- [ ] Re-verify `docs/PRIVACY.md` against the shipped build before the first release.
      **The manifest half is done** — location and the Wi-Fi read landed in the main
      manifest and background location in `play`'s (2026-08-22), so the earlier note that
      the app declared none of them is stale (Codex, PR #102). What is still ahead of the
      build is behavior: it describes **v1 as specified**, including the departure
      detection that ends a snooze on leaving. That is built and wired (though never yet
      run on a handset). This bullet said "every snooze is duration-only" until the
      2026-08-25 audit. A policy promising less than the app does is the harmful
      direction, so this is the safe one to be wrong in, but what it says Snoozemo keeps
      and does has to match the shipped build on the day it is hosted, not merely
      eventually.

## Phase 1 (M1) — The DND half

Deliberately first and deliberately small: it proves `setAutomaticZenRuleState` actually
silences the device before anything is built on top of it. On Pixel that is a formality;
the point is that every other line of the app is worthless if it isn't true.

- [x] `ZenRuleManager`: create one long-lived `AutomaticZenRule` at first successful
      onboarding, persist its id, never churn it per snooze (`SPEC.md` §5.3). Landed as
      `AndroidZenController` in `:dnd` behind a `ZenController` contract in `:core`; it
      re-checks that the platform still has the rule rather than trusting the persisted id,
      since the user can delete it from Settings.
- [x] API 35+ `AutomaticZenRule.Builder` path with the SDK 33/34 constructor fallback, and
      the 4-arg `Condition` with `SOURCE_USER_ACTION` / `SOURCE_CONTEXT` on API 35+
      (`SPEC.md` §5.4). No `ConditionProviderService` — it is deprecated and unnecessary.
- [x] `ACCESS_NOTIFICATION_POLICY` onboarding: the settings-screen grant flow, plus a
      listener on `ACTION_NOTIFICATION_POLICY_ACCESS_GRANTED_CHANGED` so revocation
      mid-snooze ends the snooze and says why. The decision itself is a pure function in
      `:core` (`PolicyAccessChange`) with tests, since it is the fail-open rule in code.
- [x] Default `ZenPolicy`: `INTERRUPTION_FILTER_PRIORITY` allowing alarms, media, system
      sounds, and repeat callers. Total silence is still to be offered in settings, and is
      never the default.
- [x] Debug arm/release button — no tile, no presence engine, no UI polish.
- [ ] **Still owed: verify on a real Pixel** that the rule silences the device and is
      visible and disableable in Settings (hardware item 3 below). Nothing in this sandbox
      can answer it — there is no emulator, and an emulator could not answer it anyway.
      Until someone runs it, Phase 1 is written but not proven.

## Phase 2 (M2) — Tile, trampoline, notification, cap

- [x] `SnoozeTileService`: `Zz` icon, `Snooze here` / `Snoozing` labels, subtitle countdown,
      `setStateDescription` for TalkBack, arm-on-tap and end-on-tap, long-press to settings
      via `QS_TILE_PREFERENCES` (`SPEC.md` §4.2). Arming with the device locked needed
      `showWhenLocked` on the trampoline (PR #290) — without it a secured keyguard held the
      `startActivityAndCollapse` launch behind unlock, so the tile lit up but nothing armed;
      pending the on-device confirmation in hardware item 18.
- [x] **Tile latency on the tap itself**: `onClick` now paints `qsTile` optimistically —
      state, label and content description flip to the new value immediately, before
      `startActivityAndCollapse` — rather than waiting on `SnoozeTileBridge.refresh()`'s round
      trip through `SnoozeService` and `TileService.requestListeningState()` (maintainer,
      2026-08-23; the fix this entry itself proposed). That request has no delivery guarantee
      and is what was visibly lagging a tap by a second or two. The countdown subtitle is left
      null rather than guessed — this tap has no duration to compute one from — and the later
      `SnoozeTileBridge.refresh()` still corrects everything, including a refused arm/end,
      once the service knows the real outcome. The action/render decision itself is `TileOptimisticPaint`
      (Codex, PR #93), a plain Kotlin type with no `TileService`/`Tile`, covered by
      `TileOptimisticPaintTest` for both starting states — `:tile` carried no test source set before
      this, so that infrastructure is new too.
      `TileService`/`qsTile` themselves aren't practically unit-testable under Robolectric, so
      `onClick`'s actual `qsTile` writes (as opposed to the decision feeding them) are still verified
      by inspection only — needs a real device.
- [x] **Tile latency on a state change with no tap behind it** — the cap firing, `+30 min` or
      `End now` from the ongoing notification, a release from `MainScreen` (maintainer, 2026-08-24:
      *"still not immediately toggling the tile state/appearance when exiting or entering snooze"*).
      Not latency at all, in the end: `SnoozeTileBridge` sent `TileService.requestListeningState()`,
      which the platform documents as applying "only to tiles that have `META_DATA_ACTIVE_TILE`
      defined as true on their `TileService` Manifest declaration, and **will do nothing
      otherwise**". Snoozemo's tile is not an active tile, so all eight refresh call sites were a
      documented no-op and the tile only ever changed when the shade was closed and reopened —
      including while the user was looking at the ongoing notification an inch below it. Declaring
      the tile active would have fixed the push and cost the two things the passive shade-open bind
      buys (`SPEC.md` §4.2): a countdown recomputed from the record every time the shade opens, and
      the zen rule warmed while a tap may be a moment away. So the delivery moved in-process
      instead — `:tile` and `:app` are one process, and a listening `TileService` is a live object
      in it. `TileRepaintRegistry` is the seam: the tile registers in `onStartListening` and drops
      out in `onStopListening`, and `SnoozeTileBridge.refresh()` notifies it after the record is
      written. A tile that is not listening is not on screen, and `onStartListening` re-reads the
      record when it next is, so there is nothing to queue. Covered by `TileRepaintRegistryTest`
      and `SnoozeTileBridgeTest` — the register/notify half is plain Kotlin precisely because
      `TileService` is not testable. **Still owed: a device check** that the repaint lands
      visibly while the shade is open (hardware item below).
- [x] `ArmTrampolineActivity` (`SPEC.md` §6.9): transparent theme, starts the service in
      `onCreate` before any UI, launched via `startActivityAndCollapse(PendingIntent)`.
- [x] Ongoing notification on channel `snooze_active`, `IMPORTANCE_LOW`, with `End now` and
      `+30 min` actions (`SPEC.md` §4.3).
- [x] Let the ongoing notification and the stuck-rule alert bypass Do Not Disturb (`SPEC.md`
      §5.7, maintainer, 2026-08-23). `setBypassDnd(true)` on `snooze_active` and on a third,
      emergency-only channel `snooze_urgent` created for `showStuckRule()` alone — pure code,
      no separate settings prompt, because arming already requires the same
      `ACCESS_NOTIFICATION_POLICY` access the flag needs to take effect. `snooze_ended`
      deliberately does **not** bypass (see the split below). **Still owed: verify on a real
      device** that the flag actually keeps the cards audible/visible through the app's own
      DND — nothing in this sandbox can confirm the platform honors it (hardware item 12
      below).
- [x] **Split the emergency alert onto its own channel, off `snooze_ended`** (Codex, PR #92;
      maintainer, 2026-08-23). `setBypassDnd` is channel-wide, not scoped to Snoozemo's own
      rule, so a bypassing `snooze_ended` would let a routine notice — `showEnded()`'s
      departure/cap card, an interim "couldn't end the snooze, trying again" — sound through
      an unrelated DND source (a Bedtime schedule, another app's rule) that the user chose for
      reasons that have nothing to do with Snoozemo. Only `showStuckRule()` — the sole way back
      from a phone that may still be silenced by Snoozemo's own rule — genuinely needs to
      survive that; it moved to its own `snooze_urgent` channel and everything else stayed on
      `snooze_ended`, non-bypassing. Retires the "Decisions needing review" entry this replaced.
- [x] **Keep the bypass correct however access was granted, and however late a bypassing alert
      posts** (Codex, PR #92, many rounds — the mechanism below is the final state, arrived at
      after several real gaps were found and fixed in getting there; see PR #92's history for the
      iteration). Channel creation runs from `warm()` at app startup, before onboarding can have
      granted `ACCESS_NOTIFICATION_POLICY` — and the platform only honors `setBypassDnd` from a
      caller that currently holds that access, silently keeping `bypassDnd = false` on a channel
      created without it. `SnoozeNotifications.reapplyDndBypassOnce()` re-issues the channels and
      is called from exactly two places, each immediately before it posts: `showOngoing()` and
      `showStuckRule()` — never from `SnoozeService.armWithCap()`, which was tried and consistently
      turned out to sit ahead of a durable write (the record's save, or `beginRelease()`'s release
      obligation) that a process death could lose. Both call sites are safe for the arm-path rule
      because `beginArming()` has already made its zen-state IPC by the time either one runs. The
      guard checks `NotificationManager.isNotificationPolicyAccessGranted` directly — not whether
      `createNotificationChannel` merely avoided throwing, which is a different and weaker signal —
      and is contained the same way every other binder call in this class is, treating a failed
      read as "not granted" so a later attempt retries. Marked done only once access is actually
      confirmed held, so a no-access attempt (a tile tap before the user has ever granted access)
      never permanently satisfies it over channels that were never actually fixed. Covered by
      `SnoozeNotificationsChannelTest`, including the denied-access case Robolectric's shadow can't
      reach on its own (`setNotificationPolicyAccessGranted`).
- [x] **The ongoing card needed `setOnlyAlertOnce`, and didn't have it** (Codex, PR #92; `SPEC.md`
      §4.3). `showOngoing()` reposts on every `ARMED`/`CHECKING` transition, including routine
      presence evidence flip-flopping while a snooze runs — not just the initial arm. Before this
      PR the channel didn't bypass DND, so a repost re-alerting was a latent bug the platform's
      own filter happened to catch; once `snooze_active` started bypassing Snoozemo's own DND, the
      same repost would have genuinely re-sounded or re-vibrated on every presence re-check. Fixed
      with `setOnlyAlertOnce(true)` — only the first post of the card alerts, later ones update
      quietly — and covered by `SnoozeNotificationsChannelTest` asserting
      `Notification.FLAG_ONLY_ALERT_ONCE`.
- [x] `SnoozeController` state machine (IDLE / ARMING / ARMED / CHECKING / RELEASED) as
      plain Kotlin over an injected clock — the unit-test surface for everything that
      follows. Covers the three invariants directly: the cap fires (and can't be made to
      fire early by a stray alarm), `end` is idempotent from any state, and every ambiguous
      presence event resolves toward ending.
- [x] Duration cap: 8 h default, configurable 30 min – 24 h, `AlarmManager
      .setAndAllowWhileIdle`. Armed *before* anything that can throw, and a snooze that
      can't schedule it doesn't arm at all — the alarm **is** the cap, with no in-process
      timer behind it, so arming without it would create a snooze with no time bound
      (flagged by Codex on PR #8).
- [x] Restore an active snooze after reboot: `RECEIVE_BOOT_COMPLETED` and a receiver that
      re-arms the cap alarm from the record and restarts the service (`SPEC.md` §8.1, §8.3).
      The alarm is re-armed in the receiver, before and independently of the service start,
      so the cap lands even if starting the service is refused (flagged by Codex on PR #8). A boot
      that *can't* reschedule the cap ends the snooze instead of restoring it — restoring would
      re-assert the rule with no guaranteed exit, which is the one state `SPEC.md` §7 forbids.
- [x] Fail open on a release that finds nothing left to release. A failed release keeps the record
      so the next cap check or tap retries — but only where a rule still exists. Policy access
      revoked deletes the app's rules, so retrying would fail identically forever and the record
      would strand the app showing `Snoozing` over a ringing phone, never keeping `SPEC.md` §8.2's
      promise (flagged by Codex on PR #8). `ZenFailure.nothingLeftToRelease` draws the line.
- [x] Request `POST_NOTIFICATIONS` at runtime. Declaring it grants nothing since Android 13,
      so without the request every degraded-mode and failure message was dropped by the
      system — the app failed silently by default (flagged by Codex on PR #8). Asked from
      the app screen **and from the trampoline**: the tile can be added straight from the
      Quick Settings editor, so a tile-first user may never open the app, and with the tile
      running 1×1 that user would have an armed snooze with no visible state anywhere. The
      trampoline is the one place that path passes through; the request is queued behind the
      service start so it never delays the arm, and skipped on the lock screen.
- [x] Keep the tile's intents **explicit** (`ComponentName` by string, since `:app` depends on
      `:tile` and not the reverse). The implicit `Intent(action).setPackage(…)` they started as
      forced the trampoline to stay `exported`, which let any app on the phone silence it — and the
      end intent resolved to nothing at all, since the service has no `<intent-filter>` to match
      (found while addressing the export finding on PR #8).
- [ ] **The policy-access watch has a gap, and the fix needs a device.** The receiver is
      registered dynamically because `ACTION_NOTIFICATION_POLICY_ACCESS_GRANTED_CHANGED` is
      not on the manifest-receiver exemption list, so it lives only as long as
      `SnoozeService` — and an ordinary started service can be stopped in the background
      (flagged by Codex on PR #8). Every non-arm wake-up now reconciles, and `MainActivity`
      reconciles on open, so the window closes on the next event; but between them the tile
      and notification can claim a snooze the platform already dropped. Note the harm is a
      **stale claim, not a silent phone** — revoking access deletes the app's rule, so the
      phone rings. Verify on a device whether a manifest receiver gets this broadcast at all
      before designing anything heavier; if not, the options are a foreground service in the
      `play` flavor (which `SPEC.md` §3 deliberately avoids) or living with reconciliation.
- [x] One owner for "is a snooze running". The Phase 1 debug screen kept its own
      `DebugSnoozeFlag` and drove the zen rule directly, which was harmless until the tile's
      long-press landed on that same screen: its End button then turned DND off while leaving
      the record, cap alarm, service, tile and notification intact, and the next sticky
      recreation re-asserted the rule with no user action behind it (flagged by Codex on
      PR #8). The screen now reads `ActiveSnoozeStore` and routes arm/end through
      `SnoozeService`; `DebugSnoozeFlag` is deleted.
- [x] Warm the zen rule id at process start and when the tile starts listening, so a
      cold-process tile tap doesn't wait on a `SharedPreferences` disk read immediately before
      `STATE_TRUE` (flagged by Codex on PR #8). `SnoozemoApplication` finally does the warming
      its own comment promised since Phase 0.
- [x] Always leave a successor for a spent cap alarm. It is one-shot, so a release the platform
      refused, or a record that wouldn't erase, would be revisited by nothing (flagged by Codex
      on PR #8). Restoring also re-arms the cap from the record unconditionally — the alarm
      firing is one of the things that starts the service, so a restore that trusted it could
      re-assert the rule with no exit behind it.
- [x] Never depend on `startService` succeeding for the cap. The cap alarm is one-shot and
      has already fired by the time its receiver runs, so a refused service start there is
      the loss of the snooze's last exit, not a lost wake-up (flagged by Codex on PR #8 —
      correcting a comment of ours that claimed the opposite). `CapAlarmReceiver` now
      releases the rule itself when the service can't be started, and reschedules a short
      retry if even that is refused.
- [ ] **User-facing copy is provisionally approved and wants a second pass** (maintainer,
      2026-08-11): "strings seem ok … I'll tweak them to be shorter later". Three were
      already shortened on their read — `Couldn't start the snooze` now covers every reason
      an arm didn't take (which internal step gave way is a debug-log fact, not something a
      notification should name), `Couldn't resume snoozing` replaced a sentence about time
      limits and restarts, and `Snooze ended — it couldn't be saved` was deleted for being
      unparseable outside the code. The rest ship as they are.
      - **Named for the next pass** (maintainer, 2026-08-12): `Snooze ended — Snoozemo can't keep
        it going` is too long and wants shortening, and where the *initial* snooze is what failed
        the message should read more like `Can't snooze`. Worth separating the two cases while
        rewording, since one message currently has to cover both: a snooze that ran and then lost
        the capability, and one that never got going at all. The arm-failure path already has its
        own string (`Couldn't snooze`) — the question is whether the tense is right and whether
        the ended-message ever fires early enough to be describing an arm.
- [x] `endSnooze(reason)` as the single idempotent exit path, and the one-shot ended
      notification that names the reason (`SPEC.md` §4.5).
- [x] **Fix the access flow — the status line has to be the thing you tap** (maintainer,
      2026-08-12). `Snoozemo needs Do Not Disturb access` read like an action and wasn't one; the
      only live target was a separate `Grant access` button, so tapping the sentence that named the
      problem did nothing. **Landed** as one tappable row per capability — name, state, and what the
      tap does — with the whole row as the target, and the flow gone over end to end rather than
      that one line patched. Recorded in `SPEC.md` §5.2.
      - **It is not a runtime permission**, which was part of why the old shape was confusing:
        Do Not Disturb access is a Settings toggle reached with
        `ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS`, so the user leaves the app, flips it, and
        comes back — there is no *system* result callback (`SPEC.md` §5.2). (Superseded in part,
        2026-09-14: `Allow` now shows a short in-app help dialog *before* that Settings screen,
        explaining that the user must scroll to Snoozemo there and turn it on — the toggle itself is
        still the Settings screen with no callback.) What the app *does* own is noticing the return:
        the service reconciles on every non-arm wake-up and the screen reconciles on open, so the
        state updates by itself once they are back.
      - **`POST_NOTIFICATIONS` is the one that really is a runtime prompt**, and the two sit next
        to each other on the same screen looking alike. Each row now carries an action line in the
        same position — `Opens Settings` or `Tap to allow` — so the difference is stated rather
        than left to be discovered by tapping.
      - **The third state is the one that made this more than a layout change.** The system shows
        the notification prompt at most twice and then silently ignores every request, so a row
        that always asked would be a *new* dead tap in place of the old one. `NotificationPermission`
        in `:core` decides between the three, and needs a persisted "has a denial ever landed" flag
        to do it: `shouldShowRequestPermissionRationale` reads `false` both before the first denial
        and after the last. A **denial**, not a request — a dialog dismissed without an answer costs
        nothing, so counting launches would strand a user who pressed back once (Codex, PR #18). The
        trampoline records it too — the two prompts belong to the app, not to each surface, and a
        tile-first user can be through both without opening the screen.
      - Covers the tile-first path too: a user who added the tile from the Quick Settings editor
        may reach this screen only after a failed arm, so it is as much a repair surface as an
        onboarding one.
      - Still owed a device: whether `ACTION_APP_NOTIFICATION_SETTINGS` lands where expected on
        Pixel and One UI, and how the rows read at the user's font scale.
      - **The app screen no longer asks for notifications by itself** — the row's `Tap to allow` is
        the affordance, and the automatic request was actively hostile once the row existed: tap the
        granted row, switch notifications off in Settings, come back, and the screen asked to turn
        them back on over a choice just made deliberately (Codex, PR #18). The tile trampoline still
        asks on its own, and must — a Quick-Settings-editor user may never open the screen, and for
        them a denied permission is an armed snooze with no visible state anywhere. Reversible, but
        reversing it needs a way to tell onboarding from a return-from-Settings.
      - **Known gap, deliberately left open: an install whose prompts were already exhausted before
        the flag existed** reads as never-denied forever, so its notifications row offers a prompt
        that never appears — the dead tap this item exists to remove, on the one install that
        cannot report it. Costs nothing today (the app is unreleased, so only a dev build can be in
        that state) and a reinstall clears it. Two candidate signals were considered and neither can
        be settled here: inferring from whether the request paused the caller (an auto-denied
        request may still start and finish the permission controller, so the inference is unsound —
        Codex, PR #18, after a first attempt shipped it), and reading the raw
        `onRequestPermissionsResult` arrays, where an **empty** array is the documented signal for a
        dismissed dialog as against a real answer — but `ActivityResultContracts.RequestPermission`
        collapses both to `false`, so it needs the deprecated API. **Pick one on hardware**, by
        denying twice and then watching what a further request does.
        - **A managed device reaches the same dead end by a different route** (Codex, PR #18): where
          an administrator policy fixes `POST_NOTIFICATIONS` to denied, there is no rationale and no
          stored denial on a *fresh* install either, so the row offers a prompt the platform will
          never show. Same gap, same absent remedy — `getPermissionFlags` needs a signature
          permission and `DevicePolicyManager.getPermissionGrantState` needs to be the admin, so an
          ordinary app cannot read either. Worth re-checking if Snoozemo is ever aimed at managed
          fleets; until then it shares whatever fix the item above gets.
- [x] **Offer to add the tile from the app screen.** `requestAddTileService` behind a third setup
      row, shown only while the tile is missing. `TilePresenceStore` in `:tile` keeps the answer,
      written from `onTileAdded` / `onTileRemoved` and from the request's own result — the three
      moments the platform volunteers it, since nothing can be *asked* whether the tile is there.
      - **Not an automatic prompt during onboarding, which is what this item originally said**
        (autopilot, 2026-08-13). The row is the same shape the access flow just took, Google's own
        guidance is to call `requestAddTileService` in response to a user action rather than on
        launch, and PR #18 had already removed an unprompted dialog for behaving exactly this way.
        Reversible — one call at the end of the post-first-frame read — and worth the maintainer's
        eye, since "asked once, never again" was their wording.
      - The default is **added**, so the row does not flash on every launch before the store is
        read; the store's own default is **missing**, so a fresh install is offered the tile. The
        two disagree deliberately: the transient wrong answer should be the invisible one, and the
        durable wrong answer should be the one that offers rather than hides.
- [x] **Keep the app screen out from under the system bars, and make each row offer a verb**
      (maintainer, 2026-08-13). Reported as the screen appearing behind the status bar and cutout —
      which it was: nothing declared edge to edge and nothing padded for insets, and every window
      is drawn edge to edge whatever it asks for from targetSdk 35 onward. **Landed** as
      `enableEdgeToEdge()` plus `safeDrawingPadding()` outside the scroll, with the trampoline's
      transparent theme re-parented so it follows dark mode too, and the setup rows reshaped in the
      same pass (`SPEC.md` §5.2, §11).
      - **Prior art followed rather than invented**: the sibling Simmo repo's `applyEdgeToEdgeForThemeMode`
        + per-screen `safeDrawingPadding()`, and its `GrantRow` — label block, then either a button
        or nothing. Simmo passes an explicit `SystemBarStyle` because its theme can be pinned Light
        or Dark against the system setting; Snoozemo's follows the system, so the default `auto`
        styling cannot disagree with what the app draws and the helper is not needed here.
      - **`safeDrawing`, not `systemBars`, and outside the scroll.** A cutout on a rotated phone
        takes a side inset the bars alone do not describe; inside the scroll the padding would move
        with the content and let a row slide under the status bar mid-scroll.
      - **The rows now carry `Grant` / `Allow` / `Add`, and nothing once the capability is in
        place.** Reverses two entries under *Decisions needing review* below — the granted rows
        stay tappable, and the `Opens Settings` / `Tap to allow` copy — both of which the
        maintainer asked for directly. (Superseded 2026-08-24: `Grant` is gone too — see
        `SPEC.md` §5.2.)
      - **Robolectric reports no insets**, so the tests dispatch a set onto the content view: with
        zero insets, a screen that handles them and one that ignores them render identically, and
        the snapshots would have kept passing through the reported bug. `EdgeToEdgeScreenshotTest`
        is in the CI allow-list.
      - Still owed a device: how the rows read at a large font scale with a button beside them, and
        whether a punch-hole cutout in landscape leaves the first row where the test says it does.
- [x] **The app screen keeps a snooze button, and the screen leads with the tile** (maintainer,
      2026-08-13: *"we should have a main view that has a snooze button but … we should strongly
      encourage using the tile"*, then *"dismiss forever from main is fine, always have it in
      settings"*). The question was whether the tile is the *only* arm path at release — the
      screen's `Snooze` / `End snooze` is marked Phase 1 scaffolding that "never reaches a release"
      and nothing was scheduled to replace it. **This revises a decision the spec already stated**
      (§4.2's "the tile is the arm affordance") rather than filling a gap, so §4.2 carries the
      revision beside the original line (Codex, PR #22). Only the tile reaches the trampoline *to
      arm*; the notification actions reach it too, but only to end or extend a running snooze.
      - **Landed**: a dismissible banner leading with the tile, above a permanent tile row.
        Dismissal is forever and is not re-raised when the tile is removed; the row is what makes
        that safe, and it becomes a statement rather than an offer once the tile is there.
      - Still to do: **promote the debug arm/end controls to real ones** — real copy through the
        propose-in-chat step, and no longer deleted when the debug screen is.
      - `Don't ask again` rather than `Not now`, since the dismissal is permanent and "not now"
        promises a return that never comes (Codex, PR #22). Landed first as `Don't show again`
        without the propose-copy step and flagged; **the maintainer approved the shorter form**
        (2026-08-13), which is also the more common idiom for a dismissal that sticks.
      - **The permanent tile row stays visible while the banner is showing** (autopilot,
        2026-08-13, after the maintainer had no preference). The two do overlap — both offer to
        add the tile — but hiding the row is what the banner's own justification rules out:
        dismissal is forever precisely *because* the row outlives it. Hide the row and the
        banner's `Don't ask again` becomes a promise the screen cannot keep, since a user who
        dismisses before adding the tile would be left with no route at all until the banner
        logic happened to bring one back. Cheap to revisit if the doubled offer looks noisy on a
        real screen — it is a single `if` — but the ordering matters: any change here has to
        answer the permanence question first.
      - "Always have it in settings" is a row on the main screen for now, because there is no
        settings screen yet. When one lands, that row is what moves into it.
- [x] Real anchor capture on the arm path — landed with the Phase 3 capture item below
      (2026-08-22). The snooze *arms* honestly duration-only, by an explicit mode at the one
      call site; the monitor has since landed and consumes what was captured, raising the mode
      when capture completes.
- [x] **minSdk 34** (maintainer, 2026-08-11). The tile's `startActivityAndCollapse` needed the
      deprecated `Intent` overload on API 33; raising the floor deleted the version branch and the
      lint suppression together, so the arm path is a single code path again. Reasoning recorded in
      `SPEC.md` §11.
      - [x] **Raised again, to minSdk 35** (maintainer, 2026-08-23, PR #88). The Filters row's
        `Settings.ACTION_AUTOMATIC_ZEN_RULE_SETTINGS` needs Modes UI, an Android 15+ AOSP feature
        flag with no lower-API equivalent that reaches the same per-rule screen — unlike the 33→34
        move, there was no version-branch alternative to delete, only Android 14 devices to drop.
        Reasoning recorded in `SPEC.md` §11.
- [ ] Verify what the tile looks like in the **compact/collapsed** Quick Settings panel on Pixel
      and One UI. Some presentations show the icon only — no label, no subtitle — so the glyph has
      to carry the meaning alone. Widens the §10 question about whether `Tile.setSubtitle` renders
      at all. **No longer blocking:** the maintainer settled the direction (2026-08-11) — they run
      the tile as **1×1**, so icon-only is the expected presentation, the notification carries the
      status, and nothing load-bearing goes on the tile (`SPEC.md` §4.2). What is left is a polish
      check plus one real design consequence: the icon has to carry armed-vs-inactive on its own,
      with no label beside it, which is an input to the Phase 0 tile-mark item.
- [x] Persist `ActiveSnooze` on every transition, so process death is recoverable. Landed on
      `SharedPreferences` rather than DataStore, deliberately: it is read on the arm path and at
      every service start, and must not cost a coroutine or a disk wait at tap time. Settings,
      which are neither hot nor on that path, still go to DataStore when they land.
- [x] **Move the policy-access listener off the activity** (flagged by Codex on PR #5) — it now
      lives on `SnoozeService` for as long as a snooze runs.
- [ ] ~~Move the policy-access listener off the activity~~ (superseded by the line above).
      Phase 1 registers `ACTION_NOTIFICATION_POLICY_ACCESS_GRANTED_CHANGED` in
      `onStart`/`onStop`, so access revoked while the app is backgrounded mid-snooze isn't
      noticed until the user reopens it — the state reconciles on return, but "ends the
      snooze and says why" (`SPEC.md` §8.2) needs to happen when it happens, not when
      someone looks. It belongs on the service that owns the running snooze, which is what
      this phase builds; an activity is structurally the wrong host for it, and process
      death would defeat an `Application`-scoped receiver anyway.

## Phase 3 (M3) — Presence: the `play` flavor

- [x] **Declare the location permissions** (approved by the maintainer, 2026-08-22, for
      sideload testing): fine + coarse and `ACCESS_WIFI_STATE` in the shared manifest,
      `ACCESS_BACKGROUND_LOCATION` in the `play` flavor's alone, pinned in both directions
      by `DeclaredPermissionsTest`, which runs per flavor variant. It pinned `INTERNET`'s
      absence too when this landed; since crash reporting (`SPEC.md` §12) it pins the split
      instead — `INTERNET` present on `play`, absent on `direct`. The `direct` flavor's foreground-service declarations wait for Phase 7's
      service; the in-app prompt and prominent disclosure are Phase 6's items and need copy.
- [ ] `PresenceMonitor` interface and `GeofencePresenceMonitor`, with everything above the
      interface flavor-agnostic (`SPEC.md` §6.1).
      **Both are built and wired** (audited 2026-08-25): the interface lives in `:core`, the
      `play` flavor implements it with `GeofencePresenceMonitor` and the `direct` flavor with
      `DurationOnlyPresenceMonitor`, and `SnoozeService` starts the monitor on arm and on
      restore, collects its reports, clamps the claimed mode to `supportedModes`, and stops it
      with the snooze. What keeps the box open is code, not just verification: the degradation
      *cause* stopping at the controller (needs approved copy **and** the plumbing to carry the
      cause to it) — plus the on-device verification the whole item is gated on. The
      mode-changed listener that re-registers the fence promptly when location services return
      has since landed (below), closing the recovery half, and so has the §6.7 significant-motion
      trigger — with the resting cadence it pairs with now settled as the backstop's on `play`
      (`SPEC.md` §6.7), so that item is closed too.
      - [x] **The departure-arithmetic, Wi-Fi-association and geofence-timing log records**
        — the piece the Phase 3 debug-log item deferred here, found undelivered by the
        PR #232 audit (Codex, PR #232). **Not the wake-up *source*, which is recorded**
        for all three (`geofence exit observed`, `PlatformWifiWatch`'s two loss lines, the
        backstop's resting-probe line); naming the whole source half as missing was a
        drafting error here and would send a contributor to duplicate existing logs.

        **The departure arithmetic landed with PR #233**, not with this entry, and the
        text below describing it as missing was stale from then until PR #245 — exactly
        the drafting error the paragraph above warns about, made a second time.
        `DepartureObservation.logSummary` writes distance, accuracy, uncertainty, margin,
        radius, verdict and the matched rule, and `Presence.kt` calls it for every
        observation. What PR #245 delivered is the rest: the geofence crossing time
        **and its absence**, the anchor's network turning *present*, and the wait before
        each checking fix. All three choices are pure functions with JVM tests, because
        each is written from an Android callback no unit test can reach.

        The original statement of what it owed, kept because each clause is why the
        corresponding line reads as it does: the
        exit's platform crossing time against its delivery time — and **whether that
        crossing time existed at all**, which is the part a naive subtraction gets wrong
        (Codex, PR #232). `GeofenceTransitionReceiver` reads
        `triggeringLocation.elapsedRealtimeNanos` where the platform offers one and falls
        back to `SystemClock.elapsedRealtime()` where it does not, so subtracting delivery
        from that value reports **≈0 lag for exactly the events that carried no timing**,
        clearing case (2) on the evidence it most lacks. Record the absence as an absence; for **every delivered fix the
        departure test considers** — the resting probe's as well as the burst's,
        since `settleSanity` feeds the same `FixArrived` — its accuracy and the
        distance the test measured **plus the verdict** — whether the accuracy gate
        passed and which confirmation rule matched, which is the half of `SPEC.md`
        §4.6's promise that explains *why* a fix did or did not end the snooze, and
        the half a literal reading of "accuracy and distance" would drop; **the
        anchor Wi-Fi turning present**, which nothing records today (loss already
        is, with its provenance — `PlatformWifiWatch.emit` writes "absence
        confirmed" or "could not tell, failing open to gone" — but re-association
        is silent, so a trace cannot say whether the suppressor was holding);
        and
        **the wait preceding each
        request, recorded where the request is scheduled or issued** — `CheckingFixes.settle`
        calls `cadence.onFixDelivered()` before `scheduleNext()`, so a spacing read at
        delivery always says 30 s and erases the backoff it exists to show.
        All of it is inside the §4.6 floor already, so no policy question and no widening
        of `docs/PRIVACY.md`. See the departure-latency entry for what each number
        diagnoses.

        **What each shipped as** (PR #245): `geofenceExitDeliveryNote` returns either a
        lag or the sentence that no crossing time was attached, so there is no single
        field left downstream to subtract from by mistake; `anchorWifiTraceLine` covers
        all four Wi-Fi cases in one pure mapping — the two losses it already had, and the
        two presences it did not — which also made the two existing loss lines testable
        for the first time; and the spacing is read in `scheduleNext`, where the wait
        is decided, rather than at delivery where the cadence has already forgiven the
        backoff and every reading says 30 s — but written when the wait ends, so the line
        reports a request that started rather than promising one a queued pause cancelled
        (Codex).
      - [x] **The engine above the interface**: `Presence`, a pure state machine in `:core` over
        (state, signal, anchor). Owns escalation and de-escalation, the §6.7 duty cycle, the
        degraded-tracking report, and the §6.6 grace period. Landed with `PresenceTest` (37),
        written as sequences rather than single calls — a router rebooting, a provider emitting
        junk for ten minutes, an alarm arriving after the reason for it went away.
      - [x] `GeofencePresenceMonitor` itself: registration, the exit callback, and the
        recoverable/fatal split at the platform boundary — a degraded *level* on the
        `PresenceUpdate` versus a `CapabilityLost` event, which is the one distinction the monitor
        must never get wrong (`SPEC.md` §6.1). Needs a handset to verify.
        **Landed as the first slice** (2026-08-22): the fence registers with a mutable
        PendingIntent at a non-exported receiver, exits cross `GeofenceSignalBridge` into the
        shared `PresenceFeed`, and every refusal classifies through
        `GeofenceRegistrationFailure` (only `GEOFENCE_NOT_AVAILABLE` degrades; the permission
        codes and everything unclassified fail open). The `direct` flavor compiles against a
        `DurationOnlyPresenceMonitor` behind the same `defaultPresenceMonitor` seam.
        **Second slice landed** (2026-08-22): the confirming fixes — `CheckingFixes` one-shot
        `getCurrentLocation` requests, started and stopped by the engine's own duty, paced by
        `CheckingCadence` (30 s per §6.6's gap, backing off after three unanswered requests —
        5 min then, 2.5 min since 2026-10-05). One-shots rather than §6.5's continuous request, deliberately: that request
        belongs to the `direct` flavor's Phase 7 foreground service, and a background app gets
        continuous location throttled to nothing — §6.10's design takes one fix per
        confirmation step instead. `SANITY` duty mapped to nothing when this slice landed; the
        §6.10 periodic backstop has since arrived and drives the resting fix — at its own
        30-minute cadence, not §6.7's 10-minute one, which is still unscheduled (see the
        duty-cycle item below).
        **Third slice landed** (2026-08-22): the service wiring. `SnoozeService` starts
        `defaultPresenceMonitor` with the captured anchor once the arm completes (and again on
        restore — the presence analog of re-asserting the rule), collects every report into
        `SnoozeController.onPresenceUpdate`, and stops the watch with the snooze. The mode's
        warrant moved with it: `PresenceMonitor.supports(anchor)` states the most capable mode
        the running machinery can honestly claim, and the controller clamps every mode to that
        ceiling (`SPEC.md` §6.1) — so a fenced anchor is genuinely `FULL` now, an SSID-only one
        stays a timer until the Wi-Fi watch lands, and the `direct` flavor stays duration-only
        by its own monitor's answer.
        **Restore-from-wake landed with it** (sharpened by Codex on PR #73: with no foreground
        service the process dies routinely mid-snooze, so the geofence broadcast restarting a
        dead process is the field's *common* case, and a dropped exit is a departure never
        confirmed). The bridge is a one-slot mailbox: an undeliverable observation is held —
        coalesced by rank, an exit never displaced by an availability report — the
        app-installed wake-up starts `SnoozeService.restore` (a refused start arms a 60 s
        check-in alarm as the durable retry), and every attach of a restored monitor delivers
        the held observation, so a death mid-confirmation re-runs the check rather than losing
        it. The engine's arm-time evidence seed — now passed through `start` by the caller,
        derived from the record's stored clock frame — is what retires the slot for every
        later snooze. The geofence itself is durable by design: `awaitClose` releases only
        in-process resources, and the fence comes down solely in `stop()`, when the snooze
        actually ends — a background-limits service destroy leaves it watching. **Re-registering the fence promptly when
        location services come back on has landed** (Codex, PR #70:
        `GEOFENCE_NOT_AVAILABLE` at registration reports the §8.4 degradation correctly but
        nothing watched for the recovery). It was already *bounded* by the backstop — every
        restore re-registers, so the periodic wake healed an outage in roughly its cadence
        rather than leaving the snooze degraded to the cap — and promptness was the remaining
        value. `LocationModeWatch` (the lifecycle, over a `LocationModeRegistrar` seam) plus
        `PlatformLocationModeWatch` (the `MODE_CHANGED_ACTION` receiver, which also answers the live
        setting) now poke exactly what a
        warm backstop wake pokes — re-register the fence, take one resting fix — the moment the
        setting comes back on. The fence goes **unconditionally**, not gated on the
        registration level the way `RepairPoke` is (Codex, PR #139, second pass): that gate's
        premise is a live outage, which has provably ended here, and the case it hid is real —
        a `GEOFENCE_NOT_AVAILABLE` broadcast sets only the *services* level, so a fence the
        platform had stopped monitoring stayed unregistered until a backstop restore rebuilt
        it. Plus plus an immediate retry of a *running* burst, which the
        resting probe cannot cover (Codex, PR #139): an outage that begins during a
        departure check leaves the duty `ACTIVE`, where the probe is a declared no-op and
        three `ServicesOff` answers have already dropped the cadence to the backoff, so
        without it the one snooze that most needs answering would get nothing from the
        broadcast at all. `CheckingCadence.onPlatformRecovered` forgives a backoff the
        outage earned — the bound still applies from the recovery on, if the provider goes
        on failing — and `CheckingFixes.retryNow` asks now, leaving a request already in
        flight alone so one moment never spends two requests. Reconciled from the monitor's own `send`, the one choke point
        every platform level passes through, so it is armed while and only while there is an
        outage to recover from, and a healthy snooze registers nothing. **The broadcast is not
        sticky, so registering is not enough** (Codex, PR #139, third pass): an outage reported
        late — a `GEOFENCE_NOT_AVAILABLE` observation arriving after the user already fixed the
        setting is the ordinary case — leaves a mode change that has already happened and will
        never be re-delivered. The watch therefore samples `isLocationEnabled` once immediately
        after the handle is installed and treats "already on" exactly as it treats a broadcast.
        Registering *first* is what makes that a closed window rather than a smaller one, the
        same order and the same reason as `PlatformWifiWatch`'s initial read. It **decides nothing
        new**, deliberately: a successful re-registration still clears the registration level and
        only a delivered fix clears services-off, so a spurious firing costs one registration and
        one fix request and can never promote a snooze on nothing. Both classes live in
        `:presence`'s shared source set, like `MotionTrigger`, so Phase 7's `direct` monitor gets
        them without a second implementation.
        **The limit is the motion trigger's, and for the same underlying reason**:
        `MODE_CHANGED_ACTION` is an implicit broadcast and is *not* on the API 26+ exemption list
        (checked against the platform's own list, 2026-08-30), so there is no manifest form of it
        and nothing delivers it to a dead process. On `play` the watch therefore lives as long as
        the service does — covering the window where the app is actually running when the outage
        ends, which is the arm-with-location-off case and the user who reaches for the setting on
        the strength of the notification — and the backstop still covers the rest. On `direct`,
        Phase 7's foreground service makes it cover the whole snooze. Tests:
        `LocationModeWatchTest` (19) over a manual registrar, plus the burst half in
        `CheckingCadenceTest` and `CheckingFixesTest`; `SPEC.md` §6.10 records the
        decision. The recovery callback itself has no unit test — it lives inside
        `callbackFlow` and needs Android and Play Services, the same reason
        `CapabilityLossStore` is untested; only its pure helpers are reachable from
        `GeofencePresenceMonitorTest`.
      - **Two follow-ups this slice deliberately did not take, both recorded rather than
        guessed.**
        - **A snooze on the anchor's Wi-Fi still reports degraded after an outage ends, for up
          to the backstop's cadence** (Codex, PR #139, second pass). The duty is `NONE` there,
          so no fix is taken and the services level — which by design clears only on a
          delivered fix — stands. Codex asked for a one-shot fix that ignores the suppressor;
          declined, because `Presence.fixArrived` runs the §6.6 test on every fix whatever the
          association says, and §6.6's unambiguous shortcut ends a snooze on a *single* reading
          beyond radius + 500 m — so on a network spanning more ground than the anchor's radius
          a fix taken only to tidy a label could end the snooze outright. Over-reporting
          degradation is the safe direction; ending a snooze to correct the label is not. If the
          maintainer wants the label prompt too, the cheap version is a narrower one: clear the
          services level on the mode broadcast **only** when its origin was
          `CheckingFixes.onServicesOff`, which reads the identical `isLocationEnabled` the
          broadcast does — same proof, no fix, no D4 exception — and keep waiting for a fix when
          the origin was `GeofenceObservation.Unavailable`, where "location is on" says nothing
          about whether geofencing is.
        - **A Wi-Fi-only anchor could strand the registration level permanently.** Pre-existing,
          not introduced there; **fixed 2026-09-09**. `deliver`'s recovery branch set
          `registrationDegradation = LOCATION_SERVICES_OFF` and called `repairOnRecovery()` on
          the fix that clears services-off, but `registerFence` early-returns for an anchor with
          no usable fix, so nothing ever cleared what it had just set and the snooze reported
          degraded until a restore rebuilt the monitor — principle 2's failure, since the card
          named a subsystem that anchor never used. The mark-suspect is now gated on
          `marksFenceSuspect(anchor)`; clearing services-off is unchanged, being about the
          platform rather than this anchor. Named as a pure predicate rather than written inline
          because the branch lives in a `callbackFlow` closure no test can reach, and pinned in
          both directions plus against `grantPokeSteps`, which already asked the same question
          the same way. Also still to come is
        the on-device verification the whole item is gated on. The grace alarm for
        `graceDeadlineMs` landed with the Wi-Fi suppressor slice.
      - [x] **The grace deadline has to survive process death** (Codex, PR #31, re-flagged and
        partly mitigated on PR #77). `PresenceState` is in-memory only; a service killed after
        arming the five-minute grace alarm came back with no deadline, so the alarm's signal was
        ignored and the snooze ran to the cap — the silence the grace period exists to bound.
        PR #77's `PlatformWifiWatch` fix for the "started already disconnected" gap bounded the
        worst case for a Wi-Fi-only anchor: a cold restore explicitly re-reads the current
        association on registration, so a restore that lands still off the anchor's network
        re-delivers `AnchorWifiLost` — which, with no deadline remembered, re-armed a *fresh*
        five-minute grace from the restore moment rather than resuming the original one.
        **Landed** (maintainer, 2026-08-23): `GraceDeadlineStore` (new, `presence/.../geofence`)
        persists the deadline as a wall-clock instant whenever `GeofencePresenceMonitor` reconciles
        the platform alarm, and `PresenceFeed` gained an optional seed so a restore reads it back
        *before* the bridge's mailbox replay or the Wi-Fi watch's redelivery lands — both already
        do the right thing once the state isn't lying about being fresh: a `GraceElapsed` the
        mailbox held while the process was dead now correctly ends the snooze instead of being read
        as a stale alarm, and `Presence.graceFrom`'s `state.graceDeadlineMs ?: graceFrom(...)`
        preserves the resumed deadline instead of overwriting it with a new one. No new
        signal-delivery code was needed — the fix is entirely in what the fresh state believes at
        construction. The platform alarm is also explicitly re-armed on a restore that found a
        persisted deadline, closing the reboot gap (`AlarmManager` entries don't survive one).
        **Deliberately without `ActiveSnooze.bootReference`'s dual-frame defense** against a
        backwards clock change, unlike this note's own earlier suggestion to mirror it — wall time
        alone is stored, so the frame conversion is identical whether zero or several reboots
        happened since. The cap has nothing above it and needs that defense; the grace deadline is
        a soft mechanism the cap already backstops regardless, so a wound-back clock can make grace
        run long but never longer than the cap. Tests: `PresenceFeedTest` (the seed is honored, and
        a live redelivery doesn't overwrite it) and `GraceDeadlineStoreTest` (the frame arithmetic,
        including across a simulated reboot and an already-overdue restore).
        **Two ordering/identity gaps in the first pass, both caught by Codex on the PR and fixed
        before merge**: the save had to happen *before* `GraceAlarm.reconcile`, not after — a
        process death in between left a real armed alarm with a store that still said null, the
        same failure mode this item exists to close, just narrowed to one line's width. And the
        store needed the same identity check `ActiveSnooze.startedAt` already gives the record
        itself: a snooze that ends *during* grace and dies before `stop()`'s clear runs left a
        leftover deadline that a completely unrelated, later snooze would otherwise inherit and
        could end early. `GraceDeadlineStore` now keys entries to the arm moment
        (`PresenceFeed`'s own seed) and ignores a mismatch.
        **A second Codex pass on the same head found three more, all fixed before merge**: (1)
        clearing the store the instant `feed.accept` produced `Departed` was itself the bug this
        item exists to close, just moved — `send` only *queues* the event, so a process death
        before the collector actually ends the snooze and erases the record found no deadline to
        make sense of the bridge's still-retained `GraceElapsed` replay; skipped now whenever the
        event is `Departed`, leaving `stop()` as the sole clearer once the end is confirmed. (2) the
        arm-moment identity used `sinceElapsedRealtimeMs` translated through the same wall-clock
        arithmetic as the deadline — stable within one process, but the same snooze could compare
        unequal to itself after a reboot or a mid-snooze clock-change restatement, since both shift
        that translation. `PresenceMonitor.start` gained an `armedAtEpochMs` parameter —
        `ActiveSnooze.startedAt`, compared directly with no arithmetic of its own, the one value the
        record itself already trusts as identity for the same reason (`retryStillApplies`). (3) the
        deadline's save and the alarm's reconcile ran outside `feedLock`, so two `deliver` calls on
        different platform callback threads could finish their feed transitions in one order (correctly
        serialized by the lock) and their persistence in the other — stranding a stale deadline. A
        sequence number taken inside `feedLock` and checked before either side effect runs is what
        keeps only the newest transition's belief on disk, without widening the lock to cover a binder
        call and a disk write.
        **A third pass found two more, both fixed before merge**: (1) the save used `apply()`, which
        returns before the write is durable — ordering it before `GraceAlarm.reconcile` proved
        nothing on its own, since a kill between the (unconfirmed) write and the alarm arming was
        the same gap moved rather than closed. `save`/`clear` now use `commit()` and return whether
        the write actually landed; the alarm is only armed on a confirmed save, and a failed one logs
        and leaves that signal ungraced rather than pretend it took (the duration cap alone bounds it
        from there, same as before this PR). (2) the persistence decision — that the deadline
        survives a restart at all, resuming rather than restarting the countdown, and deliberately
        without the cap's clock-tamper defense — was recorded only here, while `SPEC.md` §6.6 still
        described just the platform alarm. Added to §6.6 alongside the existing grace-period
        discussion.
        **A fourth pass found two more, both fixed before merge**: (1) `PresenceFeed`'s seed claimed
        `atAnchorWifi = true` (from the anchor's own recorded SSID) *alongside* a restored non-null
        grace deadline — an internally impossible combination, since only a Wi-Fi loss ever arms one.
        `Presence.associated`'s duplicate guard then silently swallowed the one signal that should
        have cleared it: a genuine return to the anchor's Wi-Fi during the outage read as a repeat of
        what the seed already claimed. `atAnchorWifi` is now seeded false whenever a restored deadline
        is present. (2) even with that fixed, the bridge's mailbox could still replay a held
        `GraceElapsed` and resolve the snooze as `Departed` before the Wi-Fi watch's own synchronous,
        constructor-time check of the *current* association ran — `PresenceState.resolved` ignores
        every signal after, so the live evidence arrived too late to matter. The watch is now
        constructed before the bridge attaches, so a genuine return to Wi-Fi is processed as a real
        transition first. A fifth finding in the same pass, unrelated to correctness: the durable
        `commit()` from the third pass runs synchronously, and `deliver` is reached from main-thread
        platform callbacks (`PlatformWifiWatch`'s in particular) for the life of a snooze, not only on
        the arm path `AGENTS.md` singles out — moved onto a single serialized `Dispatchers.IO` worker,
        submitted from inside the same lock that already orders the writes against each other, so
        submission order and execution order stay the same.
        **A sixth pass found two more, both fixed before merge**: (1) the fourth pass's own fix
        reopened the third pass's durability guarantee — `producer.launch` does not block its caller,
        so the calling callback could return, and the process could be reclaimed, before the launched
        `commit()` ever actually ran, recreating the exact process-death gap this whole item exists to
        close. Reverted to a direct, synchronous call: `AGENTS.md`'s own principle order puts
        never-fail-silently above don't-make-the-user-wait when the two genuinely conflict, and
        `ActiveSnoozeStore.save` already makes this same trade on the arm and release paths for the
        same reason — a two-`Long` write is not the kind of work principle 5 is guarding against. (2)
        a failed *setting* write (as opposed to a failed clear) left that signal merely "ungraced," on
        the assumption a later signal's own save would eventually succeed — but an anchor already off
        its Wi-Fi with no usable fix has location duty `NONE` and may never produce another signal, so
        nothing would ever retry and the snooze could silently run to the cap instead of ending in five
        minutes. A failed setting write now ends the snooze via `PresenceEvent.CapabilityLost` /
        `MONITORING_UNAVAILABLE`, the existing fail-open path; a failed *clearing* write still only
        logs, since that failure follows good news (presence evidence already cleared grace) and
        ending the snooze there would be a punitive overreaction to an unrelated write failure.
        **A seventh pass raised the other side of the sixth pass's own trade-off**: the revert to a
        synchronous `commit()` runs on whichever thread `deliver` is called from — often the main
        thread — on *every* presence signal, not only when the grace deadline actually changes;
        during a check burst's fixes that is a disk write per fix for no reason, which is the real
        main-thread cost, not the commit call itself. Fixed by tracking what the store is confirmed
        to hold (seeded from the restore read, since a restored deadline is already durable) and
        skipping the whole write when the current deadline already matches it — updated only on a
        *confirmed* save, never optimistically, so a failed write still retries on the next signal
        carrying the same value instead of being wrongly believed to have landed. Real transitions —
        Wi-Fi lost, Wi-Fi back, a restore — are rare and still write synchronously, so this closes the
        frequency complaint without touching the durability guarantee the sixth pass fixed, and
        without the larger, riskier change (moving the platform callbacks themselves off the main
        thread) Codex's literal suggestion implied.
        **An eighth pass found two more, both fixed before merge**: (1) the second pass's own fix —
        skip persistence entirely for the `deliver` call that produced `Departed` — only covered that
        one call. `send` still only queues the event, and a *later* signal delivered before the
        collector consumes it and calls `stop()` sees the engine's own already-resolved,
        grace-cleared state (`PresenceState.resolved`) and would clear the durable deadline itself —
        stranding the bridge's retained `GraceElapsed` exactly as the second pass meant to prevent,
        just reachable from a different call. Fixed with a latch (`departedObserved`) set the moment
        any call sees `Departed` and checked by every call after, so the skip now covers the whole
        generation, not just the one delivery. (2) `persistenceLock`, its sequence counter, and the
        "what's already durable" tracker were all local to one `start()`'s `callbackFlow` — no lock
        ordered them against a *different* generation's, so a rapid end-and-rearm could leave an old,
        still-in-flight `deliver` call free to write after a new snooze had already started, clobbering
        the current snooze's identity in the single `SharedPreferences` file every generation shares
        and potentially rearming or canceling the wrong platform alarm. Moved all of it onto the
        instance, gated by a `persistenceGeneration` claimed at the start of every `start()` (and
        retired by `stop()`) under the same lock every write checks — a call from a superseded
        generation now finds no generation to match and writes nothing, full stop, rather than relying
        only on the identity check already in `GraceDeadlineStore` to catch it after the fact.
        **A ninth pass found a genuine gap left unfixed in this PR, flagged for the maintainer rather
        than resolved unilaterally**: the sixth pass's fail-open (`trySend(CapabilityLost(...))` on a
        failed grace-deadline write) is itself only an in-process `Flow` send — if the process dies
        between that `trySend` and `SnoozeService`'s collector actually acting on it, the ending
        decision is lost and a restore starts fresh believing the snooze is still healthy. Correctly
        diagnosed, but not new or unique to grace: `reportRegistration`'s `Fatal` branch and
        `onPermissionLost`'s mapping already end a snooze the identical way, unguarded, since PR
        #70/#72/#75. Making the whole class durable through this window is a systemic redesign, not
        something to invent inside a PR scoped to grace-deadline persistence — flagged in chat and
        left unresolved on the PR thread. **Maintainer decision (2026-08-23): make it durable.**
        Follow-up tracked below.
      - [x] **Make every `CapabilityLost` ending in `GeofencePresenceMonitor` durable through both a
        process death and a reboot** (maintainer decision, 2026-08-23, following the ninth-pass flag
        on PR #91 above). Two call sites end a snooze via a bare `trySend` — `reportRegistration`'s
        `Fatal` branch (which `onPermissionLost` also reaches, by delegating to it) and the grace-
        deadline write-failure branch — neither durable through the window between the send and
        `SnoozeService`'s collector actually consuming it.
        **Landed** (2026-08-23): mirrors the grace mechanism this file already hardens rather than
        folding into `ActiveSnoozeStore` or an alarm-only fix. New `CapabilityLossStore` persists the
        decided cause, keyed like `GraceDeadlineStore` to `armedAtEpochMs`, written with `commit()`;
        new `CapabilityLossAlarm` arms an immediate (`setAndAllowWhileIdle` at "now") platform alarm as
        the actual wake mechanism — a persisted decision alone does nothing if nothing is scheduled to
        act on it, and only the alarm (and, past a reboot, the durable record it wakes into) survives
        the way `GraceAlarm` already does for grace. Both call sites now funnel through one new
        `failCapability(cause)`: save, arm on a confirmed save, send — gated by the same
        `persistenceGeneration` this file's grace persistence already uses, so a stale generation's
        late failure callback cannot write over a fresher snooze's decision. `start()` reads the store
        directly on every restore and ends immediately if a decision is already recorded, independent
        of whether the alarm ever fires; the rest of setup still runs and is torn down once `stop()`
        follows — kept simple rather than restructuring the setup path to skip it, matching this file's
        established bar for how much engineering effort a rare fail-open path earns. `stop()` clears the
        record and cancels the alarm, under the same generation-retirement `-1L` sentinel the grace
        store's clear already uses. `GeofenceObservation` gained a `CapabilityLoss` case (no cause
        aboard — the monitor re-reads the store keyed to its own `armedAtEpochMs`, so a stale alarm
        firing from a superseded snooze is a no-op) ranked *below* both `Exit` and `GraceElapsed` in
        `GeofenceSignalBridge` (corrected in the second Codex pass below — the first version had this
        backwards). Tests: `GeofenceSignalBridgeTest` (the new observation's ranking and retention).
        `CapabilityLossStore` itself is untested at the unit level — like `GraceDeadlineStore`'s own
        `save`/`load`, it needs a real `Context` that `:presence`'s JVM test source set has no harness
        for; unlike `GraceDeadlineStore` there is no pure arithmetic to extract a dedicated test around,
        since a cause carries no clock frame to convert.
        **A first Codex pass on PR #95 found two more, both fixed before merge**: (1) `failCapability`'s
        generation check and its actual store write were two separate `synchronized` blocks — checking,
        then writing outside the lock, left a window where `stop()` could retire the generation and
        clear the store, or a replacement monitor could claim the generation and persist its own loss,
        between the check and the write; a callback resuming after either would then overwrite the
        current, correct entry with a decision belonging to a snooze already over. Fixed by holding the
        lock across the check, the store write, and the alarm arm together, the same shape the grace
        deadline's own persistence already uses. (2) the new `CapabilityLoss` bridge observation is
        retained like an exit or a due grace deadline, but unlike either it never reaches `deliver`, so
        `settlesHeldExit`'s own retirement never runs for it — a stale firing (the record it named
        already cleared, by a confirmed `stop()` or a superseded generation) just logged and left the
        slot occupied, which would replay to every later attach and wake every future teardown for a
        decision that no longer exists. Fixed by retiring the slot explicitly (`GeofenceSignalBridge.settleExit()`)
        whenever the keyed store load comes back empty.
        **A second Codex pass found the ranking itself was backwards, fixed before merge**: the first
        version put `CapabilityLoss` *above* `Exit` in `rank()`, on the reasoning that an ending already
        decided should win the one mailbox slot — but that reasoning only holds once the store confirms
        the prompt is real, and `rank()` runs before any monitor ever checks it. A canceled alarm firing
        late (or one from an already-superseded generation) could win the slot on delivery alone and
        discard a real, retained `Exit` that had nothing else backing it up — the departure evidence
        would be gone, unrecoverable, before any monitor ever saw it. `CapabilityLoss` now ranks *below*
        both `Exit` and `GraceElapsed`: its own payload is separately durable in `CapabilityLossStore`
        and re-checked unconditionally on every restore, so losing the slot to genuine departure evidence
        costs it nothing, while the reverse would have cost everything.
        **A third pass found the first pass's own fix had reintroduced exactly the bug the second pass
        had just closed, fixed before merge**: the empty-load branch called `GeofenceSignalBridge.settleExit()`
        to retire a stale capability-loss prompt, but `settleExit()` clears *whatever* is currently
        retained, not specifically the prompt being handled — with the second pass's ranking fix in
        place, that occupant can now legitimately be a genuine, still-unconfirmed exit or due grace that
        `rank()` correctly kept over the stale prompt, and an unconditional settle would discard it
        anyway, one call later than the ranking bug did. New `GeofenceSignalBridge.settleCapabilityLoss()`
        clears the slot only when it is still actually occupied by a `CapabilityLoss`, leaving any other
        retained observation alone; harmless to skip when a fresher `CapabilityLoss` has since taken the
        slot instead, since (unlike an exit or a grace deadline) its own payload lives in the store, not
        the observation, so a redundant prompt left behind costs nothing a restore's own unconditional
        read wouldn't already catch. Test: `GeofenceSignalBridgeTest` (settling a stale capability loss
        never clears a genuinely retained exit).
        **A fourth pass found a real gap left over from the original design, fixed before merge**: the
        live-delivery success branch (a genuine cause found in the store) consumed the one-shot alarm
        that had just fired and only queued another `trySend` — the exact kind of unacknowledged
        in-process handoff this whole item exists to close. A process death between that `trySend` and
        `SnoozeService`'s collector consuming it would leave the record still on disk with nothing left
        scheduled to prompt another restore. The restore-time replay at the top of `start()` already
        re-armed in this situation, though (as the fifth pass below caught) with its own order backwards
        — this pass fixed the live-delivery path by adding the re-arm before its `trySend`.
        **A fifth pass caught that the restore-time replay's own re-arm was in the wrong order, fixed
        before merge**: it read `trySend` first and `CapabilityLossAlarm.arm` second — a process death
        between the two left the same gap the fourth pass had just closed on the live-delivery path,
        just on this one instead. Swapped so both replay paths now arm before they send.
        **A sixth pass raised two more; one fixed before merge, one declined with reasoning**: (1)
        `CapabilityLossStore.load` fell back to `null` — "no decision recorded" — for a persisted
        cause name this build doesn't recognize (e.g. after a rollback past a build that added a new
        one), even though the identity check just above it had already matched this exact snooze. That
        reads as a healthy snooze and leaves DND on until the duration cap — principle 1's exact
        failure, since the ending decision was genuinely made, only its detail became unreadable.
        Fixed: an unrecognized name now falls back to `CapabilityLossCause.MONITORING_UNAVAILABLE`
        rather than to absence. (2) Codex asked for unit/Robolectric coverage of the production
        save → restore → alarm → clear lifecycle itself, on the grounds that the tests added so far
        only inject in-memory bridge observations and would stay green even if the real persistence or
        alarm wiring were removed. Declined on the thread rather than fixed: `:presence`'s `testPlay`
        source set deliberately carries no Robolectric (SPEC.md's module split, `presence/build.gradle.kts`),
        and this exact class of coverage was already weighed and accepted as out of reach for the
        sibling mechanism — `GraceDeadlineStoreTest`'s own KDoc documents the same trade-off, reviewed
        by Codex on PR #91's second pass without further challenge, and `GraceAlarm` (the grace
        mechanism's own durable wake-up) has no test coverage anywhere in the repository today.
        `CapabilityLossStore` has *less* to unit-test than `GraceDeadlineStore`, not more — no clock
        frame to convert, which is the one piece `GraceDeadlineStoreTest` pins. Adding Robolectric to
        `:presence` to close this would be a real infrastructure decision, not a same-PR fix, so it
        stays a call for the maintainer rather than something to invent unilaterally here.
      - [x] **The degradation *cause* stops at the controller** (Codex, PR #31). `Presence` now
        tells `FIXES_TOO_VAGUE` from `NO_LOCATION_FIX`, and `SnoozeController` maps both to the
        same `TrackingMode`, which is all `SnoozeService.onTrackingChanged` renders from — so the
        notification says the same thing either way and the distinction never reaches the user.
        Fixing it means new user-facing copy, which needs the propose-in-chat-and-approve step
        (`AGENTS.md`, *Translations*), so it is a follow-up rather than part of the engine PR.
        Despite this item's own earlier note, **the two halves did not land together**: the mode
        half below landed first, and this cause-distinction half followed on 2026-08-30.
        **Landed**: the copy was proposed in chat and approved by the maintainer — `location is
        off` / `no location` / `weak location signal`, the third reworded from two rejected
        drafts (`no signal here` reads as cellular bars; `poor location here` reads as a
        judgement about where the user is standing). `ActiveSnooze` carries the cause beside the
        mode, so a restore reposts the reason rather than coming back half-told;
        `ActiveSnoozeStore` persists it, reading an unrecognized or absent value as "no reason"
        rather than refusing the record; `SnoozeController.onPresenceUpdate` now treats a *cause*
        change as news even when the mode holds — without that the card would assert the wrong
        reason until the mode happened to move; and `SnoozeNotifications` appends it.
        **Two causes deliberately got no line**: `NO_LOCATION_IN_BACKGROUND` needs the `Resume
        tracking` affordance that no UI offers yet, and naming a state without its way out is
        worse than the mode alone; `NOTHING_WATCHING` is the app's own wiring, which `Timer only`
        already describes. **The first of those was reversed on 2026-08-30** (maintainer): naming
        the missing permission — `background location off` — is itself most of the way out, since
        it tells the user what to grant where `Timer only` alone tells them nothing. Only
        `NOTHING_WATCHING` stays silent now. `WIFI_GRACE` is excluded as a mode, since its own string already names
        what matters. `SPEC.md` §4.3 records all of it.
        **One trade-off taken knowingly**: an existing test asserted that a cause change under one
        mode reported nothing, to stop the record and card being rewritten on every update. That
        assertion bundled two cases — restating the *same* level, which still reposts nothing, and
        a genuinely different cause, which now does. In marginal conditions the cause can
        alternate between `NO_LOCATION_FIX` and `FIXES_TOO_VAGUE`, so the card can update on that
        cadence; the repost is silent (`setOnlyAlertOnce`) and costs a preferences write and a
        tile refresh, which is the price of the line not lying.
        **And the engine had to change with it** (Codex, PR #141): `Presence.useless` froze the
        cause at whichever flavor first crossed the threshold, so the controller's new comparison
        was unreachable through the engine path and the card could say `no location` indefinitely
        while vague fixes were in fact arriving. That freeze was PR #31's deliberate anti-flapping
        call, made on the reasoning that both causes "say the same thing to the user" — which this
        change is precisely what falsifies. The cause now follows the failures; `nowDegraded` keeps
        its old meaning so the §6.6 grace deadline still arms once. `SPEC.md` §6.1 records the
        reversal, and `failures that alternate do not flap the level` was rewritten to assert the
        new value sequence while keeping the half that did not change — a level, never an event.
        **And the app screen now says it too** (**landed 2026-08-30**, the follow-up this
        deferral named). `MainScreen` rendered the mode from `TrackingMode` alone, so the screen
        and the notification could describe one snooze two ways. `MainScreen` takes the record's
        `degradation` and joins it to the mode from the same mapping the notification reads
        (`degradationReasonRes`, shared rather than copied, so the two cannot drift). No default
        on the new parameter, deliberately: forgetting it would silently drop the reason, which is
        the failure the line exists to prevent, so every caller has to state it.
        - [x] **A restart promoted a degraded snooze back to full before it re-derived the
          problem** (Codex, PR #141; **landed 2026-08-30** in the follow-up PR that deferral
          named). After process death — the common case on `play`, which runs no foreground
          service — the monitor built a fresh `PresenceFeed` whose degradation started null,
          with both platform slots null beside it, so its first update read as a recovery
          nothing observed and the restored `Timer only — no location` became a plain
          `Snoozing` moments after the card was reposted. Worse than a moment's optimism,
          because the engine infers `NO_LOCATION_FIX` by *counting* misses and a fresh feed's
          count starts at zero: re-deriving the truth cost a fresh run of failures, not one
          probe. The mode half predated PR #141 — `modeFor` maps a null cause to the anchor's
          own capability — so both were fixed together.
          **What landed**: `PresenceMonitor.start` carries the record's cause; the geofence
          monitor routes it by slot under PR #75's refutation rule; a seeded feed takes **the
          restart moment** as its staleness floor and resumes with the failure threshold
          already crossed. The floor forced `latestEvidenceMs` (still the arm moment, or a
          held geofence exit is dropped — PR #73) and `lastUnusableAtMs` (the restart) apart,
          which in turn moved SPEC's "evidence of health must be newer than the failure" test
          onto the fresh-fix path in `Presence.fixArrived`, where it had never been enforced.
          `SPEC.md` §6.1 records all of it.
          - [ ] **A services outage still loses its reason across a restart** (Codex, PR #142;
            maintainer, 2026-08-30: out of scope, the happy path is what matters). Only the
            engine's own inferences are resumed. `LOCATION_SERVICES_OFF` is not: the record
            carries the cause without its origin, and it reaches both platform slots, so a
            resumed one can claim neither refutation. Three attempts inside PR #142 each
            overstated — the registration slot and a clear-on-registration both let
            `addGeofences` promote to healthy though it can accept a fence the platform cannot
            monitor, and the services slot is cleared by the first `FixArrived` in `deliver`,
            cached or not. Today's behavior is `main`'s: the reason is lost, the engine
            re-derives one, the watch is unaffected. A real fix needs the slot origin persisted
            (a durable field with the grace deadline's epoch-frame problem) *and* the restart
            floor on that `deliver` clear.
        - [x] **The *mode* was wrong too, during the grace period** (Codex, PR #31; landed
          2026-08-23). `modeFor` picked `WIFI_ONLY` whenever the anchor *had* an SSID, so while
          the grace period ran — Wi-Fi gone, location vague — the notification claimed Wi-Fi was
          tracking a snooze that nothing was tracking. Fixed with a new `TrackingMode.WIFI_GRACE`
          (`Wi-Fi lost — ending soon`, approved by the maintainer over `Wi-Fi changed — ending
          soon` — "lost" names the actual trigger, `AnchorWifiLost`) and a new
          `PresenceUpdate.graceActive` level, restated every update like `degradation` for the
          same PR #33 ordering reason rather than announced once. Checked *ahead of* `degradation`
          in `modeFor`, because grace can start (for a Wi-Fi-only anchor) before enough failed
          observations have accumulated for `degradation` to move off null. Not a rung of its own
          in `SnoozeController.honest()`'s degrade-walk — no real monitor's `supportedModes()`
          ever names it, so it stands or falls with `WIFI_ONLY`'s own support, or it would degrade
          straight to `DURATION_ONLY` for want of an entry nothing was ever going to add.
      - [x] **Recovering from degraded mode has no path back** (found while building the engine).
        The engine forgot a degradation once location or the anchor's Wi-Fi returned, but the
        controller left the `TrackingMode` lowered, so the notification kept reporting degraded
        tracking for the rest of the snooze. Fixed in PR #33, then **rebuilt in PR #34**: the first
        version announced each recovery as an event and took nine review rounds, because every
        ordering question became "did the announcement survive?" Health is now a level on
        `PresenceUpdate` and the controller acts on the difference, which is why none of that
        machinery — `Degraded`, `TrackingRecovered`, `PresenceEvidence`, `pendingRecovery`, the
        paired callbacks — exists any more. **Do not reintroduce it**: a recovery that has to be
        delivered is a recovery that can be lost, and `SPEC.md` §6.1 records the four invariants
        that survive whatever shape the engine takes.
- [x] Anchor capture at arm time — with the ≤10 s ceiling that degrades to Wi-Fi-only or
      duration-only rather than blocking the arm. **The SSID is the anchor; the connected
      BSSID is recorded alongside it** (`SPEC.md` §6.2). Those are two different
      statements, and an earlier "SSID not BSSID" here read as an instruction to skip the
      BSSID entirely, which would leave `Anchor.bssid` permanently null and the room
      feature unbuildable without a second capture change (Codex, PR #24). Nothing in v1
      *acts* on the BSSID — it is only captured, and `docs/PRIVACY.md` says so.
      **Landed 2026-08-22**: the assembly rules (accuracy gate, redaction-placeholder
      rejection, first-usable-answer-wins, the ceiling) are pure in `:core`'s
      `AnchorCapture`; the platform half (`AnchorCaptureRunner`, shared by both flavors)
      starts strictly after `STATE_TRUE`. The captured anchor is recorded but the snooze
      still arms with an explicit `DURATION_ONLY`, because a mode is a claim about what is
      *watching* and nothing consumed the anchor when this landed. The monitor wiring has
      since arrived and raises the mode once capture completes. Still owed a
      handset: that the flag plus our permissions yields a real SSID end to end (the §6.4
      item below), and what an indoor fix's accuracy actually is.
- [ ] **Register the Wi-Fi callback with `FLAG_INCLUDE_LOCATION_INFO`** (`SPEC.md` §6.4),
      and assert on a real device that the SSID comes back as an SSID. Without the flag a
      `NetworkCallback` requests no location-sensitive data, so `WifiInfo` arrives redacted
      — `UNKNOWN_SSID` and `02:00:00:00:00:00` — no matter which permissions are held
      (Codex, PR #24). This breaks the **SSID anchor**, not just the BSSID, and it fails
      quietly: real objects, plausible strings, an anchor that matches nothing. Any test
      here must reject the placeholders rather than accept them as values.
      **The code half landed**: both callbacks that read an SSID pass the flag
      (`AnchorCaptureRunner`, `PlatformWifiWatch`), and `AnchorCapture` rejects the two
      placeholder values by name rather than treating them as an anchor, with
      `AnchorCaptureTest` pinning that. What is left is only the on-device assertion, which
      the audit found was gated on hardware but missing from the hardware-verification list —
      added there as item 16, under tuning: a redaction that gets through costs the Wi-Fi
      capability through the tracked-degradation path, not silently.
- [x] Three independent wake-up sources feeding one confirmation test (`SPEC.md` §6.10):
      geofence exit (landed, PR #73), the `WorkManager` backstop (landed — see below), and
      Wi-Fi loss via `NetworkCallback` (landed with the D4 suppressor below). No source
      ends a snooze on its own evidence.
      - **The periodic backstop landed**: a 30-minute `WorkManager` wake while armed that
        restores the service (re-arming the cap, reconciling policy access, re-registering
        the fence, collecting any held exit) and takes **one resting fix** through the
        burst's own requester, so a departure the geofence never reported gets tested by
        §6.6. It retires itself on a wake that finds no record.
      - The backstop's wake is also where a **mid-snooze location revocation** gets noticed
        (Codex, PR #73): revoking a runtime permission kills the process, so no in-process
        watcher can exist. The resting probe re-checks the grants each wake and a lost
        grant fails open as `LOST_CAPABILITY`, same as registration's — closing the
        revoked-while-ARMED window to roughly the backstop's cadence (best-effort under
        Doze and battery saver — `SPEC.md` §6.10) instead of the cap.
      - Same shape, same wake (Codex, PR #73): **a fence the arm never got to establish**.
        The record says `FULL` before Play Services confirms the asynchronous registration
        (the arm path cannot wait on it), so a process reclaimed in that instant leaves a
        full-tracking record with no fence behind it. Every restore re-registers, so the
        backstop's periodic restore bounds the healing to roughly its cadence (best-effort,
        `SPEC.md` §6.10) instead of the cap.
      - The kill-mid-confirmation residual (the in-memory mailbox dying with the process)
        is likewise bounded to roughly the backstop's cadence now (best-effort, `SPEC.md` §6.10): the backstop's resting probe re-tests presence
        even though the held exit is gone. Full `PresenceState` persistence remains its
        own recorded slice.
      - **Ticked 2026-08-25** on an audit of what actually shipped, not on new work: all
        three sources are built, wired into `SnoozeService`, and feeding the one §6.6
        confirmation test. Nothing under §6.10 itself is unbuilt — `TYPE_SIGNIFICANT_MOTION`
        is *not* a fourth wake-up source. But motion is not therefore all deferred: it has two
        separate uses, and only one is a product decision. As an explicit end condition
        (`until I move`) it sits in Phase 6's fallback table, gated on hardware item 2. As a
        §6.7 duty-cycle input it is v1 spec, and that half has since been built and closed —
        its own item below. The
        residuals here stay residuals: best-effort bounds the design accepts, each with its
        own recorded slice.
- [x] **The significant-motion trigger that drives the §6.7 duty cycle** (found by Codex on
      the 2026-08-25 status audit). `Presence` already handles `PresenceSignal.SignificantMotion`
      — suppressed while associated with the anchor's Wi-Fi, escalating to `CHECKING` otherwise —
      and `PresenceTest` covers it, but **nothing produces the signal**: there is no
      `SensorManager.requestTriggerSensor` anywhere in the app, so that branch is dead code.
      The cost is not a missed departure but a slow one: for a coordinate anchor off its Wi-Fi,
      §6.7 says motion is what escalates the 10-minute sanity poll to the 90 s active request,
      so with the trigger absent a geofence exit that is late or dropped waits for the 30-minute
      backstop instead. `TYPE_SIGNIFICANT_MOTION` needs no permission and is a hardware-backed
      one-shot, so this is battery-cheap by design (`SPEC.md` §9). Re-arm the trigger after each
      firing, and suppress it while associated the way the engine already does.
      **The trigger half landed, and covers less than it looks like on `play`** (2026-08-25;
      the limit found by Codex on PR #119). `requestTriggerSensor` registers an in-process
      listener and there is no `PendingIntent` form of it, so the trigger dies with the service
      — which on `play` means it is armed for roughly the minute after each wake rather than for
      the snooze. During that minute a phone picked up escalates immediately instead of waiting
      up to 30 minutes for the next backstop; outside it, nothing changes. That is a real but
      narrow win, and it is close to the argument `SPEC.md` §7 already makes against an
      in-process cap timer — "it dies with the process, so it would only ever cover cases the
      alarm already covers, while making the alarm look optional". It is not quite that, because
      it *does* beat the backstop inside its window, but the shape is the same and the commit
      subject was rewritten to stop promising more.
      **That window is unverified, not established** (2026-09-06, PR #212). This paragraph
      reasoned only from the in-process lifetime of `requestTriggerSensor` and did not
      consider Android 9's background-sensor restriction, which names one-shot reporting
      mode and is not lifted by a process merely being alive. A geofence broadcast does
      reach foreground importance while `onReceive` runs (`ProcessExitReasonsTest`), but
      the trigger fires later, when the user moves, and by then only the started service
      remains — which is background. So
      nothing should be built or measured on the assumption that the trigger fires inside
      the minute; a handset that delivered it would be showing undocumented leniency
      rather than a supported guarantee. Left as the record of what was reasoned then.
      **The durable version is a product decision, not more engineering.** Nothing in the
      platform delivers significant motion to a dead process. The one mechanism that would is
      Play Services' Activity Recognition transition API, which takes a `PendingIntent` — and
      needs the `ACTIVITY_RECOGNITION` runtime permission — and, this paragraph originally
      said, a new Data Safety answer and a second `play`-only dependency. **Both of those
      are wrong or unsettled** (Codex, PR #212): the API ships in
      `play-services-location`, which `presence/build.gradle.kts` already puts on `play`
      for the Geofencing API, so there is no second artifact; and whether it moves a Data
      Safety answer is genuinely open, recorded under *Decisions needing review*. What
      remains is the runtime permission and its policy question — still a distribution
      decision (`AGENTS.md`, *Cost and reliability*), so still recorded rather than
      guessed, but a cheaper one than this paragraph claimed. On `direct`, Phase 7's
      foreground service keeps the process resident and the trigger as written works as §6.7
      intends, with no new permission — which is why both classes live in the shared source set.
      **What landed:** `MotionTrigger` owns the lifecycle over a
      `TriggerRegistrar` seam — armed exactly while the duty is `SANITY`, idempotent because the
      engine restates the duty on every update, and re-armed after every firing, since a trigger
      sensor disarms itself when it fires. `PlatformMotionTrigger` is the `SensorManager` half.
      Both live in `:presence`'s shared source set rather than the `play` flavor's, so Phase 7's
      `direct` monitor gets them without a second implementation. A device with no such sensor,
      or a platform that refuses, is recorded once and never re-asked — hardware cannot appear
      mid-snooze — and said in the log, because a snooze escalating only on the backstop's
      cadence is a real difference a stuck-snooze report has to explain. Tests:
      `MotionTriggerTest` (9), over a manual registrar.
      **The 10-minute resting poll: decided — `play` does not get one** (maintainer, 2026-08-30).
      The resting cadence on `play` is the §6.10 backstop's (~30 min); the 10-minute figure stays
      with `direct`'s foreground service from Phase 7. `SPEC.md` §6.7 records it with the reasoning.
      The third option below — schedule the alarm only where the motion trigger is unavailable —
      was explicitly declined: the sensor is near-universal, so the alarm would exist for a rare
      device while complicating the duty cycle for every device, and such a device still has the
      geofence and the Wi-Fi watch untouched. **Nothing left to build here** — `play` already
      behaves this way, since nothing ever scheduled the poll; what changed is that the spec now
      says so on purpose rather than by omission. The discussion that led there:
      §6.7 pairs the armed trigger with a 10-minute sanity poll and nothing schedules one:
      `CheckingFixes.sanityCheck()` runs only on a transition into `SANITY` or on a `SanityPoke`,
      and the only poke source is the 30-minute `SnoozeBackstop`. The reason this is not a
      straightforward fix is that **§6.7 was written for the foreground-service design**, where
      the process stays alive and an in-process 10-minute timer is exactly right — which is
      `direct`'s Phase 7 shape, not `play`'s. On `play` there is no foreground service, the
      process is reclaimed within about a minute of each wake, so an in-process timer would
      almost never fire, and the only mechanism that would actually deliver a 10-minute cadence
      is a repeating alarm — roughly **6 wakes per hour against the backstop's 2**, each one a
      service start and a location request, which is a real change to §9's budget for a snooze
      that can run eight hours. The same reasoning already recorded for one-shot fixes over
      §6.5's continuous request applies here. Three options, none of them mine to pick:
      - **Amend §6.7** to say the resting cadence is the backstop's on `play`, with the
        10-minute figure applying to `direct`'s foreground service from Phase 7. Cheapest, and
        arguably what the spec already means; costs a documented slower resting cadence.
      - **Add the alarm** and take the battery cost, honestly stated in §9.
      - **Split by capability**: schedule the resting alarm only where the motion trigger is
        unavailable, since covering for a failed trigger is what the poll is for. Costs nothing
        on the devices that have the sensor, which is nearly all of them.
      **Distinct from the deferred motion work** in Phase 6: that item is motion as an explicit
      *end condition* (`until I move`), a product decision gated on hardware item 2. This one is
      motion as a duty-cycle input, which `SPEC.md` §6.7 specifies for v1 — the audit conflated
      the two before Codex separated them.
- [x] The departure test itself (`SPEC.md` §6.6): accuracy gate, 50 m hysteresis, two
      qualifying fixes ≥30 s apart *or* one unambiguous fix beyond radius + 500 m. Covered
      by recorded fix traces including bad-accuracy jumps. Landed in `:core` as `Departure`
      — pure, no Android, no clock — with `DepartureTest` (17) replaying traces for the
      vague cell fix, the GPS jump, the walk to the end of the garden, the burst of fixes,
      and the anchor with no coordinates at all.
      - **One property worth knowing rather than discovering:** the unambiguous shortcut
        means a *single* fix ends a snooze when its margin clears radius + 500 m, so a
        provider reporting a confident wrong fix 900 m out is believed. That is §6.6's
        deliberate direction — principle 1 prefers a snooze that ends early to one that
        keeps a phone silent — and it has its own test saying so rather than being left
        implied. It is also why the *margin* must clear 500 m, not the raw distance.
      - **The traces are synthesized, not recorded** (Codex, PR #30), and `AGENTS.md` asks
        for recorded ones. Recording needs a handset walking a real building, and the app
        has no trace recorder yet — so this is the same dependency as the maintainer's
        home walk, and it closes when the recorder lands later in Phase 3. The synthesized
        traces stay either way: what they cannot do is surprise their author with the
        accuracy pattern a real provider emits, which is precisely what a recorded trace
        adds rather than replaces.
      - **Worth measuring in the field: does clearing the window on an inconclusive fix
        delay real departures?** (Codex, PR #30.) §6.6 asks for two *consecutive*
        qualifying fixes, so a reading that cannot place the user closes the window — which
        is the literal rule and stops an ambiguous fix joining two isolated outliers. But
        leaving a building is exactly when fixes go vague, so in poor signal a genuine
        departure may need several attempts before two clean readings land in a row. That
        delays confirmation rather than preventing it (more fixes keep arriving, Wi-Fi loss
        escalates independently, and the cap bounds it), and the recorded walk is what would
        show whether the delay is material.
      - **The maintainer has sanctioned the middle option** (2026-08-13): let an
        inconclusive fix *hold* the confirmation window open without extending it —
        "seems completely reasonable, keep that as an option". So this is a live
        alternative rather than a contingency, and whoever measures the delay does not
        need to re-open the question of whether it is allowed. What it means concretely:
        an ambiguous reading neither confirms nor resets, so two qualifying fixes either
        side of one still confirm on the *original* window's clock — the vague fix costs
        nothing, and an outlier still cannot bridge to another outlier without a second
        qualifying reading. The literal reading of §6.6's "consecutive" ships until the
        walk says otherwise, because that is the conservative direction, not because the
        alternative is unavailable.
      - The decisions around the test — escalation, the duty cycle (§6.7), the degraded
        report, the grace period — landed as `Presence`, and the platform monitors that
        *deliver* signals have since landed too: all three §6.10 wake-up sources feed it,
        per the item below. This bullet read "still owed" until the 2026-08-25 audit.
- [x] Wi-Fi as suppressor only (D4): associated with the anchor SSID suppresses location
      work entirely; loss escalates to `CHECKING` and never ends a snooze on its own.
      Landed as `AnchorWifiTracker` (the pure transition machine) + `PlatformWifiWatch`
      (the `NetworkCallback` registration) feeding the engine's existing signals, with the
      §6.6 **grace alarm** (`GraceAlarm`, inexact like the cap) armed from the engine's
      deadline and delivered back through the bridge — the piece without which `WIFI_ONLY`
      was a labeled timer. The suppressor also gates the backstop's resting probe: on the
      anchor's Wi-Fi, no location work at all (§6.7).
- [x] **The on-device debug log** (`SPEC.md` §4.6), landing here rather than later because this is
      the phase that needs it: hardware item 2 asks for every geofence callback measured against a
      ground-truth departure over a week of ordinary use, and there is no way to collect that by
      watching a phone. **Designed** to record state transitions and their reasons, which wake-up
      source fired, the departure test's distance and accuracy arithmetic, tracking-mode changes,
      cap arming and firing, and permission state — of which **three specific records are not
      written yet**: the departure arithmetic, the anchor Wi-Fi turning *present*, and the
      geofence exit's platform timing (Codex, PR #232; tracked as an unchecked sub-item under the
      `PresenceMonitor` entry above, and `docs/PRIVACY.md` describes the arithmetic to the user as
      if it existed). **Which source fired is recorded** for all three — `geofence exit observed`,
      `PlatformWifiWatch`'s two loss lines, and the backstop's resting-probe line — so a draft
      here that called the whole wake-up-source half unwritten was itself wrong, and would have
      sent the next contributor to duplicate logging that exists. This sentence used to state
      every record as fact, which is what let an undelivered promise read as landed. On by default with a setting to turn it off (maintainer,
      2026-08-11), on-device, the current run plus a few recent ones, rotated at start, in
      `cacheDir`. The floor is what the app writes and needs a test of its own: **no raw
      coordinates, no full SSID/BSSID, no user-typed place name** ever reach it — with the one
      exception §4.6 names, a thrown error's own message, which Snoozemo does not compose
      (2026-08-31).
      **Landed as the recording half**: `SnoozeDebugLog` in `:core` (bounded buffer, sinks, real
      timestamps with zone offset, the floor test) and, since the retirement, the shared
      `DebugFileSink` from `mikelward/androidlog` (§4.6 rotation, a crashed run set aside under
      its own name rather than holding a single `previous` slot, off-deletes-everything), wired to the
      state transitions, end reasons, zen refusals, policy-access decisions, cap arming and
      firing, clock changes, and the no-service releases. `docs/PRIVACY.md` now describes it.
      Ported from Simmo's `DebugLog`/`DebugFileSink` with §4.6's differences. Three pieces land
      elsewhere, deliberately:
      - **The wake-up-source and departure-arithmetic records** go in with the monitors that
        produce them (the `GeofencePresenceMonitor` item above) — the log API is ready for them.
        **Still outstanding as of 2026-09-08**, and now an explicit unchecked sub-item there
        rather than a sentence pointing at an item that never named them (Codex, PR #232).
        Note that this item's opening sentence, and `docs/PRIVACY.md`, both describe these
        records as if they existed: the docs are ahead of the code until that sub-item lands.
      - **The settings row** that turns it off — **landed** (2026-08-22) with the maintainer's
        copy, the toggle/install race serialized onto one worker, only a persisted choice
        applied (both deferred from Codex's PR #62 review), and a failed save said under the
        row with the approved `Couldn't save this setting`.
      - **The sharing surface and post-crash banner** are Phase 5's item, unchanged — the crash
        pin already preserves what the banner will offer.
- [x] **Maintainer decision: is the debug log off by default?** Answered — **on by default**
      (maintainer, 2026-08-11), with a setting to turn it off. Off would have guaranteed that the
      first occurrence of every unrepeatable failure was the one nobody captured. Recorded in
      `SPEC.md` §4.6 with the reasoning.
- [ ] Departure latency instrumented against ground truth, on-device (hardware item 2).
- [ ] **Decide whether the departure bar should relax once a Wi-Fi anchor's network is gone.**
      Attempted in PR #222 and **withdrawn there**, not because the product idea is wrong but
      because the codebase has no signal that means what it needs. The idea: the anchor's network
      going is itself evidence of leaving, which would let the bar drop from 100 m to ~25 m. What
      that is worth in ground covered is not 75 m by arithmetic — a check that starts after the
      phone has already cleared both thresholds gains nothing, and 30 s between fixes makes the
      outcome jump rather than slide — so "ends nearer 120 m than 200 m" is the hoped-for case
      rather than a prediction, and something the traces have to confirm. The maintainer approved
      those numbers; what failed was every attempt to answer "is the network actually gone?".
      - **The tempting premise is false, and it is what caused the bug both times.** "While
        associated no fix is taken, so the departure radius cannot matter until the network goes"
        holds only while nothing is checking: `Presence.duty` returns `ACTIVE` for
        `PresencePhase.CHECKING` **before** it consults `atAnchorWifi`, deliberately, so a geofence
        exit that contradicts a stale association still gets the fix that settles it (§6.3). So the
        departure radius is live while associated, and any future attempt has to say what happens
        on that path rather than assume it cannot arise.
      - Keyed on `Anchor.ssid`: wrong, because a geofence exit escalates *while still associated*
        (deliberately, so a stale association cannot hide a real departure), so the short bar fired
        at ~100 m inside a venue the phone was still connected to (Codex, PR #222).
      - Keyed on `PresenceState.atAnchorWifi`: also wrong. `AnchorWifiLost` is fail-open by design
        and has at least three synthetic sources that are not disconnections — a refused watch
        registration, a refused initial state read, and the redaction placeholder returned under a
        dead or downgraded location grant. Each sets `atAnchorWifi` false while the phone may still
        be on the network, so the same ~100 m false departure returns by another route.
      - What it needed was **provenance on the loss signal** — an observed disconnection told apart
        from "cannot tell" — and that now exists (maintainer, 2026-09-07):
        `PresenceSignal.AnchorWifiLost` carries `observed`, decided in one place in
        `AnchorWifiTracker.report`. True only for the two real determinations — a callback reporting
        the anchor's network absent, and a successful seed read finding no Wi-Fi at all — and false
        for all three refusals: a registration that would not register, a refused seed read, and the
        redaction placeholder under a dead or downgraded grant. It defaults to false so a claim has
        to be made deliberately. **Nothing branches on it yet**; reintroducing the shorter bar on top
        of it is still open, and still the maintainer's call. Note the safe direction: gating the
        *relaxed* bar on a real observation can only ever leave the old, more conservative boundary
        in place, so it does not risk a snooze that never ends.
      - Independently: **the confirmation gap cannot be shortened without wiring the burst
        cadence** (separate item below), and — *if* a departure radius distinct from `radiusM` is
        reintroduced — that field would need adding to `ActiveSnoozeStore`'s hand-written schema,
        or an explicitly-set value is reconstructed from its default after process death. No such
        field exists today; `radiusM` itself already round-trips through `KEY_RADIUS` (Codex,
        PR #222).
      - `SPEC.md` §6.6 carries what the 200 m walk was actually made of, which is what makes this
        worth revisiting rather than guessing at again.
- [x] **Pace the checking burst at the confirmation gap before shortening it.** The engine
      accepted two qualifying fixes `CONFIRMATION_GAP` apart while the `play` burst asked for one
      every `CheckingCadence.CONFIRM_SPACING_MS` — a hard-coded 30 s beside a
      `Duration.ofSeconds(30)` in `:core`. Two copies of one number, in different modules, whose
      divergence nothing reported: a shorter *accepted* gap would have been inert, which is why a
      first attempt at shortening it was withdrawn from PR #222 rather than shipped as a latency
      win that never happens (Codex, PR #222).
      **Landed**: `CheckingCadence` takes the gap, `CheckingFixes` takes it and builds the cadence
      with it, and `GeofencePresenceMonitor` names `Departure.CONFIRMATION_GAP` at the per-snooze
      construction site. The constant that remains is derived from `Departure` rather than
      restating it. Covered end to end, not as a model property — the burst-level test asserts
      what the scheduler was told to wait, since the cadence returning the right number while the
      burst asked at another is exactly what "inert" looked like.
      **What this does not do is make the gap vary by anchor.** There is one gap today; the
      wording that anticipated a per-anchor one is left to the shortening decision that would
      introduce it, which is still open above. What the seam buys is that such a gap replaces one
      expression at the construction site and nothing else.
- [ ] **Decide whether a check should spend a higher-accuracy fix.** The confirming burst asks for
      no better a fix than the resting probe does — both take the platform default — so the accuracy
      term in `SPEC.md` §6.6's decomposition is whatever the platform felt like giving — one of
      several possible reasons the distance walked differs between walks, alongside the anchor's own
      capture error, the wake-up latency before a check starts, and the ground covered during the
      confirmation gap. Which of them actually dominates is what the traces are for. A check is the phase where the phone is already
      awake doing active location work and someone is waiting on the answer — but **do not read
      that as a bound on the cost**: `CheckingCadence.onFixDelivered` resets the backoff on any fix
      the engine accepts as evidence. Vague fixes count toward the backoff instead (2026-10-05), and
      edge readings stand the check down after three (PR #311), but fixes that keep arriving usable
      and keep failing to resolve still hold the 30 s cadence with no decay, and `CHECKING` persists until something resolves it or the duration cap fires hours later. A
      higher-accuracy request would therefore need an attempt or time bound of its own, and what
      it costs over a long check is part of what the traces have to establish rather than
      something to assume. **How big a lever it is, is equally unknown**, and it now depends on
      the anchor as much as on the fix (Codex, PR #232): this bullet said "accuracy is subtracted
      one for one", which was true while only the fix's accuracy was subtracted and stopped being
      true when the anchor's joined it on 2026-09-07. `Departure.uncertaintyM` combines them in
      quadrature, so a sharper fix moves the boundary by less than the accuracy it gained, scaled
      by how far the fix dominates the anchor — against a 100 m anchor, halving a 100 m fix to
      50 m moves it about 29 m rather than 50, and against a vaguer anchor still less. So a better
      request may move the boundary further than any threshold change would, or almost nothing,
      and which of those it is cannot be read off the fix alone. Don't rank it against the radius
      before measuring, in either direction. Needs the latency instrumentation above to size it honestly: measure
      the accuracies actually delivered during a check before deciding, since the case for spending
      more rests entirely on how bad the default ones are. Record the **anchor's** accuracy in the
      same traces — it is a reported 68% confidence radius rather than a known error, accepted up to
      `MAX_ANCHOR_ACCURACY_M`, and since 2026-09-07 it is subtracted too, in quadrature with the
      fix's (this bullet used to say "subtracted from nothing", which the change retired), so a
      vague capture *may* have put the origin every later distance is measured from somewhere off
      where the phone really was — and
      further off than that radius roughly a third of the time, since it is a confidence estimate
      and not a cap — and a walk-to-walk
      difference blamed on the departing fix may belong to the capture instead. Which is why it
      needs measuring rather than assuming: the reported radius estimates the error, it neither
      reports nor caps it. Open in `SPEC.md` §6.6.
- [ ] **Submit the background-location declaration** as soon as there is a working
      departure to film. Longest-lead item and the largest project risk (`SPEC.md` §3.5);
      it runs in parallel with Phases 4–5 rather than blocking them.

## Phase 4 (M4) — End-condition sheet

`SPEC.md` §4.4 is explicitly provisional — treat its mockups as a starting point.

- [x] **The same end-condition choices on the main screen** (maintainer, 2026-09-08:
      *"if I start it from the main screen's Snooze now button, or if I open the main app, the
      user should be able to change the snooze, not just start or edit it"*). A time row with
      `−`/`+`, a row per offered meeting end (the next two), and `Until I leave`, shown under
      the status line whenever a snooze is running and there is a time the service would accept.
      `SPEC.md` §4.4, *The same choices on the main screen*.

      The one new capability behind it: `Until I leave` **lengthens** a cap, which nothing
      could do before — `ACTION_SET_CAP` only ever shortened. It routes through that same
      action under a restore flag rather than a parallel one, so it inherits every guard the
      shortening path already has (the identity check, the alarm reschedule, the record write
      and its rollback), and it targets the record's own `capCeilingAt` rather than a time the
      screen computed.

- [x] **Fix where the end-condition controls sit, and what the exit is called**
      (maintainer, 2026-09-08, on seeing the first screenshot). Three of the four
      landed in their own PR after the one that added the rows; the fourth followed
      on 2026-09-09 once the maintainer chose the mechanism.

      - [x] **`Until I leave` goes first**, above the time row and the meetings — it
        is the product's own thesis and the default a snooze is armed on, so it read
        wrong sitting under two refinements of it.
      - [x] **A calendar mark on the meeting rows, appended after the time.** Every
        row's label starts at the same x and the eye scans the times, so the mark goes
        after the text — it says *where this time came from*, which qualifies the
        answer rather than categorizing it. A monochrome vector tinted by the row
        rather than an emoji: 🗓️ renders differently per device and font and cannot
        take the row's content color. It carries a `contentDescription`, since the
        label alone reads identically to the adjustable time.
      - [x] **`End snooze` became `End now`**, full width, drawn as an outline rather
        than a filled card (maintainer: "outlining end now is a good idea to try").
        Same size because it is the one guaranteed way back to a ringing phone and may
        not become the hardest thing on the screen to hit; outlined because every
        filled row *schedules* an end and this one *performs* one, and a wall of
        identical cards ending in the irreversible one is what a hurried tap gets
        wrong.
      - [x] **The exit at a fixed position, whatever the calendar contributes.**
        Being last in the list was not that — it still sat inside the scrolling
        column, so on a landscape window with both meeting rows it went below the
        fold. **Pinned outside the scroll** (maintainer, 2026-09-09: "let's try
        pinned outside the scroll, i.e. pinned at the bottom"). `MainScreen` is now
        two containers: the content takes the height the pinned row leaves and
        scrolls within it. `Snooze` deliberately did not move — only the exit carries
        §7's guarantee, and bottom-anchoring the arm button would put it at the foot
        of an otherwise empty idle screen.

      No new string in the end: the ongoing notification's action already said
      `End now`, already translated, and the two end the same snooze the same way —
      so the screen's own `End snooze` was retired rather than reworded into a second
      key saying it again. The mark's `contentDescription` is the one addition.

- [ ] **Rapid arm/end/refine must not silently do the wrong thing** (maintainer, device
      capture 2026-09-09). Toggling quickly between states produced two endings the user did
      not ask for. The requirement is not in question — "we should make it work, or maybe make
      the buttons inert, or have an operation queue, or some better solution than silently
      doing the wrong thing" — only the mechanism is.

      What the capture showed, on 487. Four snoozes armed inside 27 seconds. In two of them
      the chosen end applied correctly (`capAt` 58 minutes out, exactly as tapped) and the
      snooze then ended `MANUAL` about 2.4s later — which in this app means the app screen's
      `End now` or a tile tap, since the tile sends `ACTION_END` whenever it believes a snooze
      is running. In the other two it ended `DND_TURNED_OFF` *before* the chosen end arrived,
      once only 1.5s after arming and 2.5s after the previous snooze's release had deactivated
      the same rule.

      **The `DND_TURNED_OFF` shape very likely has its fix** (2026-12-21). The capture is from
      487, where every arm lowered the ringer *after* turning the rule on, and that write
      turned the rule off again. "Fix a snooze ending the moment it started" (516) reversed the
      order; see *Arming can end its own snooze* below. It also explains the read-back finding
      the rule off, which a stale broadcast does not. Reopen this shape only on a capture from
      516 or later, and leave the veto alone until then. The paragraphs below are the reasoning
      from before that fix.

      That second shape is the suspect: a stale deactivation broadcast from the snooze that
      just ended, landing on the one just armed. `reconcileRuleStatus` already re-reads
      `ruleActivation` to veto exactly this, and the veto did not hold — meaning the read-back
      did not see the rule active on a snooze armed 1.5s earlier. **Not yet proven**; the
      logging landed first, deliberately, because tightening that veto the wrong way means
      ignoring a real "the user turned Do Not Disturb off" and leaving the phone silent, which
      is principle 1's failure.

      Mechanisms the maintainer named:
      - **Make it work** — fix the veto so a late broadcast cannot end a newer snooze. Narrowest,
        and does nothing about a genuine double-tap. Still open: it is the `DND_TURNED_OFF`
        shape's fix, and that shape is not proven yet.
      - **Inert controls** while a transition is in flight — **chosen for the tile only**
        (maintainer, 2026-10-13; `SPEC.md` §7): a tile tap within 500 ms of the last one the
        tile acted on is ignored and logged. The broader version, every control inert, was set
        aside because it would delay `End now` too, which §7 promises is instant. The
        end-condition rows already do this (`committing` disables them).
      - **An operation queue**, so arms, ends and cap changes serialize instead of racing.
        Largest, and the only one that covers taps arriving from three surfaces at once. Not
        taken.

      **The tile gate may not be what caught the capture's `MANUAL` endings.** They came about
      2.4 s after the chosen end applied, which a 500 ms window would not cover, and the
      app's pinned `Snooze` and `End now` share one slot, so a fast second tap there flips the
      same way — left instant on purpose (§7). The tap lines in the debug log (`tap: … from the
      tile`, `tap: … ignored`) say which surface the next stray end came from; widen the fix
      only once one does.

      Whatever is chosen, `DND_TURNED_OFF` is currently a *silent* ending — no notification,
      because the user is assumed to have done it themselves (`SnoozeNotifications`). If it can
      fire spuriously, that assumption is what makes it silently wrong, and the ending needs to
      say something either way.

- [ ] **Consider deleting the bottom sheet** (maintainer, 2026-09-08, asked for alongside the
      entry above). The main screen now offers everything the sheet does and two things it does
      not — meeting rows, and a departure choice that actually commits — so the sheet is no
      longer the only place a snooze can be refined.

      What argues against deleting it: the sheet is the **only** refinement a tile user ever
      sees, and the tile-first user who never opens the app is exactly who `SPEC.md` D9 was
      written for. Deleting it would mean the shade arms and nothing more, with the app the only
      way to say anything about the end — which is the split D9 exists to avoid, in the other
      direction. What argues for it: two surfaces for one decision is two things to keep in step,
      the sheet's own `Until I leave` row is a no-op that reads like a control, and the setting
      that gates it (`Ask when to unsnooze`) is one more thing to explain.

      A middle option worth costing before either: keep the sheet but make the tile open the app
      screen instead, so there is one refinement surface reached two ways. That trades a
      transparent activity for a full one on the arm path, which §6.9 has opinions about.

- [x] **Should the stepper be able to lengthen a cap too?** Yes (maintainer, 2026-09-11: "the
      plus button should always be available to increase that time"). Its ceiling was the cap the
      snooze currently carried, so a chosen time lowered the ceiling along with the cap and one
      tap of `−` was permanent — the only way back was `Until I leave` followed by stepping down
      again. The ceiling is now `capCeilingAt`, the §7 backstop the snooze armed with and the same
      one `+30 min` clamps to, and the service moves the cap in whichever direction the chosen
      time lies. `EndCondition.offersAChoice` moved to the ceiling for the same reason: asked of
      the cap, a snooze stepped down to half an hour lost its rows exactly where the way back out
      is what the user wants. Nothing new is reachable — the backstop is where the snooze was
      always going to end. `SPEC.md` §4.4 and §7 record it.

- [ ] **Should tapping the tile arm, or show the sheet first?** (maintainer, 2026-09-08:
      *"yes for now tapping the tile starts the snooze, that was what I had in mind, but I
      haven't validated that with users yet so it's open to change"*, then *"maybe tapping the
      tile should just show the sheet idk"*.) Arm-first is what `SPEC.md` D9 specifies and what
      ships: one tap from the shade with nothing in the way is goal 1, and a sheet that has to be
      answered before anything is silenced makes the fast path slower for every user in order to
      serve the one who wanted a different end. Sheet-first would make the choice explicit and
      would make the sheet the obvious place to look, at the cost of the thing the product is
      for. Left as it is until there is a user to ask.

- [x] **How loud a snooze may be** (`SPEC.md` §5.9) — a ceiling of `Ring` / `Vibrate` /
      `Silent`, defaulting to `Vibrate`, applied to the global ringer
      mode for the duration of a snooze and handed back at the end. Driven from
      `setSnoozed`, so every arm and release in the app gets it. Needs no new permission:
      `setRingerMode` is gated on the same notification-policy access §5.2 already
      requires.

- [ ] **Decide what to do about leaving `RINGER_MODE_SILENT` on a `Silent`-ceiling
      release** (Codex, PR #176 — P1; needs a maintainer decision *and* a device check).

      The mechanics are not in dispute. A `Silent` ceiling borrows from `NORMAL` or
      `VIBRATE` and sets `SILENT`, so the hand-back is a silent-to-audible transition —
      and `AudioManager.setRingerMode`'s own reference says that from API 24 onward
      "ringer mode adjustments that would toggle Do Not Disturb are not allowed unless
      the app has been granted Notification Policy Access". Snoozemo *has* that grant,
      so such an adjustment is permitted rather than blocked. If that coupling is still
      live on API 35+, the hand-back could turn off a manual Do Not Disturb or another
      app's rule — breaking `SPEC.md` §5.6, one of the three hard invariants.

      **Established on a device, 2026-09-11 — it is an unclosed hole.** This used to
      read "what could not be established here", the coupling's survival on API 35+
      being unreadable from the docs with `android.googlesource.com` blocked. A
      maintainer capture on a Pixel 10 Pro (API 37) settled it: writing the ceiling
      while Snoozemo's own rule was active turned Do Not Disturb off and deactivated
      the rule within milliseconds (item 6a). So the coupling is live, and **broader
      than this item assumed** — it fires on a plain `VIBRATE` ceiling, not only on
      the silent-to-audible transition, and in both directions.

      **What that changes here**: the exposure is no longer hypothetical, and it is no
      longer `Silent`-only. Any ringer write this app makes while *any* Do Not Disturb
      source is active can turn that source off, so the §5.6 breach reaches the arm
      path too (arming on a phone that already has a bedtime schedule running) and
      `RE_QUIET` (a refused release that re-applies the ceiling under our own active
      rule). The arm's *own* rule is no longer at risk — `SPEC.md` §5.9 now applies the
      ceiling before the rule goes on — but that ordering cannot help the two cases
      above, where zen is already on for someone else's reason.

      **What is still open** is the same decision, now with a wider blast radius and
      one fewer unknown: the device check below is what says whether another source
      actually survives our write.

      **Why no mitigation was shipped.** The obvious one — release our rule first, then
      hand the ringer back only if `getCurrentInterruptionFilter()` reads
      `INTERRUPTION_FILTER_ALL` — reads the filter immediately after
      `setAutomaticZenRuleState(STATE_FALSE)` and so races the platform's own
      recomputation. A stale non-`ALL` read defers the hand-back, and deferring leaves
      the phone silent after the snooze it was told had ended: that trades a *possible*
      breach of §5.6 for a *likely* breach of principle 1, which is the worse of the
      two. Enumerating the other rules instead needs an answer about how manual Do Not
      Disturb is represented on API 35+ that could not be pinned down either.

      **The choices, and what each costs**: ship `Silent` as it is and accept the
      exposure (it needs `Silent` chosen *and* another Do Not Disturb source active at
      the same time); defer the hand-back behind a filter read and accept the
      principle-1 risk above; or drop the `Silent` option and cap the ceiling at
      vibrate, which removes a capability the maintainer asked for by name. Not resolved
      either way here, per *Working with PRs*: a genuine conflict between a rule and
      what the product needs is the maintainer's call.

      **The device check that would settle it**: with a manual Do Not Disturb (or a
      bedtime schedule) active, arm a `Silent`-ceiling snooze and end it — then look at
      whether the other source is still on. Worth doing on both a Pixel and a One UI
      device, since this is exactly the kind of behavior an OEM fork diverges on. Now
      worth running on the **arm** as well as the release, and with a `Vibrate` ceiling
      as well as `Silent`, since 6a showed the coupling is not particular about either.

- [ ] **Apply a changed ceiling to a snooze already running.** Today the choice governs
      the next snooze; changing it mid-snooze does nothing until then, which is the one
      thing a user testing the feature is most likely to try.

      Deferred rather than guessed at, because the ordering does not obviously work.
      Retargeting a live loan has to move two things — the record and the ringer — and a
      process death between them leaves the record naming the old mode over a phone in the
      new one, or the reverse. Either way the next release cannot tell a stale loan from
      the user's own mid-snooze change (§5.9's rule 3), so it would either override a
      deliberate choice or leave the phone quiet. What would fix it is making the record
      able to name *both* modes across the change, or accepting a coarser "is this any
      mode we could have set" test — neither is a five-minute call, and the cost of
      getting it wrong is exactly the failure §5.9 exists to prevent.

- [ ] **Round the end-condition seed to 15 minutes on epoch millis, not 30 on the wall
      clock.** Open question raised by the maintainer (2026-08-28), not yet decided.

      `EndCondition.roundToHalfHour` rounds the seeded end time on the **local wall
      clock**, and its stated reason is that a 30-minute grid over epoch millis only
      lines up with the user's own :00 and :30 in zones whose offset is a whole half
      hour — the three-quarter-hour zones break. That reason is correct, and it is what
      forces the domain layer to resolve daylight-saving gaps and overlaps
      (`zone.rules.getValidOffsets`, the fall-back test) for what is ultimately a
      cosmetic nicety: a suggested time that reads as `2:30` rather than `2:17`.

      A 15-minute grid appears to dissolve it. Measured against the JDK's tz database —
      every zone's current offset plus its next four transitions — all 40 distinct
      offsets are whole multiples of 15 minutes, and exactly four are not multiples of
      30: `+05:45` (Nepal), `+08:45` (Eucla), `+12:45` and `+13:45` (Chatham). So a
      15-minute grid laid over epoch millis lands on local :00/:15/:30/:45 in every
      zone, and the rounding becomes a pure `Instant` → `Instant` operation with no
      `ZoneId` argument at all.

      What that would delete: the wall-clock round trip and the gap/overlap resolution
      with its `getValidOffsets` candidate search. The sub-minute truncation goes too —
      rounding millis to the nearest 900,000 handles `13:59:59.9` without a special
      case. The floor/ceiling clamping is untouched.

      What would **not** be deleted is the `seeds forward through a daylight-saving
      fall-back` test (Codex on PR #127). A tap inside the repeated hour is a real
      clock-change case whatever the rounding does, and what that test asserts — that
      the user is offered a future time near the intended one, not a past or clamped
      one — has to keep holding. Its expected seed changes with the grid; the test
      itself is retargeted, not dropped.

      What it would change for the user: seeds land on quarter hours instead of half
      hours. `SEED_AHEAD` is one hour (`EndCondition.kt`, `SPEC.md` §4.4), and a
      quarter-hour grid lands nearer to it than a half-hour one does — a tap at 13:12
      would offer 14:15 rather than 14:00, three minutes off the intended hour instead
      of twelve.

      That cuts both ways, and the counter-argument is the stronger half (Codex on
      PR #127). `STEP` stays 30 minutes, so a seed landing on `:15` or `:45` puts every
      reachable time on that grid — 13:45, 14:15, 14:45 — and the user can no longer
      `−`/`+` their way to 14:00 or 14:30 at all. Common meeting endpoints become
      unreachable from a seed that a quarter-hour grid made *nearer* to the target.
      Taking the change therefore means either accepting that, or moving `STEP` to 15
      minutes and doubling the taps to cross an hour. Either way it is a visible change
      to the sheet and so a product call.

      The one caveat worth stating: 15-minute alignment is a property of the current tz
      database, not a guarantee of it. No zone has used an offset off a 15-minute
      boundary since 1979 — Kiritimati sat at `-10:40` until 1979-10-01, later than
      Liberia's `-00:44:30`, which ended in 1972. If one ever did, the seed would be
      cosmetically ragged there — never unsafe, since the cap is epoch arithmetic and
      unaffected either way.

- [x] **Split the permission-setup rows from the Arm/Release view** (maintainer, 2026-08-22).
      **Landed** (maintainer, 2026-08-23) as three screens rather than the two the placeholder
      above weighed: `MainScreen` (the tile-equivalent Arm/Release control, a banner for the one
      required-and-missing permission, the tile banner, Settings entry), `PermissionsScreen` (the
      interstitial — the DND/notification/location setup rows, reached automatically the first
      time DND access reads as missing, or from Settings any time after), and `SettingsScreen`
      (the permanent tile row, the debug-log switch, the Permissions entry). Resolves the rename
      below as a side effect — the `DebugScreen` composable and file are gone, replaced by these
      three named ones and a shared `SharedComponents.kt` — but the `debug_*` string IDs still
      carry the old name; see below. **Does not** resolve "only one of `Snooze`/`End snooze`
      should show at a time" below — deliberately: `MainScreen`'s buttons keep the exact gating
      the old `DebugScreen` had (both render only once `access == PolicyAccess.GRANTED`), so this
      split stays scoped to moving the screens apart and doesn't also make that design call.
      - **The routing decision**: `MainActivity` auto-navigates to `PermissionsScreen` once, the
        first time a fresh DND-access reading comes back missing — not on every later revocation,
        which lands on `MainScreen`'s banner instead (`SPEC.md` §8.2's own recovery path, so a
        snooze that loses access mid-run doesn't yank the user off whatever they were doing).
        There is no persisted "onboarding complete" flag: nothing forces the interstitial once DND
        access is granted, and there's no cost to asking again on a later cold start if it still
        isn't (D7, "fail open" — never trap, never nag past what the state actually requires).
- [ ] **Screen-navigation lag: the previous screen visibly ghosts behind the new one for about a
      second when switching between `MainScreen`/`SettingsScreen`/`PermissionsScreen`** (user
      report, 2026-08-23). Still not reproduced — no emulator or device in this sandbox. Two rounds
      of investigation have ruled out several *specific* mechanisms (Codex, PR #94: this is a
      correction, not a claim that every software cause is closed — recomposition cost, layout
      cost, cold-JIT paths, and in-budget wrong-pixel rendering are all still open below):
      - No animation or layer-caching API is used anywhere in the app at all —
        `Crossfade`/`AnimatedContent`/`AnimatedVisibility`/`updateTransition`/`animate*AsState`/
        `graphicsLayer`/`drawWithCache`/`RenderEffect` all return zero matches repo-wide (checked
        by grep across every `.kt` file, not just `:app`'s `ui` package). `MainActivity` switches
        screens with a plain, unanimated `when (screen)` inside one `Surface`; none of the three
        screens or `SnoozemoTheme` do I/O or a blocking call in composition that could stall the
        main thread long enough to leave a stale frame on screen — `SnoozemoTheme`'s own
        `remember`-less `ColorScheme` rebuild (real, but only fires when dark mode itself changes,
        never on a screen switch) was found and fixed in PR #93 regardless.
      - **Predictive back is not the cause, and this is no longer a guess.** Read the actual
        `androidx.activity:activity-compose:1.13.0` sources (`BackHandler.kt`,
        `internal/BackHandlerCompat.kt`, `internal/BackHandlerDispatcherCompat.kt`, pulled from
        `maven.google.com` rather than assumed): `BackHandler` *does* register through the new
        `NavigationEventDispatcher`, which does participate in the platform's predictive-back
        protocol — but `BackHandlerCompat.onBackStarted`/`onBackProgressed` are no-ops unless a
        subclass overrides them, and `ComposeBackHandler` (what `BackHandler` actually
        instantiates) only overrides `onBackCompleted`. A callback that intercepts back this way
        keeps the current `Activity` from ever finishing, and the system draws no preview of its
        own for a back press an app callback fully owns — the predictive-back *scale-and-reveal*
        chrome is a courtesy the app opts into by implementing the progress callbacks itself, not
        something the platform imposes on an intercepting callback that ignores them. So this
        rules out predictive back for the back-gesture direction, and a forward tap
        (`onOpenSettings`/`onOpenPermissions`) never touches the back dispatcher at all. The
        `PredictiveBackHandler` alternative API this file previously suggested trying would change
        nothing here for the same reason.
      - `androidx.compose.ui:ui:1.12.0`'s release notes (fetched from
        `developer.android.com/jetpack/androidx/releases/compose-ui`) carry no bug fix or known
        issue about stale frames, ghosting, or `AndroidComposeView` layer invalidation anywhere
        near this version.
      - The notification's content `PendingIntent` already uses `FLAG_ACTIVITY_CLEAR_TOP`, so it
        can't be stacking a second `MainActivity` instance either.

      An OLED-panel or OEM-chrome explanation was floated here and then dropped (maintainer,
      2026-08-23: "I haven't seen this in any other app") — a fair challenge, since a real
      hardware or system-skin effect would show up across every app on the phone, not just this
      one, and it doesn't. **What actually is different about this app is the build it's tested
      as**: when this entry was written `app/build.gradle.kts` turned R8 off outright, so *every*
      build the pipeline could produce — debug or release, CI or local — was unminified and
      unshrunk, and carried no *app-specific* baseline profile of its own (Codex, PR #94: Compose's own library code ships with a default profile baked into its
      AARs regardless — the gap here is app code, `MainScreen`/`SettingsScreen`/`PermissionsScreen`
      and their hot paths, never being AOT-hinted, not Compose itself running fully uncompiled).
      That is a real, well-documented source of visibly slower recomposition/layout than a typical
      installed app ever shows a user, because a normal Play-Store app on the same phone is
      R8-shrunk and often ships its own profile too — a different performance class entirely,
      unrelated to Compose itself being at fault. This fits "not in any other app" far better than
      a hardware artifact would: most other apps on the phone are either not Compose, or are optimized release builds
      from the store, or both, while every Snoozemo build tested so far is neither. **Still needs a
      device to confirm**, and profiling is still the way in — but now pointed at a sharper
      question than "is this a real frame or a display artifact": `adb shell dumpsys gfxinfo
      <package> reset` immediately before reproducing one tap, then `adb shell dumpsys gfxinfo
      <package> framestats` right after — `framestats` is a ring buffer of the last ~120 frames,
      not a live capture of "the exact tap" (Codex, PR #94), so without resetting first an
      unrelated earlier miss can be mistaken for this one. A miss there would show one of these
      screens actually missing its
      frame deadline on an unoptimized build — that's the timing question, and timing is all it
      answers: `framestats` reports per-stage pipeline timestamps (input, animation, layout/measure,
      draw, sync, GPU work), not which stage or which composable is responsible (Codex, PR #94:
      `framestats` alone can't attribute a miss to Compose/layout specifically). Attributing a miss
      to a stage needs a Compose-aware system trace (Android Studio's System Trace/Perfetto with
      composition tracing enabled); Layout Inspector's Recomposition Counts is neither of these —
      it reports recompose/skip *frequency*, not cost, so a cheap composable recomposing often can
      outrank an expensive one that recomposes rarely (Codex, PR #94, twice now on this same tool:
      it doesn't measure elapsed time and doesn't attribute cost either) — it's for spotting
      excessive recomposition as a candidate cause, never for confirming or localizing a slow one;
      only a trace's own per-composable timing does that. `<package>`
      is `app.snoozemo.debug` for a locally-built `assembleDebug` install (Codex, PR #94:
      `app/build.gradle.kts`'s debug block adds the `.debug` suffix, so plain `app.snoozemo` reads
      an uninstalled or co-installed-release package and returns no relevant frames) — `app.snoozemo`
      itself only for a `play`/`direct` release build. And if the reading comes back slow,
      **that makes R8 an experiment to run, not yet a fix to declare** (Codex, PR #94): a slow
      frame shows only that something missed its budget, not that shrinking is what would have
      saved it — plenty of slow-frame causes (excessive recomposition from unstable parameters, a
      genuinely expensive layout pass, a cold-JIT code path) can persist despite R8 rather than
      being resolved by it (Codex, PR #94: R8's inlining and simplification can still touch these
      paths, so "unaffected" overclaims what a slow `framestats` reading alone would show — the
      point is that a slow reading doesn't confirm shrinking *would* fix it, not that shrinking
      *can't*). Confirm with an R8-on/R8-off comparison, or a trace that actually attributes the
      delay to code shrinking changes, rather than reading a slow `framestats` result as proof
      that shrinking was the missing piece.
      **R8 has since landed (Phase 6 below), which changes what to test rather than closing this.**
      R8 has landed, which makes the R8-on/R8-off comparison the sentence above asks for
      possible — but **only between release builds** (Codex, PR #121). A debug APK is never an
      arm of it, whichever way it was built: AGP disables optimization and obfuscation for any
      debuggable build, so a minified debug APK differs from an unminified one by the shrinker
      alone, and a ghost that survives that comparison could still be caused by code the release
      optimizer would have changed. That experiment now needs a build the repo does not have.
      Release minifies on every machine (PR #122), so `./gradlew assembleRelease` and
      `CI=true ./gradlew assembleRelease` are the same R8-on build and comparing them measures
      nothing; `isCiBuild` is gone, so there is no flag left to flip. Getting an R8-off arm
      means a dedicated non-debuggable benchmark build type — debuggable is not an option, since
      AGP disables optimization and obfuscation for any debuggable build — or a temporary local
      edit to `isMinifyEnabled` that is never committed. Note also
      that R8 ships no app-specific baseline profile either way, so the AOT-hinting half of the
      gap described above is untouched by any of this.
      A fast result there narrows the field a different way — it rules out a slow
      composition/layout pass, but `framestats` and HWUI's profile bars measure frame *duration*,
      not frame *contents*, so they cannot on their own clear a defect that renders wrong pixels
      within budget. A fast result still needs actual pixel-level evidence — a screen recording
      (`adb shell screenrecord`) slowed down around the tap — before concluding the cause sits
      outside this codebase. Every timing or hierarchy tool this entry considered (`framestats`,
      HWUI's profile bars, a Perfetto/system trace, Android Studio's Layout Inspector) records
      duration, events, or a view/recomposition snapshot, never a replayable sequence of rendered
      pixels (Codex, PR #94, across three rounds catching each one in turn) — a recording is the
      only one of these that can actually show the ghost after it's gone.
- [x] **`MainScreen` shows the current snooze's status** (maintainer, 2026-08-23) — the comment
      left on the screen split above suggested this needed presence tracking (Phase 3) first;
      it didn't, since `ActiveSnooze.mode`, `.placeName` and `.remaining()` are already populated on
      every record today, duration-only snoozes included. **Landed**: `MainScreen` shows the mode
      line (`Ends when you leave` / `Wi-Fi only` / `Timer only`) and the remaining time whenever a
      snooze is running, reusing the exact copy the ongoing notification and the tile already use
      (`SPEC.md` §4.3) rather than inventing a third phrasing. Not a live per-second countdown — it
      repaints on a record change and on a once-a-minute tick while the activity is visible
      (Codex, PR #87), matching the display's own granularity rather than the notification's own
      chronometer, which stays the one live countdown. Place name is deliberately left out: it is
      always literally `"Here"` today (saved/named places are unbuilt — "Saved places" below), and
      the notification doesn't show it either, so surfacing it here first would only read as
      filler — it will render for free once saved places land, no `MainScreen` change needed then.
      - **To-do (maintainer, 2026-08-23): reconsider ticking every second instead of once a minute.**
        Not a correctness question — a faster tick is fine either way — purely whether the display
        should ever show seconds, motivated by matching the ongoing notification's own chronometer
        rather than reading coarser than it. Minutes-only stands until that's revisited (maintainer,
        same day: "minutes is fine").
      - **To-do (maintainer, 2026-08-23): reconsider the `Wi-Fi only` copy itself.** Maybe
        `Ends when disconnected from {network}` reads better than the generic mode label — it
        names the actual condition rather than the mechanism. Raised alongside a further idea
        worth exploring together: **stating every end condition at once as a list**, rather than
        one mode label standing in for whichever single condition currently governs. Maintainer's
        sketch:
        ```
        Ends
        * when you leave
        * when {network} disconnects
        * when {event name} ends
        * in 1 hour
        ```
        Interacts with two things already tracked separately: `FULL`/`WIFI_ONLY`/`DURATION_ONLY`
        are today an internal capability ceiling that collapses to one label, not necessarily the
        shape user-facing copy should take, and the "{event name} ends" line is **calendar-seeded
        end times** above — unbuilt, waiting on the Play declarations. Not started: needs new copy
        (proposed in chat, approved, then translated — *Translations*) and touches the
        notification/tile too if adopted there, not just `MainScreen`.
- [x] **Only one of `Snooze` / `End snooze` should show at a time** (maintainer, 2026-08-22;
      **landed 2026-08-30 under autopilot** — see *Decisions needing review*). Both used to
      render whenever DND access was granted, with `Snooze` merely disabling itself during a
      snooze and `End snooze` always shown. The split is now on `snoozing == false`, not on
      `snoozing == true`, and that asymmetry is the design: `End snooze` is the one guaranteed
      way to un-silence the phone (`SPEC.md` §7, idempotent), so it may only vanish where the
      screen is *confident* nothing is running — an unread record keeps it. `Snooze` takes the
      opposite treatment, appearing only on that same confident reading, because arming over a
      snooze the screen has not read is how a user loses their cap. `SPEC.md` §4.7 records it.
- [x] **Resolved 2026-08-24 (maintainer) — granted-status text is one word app-wide: `Allow` /
      `Allowed`.** `PermissionsScreen` used to carry two — `Granted` for Do Not Disturb access
      (paired with its own `Grant` action, since that one is a Settings toggle, not a runtime
      prompt) and `Allowed` for notifications and location (paired with `Allow`). The distinction
      cost the user two words to track and told them nothing they needed to act on the row, so
      `setup_action_grant` and `setup_dnd_granted` are gone — every row now says `Allow` while
      something is left to do and `Allowed` once it's in place, whichever mechanism gets it there
      (`SPEC.md` §5.2).
- [x] **Rename `debug_arm`, `debug_release` and the other `debug_*` string IDs**
      (maintainer, 2026-08-22; narrowed 2026-08-23 now the composable rename above has landed).
      **Landed** (2026-08-23) as `arm`, `release`, `rule_failed`, `rule_disabled` — topic-named
      rather than screen-prefixed (maintainer, 2026-08-23: naming a string after whichever
      composable currently renders it is what produced `debug_*` outliving `DebugScreen` in the
      first place). Swept the same fix over the screen split's own new strings while in here:
      `permissions_screen_title` → `permissions_title`, `settings_screen_title` →
      `settings_title`, `main_dnd_banner_title` → `dnd_banner_title` — the last one paired with
      `tile_banner_title`, the sibling banner that already had this right.
- [x] The two rows (`until <time>` seeded at now + 1 h rounded to the half hour, and
      `until I leave`), with `−` / `+` in 30-minute steps, floored at 30 min from now and
      ceilinged at the 8 h backstop. **Landed 2026-08-25** as `EndCondition` in `:core` (the
      seeding, stepping and clamping, with no Android in it) and `EndConditionSheetContent`
      in `:app` (stateless, handed a condition and reporting taps). One property worth
      knowing rather than rediscovering: rounding the seed onto the half hour can leave as
      little as 45 minutes of headroom above the floor, and a step is 30 — so on a tap at
      13:12, whose seed is 14:00, `−` is legitimately dead, because the value below it is
      18 minutes out. It disables rather than clamping onto a ragged 13:42.
- [x] Choosing a time **moves the cap**. **Landed** as `SnoozeController.lowerCapTo` — the
      mirror of `extendTo`, refusing the opposite direction — driven by
      `SnoozeService.ACTION_SET_CAP`, which re-arms the alarm, then writes the record, then
      tells the controller, in that order and with `+30 min`'s own rollback.
      **Superseded 2026-09-11 on the half about tracking**: this said a chosen time does not
      disable departure tracking and that whichever exit comes first wins, which was true as
      built and is not any more — a chosen time now replaces both event exits (`SPEC.md`
      §4.4), so there *is* something said to the presence engine. Left in place rather than
      rewritten, because what landed here is still what landed; the reversal is recorded
      under *Decide what tapping an end condition means*.
- [x] Dismissing the sheet, or never seeing it, leaves the user correctly snoozed. The scrim
      and the back gesture both just finish the activity; the snooze was armed before the
      sheet existed.
- [x] Setting to disable the sheet entirely — the trampoline then finishes in `onCreate`.
      **Landed 2026-08-25, and inverted: the sheet is off by default** (maintainer, same day),
      so the setting turns it *on* rather than off. `Ask when to unsnooze` on `SettingsScreen`,
      backed by `EndSheetStore`'s own one-key file. The trampoline reads it from the posted
      block, after the service start and never before it, so the gate is off the arm path by
      construction — and on a default install this activity draws nothing at all, exactly as
      it did before the sheet existed. Overlaps `SettingsScreen.kt` with PR #113; the new row
      is kept in that file rather than `SharedComponents.kt`, which #113 is restructuring.
- [x] Screenshot tests for the sheet, wired into the CI allow-list.
      `EndConditionSheetScreenshotTest` records the seeded sheet, the sheet at its floor
      (a disabled `−`), and a refused commit.
- [x] The sheet handles its own insets. It arrives in the trampoline, whose theme is transparent
      and now follows dark mode, but which deliberately declares no edge-to-edge of its own —
      nothing may run between `onCreate` and the service start (`SPEC.md` §6.9), so the call
      belongs after it, in the same posted block the sheet is rendered from. **Landed** that
      way: `enableEdgeToEdge` runs inside `showEndConditionSheet`, and the sheet carries
      `navigationBarsPadding`.

- [ ] **Say what `Until I move` and `Until I leave` actually do, next to the rows themselves**
      (maintainer, 2026-09-11). The two read as near-synonyms and are not: one ends on any
      movement away from the anchor, the other on leaving the place. A user picking between
      them has nothing to go on but the words, and the words are the whole difference.
      A help affordance on each row rather than a line of body copy under them — the sheet is
      already tight, and *Concise copy* and the maintainer's standing rule on explanatory
      blurbs both point away from prose beside a control. Copy needs approving before it is
      translated (*Translations*), and it wants deciding alongside the headline that follows
      the choice. Half of that is now done: a snooze that also ends on movement says so, on the
      card and in the shade (PR #262). What is left is this copy. **The time rows are no longer
      part of it** (2026-09-11): they used to leave the card reading `Snoozing until you leave`
      after the user picked a time, and that is fixed at the source rather than in copy — a
      chosen time now takes departure off, so the card names the timer because the timer is
      what ends the snooze. What still waits on *Decide what tapping an end condition means*
      below is the `Until I move` row, the one direction of the replacement model still open.
- [x] **The top time row opens on the running snooze's own end when time is what ends it**
      (maintainer, 2026-09-13; PR #277). A chosen timer, or a backstop promoted to the
      effective end because departure lost its fix (`effectiveMode == DURATION_ONLY`, no motion
      exit), opens the row on that end rather than an hour out; a snooze still ending on
      departure with a fix, or on motion, keeps the hour-out seed, since its cap is a passive
      backstop. See `SPEC.md` §4.4.
- [x] **Drop the failsafe countdown until it is the plan — follow-up to PR #277** (maintainer,
      2026-09-13). The countdown (`SnoozeStatus`'s `Xh Ym left` and the notification chronometer)
      used to show on every running snooze, which for an active location or motion snooze is a
      countdown to the passive 8-hour failsafe — the backstop, not the plan. Now shown only when
      the cap is a real deadline (`ActiveSnooze.capCountdownShown` — the effective end
      `capIsEffectiveEnd`: a chosen timer or a promoted failsafe; **or** a cap shortened below the
      ceiling, which only a chosen time does, so a chosen deadline shows even behind an armed exit).
      The **seed** stays on the narrower `capIsEffectiveEnd` — the top time row opens on the plan.
      The tile keeps its narrower `Timer only` qualifier (`claimsTimerOnly`) rather than a bare
      countdown it has no copy for; the other two surfaces carry the shortened-cap countdown.
      **Dropped rather than deemphasized** (the original framing above): a failsafe deadline shown
      quietly is still a deadline shown, and each surface already says *how* the snooze ends. See
      `SPEC.md` §4.2. The display broadened to `capCountdownShown` (from a first attempt at a single
      `capIsEffectiveEnd` gate) because exit/time exclusivity cannot be made absolute: a `PARTIAL`
      exit-removal failure or a process death mid-"Until I move" leaves a shortened cap behind an
      exit that `capIsEffectiveEnd` would hide (Codex, PR #278).
- [x] **Idempotent, origin-agnostic cap check — option (b), landed in PR #278**
      (maintainer, 2026-09-13, choosing (b)). Replaced the option-(a) origin gate: the
      cap check now reconciles the alarm to the record's cap and re-arms-or-fails-open by
      whether the cap is actually covered — comparing the record's cap against the cap
      this process last successfully armed (the in-process `capAlarmArmedFor`), reading
      **no metadata off the alarm** — rather than by who woke it. That closed the backstop
      case (#6), the no-service `releaseDirectly` mislabel (#7), and the
      duplicate-alarm-delivery case (#8), which origin gating could not tell from a real
      delivery, at once. Carrying no alarm metadata also deleted, as a class, a first-cut
      mechanism that keyed on a deadline carried on the fired alarm's intent: it both left
      the initial pre-arm untagged (#9) and let `FLAG_UPDATE_CURRENT` mutate the live
      alarm's extras before the schedule could throw (#11); the pre-arm now records its own
      cap instead. The no-service fallback (`capReleaseFallback`) reconciles the same way
      but **fails open** on a refused re-arm — it has no in-process record to tell a
      covered duplicate from an uncovered spent alarm, so principle 1 resolves the
      ambiguity toward ending rather than leaving DND on the deferrable backstop past the
      cap (the escalate-the-uncovered-fallback P1). Tested in `SnoozeServiceMotionEndTest`
      (heal, fail-open, backstop, duplicate, the fresh-arm pre-arm path) and
      `SnoozeServicePresenceTest` (the no-service fallback re-arming, ending a capped
      snooze, and failing open on a refused re-arm). History below.
      PR #278's sixth finding was
      that `ACTION_CHECK_CAP` is driven by two callers — a fired cap alarm (a spent
      one-shot) and the periodic backstop (the real alarm still scheduled) — but
      `rescheduleIfUnfinished` treated them alike, so a backstop poke whose *redundant*
      re-arm was transiently refused ended a healthy snooze. Fixed with option (a): mark
      the fired-alarm origin (`EXTRA_FROM_CAP_ALARM`) so only an alarm-originated check
      re-arms-or-fails-open an unexpired snooze; a backstop poke does nothing on one
      (the live alarm still ends it). Chosen over (b) because finding #6 was itself a
      regression from finding #5's consolidation, so another rethink of the
      safety-critical cap path risked a #7. But this is the sixth finding in one
      mechanism and the second regression-from-a-fix — a design signal. Option (b):
      make the cap check idempotent and origin-agnostic — "reconcile the exact alarm to
      the record's cap; fail open only when the record's cap genuinely cannot be
      scheduled" — deleting the "who woke us / is the one-shot spent" question across
      `extend`, `applyChosenEnd`'s rollback, `restoreCapToFailsafe`, and the backstop
      path at once, rather than gating each by origin. Planned as its own PR; the maintainer chose
      to land it in #278 instead (2026-09-13, "B"), heavily tested.
- [x] **Tile subtitle names how the snooze ends — the `Until …` family** (maintainer,
      2026-09-13/14). Dropped the redundant `Timer only ·` and made all three end conditions read as
      one family: a timer shows its **absolute end time** (`Until 10:30`, device 12/24-hour format,
      no countdown to go stale), and a watched snooze names its **exit** (`Until you leave` /
      `Until you move`) rather than fronting the passive failsafe time. Reverses the earlier SPEC
      §4.2 "tile keeps the `Timer only` qualifier / shows no subtitle for a watched snooze" position;
      §4.2 rewritten with the reason. Tile-only (`TileSnapshot`); the status line and notification are
      unchanged. Device verification still owed (Quick Settings truncates hard — the subtitle
      marquees on the maintainer's phone). New copy carries the deferral markers until translated.
- [x] **Tile: a live readout beside the exit — `Until you leave · 45 m to go`** (maintainer,
      2026-09-14; deferred from the `Until …` change above). For a departure snooze, show the
      distance-remaining the ongoing card already computes (`distanceSubText`: the meters/feet *to
      go*, or `leaving` / `on Wi-Fi` / nothing) after the exit label. Snapshot-at-open, like the rest
      of the tile — no live tile repaint on presence updates. The work is the plumbing, not the copy:
      `:tile` depends on `:core`/`:dnd`, **not** `:app`, so it cannot call `:app`'s distance
      formatter — `:app` would persist the formatted readout (stamped with the snooze's `startedAt`
      so a stale one from a prior snooze is ignored) to a store the tile reads at shade-open. Motion
      has no distance/time-to-go, so `Until you move` stays bare — the one exit with no readout.
      Its own PR; verify truncation/marquee on a device for the longest string.
      **Done:** `:app` hands the card's top-row answer to a `TileReadoutStore` in `:tile` (off
      the arm path, stamped with the snooze's start), and the tile reads it at shade-open. The
      Wi-Fi and confirming states read `· on Wi-Fi` and `· leaving?` (English approved by the
      maintainer, 2026-10-11; translations still deferred). **Still owed:** the device check on
      truncation above.
- [x] **Tile: share the "front the time" decision with the model rather than re-deriving it**
      (Codex, PR #281; maintainer chose the shared-function option 2026-09-14). The tile's
      `claimsTimerOnly` re-derived whether to front a time from raw preference keys and drifted
      from `ActiveSnooze`'s authoritative `capCountdownShown` twice in one review: it ignored
      `WIFI_GRACE` (claimed a leave/move exit for a grace deadline) and ignored `timerOnlyRequested`
      + a shortened cap (claimed a sole exit over a chosen deadline in the durable PARTIAL state).
      #281 fixed both in-place; this change deletes the *class* by extracting the disjunction into
      one pure `capTimeFronted(timerOnlyRequested, capBelowCeiling, endsOnMotion, tracksDeparture)`
      in `:core` that both `capCountdownShown` and the tile consume — a new input reaches both at
      once. `tracksDeparture` stays each caller's to resolve, which is the one input they
      legitimately disagree on: the model reads `SETTLING` as not tracking (failsafe time fronts
      while capturing), the tile treats a *live* settling capture as tracking (shows the exit it is
      capturing an anchor for — SPEC §4.2). Behavior-preserving; `:core`'s `capCountdownShown`
      tests and the tile's `TileSnapshotModeTest` both pass unchanged, plus new `capTimeFronted`
      tests. Chose the shared function over `:app` persisting the answer to avoid a second copy of
      the same fact that could go stale.

## Phase 5 (M5) — Edge cases and degraded modes

- [x] **Restore the ringer automatically on Android 17** (maintainer, 2026-10-12 — decided:
      every snooze holds a `specialUse` foreground service from its arm to its end, `location`
      added while watching; SPEC.md §3.4, §5.9 rule 5). Starting one from the cap alarm was
      rejected: that alarm is inexact on purpose, and a background-started service would lack
      the while-in-use capability a target-37 build needs.
  - [ ] **Declare the `specialUse` foreground service in the Play Console** before the release
        that carries it reaches a review (maintainer action). The manifest's subtype reads
        "Restores the ringer mode when a Do Not Disturb snooze ends"; the declaration should say
        the same, with the Android 17 background-audio rule as the reason no other type fits.
  - [ ] **Device check on Android 17**: a timer-only snooze ending on its cap with the screen
        off restores the ringer with no tap, and `adb shell dumpsys audio` shows no
        `AudioHardening` entry for Snoozemo.
  - [ ] **Motion-only snoozes still claim `location`** (`SnoozeService.wantsLocationForeground`
        calls it a stated compromise): `specialUse` could now carry that process instead, but
        only if the Play declaration covers it — revisit with the declaration.

- [x] **Warn before a snooze ends — built** (maintainer, 2026-09-13; built 2026-10-13 on the
      maintainer's "vibrate when the snooze is ending, e.g. when there's 5 minutes left or we're
      confirming the geofence"). `SPEC.md` §4.3, *Ending soon*: a default-importance card on its
      own vibrate-only, DND-bypassing channel (`snooze_ending`), raised 5 minutes before the cap
      (chosen time **or** failsafe), when Wi-Fi grace starts, and when a departure is confirming
      (one qualifying fix out, §6.6). A bare Wi-Fi drop or geofence exit does not warn. Two calls
      the 2026-09-13 entry left open were settled by the new request rather than guessed:
      **the time-based end is included** (the maintainer named "5 minutes left"), and the
      response is a **buzzing notification** with actions, as decided then.
  - [x] **Approve the copy, then translate** (maintainer, 2026-10-13): `Snooze ending soon`,
        `Ends at %1$s`, `Wi-Fi lost`, `Looks like you're leaving`, `Still here`, `Couldn't
        update where you are`. The channel is named `Snooze ending soon` — the card's own
        title — with no description, like the other three; a first draft's description
        promised a buzz, which the user can switch off per channel. German landed with it.
  - [ ] **An in-app setting**, if the per-channel switch is not enough. The entry above asked for
        the warning "behind a setting", default undecided; today the platform's own channel
        toggle is the off switch and it defaults **on**. Decide whether Settings needs its own
        row (and its default) once the buzz has been lived with.
  - [ ] **Device check** — see *Hardware verification*, item 20.
- [x] **Surface the time-based failsafe too** (maintainer, 2026-09-13) — folded into the entry
      above: the 5-minute warning covers the failsafe as well as a chosen time, because a passive
      cap reaching its end is the surprise in question. At its ceiling it offers `End now` only;
      the backstop is not extendable (§7).
- [x] **A way to keep a location snooze going from the notification** (maintainer, 2026-10-13:
      "we should have a way to extend the snooze from the notification", and "for a location
      snooze can we use the existing extend radius logic?"). `+30 min` could never move a
      departure snooze — its cap arms at the ceiling — so its cards now offer `Still here`, the
      `Until I leave` retake, in that slot; a time-ending snooze keeps `+30 min`, and a card with
      neither that would work carries `End now` alone (`SPEC.md` §4.3).
- [ ] **Decide what tapping an end condition means** — maintainer, 2026-09-11, and the
      question behind the report that opened PR #262. **As raised**, the three rows had three
      different semantics, which is why neither the card nor the behavior matched the row the
      user tapped: `Until I leave` puts the duration cap *back* (the one control in the app that
      lengthens a snooze), `Until I move` *adds* an exit with no way to take it off again, and
      picking a time *lowers* the cap while leaving departure ending the snooze regardless. Two
      of those three have since been answered — see *Confirmed as the direction* below; a chosen
      time is also now the way to take a movement exit back off. The
      maintainer's reading is that tapping any row is clear intent to replace the current end
      conditions with the thing tapped — so picking a time would mean "quiet until then, even
      if I leave", which costs the cinema case (walk out at the interval, phone stays silent)
      unless the status line's promise is taken as enough. The duration cap is in scope too
      ("I'm not even too sure I like the default 8 hour backstop"), but it is a **separate**
      decision and a heavier one: the other three are UI semantics, while the cap is principle
      1's backstop and `SPEC.md` D7 — what still ends a snooze when every sensor has failed,
      a geofence never delivered, or the process was killed. Loosening it changes what happens
      when the app is broken, not what happens when it works. Settle the row semantics first,
      then the cap on its own evidence. `SPEC.md` §4.4 records today's behavior and moves with
      whatever is decided.

      **Confirmed as the direction (maintainer, 2026-09-11):** tapping a row replaces the current
      end conditions rather than adding to them. **Two of the three rows have landed**, not the
      model whole: `Until I leave` clears `endsOnMotion`, and a chosen time clears both the
      movement exit and departure tracking, so `Until (time)` starts or switches to a timer-only
      snooze ("The Until (time) button should start/switch to a timer only snooze"). The half
      that made this hard is gone — departure is a flag on the record now
      (`ActiveSnooze.endsOnDeparture`, kept apart from `mode`, which stays capability) rather
      than the tracking mode itself.

      **`Until I move` — half decided (maintainer, 2026-09-13, PR #278).** It is now mutually
      exclusive *with a chosen time*: tapping it drops any chosen time and restores the cap to the
      8h failsafe (`SnoozeService.restoreCapToFailsafe`), so "Until I move" carries the failsafe,
      never a parallel user-chosen end. That exclusivity is the normal case but not absolute — a
      `PARTIAL` exit-removal failure or a process death mid-replacement can leave a shortened cap
      behind an exit — so the countdown gate is the broader `capCountdownShown` (a cap below the
      ceiling shows even behind an exit). The restore is record-first (it lengthens, so it persists
      the ceiling before moving the alarm, and folds the intent clear into that write); a restore
      that cannot persist the ceiling keeps the armed exit and surfaces the failure for a retry
      (`showCouldNotSetEnd`) rather than unwinding a good exit, since `capCountdownShown` keeps the
      leftover cap visible and the unwinding machinery was its own source of findings (maintainer,
      "A" + surface-for-retry; Codex, PR #278). **What stays open is
      exit-vs-exit exclusivity**: `Until I move` still leaves departure armed (a leave+motion snooze
      ends on either over the failsafe), because making it clear departure too means a tap silently
      ending departure tracking — the direction that can leave a phone quiet after the user walks
      out — and it introduces a "no way back to leave" gap (no row switches motion→leave today).
      That half is a product call, not one for autopilot.

      **The cinema case is answered by the replacement model rather than accepted as a cost:**
      walk out at the interval and a snooze narrowed to a time does stay silent until that time,
      because that is what the row said it would do. What made the old behavior wrong was not
      which exit won but that the row promised one thing and the snooze did another. `Until I
      leave` is one tap away and is offered from the machinery's capability, so the way back is
      always there.

      **Still open:** what happens to a snooze whose replaced exit was the only one its tracking
      mode could serve — today a duration-only snooze simply has no `Until I leave` row, which
      is consistent but has not been looked at on a device. The duration cap stays a separate
      decision, below.

- [ ] **Should the failsafe be longer than 8 hours (e.g. 24h)?** — maintainer, 2026-09-13,
      discussed, not decided. The duration cap is D7's fail-open backstop and principle 1's last
      line of defense: what ends a snooze when every sensor has failed, a geofence never fired, or
      the process was killed. Its length is really *how long the phone may stay silent when
      everything else has broken*. Raising it to 24h **triples that exposure** — a silently-dead
      presence engine (permission revoked, One UI Sleeping Apps, an undelivered geofence) leaves
      the phone quiet for a day rather than 8h, which is exactly principle 1's worst case; and
      presence has never run on a handset (Phase 3), so the trust a longer net needs is unearned.
      The case *for* is a genuine all-day/overnight stay where 8h fires the cap before the user
      leaves (rings while still there) — the lesser evil under D7, but it undercuts "until you
      leave".
      **The coupling that probably matters more:** `capCeilingAt` (the 8h cap) also bounds what a
      *chosen* time can be — the `+` stepper stops at 8h — so this is the same axis as *Should a
      named time be allowed past the 8-hour ceiling?* below. Decoupling the two (keep an 8h
      *failsafe* for the exits that can fail, but let a *chosen* time run to 24h, since a chosen
      time needs nothing behind it) likely gets the long-snooze want without weakening the
      broken-app guarantee — the maintainer's lean, to confirm. Other middle grounds: a
      user-configurable cap; a longer cap only while presence is confirmed healthy. **The cap is
      the maintainer's call and a heavy one** (not autopilot's — see *Decide what tapping an end
      condition means*, which already carves the cap out as separate); decide the chosen-time
      ceiling first, since it may answer the real need on its own. `SPEC.md` D7 / §7 move with
      whatever is decided.
- [ ] **Should a named time be allowed past the 8-hour ceiling?** — maintainer, 2026-09-12.
      **First, the backstop it is not competing with:** `Until I move` and `Until I leave` keep
      the 8-hour backstop, because each depends on something *happening* — a sensor firing, a fix
      landing — that can fail to happen at all (principle 1); a chosen time needs nothing behind
      it, because it already is the deadline the same cap alarm enforces. So the backstop catches
      the two exits that can fail rather than standing as a fourth end condition, and PR #267
      built exactly that — a chosen time is timer-only. The ceiling question is a different one:
      not what happens when a chosen exit never arrives, but whether the ceiling should bound a
      time the user named explicitly, since it bounds every snooze whatever it chose.
      **One of the questions *Decide what tapping an end condition means* still owes, not the last
      of them** — that entry still waits on the `Until I move` row's replacement direction and on
      what happens to a snooze whose replaced exit was the only one its tracking mode could serve,
      so answering this does not make it actionable (Codex, PR #268 — an earlier draft called it
      the one remaining decision, which would have invited the drive loop to guess the rest; the
      cinema case and the reverse replacement it also named are since answered by PR #267).
      That coupling is a hard sequencing constraint, not just tidiness: widening a named time
      while `Until I move` still adds its exit without resetting the cap opens a reachable hole —
      choose 11pm at 10am, then tap `Until I move`, and if the sensor never fires the snooze stays
      silent to 11pm rather than to the 8-hour backstop this doc assumes (Codex, PR #268). So this
      widening must not land before the `Until I move` replacement is settled — or must itself
      reset the cap, or refuse the combination.
      Today the ceiling is enforced in depth — at what is *offered* and, underneath, at what is
      *accepted*. `EndCondition.canStepUp` stops `+` at `capCeilingAt` and `MeetingEnd.offersFor`
      filters meeting rows against the same value, so at 10am the stepper runs out at 6pm and 11pm
      is never on screen (Codex, PR #268 — an earlier draft called this a silent clamp, which was
      wrong *for today's UI*: the offer cannot exceed the ceiling, so nothing is shortened behind
      the user's back). The service clamps the accepted time to the ceiling regardless —
      `SnoozeService.chosenCapFor` to `now + DEFAULT_CAP` on an idle-screen arm, `applyChosenEnd`
      to `snooze.capCeilingAt` on a running snooze (both `coerceAtMost`) — a defensive backstop
      that never binds today only because the offer never reaches it (Codex, PR #268).
      So the question is whether to **widen the selectable range**, not whether to warn about a
      clamp: either the 8 hours stay a hard limit on what a snooze may be set to, or a named time
      may run past this snooze's `capCeilingAt` — **but no later than `MAX_CAP`, which is not on
      the table** (Codex, PR #268). That 24-hour maximum is not another ceiling to relax: a
      deadline further off than `MAX_CAP` is treated by `isExpired` as *already fired*, which is
      how the app notices a deadline whose frame of reference is gone after the clock is wound
      back. A named time beyond it would therefore not be refused — it would end the snooze on the
      spot. Reconsidering that is a separate question nobody has asked.
      Widening the range is more than the stepper, too: `capCeilingAt` bounds every path that
      offers a meeting end, and there is more than one. The stepper (`EndCondition.canStepUp`)
      and the `MeetingEnd` filter only cap what an already-loaded list can show; the list itself
      comes from `NextMeetings.endsBefore`, asked only as far as the cap it is handed — and it is
      asked independently in two places, the app screen (`MainActivity`) and the ongoing
      notification (`SnoozeNotifications.refreshOfferIfUnknown`), which must not end up offering
      different meetings. So the thing to widen is the cap limit wherever a meeting is offered,
      not the stepper alone: meetings between the old ceiling and any new maximum are never
      loaded until each `endsBefore` window widens with it. Stated as the one bound rather than a
      list of call sites to patch, because that is what it is — two sites turned up in review in
      turn (Codex, PR #268), which is the sign of a shape to name once, not chase one at a time;
      whether the implementation should route both reads through a single helper is the
      maintainer's call. And the offer is only half of it: the two service clamps above
      accept-and-shorten to the ceiling too, so widening the picker without also lifting
      `chosenCapFor` and `applyChosenEnd` would hand back an apparently-successful 11pm snooze
      that ends at 6pm (Codex, PR #268). Beyond the times themselves,
      `EndCondition.offersAChoice` gates whether the rows appear at all — it drops every
      end-condition row (time, movement, departure) once `capCeilingAt` is within `MIN_CAP`, so a
      snooze extended to 11pm would lose its choices around 5:30pm with hours still left — and the
      duplicate-arm sheet's callers gate the same way (Codex, PR #268). The pattern is clear enough
      by now to state as scope rather than list: the ceiling runs through the end-condition UI and
      service wherever `capCeilingAt` or `capExpiryFor` is read, so widening it is a cross-cutting
      change to be scoped by grepping every such read — the sites named here are illustrative, not
      a checklist to complete. **But one of those reads is not a UI site and must not be widened
      at all**: `capCeilingAt` is `startedAt + DEFAULT_CAP` by construction, and
      `armedAtElapsedRealtimeMs()` recovers the arm moment as `capCeilingAt − DEFAULT_CAP`, so the
      field encodes *when the snooze armed*, not merely when it may end. Repurpose it to hold a
      named 11pm end and the derived arm moment jumps forward five hours — the presence monitor is
      seeded stale and valid departure evidence is rejected (`applyChosenEnd` also restores the
      departure cap straight to this field) (Codex, PR #268). So the named-time limit has to be
      its own quantity — a separate field, or the real arm moment persisted alongside a distinct
      8-hour sensor backstop — never a widened `capCeilingAt`. That is the crux the grep must
      respect: the UI and service *reads* consult the new bound, while the field that means
      `startedAt + 8h` stays exactly that. That window is also a privacy promise:
      `docs/PRIVACY.md`'s "only as far ahead as the snooze can last" is written in terms of the
      same limit ("the longest it could run... never reads further into your calendar than the
      snooze could reach"), so widening the ceiling moves what the calendar is asked and its
      wording moves with the decision.
      Bear in mind too that `capCeilingAt` was deliberately made fixed for a snooze's life in the
      stepper change (`33bb5ce`), so loosening it reopens something freshly settled, and §7
      records the 8-hour default as a backstop above any chosen value.

- [x] **During Wi-Fi grace the countdown is the cap's, not the deadline's** — built with the
      entry below (the grace countdown). (maintainer,
      2026-09-11: "why would we say 3h 40m left if there's only minutes of grace left"). A snooze
      in `WIFI_GRACE` reads `Wi-Fi lost — ending soon` over `3h 40m left`, which is the one line
      that contradicts the other: the grace period ends the snooze on expiry whether or not the
      phone moves (`Presence.graceElapsed` falls through to `departed`), so the number beside the
      warning counts down to something that will not happen. Pre-existing on `main` and not from
      PR #263, which only kept the warning visible on a motion snooze; `detail =
      remainingText(remaining)` is unconditional and `remaining` is the cap.
      Not a small fix: the deadline is `graceDeadlineMs` on `PresenceState`, inside the service,
      and `ActiveSnooze` does not carry it — and should not start to on its own, since a mirrored
      copy of live presence state is the shape that produced four bugs (`atAnchorWifi`,
      maintainer 2026-09-08). So this wants the screen to *ask*, like the other two live readings
      it is owed, and then the shorter of the two deadlines shown. The ongoing notification has
      the same line and the same problem.

- [x] **The main screen never says `tracking may pause`** — deferred from PR #262 (Codex, P1
      against the new motion clause). The ongoing card qualifies its end conditions when the
      watch wants a foreground service and has been refused one, and the main screen's status
      block does not — for any snooze, not just one ending on motion: `protectionMatters` is
      already true of every `FULL` and `WIFI_ONLY` snooze, so the omission predates that clause
      and is wider than it. There is no small fix, which is why this is not in that PR: the
      fact is `wantsForeground() && foregroundRefused && !foregroundHeld`, live state on the
      running `SnoozeService` instance, reached through a seam whose own contract is that it is
      "null in every instance but the running service's" and that the clause is **omitted there
      rather than guessed**. `ActiveSnooze` does not carry it and should not start to — a
      mirrored copy of a live service reading is the shape that produced four bugs already
      (`atAnchorWifi`, maintainer 2026-09-08). So this wants a seam the screen can *ask*, on the
      same terms, and then the same clause in the same order the card builds it.
      **Done:** the service publishes the card's own reading (`watchIsUnprotected`) to
      `UnprotectedWatches` at each place it can change, withdrawing it when the foreground
      service is given back or the service is destroyed. The screen follows that, as it follows
      the grace deadline, and gates it on `ActiveSnooze.watchProtectionMatters`, the card's
      predicate moved onto the record so the two cannot disagree. The clause joins the
      condition after any cause and always takes the two-row form.

- [ ] **Give `RULE_TURNED_OFF` its own copy** — deferred from PR #260 (Codex) because it is
      new user-facing text, and *Translations* has the maintainer approve English copy before
      anything is written. Today it falls into the `whileArming` group and shows
      `failure_could_not_start`, "Couldn't snooze", which is wrong twice over on the paths that
      actually produce it: a restore or a cap re-assertion, where the snooze **did** start and
      has now ended, and where the reason — Do Not Disturb was turned off to be re-armed and
      would not go back on — is the one thing the user could act on. This outcome exists to
      name that transition, so showing the generic message throws away the whole point of it.
      Proposed, following the two-part shape `failure_rule_stuck` already uses:
      `Snooze ended` / `Do Not Disturb wouldn't turn back on.` Needs sign-off, then the base
      string with `tools:ignore="MissingTranslation"` and a `<!-- TODO: translate -->` until the
      locales are fanned out.

- [x] **`AudioRingerControllerTest` shares process-wide ringer state with the rest of the
      suite** — seen failing once on PR #260 and green on every run around it, so it is
      intermittent rather than broken. `an arm that arrives mid-hand-back sends reconciliation
      away, loan intact` asserted `Untouched` and got `null`, which is the *pre-lock*
      stand-down: either the arm predicate was consulted out of order or `tryLock` lost the
      process-wide `RINGER` lock to a thread another test left running. Both the lock and
      `ARMS_WAITING` are statics by design — the ringer is one device-wide thing — so any test
      that starts a hand-back on a background thread can reach into another's. The two
      stand-downs are also indistinguishable by return value, which is what makes the failure
      read as a wrong answer rather than as contention.
      Not from that PR's diff, which touches neither file. Fix by making the contention
      explicit rather than by retrying: give the stand-downs distinguishable outcomes, and have
      every test that starts one join it before returning (`RingerReconcileTest` already does).
      **Done:** the thread that took the lock was the startup check itself. Robolectric builds
      the application for every test, the check sleeps five seconds before reaching for the
      lock, and the lock is static within the sandbox — so a check started by one test class
      landed in whichever test was running five seconds later. Nine classes already dodged
      their *own* copy with a plain `Application`; none could dodge the other classes'. The
      unit tests now get `TestSnoozemoApplication` by default (`robolectric.properties`), which
      leaves the startup and app-opened checks off at the source; tests that exercise it start
      it themselves and join it. The two stand-downs stay indistinguishable by return value —
      with no stray left to contend, nothing needs to tell them apart.

- [ ] **Decide what an unconfirmed un-stick may promise when its record did not land** —
      maintainer's call, raised on PR #260 (Codex, two findings that cancel each other).
      An un-stick that cannot be confirmed — always, below API 35 — returns `PLATFORM_REFUSED`,
      which keeps the snooze for the cap to retry. The retry *is* the next arm reading the
      stuck record, so a `setStuck(true)` that did not reach disk leaves that promise unbacked:
      a process dying there leaves a deactivated rule, a loan already marked applied so nothing
      re-derives the signal, and a restore reporting `Snoozing` over an audible phone.
      The obvious fix is not one. Ending instead (`RULE_TURNED_OFF`) is `nothingLeftToRelease`,
      and `SnoozeController.end` / `restore` take that at its word — they discard the record and
      the cap **without** calling the controller again, on the grounds that a second call would
      fail the same way. So an ending claimed over a rule that really was active leaves it on
      with nothing left to turn it off, which is principle 1's failure and worse than the one it
      replaces. That version was on the branch briefly and is reverted.
      Three candidates, none taken:
      - *Leave it.* What is on the branch: the retry stands, unbacked in the narrow case where
        the write failed **and** the process dies before the cap fires. Documented in `SPEC.md`
        §5.9, and the smaller of the two failures.
      - *Discharge, then end.* Drive `STATE_FALSE` ourselves before claiming `RULE_TURNED_OFF`,
        and fall back to the retryable answer if that write is refused too. Makes the ending
        true, at one more policy call on a path where writes are already failing — and one more
        conditional on a decision that has now drawn six review findings.
      - *Use the loan as the record.* The signal originally comes from a ringer loan whose write
        never landed; leaving that loan unfinished when the flag write fails would let the next
        arm re-derive the un-stick exactly as this one did, from a record that is already
        durable and already on this path. Costs a second ringer write to the same ceiling, and
        couples `:dnd`'s zen half to its ringer half in a new place.
      **The shape of this is the real question.** Six findings on one mechanism, and the design
      the maintainer declined on 2026-09-11 — cycle on every re-assertion, no record at all —
      has none of them: no durability, no unbacked retry, no clearing rule, no unreadable read.
      Its whole cost is the flicker, paid on every cap re-arm and restore rather than on the
      rare finishing arm.

- [ ] **Decide whether a disabled-rule cleanup should clear the un-stick record** — raised on
      PR #260 (Codex), declined there for now. When an accepted `STATE_TRUE` reaches a disabled
      rule, `confirmSilenced` resets its condition and reports `RULE_DISABLED`; that reset means
      the rule is no longer stuck, but the record is not cleared, so the next arm pays one
      off-and-on cycle before its rule write.
      Clearing it there reopens the P1 from the round before: the record is also what tells a
      *refused* release that nothing is enforcing, and this outcome ends the snooze, which sends
      the reboot fallback into exactly that redundant release. The cost of not clearing is
      bounded and self-limiting — one cycle on the next arm, which then clears it — where the
      cost of clearing is the ringer being re-borrowed under a rule confirmed off.
      What would settle it is a way for the release to know "nothing is enforcing" that does not
      come from this record, which is the same question as the entry above.

- [ ] **Decide where `resetLanded` comes from** — maintainer's call, raised on PR #260
      (Codex, third finding in the same mechanism). The un-stick's `stillStuck` turns on
      whether a `STATE_FALSE` the platform accepted lies behind this arm, and that fact is
      currently assembled at the call site: the arm's own reset, plus an inference for the
      one `confirmSilenced` issues when an accepted `STATE_TRUE` turns out to have hit a
      disabled rule. Two of the three findings were the same shape — a reset that landed
      somewhere the flag did not look — so the plumbing is the thing under review, not the
      cases.
      - *Leave it assembled.* What is on the branch. Cheapest, and every future site that
        lands a `STATE_FALSE` is a fresh instance of the same bug.
      - *Observe it once.* Every rule-state write already funnels through `trySetState`, so
        a witness created per arm and threaded through `setRuleState` / `writeRuleState` /
        `confirmSilenced` / `resetCondition` would record an accepted reset wherever it
        happened, and the call-site assembly would go away. Deletes the class; costs a
        parameter on five signatures in the file this PR has already reworked most, and
        wants its own review.
      Not urgent either way: what a missed reset costs is one redundant policy call in
      front of a later arm's rule write, not a snooze.

- [ ] **Bound the recovery work that can sit in front of `STATE_TRUE`** (`SPEC.md`
      §5.9). Deferred from PR #259 (Codex): the ceiling-before-rule order put
      `quietLocked`'s `handBackFirst` branch in front of the zen write, so an arm that
      *replaces* a ceiling record still carrying an earlier snooze's loan hands that loan
      back first — and that hand-back is the release path's full ladder: up to three writes
      with read-backs, a preference commit, and an escalation that schedules an alarm.
      **The write itself cannot move.** It is an audible-direction `setRingerMode`, so it
      trips the same coupling this order exists for; run after `STATE_TRUE` it would
      deactivate the rule just set. What is deferred is the *cost*, not the ordering.
      In the common case it is one write with a read-back and one commit; the three-write
      ladder only runs when writes are already failing, and the alarm only when they all
      do. The candidate fix is to give the arm path a single attempt and leave the retries
      to the release, the retry alarm and startup reconciliation, all of which already come
      back for the loan — at the cost of a slower recovery in exactly the case where the
      ringer is misbehaving.
      **The retry alarm's own hand-back is the same question** (Codex, PR #259). It keeps the
      blocking `giveBackIfIdle` deliberately — its one-shot alarm is spent by the time the
      receiver runs, so standing down there would leave a stranded loan with nothing
      scheduled — so an `ACTION_RINGER_RETRY` or boot broadcast that wins the lock a moment
      before a tap runs its ladder while the arm waits. The fix has a second half the
      others do not: yield *and* re-arm the spent one-shot, or the stand-down is the
      stranding it was avoiding.
      Worth measuring before building, for both: the device check PR #259 already owes —
      whether the tap still feels instant with the persistence ahead of the rule — is what
      would say whether any of it is perceptible.

- [x] **Decide how the un-stick requirement survives a retry** — **persist it** (maintainer,
      2026-09-11), raised on PR #260 (Codex) and done there. The un-stick fires when an arm's
      ceiling write *finishes* an earlier loan, which is a one-shot signal: the write marks the
      loan applied, so the next arm's `RingerHandover.quiet` returns `Nothing` and sees an
      ordinary re-assertion. That matters on the path that returns an unconfirmed refusal —
      always, below API 35 — where the snooze is kept for the cap to retry and the retry would
      report `Applied` over a rule still deactivated.
      `StuckRuleStore` records it, written before the off-and-on cycle and cleared when an arm
      confirms the rule active or a release turns it off. The alternative — cycling on *every*
      re-assertion, no state at all — was declined because it pays the flicker on every cap
      re-arm and every restore, where a stale record costs one extra cycle that a fresh arm
      cannot even show (Do Not Disturb is off before it anyway). Residual, narrower than the
      one it replaces: a process that dies between the ringer write and the record.

- [x] **Un-stick the rule on a re-assertion that finishes an earlier loan** (`SPEC.md` §5.9).
      Split out of PR #259 so the ordering fix could land on its own (maintainer, 2026-09-11).
      The ceiling-before-rule order solves a *fresh* arm, which has no rule of ours to lose. It
      cannot solve a re-assertion — a cap re-arm or a restore after process death — because the
      rule is already active there, and `RingerHandover.quiet` still writes on one of those: the
      `unfinished` branch, finishing a loan whose own write never landed. That write trips the
      coupling, and `STATE_TRUE` cannot undo it, so the re-assertion reports itself applied over a
      rule the platform is ignoring and the `DEACTIVATED` broadcast ends the snooze.
      Fixed by turning the rule off and on again on that one path, at the cost of a real window
      where Do Not Disturb is genuinely off, plus a `ZenFailure.RULE_TURNED_OFF` for the case
      where it will not go back on.

- [x] **Make the refused-release escalation one pure decision in `:core`** (`SPEC.md` §7.1).
      **Landed** as `ReleaseEscalation` + `ReleaseProgress` + `ReleaseStep`, with the service and
      the no-service receiver path as its two performers; `SnoozeService` lost ~95 lines and the
      duplicated ladders are gone. Not quite behavior-preserving in the end — three of the copies
      were out of line with the ordering the spec states, and bringing them into line is what the
      move was for. The differences are listed under *Decisions needing review* below.
      Originally scoped as behavior-preserving: the ladder is already store obligation → arm alarm → retry in process →
      tell the user → exhausted. What changes is that it stops being written out separately in the
      service's two escalations, the cap receiver, the boot receiver and the trampoline fallback,
      and becomes a state → next-step function each of them advances.
      - **Why now rather than as polish.** Codex's review of PR #8 produced *nine consecutive
        rounds* of real findings in this ladder, every one an instance of a single copy forgetting
        a shared rule, and **four of them were introduced by the fix to the previous one**. The
        defect rate tracks the number of copies, so removing the copies is the fix; fixing the
        instances is not converging.
      - **The shape**: inputs are `ruleOff`, `recordPresent`, `obligationStored`, `alarmArmed`,
        `inProcessAttemptsUsed`, `userTold` — each meaning *did this actually take*, not *was it
        attempted*, which is the distinction the duplicated versions kept losing. Output names
        every rung including `Exhausted`, so no caller can fall off the end while still claiming a
        retry is underway.
      - **The payoff is testability, not tidiness.** None of these branches is reachable without a
        platform that refuses a zen write, so today the whole ladder is argued rather than
        executed and review is the only thing testing it. As a pure function it is reachable from
        a JVM test — the same argument `SPEC.md` §11 makes for `SnoozeController`. Cover each rung
        and each "attempted but refused" transition; add a case whenever a field bug shows one.
      - **Expect a round or two of review findings on the new shape itself.** That is fine and is
        the point: they will land against something a test can reach.
      - Carries no user-visible change, so it is a `refactor:` commit — but the tests it makes
        possible are the deliverable, not the move.
- [x] **Degrade to duration-only when the location grant is missing, rather than ending**
      (maintainer, 2026-08-30; **landed**). Both grant-shaped refusals — background never
      granted, and location revoked or downgraded mid-snooze — now keep the snooze armed on the
      duration cap and name which grant is missing, where both previously ended it. The cap is
      mandatory, so the fallback is bounded by construction and ending bought no safety it did
      not already give. Neither falls back to Wi-Fi: an SSID read needs the same grant.
      `SPEC.md` §8.1, §8.2 and §8.3 rewritten with the reasoning they replace.
      `Resume tracking` is **not** being built — §8.1 records why the design cannot work.
- [x] **A grant lost *during* an active Wi-Fi grace no longer ends the snooze** (Codex, PR #149,
      deferred there; **landed** 2026-08-30). Both halves went in together, which is why the
      one-line reordering was refused at the time: reporting `Timer only` while the grace alarm
      still ended the snooze minutes later would have been a card that lies, worse than the honest
      `Wi-Fi lost — ending soon` it replaced.
      - The engine gained `PresenceSignal.LocationAccessLost`, a sensor-layer fact like the rest of
        that list. It clears the running deadline and refuses to arm another, because Wi-Fi stops
        being evidence under a dead grant — an SSID read needs the same permission, and a
        background read without it returns the redaction placeholder, which the watch reports as a
        loss. Without the refusal the very next redacted read would re-arm what the clear had just
        withdrawn.
      - The monitor delivers it from `reportRegistration` on the same classification that sets the
        grant cause, through `deliver` rather than `send`, so the cleared deadline is persisted and
        `GraceAlarm.reconcile` cancels the real alarm on the same pass.
      - `modeFor` now puts a grant loss above `graceActive` — the one cause that does, since it is
        the one that invalidates the Wi-Fi signal itself rather than merely failing beside it.
      - The suppressor lifts only on `PresenceSignal.LocationAccessRestored`, which the monitor
        sends when a geofence registration succeeds (Codex, PR #150, two findings). The engine
        cannot judge this for itself: a delivered fix can be cached from before the revocation,
        and a nameable SSID proves a revoked grant is back but not a missing background one — the
        app reads the SSID fine in the foreground under a while-in-use grant. A registration the
        platform accepts needs `ACCESS_BACKGROUND_LOCATION` outright on API 29+, so it is the one
        proof that covers both. Leaving it latched forever would cost the snooze its five-minute
        backstop for the rest of the cap, so the refutation has to exist — it just has to be the
        real one.
      - Not persisted, deliberately: the monitor re-derives it on every restart when its
        registration is refused again, and a second durable copy behind a different refutation is
        the two-slot mistake of PR #75. `SPEC.md` §6.6 carries the reasoning.
- [x] **Location services off system-wide still ends a Wi-Fi-only snooze on grace**
      (Codex, PR #157; deferred 2026-08-31, fixed 2026-08-31 without widening `isGrantLoss`). Android gates
      Wi-Fi identifiers on the location *switch*, not only on the grants, so with both
      permissions held and system location off the SSID read is redacted, D7 reads that as
      not associated, grace arms, and the snooze ends about five minutes later with the
      phone sitting on its own network.
      **The codebase already states the hazard and the predicate does not cover it.**
      `SnoozeController.modeFor`'s comment says in as many words that reading an SSID needs
      `ACCESS_FINE_LOCATION` *and location services on*, and that claiming `WIFI_ONLY`
      there "would report a departure on every wake with the phone sitting on its own
      network" — but `DegradationCause.isGrantLoss`, the predicate that acts on it, is
      `NO_LOCATION_IN_BACKGROUND || LOCATION_PERMISSION_GONE` only. So a
      `LOCATION_SERVICES_OFF` degradation with an SSID falls through to `WIFI_ONLY`, which
      is the state that comment describes.
      **Not introduced by PR #157, and its suggested fix does not work as stated.** Nothing
      latched a services outage at *start* before that PR either: `servicesDegradation` is
      set only from a geofencing-unavailable signal, which a Wi-Fi-only anchor never
      receives because it registers no fence — so a cold start with location already off
      has never had anything to suppress the loss. And latching `LOCATION_SERVICES_OFF`
      suppresses nothing on its own, because grace is gated on `isGrantLoss`.
      **The coherent fix is to widen `isGrantLoss` to include `LOCATION_SERVICES_OFF`**,
      which is a real decision rather than a line: it changes `modeFor` (services-off would
      become `DURATION_ONLY` rather than `WIFI_ONLY`), it changes grace suppression
      everywhere that predicate is read, and it extends the scope of the 2026-08-30
      decision recorded against that same branch. Codex's alternative — "an equivalent
      engine suppressor" — is a new mechanism rather than a smaller one.
      **Fails safe**, which is why it is deferrable: the snooze ends early rather than
      leaving a phone silent, and the duration cap is untouched.
      **Fixed by a different route, and `isGrantLoss` keeps its meaning** (maintainer,
      2026-08-31). The decision to widen the predicate was never taken, because the
      redacted read itself turned out to be the better trigger: the platform withholding
      the network's name is direct evidence that location access is gone, at the moment it
      matters, and it needs no probe to establish. So `PlatformWifiWatch` now reports a
      redacted read of its own, the monitor declares `LocationAccessLost` on it
      unconditionally, and `redactionCause` — which is *total*, unlike `grantRecheck` —
      only decides what the card calls it.
      **Downstream did have to change, and the first attempt got that wrong** (Codex,
      PR #165). Latching `LOCATION_SERVICES_OFF` into paths keyed on `isGrantLoss` left
      two holes: `modeFor` still claimed `WIFI_ONLY` with every grace path already shut,
      and `grantRecheck` could never lift the latch on a fenceless anchor — which has no
      geofence registration to succeed and clear it — so a real departure after the
      outage ran silently to the cap. `isGrantLoss` keeps meaning "a missing grant";
      the two sites now ask `blocksLocationReads`, which is the question they were
      always really asking.
- [ ] **An unexplained SSID redaction latches and restores on every callback**
      (Codex, PR #165, third pass; deferred there — this entry is the durable record).
      `redactionCause`'s fallback fires when a read comes back withheld while all three
      gates read healthy, and it must name *something*, so it names
      `NO_LOCATION_IN_BACKGROUND` — a cause `grantRecheck` restores on those same healthy
      probes. Latching it arms `LocationModeWatch`, whose immediate "already on" sample
      refutes the latch, so each redacted callback spends a latch, a restore and a Wi-Fi
      watch rebuild.
      **The snooze-ending half is fixed; this is what is left.** Reporting the redaction
      after the tracker rather than before means the loss arms grace and the report
      cancels it, so no snooze ends — see `PlatformWifiWatch.deliverCurrent`. What
      remains is wasted work while the condition persists, and it costs battery on a
      path SPEC.md §9 budgets.
      **The coherent fix is symmetric with the rest of this change**: the redacted read
      is the evidence of the outage, so an actually-readable read should be the evidence
      it is over, rather than a probe that cannot see redaction at all. That needs a way
      to tell a redaction-originated latch from a registration-originated one — the two
      share `registrationDegradation`, and a second slot behind a different refutation is
      the mistake PR #75 recorded — so it is a real design decision, not a line.
      **Reachable only through a race** (the probes read a moment after the callback), and
      **fails safe**: the snooze survives every cycle.

- [ ] **The grant slot and the engine's latch are not updated atomically** (Codex, PR #157,
      sixth pass — deferred there, and this entry is the durable record of it). Both latch
      paths now compare-and-set the cause they decided against, which closes the wide window
      (the two `checkSelfPermission` lookups). What remains is instruction-scale and cannot
      be closed by the compare-and-set alone: `reportRegistration` writes the slot again on
      its way to `deliver`, so a restore landing between the winning compare-and-set and that
      write puts the stale loss back *and* delivers `LocationAccessLost` after the
      restoration. Only `LocationAccessRestored` clears the engine's `locationAccessLost`, so
      §6.6 grace stays shut and a real departure runs to the cap until the next 15-minute
      recheck.
      **The cheap version does not work, which is why this is deferred rather than fixed.**
      Reporting without rewriting the slot — the obvious minimal change — leaves the slot
      correct but still delivers `LocationAccessLost` after the restoration, so the engine
      latch, the half that actually suppresses grace, is untouched. The real fix is to hold
      the decision and the delivery under one lock on both the latch and restore paths. That
      is a structural change to a concurrency-sensitive path: `deliver` persists state and
      `GraceAlarm.reconcile` runs on the same pass, so holding a lock across it is a genuine
      contention and re-entrancy question, and neither can be validated in the sandbox.
      **The same residual has always existed on the restore branch** (compare-and-set, then a
      sequence of deliveries), so this is a property of the design rather than something PR
      #157 introduced — it is only visible now because that PR is what made the two paths
      race at all. Worth doing if the field shows it, or alongside any other rework of the
      registration slot; not worth a seventh round on a window a few instructions wide that
      also needs a concurrent grant restoration to hit.
- [x] **The new degradation does not reach a Wi-Fi-only anchor at all** (Codex, PR #149,
      deferred there). An anchor with an SSID but no usable fix has `Presence.duty == NONE`
      always (`!anchor.hasUsableFix -> LocationDuty.NONE`), and `registerFence` returns early on
      the same test — so neither permission-classifying path is ever entered for it. A grant lost
      on such a snooze surfaces only as a redacted SSID reading as `AnchorWifiLost`, which starts
      grace and ends the snooze in minutes, exactly as before PR #149. Not a regression: it is
      the old behavior, untouched. But it means the 2026-08-30 decision is delivered only for
      anchors that have a fix, and the *most* Wi-Fi-dependent snoozes are the ones it misses.
      Closing it needs a live grant check on the Wi-Fi-only path — a new detection site rather
      than a reclassification, since there is no platform refusal to classify there — plus test
      coverage for that anchor shape.
      **Re-raised on PR #150 and deliberately not half-built there** (Codex again). Two things
      make the obvious narrow version worse than the bug:
      - **The ambiguous case is the common one.** Only an outright *revoked* fine grant makes a
        Wi-Fi loss provably not-evidence. Under a while-in-use grant the read is redacted in the
        background and fine in the foreground, so a loss is indistinguishable from a real
        departure — and suppressing grace for every while-in-use user, including those who
        actually left, is principle 1's failure, not a defense against it.
      - **There is no restoration proof on that path.** `LocationAccessRestored` is delivered
        from a successful `addGeofences`, which a Wi-Fi-only anchor never reaches. So a latch set
        there could never be lifted: the snooze would run to its cap even after the user
        re-granted and genuinely left. Whatever closes this has to bring its own refutation,
        not just its own detection.
      **Landed 2026-08-31, and not by that shape.** The tracker's contract is untouched: D7's
      reading of a redacted SSID is right, and the problem was never that the read is
      ambiguous — it is that nothing on that path ever asked *why* it was redacted. The monitor
      asks the permission directly instead (`watchesGrants`, `grantRecheck`), at restore and on
      each 15-minute `WifiRecheck`, which is both the detection and the refutation the shape
      above went looking for in the tracker.
      Both objections recorded here are answered rather than traded off. Suppressing grace for a
      while-in-use user is not a new cost: `DegradationCause.isGrantLoss` already suppresses it
      for exactly those users on every other path, by the 2026-08-30 decision, because the cap
      bounds duration-only. And the missing restoration proof was only missing in the form of
      `LocationAccessRestored`-from-`addGeofences`; a live permission read can simply be
      re-asked, so the latch is bounded by 15 minutes rather than by the snooze. It clears a
      grant cause only — a permission read says nothing about location services, so an outage
      would otherwise read as repaired every recheck.
- [x] **A restored location grant is not noticed until the half-hour backstop** (Codex, PR #150,
      sixth round on this seam; stopped and handed to the maintainer there — **landed 2026-09-04
      under autopilot as the first option below**, see *Decisions needing review*). The main
      screen's location reading asks the service to re-check on a transition into the full grant
      while a snooze is running; the service pokes the running monitor, which re-asks each anchor
      shape the way it learned of the loss (`SPEC.md` §8.2). The history stands below.
      Nothing in the monitor observes a *permission* change. `LocationModeWatch` watches location
      services going on and off; `MainActivity`'s permission callbacks only refresh UI state. So
      when a user re-grants location without touching the system location toggle, the fence is
      re-registered only by `SnoozeBackstop`'s half-hour `WorkManager` wake — and until it fires,
      `CheckingFixes` stays suspended and `locationAccessLost` keeps both grace-arming paths shut.
      A user who leaves inside that window gets neither a fix nor the five-minute grace, so the
      phone stays quiet until the cap.
      - **The suspension is not new** — PR #149 introduced it and `resumeChecking` already waited
        on the same repair. What PR #150 adds is that *grace* is suppressed during the window too,
        so the gap widened from "no confirming fixes" to "no way to end early at all".
      - **Why it was not fixed in #150.** Android broadcasts no permission change, so the trigger
        has to come from the app layer — `MainActivity`'s permission result callbacks, or an
        `onResume` re-check, calling `pokePresenceRepair()`. That is a new cross-module signal
        path, and it arrived as the sixth review round on one seam; bolting it on at that point is
        how the regression two rounds earlier happened. The bound is the backstop period and,
        beyond it, the cap.
      - **Options for the maintainer**: hook the existing permission callbacks (cheapest, but puts
        presence knowledge in the UI layer); shorten the backstop while a grant cause stands (no
        new coupling, more wakeups, still up to the shortened period); or have the app poke the
        repair from `onResume` whenever a grant cause is recorded. The first is probably right,
        since the user re-granting almost always happens in the app.

- [x] **The end-condition sheet never opens from the main screen's Snooze button** (maintainer,
      2026-08-30; **landed**). The flow moved into `EndChoiceController`, shared by the trampoline
      and `MainActivity`, rather than being written out a second time — the maintainer picked that
      over routing the button through the trampoline (a transparent `singleInstance` activity over
      the app, untestable here) or duplicating it. `SPEC.md` §4.4 records the split and what each
      surface still owns.
      Superseded detail from when it was raised: Arming from the Quick Settings tile goes through
      the trampoline and shows the sheet; arming from the button on `MainScreen` does not, so the
      same action offers the end-condition choice from one entry point and silently takes the
      default from the other. Same arm path, so whatever the trampoline does before showing the
      sheet is what the button needs to do too — check that the service still starts within a
      frame either way (`SPEC.md` §6.9, and the arm path is goal 1).

- [ ] **Still open: should `MONITORING_UNAVAILABLE` degrade too?** The narrow reading of the
      2026-08-30 decision was taken: it covers the two *permission* causes, which name a state
      the user can act on. An unclassified geofence refusal still ends the snooze, since there is
      no reason to put on the card. The maintainer's own argument — the cap bounds any
      fallback — applies here as well, so this is worth a decision rather than an assumption.
- [ ] Reboot: re-assert the rule, degraded mode, cap continues from the *original* start
      time. `On restart: resume / end` setting, defaulting to resume (`SPEC.md` §8.3).
- [x] Permission revoked mid-snooze — **policy access** ends the snooze with a reason; **location**
      degrades to duration-only and names the missing grant (maintainer, 2026-08-30; `SPEC.md`
      §8.2, rewritten). One gap left, tracked above: a Wi-Fi-only anchor never reaches it. The
      grace-period gap is closed (`SPEC.md` §6.6).
- [ ] The §8.5 table: airplane mode, location services off, double-arm, short trip and
      return, bad-accuracy anchor, battery saver, uninstall while snoozed.
- [ ] **The read-back may end every snooze that spans a reboot** (Codex, PR #36) — the finding that
      makes the decision below urgent rather than tidy. Boot and app update both enter through
      `ACTION_RESTORE`, which is exactly where the rule-state read-back runs. If the platform resets
      an app-owned rule's condition to `STATE_FALSE` across a reboot — which `restore()` re-asserting
      `STATE_TRUE` exists to handle, so the code already assumes it might — then an armed record over
      that reset reads as **the user turned Do Not Disturb off**: the snooze ends, silently, with the
      platform told it was a user action. That contradicts "the record survives process death and
      reboots".
      - **Needs a device to settle**, and it is the crux: if the condition *does* persist across a
        reboot there is no bug at all. Not answerable in the sandbox (no DND-capable device), so it
        joins the hardware-verification list.
      - Note the direction: the earlier fix that stopped a restore *re-asserting* over a user's
        deactivation is what makes this reachable. The same read-back now has failure modes in both
        directions — re-silencing a phone the user un-silenced, and ending a snooze the user still
        wants — which is the strongest argument that the mechanism is wrong rather than incomplete.

- [x] **A record written before `armed` existed reads as an unfinished arm** (Codex, PR #36), and
      **the decision it was blocked on** — keep the zen-rule read-back as it stands, model the
      record's lifecycle explicitly, or drop the read-back and let the broadcast stand alone.
      **Both closed 2026-09-05 (maintainer): model the lifecycle explicitly.** `ActiveSnooze` now
      carries one ordered state — arming, armed, releasing with its reason, released — in place of
      the three independent flags, and `endingFor` is the single place that reads it beside the
      rule's state and names the ending, so the service's restore, its reconcile and the no-service
      fallback ask one question instead of each deriving an answer. The states only move forward
      unless a new arm starts over or the user's own ending supersedes a refused release, which
      makes "an ordinary update must not erase a release in flight" a property of the store rather
      than a rule every caller had to remember. Migration reads in one place too, which answers the
      `armed` half: a record older than the state's key reads as armed rather than arming, since it
      was armed the old way, and re-asserting the rule over a Do Not Disturb the user had switched
      off was the cost of getting that wrong. `SPEC.md` §5.8 records the model.
      - **What made the case.** Seven consecutive Codex findings had landed in this mechanism, three
        of them caused by the fix for the previous one, and the sequence continued through PR #194,
        PR #195 and PR #197 — so the total was "more than seven and still rising" rather than any
        countable number. PR #197 was the instructive one: reversing the discard rule, so a refused
        release keeps its reason, reached three separate places, each found in review rather than by
        anyone reasoning about it beforehand — the no-service read-back inferred the user's ending
        without consulting the marker; a user's own `End now` continued a pending contextual release
        instead of superseding it; and the retirement that fixed the second landed a blocking write
        between the tap and the phone making noise again. None was a coding slip: each was a fact
        about "live record over an off rule" living in a different file from the others. PR #195's
        rule-identity work was the same shape — ownership had to be re-answered separately for the
        broadcast and for both read-backs.

- [ ] The §8.4 cases: `restricted` standby bucket, force-stop, OEM battery management.
- [x] **The user turning Do Not Disturb off from the shade may silently end our snooze**
      (maintainer, 2026-08-12 — "we should handle that soon"). Done, and the platform question
      that gated it turned out to be documented rather than empirical:
      `ACTION_AUTOMATIC_ZEN_RULE_STATUS_CHANGED` reports `AUTOMATIC_RULE_STATUS_DEACTIVATED` when
      the user switches an app-owned rule off (API 35+), so no interruption-filter inference is
      needed and no wake-up is added.
      - **The broadcast is the timely answer; the read-back is the reliable one.** A receiver can
        be refused registration, and this process only lives between wake-ups, so a snooze can
        outlive the only thing watching it. `ruleActivation()` re-asks on every non-arm wake-up,
        which turns that into *late* rather than *never* — and it has to run **before** the
        restore, because restoring re-asserts the rule and overwrites the evidence (Codex, PR #36).
        Both mechanisms are API 35, which is also the floor this app installs on (minSdk was
        raised to 35 in PR #88, after this item's first draft), so there is no version below
        them to caveat.
      - **It was more urgent than "state drift".** A deactivated rule stays deactivated until its
        owner sets it back to `STATE_FALSE`, so leaving the snooze running would have left the
        *next* tap arming a rule the platform ignores — the tile reading `Snoozing` over a phone
        that still rings. Ending the snooze is what issues that `STATE_FALSE`.
      - `REMOVED` and `DISABLED` fail open as `LOST_CAPABILITY`; a removed rule is recreated when
        idle, a disabled one never is. All of it gated on the rule being ours (§5.6 for reads).
      - **Still owed a device**: that the shade toggle really does produce `DEACTIVATED` for our
        rule on a Pixel.
- [x] **Decide: can a PR merge with deferred review findings?** (found on PR #36,
      2026-08-25). `AGENTS.md` said to resolve a review thread "unless you are deferring the
      work", while the branch ruleset requires every conversation resolved before a merge — so
      any genuinely deferred finding blocked its PR permanently. PR #36 hit exactly that: green
      CI, a clean Codex verdict, five open threads all saying "recorded in `TODO.md`, not doing
      it here".
      **Answered (maintainer, 2026-08-25): recording a to-do and resolving is allowed**, with a
      comment on the thread saying it is tracked for a later PR. `AGENTS.md` amended. The point
      the open thread was protecting — not losing the finding — is what the `TODO.md` entry is
      for; the thread is not the durable place.

- [x] **A record update erases the release marker** (Codex, PR #36, raised rather than
      built). **Landed 2026-09-05**, three of the four halves: `ActiveSnoozeStore.save` is
      split into `arm` (a new snooze, clears both markers) and `update` (a live record's
      rewrite, clears neither), so the distinction is in the type; the no-service
      `releaseDirectly` records the reason before its zen write and discards it on a
      refusal, as the service does; and the two §5.8 endings — the status broadcast and the
      pre-restore read-back — plus the policy-access revocation ending, which had the same
      shape, follow a refused release with `ensureCapAfterRefusedEnd`. The no-service
      restore's `armed` write is the one part still open, split out below. Original entry: `ActiveSnoozeStore.save` clears `KEY_RELEASING_REASON` on every write, and its
      comment only justifies the case it was written for — a *new* snooze, which must not be
      born carrying an old one's marker. But `save` is also how a live record is **updated**:
      the boot receiver rebases the clock frame and saves, the controller saves on every
      `ARMED`/`CHECKING` transition. So an app-driven release that turned the rule off and died
      before cleanup can have its only durable cause deleted by an unrelated update — and
      recovery then reads its own ending as the user's, silently, since that is the ending with
      no notification. The same failure §5.8 keeps producing from a different direction.
      **Not fixed on PR #36** because the fix is a judgment call at every `save` call site
      (which writes are "a new arm" and which are "an update"), and that is precisely the kind
      of change that went wrong repeatedly on that PR — three sibling call sites missed across
      as many rounds. Worth doing deliberately: either split `save` into `arm` and `update`, so
      the distinction is in the type rather than in each caller's head, or move the marker out
      of the record's own preferences file so record writes cannot touch it.
      **A third gap in the same subsystem** (Codex, PR #36): `releaseDirectly`, the no-service
      release path, never writes a marker at all. A cap or capability-driven release that
      succeeds there and dies before erasing the record leaves the same live-record-over-an-off-rule
      state with no durable cause, read back as the user's doing. All three want fixing together
      — the marker is only worth having if every release path writes one and no record write
      erases one.
- [ ] **The no-service restore does not record that it re-asserted the rule** (Codex, PR #36;
      split out of the entry above when the rest of it landed). The no-service restore path does not
      record that it re-asserted the rule, so a record written before its rule ever went on
      stays marked unfinished even after that path successfully turns the rule on. Writing it
      there was attempted and withdrawn — three rounds found three ways for it to be wrong,
      ending with the one that has no cheap answer: a write that fails leaves the rule **on**
      with disk saying the arm never finished, which a later wake re-asserts over a user who has
      since switched Do Not Disturb off. Doing it properly needs a durable retry or a rollback
      of the activation it just performed, which is more machinery than a fallback should carry
      — and it is the same question as the rest of this item, namely which writes state what
      about a record and what happens when one of them does not land.
      **The enforcing rule id has the same gap** (Codex, PR #195): a record written before the
      snooze named its rule keeps `ruleId == null` across a no-service re-assertion, because
      that path writes nothing after its zen write for exactly the reason above. Such a record
      keeps falling back to the current rule at every read-back, so a later deletion plus a
      shade-open replacement still reads as the user turning Do Not Disturb off rather than a
      lost capability. Only records from before the field existed are affected — nothing has
      shipped, so none exist outside a dev device that updated mid-snooze — and the service's
      own restore names the rule on its first success. Whatever durable write closes the
      `armed` half closes this one; they are one write.
      **And two more on the same subsystem** (Codex, PR #36): *both* of §5.8's endings — the
      status broadcast's and the pre-restore read-back's — call `controller.end` without
      following a refused release with `ensureCapAfterRefusedEnd`. Every other ending on the
      service does: the explicit end, presence, the cap, a clock change. Neither of these
      trigger events is guaranteed to repeat, so a retryable refusal leaves the record, tile
      and notification claiming a snooze, and the rule stuck deactivated, until an unrelated
      wake or the cap. Plausibly one line each; left with the rest because it is the same
      question about what a refused release leaves behind, and because they arrived on this
      PR's eighth and ninth review rounds. **Fix both together** — an earlier note here said
      the broadcast was the *only* such path, which was wrong in exactly the way that lets the
      second one survive a fix.

- [x] **Tie a snooze to the rule that was enforcing it** (Codex, PR #36, raised rather than
      built). Ownership is answered against whatever rule id the app holds *now*, and nothing
      else. Two cases slip through it, both starting the same way — the user deletes the rule
      and the tile's shade-open `ensureRule()` mints a replacement:
      - **A `REMOVED` broadcast racing that replacement** names an id the app no longer holds,
        so it is read as somebody else's and discarded.
      - **With no process alive to hear the broadcast at all**, the next restoring wake's
        read-back looks at the *replacement* — enabled, `STATE_FALSE` — and reports `INACTIVE`.
        The snooze ends as `DND_TURNED_OFF`, which is silent, when the truth is
        `LOST_CAPABILITY`, which explains itself. A lost capability disappearing behind the one
        ending designed to be quiet is the failure §5.8 keeps re-finding in different clothes.
      **A short-lived memory of the displaced id was tried here and taken out again**
      (2026-08-25). It closed the broadcast race and then produced a fresh defect on each of
      three consecutive review rounds — retained forever, so a late status change ended an
      unrelated later snooze; then consumed, but unconditionally, so a concurrent replacement
      had its own memory wiped instead. Each guard was correct and each exposed the next,
      which is the signal that the mechanism was wrong rather than unfinished: ownership
      inferred from a value that moves needs a new guard for every way it can move. Ownership
      is back to the id the app holds now, and the broadcast race is a known gap again — the
      same one this item exists to close properly.
      **The fix is to stop inferring ownership and record it**: put the enforcing rule's id on
      `ActiveSnooze`, so both the broadcast and the read-back compare against the rule *this
      snooze* was armed with rather than against whatever the app holds now. That also retires
      the displaced-id memory entirely, since there would be nothing left to infer.
      Deliberately not folded into PR #36: it changes the persisted record's shape, and it
      arrived late on a PR whose ownership fixes were themselves generating findings. Worth
      doing on its own, with its own migration story and a clear head.
      **Landed 2026-09-05.** The record carries the enforcing rule's id, written with
      `armed` at the arm and again on every successful re-assertion the service makes —
      the no-service restore writes nothing after its zen write, so a pre-field record it
      re-asserts stays unnamed until the service next restores it (the entry above, still
      open); the broadcast gate
      compares against it first, and both read-backs — the service's and the no-service
      restore's — ask about it rather than the current id. A record with no rule named
      (written before the field existed) falls back to the current id, so nothing older
      changes behavior. `SPEC.md` §5.8 records the decision.

- [ ] **A reboot that stays locked outlasts the cap** (flagged by Codex on PR #8).
      `BOOT_COMPLETED` reaches credential-unaware components only after the *first unlock*,
      and the snooze record lives in credential-protected storage, so a phone rebooted
      mid-snooze and left locked past its cap never runs the boot receiver — while the zen
      rule may still be on from before. Fixing it means a minimal record in device-protected
      storage (the cap instant and the rule id, nothing more — the anchor and place name stay
      credential-protected), a direct-boot-aware receiver on `LOCKED_BOOT_COMPLETED`, and a
      release path that works with only that. Worth confirming on hardware first: whether
      DND survives a reboot at all, and whether `setAutomaticZenRuleState` is callable
      during direct boot — the fix is shaped differently if either answer is no.
- [x] **A backwards wall-clock change can outlast the cap** (flagged by Codex on PR #8).
      The cap alarm was `RTC_WAKEUP` and the expiry test read `Clock.systemUTC()`, so both
      moved with the wall clock: setting the date back kept DND on past the 24 h backstop,
      which is principle 1's failure. Fixed as `SPEC.md` §7 now describes — the record
      stores its wall-clock deadline alongside the clock offset it was written under, the
      cap alarm is `ELAPSED_REALTIME_WAKEUP`, every cap decision takes the smaller of what
      the two clocks say is left, each reboot restates the offset (ending the snooze if that
      restate cannot be written, since a stale offset is believed rather than ignored), and
      a `TIME_SET` change folds the remaining time back into the wall deadline (uptime's
      answer would otherwise die with the next boot) and
      re-checks the cap and ends the snooze only if it is already due. That receiver
      deliberately **never re-arms from the record as found** — against a stale offset a
      backwards change would compute a longer delay than the one already armed and replace a
      correct alarm with an overlong one, which is the overrun this item exists to remove;
      the one sanctioned re-arm is the post-restate one the closed sub-item below describes,
      when the frame being read was written that instant. The change is performed
      through the running service wherever one will start, since the record and the
      controller are two copies of the same snooze and repairing only the first leaves
      `+30 min` to write the pre-change deadline back over it; a record carrying **no**
      offset ends on a clock change rather than being stamped with a frame it was never
      measured in. An earlier attempt
      using a process-wide anchored clock is recorded in §7 as the trap it turned out to
      be: it overran the cap whenever the record crossed a process boundary.
      - ~~Still open: a forward change that does **not** clear the deadline leaves the record
        reading the shortened wall answer while the armed alarm still counts the original
        elapsed delay~~ — **closed** (2026-08-21), exactly as this entry proposed: both
        performers re-arm the cap immediately after a restate reaches disk, when the frame is
        provably fresh; the never-re-arm rule still governs every other path, and §7 carries
        the amendment with the safety argument (an armed alarm implies a this-boot offset, and
        where the offset really is stale no alarm survived the reboot to be replaced). A
        refused re-arm ends the snooze like a refused restate write does — the record would
        otherwise promise a deadline no scheduled alarm honors, with only a log saying why
        (Codex, PR #63). Pinned by the forward, backward, refused-re-arm, and no-service
        fallback tests in `SnoozeServiceClockChangeTest`.
      - Still open, and shared with the locked-boot item above: a clock moved **while the
        phone is off**, or a reboot that stays locked so the boot receiver never restates
        the offset. Wall time is already wrong by the time anything runs, with no second
        frame left to check it against, so the 24 h ceiling is the only backstop and a
        smaller shift is undetectable. The direct-boot record fixes both at once.
- [ ] Pre-existing DND: Snoozemo arms on top and, on release, turns off only its own rule
      (`SPEC.md` §5.6).
- [ ] **Bug: turning off system Bedtime Mode while a Snoozemo snooze is still armed shows every
      notification** (maintainer, 2026-08-23), when it should stay silenced — Snoozemo's own zen
      rule is still `STATE_TRUE`, so the platform's composed interruption filter should still be
      restrictive regardless of what any other rule just did. Needs investigating on a real device
      (`android.app.AutomaticZenRule`/`NotificationManager` compose multiple active rules by their
      own logic, not this app's, and the sandbox has no DND-capable emulator) before guessing at a
      fix — candidates include a stale `policyAccess()`/rule-state read after the Bedtime toggle,
      Bedtime's own rule taking exclusive ownership of the interruption filter instead of union-ing
      with Snoozemo's, or a One UI-specific composition quirk (`SPEC.md` §10). Not touched by the
      screen-split PR that logged this.
- [x] **Sharing the debug log** (`SPEC.md` §4.6) — the user-facing half of the Phase 3 log,
      matching the sibling repos: a `Share debug logs` action through the system share sheet with a
      copy-to-clipboard fallback (no `INTERNET`, so the share sheet *is* the transport), and a
      post-crash banner offering to share the crashed run or dismiss it. Only a crash raises the
      banner — an ordinary process death, force-stop, or app update leaves the run shareable without
      nagging. Sizing matters: the payload crosses a Binder transaction twice, and an over-large one
      fails both silently, so bound it per section and in total. **The `Share debug logs` action's
      home is `SettingsScreen`** (maintainer, 2026-08-23, once the screen split below landed) —
      beside the debug-log toggle it already carries, not a new screen of its own. **The crash
      banner's home is `MainScreen`** instead (maintainer, refined once the split above landed) —
      the screen the user actually lands on, above even the Do-Not-Disturb-access banner, rather
      than a screen only reached by navigating to Settings. **Landed**: planned in `docs/DEBUG.md`
      first (comparing the sibling Simmo/ClothesCast repos' own implementations, then narrowing —
      Snoozemo has no rules/settings dump to report, so the structured header is build/device/
      permission-and-capability state only), then built as `app/snooze/DebugReport.kt`
      (`DebugReport.share`, mirroring Simmo's `DebugReport`/ClothesCast's `BugReport` shape: an
      injectable-seamed clipboard-then-chooser flow, a pure `buildDebugReportPayload` with its own
      section budgets summing under `MAX_SHARE_PAYLOAD_CHARS`) plus three new `DebugFileSink`/
      `DebugLogging` read methods (`hasPinnedCrash`, `readPreviousOrCrash`, `consumeCrashPin`) and
      a `CrashBanner` composable. The pin is consumed only on a landed clipboard copy — the durable
      proof of delivery `ACTION_SEND` itself can't provide — never on the chooser merely opening,
      so a share that didn't land keeps the crash log for a retry. Covered by `DebugFileSinkTest`,
      `DebugLoggingTest`, `DebugReportTest` (payload assembly, bounds, and the privacy-floor
      regression `docs/PRIVACY.md` promises), `DebugReportShareTest`, `MainScreenScreenshotTest`
      (the crash banner), and `SettingsScreenScreenshotTest` (the share row). Thirty rounds of
      Codex findings on PR #89 landed in the same PR. Six on the crash-pin/dismiss mechanism: a config
      change mid-Share/Dismiss could strand the outcome on the now-dead activity instance — fixed
      with `DebugLogging.watchCrashPinOutcome`/`DebugReport.watchShareOutcome`, mirroring
      `watchSaveOutcome`'s existing single-slot, re-read-the-truth shape, with `crashPending`
      routed through the watch rather than a landed copy alone; `consumeCrashPin`'s copy+delete
      fallback read `runCatching{}.isSuccess` instead of `delete()`'s own return, so a refused
      delete read as consumed — fixed to read the delete's own boolean; a landed copy could still
      consume the pin when the previous-run read had timed out, or failed outright
      (`readText()` throwing) without that being distinguished from a genuinely empty read — fixed
      with `DebugReport.Payload.pinConsumeSafe`, gated on a new `readSucceeded` flag threaded
      through `readPreviousOrCrash` (and a pre-existing bare `Log.w` on that path, the one call
      site in the file not wrapped in its own `runCatching`, fixed alongside it); and Dismiss
      discarded `consumeCrashPin`'s result entirely, leaving a refused consume with no explanation
      — fixed with `DebugLogging.dismissCrashPin`/`watchDismissOutcome`/`lastDismissFailed`,
      mirroring the share-outcome plumbing, surfaced as "Couldn't dismiss — try again" and
      deliberately distinct from a Share's own refused consume, which stays unsurfaced on purpose.
      Three more, unrelated to the pin mechanism: the report's "Location (foreground)" line
      collapsed a coarse-only grant into a plain "denied", indistinguishable from no grant at all
      — fixed by reporting `locationFineGranted`/`locationCoarseGranted` separately and labeling
      the three cases distinctly; turning debug logging off deletes a pinned crash asynchronously
      on the sink's own worker without notifying `watchCrashPinOutcome`, so a banner already on
      screen kept offering to share a file that no longer existed — fixed with an `onDisabled`
      callback on `DebugFileSink.setEnabled`, fired once the delete completes and wired to the
      same watch; `docs/PRIVACY.md`'s "short version" and "What leaves your phone" summaries
      still claimed Android's new-phone transfer was the only way stored data could reach another
      device, contradicting "The debug log" section further down the same policy — fixed to name
      sharing as a second, user-initiated way, still never automatic; a second Share tap while an
      earlier attempt was still collecting its payload started a second unsynchronized thread, so
      whichever attempt happened to finish last in real time won `lastShareFailed` even if it was
      the *older* tap — fixed with an `attempt` ticket on `share()`; and the first version of that
      fix drew the ticket from a field on the activity, which a configuration change resets to
      zero — behind the process-level high-water mark `DebugReport` already compares against, so
      every share the replacement instance fired read as stale — fixed by moving ticket issuance
      into `DebugReport.nextAttempt()` itself, the same owner that compares tickets, so a
      configuration change (which only resets activity-scoped state) can no longer desynchronize
      the two. Two more after that: the ticket fix above still compared an attempt against the
      highest *applied* ticket, so an older attempt could still apply its own outcome the moment
      it completed as long as nothing had been applied yet — even after a newer attempt's ticket
      had already been issued and was still in flight — fixed by comparing against the highest
      *issued* ticket instead, so only the single most-recently-issued attempt can ever apply;
      and the payload's own privacy-floor test fed fixtures that never contained the banned
      values it was asserting against, so it passed regardless of whether the code was correct —
      fixed by splitting it into a genuinely structural test (the header has no string field a
      coordinate/SSID/place name could pass through) and a test that exercises realistic
      banned-looking values in `previousRun`/`recentLog` and documents that those two channels are
      forwarded verbatim, with the real floor held by `SnoozeDebugLog` call-site discipline. Two
      more, both about a "successful" outcome that quietly wasn't the whole story: a share whose
      previous-run read timed out or failed left the shared text silently missing whatever it
      would have shown — a pinned crash included — while still reporting the share as fully
      successful, indistinguishable from a genuinely empty previous run — fixed by having the
      payload say so explicitly (`--- Previous run --- (could not be read in time — try Share
      again)`) instead of rendering the same blank section either way; and turning debug logging
      off could have storage refuse to delete one or more files, which `deleteEverything()` only
      logged before still reporting the disable as a clean success — the pinned crash and its
      banner correctly stayed (`hasPinnedCrash` re-reads the real file), but nothing told the user
      their delete request only partly landed — fixed by threading the delete's actual result
      through `DebugFileSink.setEnabled`'s `onDisabled` callback to a new
      `DebugLogging.lastDisableCleanupFailed`, surfaced on the Settings row distinct from a
      refused setting save. Two more, on that same round's own fixes, folded back into the
      commits that introduced them since each finding was on already-unmerged work: the
      cleanup-failure fix covered the interactive toggle path but not a process restart under an
      already-Off setting, where `DebugFileSink.start(false)` retries the delete but never
      reported its result — fixed by giving `start()` the same `onDisabled` callback
      `setEnabled` has, wired to the same field and watch; and the privacy-floor test's own
      fixture coordinate, meant to look banned, was an actual real-world address (Google's own
      Mountain View headquarters) rather than a plainly fictional pair as `AGENTS.md` requires —
      fixed by replacing both occurrences with `0.000000,0.000000`. Three more, all the same
      shape: a retry only cleared its own activity-local failure flag, never the process-level
      outcome a config change or restart mid-retry would reload — `DebugReport.nextAttempt()` now
      clears `lastShareFailed` the moment a new ticket is issued (safe, since only that ticket's
      own completion may set it again); `DebugLogging.dismissCrashPin()` now clears
      `lastDismissFailed` before its own consume even starts; and `DebugLogging.lastDisableCleanupFailed`
      — which nothing had ever cleared, since only a disable ever wrote it — is now reset on a
      successful re-enable, so it can no longer resurface at a later restart under a switch that
      has been back On for a while. One more from that same round: the attempt ticket only ever
      guarded `lastShareFailed`, never the delivery itself — a second tap while an earlier attempt
      was still collecting its payload still started a second, unsynchronized delivery, so both
      attempts could write the clipboard and open a chooser, unordered, letting a slower older
      attempt overwrite a retry's report on the clipboard or open a second chooser after the user
      had already seen the retry resolve — fixed by serializing delivery itself under a dedicated
      lock, re-checking the ticket once that lock is actually held (not just at entry) so a
      superseded attempt found stale only once it reaches the front of the queue skips delivery
      entirely; kept as a separate lock from the one `nextAttempt()` uses, so issuing a ticket on
      the tap thread never waits on a background attempt's binder/IPC work. One more, round
      sixteen: `setEnabled`'s Off/On calls are ordered on `DebugLogging`'s own worker, but the
      delete a disable triggers runs on the *sink's own separate* worker, asynchronously — so a
      quick Off-then-On could have the re-enable clear `lastDisableCleanupFailed` first, only for
      the disable's own still-in-flight delete callback to complete afterward and overwrite it
      with `true`, showing a cleanup failure under a switch already back On. Fixed with a
      `disableGeneration` counter, bumped by every toggle before dispatching to the sink; a
      callback whose captured generation no longer matches was superseded by a later toggle and
      discards its own outcome instead of applying it — also applied to `install()`'s own startup
      retry, for the same race against an early manual toggle. Two more, round seventeen: a crash
      marker can land without its content ever reaching disk (process death between the marker
      write and the run's own content write), so a pinned `crash.log` could read back blank —
      `wasCrash` reads true from the marker alone, but the old blank check treated it the same as
      a genuinely empty previous run, letting a successful share consume the only evidence a crash
      happened at all without ever having carried it — fixed by folding "a pinned crash whose file
      exists but reads back blank" into the same omission check `pinConsumeSafe` and the payload's
      own warning line already used (the wording was also generalized from "could not be read in
      time" to "could not be included in this report", since it no longer names a single cause);
      and `startShare`/`copyToClipboard` each already catch their own exception internally and
      return false normally, so `share()`'s outer `runCatching` around each seam never actually
      saw it — leaving a landed clipboard copy with a chooser that silently never opened, or a
      failed copy, with no diagnostic explanation anywhere — fixed by logging inside each
      function's own `runCatching`, where the exception is still visible. Two more, round
      eighteen, both on the `disableGeneration` fix: the Settings row's own reconciliation only
      re-read `lastDisableCleanupFailed` when the *requested* value was a disable — but a
      requested *enable* that storage refused never reaches `DebugLogging.setEnabled`'s persisted
      branch at all, leaving `lastDisableCleanupFailed` exactly as it was and the switch snapped
      back to Off, while the screen's gate on the requested value quietly kept showing the
      optimistic clear — fixed by reading the field unconditionally, which is safe since a
      genuinely successful enable already clears it synchronously before this callback runs; and
      gating `onCrashPinOutcome`'s own invocation on the same generation check as the
      cleanup-failure verdict suppressed the pin-state notification too — a crash.log the
      disable's own delete had genuinely removed left `crashPending` stuck true on screen, since
      nothing else re-reads `hasPinnedCrash` while the activity stays on the same screen — fixed
      by firing the watch unconditionally, since whether the file still exists is always this
      callback's own real answer regardless of which generation asked for the delete. Two more,
      round nineteen: the delivery-serialization fix's own ticket check only caught an attempt
      superseded *before* it started delivering, not one whose tap landed while an earlier,
      still-current attempt was already mid-delivery — that earlier attempt can't be interrupted
      once its clipboard write or chooser launch has started, so a tap landing in that window
      still went on to open a second chooser and copy a second time once it reached the front of
      the queue — fixed with a `deliveriesCompleted` generation counter, snapshotted at `share()`'s
      entry: an attempt that finds the counter moved since it started reuses the in-flight
      delivery's own outcome instead of duplicating it, so the outcome it reports still reflects
      what genuinely reached the user rather than a fabricated failure; and `hasPinnedCrash`'s own
      `crash.exists()` check collapsed a genuine I/O failure into the same `false` as an honestly
      absent pin, with nothing logged either way — fixed by logging the sanitized exception before
      falling back to `false`, matching `readPreviousOrCrash`'s own existing pattern. That specific
      failure mode has no dedicated regression test — `File.exists()` doesn't throw from ordinary
      filesystem tricks (a directory-in-place-of-a-file, an occupied path), only from a
      `SecurityManager` denial, and nothing in this suite has a working technique for that; noted
      rather than silently claimed as covered. One more, round twenty, caught on the very fix
      above: the mid-delivery reuse's early return skipped the outcome-application block
      entirely, and the earlier, now-stale attempt's own outcome-application skips too since its
      ticket no longer matches — so a reused *failure* never reached `lastShareFailed` or
      `watchShareOutcome` at all, leaving the user with no failure message even though nothing
      actually delivered. Fixed by applying the reused outcome through the same
      `synchronized(applyLock) { if (attempt >= attemptTicket) { ... } }` check before returning
      it, so the latest ticket still authoritatively updates visible state whether it delivered
      itself or reused an overlapping delivery's result. One more, round twenty-one: that fix
      reused *any* overlapping outcome, success or failure — but reusing a failure means the
      second tap's own clipboard write and chooser launch are never even attempted, so a user who
      taps Share again while a failed first attempt is still resolving gets nothing for it: no
      chooser opens, and they just see the same failure message reappear, indistinguishable from
      the second tap having done nothing at all. Fixed by only reusing a *successful* overlapping
      delivery; a failed one now falls through so the latest attempt gets a genuine retry with its
      own clipboardWrite/chooserLaunch calls. (A second finding on the same head — sanitizing the
      throwable passed to `Log.e` in these same catch blocks — was declined: the codebase's own
      floor for logs is coordinates, SSIDs/BSSIDs, and place names, none of which a clipboard,
      chooser, or file-I/O exception in this path can plausibly carry, and the exact
      `Log.e(TAG, "<description>", it)` shape is already used consistently in dozens of
      already-reviewed call sites throughout this file.) Three more, round twenty-two:
      `docs/PRIVACY.md`'s "what the report contains" list omitted the capture timestamp,
      application id, debuggable flag, and locale, all of which `buildDebugReportPayload`
      genuinely includes — fixed by adding them to the disclosure, none of them anything
      requiring a behavior change. The `deliveriesAtEntry` snapshot the mid-delivery-overlap
      checks (rounds 19–21) rely on was taken inside `share()` itself, on the caller's own
      background thread — but that thread's actual scheduling can lag the tap that started it,
      so a retry tapped while an earlier attempt was still delivering, whose thread wasn't
      scheduled until after that delivery finished, would sample `deliveriesCompleted`
      post-increment and miss the very overlap its tap occurred during, delivering a second
      time regardless — fixed by having `nextAttempt()` capture the snapshot synchronously on
      the tap thread itself (keyed by ticket in a small map `share()` looks up), where
      thread-scheduling delay can't reach it. And `readPreviousOrCrash`'s own initial
      `crash.exists()` check — the one deciding which file to read — wasn't wrapped in its own
      `runCatching` the way `hasPinnedCrash`'s equivalent check (round 20) already was; an
      exception there escaped the worker's `Runnable` entirely, so
      `onResult` was never called and every `Share` then waited out its own two-second timeout
      and logged a misleading "timed out" instead of the real storage failure — fixed by
      wrapping it the same way, returning an explicit failed read instead. One more, round
      twenty-three, on the very next line: the *second* `file.exists()` check in the same
      function — deciding whether the picked file (`crash` or `previous`) is actually there —
      was already wrapped in `runCatching`, but a genuine failure there collapsed to the same
      `false` as an honestly absent file, unlogged, and `readSucceeded` then computed `true`
      from that `false` (`!fileExists`) — reporting a failed check as a clean empty read rather
      than the retry-worthy failure it was. Fixed the same way as the check above it: log the
      exception and return an explicit failed-read result. That specific throw path has the
      same test gap as the two exists()-related fixes before it (28, 33) — `File.exists()`
      doesn't throw from this suite's usual tricks, and this one additionally shares a single
      lazily-resolved directory with the check above it, so a throwing `dirProvider` can't
      isolate just this call either; noted rather than silently claimed as covered. One more,
      round twenty-four, back on `MainActivity`: a retry-enable tapped on a previous instance
      can still be in flight when a configuration change hands off to a replacement — that
      replacement's own `onStart` read of `lastDisableCleanupFailed` runs before the retry's
      write settles, so it can copy the stale pre-completion value, and the tap's own completion
      callback belongs to the dead instance, so nothing else was correcting it.
      `debugLogWatch`'s own callback, which *is* registered on the live replacement, only
      refreshed `debugLogEnabled` and `debugLogSaveFailed` when it fired — never
      `debugLogCleanupFailed` — so a stale "some saved files couldn't be deleted" warning could
      sit under an enabled switch indefinitely. Fixed by refreshing it there too. Also corrected
      that field's own doc comment, which still claimed the read was gated on the requested
      value being a disable — a claim the earlier unconditional-read fix (25) had already made
      false without the comment being updated to match. Three more, round twenty-five: the
      shared report's "Location (background)" line read `grantLabel` on
      `ACCESS_BACKGROUND_LOCATION` even in the `direct` flavor, which never declares that
      permission and never needs it for its foreground-service tracking (`SPEC.md` §3.4) — so a
      direct build always reported "denied", a false capability problem for anyone diagnosing it.
      Fixed with a `backgroundLocationLabel` helper that reads "not required for this build"
      whenever the flavor-specific `locationTrackingNeedsBackgroundPermission` is false, covered
      by a new `DebugReportTest` case across all three (required-and-granted,
      required-and-denied, not-required). `consumeCrashPin`'s copy+delete fallback wrapped
      `crash.exists()`/`renameTo`/`copyTo`/`delete` in a single `runCatching` whose
      `getOrDefault(false)` discarded any exception among them the same way it discarded an
      honest refused-delete `false` — losing the diagnostic a genuine storage failure needs.
      Fixed by logging the exception before falling back; the existing "a crash pin that cannot
      move stays pinned for a retry" fixture already forces `copyTo` to throw (a same-name
      occupied-directory destination) and continues to assert the fallback still resolves
      cleanly, so no new test was needed to cover the throw path itself — only the fix's log
      line is new, and (per this file's established practice for logging-only additions
      elsewhere in this same feature) isn't independently asserted. And `appVersionName`/
      `appVersionCode` silently substituted "unknown"/-1 on a `PackageManager` exception with no
      log line — fixed the same way as `startShare`/`copyToClipboard`'s own logging a few
      rounds back, covered by a new `DebugReportShareTest` case that removes the app's own
      package from the shadow `PackageManager` (forcing the same `NameNotFoundException` a real
      lookup failure would throw) and confirms the share still completes with the documented
      fallback rather than hanging. One more, round twenty-six, fresh evidence after round 28's
      earlier fix: that fix only *logged* a `hasPinnedCrash` metadata-check failure, but still
      collapsed it into the same `false` a genuinely-absent pin reports — so the post-crash
      banner would silently hide a crash that was still really sitting there, unread, on a
      transient I/O failure, with nothing on screen telling the user it couldn't be checked.
      Fixed by giving `hasPinnedCrash` a second `checkSucceeded` parameter, mirroring
      `readPreviousOrCrash`'s existing `readSucceeded` idiom; `MainActivity`'s two call sites now
      leave `crashPending` untouched on a failed check rather than downgrading it to "nothing
      pinned" (the failure itself is already logged at the file layer). Covered by a new
      `DebugFileSinkTest` case using the same throwing-`dirProvider` trick as the earlier
      `readPreviousOrCrash` regression. **Declined**, same round: a suggestion that a Share whose
      clipboard copy landed but whose crash-pin consume then failed should surface that failure
      on the share outcome — this is the exact trade-off finding 6 above already made and tested
      deliberately (`a share that fails to consume the pin still reports what it delivered`): the
      copy genuinely landed, so the share genuinely succeeded, and the file-layer refusal is not
      silent — `crashPending` is re-read (via `watchCrashPinOutcome`, unconditional since round
      26) immediately after, so the banner stays visibly on screen with its own retry affordance
      rather than a distinct message. Replied with the reasoning and resolved. One more, round
      twenty-seven: `deliveriesCompleted`/`lastDeliveryResult` were recorded only *after* the
      pin-consume wait finished, inside the same `deliveryLock` critical section as the wait
      itself — so a retry tapped once an earlier attempt's clipboard write and chooser launch had
      already both genuinely landed, with only the (up to two-second) pin cleanup left
      outstanding, blocked on `deliveryLock` for that same duration before it could even see the
      outcome waiting for it, reading as the retry silently doing nothing. Fixed by recording the
      outcome and releasing `deliveryLock` before the pin-consume wait begins, so a share() call's
      own synchronous wait on its own pin consume no longer holds up anyone else's read of
      `deliveriesCompleted`. Covered by a new `DebugReportShareTest` case: attempt 1's own
      clipboard/chooser calls resolve immediately but its `consumeCrashPin` blocks; attempt 2,
      tapped only once attempt 1 reaches that blocked wait, must resolve within 500ms with its own
      real clipboard write and chooser launch (correctly finding no overlap, since attempt 1 had
      already fully delivered by the time attempt 2's ticket was drawn) rather than waiting out
      attempt 1's still-open cleanup step. Round twenty-eight brought two more findings, one fixed
      and one declined. Fixed: the cold-start `hasPinnedCrash` read in
      `readNotificationsAfterFirstFrame` is the *only* check that ever runs for a fresh process —
      nothing else re-checks until a Share/Dismiss/settings-toggle outcome fires `crashPinWatch` —
      so round twenty-six's "leave `crashPending` alone on a failed check" fix did nothing for a
      failure on that very first read: there was no prior successful reading to preserve, so
      `crashPending` just sat at its compile-time default `false`, indistinguishable from a
      confirmed absence, for that process's entire lifetime. Fixed with one immediate retry on a
      failed cold-start check — enough for the failure this actually guards against (a momentary
      metadata-access hiccup, not a persistent condition); a second consecutive failure is already
      logged at the file layer and left as the one case this can't self-heal without the app's next
      launch. Not independently tested with a forced two-failures-in-a-row fixture — the same test
      gap already accepted for `hasPinnedCrash`'s own failure path at the `MainActivity` layer in
      round twenty-six, for the same reason (no seam to inject a controllably-failing-then-
      succeeding `File.exists()` at this layer); the lower-level mechanism's own correctness is
      covered by `DebugFileSinkTest`. **Declined:** a suggestion that a crash file evicted from
      `cacheDir` between the banner showing and the user's Share tap should surface an explicit
      "try again" warning instead of the share completing looking clean. `SPEC.md` §4.6 is explicit
      that this exact race is anticipated and that silence is the *correct* behavior — "the banner
      checks the file is still there and stays silent if it isn't — offering to share a log that no
      longer exists is worse than saying nothing" — and unlike the earlier timeout/read-failure
      omission cases (4, 5, 34), a genuinely evicted file cannot be recovered by a retry, so a "try
      Share again" message here would be actively misleading rather than merely quiet. The banner
      also isn't left stuck: `consumeCrashPin`'s no-op success on an already-gone file still fires
      the crash-pin watch unconditionally (round 26), which re-reads `hasPinnedCrash` fresh and
      correctly clears `crashPending` once the share completes. Replied quoting the spec and
      resolved. One more, round twenty-nine: `DebugLogging.hasPinnedCrash`/`readPreviousOrCrash`'s
      own fallback for a null `sink` — meaning `install()` either hasn't run yet or genuinely failed
      and left `sink` permanently null — reported a confirmed clean result (`checkSucceeded`/
      `readSucceeded` both `true`) rather than a failed one. A crash.log from a previous run exists
      independently of whether this process's own `install()` call has succeeded, so a missing sink
      can never actually confirm absence — only "not checked", the same as the check itself
      throwing. Fixed by reporting a failed check/read instead, which composes for free with the
      retry `MainActivity`'s cold-start read already applies (round 28) for the ordinary,
      self-healing startup race; a persistent installation failure is the one case genuinely left
      unable to self-heal, matching round 28's own accepted stopping point. Covered by updating the
      two existing "before install" `DebugLoggingTest` cases to assert the corrected (failed, not
      clean) outcome. Round thirty brought two more, both fixed. `readPreviousOrCrash`'s own
      `!fileExists`/`readText()` failure paths still carried the stale `wasCrash = true` from the
      earlier crash-pin check forward even once the file was confirmed gone — reporting a vanished,
      unrecoverable cache-evicted crash as a retry-worthy read failure (the exact case round 28
      declined making loud, but reached this time through a different code path Codex found:
      `readText()` throwing after the file vanished in the gap before it, or the plain existence
      re-check finding it gone). Fixed by reporting confirmed absence (`wasCrash = false`,
      `readSucceeded = true`) for both, distinguishing a genuinely vanished file from a real read
      failure (a directory sitting where a file is expected, `DebugFileSinkTest`'s own fixture) by
      re-checking existence after the failure rather than trusting the exception's type — the first
      version of this fix used `FileNotFoundException`'s type alone and broke that existing test,
      since the JVM throws the identical exception for both cases; caught by the full suite before
      pushing. And `DebugReport`'s five capability-check helpers (`isPolicyAccessGranted`,
      `isPermissionGranted`, `isLocationServicesEnabled`, `isBatterySaverOn`, `isTileAdded`)
      substituted `false` on their own exception, so a transient system-service failure read in the
      shared report exactly like a confirmed denial or a confirmed-off toggle, with the only trace
      of the real cause sitting in logcat the report's recipient never sees. Fixed by returning
      `null` instead, rendered as "unknown" through `grantLabel`/`foregroundLocationLabel`/a new
      `boolLabel` helper. Origin/main moved during this round (an unrelated Play-update-banner PR
      touching the same shared UI files); rebased with three real conflicts resolved by hand
      (interleaved but non-overlapping additions each time) — full suite green throughout, and
      Roborazzi's own screenshot comparisons would have caught any real merge mistake. A
      thirty-first round brought a real fifth: the vanished-file recheck's own `file.exists()`
      call can itself throw, and `runCatching { ... }.getOrDefault(false)` discarded that
      exception the same way it discarded an honest "still exists" `false`, leaving it unlogged
      unlike every sibling check in the function — fixed by logging it before falling back;
      behavior unchanged (a failed recheck still falls through to the retry-worthy path, correctly,
      since it can't confirm the file is actually gone), purely closing the missing diagnostic. No
      dedicated regression test: `File.exists()` doesn't throw under normal JVM I/O conditions
      (only via a `SecurityManager`, unsupported cleanly on JDK 21's test harness), so there's no
      practical way to force this specific branch. A separate finding on the same round was
      **declined and flagged instead of fixed**: a *persistent* `DebugLogging.install()` failure
      leaves `crashPending` at its compile-time `false` forever — the exact residual gap the
      thirtieth round's own fix already named as accepted ("a persistent installation failure is
      the one case left genuinely unable to self-heal"), and the fourth finding on the same
      "boolean collapses a check-failure into confirmed absence" pattern (rounds 28, 30 ×2). Per
      the standing "stop patching once findings on the same mechanism stop converging" guidance,
      this one is recorded below under *Decisions needing review* instead of patched narrowly, and
      the review thread was left open rather than resolved. A thirty-second round brought a real,
      distinct concurrency bug: `deliveriesCompleted++`/`lastDeliveryResult = delivered` were
      written only under `deliveryLock`, but `nextAttempt()` reads `deliveriesCompleted` under
      `applyLock` instead — deliberately, so a tap never blocks on an in-progress delivery — so
      the two different locks guarding the same field gave that read no happens-before guarantee
      against the write, letting a retry's baseline snapshot land inconsistently between the
      counter bump and the result assignment and duplicate a delivery that had already reached the
      user. Fixed by also wrapping the write in `synchronized(applyLock) { ... }`, cheap since that
      lock's critical sections are already brief field writes and it's reentrant; `nextAttempt()`
      itself still never touches `deliveryLock`. No dedicated regression test: the race needs a
      window between two statements with no injectable seam, and now that both writes are atomic
      under one lock, that window no longer exists to construct a test against. A thirty-third
      round brought two more, both fixed. `foregroundLocationLabel` checked a confirmed coarse
      grant before checking whether the fine check had itself failed, so a failed fine check next
      to a confirmed coarse grant read as "granted (coarse only)" — a label that asserts fine is
      confirmed absent, which a failed check never confirmed; fixed with a distinct branch ahead of
      it ("granted (coarse); fine check failed"), leaving "coarse only" for a genuinely confirmed
      fine denial. And a cold start with Do Not Disturb access still missing routes straight to
      `PermissionsScreen` (`applyAccess`'s one-time onboarding routing) — the actual first-landed
      screen in that case, not `MainScreen` — so a crash from before that same cold start went
      unseen until the user finished onboarding and navigated back on their own, contradicting
      `SPEC.md` §4.6's own justification for the banner's placement ("the screen the user actually
      lands on"). Fixed by rendering the same `CrashBanner` on `PermissionsScreen` too, wired to the
      same `crashPending`/`shareFailed`/`dismissFailed` state, rather than suppressing the
      onboarding route — that would strand a user with both a missing permission and a pending
      crash on the disabled Arm screen instead of the interstitial that actually fixes the missing
      permission. `SPEC.md` updated to describe the real landing-screen behavior; new
      `PermissionsScreenScreenshotTest` coverage. A later round found the *third* instance of the
      same class — `onCreate` restores the screen from saved state, so a process killed while the
      user was in Settings is restored there, which also had no banner — and rather than patch a
      third screen, the rule itself was made exhaustive: **every screen renders the banner while a
      crash is pinned** — there were exactly three, so no future routing change could reintroduce
      the gap, and the spec no longer had to reason about which screen the user "lands on" at all.
      (Superseded when the licenses page landed: `SPEC.md` §4.6 now scopes the rule to **every
      screen a cold start can land on**, with `LicensesScreen` a stated exception and its cost
      written down. The reasoning above is unchanged for the three screens it was written about.)
      A thirty-fourth round brought one more, fixed:
      the mid-delivery reuse branch gated on `lastDeliveryResult.reachedUser` alone, but a
      delivery can reach the clipboard or chooser while its payload never actually carried the
      pinned crash (the previous-run read timed out, failed, or read back blank) — so an
      overlapping retry, whose own payload collection might genuinely have captured the crash,
      had its delivery skipped and its pin left unconsumed, making the explicit "try Share again"
      silently do nothing. Fixed by tracking `lastDeliveryPinConsumeSafe` alongside
      `lastDeliveryResult`, written under the same `applyLock` critical section so the pair stays
      consistent, and requiring it for reuse; an incomplete delivery now falls through the same
      way a failed one already does. Two existing mid-delivery tests were also corrected — they
      used `pinConsumeSafe = false` for the delivery they expected to be *reused*, which no longer
      qualifies.
- [x] **Simplified `DebugReport.share()`'s concurrency by coalescing at the tap** (maintainer,
      2026-08-23, in PR #89 itself rather than a follow-up). Twelve of that PR's forty-nine
      findings (10, 11, 12, 21, 27, 29, 30, 32, 40, 46, 49) were all in this one function's
      concurrency, and each fix had added another field or condition to the same mechanism:
      `attemptTicket`, `deliveriesCompleted`, `lastDeliveryResult`, `lastDeliveryPinConsumeSafe`, a
      `deliveriesAtIssue` map, and two locks — all to answer one question, *what happens when the
      user taps Share twice quickly*. **Landed**: `DebugReport.shareInFlight`, raised
      synchronously by `nextAttempt()` on the tap thread and cleared when that attempt's outcome
      lands, with both Share affordances (the Settings row and the crash banner's button) disabled
      on it and reading *Sharing…* while it holds. The second concurrent tap can no longer be made,
      so `deliveriesCompleted`, `lastDeliveryResult`, `lastDeliveryPinConsumeSafe`, the
      `deliveriesAtIssue` map and the whole overlapping-delivery reuse branch are gone — a net
      ~250 lines removed across the class and its tests. `deliveryLock` and the ticket check stay
      as the floor beneath the gate, since gating is a UI contract and the function must still
      behave if a future caller doesn't honor it. The flag is process-level for the same reason
      the ticket is: a configuration change mid-share must not hand the replacement instance a
      re-enabled button for a share still running. It clears before the pin-consume wait, not
      after, for the same reason the outcome always did (round 27) — holding the button disabled
      through up to two seconds of cleanup would read as the app doing nothing.
- [x] **A `SettingsScreen` button to the system zen rule's own interruption-filter screen**
      (maintainer, 2026-08-23), labeled `Filters` — lets the user edit which calls, messages,
      alarms and apps break through Snoozemo's rule, which used to be reachable only by finding
      the rule in system DND settings by hand. Distinct from the DND-access row's
      `ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS` (that grants the *permission*; this opens the
      *rule's own* configuration). **Landed**, on the third try at the target, each wrong guess
      caught by a stronger check than the last: this entry's own draft named
      `ACTION_AUTOMATIC_ZEN_RULE_SETTINGS`/`EXTRA_AUTOMATIC_ZEN_RULE_ID` on `NotificationManager`,
      neither of which exists there; PR #88's first landed version instead used
      `NotificationManager.ACTION_AUTOMATIC_ZEN_RULE`/`EXTRA_AUTOMATIC_RULE_ID`, which do exist
      and passed a same-PR Robolectric test asserting exactly those values, but Codex found no
      receiver for that action anywhere in AOSP Settings; reading AOSP Settings' manifest and
      `ZenModeFragmentBase` source directly (not javadoc alone) turned up the real pair —
      `android.provider.Settings.ACTION_AUTOMATIC_ZEN_RULE_SETTINGS` with
      `Settings.EXTRA_AUTOMATIC_ZEN_RULE_ID` — a different class than either earlier guess, and
      the one actually declared as an exported intent-filter on `Settings$ModeSettingsActivity`.
      That intent-filter is gated behind the `android.app.modes_ui` feature flag ("Modes"), which
      AOSP ties to API 35 with no lower-API path to the same screen (Codex, PR #88, a fourth
      round). Rather than probing `PackageManager.resolveActivity` per device and hiding the row
      when it comes back empty, minSdk was raised to 35 (`SPEC.md` §11) — the row's own repair
      surface for a genuinely refused `startActivity` (`openSettings()`'s existing `runCatching`)
      was already there for actual platform refusals; a *guaranteed*-absent receiver on part of
      the install base called for dropping that part of the install base, not for a second code
      path to detect and work around it. `ZenController` now exposes the rule id it already holds
      via `ruleId()` (a memory read once warmed, like the arm path's own id read). The row is
      hidden, not disabled, whenever DND access isn't granted or no rule exists yet
      (`MainActivity.filtersRuleId`).
- [ ] **`refreshAccess()`'s own `zen.policyAccess()` read has no failure handling beyond "leave
      state as it was and hope the next refresh corrects it"** (Codex, PR #88) — the comment on its
      catch already says as much ("the screen keeps whatever it last knew, and the next refresh
      asks again"), and that's pre-existing, not something the Filters row introduced. Codex's
      specific ask — clear `zenRuleId` when this read throws — was left out of PR #88 as out of
      scope for a row that only *reads* the existing `access` field, not because the underlying
      concern is wrong: a genuinely stuck `access`/`zenRuleId` after a transient read failure,
      with no subsequent refresh ever succeeding, is a real (if narrow) gap. Worth a proper look at
      `refreshAccess()`'s failure handling in general — what it does for `access` itself, not a
      Filters-specific patch — if this comes up again or gets revisited for other reasons.
      **`access` settled 2026-08-31 (maintainer): keep the last reading, and say so accurately.**
      The box stays unchecked because one part does not close with it — see the Filters residue
      below. What was real about `access` is narrower than the entry above says, and was being
      mis-stated: the catch
      claimed the next refresh would ask again, which holds for `onStart` and a record change but
      not for the access *broadcast*, where the failed read was itself the notification and nothing
      is queued behind it.
      Two alternatives were weighed and declined. Clearing `access` to unknown reads like the safe
      answer and is not: `MainScreen` gates the entire primary-action block on `GRANTED`, so it
      would take `Release` away from a running snooze over a binder blip, and on a first-read
      failure it changes nothing since `access` is already null. Retrying behind an injected
      executor is the only option that closes the window and stays available if this is ever seen
      in the field — the seam is proven in `SnoozeNotifications`, and an injected clock is what the
      testing rules *require* for time-dependent behavior rather than something to avoid — but it
      was not worth the machinery for a read that fails only when the process is going down anyway.
      **Still open: the stale-*granted* Filters row.** An earlier draft of this entry claimed
      Codex's original `zenRuleId` ask was moot because `filtersRuleId` gates on
      `access == GRANTED`. That gate covers one direction only (Codex, PR #159): it hides the row
      on a stale *denied* reading, and a failed revocation broadcast leaves the opposite — `access`
      stale at `GRANTED`, so the row is still offered, deep-linking a zen rule the revocation
      removed. Left as-is rather than fixed, and recorded rather than closed: it needs the
      revocation and the read failure *together*, it costs a dead link rather than a snooze, and
      clearing `zenRuleId` in the catch would blank a working row every time the read merely
      blipped. Whatever eventually closes the `access` window — the injected-executor retry above
      is the candidate — closes this with it, since the stale reading is the shared cause.
- [x] `docs/PRIVACY.md` must describe what the log carries **before** the sharing surface ships —
      that ordering is the rule, not a preference (AGENTS.md, *Privacy*). **Landed** alongside the
      sharing surface above: "The debug log" section now describes the `Share debug logs` button
      and the crash banner, what the report adds beyond the log itself, and restates the floor.

## Phase 6 (M6) — Internal-track release on Play

- [x] **Open-source licenses page, linked from Settings.** (maintainer, 2026-08-23)
      **Landed**: `LicensesScreen.kt`, reached by a "Licenses" row at the foot of
      `SettingsScreen` beside the version and the privacy policy link — the same shape and
      position as the sibling Simmo repo's. Names only, one row each, with the version and
      the license behind a tap (`SPEC.md` §4.7). The list is read from a committed
      `res/raw/aboutlibraries.json` regenerated by `./gradlew :app:exportBundledLicenses`,
      one per flavor rather than one shared file, since `play` bundles Play's update library
      and `direct` bundles none of it; CI regenerates both and fails on drift.

- [x] **Crash reporting (Firebase Crashlytics), `play` flavor only.** (`SPEC.md` §12,
      `docs/crashlytics.md`) **Landed**: `play` declares `INTERNET` and reports crashes;
      `direct` gains neither the reporter nor the permission, so that flavor still cannot
      open a network connection at all. **Superseded in part by PR #166**, which put both
      this and Firebase Analytics behind one consent card and renamed the Settings row to
      *Help make Snoozemo better*: reporting is no longer on by default, nothing is sent
      until the card is answered, and Analytics is now in the build. The `play` manifest
      starts every Firebase SDK with collection off and the app applies the stored answer at
      startup, so an install that has not consented never begins collecting. The Play
      "Advertising ID: not used" answer still holds — `play` removes `AD_ID` and switches the
      SDK's advertising-ID collection off (`DeclaredPermissionsTest` fails if it reappears).
      The
      build activates it only when `app/google-services.json` exists, so fresh clones,
      forks and every CI job but `deploy` build with it dormant.

      Two follow-ups this leaves, both owned by the maintainer rather than the code:

      - [x] **Create the Firebase project and set `GOOGLE_SERVICES_JSON`.** Done — the
            secret is in the `production` environment. `Materialize Firebase config` in
            `release-build` gates on `HAS_FIREBASE_CONFIG == 'true'` and has been
            *succeeding*, not skipping, on `main` pushes (e.g. run 34342045104), so every
            released AAB now ships with crash reporting live rather than dormant. Steps, for
            re-doing it: `docs/crashlytics.md`.
      - [ ] **Decide whether a failed delete of queued crash reports needs its own
            warning on the switch** (Codex, PR #113, P2 — **deferred, not declined**).
            `deleteUnsentReports()` returns a `Task` whose completion this code discards, so
            a deletion that fails is reported to the user as a clean opt-out even though
            `docs/PRIVACY.md` promises waiting reports are deleted. The finding is right.

            Not fixed in that PR on purpose. Surfacing it properly means a **third** failure
            state on the row, distinct from "couldn't save this setting" — the shape the
            debug log already has with its separate `lastDisableCleanupFailed` line — and
            that needs new user-facing copy, which is the maintainer's to approve
            (`AGENTS.md`, *Translations* and *Concise copy*) rather than invented while they
            were offline. It also sits inside the mechanism the question below reopens, so
            it may be reshaped by that answer.

            The narrower alternative if a new row state is judged not worth it: observe the
            task and record the failure in the debug log only, so it is at least
            reconstructible, without adding a fourth thing the Settings row can say.

      - [x] **Decide whether a Settings switch is enough, or Snoozemo needs a consent
            surface** (2026-08-28). **Answered by building it, PR #166**: a switch the user
            has to go looking for is not the same as having been asked, so Snoozemo now has
            the consent card the sibling apps share — *Help make Snoozemo better?*, one
            answer covering crash reports and analytics together, and nothing sent until it
            is answered. The cost that was weighed against it (a surface in front of a user
            who opened the app to snooze) is paid once: ignoring the card is itself a
            complete answer, since nothing collects while it stands.

      - [ ] **Decide whether the off switch must also stop every Firebase network
            connection** (2026-08-25, narrowed 2026-09-01). **The feature-level half is
            settled and shipped** (PR #166): off means **no crash reports and no usage
            statistics**, one answer governing both, and `docs/PRIVACY.md` says so as a
            promise the code keeps — the two `setCollectionEnabled` calls are what make it
            true, and nothing is sent before the card is answered. Defaults stay on for Play
            in-app updates, and `INTERNET` is not treated as a problem in itself, since most
            Play apps hold it and defending its absence costs the product without buying the
            user anything.

            **What is still open is only the network half**: whether "off" should also mean
            the Firebase stack opens no connection at all. Nothing in `docs/PRIVACY.md`
            promises that today — it is careful to describe the feature, not the socket —
            so this is a decision about going *further* than what shipped, not a gap between
            the docs and the code.

            **The invariant that does matter: no user data leaves the device, and anything
            that does is under the user's configuration.** That is what users and the EU
            care about, and it is the line to hold and to keep testing. Crash reports carry
            a stack trace, device model and app version — no coordinate, no SSID/BSSID, no
            place name, no snooze timing, and no debug log — because nothing attaches custom
            keys and logs no custom Analytics events — the breadcrumb trail a report carries
            is built from the SDK's automatic events, which name none of those things. The
            user can switch even that off. `SPEC.md` §12's floor is
            unchanged, and `DeclaredPermissionsTest` plus the absence of any key-attaching
            code are what keep it honest.

            Consequences already applied, and both safe under either answer: the shipped
            switch already gates the feature, so no behavior changed; and the question the
            release pipeline had to answer was whether crash reporting is **enabled in the
            build**, not whether the manifest holds a permission. (The CI gate that once
            enforced that distinction, `PLAY_DATA_SAFETY_DECLARED`, was deleted on
            2026-09-10 — `SPEC.md` §3.7 records why. The reasoning about *which question to
            ask* stands; only the flag is gone.)

            **What deciding the stronger option would take**, so the choice is costed rather
            than guessed: drive `firebase_data_collection_default_enabled` (verified present
            in `firebase-common`'s `DataCollectionConfigStorage`) from the same switch, then
            confirm on a device with a network monitor that nothing else in the Firebase
            stack still calls out — Firebase Installations declares `INTERNET` of its own and
            this sandbox cannot observe it. The claim is only worth making in
            `docs/PRIVACY.md` if that check is actually done.

      - [x] **Cover `MainActivity`'s gated `onStart` store reads with a test.** Each of
            these rows shows the tapped value at once and writes it on a worker, so the
            read that runs after every start would repaint the *stored* value over a tap
            that has not landed. The counters are what stop that, and they were held by
            **inspection and symmetry, not by a test** — there was no way to keep a write
            in flight across a stop/start.
            **The seam turned out to be the store locks** (PR #246): holding a file's
            write lock parks the worker inside the store's own commit, which is exactly
            the window between the tap and the completion callback. So
            `MainActivityStoreReadGateTest` covers `askWhenToUnsnoozeWrites`,
            `snoozeRingerWrites` and `debugLogWrites`, each with **both halves** — a
            restart with nothing in flight repaints from the store, and one with a write
            in flight does not. The control is not ceremony: the read sits behind a frame
            callback and a `post`, so a held-case test alone would pass just as well if
            the read never ran, and the debug-log control caught a real setup bug in the
            first draft (its worker writes the store after the tap, so a store value set
            before that drains is simply overwritten).

      - [ ] **The consent card's read is the fourth of those, and needs more than the
            seam.** It is gated on `crashReportingWrites == 0` like its three siblings
            (Codex, PR #166) — but also on `CrashReporting.isAvailable`, which reads false
            under Robolectric because `FirebaseApp.getApps` is empty, as
            `CrashReporterTest` documents and asserts. So the branch cannot be entered
            from a unit test at all, and no write-in-flight seam changes that. Covering it
            means initializing a `FirebaseApp` in the test, which pulls the real
            Crashlytics SDK into the JVM suite — worth costing before doing, and not the
            same size of job as the three above.

      - [ ] **Confirm the Firebase project's Analytics data-retention setting before the next
            `play` upload.** `docs/PRIVACY.md` now tells users how long usage statistics are
            kept, and names Google's default of two months and the fourteen-month maximum
            rather than a value for this project — because the value is a project setting
            nothing in this repo can read. Check what it is actually set to, and if it is not
            the default, say so in the policy rather than leaving the reader to assume.

      - [x] **Update the Play Console Data Safety form before the next `play` upload.**
            Done (maintainer, 2026-09-09).
            It moved from "no data collected, no data shared" to *crash logs,
            diagnostics, device or other IDs, app interactions, and approximate location
            — collected, not shared, optional* (`docs/play-store-declarations.md`). Shipping crash
            reporting under the old answer is a policy violation, not a stale doc, so this
            one is blocking rather than tidy-up.

            The third type was the maintainer's call (2026-08-25) after Codex pointed out
            that `docs/PRIVACY.md` already says Crashlytics records an installation
            identifier, so omitting it would under-declare. **App interactions is the
            fourth**, added when Firebase Analytics landed: its automatic events are what
            Play means by app interactions, so the three-type answer became an
            under-declaration the moment the SDK was in the build. The separate
            **Advertising ID** question stays *no*: Analytics merges `AD_ID`, and `play`'s
            manifest removes it with `tools:node="remove"` and switches
            `google_analytics_adid_collection_enabled` off, which is what keeps that answer
            true — `docs/play-store-declarations.md` spells the distinction out, since
            answering it yes off the back of the Data Safety row would be wrong.

- [x] Release signing and a `deploy` job that builds a downloadable AAB. **Landed**:
      `signingConfigs["release"]` (`app/build.gradle.kts`) reads the upload keystore from
      `RELEASE_KEYSTORE_FILE` and its companion env vars, attaching only when they're present so
      a fresh clone still builds unsigned; the `deploy` job in
      `.github/workflows/ci.yml` builds `:app:bundlePlayRelease` on every push to `main`
      and publishes it two ways: as a downloadable `app-release-aab` workflow artifact, and — on a
      **release-worthy** push only (Codex, 2026-09-03) — attached
      to a **GitHub prerelease** named by its versionCode (`scripts/publish-github-release.sh`).
      A push whose whole queued range is housekeeping sets `RELEASE_NOTES_SKIP=true` and the
      release step is gated on it, so such a push leaves the artifact alone.
      That artifact expires and is reachable only from its own run, so the prerelease is the durable
      answer to "which build is **released**" for the manual seed upload Play requires
      (`docs/play-store-internal-track.md`) — **released, not current** (Codex, 2026-09-03),
      and a `main` tip can be behind it in two different ways (Codex, 2026-09-03, again —
      the first correction lumped them together and claimed an artifact that a docs-only
      push never produces):
      - **A code-lane push whose entire *queued range* is housekeeping** builds the AAB and
        uploads the `app-release-aab` artifact, then skips the prerelease on
        `RELEASE_NOTES_SKIP`. **The range, not the push** (Codex, 2026-09-03) — the
        workflow computes notes from the last run that actually published, so a `ci:`-only
        push still publishes when an earlier push's subjects are queued behind a failed or
        skipped upload, and only a range with nothing release-worthy in it skips. Where it
        does skip, the newest run's artifact is the only build of that tip, which is what
        `docs/play-store-internal-track.md` tells a reader to fetch.
      - **A docs-only push** never reaches `release-build` at all (`classify` sets
        `docs_only` and the job is gated on it), so there is no artifact *and* no
        prerelease. Nothing in the APK changed, so the newest prerelease still describes
        what is installed — and anything queued behind a failed upload stays queued for the
        next code push rather than being lost.

      A run superseded by a later push publishes no prerelease, so among prereleases the
      newest is always the newest release-worthy build. R8 was the one piece held back
      from this slice; it has since landed as its own follow-up, below.
- [x] **Run the shipping build through R8 — shrinking, optimization and obfuscation**
      (`SPEC.md` §3.7). **Landed**: `isMinifyEnabled` and `isShrinkResources` are on for the
      release build type on every machine, not only in CI (PR #122), and the pull-request build
      job builds the release APKs so that coverage lands on every PR. The debug build deliberately does not run R8:
      AGP disables optimization *and* obfuscation for debuggable builds (it warns if you ask
      anyway), so minifying it could only run the shrinker — a strict subset of what the release
      variants already cover, at the cost of a slower build (Codex, PR #121). So the debug
      build is the one that stays fast to iterate on; a local *release* build runs R8 like
      any other, which is the point — the artifact that ships is the one anyone can reproduce.
      **This started as a shrink-only run (`-dontoptimize -dontobfuscate`) and was changed**
      (maintainer, 2026-08-26): from February 2027 Play requires a minimum of 25% coverage across
      *optimization, shrinking and obfuscation*, measured as DEX code optimization, with reduced
      visibility and publishing capability below the threshold. Shrink-only leaves two of the
      three at zero, so it could never have satisfied it.
      Sizes, release APK, unminified against full R8: `play` 29.2 MB -> 3.2 MB and `direct`
      25.7 MB -> 2.3 MB. But almost all of that is the shrinker: against the *shrink-only* build
      this PR started from (6.6 MB and 4.8 MB) the APKs halve again, while the **AABs barely move
      at all** — 4.3 MB and 3.2 MB, within ~2%, marginally larger. Optimization and obfuscation
      are here for the threshold, not for bytes; say so rather than claiming a size win for them.
      **Verified in the sandbox, not on a device**: both flavors' `assembleDebug` and
      `bundle*Release` build clean with no `missing_rules.txt`; every one of the app's 106 strings
      and all of its own drawables, raw and xml resources are `reachable` in the shrinker's
      `resources.txt` (what it drops is library-owned — `androidx.window` attributes, Play
      Services' sign-in glyphs, androidx-core's pre-Lollipop notification layout assets); every
      manifest-declared component, `BackstopWorker`, and AboutLibraries' `$$serializer` classes
      are present in the shrunk dex. What is still owed is the install: **run a CI-built APK of
      each flavor on a handset** before trusting a shrunk build, and re-check the Licenses screen
      in particular, since its JSON parse is the one reflective path in the app.
      Firebase ships its own shrinker directives — `firebase_common_keep.xml` (which keeps
      `google_app_id`, `gcm_defaultSenderId`, `google_api_key` and the rest of the
      google-services–generated strings) and `firebase_crashlytics_keep.xml` — and both arrive
      with the AARs, so they are in every `play` build's merged resources whether or not the
      plugins are applied. Confirmed present in the shrinker's report; no rule needed here.
- [ ] **PR CI still doesn't run the Crashlytics plugin's own R8-era tasks** (Codex, PR #121).
      The `deploy` job materializes `app/google-services.json` from `GOOGLE_SERVICES_JSON`, so
      only there do the google-services and Crashlytics plugins apply; a pull-request build has
      neither. Most of that gap is narrower than it looks — the plugins add *tasks and generated
      resources*, not classes, so R8's code input is byte-for-byte the same either way, and the
      generated resources are keep-protected by the AARs above. What is genuinely new and
      genuinely unexercised is the mapping-file upload the Crashlytics plugin registers **only
      when minification is on**: turning R8 on activates a deploy-job code path that has never
      run, and the deploy job is where it would first fail. Two things to settle, and both are
      the maintainer's:
      1. **The mapping upload is now required, not pointless** — this reversed when the build
         went from shrink-only to full R8 (2026-08-26). With obfuscation on, a Crashlytics stack
         trace is unreadable without the mapping file for that exact build, so
         `mappingFileUploadEnabled` must stay **on** and the upload must actually work. It still
         cannot be exercised from a sandbox with no `google-services.json`, which makes the first
         `deploy` run after this lands the thing to watch: confirm a `play` crash de-obfuscates in
         the console before trusting the channel. **`direct` has no reporter at all**
         (`SPEC.md` §12), so its traces are now obfuscated with no mapping anywhere — the cost of
         that flavor's independence, recorded so it is a known state rather than a surprise.
      2. Whether a pull-request build should get a Firebase config at all. Codex's suggestion,
         and it would close the gap properly — but it means a secret in a `pull_request`-triggered
         job that runs PR-controlled build code, against a repo that deliberately builds
         Crashlytics-dormant everywhere outside `deploy` (`docs/fork-safe-ci.md`,
         `docs/crashlytics.md`). That is a CI security-posture decision, not an implementation
         detail.
- [ ] **Automatic upload to the Play internal track.** Deliberately not the first `deploy`-job
      PR's scope (maintainer, 2026-08-22): a `r0adkll/upload-google-play` step plus the "What's
      new" generation from commit subjects described in `AGENTS.md`, and their own
      doc/secrets-table additions, were built and then pulled back out so that PR could stay
      focused on the manual-build path.
      **The code half has since landed, opened as its own PR (2026-08-23) rather than merged
      straight to `main`** — the release-notes generator (ported from the sibling
      Simmo/Type Launcher repos' deploy job, unchanged in shape), the `Compose Play Store release
      notes` and `Upload to Play Store internal track` steps, and `docs/play-store-internal-track.md`'s
      matching setup steps (4-6: enable the API, create the service account, grant it "Release to
      testing tracks" only) and secrets-table entry. Every added step gates on
      `PLAY_SERVICE_ACCOUNT_JSON` being present, so the PR is safe to merge on its own — nothing
      uploads until the secret exists.
      **That code is on `main` and has been running on every push since.** `Build the release
      AAB` signs a bundle, `Publish a GitHub release` tags it `v<versionCode>`, and the two
      Play steps after it (`Compose Play Store release notes`, `Upload to Play Store internal
      track`) skipped for want of `PLAY_SERVICE_ACCOUNT_JSON` until it was set on 2026-09-09.
      Nothing further is owed in the workflow; what remains is Console-side and the
      maintainer's:

      - [x] **Add `PLAY_SERVICE_ACCOUNT_JSON`** to the `production` environment (maintainer,
            2026-09-09) — set, so the next push to `main` was the first automated upload
            attempt. It is **failing**: the Play API answers `The caller does not have
            permission` when the action opens an edit, which is the service account
            authenticating but holding no access to `app.snoozemo`. That is a Console grant
            (Users and permissions → invite the service account's email → app access with
            "Release to testing tracks"), not a workflow fault, and until it is done the
            internal track stays on whatever was last uploaded by hand. The prerequisites it
            was gated on, kept for the
            record and because one of them is not separately verifiable from here: the
            maintainer reports the rest were already in place, and the background-location
            permissions form was **not** re-confirmed in this session. If it turns out not to
            be filed, the symptom is unmistakable — every automated upload fails, on every
            push, rather than shipping anything undeclared (setup steps 4-6,
            `docs/play-store-internal-track.md`). The gates were:
            - **every App content declaration in `docs/play-store-declarations.md` is filed
              and confirmed in Console** — that doc is the list, deliberately not restated
              here. Three rounds of review on PR #241 each found a different declaration
              missing from a copy of it kept in this file (app interactions and approximate
              location, then the background-location permissions form, then the
              foreground-service type), because the declarations have changed three times
              since August and a hand-copied list goes stale in one direction only: it
              silently shrinks the prerequisites. Read the source instead. Two of its rows
              carry work the code cannot do — the background-location permissions form and
              the foreground-service justification both need a demonstration video, and
              those filming steps are still open in Phase 3, so check there rather than
              inferring from Play's approval of the listing that they are done;
            - the service account is granted "Release to testing tracks" only, never a
              production-track scope.

            The permissions form is the one whose absence bites hardest: the Publishing API
            enforces it as a hard precondition, so the secret added before it makes every
            automated upload fail on every push to `main` rather than merely shipping
            undeclared.
      - [x] **The `PLAY_DATA_SAFETY_DECLARED` gate is gone** (maintainer, 2026-09-10). It was
            set on 2026-09-09 — as a *secret* rather than a variable, so the first automated
            run stood the upload down — and deleted the next day rather than corrected, because
            it could not do the job it appeared to: once true it stays true, so a later
            data-collecting dependency passes straight through. `SPEC.md` §3.7 carries the
            reasoning and what holds the line instead. `PLAY_SERVICE_ACCOUNT_JSON` is now
            the only setting the upload waits on.
      - [x] **Decide what the first Play "What's new" card should say.** **Decided: accept the
            one wrong card** (maintainer, 2026-09-09) — the internal track is two testers, so
            a stale first card costs nothing worth building a mechanism to avoid, and it
            self-corrects on the second release. No first-adoption base is being added; the
            paragraph below records what that card will look like so nobody re-diagnoses it
            as a bug. Nothing has ever
            published, so the range base falls back to the oldest run the Actions API returns,
            which at one 100-run page per workflow id against ~116 `main` runs to date lands
            near the start of the project.
            The GitHub prereleases show the result today: `v488`'s notes open with "Turn Do Not
            Disturb on and off with Snoozemo's own rule" and truncate at eight bullets, because
            the 500-character budget drops trailing subjects and keeps the oldest. So the first
            automated upload would put the project's earliest bullets on the card, and only the
            second one onward reads correctly — after a publish exists, the base is found and
            it self-corrects. Two ways out: accept the one wrong card, or teach the walk an
            explicit first-adoption base — a repository variable naming the SHA to start
            from, read only while no run has published. A manual Console upload is **not** a
            third option (Codex, PR #241): publication is discovered solely by querying
            Actions runs for a `Publish` (formerly `Build and release`) job whose `Upload to
            Play Store internal track` step concluded success, and a Console upload creates no run, so the next
            push would fall back to the same oldest visible run and print the same stale
            card. That option was ruled out on its merits before the decision above was
            taken, not by it.
- [x] **No Firebase App Distribution here.** Dropped before it was ever built — the sibling
      repos ran it alongside the Play internal track, publishing every push to the same
      testers, and have all since retired it. The internal track is the only channel this
      repo is wiring up; a debug APK is something you build locally, not something CI hands
      out. Decision and the trade that would re-open it: `SPEC.md` §3.7.
- [x] Make a release build **fail** when its version can't be derived from git, rather than
      warning (`app/build.gradle.kts`). The fallback exists so a checkout without git still
      builds; once a build can reach a tester or Play, falling back to versionCode 1 is
      either a rejected upload or a phantom downgrade, and a warning in a CI log is not
      where anyone would find it. Same for the shallow-clone case, which is worse because
      the count *looks* fine — the build already warns; a release build should refuse.
      *(Landed: `checkReleaseVersionDerivation` fails every `pre*ReleaseBuild` when the
      count, hash, or clone depth kept the version from being derived; debug builds, tests,
      and lint on a shallow checkout are untouched.)*
- [x] **Gate a release build on the merged `playRelease` manifest**, the way
      `checkReleaseVersionDerivation` gates it on a derived version. `DeclaredPermissionsTest`
      asserts the permissions the Play declarations rest on, but unit tests run on the debug
      build type alone (`app/build.gradle.kts` — enabling release unit tests needs
      `compose.ui.test.manifest` moved off `debugImplementation` first, or the screenshot tests
      lose the activity they launch), so it reads `playDebug`. Nothing today makes the two
      differ — no release source set, no `releaseImplementation`, and the permission sets match
      apart from the applicationId suffix on `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` — so
      this closes a gap by construction rather than fixing a live bug (Codex, PR #102). A task
      reading `SingleArtifact.MERGED_MANIFEST` for the `playRelease` variant and failing on
      `INTERNET`, `AD_ID`, a typed `FOREGROUND_SERVICE_*`, or any `foregroundServiceType` is
      the shape; hook it the way the version check hooks `pre*ReleaseBuild`.
      *(Landed: `verifyPlayReleaseManifest` / `verifyDirectReleaseManifest` read each release
      variant's `SingleArtifact.MERGED_MANIFEST` and fail its package, bundle, and assemble
      tasks — `play` on `AD_ID`, a typed `FOREGROUND_SERVICE_*`, any `foregroundServiceType`,
      or a missing `ACCESS_BACKGROUND_LOCATION` / `INTERNET` (required now, not refused, since
      Crashlytics landed — §12); `direct` on `INTERNET`, `ACCESS_BACKGROUND_LOCATION`, or
      `AD_ID`. Hooked on the package and bundle tasks rather than `pre*ReleaseBuild`, which
      runs before the manifest is merged. CI's "Verify the release manifest guard" step
      proves the wiring and, per flavor, the refusal of a fixture manifest carrying everything
      that flavor's rules refuse — each rule's own diagnostic asserted, the proofs sharing the
      variants' rule sets — the way the version guard is proved against a faked shallow clone.)*
- [ ] **Maintainer decision: does WorkManager's merged `FOREGROUND_SERVICE` permission matter?**
      The `play` release manifest carries `android.permission.FOREGROUND_SERVICE` and `WAKE_LOCK`
      from WorkManager, though Snoozemo's own manifests request neither and no service declares a
      `foregroundServiceType` (`DeclaredPermissionsTest` pins the typed permissions and the
      service types — not the bare `FOREGROUND_SERVICE`, and not `WAKE_LOCK`, so a change to
      either of those goes unnoticed by it). Play reviews the
      *type*, and there is none — so the expectation is that no Foreground service types section
      appears in Console. Confirm that when filing the other declarations; if a section does
      appear, it needs a decision before upload rather than a form filled in on the spot, since
      `SPEC.md` §3.3's whole argument is that Snoozemo must not enter a foreground-service review.
      Reasoning and the options are in `docs/play-store-declarations.md`.
- [x] Data Safety declaration: **crash logs, diagnostics, device or other IDs, app
      interactions, and approximate location — collected, not shared, optional**
      (`SPEC.md` §12). Filed (maintainer, 2026-09-09). **This covers the Data Safety form
      only** — the
      background-location permissions declaration this item also points at is a separate
      form, not confirmed here, and the Phase 6 turn-on item says what happens if it is
      not on file. This item used to read
      "no data collected, no data shared"; that answer was correct until crash reporting landed
      and is now false of a reporting-enabled `play` build, so filing it would be a policy
      violation rather than a stale note (Codex, PR #113 — it was still standing here after the
      rest of the sweep). **App interactions joined it when Firebase Analytics landed** (Codex,
      PR #166): the SDK's automatic events are what Play means by app interactions, so the
      three-type answer became an under-declaration the moment the dependency was in the build.
      The separate **Advertising ID** question stays *not used*, which `play`'s manifest is what
      keeps true — it removes `AD_ID` and switches the SDK's advertising-ID collection off. The field-by-field answers and their
      reasoning are in `docs/play-store-declarations.md`, together with every other App content
      questionnaire and the drafted text for the background-location permissions declaration;
      filing them in the Play Console is the maintainer's own step.
- [x] In-app prominent disclosure before the location permission prompt (`SPEC.md` §3.2/§12).
      **Landed**, rewritten 2026-08-22 to match the sibling ClothesCast repo's shape — which has
      already cleared Play review with it — after the original full-screen version drew several
      rounds of Codex findings the maintainer judged as more machinery than Play actually needs:
      the `Location` row (`LocationPermission`, mirroring `NotificationPermission`'s tri-state
      shape; `LocationPromptStore` tracks foreground and background denial history separately,
      mirroring `NotificationPromptStore`) launches the foreground request (fine + coarse)
      directly, the same as every other row — no disclosure precedes it. Only the *background*
      request gets one, since that is Play's restricted permission: a small `AlertDialog` shown
      after foreground is granted, stating what location is for, that tracking only runs while a
      snooze is armed, and that it never leaves the phone, with Continue launching
      `ACCESS_BACKGROUND_LOCATION` and Not now dismissing. No dedicated screen, no navigation
      state, no `BackHandler` — a dismissable dialog needs none of that. Covered by
      `LocationPermissionTest` (:core), `LocationPromptStoreTest`, and Roborazzi screenshot tests
      for the row's three states. **Still owed:** the demonstration video (below).
      - **Specifically flagged by Codex on the original version: whether
        `backgroundLocationPermission.launch()` can show the "Allow all the time" dialog at
        all**, versus needing to route the user to the app's location-permission Settings page
        instead. **Confirmed (maintainer, 2026-08-23, real Pixel 9)**: it shows the real system
        picker, matching ClothesCast's own `LocationSettings.kt`'s identical
        `launch(ACCESS_BACKGROUND_LOCATION)` call — Snoozemo's `MainActivity.kt` already uses the
        same `registerForActivityResult(ActivityResultContracts.RequestPermission())` pattern, so
        there was nothing to change here; this was purely the device-matrix uncertainty the
        earlier note flagged. Filming step 1 (below) is done — the remaining steps are open.
      - **Plan for filming the demonstration video** (maintainer asked for this 2026-08-22; step 1
        done 2026-08-23, steps 2-7 not yet executed — reordered 2026-08-23 to insert a permission
        reset before recording and move arming after it, Codex, PR #98). Order matters — the first
        step below
        decided whether the later ones were even possible to film as written:
        1. ~~Resolve the background-dialog question first~~ — **done (maintainer, 2026-08-23,
           real Pixel 9)**: tapping the `Location` row twice (foreground, then Continue on the
           rationale dialog) shows the real system "Allow all the time" picker. No
           Settings-fallback fix needed; the video can show a real system prompt as planned.
        2. **Reset location permissions before doing anything else** (Codex, PR #98, second
           pass — a real ordering bug in this plan, caught immediately after step 1's
           confirmation left both permissions granted on the test device). Settings → Apps →
           Snoozemo → clear permission + storage, so the `Location` row is back in its
           `ASKABLE` state and `LocationPromptStore`'s denial history is gone too. This has to
           happen **before** arming, not after: `fixLocation()`
           (`app/src/main/kotlin/app/snoozemo/ui/MainActivity.kt:842-856`) opens the app's
           Settings page instead of a dialog once both permissions already read `GRANTED` — so
           filming step 4 below with permissions already granted (as they are right now, from
           confirming step 1) would show nothing but a Settings-page deep link, not the prompts
           the video needs. And resetting *after* arming would revoke the very grant the just-
           armed snooze depends on, degrading or ending it before steps 5-6 could film a real
           departure.
        3. **Enable mock locations**: Developer Options → "Select mock location app", plus one of:
           a joystick/route-simulation app from Play (e.g. "Fake GPS Location-GPS JoyStick" or
           "Fake GPS Location and Joystick" — both use the same official test-provider mechanism,
           no root); or a command-line-driven mock provider for scripted, repeatable moves —
           [android-mock-location-for-development](https://github.com/amotzte/android-mock-location-for-development)
           or its fork
           [android-mock-location-from-command-line](https://github.com/jarridgraham/android-mock-location-from-command-line)
           take lat/lon over `adb shell am broadcast`; Appium's `io.appium.settings` app supports
           the same via `adb shell am start-foreground-service`. Either way this is what stands in
           for a real walk, so the phone never has to physically leave — and a scripted/route
           option can move faster than actual walking speed if a real-time walk would make the
           recording too long.
        4. **Record in one take** (`adb shell screenrecord` or the device's screen recorder),
           starting before tapping the `Location` row: the foreground system dialog → grant →
           the background rationale dialog → Continue → the background system dialog → grant
           "Allow all the time".
        5. **Still in the same recording, now that permissions are granted**: arm a snooze at
           the current location (from the tile or `DebugScreen`) so the geofence registers
           around the phone's real position with full tracking from the start — the
           geofence/presence work landed in Phase 3 as of 2026-08-22, so this is now real, not a
           stub. Armed *after* the permission grant this time (see step 2's own note on why the
           original ordering had this backwards), not before it.
        6. **Still in the same recording**, use the mock-location app to move the reported
           position outside the anchor's geofence radius, and show the exit actually firing —
           the ongoing notification updating and Do Not Disturb turning off — so the video
           demonstrates the permission driving the feature, not just being requested and left
           unused.
        7. Trim and attach the recording to the Permissions Declaration Form alongside a written
           justification. **Correction (2026-08-23): that justification is not actually drafted
           anywhere yet** — `docs/play-store-internal-track.md` only notes that the form exists
           and what it's blocked on; this step still needs the written text itself, not just the
           video.
        - **Open question, checked 2026-08-23, still not settled:** whether Play's reviewers
          accept a video that shows Android's own "mock location app active" status-bar indicator
          during the walk-away portion, or expect an unmistakably real walk instead. Google's own
          Play Console Help page on background location (`support.google.com/googleplay/android-developer/answer/9799150`)
          says the video must "clearly demonstrate the location-based feature," without stating
          how the location change may be produced — no explicit confirmation or prohibition of
          mock/simulated location found in official docs or Play Console Help community threads
          after a real search. The practical reasoning for using mock location anyway: showing a
          real home/office location in a submitted video is itself worth avoiding, and mock
          location via Android's own official Developer Options mechanism is standard practice —
          but this is still a real, unverified risk, not a confirmed-safe path. Still worth a
          direct check (or asking in the Play Console Help community) before relying on it for
          the actual submission — a rejected declaration costs a real review cycle.
- [x] **Resolved 2026-08-24 — `setup_location_allowed` (renamed from `setup_location_granted`)
      reads "Allowed"**, not "Tracking your place": settled by the same app-wide `Allow`/`Allowed`
      standardization above, not as a standalone copy change. This also closed the `direct`-flavor
      concern Codex flagged — "Tracking your place" claimed a capability `DurationOnlyPresenceMonitor`
      (`presence/src/direct/`) cannot provide until Phase 7's foreground-service monitor lands,
      and "Allowed" reads true regardless of what the permission is *for*, so no `direct`-specific
      special case was needed.
- [x] **Stop a transferred snooze from silencing a new phone** (Codex, PR #23) — a
      principle 1 bug and a prerequisite for shipping below. If an OEM transfers
      app-private data despite `allowBackup="false"`, an unexpired `active_snooze` lands on
      the new phone and `BootReceiver` restores whatever record it finds, re-asserting the
      zen rule (`SPEC.md` §8.3) — a new phone going quiet on its first boot for a snooze
      armed on a different device. **Both proposed fixes landed, because they fail in
      different places:**
      - `res/xml/data_extraction_rules.xml` declares a `<device-transfer>` exclude — the
        maintainer's suggestion, and the better mechanism, since the record never arrives.
        It names `active_snooze`, `pending_failure`, `notification_prompt`, `zen_rule` and
        `tile_presence`: each one *acts* on the new phone rather than merely sitting there
        (a stale failure notice, a suppressed permission prompt, a rule id that could name
        someone else's rule, a tile claimed but absent). **Excluded by name, never in
        bulk** — saved places and per-place policies stay transferable, so *Settle the
        backup story* below is exactly as open as it was.
      - The record also carries a **device stamp** (`RecordOrigin`, `DeviceStamp`), and
        `ActiveSnoozeStore.load()` refuses one written elsewhere. This is the backstop: the
        platform note that makes the bug possible says OEM behavior "varies", so a tool
        that ignores `allowBackup` may equally ignore `dataExtractionRules`, and nothing
        can enumerate which. The stamp is a **salted SHA-256 of `ANDROID_ID`**, never the
        raw value — equality is the only question asked of it. **It folds in this install's
        `firstInstallTime` as well as `ANDROID_ID`** (Codex, PR #26): the two fail
        independently, so a phone where `ANDROID_ID` reads null still has an identity, and
        the "no identity at all" state that would have restored a transferred record
        unchecked stops being reachable in practice rather than being argued about. It is
        stamped by the
        store on every write rather than by callers at arm, so no construction site can
        write a record the device cannot later vouch for.
      - **A device that cannot stamp restores anyway, and that asymmetry is the design.**
        Refusing there would end every snooze on such a handset at its next process death:
        failing closed, not safe. `RecordOrigin.UNVERIFIABLE` is about the device's
        capability; `UNATTRIBUTED` (this device stamps, the record doesn't) is about the
        record, and refuses. Found by running the tests — the first version refused both
        and broke 8 existing tests, which was the design telling the truth.
      - Covered by `RecordOriginTest` (JVM, 7) and `ActiveSnoozeStoreOriginTest`
        (Robolectric, 6), including the bug itself: arm as one phone, read as another.
      - **Still owed a device:** whether a real OEM transfer honors `<device-transfer>` at
        all. The stamp is what makes that question non-urgent rather than answered.
      - **The shape worth remembering, because three of PR #26's findings were the
        same fact:** hiding a record from `ActiveSnoozeStore.load()` silently removes it
        from *every* mechanism that resolves a record that way — the cap check, the
        release ladder's successors, and `TimeChangedReceiver`'s clock-change handling.
        A record that is refused is therefore a record with no cap, no retry and no
        clock safety unless something is built for it explicitly. Anything future that
        adds a reason to refuse a record inherits this and should say how it is covered.
      - **The refused-release branch is now tested** (Codex, PR #26). If
        `setSnoozed(false)` is refused, the record and cap are kept and a *dedicated*
        `ACTION_DISCARD_RETRY` carries the obligation — the ordinary release ladder
        cannot, because every one of its successors resolves the record through `load()`,
        which is exactly what refuses this record. `discardForeignRecord` takes an
        injectable `ZenController` (defaulted, so no caller had to change) and
        `RefusingZen` drives both sides of the branch. **The other receiver paths now
        take the same seam too** — `releaseDirectly` and `restoreDirectly`, via a shared
        `androidZen(context)` factory, covered by `ReceiverRefusalTest` (7). Converting
        them turned up a real defect rather than only enabling tests: `restoreDirectly`'s
        expired-record and nothing-left-to-release branches each built a *second*
        controller instead of forwarding their own.
        Superseded note kept for the shape of the problem: it was covered by
        inspection
        only. `discardForeignRecord` builds its `AndroidZenController` inline, exactly as
        `releaseDirectly` beside it does, so `RefusingZen` cannot be injected the way
        `TestSnoozeService` injects it. The escalation it delegates to
        (`escalateWithoutService`) *is* covered. Fixing this properly means giving the
        receiver paths in `CapAlarm.kt` an injectable controller the way the service has
        one — worth doing, and larger than this PR.
- [x] **Store graphics under version control, drawn by Android.** Landed as
      `docs/play-store/` — the 512 px app icon and the 1,024 × 500 feature graphic,
      recorded by `PlayStoreGraphicsScreenshotTest`, a Robolectric test with native
      graphics that draws the adaptive icon's own layers through
      `Drawable.draw(Canvas)`. That is Skia, the same rasterizer the launcher uses, so
      the store icon cannot disagree with the launcher icon — it is not an
      interpretation of the same file, it is the same drawing code. The layers come
      from `ic_launcher` itself, so repointing the adaptive icon carries the store
      graphics with it. Both still go up by hand — no API upload path is wired for
      listing graphics.
      **Two earlier attempts went the other way and are worth not repeating.** The
      first transcribed the mark into HTML and screenshotted it with headless Chromium,
      and the copy then needed policing — allowlists for path, group and root
      attributes, for CSS selectors and properties, plus rules for quoting, whitespace,
      comments, multiline and uppercase tags, `!important`, and media queries. Nine
      rounds of Codex review, roughly three real holes each, no sign of converging.
      The second removed the copy and wrote a Pillow renderer that parsed the drawables
      and rasterized them directly; that moved the problem one level down and failed the
      same way — ten more rounds, every finding genuine, each one a piece of 2D
      rasterization it had got wrong (fill rules, caps, joins, closed-contour seams,
      flattening tolerance, gradient projection). Measured against Android on the same
      drawable it still differed in 1.8% of the icon's pixels, by up to 107/255.
      **The lesson generalizes:** reading a file is not knowing what a browser will draw
      from it, and writing a renderer is not knowing whether it matches Android — that
      is not a question a renderer can answer about itself. Use the platform's, which
      runs in a JVM unit test and costs no new dependency.
- [x] **CI notices when the committed store graphics go stale.** The graphics are
      recorded screenshots now, so the screenshot job regenerates them on every PR that
      touches the app and a `Fail on stale Play Store graphics` step fails the build if
      the committed PNGs differ. The font objection that made this awkward is gone with
      the Pillow renderer — type is drawn by Android from the android-all jar, which is
      identical on a runner and locally, where "whatever Liberation Sans the machine
      has" was not.
      Unlike the UI snapshots, drift here is **not** auto-committed: `sync-screenshots`
      delegates to `mikelward/ci-commit-artifact`, which commits one artifact into one
      `dest-path`, and widening that means changing a deliberately narrow fork-safe
      mechanism shared with other repos rather than changing this one. So a stale
      graphic fails and is re-recorded by hand. Worth revisiting if the reusable
      workflow ever takes more than one path. (Simmo auto-commits its own, since it
      still does that inline.)
- [x] **Record the store graphics from the shipping variant, and retire the source-set
      guard — decided against (maintainer, 2026-10-13; see the end of this entry)** (Codex,
      PR #101 — eight findings). The graphics are recorded from
      `playDebug` while Play ships `playRelease`, so a variant-specific icon override
      would leave CI green on artwork nobody installs. `no build type redefines the
      launcher icon` guards that by scanning source sets, and it is a *proxy*: it went
      through nine reshapings (manifest icon, build-type source sets, transitive
      resource names, configuration qualifiers, values parsing, namespace parsing,
      non-`ic_launcher` dependency names, qualifiers beyond `night`, and configuration
      overrides under `main`) and two of those were only closable structurally — parsing
      by using a real XML parser, and configuration by rendering in `+night` and
      comparing plus `no configuration variant redefines the launcher icon`, which
      refuses a qualified alternative outright rather than enumerating what to render.
      The transitive-name one was then closed too, by inverting it: rather than
      following what the icon references, `the icon is built only out of resources named
      after it` asserts that every reference inside a prefix-named icon resource is
      itself prefix-named, so the set the scans cover is closed under reference.
      What remains known-open is two coverage gaps, both recorded rather than patched.
      Density-qualified alternatives: Android does not require
      `drawable-hdpi/ic_launcher_foreground.xml` to hold equivalent artwork, and neither
      rejecting density variants (which breaks the legacy mipmap layout) nor comparing
      them (image similarity across sizes) is a decision a name scan can make. And the
      round-icon comparison renders the two icons and compares pixels, which is the color
      icon only — a round icon aliased to an adaptive icon differing *just* in its
      `monochrome` layer would compare equal, so a themed launcher could show something
      the store does not.
      **The guard has stopped converging** — nine reshapings, each fix drawing the next —
      so further findings against it belong here rather than in another scan.
      The real fix is to record from the variant that ships, which makes the whole class
      moot. It needs release unit tests enabled and `androidx.compose.ui.test.manifest`
      moved to `testImplementation` first — `app/build.gradle.kts` carries a comment
      warning that doing it wrong breaks every screenshot test on a variant with no
      activity to launch. That is a test-configuration change for the whole suite, so it
      wants doing deliberately rather than inside a store-graphics PR.
      **Tried 2026-10-11, and the obvious version does not work.** With the flavor gone the
      variants are plain `debug` / `release`, and setting `testBuildType = "release"` with
      `ui-test-manifest` moved to `testImplementation` builds, but 196 of 1160 tests fail with
      `Unable to resolve activity for Intent … ComponentActivity`. A test-scoped library's
      manifest never reaches the merged manifest Robolectric reads, so the activity
      `createAndroidComposeRule` launches is gone. A fix needs another way to declare that
      activity to the release variant's tests without shipping it (a Robolectric shadow
      registration in a shared rule, say), and it would also put `testReleaseUnitTest` behind
      the release version guard, which refuses a shallow clone.
      **Left as it is (maintainer, 2026-10-13).** Recording only the store graphics from
      `release` would sidestep that blocker, because they draw the icon from resources onto a
      bitmap and launch no activity, but it adds a release compile to every PR's CI (about two
      runner-minutes and roughly a minute of wall clock), and a build-time comparison of the two
      variants' merged icon files would add a release resource merge the same way. The
      maintainer does not want CI longer or heavier for this. So the four guards stay as they
      are, frozen, with the two gaps above recorded: don't propose a release-variant CI step
      for it again, and keep recording new findings against the guards here rather than
      reshaping them.
- [ ] **Screenshots are recorded against the PR head, not the merge ref** (Codex,
      PR #101). The `screenshot-tests` job deliberately checks out the head branch on a
      same-repo PR, so that what it renders matches what `sync-screenshots` would commit
      to. The cost is that a change landing on `main` after the branch was cut is not
      reflected: the PR's recordings — UI snapshots and store graphics alike — can pass
      while the merged result would differ, and `main`'s own run is then the first thing
      to fail. Pre-existing and not specific to the store graphics; closing it means
      rendering against `refs/pull/N/merge` and reconciling that with where the refresh
      commit lands, which is a change to the fork-safe CI design rather than to any one
      test. Simmo has the same shape.
- [x] **The Play icon is cropped to the 72dp a launcher shows.** An adaptive icon's
      layers are a 108dp canvas of which only the central 72dp is visible, so rendering
      the whole canvas made the store mark read a third smaller than the installed one.
      It now crops the way a launcher does, and the mark matches on-device size.
      typelauncher's renderer does the same. Play still applies its own rounded corners,
      so the file stays a full opaque square with no mask baked in. Simmo matches.
- [ ] Approve the store listing copy, then adopt the fastlane metadata layout for it
      (this doc's "Store listing" section). The feature graphic currently carries
      `README.md`'s line as a stand-in and follows the approved short description once
      there is one.
- [ ] **The listing half of the discovery work, which is not gated on
      monetization** (Codex, 2026-09-03): spend the 30-character title on the
      terms people actually search (*do not disturb*, *silence phone*, *focus*,
      *DND until I leave*), and add a screenshot of the Quick Settings tile —
      "one tap from the shade, phone locked" photographs well. **Not *auto DND***
      (Codex, 2026-09-03): auto-arm is deferred and hardware-gated
      (`SPEC.md` §14), and today the product needs an explicit tile tap — putting
      that term in the title would advertise behavior the release cannot perform.
      It becomes available if auto-arm ships. Both are preparation and
      neither needs the app to be installable by a stranger. It lived only inside
      the deferred "Ship a price" item, which had the effect of postponing it
      behind prerequisites it does not share.
- [ ] Ship to the internal track — the point at which the declaration outcome becomes
      known. The public rollout and discovery work that follows it lives in its
      own section below, since it gates nothing here.

- [x] **Welcome flow before the permissions screen** (maintainer, 2026-09-05;
      **reshaped by the 2026-09-15 overhaul**). A fresh install used to land on
      `PermissionsScreen` with nothing that said what the app is or how it is used.
      Four fixed cards (a fifth, the crash/analytics consent, only where crash
      reporting is configured) — what it is, with the tile to add it; the one Do Not
      Disturb rule, its filters and the ringer choice; ending a snooze by hand, on a
      render of the ongoing notification; ending it by itself, on a render of the
      end-time chooser — each offering the grant it introduced, then the existing
      permissions screen only when a permission is still missing. The overhaul
      replaced the earlier five-card order (what it is; how a snooze ends; the tile;
      the rule; consent): the tile leads now, and the single "how it ends" card is
      split into by-hand and by-itself. The shape is recorded in `SPEC.md` §4.2; the
      order, the wording and the open questions are in `TUTORIAL.md`. The
      composables and string resources are built and ship here; what is still
      outstanding is the copy — proposed, not approved — which stays behind its
      `tools:ignore`/`TODO: translate` markers pending an on-device pass before it
      is translated. Simmo gets the same shape in its own repository after this one
      settles.
      - **It builds as one PR, with both title-row icons in it** (maintainer,
        2026-09-05). The settings gear and the (?) that replays the flow land
        together, so the title row arrives complete rather than growing an icon per
        PR — and so one CI run covers both. The gear was briefly its own PR (#202,
        closed unmerged) before that was settled; its commit is what this one starts
        from.
      - Built. The 2026-09-05 approval covered the *old* copy; the 2026-09-15
        overhaul rewrote it, so the redesigned copy is proposed again and still
        owes an on-device pass before it is approved and translated. Also owed:
        the largest-font check the *Shape* rule in `TUTORIAL.md` calls for — the
        body scrolls with the buttons pinned, and whether a dense card should
        split instead is the open question there.

## Release secrets and docs — needs a maintainer pass

- **Reconcile `docs/play-store-internal-track.md` with how the release secrets
  are actually scoped and what CI now does** (Codex, PR #122; deferred there
  deliberately). Two things are out of step and only the maintainer can settle
  either:
  - The doc says the keystore secret is **"Environment scope only — never as
    repository secrets"**. The maintainer reports the secrets are currently
    **repository-scoped**, with a move to environment scope planned but not
    done. So the doc describes the intended end state as though it were
    current. That mismatch already caused one wrong review conclusion, and it
    will mislead the next reader the same way.
  - The doc still promises a fresh repo without the keystore gets a green run
    with the release steps skipped. That is now true only for **forks**: a
    non-fork push to `main` that cannot produce a signed AAB fails in
    `Require a release keystore`, which was a deliberate decision — a release
    that silently never happened used to be indistinguishable from one that
    worked.

  Not fixed in PR #122 on purpose: rewriting the setup contract requires
  knowing which repository is in which state, and inferring that from the same
  document that is wrong about it is how a confident wrong statement gets
  committed. CI behavior itself does not depend on the answer — the skip gates
  on fork status rather than on the secret, so it holds under either scope.

## Phase 7 (M7) — The `direct` flavor — CANCELLED (2026-09-12)

`direct` was retired once `play` was approved on the internal track (`SPEC.md` §3.4): the
sideload build existed to survive a Play refusal, and there was none, so a second build that
detects departure by a different mechanism is cost with no risk left to cover. Everything this
phase would have built — `ForegroundPresenceMonitor` + its `location` foreground service, the
§6.7 duty cycle for it, the `LocationManager` fallback for Play-Services-less devices, the
networkless-manifest / no-Play-Services-dependency guards, and its on-handset departure
verification and battery measurement — is dropped with the flavor. Kept as a heading rather
than deleted so the plan's history reads straight; `SPEC.md` §3.4 records the retirement.

- [x] **Remove the flavor concept entirely** — `play` folded into the default variant, so
      Gradle tasks read plain `installDebug` / `assembleRelease` / `testDebugUnitTest`.
      `src/play` and `src/testPlay` moved into `src/main` / `src/test` across `:app` and
      `:presence`, both `play` manifests merged into the base ones (the `ACCESS_FINE_LOCATION`
      duplicate dropped with them), `playImplementation` folded into `implementation`, the
      release-manifest guard and licenses export lost their flavor axis, and CI's task names,
      AAB path and licenses path followed. The `deploy` path runs only on `main`, so its first
      run after this merge is the first proof of the new AAB path.

## Phase 8 (M8) — Samsung One UI

Not descoped, just not allowed to gate the Pixel release. Keep the OEM-specific seam small
from the start so this is additive rather than surgery.

- [ ] Sleeping Apps / Background usage limits: a Samsung-detected onboarding step pointing
      at `ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS`. Do **not** declare
      `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, and don't deep-link into
      `com.samsung.android.lool` internals.
- [ ] Verify the zen rule is created, actually silences a One UI 8 device, and is
      discoverable and disableable in Samsung's Settings.
- [ ] Verify `Tile.setSubtitle` renders; ship the label fallback that folds the countdown
      into the label if it doesn't.
- [ ] Re-measure geofence delivery under Sleeping Apps (hardware item 2 on Samsung).

## Public rollout and discovery — after the internal track

**Deliberately outside the numbered phases** (Codex, 2026-09-03). These items
follow the internal-track release in Phase 6 and do not gate it. This section used
to carry two rollout routes — a public Play release and a sideload `direct` route
for the case where Play refused the background-location declaration — but the
declaration was accepted on the internal track and `direct` was retired
(`SPEC.md` §3.4), so there is one route now: the public Play release.

- [ ] **Ship a public Play release** — intended, and every app in the fleet is
      meant to be on the Play Store (maintainer, 2026-09-03). **Blocked on the
      demonstration video and Play's review approval** — the filming plan
      (steps 2-7 outstanding) and the background-location declaration `SPEC.md`
      describes. The 14-day / 12-tester closed test that `SPEC.md` §3.5 and
      `docs/play-store-declarations.md` describe **does not apply to this
      account** (maintainer, 2026-09-03): it binds personal developer accounts
      created after 13 Nov 2023, and this one has already shipped other apps to
      production without hitting it. Recorded because it was raised as a blocker
      here and is not one. Nothing new to decide here; this item
      exists only because it is the predecessor the outreach item below needs —
      the internal track is a tester channel and gives a stranger no install
      path.
- [x] ~~**A public `direct` route, if the declaration is refused**~~ — **dropped
      2026-09-12.** This existed only for the case where Play refused the
      background-location declaration: `SPEC.md` §3 named `direct` via sideload or
      F-Droid as the complete fallback. The declaration was accepted and `direct`
      was retired (`SPEC.md` §3.4), so there is no sideload build to make
      discoverable and no refusal case to route around. The public Play release
      above is the one route.
- [ ] **The outreach half, which needs a public install path first** (Codex,
      2026-09-03): answer "how do I make my phone shut up in meetings" in the
      digital-wellbeing and Android-automation forums where it is asked —
      `MONETIZATION.md`'s Marketing section argues this is better distribution
      than any listing edit. It goes **after a public install path** — an open or
      production Play track — and not after the internal one: the internal track
      is a tester channel, so posting earlier either advertises an app a reader
      cannot install, or lets the item be checked off having reached nobody.

## Hardware verification

`SPEC.md` is written from documentation and mechanism, not measurement. These are the items
that can only be settled on a real device, ordered by risk.

### Blocking — these can change the project

1. [ ] **The background-location declaration** (`SPEC.md` §3.5). The largest open risk and
       the only one that cannot be resolved by writing code. Submit during Phase 3.
       Everything else here is a tuning question; this one is binary.
2. [ ] **Geofence exit latency and hit rate, measured** (`SPEC.md` §6.10). Log every
       geofence callback against a ground-truth departure time over at least a week of
       ordinary use, Wi-Fi on and off, including a stationary-overnight case. Pixel first;
       repeat on Samsung at Phase 8. If the three-source layering closes the gap, the
       fallback end conditions stay off the roadmap.
- [ ] **2a. Characterize the motion trigger on `play` — do not plan on it.**
       Android 9 states that an app in the background receives no events from
       one-shot sensors and names a foreground service as the remedy;
       `TYPE_SIGNIFICANT_MOTION` is one-shot, no service in the `play` build
       calls `startForeground`, and `minSdk` 35 puts every supported device
       inside that restriction. **This is §6.7's escalation, not §6.10's
       ladder** — motion is a duty-cycle input, and the three §6.10 sources
       (geofence exit, Wi-Fi loss, the backstop) are intact either way.
       Phase 3 records a live window of roughly the minute after each wake,
       from `requestTriggerSensor` being in-process; that window is
       **unverified**, and the reason is the timing rather than the importance
       (Codex, PR #212). A geofence broadcast *does* put the process in the
       foreground while `onReceive` runs — `ProcessExitReasonsTest` records
       exactly that — but the trigger fires later, when the user moves, by
       which point only the started service is left and that is background.
       **A handset cannot license relying on it either** — a device that
       delivered the event would be showing undocumented leniency, not a
       guarantee — so this item is characterization, not a decision input:
       find out what actually happens, and record it, while the plan proceeds
       as though the trigger does not fire. The number that *does* decide
       something is the backstop's own latency, since that is what escalation
       falls back to; take it here alongside item 2's geofence measurements.
       `direct` is unaffected where the sensor exists: Phase 7's foreground
       service keeps the process resident, which is the remedy the platform
       names.
- [x] ~~**2b. The same, for `direct`'s `ForegroundPresenceMonitor`**~~ — **dropped
       2026-09-12.** It was conditional on Phase 7, which is cancelled: `direct` is
       retired and `ForegroundPresenceMonitor` was never built (`SPEC.md` §3.4). Item 2's
       `play` geofence measurement is the only presence verification now.

3. [ ] `setAutomaticZenRuleState` genuinely silences the device. A formality on Pixel — do
       it at Phase 1 anyway, since every other line of the app assumes it.
4. [ ] **`startService` from the cap alarm and the boot receiver actually starts it.** Both
       run while the app should be on the temporary allowlist that background-start
       restrictions exempt — the alarm because `setAndAllowWhileIdle` grants a window, the
       boot receiver because `BOOT_COMPLETED` does — but "should be" is documentation, and
       the cap alarm failing to reach the service is a snooze that never ends. The refusal
       is logged rather than swallowed today; if a device refuses it, the release path has
       to move into the receiver itself (`goAsync`) or onto a foreground service. Reboot
       during a snooze and let a short cap expire in Doze on both Pixel and One UI.

5. [ ] **App Standby Buckets, and whether the cap survives `restricted`** (`SPEC.md` §8.4).
       Stock Android, no OEM needed: an app in the `restricted` bucket has
       `setAndAllowWhileIdle` and jobs throttled to roughly once a day, which would delay the
       duration cap — principle 1's backstop — by up to that. Expected to be low-risk in
       practice, because arming is a tile tap and app interaction promotes toward the active
       bucket, so the exposure is long snoozes on a phone where Snoozemo is otherwise unused.
       Force the state rather than waiting for it: `adb shell am set-standby-bucket
       app.snoozemo restricted`, arm a short cap, and see when it fires. Do the same for
       force-stop, where the expected answer is that there is *no* in-app recovery and the
       user's route back is the system DND toggle.

6. [ ] **What the shade's DND toggle does to an app-owned rule.** Blocks the Phase 5 item
       above: with a Snoozemo snooze running, turn Do Not Disturb off from Quick Settings and
       read our `AutomaticZenRule` back. Does it deactivate, stay active-but-overridden, or
       something else? The answer decides whether there is a bug to fix or only a comment to
       write. Repeat on One UI at Phase 8 — this is the sort of thing Samsung changes.

6a. [x] **What the rule is doing either side of the ringer write** — **answered, 2026-09-11**,
        and the ten-arm protocol below was not needed: a maintainer capture on a Pixel 10 Pro
        (API 37) carried two arms, both reading `before=ACTIVE after=INACTIVE setterCalls=1
        outcome=VIBRATE` — a clean sample, the shape this checklist called the strongest single
        arm — each followed by `DEACTIVATED → EndSnooze(DND_TURNED_OFF)` about 180 ms after the
        tap. The control that settled it was cheaper than the vibrate run and assigned by hand
        the same way: with the ceiling set to `Ring`, which imposes nothing and never writes the
        ringer, the snooze held. So the write is the cause and a slow rule is cleared.

        **The mechanism is the documented one**, and the maintainer's second observation named
        it: `AudioManager.setRingerMode` is the *external* ringer path, and Notification Policy
        Access does not exempt this app from the DND coupling — it permits it. The volume panel's
        own bell / vibrate control, which is the system's internal path, leaves an active Do Not
        Disturb alone (checked on the same device: DND on, panel → `Vibrate`, DND still on).
        No app can reach that path, so ordering is the fix and it shipped: the ceiling is now
        applied before the rule goes on (`SPEC.md` §5.9). The instrumentation was retired with
        it — `modeWrites`, the four-sample `setterCalls` bound and the `rule around the ceiling
        write` line — since after the reorder its `before` read is always `INACTIVE` and the line
        would report a window that no longer means anything.

        **Left open by the fix, and both are §5.6 rather than this bug**: arming while another
        Do Not Disturb source is already running still turns *theirs* off, and `RE_QUIET` — a
        release the platform refuses, where the snooze runs on and the ceiling goes back down
        with our rule necessarily active — writes the ringer under zen with no order to reverse.
        The `Silent`-ceiling item above is the device check that covers both.

### Tuning — these change details, not direction

7. [ ] Real battery draw over a 4-hour stationary snooze versus the `SPEC.md` §9 estimates,
       per flavor.
8. [ ] Whether the §4.4 sheet is right at all: is now + 1 h a sane default, are 30-minute
       steps the right granularity, and does anyone reach for the time row often enough to
       justify the calendar in v1.1?
9. [ ] Does the trampoline activity produce any visible flash (`SPEC.md` §6.9)?
9a. [ ] **The ringer ceiling, on a device** (`SPEC.md` §5.9). Everything about it is covered
        by unit tests over a Robolectric `AudioManager`, which cannot answer the questions
        that matter: does an allowlisted **call** actually buzz rather than ring under
        `Vibrate`; does an allowlisted **message** buzz (the platform makes that
        conditional on the user's own notification-vibrate setting, so expect it not to on
        some devices); does the volume panel's own icon agree with what the app set; and is
        the pre-snooze mode — including its *volume* — really what comes back at the end,
        given `RINGER_MODE_NORMAL` restores "audible if it was audible before". Also worth
        one pass on a fixed-volume device if one is to hand, where `setRingerMode` is
        documented to do nothing and the app is expected to report that rather than claim a
        ceiling it did not get.
10. [ ] **Check the raised ongoing notification on a device** (`SPEC.md` §4.3). It moved from
        `IMPORTANCE_LOW` to `IMPORTANCE_DEFAULT` (maintainer, 2026-08-12) — low grouped it,
        which made it less discoverable and put an extra tap in front of `End now` and
        `+30 min`. Confirm the intended effect: both actions reachable without expanding a
        group, the countdown legible at a glance, and no genuine intrusion over several hours
        (the premise is that the user isn't looking at the phone during a snooze, and it is
        in Do Not Disturb anyway). Also check the status-bar icon reads at that size while
        snoozing. **Test on a fresh install or after clearing app data** — channel importance
        is fixed at creation, so a device that ran an earlier build keeps the old level.
11. [ ] **Does the `SettingsScreen` Filters row's `Settings.ACTION_AUTOMATIC_ZEN_RULE_SETTINGS`
        deep link actually resolve on a real device** (`TODO.md`'s own Phase 5 entry, PR #88)?
        Confirmed against AOSP Settings' manifest and source rather than guessed, and minSdk was
        raised to 35 so every supported device carries the Modes UI feature flag that action's
        intent-filter is gated behind — but AOSP source is a floor, not a guarantee against an
        OEM fork shipping without it. Not a crash either way if one does
        (`openSettings()`'s `runCatching` around `startActivity`), but confirm the row lands on
        the right screen on a real Pixel first, then Samsung at Phase 8.
12. [ ] **`setBypassDnd(true)` actually keeps `snooze_active` / `snooze_urgent` audible and
        visible through Snoozemo's own zen rule, and `snooze_ended` genuinely does not**
        (`SPEC.md` §5.7). Arm a snooze, confirm the ongoing card and a triggered stuck-rule
        card still alert as expected rather than being filtered like an ordinary notification —
        and confirm a routine `showEnded()`/failure card on `snooze_ended` is filtered normally
        when an *unrelated* DND source (e.g. Bedtime) is active, per the maintainer's decision
        to leave that one subject to other DND rules. Also confirm the per-channel "Override Do
        Not Disturb" toggle in Settings reflects each flag and that switching it off there is
        honored (the user's explicit override, per §5.7). **Test on a fresh install or after
        clearing app data** — like importance, this is set at channel creation.
13. [ ] **What Firebase's own `ContentProvider` costs a cold tile tap** (`SPEC.md` §4.1,
        §12). Firebase initializes during process creation, ahead of `Application.onCreate`
        and therefore ahead of the trampoline — so it is not *inside* the arm path, but it
        is time added before any of Snoozemo's code runs, and "one tap, under a second,
        from a cold process" is the claim it could erode. Measure a cold tile tap to zen
        rule `STATE_TRUE` on a `play` build with a Firebase config against one without, on
        the same device. Nothing in this sandbox can: there is no emulator, and an emulator
        would not answer a cold-start-timing question anyway.
14. [ ] **A crash actually reaches the console, and the opt-out actually stops it**
        (`docs/crashlytics.md`, *Verifying it*). Needs a device and a build made from a
        checkout carrying `google-services.json` — the switch is absent without one, which
        is itself the first thing to check. Crashlytics uploads on the launch *after* the
        crash, so each pass needs a relaunch.
15. [ ] **The tile repaints while the shade is open** (`SPEC.md` §4.2, Phase 2). With the
        shade down and the tile visible, tap `End now` on the ongoing notification below it,
        and let a cap fire with the shade open: the tile should flip to `Snooze here` without
        the shade being closed and reopened. Then confirm the passive bind is still intact —
        reopen the shade twice a few minutes apart and check the countdown subtitle has moved,
        which is what an active tile would have cost. Nothing in this sandbox can check either:
        `TileService` and `qsTile` aren't practically testable, so only the register/notify
        seam behind them is covered by unit tests.
16. [ ] **The Wi-Fi callback returns a real SSID, not a redacted placeholder** (`SPEC.md`
        §6.4, Phase 3). Associate with a network, arm, and confirm the captured anchor names
        the network rather than the redaction placeholders. The flag and the permissions are
        in place and `AnchorCapture.sanitizeSsid` rejects the placeholders by name, so what
        is unverified is only whether the platform hands the real value back on a real
        device. What a redaction costs is **the Wi-Fi capability, tracked**, not a silent
        failure: the rejected value becomes `ssid = null`, `supportedModes` then omits
        `WIFI_ONLY`, and the snooze runs on the coordinate anchor or honestly degrades to
        duration-only and says so. Worth measuring because losing the D4 suppressor changes
        how the product behaves indoors, not because anything fails quietly.

17. [ ] **A CI-built, R8-shrunk APK of each flavor actually runs** (`SPEC.md` §3.7, Phase 6).
        The shrink is verified from R8's own reports — no missing rules, every app-owned
        resource reachable, every manifest component and `BackstopWorker` present in the dex —
        but a shrinking bug is by definition one the reports did not predict, and no build
        this repo has ever installed on a phone was minified, and obfuscation makes that gap
        matter more than shrinking alone did. **It has to be a release build**: nothing in CI
        publishes an APK (Codex, PR #121 — `deploy` publishes the bundle only, as the
        `app-release-aab` artifact and as a GitHub prerelease asset), and a debug APK would not do even if one were published, since AGP disables
        optimization and obfuscation for debuggable builds.
        **Build it signed, or it will not install** (Codex, PR #121): the release
        `signingConfig` attaches only when all four `RELEASE_KEYSTORE_*` / `RELEASE_KEY_*`
        variables are set, so a bare `./gradlew assembleRelease` writes
        `app-*-release-unsigned.apk` and `adb install` refuses it. Point the same env vars at the local debug keystore, which needs no secrets:

        ```sh
        RELEASE_KEYSTORE_FILE=$HOME/.android/debug.keystore \
        RELEASE_KEYSTORE_PASSWORD=android RELEASE_KEY_ALIAS=androiddebugkey \
        RELEASE_KEY_PASSWORD=android \
        ./gradlew assembleRelease
        ```

        Verified to produce installable APKs signed by `CN=Android Debug`. The release
        applicationId carries no `.debug` suffix, so it collides with an installed Play build —
        uninstall that first rather than fighting a signature mismatch. Release builds minify
        on any machine now, so those vars alone reproduce exactly what CI builds — `CI=true` is
        no longer needed and `isCiBuild` no longer exists (PR #122). Then walk both flavors: arm
        from the tile, end a snooze, **reboot mid-snooze** (that is the enum
        round-trip through `valueOf` that a renamed constant would break, and the failure would
        be a snooze that never ends), and open the Licenses screen (its JSON parse is the app's
        one reflective read). Once is enough; after that every pull request exercises the
        pipeline.
18. [ ] **A locked tap actually arms without unlocking** (`SPEC.md` §4.2, Phase 2). The
        trampoline is now `showWhenLocked` (PR #290), but whether the OEM lets a
        QS-tile-launched `showWhenLocked` activity bypass a *secured* keyguard is
        device- and version-dependent. Confirmed *broken before the flag* on a Pixel 10 Pro
        (API 37): the tile lit up, the fingerprint prompt appeared, and backing out armed
        nothing. Re-check with the flag — lock the phone, pull the shade, tap the tile; it
        must silence with no fingerprint. The unit test guards only the manifest
        declaration, not the platform behavior.
19. [ ] **The Snoozemo mode shows the `Zzz` mark, not the default star** (`SPEC.md` §5.3), in
        Settings → Modes and in the Modes tile. Check both paths: a fresh install, and a phone
        upgraded from a build whose rule had no icon — that one is given the mark the next time
        the app prepares the rule *with no snooze running*, so open the app idle and look again.
        Also check it reads at Modes-list size in light and dark, and — on Android 16, where the
        status bar shows the active mode's icon — whether a snooze now puts the mark there twice,
        once for the mode and once for the ongoing notification. Robolectric cannot answer any of
        it: it stores the icon id but renders no Modes UI, and does not model the condition drop
        that makes the upgrade path wait.
20. [ ] **The "ending soon" warning buzzes through Snoozemo's own Do Not Disturb** (`SPEC.md`
        §4.3, §5.7). On a fresh install (bypass is set at channel creation): arm a 30-minute
        timer and feel the buzz about 5 minutes out, with the default `Vibrate` ceiling; repeat
        with the `Silent` ceiling and confirm it posts without buzzing; walk out on a location
        snooze and note whether the `Looks like you're leaving` buzz lands before the snooze
        ends (the confirmation gap is 30 s, so it may not on a fast walk). Also note what it
        does under an unrelated Do Not Disturb such as Bedtime — §5.7 accepts a buzz there,
        but confirm it is only a buzz. Tap `Still here` and check the retake follows.
21. [ ] **A rejected geofence exit no longer spends the fence** (`SPEC.md` §6.10). With an
        anchor that has no SSID, provoke a false alarm (stand near the fence edge until an exit
        fires and the check settles `still here`), then walk well clear. The debug log should
        show the re-registration line, a fresh exit, and the snooze ending within a few minutes.
        Also note whether the re-registration fires again at once while still inside, which
        would mean Play Services' belief lags our fixes and the three-per-snooze budget is
        spent in one sitting.

### Pinch to resize text

Added 2026-09-06 with the feature (`SPEC.md` §4.8). Robolectric can drive synthetic pointer
events and does (`PinchFontSizeTest`, now in `mikelward/androidzoom`), but it cannot answer what the gesture *feels* like,
which is the whole of what was tuned here.

- [ ] Does the 24dp slop hold both ends of its job on a real hand: no accidental resize
      from a two-finger scroll or a phone picked up by its screen, and still obvious enough
      that someone who tries a pinch gets one on the first attempt?
- [ ] Is the gain right — does a comfortable one-hand spread cover the range without
      overshooting past what the user meant?
- [ ] Does the text keep up with the fingers on a mid-range device, or does resizing the
      whole tree every frame drop them? The sheet and the welcome flow are the two worth
      watching, since both are drawn over something else.
- [ ] Does the gesture reach the end-condition sheet, which lives in its own activity and
      its own window?
- [ ] Does it reach every other window too (maintainer, 2026-09-07): the background-location
      rationale dialog, the licenses dialog, and the ringer dropdown? The menu is the one to
      watch — three items is a small target for two fingers — and on both dialogs check that
      a tap on the scrim still dismisses, since the pinch host sits above it.

### The calendar action

Added 2026-08-31 with the feature (`SPEC.md` §4.3). Neither can be answered in this
sandbox: Robolectric has no calendar provider, and Quick Settings' truncation is a device
question.

- [ ] **A real provider answers the `Instances` query.** Grant `READ_CALENDAR`, arm with a
      meeting ending inside the cap, and confirm the third action appears with that end
      time — then that it is *absent* for an all-day entry, a declined invitation, a "free"
      block, and a meeting ending past the cap.
- [ ] **`Until 17:00` fits beside `End now` and `+30 min`.** Three actions is the most this
      card has ever carried, and a notification truncates action labels before it wraps
      them. Check both a 12-hour and a 24-hour device setting, since `5:00 PM` is the longer
      of the two.
- [ ] **The card gains the action rather than flickering.** The read runs after the post, so
      the card goes up with two actions and is reposted with three — confirm that reads as a
      fill-in and not as a card that redrew itself.

### Samsung, at Phase 8

10. [ ] Does `setAutomaticZenRuleState` silence a One UI 8 device, and is the rule visible
       and disableable in Samsung's own Settings?
9. [ ] Does `Tile.setSubtitle` render on One UI?
10. [ ] Does Sleeping Apps interfere with geofence delivery, or with a `location`-typed
        foreground service in the `direct` flavor?

## Dependency updates

- [x] **Adopt `mikelward/gradle-update`** — the weekly Gradle catalog updater.
      Wired via the caller workflow in `.github/workflows/gradle-update.yml`.
- [ ] **A test-only batch still lands bare, so it can ship a needless release.**
      *(Codex, PR #200.)* The commit-message rule now says a bump the app ships is
      bare and a test- or build-only bump keeps its prefix — a distinction a human
      writing one commit can make. The weekly batch cannot: it is a single commit
      across the whole catalog, and the shared workflow writes its subject before
      anything asks which entries moved, so a week that touched only JUnit or
      Robolectric still reaches the release-note filter as release-worthy.
      Closing it means teaching `mikelward/gradle-update` to classify a batch —
      which needs it to know each coordinate's Gradle configuration, not just its
      catalog entry — and then set `commit-prefix` itself. That is a change to the
      shared engine used by four Android repos, so it belongs there, with its own
      pilot, rather than in a consumer's guide. Until then a test-only week costs
      one unnecessary internal-track build.

## Deferred

- [ ] **A retake lost to process death goes unannounced** (Codex, PR #318). `Until I
  leave` over a running snooze retakes the place in an up-to-ten-second capture; if
  the process dies inside it, the restore resumes the old place and its watch with
  no warning, though the tap reported success. Rare — it needs a death in that
  window, with the foreground service held — and it errs toward ending (D7). Closing
  it means persisting a "retake pending" marker on the record and, on restore,
  retrying the capture or posting the "couldn't find where you are" card.

- [ ] **Decide the countdown format** (maintainer, 2026-09-13). Still open, and
  independent of how much detail the tile shows. What ships now is a labeled,
  minute-granularity form with the hours always present (`0h 50m left`, never a
  bare `50m left`) — an `h:mm:ss` per-second ticking experiment was reverted for
  simplicity. The undecided question is the form itself: a colon clock (`00:50` /
  `0:50`) versus the labeled `0h 50m` versus something else. Bound up with it: the
  `m`-for-minutes vs `m`-for-meters clash (the countdown and the `200 m` departure
  distance both use `m`), which a non-`m` countdown form would also settle.
  User-facing copy, so it needs maintainer sign-off before it is translated.

- [ ] **Should the distance readout spell its unit out?** (maintainer,
  2026-09-13). The other side of the `m`-disambiguation above: instead of
  changing the countdown's minute unit, spell the distance out (`200 meters` /
  `200 feet`) so a bare `m` only ever means minutes. Weigh it against the tile's
  hard width limit (`200 m` is there precisely because Quick Settings truncates),
  and against the feet/meters locale split (`distanceUnitFor`). User-facing copy;
  US spelling (`meters`, not `metres`), maintainer sign-off before translating.

- [x] **Should the docs lane include images?** (maintainer, 2026-09-13; decided
  2026-09-13, #280). Yes, via a folder allowlist rather than a repo-wide image
  rule. Developer docs live in `dev-docs/` (`dev-docs/STATES.md` + its SVGs),
  and `.github/lanes.conf` routes `dev-docs/**` to the docs lane whole, so a
  dev-doc-plus-diagram change no longer drags the full code lane. Chosen over a
  repo-wide `**/*.svg`/`**/*.png` rule precisely so nothing CI validates can slip
  past: images outside `dev-docs/` (drawables, packaged assets, Roborazzi
  snapshots, the drift-checked `docs/play-store/*.png`) stay code by default,
  with no carve-out to forget.

- [x] **Show the Wi-Fi-grace countdown** (maintainer, 2026-09-13) — built: the presence
  update carries the deadline, the controller holds it under `WIFI_GRACE`, the card asks it
  and the main screen follows `GraceDeadlines`; `ActiveSnooze.countdown` picks it or a sooner
  cap. Original note: The decided
  design (`dev-docs/STATES.md`) is for a `WIFI_GRACE` card to name "Wi-Fi lost" and count
  down to the 5-minute grace deadline, not the passive failsafe. It isn't built:
  the ongoing card is assembled from the snooze record alone, which carries no
  grace deadline, so `graceDeadlineMs` has to be threaded from presence state into
  the main screen and notification and selected ahead of the cap. Until then the
  card reads `Wi-Fi lost — ending soon` with no countdown.

- [x] **Tile stays narrower than the other surfaces** (decided, maintainer,
  2026-09-13). The main screen and notification show a time whenever the cap is
  the most-specific end — including while settling, and for a chosen deadline
  left behind an armed exit. The tile shows a countdown for a plain timer only,
  so it shows no time in those two cases where the other surfaces do. Kept
  narrower on purpose: the shade's width, and a bare tile countdown can read as a
  chosen deadline. The inconsistency is the accepted cost; documented in SPEC
  §4.2.

- [ ] **Decide whether a paid tier exists at all, and what is in it** — this half
  does **not** wait for discovery, and asking it late is what creates the problem
  it exists to avoid. Per-feature: before any `SPEC.md` §14 candidate ships free,
  decide once whether that candidate is paid. The verification prerequisite below
  bears on it (it decides whether there is a product worth pricing);
  discovery does not — it is the recommendation, not a third gate, and it blocks
  charging from being *measurable* rather than from being right (Codex,
  2026-09-03). Detail in
  [MONETIZATION.md](MONETIZATION.md); the split is spelled out under the next
  item.

- [ ] **Ship a price once the prerequisite clears.** Written up in
  [MONETIZATION.md](MONETIZATION.md) — what a paid tier would sell, what it must
  not, and the fail-open entitlement policy that
  page proposes but does not adopt. Grandfathering is deliberately *not* a policy
  there: at this user count it is decided case by case on the evidence
  (maintainer, 2026-09-03). There is no release deadline on that — see the note
  below.
  Deliberately not scheduled into a phase, because **one prerequisite** stands
  ahead of it — plus a discovery recommendation that is not one (see the split
  below; an earlier version of this line said "three things gate it", which read
  the recommendation back as a requirement). The prerequisite is not a pricing
  question: **on-device verification that departure detection works** — Phase 3
  and hardware item 2 exercise the `play` geofence path, and until a real
  departure has been detected on a handset, charging for the detector is selling
  a claim nobody has checked. That check exists, so this is a pointer to it, not
  a note to add it later. The Play background-location declaration was a second
  prerequisite until it cleared — it was accepted on the internal track
  (`SPEC.md` §3.5), which is also what retired the `direct` fallback (§3.4), so
  there is one build to price and no refusal path left to gate this. Then
  **discovery** — which that page calls the binding constraint, and
  **recommends** the ordering *ship it, prove it on hardware, get it found, then
  price it* rather than settling it (Codex, 2026-09-03; an earlier version of
  this line called that ordering "not negotiable", which read an exploratory
  recommendation back as an adopted prerequisite). Only the verification is a
  prerequisite: an unverified detector has nothing to sell. Discovery blocks
  *charging* as a judgment call — building the billing plumbing before anyone
  has found the app is not wrong, just unmeasurable — so it does not gate this
  item unless the maintainer records that it does. So the cheap work is the
  marketing items in that page's Marketing section — the 30-character listing
  title spent on terms people actually search, a screenshot of the Quick
  Settings tile, and answering "how do I make my phone shut up in meetings" in
  the forums where it is asked, which that section argues is better distribution
  than any listing edit. Not anything here.

  **Two separable pieces, and they are two checklist items** (Codex, 2026-09-03):
  the heading above used to cover both as "revisit monetization once the gates
  clear", which told anyone scanning this list to postpone the per-feature
  paid/free question until after discovery — exactly long enough for a candidate
  to ship free and create the grandfathering problem the discipline below exists
  to prevent.

  1. **Decide whether the tier exists and what is in it** — the item above. Not
     gated by discovery, which blocks charging rather than deciding. The
     verification prerequisite still bears on it, since it decides whether there
     is a product worth pricing.
  2. **Ship a price** — this item. Waits for the verification prerequisite.
     **And it does not ship without the privacy work** (Codex,
     2026-09-03), which this checklist described nowhere even though
     `MONETIZATION.md` requires it: `docs/PRIVACY.md` is updated for **any**
     purchase flow, since the policy currently describes only
     the crash and analytics channels and would otherwise still say so with
     Billing live. The Play **Data Safety** form is the narrower half and changes
     only if the purchase flow actually sends something off the device — a
     local-only entitlement flag is on-device processing under `SPEC.md` §12 and
     is not a disclosure — so
     scope the declaration to what is really transmitted rather than declaring by
     default. Both are completion steps of this item, not follow-ups. **Discovery is not a gate on it unless the maintainer
     adopts it as one** (Codex, 2026-09-03): `MONETIZATION.md` recommends the
     ordering and says it does not settle it, so a checkbox demanding all three
     turned a recommendation into a requirement — an earlier version of this
     item, and of the heading above, did exactly that while the paragraph
     beneath said the opposite. Shipping a price before anyone has found the app
     is unmeasurable rather than wrong; the page's argument for waiting stands as
     an argument.

  **No release deadline on (1).** An earlier version of this item said the
  decision was due before the first public release, as "the only grandfather-free
  window". That was wrong: every tier candidate is deferred in `SPEC.md` §14 and
  absent from the app, so releasing creates nobody who has them, and they can
  debut as paid features later without taking anything away. What is true instead
  is a discipline rather than a date — **don't ship a tier candidate free and then
  gate it**, so the question "is this one paid?" gets asked once per feature,
  before that feature ships.

  If the tier is decided, its entitlement policy is an architecture decision and
  goes into `SPEC.md` at that point — nothing from that page belongs in the spec
  while the tier is exploration.

- [ ] **The debug report has no preview, so the user cannot read it before choosing a
  share target.** `DebugReport.share()` copies the payload to the clipboard and launches
  `ACTION_SEND` in one step (`DebugReport.kt`), so the only way to read the exact text is
  to paste it somewhere afterwards. That was tolerable while the log carried nothing but
  values Snoozemo wrote; it matters more now that §4.6 accepts a thrown error's own
  message, which can in principle quote a coordinate, an SSID or a place name. Codex
  raised it on PR #164 against `docs/PRIVACY.md`, which had promised "you can read the
  whole report before you send it" — a promise the code does not keep.
  **Taken there: correct the copy, not the code.** The policy now says what is actually
  true — nothing is sent until you pick where it goes, the report is on your clipboard so
  you can paste it and read all of it, and there is no preview screen today. Adding one is
  a real UI change (a scrollable report screen, its string, its screenshot test, and the
  maintainer's copy approval before translation), which does not belong in a
  dependency-bump PR.
  **What a preview would buy**, if it lands: the assurance back in its stronger form, and
  a place to show the user the one thing they cannot otherwise see — that an error message
  is in there and what it says. Cheapest shape is probably the existing share row opening
  a read-only screen with a Share button on it, rather than a new entry point.

- [x] **`ProcessExitReasonsTest`'s drain times out under full-suite load — fixed
  (2026-09-05), root cause below; two diagnoses had been wrong.** All six cases, plus
  `MainActivityLifecycleTest`'s *a restart picks up a dismiss outcome missed
  while stopped*, fail together on the `direct` flavor at
  `ProcessExitReasonsTest.kt` with *"the debug-log worker did not drain; startup
  collection may still be in flight"*, always at a flat ~10.03 s. Seen in CI on
  `df97a6a`, locally several times, and in CI on PR #166.

  **Wrong diagnosis 1** (earlier entry here): "not a race — the ten-second
  ceiling is load-sensitive wall clock". **Wrong diagnosis 2** (PR #166): the
  drain latched on `DebugLogging.afterRecordingGateApplied`, which is entitled
  to *skip* its task, so the latch could wait on something that would never
  fire. That was true and worth fixing — the wait is now on
  `awaitIdleForTest`, whose task runs unconditionally — **but it did not fix
  the flake**: the same six cases still time out at the same flat ~10.03 s.

  **What that rules out, which is the useful part.** The task is now *queued
  and simply not executed within ten seconds*. `awaitIdleForTest` counts its
  latch down even when `worker.execute` throws, so a rejected execution would
  return early rather than time out — this is a live queue that does not reach
  the task. On a single-threaded FIFO worker that means **something earlier in
  the queue is long-running or blocked**.

  **Hypothesis still open: a sibling class's leftovers.** It passes in
  isolation and fails only in the full suite, so the blocking work is probably
  queued by an earlier class in the same JVM fork. `DebugLogging`'s worker is
  never shut down between classes and `resetForTest()` clears `sink` without
  draining what the old sink queued, so a preceding class's task can still be
  in front of the failing class's sentinel. The 2026-09-04 stack below narrows
  *what* that task is without saying *who* submitted it, so this stays a live
  avenue.

  **The failure now names what wedged the worker** (2026-09-01). Both waits
  that were silently returning a bare boolean now fail loudly and print
  `DebugLogging.workerStall()`: the worker thread's state, its stack, the
  queue depth and the completed-task count. That was added because *every*
  diagnosis so far has been guessed from the one fact the old message carried
  — that a trivial task did not reach the front of a queue — which never said
  what was ahead of it. It was expected to name the class that queued the
  blocking task; **it does not** — 2026-09-04 showed it names the task and not
  its submitter, which is the gap the submitter-tracing step below exists to
  close. What it does carry is worth having anyway: the task, the thread's
  state, and where it is parked.

  **The stack printed, and it names the blocking task — but not its
  submitter** (2026-09-04, CI run 33877909265 on #182). `snoozemo-debug-log-init` is `WAITING` at
  `queued=36, completed=417`, parked in
  `SharedPreferencesImpl$EditorImpl.commit` -> `writtenToDiskLatch.await()`,
  reached from `DebugLogStore.markLegacyLogsPurged` <- `purgeLegacyDirectory`
  <- `DebugLogging.installNow` <- `DebugLogging.install`.

  This **sharpens** "something earlier in the queue is long-running or
  blocked" rather than refuting it: the blocking task is now identified as an
  install's legacy purge, parked inside a `commit()`. What the stack does
  **not** say is which class submitted that install — the worker is a
  process-wide singleton, so it may be this class's own or a preceding one's,
  and the earlier draft of this entry wrongly claimed the former (Codex,
  PR #183). `commit()` waits on that latch only when the write was
  **not** run inline — `SharedPreferencesImpl` runs it on the calling thread
  when it is the only write in flight, and otherwise hands it to `QueuedWork`'s
  handler thread, whose looper under Robolectric may never run it.

  **The first of the two next steps is instrumented** (2026-09-05): every
  `DebugLogging.install` now records when it was submitted, on which thread,
  for which `Application` instance, and the submitting frames, and the stall
  record prints that beside the failing test's own application with a verdict
  — *this application's own* or *a DIFFERENT application's — an earlier test's*
  (`workerStall(context)`; `DebugLoggingTest` pins it). The record travels
  with its own task and the worker marks it queued, running, or finished, so a
  later class's install waiting behind a wedged earlier one reads as *still
  queued* while the record names the earlier install the worker is still
  inside; the verdict is drawn from the timeout's own snapshot, never a live
  read taken after the worker moved on (Codex, PR #188). Read that line first
  on the next CI occurrence. **What it can and cannot say:** it settles
  whether the wedged install was the failing test's own or an earlier test's
  (Robolectric builds a fresh `Application` per test *method*, so "earlier"
  may be the same class), and where each install had got to — but not *which*
  earlier test by name. An install submitted from `SnoozemoApplication
  .onCreate`, the automatic path every Robolectric test takes, has `onCreate`
  and JUnit's runner frames above it and no test class in any of them (Codex,
  PR #188). So the record carries the submission's wall-clock instant, and the
  test is read off the `*-test-reports` artifact: each `TEST-*.xml` suite has
  a `timestamp` and per-case durations, and the case running at that instant
  is the submitter.

  **Reproduced locally with the record in place** (2026-09-05, `./gradlew
  test` on the PR #188 branch, one occurrence in eight full runs): the same
  six `ProcessExitReasonsTest` cases plus `MainActivityLifecycleTest`'s
  restart case, the worker parked in `markLegacyLogsPurged`'s `commit()`
  exactly as on 2026-09-04. The record adds: the wedged install was **an
  earlier test's, submitted 415 ms before the failing test's own**, both from
  `onCreate`; the failing test's install was still queued behind it; the
  earlier one had been "running" for 10.4 s by the timeout, with 36 tasks
  queued behind and 463 completed before it. So the hang is not the failing
  test's doing, and it begins in the previous test's startup — the window in
  which Robolectric tears the previous test's environment down (loopers
  included) while this worker, a plain thread the sandbox does not own, is
  still inside that test's install. That is what the step below has to
  chase: which write to the same preferences file was in flight so that
  `commit()` took the queued branch, and whether the `QueuedWork` looper it
  was handed to had already been quit by the teardown. That was the last
  open step, and it is settled below.

  **Root cause (2026-09-05), from the platform and Robolectric sources rather
  than from a guess.** `SharedPreferencesImpl.EditorImpl.commit()` writes to
  disk inline only when it is the file's sole write in flight; a second
  commit overlapping it on another thread is handed to `QueuedWork`, and the
  caller parks on `writtenToDiskLatch` until that write runs. On a device it
  always does. Under Robolectric it does not survive the end of the test:
  `ShadowQueuedWork.reset()` (a per-test `@Resetter`) calls
  `removeCallbacksAndMessages(null)` on `QueuedWork`'s handler and clears its
  work list, so a write queued there is dropped and the latch never opens.
  The concurrent write was **a test's own `DebugLogStore(...).setEnabled` on
  the test thread** — `DebugLoggingTest`, `DebugReportShareTest`,
  `EndSheetStoreTest`, and `MainActivityLifecycleTest` all do it in setup —
  overlapping the previous test's startup install on the worker, whose
  `markLegacyLogsPurged` commit (every fresh Robolectric data directory has
  the flag clear, so every test's first install purges and commits) then took
  the queued branch. The test ended, Robolectric dropped the write, and the
  process-wide worker was parked in `commit()` for the rest of the JVM. That
  is why it was always the *previous* test's install, why the wedged one was
  submitted a few hundred milliseconds before the failing test's own, and why
  no local `--rerun-tasks` loop of one class reproduced it: the race needs a
  class that writes the store from the test thread to run just before.
  **Fix:** `DebugLogStore` serializes its writes on one process-wide lock,
  so every commit stays on the inline path and never reaches `QueuedWork`.
  Production's two writers were already serialized on the worker, so nothing
  changes there; the lock is what makes a write from any other thread safe to
  overlap with them. `DebugLogStoreTest` pins that a write from a second
  thread waits for the one in flight. The stall record from PR #188 stays —
  it is what named the shape.

  `MainActivityLifecycleTest` was the second half of the same fault and now
  says so. Its *a restart picks up a dismiss outcome missed while stopped*
  called `awaitIdleForTest()` and **discarded the result**, so a wedged worker
  meant the dismissal never ran and the only symptom was an assertion blaming
  `onStart` for not syncing a value nothing had produced. It fails at the
  drain now, with the same stack. That also explains why the two classes
  always fail *together*: one wedge, two victims — not two flakes.

  **Hypothesis tested and disproved: sink accumulation** (2026-09-01).
  `DebugLogging.resetForTest()` sets `sink = null` without ever calling the
  library's `removeSink`/`clearSinks`, so each subsequent `install` looked like
  it would leave another `DebugFileSink` registered on the process-wide
  `SnoozeDebugLog` — an unbounded fan-out that would slow every write. Measured
  by reflecting on `sinkAnchors` from the failing class's `@Before`: the count
  reads **2 on the first case and 0 for the rest**, not a growing number. So
  the leak is not there.

  It did turn up a real oddity worth a look on its own: after the first case
  `DebugLogging` still holds a non-null `sink` (so `installNow` early-returns)
  while `SnoozeDebugLog` has **no sinks registered at all**. The two records of
  "is a sink installed" disagree for the rest of the class.

  **Also ruled out, from 24 thread dumps across a passing full run**: the
  worker is not merely slow. In every sample it was parked on an empty queue,
  never mid-task — so when the suite passes there is no near-miss, which fits a
  wedge that either happens or does not rather than a timeout that is sometimes
  beaten.

  **Third hypothesis — SUPERSEDED, kept for the reasoning** (2026-09-01;
  retired 2026-09-04). Two things retire it. The mechanism below is bounded in
  code: `readPreviousOrCrash` goes through `readPreviousRunBounded`, which
  hands the *read* to its own pool — but it is called from inside
  `worker.execute`, so `awaitBounded`'s `get(timeout)` still parks the shared
  worker, for up to five seconds (Codex, PR #183). The indefinite park is
  gone; a park is not. And the 2026-09-04 stack parks in
  `markLegacyLogsPurged`, not in `readPreviousRun`. Read the rest as the
  argument that led there, not as a live lead.

  Worth carrying forward: a bounded park is still five seconds of a worker
  whose drain gives up at ten, so this path can contribute to a stall without
  being its cause.

  The library's `DebugFileSink.readPreviousRun()` is **synchronous and
  unbounded**: `worker.submit { readPreviousRunOnWorker() }.get()`, a block on
  the *sink's* worker with no timeout. `DebugLogging.readPreviousOrCrash`
  calls it from inside `worker.execute { … }` — that is, **on `DebugLogging`'s
  own single-threaded worker**, the process-wide one every test class in a
  Robolectric sandbox shares. One worker parks indefinitely on another.

  Everything the symptoms show follows from that, with no deadlock needed:

  - ~~The work waited on is not small.~~ **Measured, and it does not hold**
    (2026-09-01). `readPreviousRunOnWorker` does read every prior-run file end
    to end, so the wait *looked* like it would grow with the accumulated
    `androidlog-prev-*.log` files — but timing every call on the worker across
    a full `testPlayDebugUnitTest` run gives **two calls, at 15 ms and 1 ms**.
    The path is both fast and rarely taken, so "the wait grows with the suite"
    is unsupported and is withdrawn.

    Two things survive it, and they matter in opposite directions. A passing
    run **cannot** sample a stalled call — a call that never returns never
    reaches the probe — so this measures the healthy path only and says
    nothing about the sick one. And a wedge needs exactly one stalled call,
    of which a run offers two chances; "rarely, one of these two does not come
    back" fits an intermittent flake better than a steadily-growing wait does.
    So the load-driven variant of this hypothesis is dead; the *stall* variant
    was untouched until 2026-09-04, and is now superseded too — see the note
    at the head of this hypothesis.
  - **The caller has a timeout; the worker does not.** The calling test gives
    up, reports its own failure and moves on — while the worker stays parked
    and everything queued behind it, including every later class's drain,
    never runs.
  - Queued-and-not-executed, at a flat ceiling, for *every* case in the class
    including the first — i.e. already wedged before that class began.
  - Passes in isolation, where nothing has called the blocking path.
  - `DebugLoggingTest` and `DebugReportShareTest` both reach it, and both sort
    before `ProcessExitReasonsTest`.

  Worth distinguishing from wrong diagnosis 1, which it superficially
  resembles: that one said the drain's own ten seconds were load-sensitive
  wall clock. Here the drain's bound is *irrelevant* — it queues behind an
  unbounded wait, so no timeout on the drain would ever be enough. Which is
  also why bumping it would not have helped, and still must not be tried.

  **The reporting had to be reordered before it could report this** (Codex,
  PR #168). `awaitIdleForTest` drained the *sink* after its own latch expired
  — and on precisely the path above, where the worker is parked waiting on the
  sink's worker, that drain queues behind the same task and never returns. The
  seam would have hung instead of failing with `workerStall()`: the one path
  it most needs to report would have been the one it could not. It now returns
  the moment its latch expires, without touching the sink.

  **And the snapshot is validated, not just taken early** (Codex, PR #168).
  Walking a stack is not instantaneous either, so the worker can advance while
  the reading is being taken. The drain's own latch settles it: a count still
  standing afterwards proves the worker had not reached that task by then, and
  so had not reached it at the earlier instant the snapshot was taken — the
  reading describes a worker genuinely behind. A count of zero means it got
  there somewhere around the bound, which no stack read can place either side
  of, and that is reported as a **slow** worker rather than dressed up as a
  wedged one. What remains uncloseable by sampling — the microseconds between
  a latch expiring and a stack being walked — would need the worker to record
  each task as it starts; disproportionate for a test seam, and noted here in
  case it is ever wanted.

  **The snapshot is taken at the timeout, not read back afterwards**
  (Codex, PR #168). A task that finishes just after the bound expires leaves
  the worker idle by the time the message is built, so a live reading would
  name anything except the operation that blew it — turning the one failure
  this reporting exists to explain into evidence about something else. It is
  captured inside the timeout branch and held; a later successful drain does
  not clear it, which is also what makes the capture observable from a test.

  `blockWorkerForTest` stages a wedged worker so that ordering is pinned by a
  test. **What that test does not cover, and cannot yet:** a stalled *sink*.
  Reaching it needs a way to hold the sink's worker and the library exposes
  none, so reverting the early return leaves the test passing — verified, not
  assumed. Covering the real arm needs a library seam.

  **Settled, and refuted** (2026-09-04). This said the `workerStall()` output
  would decide it in one shot — a stack showing `readPreviousRun` →
  `FutureTask.get` confirms it, anything else refutes it. The stack came back
  parked in `markLegacyLogsPurged`, so it is the refuting case: however slow
  the sink's read may be, it is not what wedged this worker.

  **Fixed both ends** (maintainer, 2026-09-01 — "let's try a+c"). The library
  bounds its own wait (`androidlog`: `readPreviousRun` gives up after ten
  seconds and says it timed out rather than merely failed), and
  `DebugLogging` bounds it again at five — on the worker, since
  `readPreviousOrCrash` calls `awaitBounded` from inside `worker.execute`, so
  what the local bound buys is a park that ends, not one avoided.
  Both, not either: the library fix is the correct layer and reaches every
  consumer, while the local one does not depend on which library version an
  install resolved, fails in a quarter of the time in front of a user waiting
  on a share, and — the part that matters most — turns a stall into
  `readSucceeded = false` instead of a silent "nothing to send" over runs
  still on disk. The abandoned read is interrupted, so a stall does not leak a
  thread. Rejected: moving the read off the worker entirely, which would have
  broken the confinement `sink` is documented with.

  **This was not only a test problem, which is why it was worth fixing at
  both ends.** The same worker applies the recording gate and the user's Off
  toggle. A sink read that stalled left that worker parked, so the **opt-out
  never took effect** while Settings showed the user the choice they made —
  principle 2's failure, on a privacy control. It went to the maintainer rather
  than being fixed on a guess, and the answer (2026-09-01) was **both** of the
  first and third options:

  - **Bound the wait in the library** — done in `mikelward/androidlog`. The
    correct layer, and every consumer gets it.
  - **Stop blocking this worker** — *rejected.* It would keep the fix local
    but break the confinement invariant `sink` is documented with (*"Confined
    to worker; nothing off that thread reads or writes it"*), trading a
    liveness bug for a data race.
  - **Bound it here too** — done. Independent of which library version an
    install resolved, fails in a quarter of the time in front of a waiting
    user, and turns a stall into `readSucceeded = false` rather than a silent
    "nothing to send".

  **Do not** bump the timeout, and do not assume the next diagnosis is right
  because the previous two sounded right — both did. The stack in the next CI
  failure is the first piece of direct evidence this bug will have produced;
  read it before forming a fourth theory.

  **Still owed: an opt-out taken while the sink's worker is wedged reports
  success it cannot yet stand behind** (Codex, PR #169). Bounding the read
  releases *this* worker, and nothing further: the read task keeps its place in
  the sink's queue, and so does everything behind it — including the file purge
  `setRecording(false)` enqueues through `onCleared`. So the Off toggle now
  persists the choice, stops recording and empties the buffer (none of which
  touches the sink's worker) and answers `onApplied(true)`, while the retained
  files on disk may still be waiting on a worker that never comes back. Every
  one of those was equally undeleted before the bound, with the toggle unable
  to run at all, so this is a residue the fix exposes rather than one it
  creates — but a privacy control saying "done" over files it has not deleted
  is principle 2's failure, and the honest version is to say the deletion could
  not be confirmed. That needs a user-visible surface and new copy, which is a
  maintainer decision, not a follow-on to a bounded wait.

  **What is *not* the answer: propagating the cancellation into the sink.**
  Its executor has one thread shared by every file operation, so interrupting
  the task at its head could land on an unrelated write, and dequeuing the read
  does nothing to unwedge a worker stuck on something else — which is the case
  actually observed. Two tests pin the behavior as it stands: one that the
  wrapper thread is interrupted rather than leaked, and one in the production
  shape proving the work it was waiting on is left alone.

- [x] **The shared logger's opt-out now does what `SPEC.md` §4.6 promises**
  (raised by Codex, PR #153; **answered by the maintainer 2026-08-31**, and
  fixed in `mikelward/androidlog`). §4.6 says *"Turning the setting off deletes
  what was kept, immediately: the current run and every earlier one still held,
  pinned crashes included."* The library's `purgeOnWorker` deleted **only**
  `current` and `temp` — prior runs survived an opt-out by a decision recorded
  in that repository (Codex, its PR #4) — so every On→Off toggle left each
  `androidlog-prev-*.log`, pinned crashes included, while the setting and
  `optOutPurgeFailed` both reported success.
  **Resolved the app's way, not the library's**: the opt-out now deletes prior
  runs too. The cost is real and was taken deliberately — an opt-out destroys a
  crash the user has not sent yet — on the grounds that §4.6 had already
  promised it, and that a control reporting success over files it left behind
  is the worse failure. Snoozemo is the only consumer with a switch, so it is
  the only app whose behavior changes today.
  **The compounding `start()` defect is fixed with it.** A start that finds
  recording off now purges instead of rotating, so content the user opted out
  of is no longer moved into the shareable prior-run set — and that also closes
  the "killed before the purge drained" window the library had left open, since
  the persisted setting is itself the durable record that gap needed.
  **The app-side replay stays reverted.** `fileSink.onCleared()` after
  attaching purges only `current`, already rotated away by then, so it
  published `optOutPurgeFailed = false` over surviving files. The library fix
  makes it unnecessary.

- [x] **An oversized crash log can never be consumed by sharing** (Codex, PR #153;
  resolved 2026-09-30). `DebugReport.omitted` refused to lower the banner whenever the
  report's budget dropped part of what was read, because a share then *deleted* the runs it
  carried and could have deleted a crash it never sent. For a crash too old to fit, the same
  input truncated the same way every time, so the banner never came down by sharing; the
  interim answer (maintainer, 2026-08-31) was a report line saying to dismiss it.
  **Resolved by the maintainer (2026-09-30): sharing stops deleting.** It lowers the banner
  exactly as Dismiss does, and the runs age out under the logger's retention count. That
  also covers a share that fails after the clipboard copy, or one the user abandons, neither
  of which should cost the log. With nothing deleted there is no crash to protect, so the
  banner is held up only by a read that timed out or failed, which pass; the budget and
  unreadable-run clauses went, and the "dismiss the banner" line with them. The report now
  says above the earlier runs that older lines are dropped.
  **The gap accepted with it:** a crash followed by enough uneventful runs falls out of the
  report's newest-first budget, so it is on the phone but not in what was sent, and ages
  out. Routes 1 and 2 (per-run boundaries, or reading the crashed run first) would close it;
  both change `mikelward/androidlog`, and neither is planned.
  **The other apps still delete on share** (clothescast, stopdash and typelauncher through
  the library's `DebugReport.deliver`, simmo through its own sink). Snoozemo is the pilot;
  carrying it to them is the maintainer's call once it has settled here.

- **A skipped ordinary run is never announced in the report** (Codex, PR #153;
  same family as the entry above). When the library cannot read one retained
  run and a readable one sits beside it, `PreviousRun.complete` is false, but
  nothing in the rendered report says a run was left out — the recipient reads
  a partial diagnostic as a whole one.
  **The finding's proposed fix does not work**, which is why this is recorded
  rather than applied: making `DebugReport.omitted` crash-independent would
  change only `pinConsumeSafe`, and the "could not be included" notice lives
  behind `if (previousRun.isNullOrBlank())` — unreachable whenever there is
  text to render. With no crash pinned there is also nothing to consume, so
  the change would be a no-op for exactly the case it names.
  What would actually close it is a **new line in the rendered section** when
  the handle reports itself incomplete. That is report copy a user reads and
  sends, so it wants sign-off; and it can only say *that* a run was skipped,
  never which, for the same missing per-run visibility as the entry above.
  Worth deciding together with it.


- **A seven-failure unit-test run seen once, never reproduced** (2026-08-31).
  One `:app:testDirectDebugUnitTest` run went red with seven failures whose
  shape pointed at recording being *off* when a test expected it on — a
  persisted `DebugLogStore` setting leaking between test classes is the
  standing suspect, since the failures named the drain gate rather than a
  timeout. Two subsequent full `--rerun-tasks` runs on the same tree were
  green (364 tests, 45 classes), and the isolated class was green on its own,
  so there is nothing to fix against yet. Recorded rather than dropped: if it
  returns, make the ordering explicit — restore the persisted setting in
  `DebugLoggingTest`'s `@After` — rather than bumping a timeout or adding a
  sleep, which the testing rules forbid.

- **Align the four app repos' debug loggers.** `ProcessExitReasons.kt` landed
  here as a deliberate copy of Type Launcher's — same file name, function
  names, log-line format and field names — so the logs read identically and a
  future unification is a lift-and-share rather than a reconciliation. The
  loggers underneath differ, and this is the inventory so whoever takes it on
  does not have to rediscover them:
  - **Type Launcher** has a *default-safe type rule* (`LogValue`): a log call is
    a literal format string plus arguments, and an argument reaches the
    Crashlytics breadcrumb mirror only if its type cannot name anything of the
    user's, with `safe(...)` / `sensitive(...)` overriding per value.
    `SnoozeDebugLog` takes a pre-built `String`, so redaction here is whatever
    the call site remembered to do.
  - **`SnoozeDebugLog` has no off-device mirror at all.** Crash reporting attaches
    no custom keys, and nothing routes the debug log into the breadcrumb trail
    Analytics feeds (`SPEC.md` §12), so there is nothing to withhold from and the
    port invents no redaction wrapper. That is why the exit `description` and the timestamps are logged
    in full here but marked `sensitive(...)` in Type Launcher: same values,
    different channel.
  - **All three log by default; only the off-switch differs.** `SnoozeDebugLog`
    records from first launch (`SPEC.md` §4.6, `docs/PRIVACY.md`: the failures
    worth diagnosing happen once and without warning, so a log that starts off
    guarantees the first one is the one nobody captured), and turning it off
    both stops recording and deletes what it kept. Type Launcher and clothescast
    log unconditionally with no user switch at all.
  - clothescast's `DiagLog` and Simmo's logger differ again.

  Unifying them is a bigger piece of work than any one port and was explicitly
  out of scope for the ports (maintainer, 2026-08-28: *"the loggers should be
  aligned, that's likely a bigger thing, but don't diverge them further"*). The
  floor stays per-repo regardless: uniformity must not loosen any repo's
  privacy rules.


Nothing here is scheduled; each is a sequel that follows from something already built
(`SPEC.md` §14).

- [ ] **Reconsider the launcher icon: a dark mark on a white background, not white on
      navy.** (maintainer, 2026-08-23) `ic_launcher_foreground` is white strokes with no
      fill of their own — it doubles as the `monochrome` themed-icon layer, so it carries
      no color, and the launcher's own navy `ic_launcher_background` is what makes it read
      as anything on the home screen. `SnoozemoTitleRow` (`SharedComponents.kt`) draws that
      same bare vector beside every screen's title, matching the sibling Simmo repo's
      `SimmoTopBar` shape — no background shape wrapping it in-app, same as Simmo's own
      `SimmoMark` — and unlike Simmo's foreground (already colored: "the two SIM cards in
      pink and blue and the white check"), `SnoozemoMark` tints the white-only vector to
      `onSurface` so it stays legible in-app in both themes; that in-app half is done. The
      launcher icon itself is untouched — still white on navy — and swapping to a dark
      stroke on white would still be worth doing for the home screen and the Play listing,
      independent of the in-app mark. Its own call to make, not bundled into the PR that
      added `SnoozemoTitleRow`.

- [ ] **Make CI safe to open to external PRs and forks — plan in
      `docs/fork-safe-ci.md`.** (maintainer, 2026-08-23) Adopts
      `mikelward/ci-commit-artifact` for the screenshot-refresh commit (today's
      `screenshot-tests` job runs the PR's own Gradle/Roborazzi code and commits/pushes in
      that same job — the structural risk `ci-commit-artifact`'s README exists to close)
      and migrates `ci.yml` to `pull_request_target` like `typelauncher`, so a PR
      can no longer rewrite the workflow definition to forge a green required check. Six
      ordered milestones, each its own PR; the doc has the full architecture, the
      `CI_COMMIT_ARTIFACT_TOKEN` PAT reuse from `typelauncher`, why the trigger switch also
      requires a new GitHub App for the `lanes` status (an Actions check-run can never
      satisfy a PR's required check under `pull_request_target` — it attributes to the
      base branch's tip, not the PR head), and the zizmor policy exceptions needed.

- [x] **Screenshot job: surface a missing `--tests` class clearly instead of Gradle's raw
      output.** (maintainer, 2026-08-23) When a screenshot job step's `--tests` filter
      matches no class — branch behind `main`, a renamed test, a step added without its
      class — Gradle's actual "No tests found for given includes: [...]" line is buried
      after a page of unrelated `NO-SOURCE`/compile noise from other modules
      (`ci.yml`'s screenshot-tests job, one step per class). A quick look at the
      log shows only the `NO-SOURCE` lines and no clear signal that the whole job is about
      to fail. Worth a step that checks the named class exists before invoking Gradle, or
      an explicit failure message that names the missing class up front. Not built; ran into
      this while chasing a stale-merge-ref failure on PR #83 that turned out to be a
      behind-`main` branch, not a real bug.
      **Done:** `scripts/check_screenshot_steps.py` runs first in the screenshot job, before
      any Gradle work. It fails with an annotation naming the class when a step names one
      that does not exist, and also when a `*ScreenshotTest` class has no step, which used
      to record nothing silently. Its own test runs in `build`.

- [ ] **Screenshot-diff PR comment: prioritize which screenshots survive truncation.**
      (maintainer, 2026-08-23) Suggested dropping dark-mode variants before light ones if
      the comment ever needs to drop entries, on the theory that a dark capture is usually
      the same state as its light counterpart and carries less unique signal. Not built —
      the truncation cap was instead switched to a character budget against GitHub's
      comment-size limit (`.github/workflows/ci.yml`, "Post screenshot diffs as a
      PR comment" step), so in practice this never triggers for the current screenshot
      count. Worth revisiting if the comment ever does truncate in the field.

- [ ] **Not v1 — let a snooze choose its zen policy, or which of several rules to use.**
      Ruled out for v1 by the ownership constraint below (maintainer, 2026-08-12).
      Today Snoozemo owns exactly one `AutomaticZenRule` with one `ZenPolicy` (`SPEC.md`
      §5.5: priority filter, alarms and repeat callers through). §5.5 already contemplates
      "total silence is available in settings"; this is the general version — a small set
      of named policies (say `Normal`, `Total silence`, `Calls only`) that the tile's sheet
      or a per-place setting can pick between.
      - **The constraint to check first**: an app can only drive rules it *owns* (§5.6).
        So this cannot mean "activate the user's existing Sleeping or Driving mode" — it
        means Snoozemo creating and owning several rules, or rewriting its one rule's
        policy at arm time. Those are different designs with different costs: several rules
        clutter the user's Modes list but are switchable instantly; rewriting one rule is
        tidier but is a `setAutomaticZenRule` call on the arm path, which §4.1 does not
        have budget for — it would have to happen at settings-change time, not at arm time.
      - Interacts with **saved places** below, which already wants a per-place policy, and
        with `ZenDeviceEffects` on API 35+ (§5.5's "make the phone boring too" idea).
      - Worth a device check before designing: how do several app-owned rules present in
        the Modes UI, and does the user experience them as clutter?

- [x] **Calendar end times** — landed 2026-08-31 as the ongoing notification's third
      action (`Until 17:00`), not as a sheet seed; `SPEC.md` §4.3 records the reversal and
      why the shape changed. The maintainer chose to build it ahead of the Play
      declarations rather than after them, so the deferral above is spent, not forgotten.
      Still owed on a handset: that a real calendar provider answers the `Instances` query
      the way the emulator-free unit tests assume, and that the third action reads
      acceptably on a Quick Settings-width card.
- [x] **Calendar action: the last freshness windows — closed by rebuilding at post time**
      (PR #156, Codex rounds 10-11; decided and done 2026-08-31). Two windows sat in the gap
      between the ongoing card being built and being posted: a **timezone change** left
      `Until 17:00` reading in the old zone, and a **second record change** could be
      overwritten by the rebuild, whose generation guard the takedown bumped and nothing
      else did.
      **Both were narrower than this entry first implied, and one was worse.** Each was the
      *millisecond* span between the card being built and posted, not the calendar query —
      the label is formatted at build time from an absolute `endsAt`, so a timezone change
      before the build rendered correctly and one after the post was corrected by the
      receiver's own repost. The first was cosmetic (the action carries `endsAt` as epoch
      millis, so the button set the right cap under a wrong label). The second cost a stale
      mode line — `Ends when you leave` over a snooze that was by then timer-only, principle
      2's failure. Duration was the axis that did not shrink: none of the repost sites is
      periodic, so a stale card stood until the next real state change rather than briefly.
      **Fixed by removing the class rather than the instances.** The worker no longer builds
      a card at all — it answers the calendar question, caches it, and reposts from the
      record it loaded, so nothing built earlier is posted later and there is no list of
      fields to keep in step with what the card reads. That deleted the worker's
      `buildOngoing` call, the hand-maintained mode/degradation/bootReference comparison, and
      the rebuild-or-post fork.
      **The counter was split into the two questions it was answering at once**:
      `ongoingGeneration` now moves on every change to the displayed card, posted or taken
      down, and answers "is what I validated against still up?"; `ongoingUp` answers "is a
      card up at all?", which is the separate fact a teardown needs, since it cancels the
      card before erasing the record. Each name matches its job.
      **A third path to the same stale label is NOT closed by this** (Codex, PR #160):
      `TimeChangedReceiver` asks `SnoozeService.refresh` for the timezone repost and ignores
      that call's Boolean, so a **refused service start** means no repost runs at all.
      `CapAlarm.kt` reasons that "the next state change rebuilds it anyway", which is the
      assumption this pair of entries has just corrected — on an eventless snooze there may
      be no next state change for hours. Nothing about how the card is built reaches it,
      since the rebuild never happens, so it is a separate fix and stays open.
      **Cost, stated because it is the trade:** a repost on paths that would previously have
      posted the card they had already built — about four binder calls off the main thread,
      invisible, since the card is `setOngoing` + `setOnlyAlertOnce` with a stable `setWhen`
      and so neither alerts nor re-sorts.
- [ ] **A refused record write can still let an offer's repost restore an old mode line**
      (Codex, PR #161; narrowed and partly fixed 2026-08-31). The worker rebuilds from the
      record it loads under the lock, which is the *persisted* one.
      `SnoozeService.onTrackingChanged` posts the correct in-memory card even when
      `store.save` is refused — deliberately, and it says so — so in that window the store is
      behind what is displayed, and a repost built from it puts the pre-degradation mode line
      back. It stands until the next state change, since no repost site is periodic.
      **The half PR #161 introduced is closed.** The pre-PR worker built its card as
      `found?.let { buildOngoing(…) }` and posted it through `card?.let`, so with **no
      eligible meeting it reposted nothing at all**; the rebuild-at-post-time shape reposted
      unconditionally, which newly exposed every snooze with no meeting rather than only
      those with one. The repost is now skipped when the answer is empty — a condition about
      the worker's own answer, not about what the card reads, so it is not the field list
      that change removed.
      **What remains is the case where there IS a meeting**, and it is a real trade rather
      than an oversight: the repost then adds the third action, which is the whole point, and
      the same load can carry a stale mode. Codex's cheaper suggestion — capture the
      generation before the query — would reject the repost on *any* state transition during
      the query, which reopens the freshness window the entry above closes, to protect a case
      that additionally needs a refused disk write.
      **The clean fix is to make the refusal visible** rather than to guess from a counter:
      `onTrackingChanged` is the one place that knows the store is behind, so it can hand the
      unsaved record to the notifications layer for the worker to prefer. That is a
      cross-layer change and a field set only on the failure path.
      **Severity: principle 2, bounded.** The cap is untouched and the snooze still ends on
      time; what is wrong is the reason the card gives. The same refused write already leaves
      a cold start misstating tracking, which `onTrackingChanged` accepts in as many words.
- [ ] **Saved places** — name an anchor, give it its own policy and duration cap; the tile
      long-press becomes a picker. The `Anchor` type is already shaped for it.
- [ ] **Settle the backup story** (maintainer, 2026-08-11) — before the first release with
      settings worth keeping, and *not* by leaving `allowBackup="false"` unexamined. Today
      the app stores a transient anchor and nothing else, so no-backup costs nothing; saved
      places, per-place policies, and caps change that, and losing them on a phone swap is
      its own failure. Don't build anything that assumes never. The options, cheapest
      first:
      - `dataExtractionRules` (API 31+, and minSdk is 35) can allow **device-to-device
        transfer while disabling cloud backup** — settings survive a new phone without a
        place list reaching Google's servers. Probably the answer.
      - Full auto-backup, which does put it in the cloud (encrypted with the device PIN on
        modern Android) — a real privacy question, and one that touches the Data Safety
        answers, so it is the maintainer's call and not autopilot's.
      - A user-initiated export/import file: no ambient copies, but nobody does it before
        losing the phone.
      - **The starting point is not where this item assumed it was** (Codex, PR #23).
        `allowBackup="false"` on its own does not mean "nothing migrates": Android
        documents that for apps targeting API 31+ it disables cloud backup but, on some
        manufacturers' devices, **does not disable device-to-device transfer**. With no
        `dataExtractionRules` declared, a phone swap did whatever the OEM does. So
        this is not "no backup, decide later" — it is *undecided*, and the direction that
        needs a positive action has flipped: allowing D2D costs a rule that says so,
        refusing it costs a `<device-transfer>` exclude, and doing nothing picks neither.
      - **A `dataExtractionRules` file now exists, and it does not settle this.** The
        transferred-snooze fix (Phase 6) added one, but its `<device-transfer>` section
        names only runtime state that misbehaves on a new phone. Saved places and
        per-place policies are not in it and stay transferable, which is the status quo
        rather than a decision — so this item is unchanged except that the mechanism is
        now wired up and the answer is one `<exclude>` or its absence.
        Still the maintainer's call. It needed saying in both places, so `AGENTS.md`
        principle 3's "loses settings by design" is corrected too: the rule it illustrates
        is untouched, only the platform fact under it. A false premise left in the file
        every agent loads is how a later change quietly assumes D2D is already off.
        **The maintainer approved both `AGENTS.md` edits** (2026-08-13) — this one, and the
        `developer.android.com` note under *Remote build environments* recording that the
        reference pages are reachable and a fetch tool saying otherwise is the tool.
- [ ] **Auto-arm on arrival** — the obvious sequel, and cheap in the `play` flavor
      where background location is already paid for. **"Nearly free" is not
      established, and needs a hardware measurement before it is treated that
      way** (Codex, 2026-09-03): every wakeup today happens *inside* an armed
      snooze, where §6.7's duty cycle drives the work to zero when the phone is
      still. Auto-arm is the first thing that would watch geofences while nothing
      is snoozed, so it adds a **standing** background-location cost against
      `SPEC.md` §9's budget, and that duty cycle is unmeasured. Measure it on a
      handset — as its own case, not folded into the armed-snooze runs in the
      hardware list — before pricing or shipping it.
      **The measurement needs defining, or it cannot be compared to §9** (Codex,
      2026-09-03): §9's figures cover four hours of an *armed* snooze, while this
      cost runs continuously with nothing snoozed, so a raw overnight percentage
      answers nothing. What is wanted is **%/hour, as an idle A/B on one handset**
      — the same device, same period of day, nothing snoozed, with and without the
      saved-place geofences registered — reporting the *difference*, not the
      total, so unrelated baseline drain cancels. Two cases at minimum, since the
      duty cycle is the whole question: **stationary** (phone on a desk, where the
      cost should approach zero) and **moving** (a normal day out).
      **A `%/hour` figure is only comparable if the run says how it was measured**
      (Codex, 2026-09-03): read off the ordinary battery percentage, a short run
      at the ≤0.1%/hour bar reports zero through rounding alone — the platform
      exposes whole percent — and a single uncontrolled day out moves further on
      baseline variation than on anything this feature does. So the run is
      specified, not just the units: measure with the **charge counter**
      (`BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER`, µAh, or a Battery
      Historian `batterystats` delta over the same window), which has resolution
      the percentage does not; **stationary is a single ≥8-hour window per arm**,
      long enough that the bar is well above the counter's noise; and **moving is
      three A/B day-pairs**, alternating which arm runs first, reported as the
      median difference — one pair cannot separate the feature from the day.
      Same device, same charge range, screen and sync behavior as alike as the
      days allow. A run that cannot meet that is not a failed gate, it is an
      unmeasured one, and it says so rather than reporting a number.
      **The pass criterion is set before the run, not after it** (Codex,
      2026-09-03): this item gates shipping auto-arm, and a threshold chosen once
      the number is known clears the checkbox whatever the number turns out to
      be. Derived from §9 rather than invented — `play`'s whole *armed* 4-hour
      snooze is "well under 1%", i.e. under ~0.25%/hour, and an idle registered
      geofence is network-location-only work the device is already doing — the
      gate is **≤0.1%/hour stationary** and **≤0.25%/hour moving**: a standing
      cost with nothing snoozed must not exceed what an active snooze costs, and
      the stationary case must be near-free or the duty-cycle argument for
      auto-arm fails on its own terms. Over either number, auto-arm does not
      ship on that measurement — it goes back to the duty cycle, or the feature
      is re-scoped. **Guessed under autopilot and listed under *Decisions needing
      review*** — the maintainer can move either number before the run; what is
      not allowed is moving it after. `MONETIZATION.md` carries the
      same gate, plus the point that the cost lands on people who have *not*
      bought it unless geofence registration is gated on the entitlement rather
      than on a saved place existing.
- [ ] **"Until I get home"** and other saved-place reverse geofences — needs saved places
      plus background location, so `play`-flavor only.
- [ ] **`ZenDeviceEffects`** — grayscale, dim wallpaper, night mode while snoozed
      (`SPEC.md` §5.5).
- [x] **`until I move` — built as `When I move`, and on trial** (maintainer, 2026-09-10;
      `SPEC.md` §4.4). Taken ahead of hardware item 2 rather than after it, and
      deliberately: the item above reads it as a *fallback* for the three-source
      layering, and this is not that. The case it answers is the meeting room, which no
      amount of geofence accuracy reaches — the office SSID covers the floor and §6.6's
      radius is 100 m — so the measurement that would have gated it cannot answer it
      either way. Off by default, chosen per snooze, additive to the cap.
      **The trial is below and the decision is not made.** `until Wi-Fi goes` is
      untouched by this and stays deferred on the original terms.
- [x] **Move `Snooze now` to the footer, and offer the `Until …` rows when idle**
      (maintainer, 2026-09-10). Two halves of one restructure, both the maintainer's
      call. **Landed 2026-09-10**: `Snooze` shares the pinned footer slot with `End now`,
      the idle screen carries the time row and steppers, the meeting rows, `Until I move`
      and — since 2026-09-11, reversing the first cut's "the pinned `Snooze` is that
      choice" — `Until I leave`, and each arms in one tap through
      `SnoozeService.armUntil` / `armUntilMotion` / `armUntilDeparture`, reported to the
      rows on simpler terms than a refinement (`SPEC.md` §4.4). The label stays
      `Snooze`; a rewording is the maintainer's copy to approve. What is left is the device
      pass the pinned-exit entry above already owes.
      - **`Snooze now` pinned beside `End now`**, only one of the two showing at a
        time. That reverses the recorded reasoning in `MainScreen` — ending is urgent
        and arming is not, and a pinned `Snooze` sat at the foot of an otherwise empty
        idle screen — so record the reversal and its reason in `SPEC.md` rather than
        swapping the conclusion silently. The second half is what makes it hold: the
        idle screen is no longer empty. **Keep the asymmetry**: `End now` shows on
        `snoozing != false`, so an unread record can never be what hides the way back
        to a ringing phone (`SPEC.md` §7).
      - **The `Until …` rows on the idle screen, as a way to start.** Tapping one
        **arms immediately** with that end condition, rather than selecting it for a
        later `Snooze` tap; `+` / `−` arm immediately too (maintainer, 2026-09-10).
        That collapses "arm, then refine" into one tap — the refine step exists only
        because arming had to come first. The offers have no record to compute from
        when nothing is running, so they come from the clock, the settings' default
        cap and the calendar; and the arm path's guarantee still governs (`SPEC.md`
        §4.1, §6.9): a row that arms must not wait on anything.
- [ ] **Decide what the pinned `Snooze` is for** (maintainer, 2026-09-11, undecided). With
      `Until I leave` on the idle screen too, the footer's `Snooze` is the same arm as that row —
      a duplicate control, not a distinct choice. Three ways it could go: **remove it**, so the
      idle screen is the rows and `End now` alone keeps the pinned slot while running; **keep
      it** as the plain arm and accept the redundancy; or **make it configurable** — `Snooze`
      means *until I leave* / *until I move* / a duration, chosen once in Settings. The
      maintainer leans configurable, for symmetry with the Quick Settings tile: the tile is
      where a one-tap default earns its keep, and the same setting would give both the button
      and the tile the user's usual choice. Not decided; nothing built. If it goes the
      configurable way it is a settings row, copy to approve, and the tile's arm reading the
      setting (§4.2, D9) — a product decision, not one to take on autopilot.
- [ ] **Does `When I move` fire usefully, or too eagerly?** The on-device question this
      shipped to answer (`SPEC.md` §4.4), and the one that decides whether it stays.
      Arm a snooze with the row on, sit through a real meeting, and record what happens:
      does shifting in a seat end it, does walking to a whiteboard end it, does walking
      out of the room end it, and how long after. `TYPE_SIGNIFICANT_MOTION` is
      vendor-tuned, so this is a Pixel measurement and a Samsung one, not one number.
      The debug log names the ending (`significant motion: ending the snooze`) and the
      ended-notification says `you moved` rather than `you left`, so an over-eager
      firing is legible as one after the fact.
      - **A second question rides along, and it is the one that fails silently**: does
        the sensor fire *at all* while only the foreground service holds the process?
        Hardware item 2a says to plan as though it does not — that item predates the
        foreground service landing and is stale on that half, but a service is the
        platform's named remedy rather than a guarantee, so a snooze that simply never
        ends on movement is the outcome to check for first. Nothing is lost if it never
        fires: the cap and the departure test both still bound the snooze.
      - **If it fires but discriminates badly**, the next thing to weigh is Play
        Services' activity-recognition transitions — `WALKING` with a dwell, delivered
        by `PendingIntent` so it survives a dead process, and already inside the
        `play-services-location` artifact `play` carries. It needs the
        `ACTIVITY_RECOGNITION` runtime grant and a Data Safety answer, so it is a
        distribution decision and **not authorized** (maintainer, 2026-09-10: "doesn't
        mean I decided it's ever worth requesting yet another permission"). Recorded as
        the known alternative, not as a plan. `MotionEndWatch` takes a
        `TriggerRegistrar`, so swapping the source is an implementation of that seam.
- [ ] **Explicit fallback end conditions** (`until Wi-Fi goes`) — only if
      hardware item 2 shows the three-source layering isn't enough. Preference order is:
      fix it invisibly, then have the app pick the fallback itself and say so, and only
      then expose them as standing user choices (`SPEC.md` §6.10).
- [ ] **Chaining back-to-back meetings**, if using the app shows people actually want it.
- [ ] **"Until I leave this room"** (maintainer, 2026-08-13) — the use that justifies keeping
      `Anchor.bssid`. **`When I move` above is a cheaper answer to the same use, shipped
      first and on trial**; if it turns out to discriminate well enough, this item may
      not be worth its BSSID machinery at all, and the trial's result is what decides
      that. Kept open until then, because the two fail differently — this one errs
      toward ending early on a roam, that one errs toward ending early on a fidget.
      A room is smaller than an SSID: in an office the whole floor is one
      network, so SSID loss cannot notice you leaving the meeting room you are sitting in,
      which is exactly the case a "quiet until I leave here" snooze is for. Design
      constraints in `SPEC.md` §6.2 — the short version:
      - Reading the *connected* AP is cheap (`WifiInfo.getBSSID()`, no scan, same
        permission as the SSID). "Is the room AP still in range" is not: that needs scan
        results, `startScan` is throttled to 4 per 2 min, and cached `getScanResults` is
        free but only as fresh as whatever else on the phone happened to scan.
      - **A BSSID change does not mean you moved.** Phones roam between APs while
        stationary, and band steering moves a phone between the 2.4 and 5 GHz radios of the
        *same* AP, which present different BSSIDs.
      - So it is a **trigger for a check, never a verdict** — D4's asymmetry one level
        down — with a dwell before it counts (maintainer: *"out of range for 5 minutes or
        something"*).
      - **The check cannot be §6.6's, and the exit criterion is undesigned** (Codex,
        PR #24). §6.6 tests against a 100 m radius on a balanced-power request; a room is
        ten meters, so it can never fire. **Do not conclude from that that location is
        useless here** — an earlier draft did, reasoning from `MAX_ANCHOR_ACCURACY_M` (a
        rejection ceiling, not the accuracy of a fix). A tighter gate with a
        higher-accuracy request is a different test and has not been evaluated.
      - **Measure before designing.** Whether a location test can corroborate a room exit
        turns on how accurate an indoor fix really is, and what a higher-accuracy duty
        cycle costs against §9's budget — plausibly affordable, since a room snooze is a
        meeting rather than eight hours, but that is a guess. If it can corroborate, D4
        stands and the design gets much easier; only if it cannot does the Wi-Fi-only
        verdict (and the D4 exception it needs) come into play.
      - What makes a Wi-Fi-only verdict acceptable is the **failure direction**: it errs
        toward ending early, which rings a phone a minute before the meeting ends, rather
        than toward staying quiet, which is principle 1's failure.
      - Needs a device: whether roaming in a real office is rare enough for this to be
        usable at all is a measurement, not an argument. **The same walk should record fix
        accuracy**, since one trace answers both questions — how often the phone roams
        while stationary, and whether an indoor fix is ever tight enough to corroborate.
      - `docs/PRIVACY.md` currently says nothing acts on the BSSID. That stops being true
        with this feature, so its PR updates the policy in the same change.
- [ ] **Wear OS tile.**

## Open questions from the maintainer (2026-08-13)

Raised while the presence engine was being built, and kept open deliberately: each one changes
what the product *is*, so none is autopilot's to settle. Recorded here rather than answered.

- **Should a snooze ever end without a confirmed departure?** Asked as: *"I'm worried about the
  case that I'm at a movie and Snoozemo unsnoozes prematurely."* That case is real and it is
  reachable by exactly one path — the §6.6 grace period, which ends a snooze when the anchor's
  Wi-Fi is gone *and* location cannot place anyone. A cinema produces both. The confirmed
  departure test is close to safe there (indoor readings are vague, and vague ends nothing); the
  remaining hole is a confidently wrong fix past the unambiguous margin.
  - **The proposed fix, and it is a good one: gate the fail-open endings on significant motion.**
    `TYPE_SIGNIFICANT_MOTION` needs no permission, costs approximately nothing, and a phone in a
    pocket in a cinema seat never fires it. Confirmed departures and the duration cap would stay
    unconditional; only the grace period would additionally require "has moved since the last
    confirmed presence". This is the maintainer's *"only after the end of my meeting AND if I
    moved"*, in the form the sensors can actually support.
  - **The cost**: a phone that leaves in a bag or a car boot without triggering the trigger sensor
    would hold its snooze to the cap. Whether that is rare is a measurement, not an argument.
  - **The strongest argument on the other side** (Codex, PR #31), worth having in front of whoever
    decides: a geofence exit that arrives while the anchor's Wi-Fi is still associated, followed by
    location going vague, currently arms no grace period at all — so a phone that really did leave
    while still *claiming* to be on the network holds its snooze to the cap. The engine declines to
    end there because association is D4's strong presence evidence and the geofence is the signal
    §6.10 documents as unreliable; but the same reasoning that keeps a cinema quiet is what leaves
    that case silent. The two questions are one question, and they should be answered together.
  - The monitors have since landed, so the engine's behavior is now reachable by a user — this
    question is live rather than hypothetical, and answering it is no longer free.
- **Should ending be a prompt rather than an action, at least sometimes?** Asked as: *"prompt me to
  unsnooze when I unlock as an option, rather than only always unsnoozing automatically."* The
  natural shape is not a global switch but a split: a *confirmed* departure ends the snooze
  silently, while an *ambiguous* one waits and asks at the next unlock. It does not fix the cinema
  case on its own — you do not unlock in a cinema, which is the good half — but if it replaced
  automatic ending outright, a phone that has genuinely left stays silent until the user happens to
  unlock, which is principle 1's failure with a friendlier name.
- **How much of the app is presence, and how much is just "DND is on and nothing says so"?** Asked
  as: *"I wonder how much of the app is unneeded if we detect when the system is in DND and just
  show a persistent notification saying 'tap to turn off Do Not Disturb'."*
  - The observation behind it, from the maintainer's Pixel: **bedtime mode posts a notification and
    plain DND does not.** That asymmetry is because bedtime mode is Digital Wellbeing — an ordinary
    app, doing several things at once — while DND is a platform state surfaced the way airplane
    mode is, with a status-bar glyph and a lit tile. So there is no notification to tap for DND the
    user turned on themselves, from any source.
  - **What the reduction would delete**: all of Phase 3, the location permissions, the geofence, the
    battery budget of §9, and — the big one — the background-location declaration of §3.5, which is
    the project's largest single risk. What it keeps: the tile, the zen rule, the cap, the
    notification.
  - **What it gives up**: the promise. A notification still has to be noticed and tapped; the
    product exists because people forget. Worth noting the two are not exclusive — noticing DND
    that *something else* turned on (a schedule, bedtime, a manual toggle) is a distinct, much
    cheaper feature that Snoozemo does not have today and could ship regardless of what happens to
    presence.
  - **The cheap version cannot be built as described** (verified against the platform behavior-changes
    doc, 2026-08-14). An app targeting Android 15+ "can no longer change the global state or policy of
    Do Not Disturb (either by modifying user settings, or turning off DND mode)"; `setInterruptionFilter`
    is redirected into an *implicit* `AutomaticZenRule` owned by the caller, and the doc is explicit
    that the change bites exactly when an app "is calling `setInterruptionFilter(INTERRUPTION_FILTER_ALL)`
    and expects that call to deactivate an `AutomaticZenRule` that was previously activated by their
    owners." So a notification reading `tap to turn off Do Not Disturb` would turn off nothing the user
    turned on: DND from the Quick Settings toggle, a schedule, or bedtime mode all belong to someone
    else. **Detecting** it is still fine — `getCurrentInterruptionFilter()` under the policy access the
    app already holds — so the honest version of the idea is a notification that says DND is on and
    deep-links into Settings. That is two taps and a settings screen instead of one tap, which is most
    of what made the reduction attractive.
  - The same constraint is why the Pixel asymmetry exists: bedtime mode's notification turns off *its
    own* rule, which is the one thing any app can do. It is also `SPEC.md` D1 and §5.6 restated —
    Snoozemo ends only the rule it created, and that is the mechanism the platform sanctions, so
    nothing in the current design is threatened by this.
  - **Half of this is now answered** (maintainer, 2026-08-14, on reading the platform finding
    above): *"so it just means we need this after all, the notification only approach won't work,
    we also need to start and own the DND."* The detect-and-offer app was never a smaller Snoozemo
    — it was a different app that cannot do the one thing it promises. Owning the rule is what
    makes ending a snooze possible at all, so `SPEC.md` D1 and §5 stand as the product's floor
    rather than an implementation choice.
  - **What stays open is presence, and only presence**: *"it's an open question whether we need to
    geofence, maybe showing a persistent notification is enough. tbd"* Note the reduced version is
    stronger than it looked an hour ago, and for the same reason: because Snoozemo owns the rule, a
    persistent notification with an end action is a **reliable one-tap exit**, not a deep link into
    Settings. So the comparison is no longer "notification versus presence" — it is whether
    *leaving* should end a snooze on top of an exit that already works, against Phase 3's whole
    cost: the location permissions, the geofence, §9's battery budget, and §3.5's
    background-location declaration.
  - **Owed**: that written comparison against the current spec — what presence adds, what dropping
    it deletes, and what each costs — before anything is decided. Nothing in Phase 3 is being built
    against this question in the meantime; the engine work already landed stands either way, since
    a snooze that ends on a duration cap needs the same controller.

## Foreground-service cleanup — done with the flavor-concept removal

PR #230's foreground-service plumbing was flavor-agnostic from the start. The last follow-up it
left — moving the foreground-service declarations out of `play`'s manifest and dropping the
`ACCESS_FINE_LOCATION` duplicate lint needed there — landed with *Remove the flavor concept
entirely* (Phase 7 above).

## Decisions needing review

- [ ] **The timed warning card is not repaired after a refused platform call or a failed save**
      (autopilot, 2026-10-13, two Codex findings on PR #330). The `Ends at …` card is posted,
      refreshed and taken down from `CapAlarm.armEndingSoon`, which runs whenever the cap alarm
      is armed, so it follows the alarm rather than the saved record. Two rare cases leave it
      wrong, and both were left alone:
      - **A takedown that throws** (`+30 min` or a later time moved the cap out): logged, not
        retried. Canceling the app's own notification throws only when the system server is
        gone, which restarts the runtime and empties the shade.
      - **An extension whose save fails after its alarm moved**: the card comes down with the
        new alarm, and the rollback to the original cap doesn't bring it back, though the snooze
        still ends within five minutes. The user has just been told `Couldn't extend` or
        `Couldn't set the end time`.

      Either way the card would have timed out within about six minutes, and the ongoing card
      shows the right end throughout. **The alternative** is to drive the card from the saved
      record, as one step after each save that moves a cap, which removes both cases; it
      touches every path that moves a cap. Reversible: nothing persisted depends on either.
- [ ] **The checking burst's backoff is half the grace window, 2.5 minutes** (autopilot,
      2026-10-05, Codex on PR #313). It was five minutes, the grace window exactly, which
      left no room for a recovery fix before grace ended the snooze. **The trade**: a backed-off
      burst asks every 2.5 minutes instead of every five, now for vague fixes as well as for no
      answer. **The alternative** is to keep five minutes and instead pull the next request
      forward when grace arms. Reversible: one expression in `CheckingCadence`.
- [x] **What the card says when the backstop's service start is refused** (autopilot call,
      2026-10-05; **decided by the maintainer the same day**: every such wake marks the card).
      A probe whose requests reported the grant gone or location off records that cause and
      reposts the card as `Timer only — <reason>`. Any other refused-start wake whose probe could
      run the test marks the card `Checking less often` (`BACKGROUND_CHECKS_ONLY`, copy approved
      2026-10-05) without lowering the mode, since the departure test still runs; a restore
      drops it. A plain miss is still not a location fault: one background wake can be throttled
      by Background Location Limits. **Still open**: counting probe misses toward
      `NO_LOCATION_FIX` across wakes, which would catch a provider that is genuinely dead but
      never says so. Also open, with the no-service coordination entry: a service another path
      started during the probe is not restoring, so it keeps a `Checking less often` the worker
      wrote until its own next record write.
- [ ] **All three backstop-written causes lower the mode to duration-only** (autopilot,
      2026-10-05), never `Wi-Fi only`, following `SnoozeController.modeFor`'s reasoning that
      each withholds the SSID too. **The alternative** is `WIFI_ONLY` for an SSID anchor when
      only the background grant is gone, if the foreground SSID read turns out to matter.
      Reversible: one expression in `reflectOnCard`.

- [ ] **Ask-on + locked: the chooser opens after unlock, not an instant arm** (PR #284,
      maintainer 2026-09-14: "keep whatever you've got for the lock screen question and add
      a to-do to decide later"). With `Ask when to unsnooze` on, a tile tap opens the
      main-screen chooser; telling a *locked* tap apart to arm-instantly-instead would need
      `isKeyguardLocked` before `startService`, which §6.9 keeps off the arm path (Codex
      flagged the earlier version that did this). So the chooser opens whether locked or
      not — it surfaces once the user unlocks — and the **instant locked arm (§4.2) stays
      the Ask-off default**, where the branch never runs. **The trade**: an opted-in user
      whose phone is locked no longer silences it in one tap; they unlock, then pick a row.
      **The alternative** is to restore instant-locked-arm for Ask-on at the cost of that
      keyguard query on the arm path (a §6.9 exception the maintainer would sign off), or a
      cheaper lock signal if one exists. Reversible: it is one gate in `dispatch` and the
      SPEC §4.4 paragraph. See SPEC §4.4.

- [x] **Tile-chooser first frame: ship the fill-in now (decided), skeleton is the follow-up
      below** (PR #284, Codex P2 on `697e1e6`; maintainer 2026-09-14: "to-do for a skeleton
      but you can ship whatever is cheapest first"). A cold Ask-on tile tap opens
      `MainActivity`, which renders its scaffold immediately but hides the idle `endChoice`
      rows until `access == GRANTED` and `snoozing == false` (`MainScreen.kt`) — both read
      *after* the first frame, since §6.9 keeps the `NotificationManager` policy binder call
      and the record disk read off it, and the gate itself guards against arming over an
      unread snooze. So the rows fill in a frame or two later. **Decided: option (a), the
      fill-in — ships as-is, zero code.** The scaffold is shown at once (§6.9's "show the
      screen and fill it in", not a blank flash); "seed from warmed state" can't cover a live
      DND grant that §6.9 forbids reading synchronously. The rejected alternatives: (b) render
      the rows disabled on the first frame and enable once access/record confirm — real
      content at once, but a disabled→enabled flicker, it touches the idle screen for every
      launch not just the tile, and it entangles with the access-missing state; (c) the
      skeleton below.

- [ ] **Skeleton for the tile-chooser's first frame** (PR #284 follow-up; maintainer
      2026-09-14). On a cold Ask-on tile launch, paint row-shaped placeholders in the first
      frame, swapped for the real end-condition rows (and the footer's `Snooze` button) once
      `access`/`snoozing` land — the honest §6.9 placeholder for "genuinely not ready", the
      real rows being impossible on frame 1 without the sync binder/disk read §6.9 forbids.
      Scope it to the tile-chooser launch so the ordinary idle screen is untouched. **Keep it
      reflow-free**: today's fill-in already is (top-anchored scroll + a separate pinned
      footer slot, so appearing content fills blank space and nothing visible shifts —
      `MainScreen.kt`), so the placeholders must reserve the *same heights* as the real rows
      and footer, or the skeleton→real swap reintroduces the jump it exists to remove. Needs a
      `*ScreenshotTest` wired into the CI allow-list.

- [x] **Tile-chooser notification ask survives a configuration recreation** (PR #284
      follow-up; Codex P2). The up-front POST_NOTIFICATIONS ask rides a post-first-frame
      Choreographer callback keyed on `freshTileChooserLaunch`, which is false after a
      configuration recreation (rotation) — so a recreation between onCreate and that first
      frame drops the ask, and a tile-first user who has not granted it silently loses the
      ongoing card. Done: a `chooserNotificationAskOwed` flag is set when the launch owes the
      ask, saved and restored through the bundle, re-scheduled on the restored instance, and
      cleared the moment the callback runs. A Robolectric test recreates before the frame and
      asserts the ask still fires, observed through a companion seam.

- [x] **Tile paints "Snoozing" before an Ask-on chooser tap arms anything** (PR #284
      follow-up; Codex P2). `SnoozeTileService.onClick` optimistically painted the tile
      `Snoozing` before the trampoline decided, but with Ask on the trampoline opens the
      chooser and arms *nothing* until the user picks a row — so the shade showed an active
      tile over a snooze that had not started. Done: the chooser-mode cache moved to a
      `:core` `ChooserMode` singleton (single source both `:app` and `:tile` read, generation
      guard and all), and `TileOptimisticPaint.forTap` now takes the mode — an Ask-on arm tap
      paints no change rather than flipping to Snoozing. Safe-direction either way (a wrongly-
      lit tile, never a wrongly-armed snooze).

- [x] **Publish `Ask when to unsnooze` to the cache when the toggle is accepted** (PR #284
      follow-up; Codex P2). `EndSheetStore.setEnabled` published the new value to the cache
      only at the *end* of the FIFO disk write, so a tile tap between flipping the Settings
      switch and that write completing read the old value — enabling could arm instantly
      instead of opening the chooser. Done: `EndSheetSetting.setEnabled` now publishes the
      choice to `ChooserMode` on the calling thread up front, ahead of the worker, and the
      worker's `setEnabled` re-publishes the value in force (rolling back on a refused write);
      `setEnabled`'s `before` is now a raw read so it no longer re-publishes the stale disk
      value over the optimistic one.

- [x] **Delete the arm-then-refine sheet; the main screen serves both flows** (maintainer,
      2026-09-14: "delete the bottom sheet entirely if possible … keep the main screen for both
      use cases … close after any choice, not the plus and minus buttons"). Done: the
      `EndConditionSheet` composable, the `sheet` `EndChoiceController`, `offerSheetForThisArm`,
      the `KEY_SHEET_*` state, `DepartureRowAction`, and the sheet's tests/snapshots are gone; the
      main-screen chooser rows are the one surface, opened from the tile or the app. **Close after
      an end-condition row choice, both cases:** a row's `APPLIED` outcome finishes the activity
      (`GONE`/`PARTIAL`/`REFUSED` keep the screen up), riding the row's confirmed `EndChoiceOutcome`
      rather than the bare service start. The plain `Snooze` and `End now` carry no outcome — the
      arm can be refused after acceptance, the release is async — so they have no confirmed signal
      to close on and stay on the screen (Codex, PR #286, restoring PR #284's reasoning); the store
      observer refreshes them in place. The `−`/`+` steppers never close either. `openedAsTileChooser`
      stays only for the up-front notification ask. Because a row now closes on `APPLIED`,
      `applyMotionEndChoice` reports `PARTIAL` (not `APPLIED`) when the motion exit arms but the
      cap-restore to the failsafe fails — the exit is kept, but the chooser stays up as the retry
      surface rather than closing and taking the failure card with it (Codex, PR #286; maintainer,
      2026-09-14, "report PARTIAL there"). SPEC §4.4 rewritten around the chooser.

- [ ] **Rename the `Sheet`-suffixed helpers now that the sheet is gone** (follow-up). Deleting
      the sheet left `formatSheetTime` / `rememberSheetTimeFormatter` (in `EndConditionTime.kt`,
      used by the notifications and the chooser rows) and the `sheet_earlier` / `sheet_later`
      string names (the `−`/`+` stepper descriptions) carrying a "sheet" that no longer exists.
      Pure renames (`formatEndTime`, `rememberEndTimeFormatter`, `stepper_earlier`/`_later`);
      deferred from the deletion PR because they touch ~8 call sites incl. notification code and
      tests, and are cosmetic — the sheet is functionally gone regardless.

- [x] **The idle rows' steppers adjust rather than arm** (maintainer, 2026-09-12: "I
      agree they should be consistent and for now that means requiring tapping the until
      time button after"). It was already the behavior over a *running* snooze —
      `stepEndFromScreen`'s refinement branch moved the drawn offer and the time row
      applied it — while the offer to start armed on the step, which
      `EndChoiceUiState`'s own doc had recorded as deliberate ("its steppers arm rather
      than step"). One control meaning two different things on two screens was the
      surprise, and a stepper that commits is one whose tap cannot be taken back. What
      the change pulled in: an offer to start is rebuilt on every minute tick, which was
      free while there was no chosen position to lose — so `refreshStart` now keeps a
      stepped time and refreshes only its bounds, reseeding when the clock has carried it
      inside `MIN_CAP` (where the service would decline it anyway) and clamping it under a
      ceiling a backward clock change can lower. `EndChoiceController.steppedByUser` is
      what separates "the user's time" from "the clock's".

- [x] **Should "the user asked for timer-only" live on the record?** Five consecutive
      Codex rounds on PR #267 have been about where the partial-success report lives and
      how long it survives — nine findings on the separate shade card, then the reseed
      after an idle-row start, then the rotation, and now a retry that clears it before
      its own outcome lands. Every one has been real, and every fix has added another
      *preserve it across this transition too* rule to a piece of view state. The rate is
      the signal, and the fifth is the one this entry exists for rather than a sixth
      patch. **The alternative**: `ActiveSnooze` gains a `timerOnlyRequested` flag — the
      user asked for a chosen time and nothing else — and "partial" stops being state at
      all: it is `timerOnlyRequested && (endsOnDeparture || endsOnMotion)`, derivable by
      the sheet, the screen, the tile and the ongoing card alike, surviving a rotation, a
      process death and a reboot for free. `commitPartial` and its three saved keys
      disappear with it. **What it costs**: a new persisted field, a default for records
      written before it, a `docs/PRIVACY.md` row, and the ongoing card becoming able to
      say *you asked for a time and this can still end sooner* rather than only naming the
      exits — which is a copy decision too. **What is deferred behind it**: the retry case
      Codex raised (`EndChoiceController.dispatch` clears `commitPartial` before the
      retry's outcome, so a refused retry shows `Couldn't set the end time` while an exit
      is still armed). Under the record flag that case disappears; patched as view state
      it is a sixth preservation rule. **Approved, and scheduled as its own pull
      request** (maintainer, 2026-09-12: "Sounds good but as a separate PR I think"). Not
      built in #267, so the deferred findings travel with it — **three by the end**: the
      retry that clears the flag before its own outcome (round 27), `reconcile`'s
      stale-offer reseed of a running snooze (round 29), and a stepper moving the offer
      while the line still describes the applied time (round 30). The last is the one that
      shows why a patch was the wrong answer: clearing on a step deletes a warning about a
      still-armed exit, and naming the applied time in the line means carrying that instant
      as a second saved field. The record already holds both the applied cap and the armed
      exits.
      **Done.** `ActiveSnooze` gained `timerOnlyRequested` and the derived `isPartialTimer =
      timerOnlyRequested && (endsOnDeparture || endsOnMotion)`; `SnoozeController` gained
      `setTimerOnlyRequested`, and the flag is set at the three sheet-choice choke points
      (`makeTimerOnly` sets it, `makeTimerOnly` restoring and `applyMotionEndChoice` clear
      it). The sheet, the idle rows and the tile now derive the "can still end sooner" line
      from the record via `endChoiceUiState`, so `commitPartial` and its three saved keys
      (`KEY_SHEET_PARTIAL`, `KEY_ROWS_PARTIAL`, `STATE_COMMIT_PARTIAL`) are gone. **The
      three deferred #267 findings are dissolved rather than patched**: the retry that
      cleared the flag before its outcome (round 27), `reconcile`'s stale-offer reseed
      (round 29), and a stepper moving the offer while the line named the applied time
      (round 30) were all about keeping one flag consistent across a transition — with the
      line derived from the record there is no flag to keep consistent. **Still autopilot
      copy for the maintainer to check on a device**: the partial line's wording is
      unchanged from #267 and still untranslated.

- [x] **The exit-warning card is gone; the ongoing notification carries it**
      (maintainer, 2026-09-12, choosing (b)+(c) from the three options this entry
      recorded). Nine Codex findings across PR #267's rounds 15-24 were about one
      card's lifetime — where the clear belongs, the teardown, the no-service
      release, the restore, the no-op restore, the repeat tap — and several were
      consequences of the previous fix. Every one was real. The rate was the
      signal: a claim about the *snooze* rather than about the attempt has to be
      retired by every operation that removes an exit, ends a snooze, replaces
      one, or discards a record, and that set is not closed. The ninth finding
      added the other half — where `POST_NOTIFICATIONS` is denied or the channel
      is off, the card was never seen at all, and the sheet dismissed as though
      everything had applied. **What replaced it**: the ongoing card is rebuilt
      from the record on every post and already names every armed exit, so the
      durable statement is derived rather than posted and cannot go stale; and
      the choice now answers `EndChoiceResult.PARTIAL`, so the sheet says
      `Set, but this can still end sooner` at the tap instead of dismissing. A
      toast was considered as a fallback for the denied-notifications case and
      rejected: the platform suppresses toasts from a package whose
      notifications are off unless it is in the foreground, so it fails in
      exactly that case — and a three-second toast cannot carry a claim that
      stays true for hours. The eighth finding (the repeat-tap retire) is
      deleted by this rather than fixed: there is nothing left to retire.
      **What the maintainer should check on a device**: the partial line is
      untranslated autopilot copy, and it is the one new string here.

- [x] **The partial-success warnings have their own notification id** (`ID_EXITS`), taken
      under autopilot on PR #267 after a **fourth** finding on the same card's lifetime. The
      first three were the clear misplaced (`cancelFailure` keyed off `APPLIED`, at the top
      of `setCap`, past the identity check); the fourth was a warning left standing after the
      snooze it described ended. That last one is the one the shared id made unfixable: the
      teardown that would clear it also posts `Couldn't forget this snooze`, so on one id the
      clear deletes the wrong card. **The round before this, the split was recorded here as
      the maintainer's call and not taken** — the fourth finding is what changed that, since
      the alternative was a fifth ordering hazard rather than a fix. **What the maintainer is
      being asked to review**: the shade can now carry two cards at once — an attempt's
      failure and a still-armed exit — where before it carried whichever posted last.
      Reverting is one id and one cancel site.
      **Retired 2026-09-12**: the card it split off is gone, so the id is too. The entry
      stays as the record of why splitting it did not settle the problem — the lifetime
      belonged to a claim nothing could keep true by hand, which is what the entry above
      answers.

- [x] **Tracking capability is read live, not taken from the record** (maintainer,
      2026-09-12, answering the P1 Codex raised on PR #267). The hazard: a snooze narrowed
      to its timer stops its presence watch, and `ActiveSnooze.mode` is only ever recomputed
      from a presence *update*, so the recorded capability froze. Revoke location, or turn
      the setting off, during that window and nothing corrected it — Android broadcasts no
      permission change at all, and `MODE_CHANGED` reaches only a registered receiver, which
      a stopped watch has not got. `Until I leave` then passed the mode guard, armed the exit
      **and lengthened the cap back to `capCeilingAt`**: hours of extra silence granted on a
      premise that had already expired, bounded only by the backstop the snooze armed with.
      **The fix the maintainer chose**, over a sibling `canTrackDepartureNow` and over making
      the §6.10 backstop responsible for capability: `PresenceMonitor.supportedModes` reads
      the location grants and the location setting live — one question with one answer rather
      than two that can disagree — and `applyChosenEnd` asks it again at the moment the
      restore is acted on. **Both halves were needed**: `SnoozeController` caches the answer
      ("handed in at arm and restore"), so widening the read alone would still have consulted
      an arm-time snapshot. And **both guards are kept**, because they answer different
      questions: the record's mode says what this snooze's watch degraded to, including
      failures no anchor can re-derive, while the monitor says whether the app may act at all.
      The interface's contract moved with it — `supportedModes` is documented as an
      *as-of-now* answer that callers must not cache across a stopped watch, and the
      controller's copy is documented as the snapshot it is. Cost: two `checkSelfPermission`
      lookups against the package-manager cache and one `isLocationEnabled` binder read, off
      the tap-to-rule-on path. A refused read answers *false*, so an unreadable subsystem
      withholds a claim rather than granting one.

- [ ] **Should `effectiveMode` exist, or should render sites take `(mode, endsOnDeparture)`
      explicitly?** Raised by the three findings on PR #267 and left for the maintainer rather
      than settled under autopilot. `effectiveMode` was added so no render site could remember
      only half of "the mode *and* the flag" — and then three separate readers got it wrong in
      three different ways: the ongoing card and the screen paired a narrowed mode with a
      degradation cause that outlived it, and the tile, which keeps its own copy of the
      derivation because it reads the record off disk rather than binding a service (§6.9),
      never learned the new input at all. **What I did** is complete the existing design:
      `effectiveDegradation` beside `effectiveMode`, so the pair travels together, plus the flag
      threaded into the tile's `claimsTimerOnly`. Additive and cheap to undo, which is why
      autopilot took it. **The alternative** is that a derived property which silently answers
      for two questions is the wrong shape, and every reader should be made to name both inputs
      — the compiler then finds the readers instead of review doing it. The tile is the argument
      against `effectiveMode` being sufficient in any case: a second module reading a
      preferences file cannot inherit a Kotlin property, so that copy has to be kept in step by
      hand however this is answered.

- [ ] **Can the ringer-write experiment assign its arms independently, and is it worth a
      behavior change to do so?** Open question from PR #251, raised by Codex across four
      review rounds and left for the maintainer rather than iterated on a fifth time.
      Whether an arm writes the ringer is decided by `currentMode()`, which the zen rule
      itself lowers when it takes effect promptly — so *within* one capture the rival
      explanation (a fresh rule slow to take effect) causes both the death and the write,
      and no accuracy in the count fixes that. The documented answer is a two-run protocol
      (`TODO.md` 6a): ten arms with the ringer audible, ten with it already on vibrate,
      the split chosen by the tester. **My reading** is that the between-run death rates
      still part the hypotheses — a slow rule does not care what the ringer started at, so
      it should kill both runs alike, while our write can only kill the audible one.
      **Codex's reading** is that this is still not independent assignment, because the
      rule state is written before the mode is sampled, and asks for an intervention that
      forces or suppresses the setter regardless. That intervention is a debug-only
      override on the arm path — a behavior change added for an experiment, in a change
      whose whole claim is that arming behaves as it does today. Cheap to add, and not
      autopilot's call to add. If the two-run capture comes back ambiguous, this is the
      next lever.

- [ ] **Where should the preference-write lock live?** Autopilot put
      `PreferenceWriteLock` in `:core` (PR #246) after Codex found a fifth exposed store,
      `SnoozeRingerStore`, sitting in `:dnd` where `:app`'s `SerializedPreferences` cannot
      reach it. `:core` is the only module every other one already depends on, and the lock
      needs no Android type — the file name is a string and the platform work happens inside
      the block — so nothing about `SPEC.md` §11's plain-Kotlin `:core` had to give.

      **What it costs**: the "a store never holds a raw `SharedPreferences`, so it cannot
      forget the lock" property only holds inside `:app`, since `SerializedPreferences` lives
      there. `SnoozeRingerStore` names the lock directly, correctly today and by discipline
      rather than by construction.

      **The alternative was a new `:storage` Android library** owning the wrapper, which every
      module could depend on and which would extend that property everywhere. That is a change
      to the module graph, which `AGENTS.md` makes the maintainer's call rather than
      autopilot's, so it was not taken. Reversible either way: moving one file and one
      `implementation(project(...))` line is the whole migration, and no store's behavior
      changes with it.

- [x] **How should `End now` get a position that does not move with the meeting
      count?** **Answered** (maintainer, 2026-09-09): pinned outside the scroll, at the
      bottom. Shipped that way; the Phase 4 item above closes with it.

      What shipped before the answer was *last in order* — the reversible half — with
      the requirement left explicitly unmet rather than reframed as satisfied. Codex
      caught an earlier revision doing the latter, which is why the distinction is
      written down: the requirement was never the open part, the mechanism was.

      The cost is real and now visible in the recordings rather than argued about: a
      pinned row spends viewport permanently, so on a tall phone with few refinements
      there is space between the last row and the exit. Taken knowingly — `SPEC.md`
      §4.2 declines the same trade for the title row precisely on the grounds that the
      height belongs to the exit. Whether that gap reads as deliberate on a real
      handset is a device check, not a design question.

- [ ] **Whether a checked item may defer pieces to another item** — specifically the Phase 3
  debug-log entry, which is `[x]` while two of the records it describes (the wake-up-source and
  departure-arithmetic halves) are unwritten and tracked as an unchecked sub-item under the
  `PresenceMonitor` entry. Codex asked twice on PR #232 to uncheck the parent; autopilot decided
  to **leave it checked** and instead fix the prose, so the item now says which halves are
  designed-but-unwritten rather than asserting all of them as fact. The reasoning: that item's own
  scope — recorder, sinks, rotation, the floor test, the settings row — did land, and unchecking
  says the debug log does not exist, which is a fresh false claim of the same kind as the one being
  fixed. The alternative is to treat `[x]` as "nothing deferred from here is outstanding", which is
  a stricter and equally defensible convention. **Reversible for one character**, and the prose
  carries the gap either way, so nothing is hidden while this sits here. Asked in chat 2026-09-08
  and left unanswered while the maintainer was mid-Play-listing; recorded rather than re-asked.

- [ ] **The wording of the refused-foreground-service clause** (maintainer, 2026-09-08: *"ship
  with your wording for now and record a to-do for me to decide later"*). The ongoing card reads
  `Ends when you leave — tracking may pause` when `startForeground` is refused, from
  `ongoing_watch_unprotected`. It has to say, in a lowercase fragment matching its neighbors
  (`still ringing`, `may still ring`), that the platform declined the service so this process can
  be reclaimed and a departure might not be noticed until the timer. `may` is load-bearing: the
  watch keeps running until the process is actually killed, so anything stronger overclaims.
  Alternatives offered and not taken: `may stop watching` (more concrete about what stops, longer),
  `watch may pause` (tighter, but "watch" is not a word the UI uses anywhere else), `may miss your
  leaving` (clearest consequence, longest, and reads as a warning about the snooze rather than
  about tracking). One string, still carrying `tools:ignore="MissingTranslation"` and its `TODO`
  comment, so no locale has spent work on it yet.

- [x] **Which tracking modes take the foreground service** — **confirmed** (maintainer,
  2026-09-08). Their decision named the `location` type and "FGS only when tracking is FULL or
  Wi-Fi", which left two modes unnamed; autopilot **included** both and that reading is now
  confirmed. `SETTLING` is the arming window, where the anchor capture is in flight and about to
  become one of the others; `WIFI_GRACE` is a live watch racing a deadline, where being killed is
  exactly how the phone stays quiet. Those are the two moments a kill costs the most, which is why
  the literal reading — excluding them — was the wrong one. `DURATION_ONLY` takes none: its only
  exit is the cap alarm, which is durable without a process.

- [ ] **Departures are noticed too late, and it is latency rather than the
  threshold** (maintainer, 2026-09-08: over 500 m on a morning walk, then still
  snoozing five bus stops later).

  **Rewritten whole on 2026-09-08** rather than appended to. Three findings on
  one PR were all the same shape — a corrected paragraph added below a stale one
  that still asserted the opposite (Codex, PR #232) — so the entry is restated as
  one current account instead of a running argument. What was decided and
  retired is kept, because a reversal belongs here with its reason; what is
  simply wrong is gone rather than annotated.

  **The observation.** At roughly 8 m/s the whole arithmetic bar — radius, the
  50 m hysteresis, a typical fix's combined uncertainty, ~200 m in total — is
  **about 25 seconds** of travel, and five stops is minutes. Nearly all of the
  delay is therefore time spent **not learning anything** — either nothing looked,
  or something looked and got nothing usable back (Codex, PR #232: an earlier
  draft said only "nothing looked", which quietly pointed the whole diagnosis at
  the resting cadence and contradicted case (5) below, where a check runs for
  minutes on requests that answer nothing). It is not a bar set too high, and **the
  shelved #224 would not have helped**: it shortens the bar, the one term that
  barely matters here.

  **Where the time can go.** Five shapes, and they are told apart by *when the
  first look happened* and *what happened inside it*:

  1. **Significant motion did not fire — and that is a suspect, not the sensor
     behaving as designed** (Codex, PR #232, correcting an earlier draft here that
     called a bus close to the sensor's reject case). The platform contract this
     file quotes in the motion-trigger section says the opposite: a significant
     motion is "a motion that might lead to a change in the user's location; for
     example walking, biking, or **sitting in a moving car**". A bus ride is the
     intended *positive* case. `MotionTrigger.onFired` re-arms correctly, so a
     missing event is a wiring, delivery, or device-behavior question — the
     background restriction that section warns about, a manufacturer that never
     delivers the trigger to a backgrounded app, or the registration not being
     live at all — and it stays on the list until the log says which.

     **Read one case out first, though: the trigger is deliberately not armed
     while the phone is on the anchor's Wi-Fi** (Codex, PR #232). `Presence.duty`
     returns `LocationDuty.NONE` when `atAnchorWifi`, and
     `GeofencePresenceMonitor` arms the sensor only for `SANITY`
     (`motionTrigger?.reconcile(duty == LocationDuty.SANITY)`), so a ride that
     began still associated legitimately contains no motion event until the
     Wi-Fi-loss callback arrives. That is the suppressor working as designed
     (D4), not a sensor fault, and it means a silent trace is only evidence
     about the sensor once the log shows the association had already gone.

     **What is suppressed is the location duty and the motion trigger — not the
     fence** (Codex, PR #232, correcting a draft of this paragraph that said
     nothing else was running). `registerFence()` installs the geofence with
     `Geofence.NEVER_EXPIRE` and it stays registered until the monitor is torn
     down, and `Presence.escalate` lets an exit escalate to `CHECKING` **even
     while the anchor's Wi-Fi is associated**, deliberately: "the two subsystems
     disagreeing is exactly when a fix is worth taking". So an associated ride
     with no motion event does not rule the fence out — case (2) stays live
     alongside case (3).
  2. **The geofence exit arrived late.** Mechanism unknown, and **nothing in the
     app is known to control it** — see the retired change below, which assumed a
     tunable that turns out to point the other way.
  3. **Wi-Fi loss** only helps where the anchor has an SSID and the phone was on
     it — informative by its absence as much as its presence.
  4. **Nothing looked until the resting probe.** On `play` the resting cadence is
     the §6.10 backstop's — `SnoozeBackstop.PERIOD_MINUTES` is 30 with a matching
     initial delay, and `SPEC.md` §6.7 assigns it per flavor. **~30 minutes**, not
     the ~10 that `LocationDuty.SANITY`'s flavor-less KDoc describes (that is
     `direct`'s Phase 7 shape). At bus speed half an hour is kilometers, which
     fits the observation almost exactly.
  5. **The check itself dragged.** Escalation prompt, confirmation slow:
     `CheckingCadence` drops to `BACKOFF_SPACING_MS` — **five minutes** then, 2.5 since
     2026-10-05 — after
     `BACKOFF_AFTER` (3) consecutive requests that answer nothing, so a departure
     can sit unconfirmed at backoff intervals while the phone is awake and
     trying. The confirming burst also asks for no better a fix than the resting
     probe does; the open Phase 3 item on spending a higher-accuracy fix tracks
     that. **How big a lever that is depends on the anchor as well as the fix**
     (Codex, PR #232, correcting "accuracy is subtracted one for one" here — a
     phrase that predates the anchor's accuracy entering the arithmetic).
     `Departure.uncertaintyM` combines the two in quadrature, so a sharper fix
     moves the boundary by less than the accuracy it gained, scaled by how far
     the fix dominates the anchor: against a 100 m anchor, halving a 100 m fix to
     50 m moves it about 29 m, not 50. Where the anchor is the vaguer of the two,
     sharpening the fix barely helps at all — so this is a lever to size from the
     recorded accuracies, not to rank against a threshold change in advance.

  **~~Approved, to be built as its own PR~~ — SUPERSEDED, do not build**
  (approved by the maintainer 2026-09-08; retired the same day by the
  verification below). It read: set the geofence's responsiveness explicitly;
  take a fix immediately on escalation rather than waiting out a 90 s `ACTIVE`
  cycle, and consider shortening that interval while `CHECKING`; and confirm the
  "one fix unambiguously beyond the radius ends it" path is reachable. Kept
  struck rather than deleted — `TODO.md` is what an agent reads to pick up work,
  and an instruction standing beside its replacement is one a future contributor
  will follow. **There is nothing to build in this entry.** What is open is the
  decision at the end of it.

  **Verified before building, and none of the three was work** (autopilot,
  2026-09-08):

  1. **Responsiveness points the other way.** Android's geofencing guide is
     explicit that a *higher* value is the power saving and the latency cost —
     "Set the notification responsiveness to a higher value. Doing so improves
     power consumption by increasing the latency of geofence alerts" — and that
     lower values buy no guarantee: "Setting lower values doesn't necessarily
     mean that users are notified within that time period." The tunable exists to
     make exits *later*; the Play Services reference documents the default as
     `0`, the fastest, so setting `0` explicitly changes nothing. **Not fully
     verified**: `developers.google.com` is unreachable from the sandbox
     (connection refused, where `developer.android.com` answers 200), so the `0`
     is the documented value rather than read first-hand. The *direction* is
     first-hand, and the direction is what decides there is nothing to do.
  2. **The fix on escalation is already immediate, on `play`.**
     `CheckingFixes.start()` calls `requestOnce()` synchronously, and the spacing
     after it is `CheckingCadence.CONFIRM_SPACING_MS`, 30 s. The "90 s `ACTIVE`
     cycle" is `LocationDuty.ACTIVE`'s **§6.5 continuous request**, which belongs
     to `direct`'s Phase 7 foreground service and has never run on `play`.
     Shortening the spacing, on the other hand, **is** available — an earlier
     draft here said it was not, on the reasoning that those 30 s *are* §6.6's
     `CONFIRMATION_GAP` (Codex, PR #232). They are not the same thing.
     `CheckingCadence.CONFIRM_SPACING_MS` is chosen so that consecutive
     *delivered* fixes satisfy the gap by construction, but the gap itself is
     enforced in `Departure.consider`, which measures from the **first
     qualifying** fix and keeps that window's original start across further
     qualifying fixes arriving inside it. So a fix taken sooner cannot collapse
     two observations into one: it returns `AWAITING_CONFIRMATION` and
     confirmation still waits out the full 30 s. What a shorter spacing buys is
     reaching the *first* qualifying fix sooner when the early ones are vague,
     and landing the second one near the 30 s boundary instead of a whole slot
     past it. What it costs is request rate, which is why it belongs with the
     other checking-path levers below rather than in this list.
  3. **The unambiguous single-fix ending is reachable, from any fix.**
     `Departure.consider` tests `isUnambiguous` first and returns `DEPARTED` with
     no confirmation, and `Presence.fixArrived` runs `consider` on every fix
     regardless of phase — so a **resting** probe ends the snooze outright at
     >500 m past the bar, without escalating first.

  **What the log can and cannot settle.** On the happy path `SnoozeDebugLog`
  carries *which source fired and when* — `geofence exit observed`, `checking:
  taking confirming fixes`, `backstop: taking one resting fix` — plus the failure
  lines. So it answers the first and most valuable question, **was the first look
  a backstop probe half an hour in, or a geofence exit?**, which settles (4)
  against the rest and is the single most likely explanation of the ride.

  It cannot settle (2) or (5), and that is worth knowing before reading it:

  - **The fence's delivery lag is not recorded.** `GeofenceTransitionReceiver`
    reads the platform's crossing time from `triggeringLocation` and passes it
    into the engine, but logs nothing on the happy path — the only line is
    `geofence exit observed`, written when the *monitor* takes it. Crossing
    versus delivery is invisible, which is exactly what (2) needs.
  - **Nothing inside a check is recorded except its failures.** `CheckingFixes`
    logs the burst starting and requests that answered nothing; a *delivered* fix
    is not logged, and **no accuracy is logged anywhere in the tree**. So neither
    the delivered accuracies nor a cadence that had fallen to five minutes
    appears — the two numbers (5) turns on.

  **So: read the log for (4) first — and instrument regardless** (Codex, PR #232,
  correcting a draft that made the instrumentation conditional on the ride *not*
  being (4)). It is not conditional, for a reason bigger than this ride:
  **`docs/PRIVACY.md` already tells the user the log records "how far from the
  anchor a location fix said you were in meters and how accurate that fix claimed
  to be", and it does not.** The Phase 3 debug-log item says the same in its
  opening sentence and then defers the arithmetic records to the monitor item
  below it, where nothing names them. So the promise is live, undelivered, and
  invisible — a user hands over a log expecting numbers that were never written.
  That is unfinished work whatever the bus log says; the entry above only decides
  which lever to pull afterward. Tracked as its own item under the Phase 3
  `PresenceMonitor` entry.

  What to record:

  - **On the exit**, the platform's crossing time against the delivery time —
    `GeofenceTransitionReceiver` already reads the former from
    `triggeringLocation`, so this is a subtraction, not a new source.
  - **Per delivered fix the departure test considers** — not just the checking
    burst's (Codex, PR #232). `CheckingFixes.settleSanity` sends the resting
    probe's fix through the same `PresenceSignal.FixArrived`, so scoping this to
    the burst would omit the arithmetic on exactly the path case (4) exercises,
    which is the one the bus ride most likely took. Its accuracy and the distance
    the test measured — and **the conclusion, not only the inputs**: whether the
    accuracy gate passed and which confirmation rule matched, which is what
    `SPEC.md` §4.6 actually promises ("distance from the anchor in meters, both
    accuracies in meters, whether the accuracy gate passed, and which confirmation
    rule matched") and what says *why* a fix did or did not end the snooze. The
    anchor's accuracy needs no repeating per line — `logSummary()` already renders
    it on every transition and it is constant for the snooze.
  - **The wait that preceded each request, recorded where the request is
    scheduled or issued — not at delivery** (Codex, PR #232). `CheckingFixes.settle`
    calls `cadence.onFixDelivered()` *before* `scheduleNext()`, so by the time a
    delivered fix is in hand the cadence has already reset to 30 s: a line saying
    "current spacing" at that point reads 30 s even for the fix that arrived after
    a five-minute wait, which is precisely the signature (5) turns on and would be
    erased by logging it a few lines too late.

  **All of it sits inside the privacy floor already** (`AGENTS.md` names "distance
  from the anchor in meters and fix accuracy" as the sanctioned diagnostic value,
  and a timestamp delta is not a position), so this is a logging change rather
  than a policy question — and `docs/PRIVACY.md` needs no widening either, since
  it is what has been describing these records all along.

  **The levers, once the log says which shape it was.** They are not
  interchangeable — each fixes a signature the others cannot touch:

  - **(4) the resting path** — shorten `SANITY` while armed. This is the one that
    genuinely costs battery (`SPEC.md` §9), and the reason it was excluded from
    the approved list.
  - **(5) the checking path** — shorten the normal 30 s request spacing, bound or
    shorten the backoff (2.5 minutes since 2026-10-05), and the open higher-accuracy-fix item. The
    spacing is a real option and not a confirmation-weakening one, for the reason
    given in verification item 2 above. Cheap-looking and **not actually bounded**
    (Codex, PR #232, correcting an earlier draft of this bullet that called it
    bounded by a check's own length). A check is not a short burst by
    construction: `CheckingCadence.onFixDelivered` resets the backoff on any fix
    the engine accepts, so usable fixes that keep failing to resolve hold the 30 s
    cadence with no decay (vague ones back off since 2026-10-05), and `CHECKING` persists until something resolves it or the
    duration cap fires hours later. **So anything here that asks more often or
    asks for more needs an attempt or time bound of its own** — the Phase 3
    higher-accuracy item already says exactly that, and it is the safeguard this
    bullet must not let a reader skip. What is true is only that the phone is
    already awake and someone is waiting, so the *marginal* cost per request is
    lower than a resting wake's; the total is not smaller by default.
  - **(2) the fence** — no lever known, now that responsiveness is out.

  **The open decision, for the maintainer.** Whether to reopen the resting
  cadence. Read §6.7 first: it is not an oversight that `play` rests at the
  backstop's cadence. The 2026-08-30 call weighed a repeating alarm at roughly 6
  wakes an hour against the backstop's 2, over a snooze that can run eight hours,
  and chose the backstop — so shortening this reopens that decision rather than
  filling a gap in it. What has changed is that PR #230's foreground service
  keeps the process alive for a *watched* snooze, which is the premise that
  reasoning turned on ("the process is reclaimed within about a minute of each
  wake, so an in-process timer would almost never fire"). An in-process resting
  timer may now be viable where it was not — cheaper than the alarm that was
  priced and declined, and worth pricing before assuming the choice is still
  between half an hour and a battery bill.

- [x] **Round the displayed distance by its own confidence** (maintainer,
  2026-09-08) — **done, PR #244.** One rule, settled with the maintainer
  2026-09-09: *never show a step finer than your uncertainty.* The step is the
  smallest rung at least as coarse as the fix's combined confidence radius —
  the rung **above** it, not below, since a rung below the uncertainty is
  exactly what the rule forbids. Two ladders, chosen rather than converted:
  metric `5 · 10 · 25 · 50 · 100 · 250 · 500 · …`, imperial
  `15 · 25 · 50 · 100 · 250 · 500 · 1000 · …` — **neither with a top**, each
  repeating its shape by decade, because the `±` is printed *as* the step and a
  ladder that stopped would understate the uncertainty rather than merely round
  it (Codex, PR #244; reachable, since the anchor is capped at 200 m but a fix's
  own accuracy is not). Above the floor they agree, so one
  rule serves both; the floors differ because a floor is a claim about
  resolution and 5 ft (1.5 m) would claim a sharpness the metric ladder
  refuses. Snapping in meters and converting was rejected — it produces steps
  nobody recognizes, like 82 ft.

  **All three numbers ride the ladder**, the to-go rounded *down* rather than
  to nearest so it never over-states what is left — the wrong direction for an
  app whose ambiguity resolves toward ending the snooze. An earlier draft
  exempted it, arguing that its deficit already has the uncertainty subtracted
  and snapping would subtract the vagueness twice; **that argument was wrong**
  (Codex, PR #244) — subtracting uncertainty and choosing a display resolution
  are different operations — and it left `109 m to go` beside a `±25 m`, a
  one-meter step in the very number the rule was written for.

  **The floor became a bound rather than a number**, which is what the
  maintainer actually wanted from this ("`1 m` isn't great because it implies
  precision we don't have"): below one step the readout says `< 5 m`, wrapping
  the step itself. That generalizes — there is no special floor label to
  design, and `0 m away` beside a running snooze is gone with it.

- [ ] **Should `DistanceUnit.step` be able to decline?** (Codex, PR #244 — three
  findings, one mechanism.) The rounding ladder returns an `Int`, so it has to
  stop somewhere, and above its last rung the only answers are to saturate —
  which understates the uncertainty, the one thing the ladder exists to prevent
  — or to refuse. Review found three different edges of that same boundary in
  one PR: a clamped top rung, a terminator that discarded valid rungs a cycle at
  a time, and a ceiling that meant 10,000 km in meters but 3,048 km in feet.

  Each was fixed, and the saturation is now unreachable from anything a surface
  renders: `MAX_REPRESENTABLE_RUNG` is about the return type alone (not a
  distance, so it cannot be the wrong distance in the wrong unit), and
  `DepartureObservation.isReportable` declines anything past `CEILING_M`, set
  well inside every unit's ladder. So the class is closed *by a predicate
  standing beside the function* rather than by the function's own signature.

  The design that would close it in the type is `step(): Int?` — the ladder
  itself declining what it cannot describe, with no reachable-or-not argument to
  make. Not taken: `AGENTS.md` reserves design changes for the maintainer even
  under autopilot, and three findings in one mechanism is exactly the evidence
  that rule wants a human to read rather than an agent to act on.

- [ ] **Should the imperial ladder gain a 75 ft rung?** Found while writing the
  screenshot expectations for the entry above, and visible in
  `MainScreenScreenshotTest`: the same fix (±22.36 m) reads `±25 m` on a metric
  phone and `±100 ft` on a US one, because 25 m is 82 ft and the imperial ladder
  jumps 50 → 100. So the imperial form is about a fifth coarser than the metric
  one for the same reading, and a US user is told less than a UK user about an
  identical fix. A `75` rung (22.9 m) would track the metric ladder closely and
  is a number a US reader recognizes, so the cost looks like one more rung and
  nothing else.

  Not taken, because the ladder shipped as the maintainer settled it
  (2026-09-09, choosing 15/25/50/100 over 10/20/50, 15/30/50 and 20/50/100), and
  this divergence was not on the table when they chose. Their call, not
  autopilot's — the ladders never have to agree, and "recognizable numbers" is a
  reason to accept some divergence rather than to chase it away.


- [x] **The settling copy is keyed on which capture half is still outstanding, not on
  which one failed** (autopilot, 2026-09-07 — **settled 2026-09-08 by removing the
  split**, so the question it raised is moot). The maintainer's call is one line,
  `Waiting for location`, for the whole capture: the Wi-Fi-only window is near-instant,
  so a second sentence for it is a flicker rather than information. With one string,
  `SETTLING_AWAITING_WIFI` had no observable consequence anywhere — every other consumer
  already treated the two identically and the debug log does not carry the mode — so the
  value, `AnchorCapture.awaitingWifi`, the runner's report and the controller callback
  all went with it. See the entry below for the part of that which was mine to judge.



- [ ] **An arm with neither location nor Wi-Fi still sits on the settling line for the
  full ceiling** (autopilot, 2026-09-07; the line is `Waiting for location` since
  2026-09-08, which does not change the timing this is about). The capture answers its location half at once
  and then waits out `AnchorCapture.CEILING` (10 s) for a Wi-Fi read that is not coming
  either, so the one case where the app could settle in well under a second is the case
  it holds longest — and it holds it under a line naming a sensor that cannot answer.
  Decided to leave it out of the copy change rather than fold it in: the copy split is
  one string and one enum value, where an early settle changes when `completeIfReady`
  fires, which is arm-path timing and wants its own before/after on a handset. The
  alternative was one PR doing both, which would have made a timing regression and a
  wording change indistinguishable in the trace. Reversible either way — nothing here
  is persisted, and the early settle would only shorten a window this already renders
  correctly.

- [ ] **Deleting the second settling mode, rather than pointing both at one string**
  (autopilot, 2026-09-08). The maintainer decided the copy — `Waiting for location` for
  both halves — and explicitly had no view on the internal shape, so what to do with
  `TrackingMode.SETTLING_AWAITING_WIFI` was mine. Removed it. The narrower alternative
  was to keep the value and render the same string from both branches, which is a
  smaller diff and cheaper to undo if the distinction is ever wanted back on screen.
  Removed anyway because with one string the value had **no observable consequence**:
  `TileSnapshot`, `ActiveSnoozeStore` and the controller's ladder already treated the
  two identically, and the debug log does not record `TrackingMode` at all — so the
  justification for keeping it as a diagnostic would have meant *adding* logging, which
  is scope this change did not have. A distinction nothing can observe is one that
  misleads the next reader. Reversible: the revert is one enum value, one callback, one
  boolean and the runner's one-shot reporter, all in this PR's diff. **What would change
  the call**: the mode reaching the debug log for its own reasons, at which point
  knowing which half an arm stalled on is worth a value again.

- [ ] **A posted ongoing card can go stale while a snooze is still starting, and that
  is accepted rather than fixed** (autopilot, 2026-09-07, on the fifth Codex finding in
  this mechanism, PR #221). The card is a posted object, not a reader: once
  `armWithCap` posts it saying the arm is still settling, the record's expiry cannot
  reach it. If the process dies inside the ~10 s capture window, the card keeps saying
  it until the next service wake — `SnoozeController.restore` reposts from the
  now-resolved record, and `SnoozeBackstop` guarantees a wake within
  `PERIOD_MINUTES` (30), usually much sooner. So it is a wrong label, bounded and
  self-healing; the countdown, `End now`, `+30 min`, the cap alarm and the backstop are
  all unaffected.

  Accepted because the alternatives cost more than the residual. Arming a ~10 s alarm
  at post time to repost the card would put a wakeup on **every** arm against SPEC §9's
  battery budget, to correct a rare cosmetic staleness. Keeping the settling state off
  the notification entirely would revert the second finding: the card would say
  `Timer only` for the whole capture on every arm, which is the common case this PR
  exists to fix. And the residual is strictly narrower than what it replaces — a wrong
  label in a rare window, instead of a wrong label in the ordinary one.

  **This is the fifth finding in one mechanism**, so the question underneath it is the
  maintainer's, not autopilot's: a transient, liveness-dependent fact
  (`TrackingMode.SETTLING`) is being expressed in a durable field that several
  independent surfaces read and one of them *snapshots*. The expiry now added covers
  every reader; nothing covers a snapshot. If that representation is wrong, say so and
  it moves — the alternative shapes are a separate in-memory signal the service pushes,
  or not surfacing the state on the notification at all. Reversible: the mode member,
  its window, and one string.

  Two further findings sit inside the same question rather than beside it. The screen
  and the tile both *cache* what they read (`MainActivity.activeSnooze`,
  `SnoozeTileService`'s `TileSnapshot`), so an expiry passing afterwards changes nothing
  until something re-reads — the same residual as the posted card, one layer out. And
  the window itself is a heuristic: `startedAt` is stamped before the record is saved
  and the capture started, so it has to cover the arm path's latency as well as the
  ceiling, and a forward wall-clock adjustment ages it faster than the runner's
  monotonic timer. It is deliberately generous for that reason — expiring late costs a
  dead record believed a few seconds longer, expiring early contradicts a capture that
  is still running. Deriving the expiry from the runner's actual deadline in a monotonic
  frame would remove the guesswork; having the surfaces re-derive rather than hold the
  value would remove the caching gap. Both are the same decision as the one above, so
  they wait for it.

- [x] **The settling line names the sensor, in two wordings rather than one**
  (maintainer, 2026-09-07). `Checking where you are` was chosen when there was one
  settling value covering both cases, because the record did not know which half was
  outstanding: with fine location denied or location services off,
  `AnchorCaptureRunner.startLocation` records "no fix" immediately and the capture then
  waits on Wi-Fi or the ceiling — up to ten seconds of `Waiting for location` claiming to
  await a permission the user has refused. The maintainer's read was that the generic
  form hedges a distinction the app does in fact know, and reads vaguer than the truth.
  Resolved by splitting the mode and having the capture report **which half is still
  outstanding** — `AnchorCapture.awaitingWifi` beside the existing `awaitingFix`,
  reported from `AnchorCaptureRunner.settle()` into
  `SnoozeController.onAwaitingWifiWhileArming` — so `Waiting for location` and
  `Waiting for Wi-Fi` are each true for exactly the window they are shown. Outstanding
  rather than *failed*, which the first version got wrong: see the decision entry above
  for why a cause-based report missed the ordinary case. Both strings still carry their
  deferral markers and are untranslated.
- [ ] **The main screen states a missing notification permission but does not prompt for
  it** (Codex, PR #216 — the banner was added there, the prompt was not). Its `Allow`
  routes to `PermissionsScreen`, whose notifications row shows the runtime dialog for an
  askable permission, so the prompt is one tap further than the tile's. The stronger
  option is for `armFromScreen` to ask the way `TileTrampolineActivity` does before
  arming — the same treatment the tap gets. Not taken here because it changes the main
  screen's arm path rather than what the screen says, and the banner already makes the
  state visible *before* the user taps Snooze, which is what principle 2 requires.
  Reversible: it is the trampoline's existing `shouldAskForNotifications` plus a launcher
  on the activity, both of which already exist.

- [ ] **Only the required capabilities got a banner, not every unanswered question**
  (autopilot, 2026-09-06). The ask was "banner cards for any unanswered questions"; what
  landed is one banner, for notifications, beside the Do Not Disturb one that already
  existed. Calendar and background location were left as they are — background location
  already has its own dismissible banner, and calendar has a row on `PermissionsScreen`
  and nothing on `MainScreen`.
  **Why this way**: the two that landed are *required* — without them the product does
  nothing, or does it silently — and both are what the tile tap's gate routes on, so the
  screen a dead tap opens and the screen it opened from now say the same thing. Calendar
  degrades and says so in the ongoing notification, which is the opposite case: a banner
  for it would be a nag about a working state, and the same maintainer instruction that
  set aside the card reorder ("too much going on here now") argues against stacking a
  fourth card above the Snooze button.
  **Reversible**: adding a calendar banner is one `if` and one composable beside the two
  that are there; removing the notifications one is the same edit backwards. Nothing
  persists and no data model changed.
  **Still open, with a shape now** (maintainer, 2026-09-06 — "idk let's decide that
  later, for now go with what you've got. for later maybe it could just say Permissions
  needed"): collapse the two required banners into **one titled `Permissions needed`**,
  opening `PermissionsScreen`. That is the "one card" option, and it scales — a third
  required capability joins it without a third banner, and the count above the Snooze
  button stops growing.
  What it costs is the copy: today each banner names its own capability in the body
  (`Snoozes can't silence your phone`, `Snoozes can't show status and quick actions`),
  and one banner either drops that or has to compose it. Deciding that is deciding
  whether the banner explains or merely routes.
  Note the route is already right either way — both banners' `Allow` opens
  `PermissionsScreen`, not a system settings page, so a merged banner changes what is
  said and not where it goes.

- [ ] **Waiting on the redesigned flow to be seen on a device, then translated**:
  `welcome_quick_settings_mock_description` ("Quick Settings, with Snoozemo's tile
  ringed among the others" — the panel's accessibility label, read instead of the
  four tile labels) and `welcome_tile_tap_blocked`, which the 2026-09-15 overhaul
  reworded to "Finish setup first — then the tile snoozes." (a tap during the flow
  now resumes it rather than failing to snooze, `SPEC.md` §4.2). They keep their
  `tools:ignore="MissingTranslation"` and `TODO: translate` markers because the
  overhaul left the whole flow's copy unsettled again — the new card titles and
  bodies want an on-device pass — so all of it fans out to the locales together
  rather than one card at a time. The three mock tile labels
  (`welcome_quick_settings_wifi`, `_bluetooth`, `_airplane`) ride along — they are
  the system's own names for those tiles (`WLAN`, `Bluetooth`, `Flugmodus` in
  German).

- [ ] **New copy awaiting approval before translation**: `notifications_banner_title`
  ("Notifications needed"), written to match `dnd_banner_title`'s shape. Carries
  `tools:ignore="MissingTranslation"` and a `TODO: translate` comment until the wording
  is signed off, then fans out to the locales. Body and button reuse the notifications
  row's existing strings, so only the title is new.

- [x] **Move the tile card after the rule card** (maintainer, 2026-09-06 —
  tried, then set aside as "too much going on here now"; raised again and
  **done** 2026-09-08). **Reversed by the 2026-09-15 overhaul** (`SPEC.md`
  §4.2): the tile leads the flow again (card 1), and the order is now
  `WHAT(+tile) → RULE → ENDS_MANUAL → ENDS_AUTO → TELEMETRY`. Putting the tile
  first is safe now because a tile tap before the flow is finished resumes it
  rather than snoozing, so the `NO_POLICY_ACCESS` tap this reorder guarded
  against cannot happen while onboarding is open. The original reasoning, kept
  for the record: adding the tile first put a control in the shade the user
  could tap at any moment, including the moment after they added it, when the
  app may have been granted nothing — no Do Not Disturb access means no rule, so
  the tap posts `ZenFailure.NO_POLICY_ACCESS`.
  **Two things the earlier estimate got wrong**, worth keeping for the next
  one. The snapshots *do* re-record — the cards are unchanged but the progress
  dots move with them, so `welcome-rule*`, `welcome-tile` and
  `welcome-tap-blocked` all shift; CI's own refresh commit handles it. And the
  card numbers live in more places than the enum and the tests: `strings.xml`,
  `PermissionRows.kt`, `MainActivity.kt` and `WelcomeExitTest.kt` all name a
  card by number in a comment (Codex, PR #226).
  **What it does not fix**: `Skip`, `MainScreen`'s own add-tile banner and an
  install predating the flow all reach a tile another way, so the tile-tap gate
  is still what holds this line — the reorder tidies the one path through the
  flow, which is why it was not urgent.

- **Open: whether `ACTIVITY_RECOGNITION` moves a Data Safety answer** (raised under
  autopilot from PR #212; put to the maintainer 2026-09-06 and **not yet answered** —
  recorded here on their instruction to "record open questions and drive to merge").
  Phase 3's durable-motion paragraph originally said the Play Services Activity
  Recognition transition API needs "a new Data Safety answer, and a second `play`-only
  dependency". **The dependency half is simply wrong and has been corrected there** —
  the API ships in `play-services-location`, already on `play` for the Geofencing API —
  so what is left is the Data Safety answer alone. Nothing in the tree answers it now —
  Phase 3, the motion entry and that entry's own question list all defer to here — so
  **this is one unresolved policy question, argued in this record and nowhere else,
  not a disagreement to reconcile.** Keeping it in one place is deliberate: seven review
  passes on PR #212 went to copies of this argument drifting apart, one fix at a time.
  When it is answered, write the answer in each of those places; do not re-argue it there.

  What the motion entry leans toward, and what that leaning assumes: "no answer moves",
  by the reading `docs/play-store-declarations.md` already applies to `READ_CALENDAR` —
  that read is local, nothing is transmitted, so nothing is *collected* in the form's
  sense. **That reading only transfers if the recognition is likewise local**, which is
  the very fact below that nobody here has established, so the leaning is conditional and
  not evidence. What is settled is the smaller half: a motion `EndReason` would be stored
  and logged, since `ActiveSnoozeStore.markReleasing` persists it and
  `SnoozeService.onStateChanged` writes every reason to the debug log — both on the
  device, so that half moves nothing on its own.

  The fact that settles it is whether Play Services' Activity Recognition transmits
  physical-activity data off the device as part of providing the API, which is not
  answerable from anything read here and is not autopilot's to guess — a Data Safety
  answer is a §3 distribution decision (*Play policy questions are never autopilot's to
  guess*). The cost of leaving it is that the permission's real distribution cost cannot
  be assessed, which is exactly the input the durable-motion decision needs. Settle it by
  reading Play Services' own Data Safety guidance for the Activity Recognition API, then
  write the answer into both places.

- **Open: what a cheap repair for a wrong ending would actually cost** (raised under
  autopilot from PR #212; put to the maintainer 2026-09-06 alongside the above and **not
  yet answered**). The motion idea leans on a false ending being trivial to undo, and
  the obvious repair — a one-tap re-arm on the ending notification — turns out to have
  four unsettled parts rather than none:
  - **the anchor**, which `docs/PRIVACY.md` promises is erased when the snooze ends, so
    same-anchor re-arm keeps a copy past a promise users read, while re-capture keeps the
    promise but silently differs wherever they have moved;
  - **the cap state** — not just `capExpiresAt` but `bootReference` (which is what makes
    `remaining()` survive a backward clock change) and `capCeilingAt` (which keeps a later
    `+30 min` under the original ceiling) — all behind the same boundary and none
    reconstructible by re-capture, so no option offers "whatever is left" without
    retaining them or explicitly dropping those behaviors; starting a fresh cap instead
    can keep the phone quiet past the limit the user set, principle 1's failure rather
    than principle 3's;
  - **reachability**, meaning global notification access plus `CHANNEL_ENDED`
    specifically — `showEnded()` posts only there, so a silenced `snooze_active` does not
    block the repair, and `canReachTheUser()`'s three-channel aggregate is the wrong test
    here. Where the narrow test does fail, a notification action is no repair at all and
    records nothing either;
  - **which snooze it repairs**, since nothing cancels `ID_ENDED` when a new snooze arms,
    so a stale ended card can restore an old anchor and cap over a live snooze unless the
    action carries the ended snooze's identity — §4.3's calendar action already has that
    shape.

  **That list is what has been found, not all there is.** A fourth item appeared as soon
  as the third was written; a complete accounting is part of answering this question.

  Each is cheap to change now and expensive later: a retention promise cannot be quietly
  withdrawn once shipped, and a repair path users cannot reach is discovered in the
  field. The cost of leaving it open is that the argument for aggressive motion endings
  rests on a dependency whose price nobody has established. Three shapes, cheapest first: **re-capture**
  (keeps the *retention* promise and breaks the *cap* one, rather than costing nothing:
  nothing is held past the ending, but the deadline, its monotonic reference and the
  extension ceiling cannot be rebuilt, so a repaired snooze runs on a fresh cap that can
  outlast the limit the user set — and the anchor is nearly right in the case that
  matters, since the user is still in the seat, but differs silently wherever they have
  moved), **retain briefly**
  (a bounded window after an ending, a smaller change to the promise than it looks),
  **retain until replaced** (simplest to build, largest change to the promise).
  Reversible in the sense that nothing is built yet — but not reversible once shipped,
  since a retention promise is read by users and cannot be quietly withdrawn, which is
  why autopilot did not pick one. It is upstream of the motion feature: the argument for
  an aggressive trigger rests on the repair being cheap, and re-capture is only cheap
  where the user has not moved — precisely the case a false ending cannot distinguish.

- **Decided: a refused release keeps its recorded reason until the ending completes or
  is abandoned** (maintainer, 2026-09-05, "sounds fine i think"; raised under autopilot
  from Codex's third finding in the marker mechanism on PR #194). §5.8's "a marker whose
  release then fails is discarded" is reversed: a retryable refusal re-arms the cap and
  the release retry with the same reason, and the retry rewrites the marker with it, so a
  marker that outlives a refusal names the ending the app is still pursuing. Discarding it
  was itself a write that could fail, which is the double-fault the finding was about;
  keeping it deletes the "stale marker" class rather than guarding it. The two refusal-time
  clears (the service's and the no-service fallback's) and the restore-time retirement are
  gone with it; only a new arm, a completed release, or an abandoned one clears the marker.
  Recorded in `SPEC.md` §5.8 with the reason.

- **Guessed under autopilot: a location grant landing in the app pokes the running
  monitor from the main screen's permission reading** (2026-09-04), the first of the
  three options the PR #150 entry left to the maintainer.
  **Why:** the entry's own recommendation — re-granting almost always happens in the
  app — and it is the only option that closes the window rather than shortening it:
  the backstop period only bounds the wait, and an `onResume` re-check misses the
  prompt's own result. The cost it names, presence knowledge in the UI layer, is one
  service action behind the same transition read the calendar row already sends
  `ACTION_REFRESH` on.
  **The alternative** was a shorter backstop period while a grant cause stands (more
  wake-ups against `SPEC.md` §9, still up to the shortened period), or the poke from
  `onResume` only.
  **Why it is reversible:** one call site in `refreshLocation`, one service action,
  and one observation the monitor handles through a step list a test pins; the
  monitor's own latches decide what a grant can refute, so the poke can be dropped
  without leaving state behind.
  **Under review (maintainer, 2026-09-05):** asked whether a broadcast would fit
  better. Android sends a third-party app no broadcast on a grant of its own
  permission, so an in-app broadcast would be the same hop as the service intent
  with one more indirection; the only signals are the prompt's result and a
  re-read, both of which the screen's reading already feeds. What a different
  mechanism *could* add is a grant made from system Settings while the app is
  closed: the service watching its own location app-op (`AppOpsManager
  .startWatchingMode` on `OPSTR_FINE_LOCATION`, whose mode flips on a grant) for
  as long as a snooze is armed. Platform behavior that needs a device check, and
  a registration per snooze against `SPEC.md` §9 — a follow-up if Settings-side
  grants turn out to matter, not a replacement.
  **Maintainer's answer (2026-09-05):** a hook off the permission result reads
  as the more logical home for the poke than the main screen's grant reading;
  the guess stays as built since it has already merged (PR #185). Direction
  for the next change to that code: move the trigger to the permission
  request's own result callback, and keep the resume-time re-read only as the
  path for grants made outside the app.
- **Guessed under autopilot: the backstop's warm wake re-posts the ongoing card
  unconditionally** (2026-09-04), which is what closes the refused-`notify` gap (Codex,
  PR #8) and bounds the ringer-shortfall lag (Codex, PR #176) at the wake's cadence.
  **Why:** both entries name this as the honest cheap option — a wake the snooze
  already pays for, so no battery line moves — and the cold half of the same wake
  already reposts through the restore's transition, so this only makes the warm half
  match. Unconditional rather than only-when-refused because the ringer clause is
  re-read either way, and a second flag for "the last post failed" is state that can
  itself be wrong across a process boundary.
  **The alternative** was to accept the lag and say so in `SPEC.md`, or a retry alarm
  for the refused post (a wake-up per snooze against `SPEC.md` §9).
  **Why it is reversible:** one call in the warm `ACTION_CHECK_CAP` path; the card is
  `setOngoing` + `setOnlyAlertOnce` with a stable `setWhen`, so the repost neither
  alerts nor re-sorts, and dropping it restores exactly the previous behavior.

- **Guessed under autopilot: set the auto-arm battery gate at ≤0.1%/hour
  stationary and ≤0.25%/hour moving** (2026-09-03), before the A/B is run rather
  than after it.
  **Why:** the measurement is the gate on shipping auto-arm, and a criterion
  chosen once the result is known cannot fail — any number clears it (Codex,
  PR #179). The figures are read off `SPEC.md` §9 rather than picked: an armed
  4-hour `play` snooze is "well under 1%" (~0.25%/hour) and an idle geofence is
  network-location work the device already does, so a *standing* cost with
  nothing snoozed should not exceed an active snooze's, and the stationary case
  should approach zero or §6.7's duty-cycle argument has already failed.
  **The alternative** was to leave the threshold to the maintainer at results
  time, which is what this replaces.
  **Why it is reversible:** two numbers in a `TODO.md` item, on a feature that
  is deferred and has never run on a handset. Moving them *before* the run costs
  nothing; the only thing this rules out is moving them afterward.

- **Guessed under autopilot: reworded the debug log's cleanup-failure line to
  be state-neutral** (2026-08-31). It read *"Off, but some saved files couldn't
  be deleted"*; it now reads *"Some saved files couldn't be deleted"*.
  **Why:** the flag deliberately outlives the Off toggle that set it — turning
  the log back on removes no files, so the warning has to stand — and it is now
  also set at startup, where the switch may be either. The old wording asserted
  Off beside a switch that could be visibly On (Codex, PR #153).
  **The alternative** was to keep the Off-specific wording and render it only
  while disabled, which hides a true warning in the state where the user is
  most likely to be looking at the row.
  **Why it is reversible:** one string. `values-de` is deliberately *not*
  updated — the Translations rule wants the maintainer's sign-off on English
  first — so it carries the old wording and a `TODO: translate` marker until
  this is settled either way.

- **Guessed under autopilot: retire `DebugLogFiles.kt` now and accept a window
  without the on-screen cleanup-failure warning** (2026-08-30). The library reports
  a failed opt-out purge *into the log* and holds the line until one can land;
  this app reports it **on screen** as `debugLogCleanupFailed`, put there by
  Codex on PR #89 because a refused delete leaves real files on disk while the
  switch and every other signal read as if Off fully succeeded.
  **Only that one indicator is affected.** `debugLogSaveFailed` is fed by
  `lastSaveRefused = !persisted` — the *preferences* write outcome from
  `DebugLogStore.setEnabled`, not the file mirror — so it is untouched by the
  sink swap and keeps working throughout.
  **Decided:** take the library as it stands, and add a caller-visible signal to
  it afterward — `saveFailing` / `purgeFailed` plus `addStorageListener`,
  mirroring the `unacknowledgedCrash` + `addCrashListener` shape it already
  uses for the crash banner. Then rewire `debugLogCleanupFailed` onto it.
  **The alternative** was to land that library change first and keep the
  indicators unbroken throughout, at the cost of a second ordering round-trip
  through `@main`.
  **Why it is reversible, and cheap:** the library addition is purely additive,
  so nothing here has to be redone to adopt it — the indicators are rewired, not
  rebuilt. And the window costs no user anything: this app is not on Play yet
  (Phase 8), so the warnings have nobody to fail today. What the interim does
  lose is a developer's live signal on a handset that the log has stopped
  persisting; the failure is still recorded in the log itself either way.

  **What the retirement actually cost, once it landed.** Two things beyond the
  indicator above, both from the shared sink behaving differently rather than
  worse, and both recorded here rather than argued away:

  - **`lastDismissFailed` lost its source too**, for the same reason as
    `debugLogCleanupFailed`: the library's `acknowledgeCrashBanner` and
    `clearPreviousRun` report their trouble into the log rather than to the
    caller. It is rewired by the same `addStorageListener` addition. Nine tests
    asserting the two flags, and two `MainActivityLifecycleTest` cases asserting
    a screen picking their values back up after a restart, were removed with
    them — there is no signal left for them to assert. They come back with the
    listener.

    **What actually came back**, once the listener landed: three tests over the
    two flags, driven through the shared sink rather than the deleted local
    one — an Off toggle whose purge is refused, a dismissal the storage
    refuses, and a share whose handle skipped an unreadable run — plus the one
    `MainActivityLifecycleTest` case (the dismiss outcome missed while
    stopped). Fewer than the nine, deliberately: most of the removed nine
    asserted the *old* file sink's own delete and rename behavior, which is now
    the library's to test and is covered by its suite.
  **Contested by Codex on PR #153, and the deferral did not survive it.** Two
  P1s landed against exactly this entry, and the first was right in a way the
  text above understated: the opt-out persists, `MainActivity.setDebugLog`
  clears the warning, and the user is told a **privacy control** succeeded
  while `androidlog.log` may still be on disk. A `TODO.md` entry records a
  decision; it does not protect a user. A third P1 then widened the same gap
  — an unreadable crash file beside a readable ordinary run gives a handle
  covering only the ordinary run, so `omitted` reads false and a landed copy
  consumes the pin over a report that never carried the crash.

  **Resolved by taking option (1): the library grew the signal first**
  (androidlog#20, 2026-08-31). `PreviousRun.complete` says whether a handle
  covers every run still on disk, and `storageOutcomes` + `addStorageListener`
  publish the opt-out purge and crash-dismissal outcomes on the same
  contract as `unacknowledgedCrash`. All three indicators are wired to it
  here: `lastDisableCleanupFailed` (now the union of the sink's purge and
  this app's own legacy-directory migration, which the sink cannot answer
  for), `lastDismissFailed`, and `omitted`. So the window this entry
  guessed its way into never shipped. (`omitted`'s `complete` clause went on
  2026-09-30, when sharing stopped deleting; see *An oversized crash log*.)

  Two more P1s on the same review needed no library change and are fixed
  with tests: the legacy `cacheDir/debuglog` migration never retried on the
  Off toggle (`cc48be9`), and a pinned crash this app's own
  25,000-character render truncated away, consumed anyway (`6116cb1`). A P2
  on the report's heading is fixed too — the section can carry several runs
  and only one of them crashed, so it reads *Earlier runs (one ended in an
  uncaught exception)* rather than labeling every ordinary restart as the
  crash.

- **Does `androidlog` get a row on the Licenses screen?** (Codex, PR #153, and
  the same finding on clothescast#1176 before it.) `exportBundledLicenses`
  keeps only `ModuleComponentIdentifier` artifacts, and an included-build
  substitution resolved to a `ProjectComponentIdentifier`, so the shared logger
  was filtered out of both `aboutlibraries.json` files even though it is
  compiled into every APK. **Answered by the move to a published coordinate**:
  a resolved module is a `ModuleComponentIdentifier`, so both entries now
  appear on their own, with no filter to extend. The rows shipped with
  `"licenses": []`, because androidlog's POM declared no license —
  **fixed upstream in androidlog 1.0.43** (Apache-2.0, declared into both
  POMs), so this app picks it up on its next version bump and the rows render
  a real license.

  An earlier version of this entry also claimed the POM declared no *name*.
  That was wrong: it declares `<name>androidlog logging-core</name>` and the
  screen honors it, which is why the rows read as group-and-artifact beside
  neighbors like `AboutLibraries Core Library`. Nothing here is broken — it is
  a naming style question, and a one-line POM change upstream whenever it is
  wanted.

  - **An empty crash log now raises no banner.** A crash marker can land without
    the run's content ever reaching disk — process death between the two writes
    — and the library declines to raise a banner over a report with nothing in
    it. This app used to raise it and then refuse to *consume* it, which
    protected the same evidence one step later. The library's answer is the
    better one at the banner, but it is a silent case where this app previously
    said something, so it is written into `SPEC.md` §4.6 rather than left to be
    rediscovered. `DebugReport`'s own refusal to consume an omitted read is
    unchanged and still covered.

- **Deferred, from Codex on PR #151: `runCatching` in `DebugLogFiles.kt` catches
  `Error` as well as the storage exceptions it means to handle.** Raised against
  the purge's new inner guard, but it is the file's pattern rather than that one
  call site — `runCatching` appears about twenty times here, including the outer
  guard wrapping the whole worker task.
  **Why the fix as prescribed would not have worked.** Narrowing only the inner
  guard changes nothing observable: the `Error` would be caught by the outer
  `runCatching` in the same task, logged as "Rotating the debug log failed", and
  the process would continue exactly as it does now. It never reaches the
  uncaught-exception path the finding is aiming for. Achieving that intent means
  narrowing the outer guard too, which governs rotation generally and sits on the
  start path.
  **The real question, and why it is not autopilot's.** Whether a fatal `Error`
  inside the logging subsystem should kill the app to produce a crash report, or
  be contained so a broken logger never takes the product down with it. Principle
  1 pulls one way and the error-handling rule pulls the other, and the answer
  should be one pattern across the file rather than a single narrowed call site.
  Nothing is silently swallowed today either way: the purge reports through
  `onLegacyPurged`, logcat, and a line in the log itself.

- **Move this app onto `mikelward/androidlog`, the shared debug log**
  (autopilot, 2026-08-30). Landed whole: the wiring, the recording half, and
  the file handling.
  - **Done: the wiring, now a published coordinate.** `:core` takes
    `logging-core` as `api` (it is a plain Kotlin JVM module and
    `:core:verifyNoAndroid` still passes with it on the classpath — the
    library's core is Android-free by the same guard) and `:app` takes
    `logging-android`, both pinned in `gradle/libs.versions.toml` and resolved
    from the library's own `maven` branch over `raw.githubusercontent.com`.
  - **The composite build is gone, and that was the point.** It started as a
    composite with no version anywhere, so a merge in the library was in this
    app's next build. What that bought in immediacy it paid for in lockstep: a
    composite puts two AGP versions in one Gradle invocation and
    `AgpVersionCompatibilityRule` refuses to compare them, so androidlog moving
    9.3.1 → 9.3.2 broke every consumer at once (2026-08-30). A resolved AAR
    carries no `AgpVersionAttr`, so a coordinate has no such rule to break.
    Working on both together is `-PandroidlogLocal`, which restores the
    composite for that one invocation.
  - **What the coordinate deleted, beyond the breakage.** Three CI checkout
    steps and the `androidlog_sha` machinery that existed only so parallel jobs
    could not resolve `main` differently — a pinned version answers that
    outright. Also the session-start hook's clone and the `gradle-update`
    caller's `checks` override, which existed because the update job runs
    `./gradlew test` + `./gradlew lint` in a clean workspace and settings
    evaluation would have died without a checkout. That caller now declares
    `extra-repositories` and `no-cooldown-for` instead, so the weekly batch can
    see a new androidlog release at all — without it the pin would sit still
    with no failing run to say so.
  - **Done: `SnoozeDebugLog`, `LogValue.kt` and the file handling.**
    `LogValue.kt` is gone, `SnoozeDebugLog` is 74 lines delegating to the
    library, and `DebugLogFiles.kt` is down from 1,154 to the app-specific
    part — the settings gate, the preferences write, the legacy-directory
    migration, and the screen-facing outcome mirrors. The three levels here
    (`event`, `warning`, `failure`) matched the library exactly, so unlike
    clothescast there was no facade gymnastics.
  - **Legacy log files must be deleted on migration, not read** — done in
    PR #151. The reduced rendering is not retroactive, so removing them is the
    only thing that stops lines written under the old full rendering being
    readable. The library grew no API for this in the end — the old directory
    is this app's, not the sink's, so `purgeLegacyDirectory` removes it here
    before the sink is constructed. The flag recording it is set only once the
    directory is confirmed gone, so a refused delete retries at the next start,
    and on an Off toggle, instead of being marked off.

- **DECIDED: `logSummary()` keeps the times, as one `safe(...)` rendering**
  (maintainer, 2026-08-30; raised the same day). The question was what happens
  to the two renderings of `ActiveSnooze.logSummary()`, whose halves differed
  by the snooze's timestamps — `full = "snooze(started=... capAt=... mode=...
  anchor[...])"` against `mirrored = "snooze(mode=... anchor[...])"`. The
  library **renders once, reduced, at ingestion**, deliberately, so that a
  channel added later cannot widen what was already recorded; that made "full
  on device, reduced off device" no longer expressible.
  **The ruling: the times are not sensitive, and they are necessary for
  debugging.** A snooze that ended early — or never ended — cannot be
  diagnosed from `mode=` and the anchor's shape alone, and this app has no
  automatic off-device mirror at all, so the only way they ever leave the
  device is inside a report the user chose to share. So `logSummary()` returns
  a single `safe(...)` string with `startedAt` and `capExpiresAt` in it, and
  the comment that justified the split is retired with the split.
  Landed in the logger swap (PR #151).

- **Which of `Snooze` / `End snooze` shows, decided under autopilot** (2026-08-30). The item
  asked for "a real design answer, not a blind toggle" and listed three options; autopilot took
  the one the item itself flagged as safe — show `End snooze` when `snoozing` is `true` **or**
  `null`, and `Snooze` only on a confident `false`. That keeps the always-reachable guarantee
  (`SPEC.md` §7) intact, since the exit is hidden only where the record has been read and found
  empty, and it happens to yield exactly one button in every state rather than needing a
  separate rule for that.
  **The alternatives, and why not**: a single button that relabels itself by state reads well
  but makes the unknown case incoherent — it would have to pick a label before knowing which
  action it performs. Leaving both as they were is what the maintainer asked to change.
  **Cheap to reverse**: one `if` in `MainScreen.kt` plus the assertions in
  `MainScreenScreenshotTest`; no persistence, no API, and no behavior outside this screen.

- **A discard's completion is not observable, so a failed deletion cannot be
  surfaced** (Codex, PR #131, accepted in part). `FirebaseCrashlytics
  .deleteUnsentReports()` returns `void` — the internal
  `CrashlyticsCore.deleteUnsentReports()` does return a `Task<Void>`, but the
  public facade discards it — so there is nothing to await and no failure to
  show the user. What the code *can* guarantee is that the held reports are
  never sent: `reportActionProvided` is a single-shot
  `TaskCompletionSource` and `trySetResult` no-ops once completed, so
  discarding before enabling claims that decision permanently. The policy is
  worded to that guarantee ("never sent", "discarded when you turn the switch
  on") rather than to a moment by which the bytes are gone. Revisiting means
  the manual reporting flow, where `checkForUnsentReports()` does give a
  `Task` to wait on.

- **A crash captured while reporting was off is discarded on *every* off→on
  crossing, not only the very first** (autopilot, 2026-08-28). A period spent
  switched off is a period the user did not agree to, whether they had never
  answered or had answered no, so both are treated alike. The alternative —
  discarding only on a first-ever opt-in — would let a report captured during a
  deliberate opt-out be released by a later re-opt-in. Reversible: one
  condition in `CrashReporting.setEnabled`, and the cost of being wrong either
  way is at most a lost report, never a sent one.

- **The discard runs ahead of the enable, not after it** (autopilot,
  2026-08-28). A process death between the two then leaves the reports gone
  rather than sent, matching the asymmetry the off path already argues for.
  Reversible, and pinned by `turning it on discards what was captured while it
  was off, before enabling`.

- **Not done, deliberately: never *storing* pre-consent crashes.** The
  maintainer's ask was "don't send (and maybe don't store)". This discards
  them; the reporting library still writes them to disk meanwhile, because
  disabling collection does not uninstall its uncaught-exception handler. Never
  storing them means not initializing Crashlytics until consent exists — a
  startup-ordering change worth costing out on its own.

- **The debug log's type rule landed with no mirror behind it** (autopilot,
  2026-08-28). `LogValue.kt` is ported from Type Launcher and `SnoozeDebugLog`
  now takes a format string plus arguments, but nothing is sent off the device —
  only a file sink and logcat are registered. The alternative was to wait until
  a Crashlytics sink was wanted and port both together. Chose to land the rule
  first because the reverse order means a logger with no redaction is one line
  from becoming an upload channel. Reversible: deleting `LogValue.kt` and taking
  `event(message: String)` back is mechanical, and no behavior depends on it yet.

  **Since superseded on the reversibility half**: the type rule is
  `mikelward/androidlog`'s now, shared with three other apps, so reverting it
  here is no longer this app's call alone. The decision itself still stands as
  recorded.

  **What this does *not* claim: that adding the mirror is then a one-line
  change.** An earlier draft of this entry said so, and a `MirrorSink` type was
  built on that basis and then removed — a speculative off-device path with no
  consumer, whose own correctness nobody could check against a real sink. What
  the type rule buys is that the *arguments* are already classified when a
  mirror is wanted; the mirror itself still has to decide everything outside the
  arguments.

- **A mirror needs its own decision about the timestamp prefix** (Codex, PR #129,
  deferred). `render()` prefixes every entry with wall-clock local time, which no
  argument redaction touches. On device that is the sanctioned diagnostic — an
  inexact alarm landing outside a Doze window cannot be reconstructed without it.
  Off device a state-transition line's timestamp says when someone was asleep or
  in a cinema, which `AGENTS.md`'s *Privacy* rule names as the user's, so a
  mirror would have to omit or coarsen it. Nothing to do while no mirror exists;
  this is a required step of building one, not an open defect.

- **`safe`, `sensitive` and the value classes are public, not internal**
  (autopilot, 2026-08-28). Type Launcher is a single module, so `internal`
  sufficed there; here the call sites are in `:app` and the rule lives in
  `:core`, so the wrappers have to cross the boundary. `logArgumentMayLeaveDevice`
  and `formatLogMessage` stay internal. The alternative — a `:core` facade that
  re-exports them — buys nothing and adds a layer.

- **Wiring a Crashlytics sink is NOT part of this and still needs a real
  answer**, and PR #166 did not settle it. Analytics now feeds Crashlytics a
  breadcrumb trail of its *automatic* events; routing `SnoozeDebugLog` into that
  channel is a different thing entirely, and it still contradicts
  `docs/PRIVACY.md`'s promise that the debug log reaches nobody without an
  explicit share. What changes what the Data Safety declaration must say is
  putting *our own* content down that channel, which `AGENTS.md` puts with the
  maintainer whatever mode is in effect.
  Autopilot did not guess this one.

- **The sheet gate reads the snooze record without any guarantee the arm has landed**
  (2026-08-25, Codex on PR #118, declined for that change — and it corrects a claim made
  repeatedly while building it). `shouldOfferSheet` decides from `window.decorView.post`,
  on the assumption that `startService` has already queued `onStartCommand` on the same
  looper. **That assumption is wrong.** `ContextImpl.startServiceCommon` is a synchronous
  binder into `ActivityManagerService`, but the way back is `IApplicationThread`, whose
  `scheduleCreateService` / `scheduleServiceArgs` are oneway callbacks landing on a binder
  thread, which only then `sendMessage(H.SERVICE_ARGS, …)` to the main looper. Nothing
  orders that against a local `post`.
  The failure is intermittent and fails closed: the decision can run first, find no record,
  and finish — so an opted-in user occasionally gets no sheet over a snooze that armed
  correctly a moment later. Annoying, not harmful, and the same outcome as having the
  setting off.
  **The options:**
  1. **Have the service say when the arm resolved**, over an in-memory channel like the one
     `EndChoiceOutcome` already provides, and let the decision await it under a short bound.
     Correct, and the most mechanism: a new channel, a timeout, and a degraded path when the
     bound expires.
  2. **Re-read the record a second time** a frame later before giving up. Cheap, and closes
     most of the window without proving anything.
  3. **Leave it.** The sheet is off by default, the miss is silent and safe, and the snooze
     is armed either way.

  Not guessed here because option 1 is real design and the other two are admissions. Worth
  settling alongside the departure-row entry below, which needs the same post-arm signal.

  **A second way to lose the same offer** (2026-08-30, Codex on PR #152, declined there with
  this note). A configuration change *between* the accepted `arm()` and the posted read
  completing takes the offer with it: the runnable and its generation guard belong to the
  activity being destroyed, and the replacement restores no marker saying an offer was owed,
  so an opted-in user gets the default cap with no sheet. Same window as above, same failure
  shape — a miss that fails closed over a correctly armed snooze — and reached now from the
  app screen as well as the tile.
  Declined rather than fixed because the obvious fix is the mechanism this PR had just
  deleted: a "sheet owed" marker outliving the arm that asked for it. Bounding its lifetime
  makes it defensible but not safe — inside that window the *next* record from anywhere still
  satisfies it, which is the round-two bug in miniature, and the cost of getting it wrong (a
  sheet opening over a snooze this screen never armed) is worse than the cost of the gap (one
  lost refinement in a rotation measured against tens of milliseconds). Option 1 above answers
  both cleanly and neither is worth paying for on its own, so they settle together.

- [x] **A restored sheet was not bound to the snooze it was offering times for**
  (2026-08-30, Codex on PR #152, deferred there — the sixth round on this seam, and
  the point at which it stopped converging). `MainActivity.reconcileSheet` asks only
  whether *some* record still offers a choice, so a sheet left open while the activity
  is stopped survives its own snooze ending and another being armed: the old chosen
  time then applies to the new snooze. It cannot leave the phone silent — the service
  validates any chosen time against the running snooze's own floor and cap — but it
  applies a time to a snooze the user did not choose it for.
  **The fix is small and named**: `ActiveSnooze.startedAt` identifies a snooze, so save
  it in the bundle beside the offer and have `reconcileSheet` dismiss when the live
  record's `startedAt` differs from the one the sheet was seeded against. Roughly a
  bundle key, one field and one comparison, plus a test either side.
  **Deferred rather than done because the seam has stopped converging, not because the
  finding is wrong.** Six review rounds on this sheet lifecycle, each real, and three of
  them on defects the previous round's own fix introduced: the standing sheet-owed marker,
  the un-vetoable swipe dismissal, restore-into-permanent-commit, the stale restored
  sheet, restore dropping single-flight, and now this. `reconcileSheet` — round four's
  fix — is what round six is about. Patching on inside one PR is how the next round gets
  written, so this is the maintainer's call: take it as a follow-up PR, or fold it in and
  accept another round.

- [x] **A refusal settled during restore reseeded against the wrong cap**
  (2026-08-30, Codex on PR #152, deferred there — the seventh round, filed against a
  documentation-only commit, which is the clearest evidence yet that this seam is not
  converging). `MainActivity`'s `ceilingAt` reads the in-memory `activeSnooze`, and that
  field is still null while `onCreate` is restoring — it is filled a moment later by the
  record read. So if a `REFUSED` lands in the gap between the old activity's destruction
  and the restore, `restore` takes it from `EndChoiceOutcome`, the refusal path reseeds,
  and `ceilingFor(null, now)` hands back `now + DEFAULT_CAP` instead of the running
  snooze's real cap. The `+` control can then offer a time past that cap; the service
  honors anything past the cap by doing nothing and reports it applied, so the sheet
  dismisses on a change that never happened. Quietly wrong, which principle 1 ranks
  second-worst — bounded only by needing a rotation, a commit in flight, a refusal landing
  inside that gap, and a sheet that had already sat past its own floor.
  **The trampoline is not affected**: its `ceilingAt` loads the record from disk, so it
  always has the real cap. This is the cost of the app screen's warm copy.
  **Two candidate fixes**, neither obviously right, which is part of why it is deferred:
  hold the buffered refusal until the record read lands, or carry the saved offer's own
  `ceiling` — already in the bundle — into the reseed instead of asking `ceilingAt`.
  Settle it together with the `startedAt` binding above; both are about a restored sheet
  trusting state the screen has not read back yet.
  **Fixed** by giving the offer an identity: the controller records the `startedAt` of the
  snooze it was seeded against, takes its ceiling from that same record, and `reconcile`
  compares the two — dropping an offer whose snooze is gone or replaced, and reseeding one
  whose time has fallen inside the floor. The refusal path reseeds against the offer's own
  ceiling rather than asking the host for one it may not have.
  **And the same seam bites the fresh-arm path, not just restore** (Codex's eighth round,
  same PR, also filed against a documentation-only commit). `offerSheetForThisArm` gates on
  the record it just loaded and then seeds from `activeSnooze` — so an arm made while the
  warm copy is stale (the screen has not caught up with a tile arm, say) passes the gate on
  the real record and offers times against `now + DEFAULT_CAP`. Same wrong ceiling, same
  outcome: a time past the real cap, which the service reports applied and ignores.
  That makes the general statement of this whole family one line — **the ceiling must come
  from the record that passed the gate, never from the warm copy** — and the fix for this
  half is one argument: seed from `loaded.capExpiresAt`. Doing it properly means the
  controller taking the record rather than a `ceilingAt` lambda, which is a signature change
  across both hosts and is why it is not a one-liner.
  **And once more on the delayed-offer path** (Codex's ninth round, same PR, third in a row
  against a documentation-only commit). `offerSheetForThisArm` reads the record off the main
  thread and seeds on the callback, and its only staleness check is for a *newer arm*. If the
  snooze ends in between — the End button, the tile, a departure, its cap — `reconcileSheet`
  may run while no sheet exists yet, do nothing, and then the callback opens a sheet over a
  snooze that is already gone, with no later record change guaranteed to take it down.
  Same shape again: state read at one moment, acted on at another, with nothing tying the two
  together. Which is the argument for fixing this family **as one change** rather than
  case by case — the sheet needs an identity for the snooze it belongs to (`startedAt` is
  the obvious one) checked wherever it is seeded, restored or reconciled, instead of four
  separate guards each covering the path its own round happened to name.
  **A fifth path, same shape** (tenth round, fourth in a row against a documentation-only
  commit): background the screen right after tapping `Snooze` and the offer's worker finishes
  while it is stopped — nothing invalidates the pending offer on `onStop` and the callback
  does not check the lifecycle — so returning later reveals a sheet seeded at the old
  callback's clock, whose `endsAt` may have elapsed. The controller does reseed a refusal, so
  the user recovers after one refused tap rather than being stuck; the offer is still stale
  when they first see it. Add the elapsed-offer case to the same fix: whatever identity the
  sheet carries has to cover *when* it was seeded as well as *what* it was seeded against.

- [x] **`EndChoiceOutcome` held one listener while two hosts shared it**
  (2026-08-30, Codex on PR #152; fixed in the follow-up). `watch` assigned a single
  `listener` slot, which was correct while the tile trampoline was the only surface with a
  sheet. PR #152 gave the app screen one too, in the main task, while the trampoline's
  stays alive in its own `singleInstance` task — so two commits could be outstanding, the
  second watch replaced the first, one answer dismissed the wrong sheet, and the other
  landed with nobody to take it, leaving that sheet committing forever and undismissable.
  **Fixed by giving each commit a request id**: the controller mints one, it travels to the
  service on the intent and comes back with the outcome, and the channel keys both its
  listeners and its held results by it. A restored sheet resumes the request it named
  rather than whatever the channel last held.


- **Rounding drops a wall clock that only exists on the other side of a spring-forward gap**
  (2026-08-25, Codex on PR #118, declined — the fifth consecutive finding on this surface).
  `getValidOffsets` is empty for a local time inside the gap, so that neighbor contributes no
  candidate at all. In New York a 00:50 tap targets 01:50; 02:00 is invalid but normalizes to
  03:00, ten minutes from the target, while the surviving 01:30 candidate is twenty away — so
  the seed lands forty minutes out rather than about an hour. **The options:** include each
  invalid neighbor's `atZone`-normalized instant as a candidate; leave it and accept a
  short seed for one hour a year; or make the whole question moot by changing how rounding
  works at all (see the entry below). Declined here for the same reason as the `+` label
  above — it is the fifth sliver of one one-hour-a-year surface, and the rounding question
  underneath it is unanswered.

- **`+` can move the *displayed* time backward across a daylight-saving fall-back**
  (2026-08-25, Codex on PR #118, declined there — the fourth consecutive finding on this
  one surface). Stepping adds 30 minutes to the *instant*, which is right: the snooze
  genuinely ends half an hour later than before. But in a repeated hour the label follows
  the wall clock, so a sheet reading `1:30` (EDT) steps to `1:00` (EST) under a button
  that says later. **The alternative** is stepping through unambiguous local choices, or
  showing an offset or a date so the two occurrences can be told apart. Both put new copy
  on a sheet whose whole design brief is the shortest thing that still reads (`SPEC.md`
  §4.4), which makes it a product decision rather than a clamp.
  **Why it is recorded rather than fixed**: rounds 12, 17, 18 and 19 were all the same
  one-hour-a-year surface, each fix drawing a new finding one sliver over — the UTC grid,
  then the overlap offset, then the transition boundary, now the step. That is the
  non-convergence `AGENTS.md` names, and the failure here is a confusing label, not a
  snooze that ends at the wrong moment. Same category as the time-zone label staleness
  recorded above, and it wants the same answer at the same time.

- **Whether the seed should be rounded in local time at all** (2026-08-25, raised by the
  maintainer). Rounding on the user's wall clock is what makes `2:00` rather than `2:15`,
  and it is the only reason any of the daylight-saving handling exists. Rounding on the
  epoch instead would delete all of it, at the cost of permanently ragged times in zones
  whose offset is not a whole half hour — Nepal (+05:45), the Chatham Islands (+12:45),
  Eucla (+08:45); India (+05:30) is unaffected. A third option keeps local rounding but
  fixes the offset at the target instant and does plain modular arithmetic from there:
  as short as the epoch version, always lands on a local half hour since every
  transition is itself a multiple of 30 minutes, and gives up only "nearest" for one
  hour a year. **Undecided**, and it is what the entry above should be settled alongside.

- **The end-condition sheet does not follow a time-zone change while it is open**
  (2026-08-25, Codex on PR #118, declined there with this note). The sheet formats the
  chosen instant once; a zone change while it sits open leaves the row reading `14:00`
  for an instant now local-15:00. The *instant* committed is still the one the user
  picked, so the snooze ends when they meant — the label is what goes stale.
  **The alternative** was a `ACTION_TIMEZONE_CHANGED` receiver (or an `onResume`
  re-format) to re-render the row. Declined for this change: it is a new wake-up
  registration on a transient sheet that exists for the seconds after a tile tap, to
  correct a label in a case that needs the user to change zone in exactly that window.
  Reversible: re-formatting on resume is a one-line change if it ever matters, and
  `EndCondition` already holds the instant rather than a rendered string.

- **The departure row commits by changing nothing** (2026-08-25, the end-condition sheet).
  `until I leave` dismisses and leaves the snooze exactly as the tile armed it: departure
  tracking is already on and the 8-hour backstop is already the cap, so there is nothing for
  that row to set. **The alternative** was having it write something anyway — a flag, or a
  cap pinned to the backstop — so the two rows are symmetric in the record. Rejected because
  a write with no effect is a write that can fail, on the one row whose whole promise is that
  dismissing and choosing it are the same outcome (`SPEC.md` §4.4). Reversible: it is one
  callback in `TileTrampolineActivity`.
- ~~**The sheet's ceiling is derived from the clock, not read from the record**~~ —
  **reversed on the same PR** (2026-08-25, Codex on PR #118). The guess was that §6.9 barred
  the read, so the sheet clamped against `now + DEFAULT_CAP`. It doesn't: §6.9 forbids
  *waiting* on the service, and the sheet is decided in the posted block after the start is
  away, where `shouldOfferSheet` was already reading the same warmed file. The constant was
  also wrong on its own terms — a duplicate arm from a stale tile snapshot keeps the snooze
  already running, so the sheet offered an hour over one with ten minutes left and the
  service reported it applied. The ceiling is now the record's own `capExpiresAt`.

- **`until I leave` is offered on what the build tracks, not on what this snooze tracks**
  (2026-08-25, Codex on PR #118, P1 — declined for this change and left open). On `play`,
  `PRESENCE_TRACKS_DEPARTURE` is `true`, so the row is drawn; an anchor that degrades to
  duration-only (`SPEC.md` §6.5) still gets it, and choosing it then leaves the phone quiet
  to the 8-hour cap after the user has left. The degradation says so in the ongoing
  notification — but a user who has just denied the notification permission cannot see that,
  and the tile is their only surface (§4.2).
  It cannot be gated on the record: `beginArming` writes `DURATION_ONLY` on both flavors, and
  the real mode only lands up to 10 s later in `onAnchorCaptured`, while the sheet draws
  within a frame of the arm. So at the moment the row must be drawn the answer does not
  exist, and reading `snooze.mode` would drop the row from every arm including healthy ones.
  **The options, all three:**
  1. **Offer the row and correct it** when `onAnchorCaptured` lands — the sheet is still up,
     so it can redraw. Costs a row changing under the user's finger on a screen whose whole
     job is one tap.
  2. **Hold the sheet** until the anchor resolves — up to 10 s of nothing after a tap the
     user expects to be instant. Against `SPEC.md` §6.9 and the first-frame rule.
  3. **Drop the row** until the mode is knowable — honest, and it removes the feature's
     headline half on the flavor that actually has presence.

  Each trades a different principle, so none is autopilot's to guess. **This is the one open
  item on the sheet that can leave the phone quiet when the user expected it not to be.**
- **The sheet follows the notification-permission dialog rather than replacing it**
  (2026-08-25). A first-run arm now shows the permission dialog, and the sheet after the
  answer, so a tile-first user gets both. **The alternative** was skipping the sheet on the
  run that asked, so the first arm stays a single tap. Rejected because it makes the first
  snooze — the one most likely to want a time bound — the only one that can't have one.
  Reversible: one branch in the permission callback.
- ~~**The sheet ships with no off switch yet**~~ — **settled by the maintainer, 2026-08-25**:
  the sheet ships *off by default*, behind `Ask when to unsnooze` in Settings. Not a guess and
  not pending review; recorded here only because the superseded guess was.

- **The Wi-Fi recheck alarm's period is 15 minutes** (2026-08-24): a Wi-Fi-only anchor has no
  geofence, so nothing durable was watching it once Android stopped the service, and this alarm
  is what restores a reader (`SPEC.md` §6.10). 15 minutes puts the worst-case departure latency
  at about 15 + the 5-minute grace, against the 30 + 5 the backstop alone gave —
  `setAndAllowWhileIdle` tends to fire sooner than the backstop's `WorkManager` period, though the
  cadence is best-effort, not a bound (the cap stays the only hard one; Codex, PR #105). **The
  cost** is 16 extra wakeups over a 4-hour snooze
  (`SPEC.md` §9), each a service start and a network-state read, paid only by anchors with no
  usable fix. **The alternative** was leaving it at the backstop's 30 minutes for no extra
  wakeups, or going to 10 for a tighter bound and half again the wakes. Reversible: one constant.
- **The grace-restore confirmation window is 30 seconds** (`Presence.WIFI_CONFIRM`, 2026-08-24):
  when the grace alarm restores a Wi-Fi-only snooze, a due deadline defers this long for the async
  Wi-Fi callback to confirm a return before the snooze ends (`SPEC.md` §6.6). The callback for an
  already-connected network arrives in well under a second, so 30 s is generous headroom; its only
  cost is that a user who genuinely left and joined a *different* Wi-Fi waits this much longer for
  the snooze to end (fail-open, so a small over-hold, never an under-hold). **The alternative** was
  a tighter 5–10 s (less slack if the restore is slow) or reusing the §6.6 two-fix 30 s gap for
  symmetry. Reversible: one constant.
- **Consider an in-app banner (or similar Settings-surfaced cue) for a
  changed hosted privacy policy.** `docs/PRIVACY.md` now rides the docs lane
  and is never forced into release notes (2026-08-22 — see AGENTS.md
  "Commit messages" and `.github/lanes.conf`), on the reasoning that Play's
  "What's new" is a store-listing field an installed user never sees at
  update time — so a wording change there bought no real visibility anyway.
  That leaves installed users with no signal at all when the policy changes
  under them; a banner or Settings cue that detects "the hosted policy
  changed since you last saw it" would close that gap. Checked commit
  frequency across this app and its siblings: bursty during a feature's
  initial buildout, then roughly monthly or less once the app stabilizes —
  so a change-detection banner isn't worth building speculatively now.
  Worth a second look if this app (or a sibling) reaches a stage where
  policy changes carry real stakes.
- **The grace alarm is inexact** (`setAndAllowWhileIdle`, autopilot 2026-08-22): the exact
  form costs the `SCHEDULE_EXACT_ALARM` permission — a distribution question (`SPEC.md` §3)
  — and the cap already accepts the same inexactness. A deferred grace holds the snooze a
  little longer, in Doze conditions that mean the device is stationary. **The alternative**
  is asking the maintainer to take the permission. Reversible: one call site.
- **A Wi-Fi watch that fails to register reports itself as a loss** (autopilot,
  2026-08-22): the registration failing is extraordinary (`TooManyRequestsException`
  class), and the alternative — a `WIFI_ONLY` snooze looking watched while nothing
  watches — is the snooze that never ends. The cost is a snooze that ends ~5 min after a
  registration hiccup on an SSID-only anchor, the accepted direction (D7). Reversible: the
  failure branch could report a degradation instead once a cause exists for it.
- **A redacted SSID reads as not associated** (autopilot, 2026-08-22): redaction means
  location access is gone, so nothing can vouch for the association, and an unvouched
  suppressor holding a snooze quiet is what D7 forbids. Escalation settles it like any
  other. **The alternative** — treating redaction as "still associated" — keeps the quiet
  through a revocation, principle 1's direction. Reversible: one line in the tracker.
- **The backstop's period is 30 minutes, the coarse end of §6.10's 15–30 range** (autopilot,
  2026-08-22). 16 deferrable wakes over an 8-hour snooze matches §9's "handful of wakeups"
  budget line, at the cost of a ~30-minute typical staleness bound (best-effort — the period defers in
  Doze and under battery saver, `SPEC.md` §6.10) where 15 would halve it for double the wakes. **The alternative** was 15 minutes (`WorkManager`'s own floor),
  which hardware item 2's latency measurements may yet argue for. Reversible: one constant
  (`SnoozeBackstop.PERIOD_MINUTES`).
- **The backstop schedules in both flavors, not only `play`** (autopilot, 2026-08-22). The
  `direct` flavor has no fence for the probe (its poke is a no-op), but the wake's restore
  still re-arms the cap and reconciles policy access — the ride-along §9's table always
  wanted. **The alternative** was a play-only schedule, saving `direct` 16 deferrable wakes
  per 8 h at the cost of a flavor split in the service. Reversible: move the schedule call
  behind the flavor seam.
- **Arm-time capture uses the platform `LocationManager` (fused provider) in both flavors**
  (autopilot, 2026-08-22), not `FusedLocationProviderClient`. On every GMS device this app
  targets the platform fused provider is backed by the same engine, a one-shot capture is not
  where fix quality is won, and one shared class beats a second flavor seam. **The alternative**
  was a play-flavored capture through Play Services Location, which could matter if handset
  testing shows the platform provider serving stale or slow fixes at arm time. Reversible: one
  class behind one seam (`SnoozeService.beginAnchorCapture`).
- **A captured anchor arms with an explicit `DURATION_ONLY` until something watches it**
  (autopilot, 2026-08-22). `TrackingMode.from(anchor)` would claim Wi-Fi or full tracking that
  no running machinery performs — the notification would say `ends when you leave` over a snooze
  only the cap will end, which is principle 2's failure. **The alternative** was to wire the
  monitor in the same change; it was split out because the monitor's consumption (the
  duty-driven location loop) is its own review-sized slice. Reversible: one argument at one call
  site, deleted by the monitor-wiring slice.
- ~~**`ACCESS_NETWORK_STATE` is now declared**~~ — **approved by the maintainer** (2026-08-22,
  "yes to access network state"), asked per the *Play policy questions* rule with the policy
  context: a normal install-time permission, not on Play's sensitive list, no Data Safety
  impact. Declared by `:presence`'s manifest because registering the network callback the SSID
  read goes through requires it — lint caught a real `SecurityException` waiting on the first
  sideload — and pinned by `DeclaredPermissionsTest`.
- **Anchor capture seeds from the last known fix, gated to 60 s of age** (autopilot,
  2026-08-22). A tile-tap arm drops to the background within a frame of the trampoline
  finishing, and a while-in-use grant then delivers fresh fixes throttled or not at all (Codex,
  PR #71) — the synchronous cached read inside the tap's start is the one answer that cannot
  lose that race. Sixty seconds at walking pace is under 100 m, so a seed that stale can put the
  anchor most of the anchor's own 100 m radius away from where the user actually is — but the
  direction is the safe one, and that was always the load-bearing half of this argument rather
  than the arithmetic: a stale seed errs open (an anchor the user is not at reads as a departure,
  not a snooze that won't end), and it errs open harder now the radius is tighter. **The alternative** was a foreground component holding location
  access through capture, which in the `play` flavor is the §3 minefield and in `direct` is
  Phase 7's monitor anyway. Reversible: one constant, one read. What a device would settle:
  how often the seed is present and fresh in practice, and whether the live request ever
  beats the ceiling from the background.
- **The no-Wi-Fi arm waits out the full 10 s ceiling** (autopilot, 2026-08-22). Nothing
  user-visible waits on it — `Snoozing` is posted the moment the rule is on — so the cost is a
  late ARMED record, and the alternative (a shorter Wi-Fi sub-deadline) was one more constant
  and one more race to review. Reversible: one event on the pure machine.
- ~~**Report tracking *health* on every step instead of recovery *events***~~ — **done** (PR #34).
  Nine Codex rounds on #33, four of them in code written during that PR, all shared one shape: a
  recovery was a one-shot announcement, so every ordering question became "did the announcement
  survive?" Health is now a level on `PresenceUpdate`, restated on every update the way
  `LocationDuty` always was, and the controller acts on the difference between what it is told and
  what it believes. Deleted with it: `PresenceEvent.Degraded`, `TrackingRecovered`,
  `PresenceEvidence`, `PresenceState.pendingRecovery` and its deliver/preserve/invalidate rules,
  `SnoozeController.restoreTracking`, and the paired `onDegraded`/`onTrackingRestored` callbacks
  (now one `onTrackingChanged`). "Reported once, not once per bad fix" stopped being an engine rule
  and became a property of the comparison.
- **A snooze that *becomes* unverifiable now ends on the same 5-minute grace period as one that
  armed that way** (autopilot, 2026-08-13). `SPEC.md` §6.6 wrote the grace period for the anchor
  that never had a fix; the engine also starts it when a healthy snooze loses the anchor's Wi-Fi
  *and* location stops being able to place anyone. The two states are identical in the only respect
  that matters — nothing left can confirm a departure — and without this the ordinary route out of
  a building ends in silence until the duration cap. **The alternative was to leave it to the cap**,
  which is defensible on the grounds that ending on a timer discards evidence that might still
  arrive; against that, principle 1 says a snooze that ends early is a small annoyance and one that
  never ends is the product failing. Reversible in one place: the grace period is armed from a
  single branch and the constant is one value. What a device would settle: how often a real walk
  produces three unusable fixes in a row while the user has not gone anywhere.
- **A geofence exit escalates even while the phone is still associated with the anchor's SSID**
  (autopilot, 2026-08-13). D4 makes Wi-Fi association strong evidence of presence and the spec's
  table had no row for the two subsystems disagreeing. Escalating costs one location request, which
  then settles it either way; deferring to Wi-Fi would mean a real departure is missed whenever the
  phone holds a stale association or the SSID exists at both ends of a walk. Recorded in §6.3.
  Reversible: one branch, and the test that pins it names the trade. Note this is the one case
  where checking outranks the Wi-Fi suppressor in the duty cycle — otherwise the escalation would
  change the phase and ask for nothing, which is how it first shipped (Codex, PR #31).
- **Three unusable readings in a row is the threshold for calling tracking degraded** (autopilot,
  2026-08-13). One vague fix is ordinary; three at the 90-second checking rate is about four and a
  half minutes of location saying nothing. Pure tuning, and the field measurement that would settle
  it is the same recorded walk the departure test is waiting on.
- **Superseded (2026-08-29): the screenshot refresh commit now pushes with a PAT**,
  which retriggers the whole `pull_request` round naturally, so nothing dispatches any
  more. The dispatch had to go rather than merely being tidied away: it reached exactly
  one workflow, so any required check living outside `ci.yml` never reported on a
  refreshed head and the pull request would wait on it forever. `zizmor` is that check
  as soon as the ruleset lists it — the ruleset half is still pending here, so this is
  prevention and a prerequisite rather than a live fix, but clothescast, where `zizmor`
  is already required, hit exactly this on its PR #1166. The record of the dispatch fix
  it replaced is kept below.

- **The screenshot refresh commit re-triggered CI via `workflow_dispatch`**
  (Codex, PR #15; resolved in PR #43, forced by the `gate` check becoming required — a
  refreshed head with no checks would sit blocked forever, not just under-verified). A
  push made with `GITHUB_TOKEN` deliberately starts no workflow run, but a *dispatch*
  made with the same token is GitHub's documented exception, so the refresh step now
  dispatches `ci.yml` onto the branch it just pushed and fails loudly if the
  dispatch is refused. The dispatched run is a non-PR event, so `classify` sends it down
  the code lane and every heavy job runs against the refreshed head; its check runs land
  on that head SHA and satisfy the ruleset like any other. This fix was not among the
  three priced earlier because it costs none of what they cost: no secret to rotate, the
  auto-commit convention stays, and no work moves onto the PR author.
  - The trigger only works once it exists on `main` (GitHub dispatches workflows it can
    see on the default branch), so the first refresh after PR #43 merges is the first
    covered one; a refresh before then fails the job loudly rather than stranding the PR
    silently.
  - Related and now fixed: a *failed* refresh push used to warn and exit 0, which could
    leave the job green over drifted snapshots (most plausibly on a Dependabot PR, whose
    token is read-only). That path now fails the job.
  - **Same root, second symptom** (Codex, PR #15): because the job must check out the head
    *branch* to have somewhere to push, it records against the branch alone while the build
    job checks GitHub's merge ref — so a visual regression that only appears when the base
    and the PR are combined is not caught before merge. It is caught *after*: the `main`
    run records against merged code with the drift check enabled, so it goes red rather
    than landing silently. If the snapshot suite grows enough that catching it post-merge
    is expensive, the fix that doesn't fight the refresh is a verify-only pass on the merge
    ref in the `build` job (`-Proborazzi.test.verify=true`, no checkout override, no push).
  - **Third symptom, same root** (Codex, PR #15): the screenshot job runs PR-controlled
    Gradle code and then does token-bearing git work in the same job. Every git call there
    now runs with hooks, `core.fsmonitor` and credential helpers disabled, and the token is
    interpolated into the push URL rather than exported to the step — but `PATH` is still
    the build's to poison, so a planted `git` earlier on `PATH` is not covered. Only the
    split-job shape closes that: record in this job, upload the PNGs as an artifact, and
    commit/push from a second job that checks out clean and runs no build code. Cost is a
    second runner and artifact plumbing. Worth doing if this repo ever takes branches from
    people without write access, since today a same-repo branch already implies push
    rights.


Judgment calls made without an explicit answer from the maintainer. Each is reversible;
none is load-bearing yet.

- **RESOLVED — REVERSED by the maintainer, 2026-08-31: the debug log records a throwable's
  message.** The guess below was *"types and stack frames, never `getMessage()`"* (autopilot,
  2026-08-21), and it named its own reversal condition — *"reversible ... if the field shows
  types-and-frames alone leaves failures undiagnosable"*. That is what happened, from the other
  end: surveying the fleet for the shared logger showed the type and frames answer nothing on the
  paths this log exists for, and the message is routinely the whole diagnostic.

  The reversal is narrower than the guess anticipated, and does **not** take the allowlist route
  it proposed. `SPEC.md` §4.6 now holds the floor as *what Snoozemo writes* — the app still never
  puts a coordinate, a full SSID/BSSID or a place name into the log — with a thrown error's own
  message and the exit-reason description named as its single exception, on the grounds that
  Snoozemo composes neither and the log stays on the device. Codex (PR #164) was right that
  "Android composes it" understated the sources: the message belongs to whoever raised the error,
  and a refused worker submission or a failed Crashlytics call reaches the same path. **No allowlist and no scrubber**: an
  allowlist of "types known to carry no user data" is the same fails-open filter as a scrubber,
  correct only for the types it has been taught, which is the design `mikelward/androidlog` was
  extracted to replace. The original reasoning below stands as the argument that was overturned,
  and it was right about the risk — it was wrong that the risk outweighed the loss.

  The rest of the guess is unchanged and still true: Snoozemo has no sanctioned scrubber, and a
  reliable redactor for coordinates in free text does not exist. That is why the exception is
  stated plainly in `docs/PRIVACY.md` rather than papered over.

  Applies identically to all four apps on the shared logger — a per-app opt-out was considered and
  rejected as the divergence the library was extracted to end.
- **The debug-log settings row landed** (2026-08-22), resolving the 2026-08-21 entry that held it
  for copy. The description is the maintainer's own wording — **`Save snooze details to help fix
  issues`** — and the title stayed the proposed **`Debug log`**; the maintainer's message quoted
  only the one line, read here as replacing the description (autopilot guess: if the quote was
  meant as the title, it's a two-string swap). Both inherited PR #62 findings are fixed: install
  and toggle now share one FIFO worker so the setting applies in call order, and only a
  `commit()` that returned true is applied — a refused write reverts the switch to what is
  actually stored. The failed-save line under the row landed with the approved
  **`Couldn't save this setting`** (maintainer, 2026-08-22), completing the row's failure
  surface. Codex's PR #68 round added two refinements: the store restores its process-local
  value when `commit()` fails (the map is updated before the disk write it reports on), and
  the screen follows the store through `DebugLogStore.observe` with reads held off while a
  tap's write is still on the worker.
- **`Couldn't end the snooze — trying again` has its own notification id rather than sharing the
  one-shot failure id** (autopilot, 2026-08-21). The deferred PR #8 finding said "cancel
  `ID_FAILURE` on the successful-release path", but that id is shared by every one-shot — and an
  ending that loses policy access posts its explanation on it moments before completing, so the
  literal fix would cancel the one actionable message the user is owed. The card is the app's only
  one-shot that a later event *retires* rather than replaces, which is the same argument that gave
  the stuck-rule card `ID_STUCK`. Cost: a stale `Couldn't snooze` and a `trying again` card can now
  coexist in the shade briefly, where the shared id would have replaced one with the other.
  Reversible — collapse the id back and accept the blanket cancel.

- **A refused end no longer settles for the snooze's own cap when that cap is hours away.**
  `ensureCapAfterRefusedEnd` used to re-arm the cap and stop. That is right on an *expired*
  record — the wake-up is already due, so it retries the release within moments — and wrong
  on a live one: an `End now` refused an hour into an eight-hour snooze left the phone quiet
  for the remaining seven, with the app having stopped trying and said nothing. The cap is
  still restored either way; the ladder now continues unless the cap is what ends this.
  Reversible by restoring the unconditional early return. Costs one 30 s retry alarm and, on
  hand-off, the `Couldn't end the snooze — trying again` card on a path that previously said
  nothing — which is the honest message, since it now really is trying.

- **Every hand-off in the release subsystem drops the end reason, and each one had to be
  re-attached by hand.** Codex found the same defect four times in this PR — the in-process
  retry, the no-service hand-off, the service hand-off, and the durable retry alarm — because
  each crosses a boundary that carries no context of its own: a delayed callback, an
  `Intent`, a `PendingIntent`. All four are fixed, but the *shape* is the finding: a fifth
  boundary added later will drop it again, silently, and the symptom is only ever a wrong
  word in a notification the user sees once. Worth considering a single carrier — the reason
  bundled with the identity, threaded as one value — rather than a parameter each site
  remembers to pass. Left as-is for now because that is a wider change than this PR, and
  every current site is covered.

- **`SnoozeService` is `open` and builds its DND controller through an overridable factory,
  purely so tests can make the platform refuse.** Every branch of the release escalation is
  reached only on a refused zen write, which no device or emulator produces on demand, so
  without this the whole of §7.1's performing half is unreachable by any test — which is how
  five defects in it reached review rather than a red build. Production overrides nothing.
  The alternative is moving the performers' remaining decisions into `:core`, which is
  bigger and probably the better end state; this is the cheap version and is reversible by
  deleting the factory. Recorded in `SPEC.md` §11 with the reasoning.
  - Still *not* covered: the failed-arm unwind (zen write lands, `save` fails), which needs
    a store that can be told to refuse — the next seam if that path grows another bug.

- **`DESIGN.md` renamed to `SPEC.md`** rather than keeping both. The sibling repos split
  product/architecture decisions (`SPEC.md`) from the plan (`TODO.md`), and the design doc
  was already the former; keeping two overlapping documents is how they drift apart.
  Alternative: leave `DESIGN.md` in place and write a thin `SPEC.md` beside it. Reversible
  with `git mv` — the history follows the rename.
- **Milestones moved out of the spec into this file** (as Phases 1–8, letters preserved),
  along with the hardware-verification list. Same reason: the spec says what and why, the
  plan says when. Reversible.
- **No CI workflow in the scaffold PR.** A workflow calling `./gradlew` with no Gradle
  project would be red on arrival and would train everyone to ignore a red check.
  Alternative: land a no-op workflow now and fill it in. It lands with the Gradle skeleton
  instead. *(Landed in the following PR, once there was a project to build.)*

Guessed while building the scaffold (autopilot, 2026-08-11):

- **`:core` is a plain Kotlin JVM module, not an Android library.** It is the strongest
  reading of "a seam that keeps the core buildable and testable on its own" — the Android
  SDK is not on its classpath, so the boundary can't erode by accident. Alternative: an
  Android library module, which would allow `Context` in later. Reversible by swapping the
  plugin; the cost of reversing grows only if domain code starts depending on Android.
- **Toolchain versions pinned to match the sibling repos** — AGP 9.2.0, Kotlin 2.2.20,
  Gradle 9.4.1, Compose BOM 2026.05.01, JDK 17 target. Lint notes AGP 9.3.1 exists;
  matching Simmo is worth more than being current until there is a reason. Reversible.
- **CI trimmed to build + `:core:test` + test + lint.** No screenshot job (nothing to
  record) and no deploy job (no signing, no Play track). Both are already on the phase list.
- **`.debug` application-ID suffix, and no R8 anywhere yet.** The sibling repos' CI-vs-local
  suffix split and R8-in-CI both exist to protect a shipping build; neither is meaningful
  before Phase 6, and adding them now would be config nobody has tested. Reversible.
- **A placeholder launcher icon** (a plain `Z` vector on a dark background) and a framework
  XML theme, so `assembleDebug` produces something installable. The real mark is a Phase 2
  design item under `SPEC.md` §4.2's 24 dp single-color constraint.
- **One placeholder user-facing string** (`Not built yet — see TODO.md`) on the placeholder
  screen. It is the only copy in the app and it will be deleted, so it did not go through
  the usual propose-copy-in-chat step.
- **`PresenceMonitor` defined in `:core`, not `:presence`** (Codex, PR #3). `SPEC.md` §11's
  tree put the interface in `:presence`, which cannot work: the controller takes one by
  injection while `:presence` depends on `:core` for `Anchor`, so the contract has to sit
  with its consumer or the modules form a cycle. The spec now says so, and the same shape
  applies to the DND interface in Phase 1. Reversible only by merging the modules, so worth
  a second opinion if the layering is ever reconsidered.

Guessed while unifying the refused-release ladder (autopilot, 2026-08-12):

- **The ladder's rung order is the spec's, so three call sites changed behavior.** `SPEC.md` §7.1
  says the durable obligation is written first, always. `releaseRecordlessRule` and the no-service
  `releaseDirectly` both armed their alarm first and stored the obligation only once the in-process
  rung was reached, so a refused alarm followed by a teardown left nothing written down about a rule
  that may still be on. They now store first. Alternative: keep each site's order and make the
  decision take an ordering parameter — which is the duplication back in a new shape. Reversible,
  but reversing it re-opens the bug.
- **`ensureCapAfterRefusedEnd` and `rescheduleIfUnfinished` now walk the whole ladder.** They used to
  stop at one alarm attempt and a message; they now get the in-process retry and the user's exit like
  every other path. Strictly more successors behind a refused release, at the cost of holding the
  service up longer in the rare case. Reversible by giving those two sites a shorter ladder.
- **The give-up makes one further alarm attempt when the stuck-rule card will not post.** Previously
  only the recordless path did this. It costs one wake-up, and only where nothing at all has landed —
  no obligation, no alarm, no card. Reversible by dropping `MAX_ALARM_ATTEMPTS` to 1.
- **`Couldn't end the snooze — trying again` is now posted only where a record exists.** The message
  names a snooze, and the recordless path has none to name; that path's honest message is the
  stuck-rule card, which it already gets. Reversible — one condition.
- **`rescheduleIfUnfinished` asks for the identified release-retry alarm instead of a plain cap
  check.** Both work there, since the record really is expired; the identified one carries the
  instruction rather than re-deriving it and cannot act on a snooze armed since. Reversible.
- **`tellTheUser` was deleted rather than honored.** It was threaded through both escalations and
  read by neither — the give-up posted the card regardless, as its own comment said. Not a judgment
  call so much as a finding, recorded here because deleting a parameter looks like one.

Guessed while building the tile and cap (autopilot, 2026-08-12):

- [x] **Resolved 2026-08-12 — the missing "the arm failed and DND may still be on" copy.**
  The last-resort branch of the refused-arm path used to log and stop, because the only
  string that fit said `Couldn't end the snooze — trying again`, which contradicted the
  `Couldn't snooze` already on screen and promised a retry that had just failed to schedule.
  The maintainer approved `Do Not Disturb may still be on` / `Snoozemo couldn't turn it
  off.` with `Unsnooze` and `Dismiss` actions, so both give-up paths now say the true thing and
  offer the
  exit. The debug screen's `failure_could_not_end` reuse is unchanged and still accurate
  there, since that path really is retrying.
- **`Already at the 24-hour limit` → `Already at the time limit`.** The old copy named a
  number that stopped being true when `+30 min`'s ceiling was corrected from 24 h to the
  8-hour default (Codex, PR #8 — `SPEC.md` §7 says `+30 min` may not push past the
  backstop). Dropping the number keeps it true whatever a place's cap turns out to be,
  rather than swapping in `8-hour` and having to change it again when per-place caps land.
  Alternative: state the actual ceiling. Reversible — one string, no locales yet, and it is
  in the wording pass the maintainer already has open.

Guessed while making the clock change survive a reboot (autopilot, 2026-08-12):

- **A record with no stored offset now ends on a clock change instead of being restated.**
  Codex asked for this on PR #14, and the reasoning holds on its own: such a record is read
  against wall time alone, wall time is what just moved, and nothing can recover by how much
  — so restating it stamps a moved reading with a frame it was never measured in, and the
  24 h ceiling only catches shifts far larger than the ones a user actually makes. The
  outcome without it is *no worse than before* (the deadline written is the one already
  there), so this is a genuine judgment call rather than a bug fix: it trades a snooze that
  ends early for one whose bound nobody can read. Principle 1 settles it that way, and it
  matches the boot receiver's answer when it cannot restate its own offset. Only records
  written before the offset existed can reach it — the app is unreleased, so in practice
  none — and reversing it is one branch in `ClockChange`.
- **The clock change is performed through the running service, which starts one if the
  process is gone.** That is a service start, a rule re-assertion and an alarm re-arm on
  every `TIME_SET` that changes anything, where the receiver alone would have written one
  preferences record. Taken because the alternative leaves the controller's copy stale for
  `+30 min` to write back — a repair undone by the button beside it. The cost is bounded by
  how rarely a clock is actually set, and the same start already happens on the expired
  path. Reversible by having the receiver write the record and merely notify the service.
- **A persistent `DebugLogging.install()` failure used to leave `crashPending` at its
  compile-time `false` forever** (PR #89, 2026-08-23) — **resolved, option (a) taken.** It was
  the fourth finding on the "a failed check collapses into a confirmed negative" pattern
  (rounds 28, 30 ×2), and was first deferred here as a design question between (a) retrying
  `install()` itself so the missing-`sink` state can heal and (b) a genuine tri-state
  `crashPending`. (a) turned out to be small: `install()` was already idempotent (it returns
  early once `sink` is set), so the only missing piece was a context to retry with. `install()`
  now caches the application context synchronously, and both crash-pin reads call a
  `reinstallIfNeeded()` before giving up — a transient installation failure heals on the next
  read, and a permanent one still reports honestly rather than claiming a confirmed absence.
  `resetForTest()` clears the cached context alongside the sink, so the pre-install tests still
  pin the genuine "never installed" state. (b) stays unbuilt and unneeded: with the retry in
  place there is no longer a state the UI has to render as "can't tell".
## Keeping the phone alive: the options ledger

Everything considered for "how does Snoozemo stay able to end a snooze", with why each was or was
not taken, and **what would make us revisit it**. Written down because the same menu keeps coming
back around, and the reasoning is expensive to reconstruct (`SPEC.md` §3.3, §3.6, §8.4).

The decision as of 2026-08-12 is **build nothing extra**: the duration cap alone is the floor, and
Phase 3's wake-up sources give the rest for free.

| Option | Cost | Status | Revisit when |
|---|---|---|---|
| **Duration cap alarm** (`setAndAllowWhileIdle`) | One alarm per snooze. No permission, no review | **Built.** The floor everything else sits on | Never remove. If a change makes the cap depend on a service, that change is wrong |
| **`WorkManager` periodic backstop**, 30 min while armed | Deferrable and batched — the cheap kind of periodic | **Built** (`SPEC.md` §6.10). Exists for geofence reliability; the policy-access check rides along free — each wake restores the service, whose reconcile-on-every-wake covers it | Confirmed: the wake's restore runs the service's platform reconcile, so policy access is re-read each wake |
| **Geofence exit + Wi-Fi loss callbacks** | Event-driven, ~free | **Planned, Phase 3.** The primary and secondary sources | — |
| **Foreground service** (`specialUse`) | Cheapest at runtime — no wakeups at all — but a Play review | **No, and scoped: not on Play, not for v1.** A permission is not spent on revocation handling. `direct` has one anyway from Phase 7 | Core functionality genuinely requires it. The case to build is in `SPEC.md` §3.3 |
| **Self-rescheduling `setAndAllowWhileIdle` chain** | The expensive periodic form: punches through Doze, ~32 wakeups per 8 h snooze, puts a floor under §6.7's duty cycle | **No.** Duplicates the `WorkManager` backstop at higher cost | Only if something genuinely needs to beat Doze, which policy-access reconciliation does not |
| **Manifest-registered policy-access receiver** | Free if it worked | **No.** `ACTION_NOTIFICATION_POLICY_ACCESS_GRANTED_CHANGED` is not on the implicit-broadcast exemption list | A future platform version exempts it |
| **`READ_PHONE_STATE`** to catch an incoming call as a wake-up | A permission, and a sensitive one | **No** (maintainer leans no, 2026-08-12). The benefit arrives passively anyway: a call ends Doze, which flushes our deferred alarms and jobs without us listening for anything | Only if measurement shows Doze deferral is materially hurting, *and* nothing cheaper fixes it. Expect the answer to stay no |
| **Accept the gap** | Free | **Taken**, for the policy-access watch specifically — it fails safe (`SPEC.md` §8.2, §8.4) | If revocation ever stops deleting the rule, this becomes principle 1 and must be re-taken |

Two structural rules fall out of the above and constrain future work: the **cap never depends on a
process staying alive**, and the **release obligation never lives only in memory** — alarm first,
in-process second (`SPEC.md` §8.1).

## Crashlytics' legacy persisted override on the first upgraded launch (PR #166)

**For the maintainer.** A real window, narrower than it first looks, and closing
it fully costs more than this PR should spend.

**The mechanism** (Codex, PR #166, P1): Crashlytics persists its own collection
override, and that override outranks the manifest's `false` — this file's own KDoc
says so, from PR #113. An install upgrading from the switch-only build with *Crash
reports* on therefore carries a persisted `true`, and Firebase's `ContentProvider`
initializes before `install()`'s worker re-applies `collectionPermitted()`. So on the
first upgraded launch there is a window in which Crashlytics may upload a queued
report before the new gate takes effect.

**What is NOT exposed, and it is the part that matters**: Analytics. `origin/main`'s
reporter contains no Analytics call at all, so no install has a persisted Analytics
override, and the manifest default governs it absolutely. The new data category this
PR introduces cannot leak through this window.

**What IS exposed**: a crash report, from a user who had explicitly switched *Crash
reports* on. That is the data they had already agreed to send, continuing to send for
one startup window until this build re-reads consent and stops it. It is a consent
model changing under them, not a category they never agreed to.

**Closing it fully would take one of:**

- **Clear Crashlytics' persisted override before Firebase initializes** — only
  `Application.attachBaseContext` runs earlier than the provider, and it would mean
  writing to another SDK's private `SharedPreferences` by undocumented file and key
  name. Fragile against any Crashlytics update, and a silent failure if the names
  change.
- **Stage the migration in an earlier release** — ship a build that clears the
  override, then ship the consent card. Correct, and it costs a release cycle.
- **Accept it**, on the reasoning above, and say so.

Not blocking the PR on its own reading: the window predates this change for crash
reports and cannot reach Analytics. Worth deciding before a wide rollout rather than
before merge.

## Flaky: `ProcessExitReasonsTest` and `MainActivityLifecycleTest` — fixed (2026-09-05)

**This section said "still unfixed (PR #166)" for five days after the fix landed.** The
root cause, the fix, and the three wrong diagnoses that preceded them are in the Phase 6
checklist item *`ProcessExitReasonsTest`'s drain times out under full-suite load*, which
was checked off on 2026-09-05 while this heading was left saying the opposite. Kept as one
account there rather than two here — which is exactly why this one is a pointer now and not
a second copy.

The short version: six `ProcessExitReasonsTest` cases and one `MainActivityLifecycleTest`
case failed together at a flat ~10.03 s under full-suite load and passed in isolation —
one wedged worker, two victims, not two flakes. A `SharedPreferences` `commit()` on the
debug log's worker overlapped a test's own write to the same file, so it took the
platform's `QueuedWork` branch; Robolectric's per-test reset drops that queue, and the
worker was parked on a latch nothing would open for the rest of the JVM. `DebugLogStore`
now serializes its writes, which keeps every commit on the inline path.

**The mechanism was never specific to that store, and four more had it.**
`CrashReportingStore`, `EndSheetStore`, `FontSizeStore` and `:dnd`'s `SnoozeRingerStore`
are the same shape — a long-lived FIFO worker writing one preferences file that another
thread can write too — and none was covered by a lock living in a fifth store's companion
object. The lock itself is `PreferenceWriteLock` in `:core`, the one module every other
one already depends on; `:app`'s four reach it through `SerializedPreferences`, which owns
the preferences so a store cannot commit around the lock by not knowing it exists, and
`SnoozeRingerStore` names it directly because `:dnd` cannot see `:app`. The rule that
falls out of it: **a preference store whose writes reach a background worker is written
under `PreferenceWriteLock`**.

**The survey that found the first three missed the last one**, because it grepped `app`,
`core` and `presence` and not `dnd` or `tile` (Codex, PR #246). The full list of
preferences files is what that grep should have been: `:app`'s nine, `:dnd`'s three,
`:presence`'s two, `:tile`'s two, plus Crashlytics' and the measurement SDK's own.

**And the unit is the operation, not the commit** (Codex, PR #246). Every one of these
writes reads the old value, commits the new one, and puts the old one back when that commit
is refused. Serializing only the commits leaves the rollback in its own critical section,
so two threads interleave as *read, write (refused), [another thread writes and is told it
stuck], roll back* — the second caller's setting lost the instant it was made, with a
success returned for it. `SerializedPreferences.write { }` is that scope; the reentrant put
methods inside it are what let a store read as it did before.

**The rest are unconverted, and the criterion is overlap, not caution.** The remaining
preference stores — `:app`'s `ActiveSnoozeStore`, `WelcomeStore`, the three prompt stores,
`PlayUpdateStore` and `PendingFailureStore`; `:dnd`'s `PrefsZenRuleIdStore` and
`RingerLoanStore`; `:presence`'s `CapabilityLossStore` and `GraceDeadlineStore`; and
`:tile`'s two — are written from the caller's own thread, so no commit can overlap another
and there is nothing to serialize. `ActiveSnoozeStore` and `WelcomeStore` do use a
background thread, but for `warm()`, which only reads, and `TilePresenceStore` writes with
`apply()`, which never parks on the latch at all. Convert one when it gains a second
*writer*: `PreferenceWriteLock` is in `:core`, so every module can reach it.

## Analytics turns on a Crashlytics breadcrumb channel — accepted (PR #166)

**Decided by the maintainer, 2026-08-31: accept it, and correct every statement that said
otherwise.** Recorded here because the reason the §12 floor holds changed, and a later reader
needs the argument rather than only its conclusion.

**What is true**, confirmed against Firebase's own docs rather than taken from the review:
*"Crashlytics automatically gets breadcrumb logs if your app uses the Firebase SDK for Google
Analytics."* The trail is populated by the SDK's automatic `screen_view` event, plus any custom
events and their parameters. It needs Analytics in the app, Analytics enabled in the Firebase
project, and Data sharing for Analytics enabled in the console.

**What it broke.** The claim was repeated all over the repo, and one instance was a rule rather
than a document: `AGENTS.md`'s *Privacy* section, where the no-breadcrumb property was given as
the *reason* the floor holds; `SPEC.md` §12; `docs/crashlytics.md`; `CrashReporter.kt`'s KDoc;
`docs/play-store-declarations.md`'s *no Location* argument; and two entries here. Codex found
them in rounds rather than at once, because the phrase wraps across lines and a line-based
`grep` misses it — sweep the whitespace-normalized text, not the lines. The last two were literally true as worded — *Snoozemo* attaches none, the SDK integration
does — which is what made them misleading rather than harmlessly imprecise. All four are
corrected, and `docs/PRIVACY.md` now tells the user the crash report carries a short trail of the
automatic events from just before the crash, and that this is Google's behavior rather than
Snoozemo's choice.

**The floor still holds, on a weaker footing.** Snoozemo logs no custom events, so what rides
the trail is the SDK's automatic events — none carrying a coordinate, an SSID/BSSID, or a
user-typed place name — and `screen_view` names the single activity every install has. The
guarantee is now *nothing that goes down the channel is forbidden* rather than *there is no
channel*.

**The standing constraint that falls out of it**, and the reason this entry stays after the
decision: **a custom Analytics event is a decision, not a detail.** Its parameters would reach
crash reports as well as Analytics, so one has to be checked against §12's floor where it is
written — never assumed safe because the reporter attaches nothing itself. `AGENTS.md` says so
now too.

**Rejected alternatives**, with what each would have cost: suppressing the trail by leaving Data
sharing for Analytics off in the Firebase console — keeps every original statement true with no
code change, but it is an operator setting nothing in this repo enforces or can test, so it
could be flipped later with nothing going red; and dropping Analytics from Snoozemo, which keeps
the strong form of the guarantee at the cost of the feature.

## Approximate location IS declared — decided (PR #166)

**Decided by the maintainer, 2026-09-01: declare it.** Recorded with the argument, because the
leaning an hour earlier was the opposite and a later reader needs to know what moved it.

**The finding** (Codex, PR #166, P1): `docs/PRIVACY.md` says plainly that Google derives a
coarse country from the network address an Analytics request arrives on, while
`docs/play-store-declarations.md` instructed "Declare **no** Location" and the Settings row
said "No location is included." (both since changed — see below).

**What is true about the app, and did not change:** Snoozemo transmits no location. No
coordinate, no SSID, no place name reaches any off-device channel; §12's floor is intact and
enforced by there being no call site. Nothing the geofence, the SSID read or a location fix
produces is sent anywhere.

**What decided it was Google's own documentation**, which this entry originally did not cite.
Android's *Declare your app's data use* lists, under **Location**, an app that "derives location
information from an IP address or access point name" — the exact mechanism — and states that if
a third-party SDK in the app collects user data, that must be reflected in the form. It draws
**no distinction between data the app collects and data a processor derives**, which is the
distinction the "no" answer rested on. The maintainer's first leaning was no; shown that text,
the answer became yes.

**What it costs, taken deliberately:** the store listing gains a Location row on an app whose
pitch is that location never leaves the phone — the most likely thing a privacy-minded
installer reads, and the least accurate impression they could take from it.
`docs/PRIVACY.md` is where that difference is explained rather than left for them to
reconcile. Declared **optional**, which is accurate: it follows the consent card, so a user who
never answers produces no request for a country to be derived from.

**Rejected:** leaving it undeclared and relying on the app collecting no location — it matched
what the app does and what the listing says, and it ran against Google's stated guidance, which
is a Data Safety rejection risk on a submission rather than an argument won.

**Not established, and worth ten minutes before the next submission:** GA4's per-region
*granular location and device data collection* controls (Admin → Data collection). Turning them
off everywhere would make "no location" true rather than argued — but they appear to govern
*granular* location (city, region, device detail) with country-level derivation surviving them,
so they probably do not reach this. If they do, the declaration could go back to no.

**The Settings copy: dropped** (maintainer, 2026-09-01). The row's description said "No
location is included." — true of what Snoozemo sends, but about to sit next to a listing
declaring Approximate location, so it invited exactly the reconciliation the paragraph above
describes, in the one place with no room to explain it. The row now reads "Send crash details
and anonymous usage stats so bugs get fixed." and stops there; `docs/PRIVACY.md` is where the
difference between what the app sends and what the store row says is worked through. Simpler
copy was the maintainer's reason, and it happens to remove the claim that would have needed a
footnote.

## Main screen: the status block (maintainer, 2026-09-05) — built

Built: `headlineSmall`, centered, one row (`Snoozing until you leave`) wherever
the measured width allows and the title-over-condition split where it does not.
`SPEC.md` §4.2 carries the decision. Still owed a look on a real handset at the
largest font and display size, which is where the split actually fires — the
recorded screenshots only show the default size.

## Main screen: the departure readout (maintainer, 2026-09-06) — built

Built: under a `FULL`-mode snooze, `200 m away ±22 m · 23 m to go` (or
`... · confirming` once a fix has cleared the band), taken from the engine's own
step rather than re-derived. The `±` is the combined uncertainty the test
thresholds — both endpoints' accuracies, not just the current fix's. `SPEC.md` §4.2 carries the decision, §12 the privacy argument, and
`docs/PRIVACY.md` the user-facing sentence. The radius it measures against came
in from 150 m to 100 m at the same time (`SPEC.md` §6.6, `DefaultRadiusTest`).
What is left open:

- [x] **Honor the system's units.** Done: `LocaleData.getMeasurementSystem`
      picks meters or feet, and the value is formatted with its unit into a
      single placeholder, so one pair of sentences covers both.
- [x] **Is whole-unit rounding right, in either system?** **No — answered by
      PR #244**, which put every form on a step drawn from the fix's own
      uncertainty. The entry below is kept as the reasoning that led there.
      Every form used to round to
      whole units, which is what the meters-only version shipped with rather
      than a decision anyone made. None of them is meaningful below a fix's own
      accuracy — ±10 m is a *good* reading — so `656 ft away ±73 ft · 74 ft to go`
      (`MainScreenScreenshotTest`, a 10 m fix against a 20 m anchor) claims a
      precision nothing behind it has, and does so beside a `±` that says
      outright it does not have it.

      Charging the anchor made that line self-contradicting in a way worth
      fixing whatever is decided about the step: the `±` and the meters-to-go
      are **the same 22.36 m** here, and they render three feet apart because
      `uncertainty` rounds to nearest (73) while `toGo` ceils (74). Each
      rounding is right on its own — a `±` that rounded up would overstate the
      vagueness, and a to-go that rounded down would say you had arrived a
      step early — so the collision is an argument for a coarser step rather
      than for changing either rule: at 25 ft both read 75. A coarser step in
      both would read more honestly; it wants a handset before choosing, since
      it trades honesty against looking like the number has stopped moving.

      The collision it describes is resolved by the coarser step, exactly as
      predicted: the `±` is now printed *as* the step, and a to-go below one
      step reads `< 25 ft` rather than a number three feet away from it. What
      it flagged as still owed — the handset check that the number does not
      look frozen — is real and stands, under *Hardware verification*.
- [ ] **Does a visible threshold imply a settable one?** (maintainer, 2026-09-06:
      "maybe it implies we need to add a distance threshold or something".) Showing
      how far there is left to go invites the next question — *why that far?* — and
      the answer today is a fixed 100 m radius plus a 50 m band with no way to
      change either. Three shapes, unpicked: leave it fixed and let the readout be
      the explanation; expose the radius per place once saved places exist
      (`ActiveSnooze.radiusM` already anticipates a per-place override); or offer
      one coarse choice at arm time. Wants a real handset first — whether 100 m
      feels right is not a thing to decide from a screenshot. Going much *below*
      it is not a constant change at all: `STILL_HERE` needs
      `distance + uncertainty <= radius`, where the uncertainty is both
      endpoints' accuracies in quadrature — so at 50 m, against a 20 m anchor,
      any fix vaguer than ~46 m could never confirm presence even standing on
      the anchor, and balanced-power fixes are routinely 20–60 m: the degraded
      mode would become the normal one. Charging the anchor too makes this
      worse in a way a fix-only reading hid, and adds a floor of its own — an
      anchor captured vaguer than the radius can never confirm presence at any
      distance, however sharp the fix. A smaller radius needs a different
      presence signal (the anchor's Wi-Fi association, already captured)
      rather than a smaller number.
- [ ] **Still owed a device.** Whether a number that moves every 90 s reads as
      informative or as fidgety, and whether the line survives the largest font
      size beside the countdown.
- [ ] **The readout is a cache kept valid by invalidation, and that shape drew
      three rounds of review findings** (Codex, PR #210). `DepartureObservations`
      is a process-wide value whose validity depends on state held elsewhere —
      the tracking mode, whether a release is in flight, whether the snooze is
      over — so every one of those has to remember to clear it. Codex found
      four separate places that forgot: a real ending (`RELEASED`, not `IDLE`),
      a mode drop, a fix arriving while the mode was *already* degraded, and a
      refused release leaving a resolved fix reading `confirming`. Each was
      fixed where it was found; the shape was not.
      The design that deletes the class rather than the instance is to make
      validity travel *with* the value instead of being maintained around it:
      publish a record carrying the mode and the verdict it was measured under,
      and have the screen render only what that record says about itself. Then
      nothing needs clearing anywhere, and the next piece of state nobody
      thought of cannot desynchronize it. Deferred rather than done in #210 at
      the maintainer's instruction to keep that PR to what merging needed; it is
      a design change and the call is the maintainer's.
      A fifth instance came in the round after (Codex, PR #210, again): when two
      platform callbacks leave `feedLock` in fix-then-non-fix order and reach
      `publish` reversed, the newer non-fix advances `publishedSequence` and the
      older fix's reading is dropped with it. Declined there rather than fixed —
      the cost is a *missed* update, not a wrong one (the screen keeps a reading
      that is still valid and still fresh), and the suggested remedy, carrying
      the observation forward in `PublishedLevels`, adds another field to the
      cache this entry is about and would need invalidation rules of its own.
      The record-carrying design deletes it for free, because the reading would
      ride with the update instead of being reconstructed from published levels.

## Ending on motion, for the cinema and the meeting room (maintainer, 2026-09-06) — undecided

The case location cannot serve. Indoors there is no usable fix, the venue's
Wi-Fi is one you would not join, and the user is stationary by definition — so
neither of the two presence signals this app has says anything. And the intent
is not geographic anyway: "quiet until this film ends" is about sitting through
a thing, not about a radius. Motion is a much closer proxy for that than
distance.

The maintainer raised it directly ("my initial thinking was cinema and meeting
room, end snooze after any significant motion") and it is **undecided** — this
entry is the thinking, not a plan.

### The three situations, and which are separable

| what happens | signal | should it end? | separable? |
|---|---|---|---|
| Shifting in the seat, standing to let someone past | a burst, seconds, back in the seat | no | **yes** — by duration |
| Trip to the toilet and back | sustained walking, out and back | no, but it will | **no** |
| Actually leaving | sustained walking, out | yes | — |

**The stand-up case is filterable and the toilet trip is not**, and the reason
is worth stating because it does not yield to tuning: getting up and walking out
to the toilet is the *same* signal as getting up and walking out to go home —
same steps, same duration, same direction. What separates them is whether you
come back, which is information that only exists later. Any threshold that
catches leaving catches the toilet trip too.

### What makes an aggressive trigger acceptable

Ending wrongly is the safe direction (D7, fail open) — a phone that rings when
it could have stayed quiet, against one that stays silent through something that
mattered. But "safe" is not "free": a snooze that ends every time the user
stretches is deleted, not tolerated. The maintainer's own condition is the
answer: **filter what is filterable, and be loud about what is not.**

- [ ] **A cheap repair for a wrong ending — shape undecided.** The argument for
      an aggressive trigger rests entirely on a false ending being trivial to
      undo, so *something* has to make it trivial. The obvious candidate is a
      one-tap action on the ending notification (`Still here — snooze again`),
      and it is **separable and independently valuable**: it repairs every
      fail-open ending, not just a motion one — two poor fixes passing §6.6's
      confirmation, or a Wi-Fi-only anchor whose router outage outlasted the
      5-minute grace period (§6.3). **Not** a brief Wi-Fi drop: D4 makes Wi-Fi
      loss an escalation hint and never an ending on its own — "Anchor SSID
      lost → escalate to `CHECKING`, do not end" — and on a Wi-Fi-only anchor a
      prompt reassociation cancels the grace period (Codex, PR #212). Worth
      building and living with *first*, since it would also show how often
      endings are wrong today, before deciding whether motion is worth adding.

      **It is a prerequisite, not a designed feature, and these are the parts
      found so far — the list is not exhaustive, and enumerating it completely
      is part of answering the question rather than something this entry
      does** (Codex, PR #212, over four passes; a fourth item appeared as soon
      as the third was written, which is the evidence for that caveat):
      - **The anchor.** `docs/PRIVACY.md` promises the anchor — coordinates,
        SSID, BSSID, place name — is "erased when the snooze ends", and that
        there is no history of past places or networks. Re-arming on the *same*
        anchor keeps a copy past that boundary, so the doc changes before the
        action can. Re-capturing instead keeps the promise but is a different
        behavior wherever the user has moved, and silently so.
      - **The cap state, which is the dangerous part — and it is more than one
        value.** The same table puts "when its time limit runs out" behind the
        same boundary, and no option that only recovers the anchor can
        reconstruct it — re-capture included. Nor is the deadline alone enough
        (Codex, PR #212): `remaining()` needs `bootReference` to survive a
        backward wall-clock change, and `extendedCap()` needs `capCeilingAt` to
        keep a later `+30 min` under the original ceiling. Reconstructing from
        `capExpiresAt` alone loses both defenses, each in the direction of the
        phone staying quiet longer than it should. So "whatever is left of the
        cap" is not available to *any* shape that does not retain the whole cap
        state — or that does not explicitly drop the affected behaviors from a
        repaired snooze and say so. Silently starting a fresh cap
        instead can keep the phone quiet past the limit the user set, which is
        principle 1's failure rather than principle 3's. Either every option
        retains the deadline, or the ones that cannot must drop the
        remaining-cap promise and say what they are offering instead.
      - **Reachability, but narrower than `canReachTheUser()`.** That helper
        aggregates all three channels, while `showEnded()` posts on
        `CHANNEL_ENDED` alone — so the question for this action is the global
        notification permission plus that one channel, not the aggregate
        (Codex, PR #212). A user with `snooze_active` silenced still gets the
        repair. Where the narrower test *does* fail, a notification action is
        no repair path at all, and the "it would show how often endings are
        wrong" argument does not hold for those users either, since nothing
        records a tap that cannot happen. So either the repair has a second
        surface (in-app, or the tile) or an aggressive trigger is gated on a
        reachable ended channel specifically.
      - **Which snooze it repairs.** `showEnded()` posts `ID_ENDED` with only
        `setAutoCancel(true)`, and nothing cancels that id when a new snooze
        arms — so an ended card can still be sitting in the shade after the
        user has armed a fresh snooze from the tile. A repair tapped then would
        restore an old anchor and cap over a live one. The action has to carry
        the ended snooze's identity and no-op once a newer snooze exists, the
        same shape as §4.3's calendar action, which "carries the snooze it was
        offered for" and whose service "declines a claim that no longer
        matches".

      Until those are answered this is a dependency with an unknown cost, not a
      cheap fix to lean on — which is the honest state of the argument for
      motion endings generally.
- [ ] **Sustained motion, not any motion.** Letting someone past is a few
      seconds; walking out of a cinema is thirty or more before the door. The
      duration is the discriminator.

      **This is a different proposal from the `until I move` fallback the spec
      already carries, and the difference is the whole point** (Codex, PR
      #212). §6.10's fallback table defines that one as instant
      `TYPE_SIGNIFICANT_MOTION` and accepts the consequence outright — "standing
      up ends it. Genuinely useful for *quiet while I'm sitting here*, which is
      a real and different intent" — and §4.4's row says the same. That is a
      coherent feature; it is just not the cinema, where standing to let someone
      past is exactly the ending the maintainer wants avoided. So the two answer
      different intents and a future implementer could reasonably build either.
      **Whether sustained motion supersedes the instant fallback, or ships
      beside it as a second option, is the maintainer's call** — and if it
      supersedes, `SPEC.md` §4.4 and §6.10 change with it, reasoning included
      (`AGENTS.md`: a decision that changed belongs in `SPEC.md` with its
      reason). Nothing here changes the spec; the entry only records that the
      two exist and differ.

### The sensor, and what it costs

- `TYPE_SIGNIFICANT_MOTION` is a one-shot hardware trigger: **no permission**,
  near-zero power, already wired here as §6.7's duty-cycle escalation input
  (`MotionTrigger`) — not one of §6.10's three wake-up sources — where it
  currently means "go ask location" rather than "end".
- It cannot measure duration — it only says something happened. So the obvious
  shape is a **chain**: significant motion fires → subscribe to the
  accelerometer for ~30 s → sustained? end : re-arm the one-shot and go back to
  sleep. **That chain does not work on `play`, and the reason is the platform,
  not the power budget** — see the next section. It is written down here
  because it is the shape anyone reaches for first, and because it is fine on a
  flavor that has a foreground service.
- `ACTIVITY_RECOGNITION` would give cleaner walking detection, and costs a
  runtime permission. It is a distribution decision (§3) on that alone — a
  runtime prompt and a new line on the store listing's permission list.
  **Whether it also moves a Data Safety answer is the open question recorded
  under *Decisions needing review*, and the argument lives there rather than
  here.** This bullet restated it twice and drifted from it twice (Codex,
  PR #212) — first claiming nothing derived from it is stored or logged, then
  asserting the recognition is on-device, which is the exact fact that question
  says nobody has established. One copy of an unsettled argument is enough.
  What belongs here is only what this feature adds to it: whatever Play
  Services does with the recognition itself, Snoozemo would store and log
  something motion-derived, because a motion `EndReason` is persisted by
  `ActiveSnoozeStore.markReleasing` and written to the on-by-default debug log
  by `SnoozeService.onStateChanged` (`SPEC.md` §4.6) — both on the device.
  Not obviously worth the prompt if a windowed accelerometer read would do —
  except that on `play` the accelerometer read is the thing that doesn't work,
  which makes this the *cheaper* of the two options there rather than the
  dearer one.

### The background-sensor restriction, which decides most of this

Android 9 limits what an app in the background receives, and the wording is
wider than the accelerometer:

> Sensors that use the continuous reporting mode, such as accelerometers and
> gyroscopes, don't receive events. Sensors that use the on-change or one-shot
> reporting modes don't receive events.
>
> If your app needs to detect sensor events on devices running Android 9, use a
> foreground service.
>
> — `developer.android.com/about/versions/pie/android-9.0-changes-all`

**This was written when no service in the `play` build called `startForeground`,
and that changed on 2026-09-08** (PR #230, `SPEC.md` D2): a snooze that is
actually watching now holds a `location` foreground service, which is this
restriction's own documented remedy. The rest of this section is therefore about
the cases where it is *not* held — a `DURATION_ONLY` snooze, or one whose
`startForeground` the platform refused — plus `direct` until Phase 7. Where it
*is* held, the app is not a background app and both bullets below stop applying;
`SPEC.md` §6.8 carries the split. During a snooze there is no activity either —
the phone is in a pocket, in a cinema, which is the entire scenario. So in those
remaining cases `play` is *background* in exactly this sense, and two things
follow:

- **The 30-second accelerometer window cannot happen.** Continuous sensors are
  named explicitly. The chain above is therefore a `direct`/Phase 7 shape, or
  it needs a foreground service on `play` — which is the §3 distribution
  decision this whole flavor split exists to avoid, and not one to take for a
  convenience feature.
- **The one-shot is named too, and that bears on shipped code — but narrowly.**
  The restriction covers one-shot reporting mode in the same sentence, and
  `TYPE_SIGNIFICANT_MOTION` is one-shot. `MotionTrigger` is live on `play`
  today, armed whenever duty drops to `SANITY`, to escalate the sanity poll
  when the user starts moving (`GeofencePresenceMonitor`).

  **Two things keep that from being "the source is dead", and both were
  already written down** (Codex, PR #212, pointing at Phase 3's own record).
  First, motion is a **§6.7 duty-cycle input, not a §6.10 wake-up source** —
  Phase 3 says outright that `TYPE_SIGNIFICANT_MOTION` "is *not* a fourth
  wake-up source", and the three that are (geofence exit, Wi-Fi loss, the
  backstop) are untouched by any of this. The confirmation design is not
  degraded. Second, the trigger's reach on `play` is already known to be
  small: `requestTriggerSensor` is in-process with no `PendingIntent` form, so
  it is armed for roughly the minute after each wake rather than for the
  snooze — Phase 3 calls that "a real but narrow win" and the commit subject
  was rewritten to stop promising more.

  **But the plan does not get to rely on that minute either** (Codex, PR #212,
  third pass on this same mechanism — so this is a conclusion about the
  write-up, not another patch to it). Whether the restriction bites *inside*
  the window turns on the process's importance *when the trigger actually fires*,
  which is later than the wake that armed it. A geofence broadcast reaches
  foreground importance while `onReceive` runs (`ProcessExitReasonsTest`), but the
  user moves afterwards, by which point only the started service is left and that
  is background — and neither the Android 9 page nor anything else read here
  settles the case outright. The decisive point is that **a handset
  cannot settle it either**: a device that delivered the event would be showing
  undocumented leniency, not a supported guarantee, so a positive result would
  license nothing. Planning on a window no document promises is how the app
  ends up believing in an escalation that supported devices are not required
  to deliver.

  So: **treat the trigger as unavailable for background `play` snoozes.** Not
  "it is dead" — that overstates what is known — but "nothing is built or
  measured on the assumption that it fires". The cost is the same either way
  and it is small: escalation falls back to the 30-minute backstop, exactly as
  it did before the trigger landed, and §6.10's three sources are untouched.
  **That conclusion is normative, so it is recorded in `SPEC.md` §6.7** (Codex,
  PR #212) — the section defined the escalation for both flavors and
  distinguished only devices without the sensor, which would have left an
  implementer or a QA pass counting an escalation that cannot fire.

  **This retires Phase 3's "real but narrow win" as a claim to rely on.** That
  paragraph was written from the in-process lifetime of `requestTriggerSensor`
  and did not consider the background-sensor restriction at all, so the window
  it describes is unverified rather than established. Left in place as the
  record of what was reasoned then; annotated there, not rewritten here.

- **None of which touches `direct`, on a device that has the sensor.** Phase 7's
  `ForegroundPresenceMonitor` is foreground-service-backed, which is exactly the
  remedy the platform names, so the background-delivery restriction lifts and
  both the one-shot and the accelerometer window become available — Phase 3 says
  as much: the trigger "as written works as §6.7 intends" once a foreground
  service keeps the process resident. A "no" on `play` narrows this entry to one
  flavor; it does not end it.

  **But a foreground service removes a restriction, not a hardware gap** (Codex,
  PR #212). `TYPE_SIGNIFICANT_MOTION` is optional, and
  `PlatformMotionTrigger.arm()` already returns null when
  `getDefaultSensor` does — the sensorless path the existing plan records. So a
  motion end condition can never be the only way out on any flavor: it is
  offered where the sensor exists and falls back to duration-only where it does
  not, said plainly to the user (principle 2), the same shape as every other
  degradation in this app.
### What the platform actually promises, and what it does not

The one-shot's *intent* is already closer to what this feature wants than a raw
accelerometer threshold would be. The motion-sensors guide defines it as:

> The significant motion sensor triggers an event each time significant motion
> is detected and then it disables itself. A significant motion is a motion
> that might lead to a change in the user's location; for example walking,
> biking, or sitting in a moving car.

So the platform is already aiming at "the user has probably gone somewhere",
not "the phone moved". Re-arming is explicit — `requestTriggerSensor` after
every firing — which is what makes it near-free, and what any chain built on it
returns to when a window turns out not to be sustained.

None of which survives the background restriction above if that restriction
bites: an intent the sensor is never given the chance to act on is worth
nothing. Read this section as what the sensor *means* when it fires, not as
evidence that it will.

Where to read further, in order of authority:

- `Sensor.TYPE_SIGNIFICANT_MOTION` and `TriggerEventListener` — the API contract.
- **`source.android.com/docs/core/interaction/sensors/sensor-types#significant_motion`**
  is the one that matters: the normative definition device makers implement
  against. Not reachable from the Claude Code web sandbox (the request returns
  nothing, unlike `developer.android.com`), so read it from a real machine.
- The CDD §7.3, for what a device that ships the sensor is *required* to do.

**The threshold is the OEM's, not Android's**, and that is the load-bearing
caveat for this whole entry. The documentation defines the intent; each
vendor's implementation decides what counts as significant. So "does standing
to let someone past trip it?" is not answerable from any document — it is a
per-device question, and it is precisely why the accelerometer window exists
rather than trusting the one-shot to mean "left the room". Any evaluation of
this feature starts with firing it on a real handset, in a seat, and watching
what sets it off.

### What it is not a substitute for

- **A meeting room often has a better answer, but not always.** The ongoing
  notification's third action (§4.3 — the notification, not §4.4's
  end-condition sheet) offers the next meeting's end time, which is more
  precisely what the user means than any sensor reading. But §4.3 makes it
  **"absent, never disabled, and never a promise"**: no calendar permission,
  no meeting, or nothing inside the cap, and the card carries its usual two
  actions and says nothing. And where `POST_NOTIFICATIONS` is denied the card
  is not there at all.

  So motion's scope is not just the cinema (Codex, PR #212). It is **any
  sitting-through case the calendar cannot cover** — which includes the
  meeting room for a user who declined calendar access, whose meeting was
  never in a calendar, or who is in one that overran its entry. Scoping this
  idea to "the cinema, where there is no calendar entry" quietly wrote the
  maintainer's own stated use case out of it.
- **A duration chosen at arm time** is the other honest answer for a film, and
  it already exists. Motion competes with "2h", not with location.

### Open questions

- **Settled, not open: the trigger is not something to plan on for background
  `play` snoozes.** Three review passes went round this, and the resolution is
  that no document promises the window and no handset can license relying on
  it. Item 2a characterizes what actually happens; the plan proceeds as though
  the trigger does not fire. §6.10's three sources are untouched, and `direct`
  is unaffected where the sensor exists.
- **Does `ACTIVITY_RECOGNITION` move a Data Safety answer?** Nowhere in this
  tree answers it, and nowhere should until Play Services' own guidance is
  read — **open with the maintainer since 2026-09-06**, argued once under
  *Decisions needing review* and nowhere else. It decides whether the durable
  `PendingIntent` option is cheap or expensive, so it gates the alternative to
  the sensor entirely.
- Does it end a snooze or *escalate* to a location check, as motion does today?
  Ending directly is the whole point in a venue where location has nothing to
  say — but it means one signal, unconfirmed, ends a snooze, which is a break
  from §6.6's confirmation discipline everywhere else.
- **What does the ending say it was?** `EndReason` has `DEPARTURE`,
  `DURATION_CAP`, `MANUAL`, `DND_TURNED_OFF` and `LOST_CAPABILITY`, and no
  motion case — so a motion ending would have to borrow one, and `DEPARTURE`
  would tell a user who stood up to let someone past that they *left*.
  `LOST_CAPABILITY` is the near miss and still wrong: it means Snoozemo could
  no longer verify where the user is, whereas a motion ending is a positive
  reading acted on. That is principle 2's failure
  wearing the right-looking label, and it undercuts this entry's own argument,
  which leans on the ending being explicable. A motion feature needs its own
  reason and its own ended-notification copy before it can keep that promise
  (Codex, PR #212) — and copy waits on the maintainer either way
  (`AGENTS.md`, *Translations*).
- Is it a per-snooze end condition the user picks (§4.4's sheet), or a global
  behavior? A cinema and a walk in a park want opposite answers.
- Thirty seconds is a guess. It wants a handset in an actual cinema.

## The rule-status broadcast read the wrong extra — fixed (PR #242)

- [x] **`SnoozeService`'s rule-status receiver read `NotificationManager.EXTRA_AUTOMATIC_RULE_ID`,
  but `ACTION_AUTOMATIC_ZEN_RULE_STATUS_CHANGED` carries `EXTRA_AUTOMATIC_ZEN_RULE_ID`.** Two
  near-identically-named constants with different values: `android.app.extra.AUTOMATIC_RULE_ID`
  (API 29, an optional extra on the `ACTION_AUTOMATIC_ZEN_RULE` *configuration* intent) versus
  `android.app.extra.AUTOMATIC_ZEN_RULE_ID` (API 30, the extra this broadcast carries).
  Fixed in PR #242.

  `ruleId` was null on every delivery, so `RuleOwnership.isOurs` returned false on its first
  line, `ours` could never be true, and `ZenRuleStatusChange.resolve` never reached an action —
  **the entire §5.8 broadcast path was unreachable in the field.** What that cost was not the
  stale-broadcast veto, which guards a path that could not run, but the path itself: a rule the
  user disabled or deleted under a running snooze went unnoticed, and the snooze ran to its cap
  believing it was enforcing a rule the platform had stopped honoring — the failure the
  receiver's own registration comment says it exists to prevent.

  Nothing tested the wiring, which is why a swapped constant survived. `RuleStatusReceiverTest`
  is the guard now, and it goes through a real broadcast rather than around one: on the old
  constant it reports `rule status: DISABLED rule=unnamed … → None`. It covers all three
  answers — ours, another app's, and a broadcast naming none — because a receiver that
  hard-coded "ours" would pass the first alone. `RefusingZen.ownsRule` had to be made honest
  first: it answered `true` unconditionally, so no test built on it could fail for the one bug
  ownership can have.

  The same near-name pair took `MainActivity.openFilters` on the Settings side (Codex, PR #88).

  **Still owed: a handset check.** This turns on a path that has never run in the field.
  Disable Snoozemo's rule in Settings under a running snooze and confirm the snooze ends
  rather than lingering. Tracked under *Hardware verification*.

## Choosing an end time can end the snooze — fixed (PR #243)

- [x] **`ACTION_SET_CAP` was treated as a restore, so refining a live snooze reads the rule back
  and can end it as `DND_TURNED_OFF`.** `onStartCommand` reads `ruleActivation` on every start
  that is not an arm or an explicit ending; `SET_CAP` falls to that `else` branch. So choosing
  an end time on a snooze that is *running*, in a live process, with its state already in
  memory, asks the platform whether Do Not Disturb is still on — and an `INACTIVE` answer, for
  any reason including racing an arm that has only just completed, is read as the user having
  reached the switch. That matches the device report ("I snooze now, then tap until 10:30 …
  but it ended the snooze now") in a way the broadcast path never could, since that path was
  dead until PR #242.

  **Demonstrated before it was fixed: `RestoreReadDiagnosticTest`.** A running snooze (armed *and*
  past `ARMING`) plus a `SET_CAP` start plus an `INACTIVE` reading produces
  `restore read: start=SET_CAP rule=INACTIVE record=ARMED verdict=DND_TURNED_OFF`. The record's
  lifecycle is load-bearing and was nearly missed: `endingFor` refuses to classify an `ARMING`
  record at all, so a fixture left in that state reports "nothing to do" for every activation
  and would have passed while proving nothing. That case is now the *cold wake-up* case, where
  the read is still right; the held-snooze case is what the fix changed.

  A second thing the test had to get right: the fake follows the platform in remembering that
  a restore drove the rule on, so an `INACTIVE` set before the restore is overwritten by it.
  The reading has to be armed *after* the snooze is held, or the test passes because the
  reading was benign rather than because the read was skipped.

  **Not any of the three rapid-toggle mechanisms** (fix the veto / inert buttons / an operation
  queue). Those address two user operations racing; this is one user operation triggering a
  state read that should not apply to it.

  **Not simply adding `SET_CAP` to the not-restoring list**, which is why the fix reads the
  way it does. `restoring` also decides `restoreIfNeeded()` versus `adoptIfNeeded()`, and a
  `SET_CAP` after process death does need the restore — skipping the read there would let a
  stale record re-assert the rule over a phone the user deliberately un-silenced. So the
  condition is about the *snooze*, not the action: `controller.active != null &&
  ruleStatusReceiverRegistered`, which is the exact negation of the two gaps the read is
  justified by (registration can be refused; the process only lives between wake-ups). The
  receiver half is not decoration — a process whose registration was refused is awake and
  blind, and the read is then the only thing that can notice. `RestoreReadDiagnosticTest`
  covers all three: a held snooze skips, a cold wake-up still reads, and a held snooze whose
  registration was refused reads anyway.

  **Why #242 went first.** The claim "the broadcast would have told us" was false while the
  receiver read the wrong extra, so narrowing the read before that landed would have opened a
  hole rather than closed one.

  **Still owed: the device capture.** What the fix closes is a path proven reachable by test,
  not one proven to have fired on the handset. The report it matches ("I snooze now, then tap
  until 10:30 … but it ended the snooze now") is still unexplained *by evidence* — a capture on
  versionCode 493 or higher, where both this and #242's logging ship, is what settles it.
  Tracked under *Hardware verification*.

## Arming can end its own snooze — measuring the ringer write (device capture, 2026-09-10)

> **Settled 2026-09-11, and the write was the cause.** A second capture (Pixel 10 Pro, API 37)
> carried two arms, both `before=ACTIVE after=INACTIVE setterCalls=1 outcome=VIBRATE` — the
> "strongest single arm" shape below, twice, cleanly — and the control that assigns the split by
> hand turned out to be cheaper than the vibrate run this entry planned: with the ceiling set to
> `Ring`, which imposes nothing and never writes the ringer, the snooze held. A slow rule is
> cleared, since its slowness would not care what the ceiling was set to.
>
> The mechanism is documented rather than inferred: `AudioManager.setRingerMode` is the external
> ringer path, and Notification Policy Access *permits* rather than exempts an adjustment that
> toggles Do Not Disturb. The volume panel's bell / vibrate control leaves an active Do Not
> Disturb alone because it is the system's internal path, which no app can reach. The fix is the
> order — ceiling first, rule second (`SPEC.md` §5.9) — and the instrumentation described below
> was retired with it. Everything under this heading is kept as the reasoning that got there,
> not as live work; items 6a and the `Silent`-ceiling P1 carry what is still open.

- [x] **A snooze reported as "tapping snooze did nothing", about two attempts in ten.** The tile
  goes back to `Snooze here` a second or two after the tap, with the phone never quieted. The
  capture says what happens; what it does not settle is *why*, and this entry is the experiment
  that will.

  In a single arm: the rule write is accepted, the ringer moves to the chosen ceiling, and
  roughly twenty milliseconds later the activation broadcast arrives with the rule's own state
  reading back as **inactive** — followed at once by a deactivation. The app reads that exactly
  as designed (the user turned Do Not Disturb off) and ends the snooze as `DND_TURNED_OFF`.

  **The correlation is strong and the causation is not established.** Across two builds, eleven
  arms: the six that recorded nothing to take for the ceiling all survived; five wrote the
  ceiling and four of those died this way. The survivors fit the mechanism rather than
  contradicting it — when the rule really is in effect the platform has already lowered the
  ringer, so the ceiling finds nothing to take and writes nothing. But "every arm that wrote
  died" and "every arm that died had written" are both consistent with a third thing making the
  rule slow to take effect *and* leaving the ringer high, with our write an innocent bystander.

  **So this measures before it changes anything.** The arm now reads the rule's state
  immediately before and immediately after the ringer write and records both on one line:
  `ringer: rule around the ceiling write — before=… after=…`. Three readings, and they are not
  ambiguous:

  **Every one of these is an observation, not a verdict** (Codex, PR #251). Each is a single arm,
  and a transition that arrives asynchronously can land in any window by coincidence — which is
  what `took=` is for. The repair is chosen from the two-run comparison below, never from one line.

  - `before=ACTIVE after=INACTIVE setterCalls=1` — the strongest single arm there is: the rule
    went down across a window that contained our write. Worth more the shorter `took=` is, and
    still not separable, on one arm, from an unrelated transition landing there.
  - `before=ACTIVE after=INACTIVE setterCalls=0` — the rule moved across a window with no mode
    change of any kind in it, so the platform does do this unprompted. That weakens the suspicion.
    It does not clear the write, which could still contribute on the arms that have one.
  - `before=INACTIVE after=INACTIVE` — the rule was never in effect and the write changed
    nothing. The cause is elsewhere — most likely in whatever is making a freshly-written rule
    take effect late, if at all.
  - `before=ACTIVE after=ACTIVE` — **neither healthy nor a clear** (Codex, PR #251). The pair
    catches a *synchronous* knock-down and nothing else, and the failure under investigation is
    asynchronous: in the capture the deactivation arrived about twenty milliseconds after the
    write, as a broadcast. A dying arm therefore reads `after=ACTIVE` too, so reading it as
    healthy would clear the write on nearly every arm. It says only that the rule had not moved
    yet.

  **So the per-arm `setterCalls` is the load-bearing half, and the pair is a bonus.** An
  `after=ACTIVE` arm is judged by the lines that follow it in the same capture — the rule-status
  broadcast, and the `DND_TURNED_OFF` ending if it comes. That is the table this investigation
  started from, whose write column was inferred by hand; the line makes that column authoritative
  per arm. Where the knock-down *is* synchronous the pair settles it outright.

  **The write/no-write split inside one capture is not a control, and no accuracy fixes that**
  (Codex, PR #251). Whether an arm writes is decided by `currentMode()`, and a rule that is
  working has already lowered the ringer — so the rival explanation, a fresh rule slow to take
  effect, *causes both* the death and the write. Every dying arm then carries a setter call with
  the setter innocent, which is the table this investigation started from and exactly why it
  proved nothing. Measuring that column accurately does not make it independently assigned, so a
  tally over one capture cannot convict.

  **The assignment has to come from the protocol, and 6a's two runs are it.** The tester fixes
  the ringer's starting mode before arming — audible, and every arm writes; already on vibrate,
  and none does — a split chosen by hand and therefore independent of what the rule is doing. The
  hypotheses part there: if our write knocks the rule down, the deaths sit in the audible run and
  the vibrate run is clean; if a fresh rule is simply slow, its slowness does not care what the
  ringer started at and both runs die alike. **Comparing the two runs is the experiment.** The
  arms inside one run supply the observations above — none of them conclusive on its own, as that
  list says — and nothing more.

  **The arm is a counted setter call, never an inferred one** (Codex, PR #251, twice). The
  outcome cannot answer it in either direction: a refusal happens both before the setter and
  after one whose read-back disagreed, and — worse — a single call can hand an earlier loan back,
  setter and all, and then report `Untouched` because the new ceiling had nothing to take. That
  second case would clear a write that happened, which is the one error this experiment cannot
  survive. So `AudioRingerController` counts every attempt on the platform setter and the line
  reports the delta across the window; `outcome=` stays beside it as context only. It counts
  **started and finished separately**, because one number cannot say whether a setter is running
  right now: a count bumped before the assignment can be sampled, descheduled, and only then reach
  the setter, landing the write inside a window whose samples already carried it. A window with a
  write in flight at either edge reads `+inflight` and is dropped; only an exact `setterCalls=0`
  with no marker is a control.

  **The count is a bound, not a number** (Codex, PR #251). It is sampled twice at each edge — once
  against the write, once outside the two rule reads — and reported as a range when the two
  disagree, which is what a setter running in a gap at an edge looks like. Four samples on an
  unsynchronized timeline cannot give a point, and moving a single pair only ever trades one gap
  for the other: inside the reads a stray write goes uncounted and a guilty one reads as a
  control; outside them it is counted and an innocent one reads as a conviction. Read only a bare
  number; `setterCalls=0..1` and `setterCalls=1+inflight` are both "this window cannot be called".

  **The two arms are not the same length, so the line records it** (Codex, PR #251). A write also
  persists the loan, checks the fixed-volume policy and reads the mode back, so its interval is the
  longer one, and a longer interval is likelier to contain a transition that was coming anyway.
  `took=` in microseconds makes that a thing the capture can rule out: if the deactivations sit
  with `outcome=<mode>` while the durations are comparable across both arms, duration is not the
  explanation. If they are not comparable, say so rather than reading the correlation.

  **`took=` spans both reads, not the write between them** (Codex, PR #251). Read it as the window
  in which a transition could have landed unseen — which closes when the second read returns, so a
  slow binder query on that read lengthens it exactly as a slow write does. Timed around the write
  alone it under-reported the very samples this instruction then reads as short, and short is the
  cue to rule timing out and convict the write.

  **The control is what makes the pair attributable rather than merely suggestive** (Codex, PR
  #251). An interval that contains a write also contains time, and this failure already involves
  activations and deactivations arriving asynchronously — so a rule that moves across the write is
  evidence and not proof until the no-write arms are read beside it. They come free, because the
  ceiling does not always write: a phone already at or below it is left alone. Read both, and read
  the counts, not one line.

  **The observer effect is real and small, and it biases the safe way.** The first read sits
  between the rule write and the ringer write, delaying the ringer by about a binder
  round-trip. That makes the failure *less* likely to reproduce, not more — so a capture that
  still shows the failure is strong evidence, and one that does not is weak evidence of a fix.
  Worth knowing before reading a run of ten as clean.

  **If the write is convicted, deferring is not the only repair, and the maintainer would rather
  not defer** (2026-09-10). Deferring avoids the write inside the window, at the cost of a
  long-lived intermediate state that took four review rounds to make safe (PR #250). Two cheaper
  shapes to weigh first, both of which keep the arm path as it is:

  - **Re-assert the rule after the ringer write.** If the write knocks `STATE_TRUE` back down,
    setting it again immediately afterwards repairs it rather than avoiding it — one extra rule
    write on a path that has just made one, and no new state anywhere. It would show up in the
    log as a second write with `after=ACTIVE` following it. What it cannot fix is a platform that
    keeps knocking the rule down for as long as the ringer is moving.
  - **Take the ringer before the rule instead of after.** The ordering exists so that a refused
    arm has taken nothing to give back (`SPEC.md` §5.9), which is a real property — but it is
    about failure handling, not about the race, and it may be cheaper to pay for that differently
    than to defer.

  Neither is worth designing until the reading says the write is guilty at all.

  **Owed: a capture.** Arm ten times with the ringer audible, on the versionCode this lands as
  or higher, and read the new line on every arm — including the ones that hold. Tracked under
  *Hardware verification*.

## Coverage gap: the trampoline's refused-start recovery (PR #238)

- [x] **Nothing tests `recoverFromRefusedStart`, and nothing can today.** It is what runs
  when `startService` refuses the tap — the branch that shows `Couldn't snooze` /
  `Couldn't extend` / `Couldn't set the end`, and for `ACTION_END` and
  `ACTION_RELEASE_STUCK` releases the snooze inline through `releaseDirectly`. That last
  one is the user's exit taken without a service behind it, which makes it the branch
  least affordable to have wrong and the only one with no coverage.

  The obstacle is the platform: Robolectric's shadow accepts every `startService`, so the
  refusal cannot be produced from a test, exactly as it accepts every `startForeground`.
  `SnoozeService.enterForeground` is the precedent for the answer — a narrow overridable
  seam, injected by `TestSnoozeService` in `ReleaseHarness.kt`, added because "the
  production path cannot be driven to do off a device". The trampoline wants the same: an
  overridable start, and a test subclass that refuses it.

  **Covered** by `TileTrampolineRefusedStartTest`, without the production seam: a test-only
  `ContextImpl` shadow throws from `startService` the way a refused background start does,
  so the real activity runs every recovery branch. `End now` and the stuck-rule release
  end the snooze; `+30 min`, a chosen end time, `Still here` and an arm each post their own
  failure card, and a refused arm keeps its reason for a later notification grant. The
  welcome flow's fallback arm (`armFromTileWithRecovery`) shares the arm branch and is not
  separately driven: reaching it also needs the app launch refused.

  Not taken in PR #238, which found the gap while fixing a log-ordering bug in this same
  block (the tap line landed *below* the `no-service release` it caused, because recovery
  ran first). Adding a production seam to assert statement order was disproportionate to
  that fix. The seam is worth having for the recovery branch's own behavior, which is a
  bigger and better-motivated piece of work than the ordering that surfaced it.

## Deferred review findings (Codex, PR #261)

- [ ] **`Until I leave`'s card claims more than the engine does under `FULL`** (Codex, PR
  #261; **wording kept as written**, maintainer, 2026-09-11). The card reads "Ends when you
  leave the current Wi-Fi and area" whenever the snooze has both signals. Under `FULL` the
  Wi-Fi is not an end condition at all, so the sentence is broader than the mechanism in
  both directions — it implies you must leave both, and it implies leaving the network
  counts on its own.

  Verified, twice over:

  - `Presence.escalate` takes a fix on a geofence exit **even while the anchor SSID is
    associated** ("the two subsystems disagreeing is exactly when a fix is worth taking"),
    and `DepartureVerdict.DEPARTED -> departed(accepted, anchor)` neither clears nor
    consults the association. A `FULL` snooze can therefore end with the phone still on the
    network.
  - `Presence.graceFrom`'s `anchor.hasUsableFix && state.degradation == null -> null` arms
    no grace deadline for a healthy `FULL` snooze, so Wi-Fi loss cannot end one either — it
    escalates to a check that a fix then settles. `SPEC.md` D4 states it: *"Never end a
    snooze on Wi-Fi loss alone"*, and §6.3 has Wi-Fi as a power-saving suppressor and an
    escalation hint, "never as the thing that ends a snooze".

  The accurate mapping would be two forms rather than three — `FULL` → "Ends when you leave
  the current area", `WIFI_ONLY`/`WIFI_GRACE` → "Ends when you leave the current Wi-Fi" —
  and the "Wi-Fi and area" sentence would never appear.

  **Not changed, deliberately.** The copy is the maintainer's and they confirmed it twice.
  The error is in the conservative direction for principle 1: the card names a more
  demanding condition than the engine enforces, so a snooze ends *sooner* than the sentence
  implies, never later. What it costs is precision for the reader whose snooze ended while
  they were still on their Wi-Fi — the reader most likely to have opened the card. Revisit
  with the mapping above if that ever turns up in a real report.

  The narrowing that *did* ship stands: whichever signal the snooze does not have comes out
  of the sentence (`departureSignals`, `SPEC.md` §4.4).

## Deferred review findings (Codex, PR #229)

- [x] **The anchor-Wi-Fi level has drawn four findings, and the fourth says the class is
  not closed** (Codex, PR #229). **Closed by option D** (maintainer, 2026-09-08, "ok let's
  do d"): `AnchorWifi` is deleted. The ongoing card asks the controller for the level as it
  builds, through the same `OngoingForegroundHost` seam PR #230 established for the
  foreground service, so there is no copy to keep in step and no lifetime to tie to
  anything. Where no service is running the row goes quiet, which is the honest answer — a
  card posted with no live watch genuinely cannot say. The history below is kept because it
  is the argument for the shape, not because anything is outstanding.

  `AnchorWifi` mirrored the controller's cached level so the
  ongoing card can say `Wi-Fi` while the anchor's own network is answering. Four findings,
  all verified, all the same shape — *a copy of the level outliving the thing that reported
  it*:

  1. **A refused ending cleared it** while the snooze was still running. *Fixed.*
  2. **The engine's restore assumption reached the card as fact.** *Fixed* at the publish
     boundary — `atAnchorWifi && !awaitingAssociationConfirmation`.
  3. **A restore posted its card before the hand-placed clear ran.** *Fixed by design*: the
     controller became the single writer, reporting the level on every update with the edge
     marked, and both hand-placed clears in the service went away.
  4. **`adopt` starts no watch, and did not announce the reset.** *Fixed* — the reset now
     runs there too, before the snooze is taken over.

  **Finding 4 is evidence the redesign narrowed the class rather than deleting it.** The
  single-writer shape removed the *service's* copies, but it left the invariant "every path
  that takes over a snooze must announce a reset" — and takeover paths are open-ended, so
  the next one added is the fifth finding. What makes `DepartureObservations` immune to all
  of this is that a reading carries its own expiry: a stale one is simply not fresh, and no
  takeover path has to remember anything. The Wi-Fi level is a bare boolean with no notion
  of how long ago it was true.

  **Two designs were put to the maintainer, and D was chosen.** Option B tied the level's
  lifetime to the *collection* — the claim `Wi-Fi` is only honest while something is
  actually watching Wi-Fi — which is closer to the truth than tying it to takeover, but
  still needs a copy cleared on real collection deaths and *not* on `startPresence`'s own
  restart cancel, a distinction no clear site can see from where it stands. Option D
  removes the copy instead: ask the controller, which is the only thing that knows. That
  costs a fourth method on the seam and makes the row's answer depend on a service being
  installed, and buys the deletion of the class rather than another narrowing of it.

## Deferred review findings (Codex, PR #228)

- [ ] **The distance row's expiry mechanism has drawn three findings, and the third is a
  distribution question** (Codex, PR #228). The row shows the meters still to go from the
  latest departure reading, and hides it once that reading passes `FRESH_FOR_MS`. A
  notification is a posted snapshot, so it cannot re-evaluate that window for itself:
  something has to come back and repost the card at expiry. Every property of that
  "something" has now been a separate finding —

  1. **Clock base.** A `Handler` measures on uptime, which stops in deep sleep, while
     `isFresh` reads elapsed realtime, which does not. *Fixed* — an elapsed-realtime alarm.
  2. **Process lifetime.** An `OnAlarmListener` dies with the process, while the card is a
     plain `notify()` post with no `startForeground` behind it, so it stays in the shade.
     *Open.*
  3. **Delivery precision.** `AlarmManager.set` is inexact by contract: not before the
     trigger time, but no bound on how far after. *Open.*

  **Finding 3 is not autopilot's to take, and probably not the maintainer's to want.**
  Exactness costs `SCHEDULE_EXACT_ALARM`, which this app deliberately holds nowhere: the
  duration cap, the grace alarm, the capability-loss alarm and the Wi-Fi recheck alarm all
  say so in as many words, each citing `SPEC.md` §3 — a distribution question, not an
  implementation detail, and `AGENTS.md` puts those outside autopilot's remit entirely.
  Spending a permission that carries Play scrutiny on a **distance readout**, while the cap
  that guarantees the phone comes back accepts the same inexactness, inverts the priorities
  exactly. The honest answer is that this row does not deserve a stronger alarm than the
  cap does.

  **Finding 2 is bounded and self-healing.** `DepartureObservations` is in memory only, so
  the first repost after any restart clears the row by itself; `SnoozeBackstop`'s half-hourly
  wake is the durable thing that provides one. Worst case is a stale number for the ~25
  minutes between the freshness window and the next backstop wake. The cap alarm is durable
  and the countdown beside the distance stays correct, so the snooze still ends on time —
  what is wrong is what the row says, not what the app does. Making it survive the process
  is a durable `PendingIntent` (the plumbing exists: `CapAlarm` → `CapAlarmReceiver`) whose
  cost is a **process start** to tidy a readout nobody is looking at, against `SPEC.md` §9.

  **Three findings on one small mechanism is evidence about the design** (`AGENTS.md`), so
  the question to answer is not which of the three to patch but whether the timer should
  exist. **The option that deletes the class: tie the row's freshness to the duty cycle
  instead of to a separate window.** Every repost already happens on a reading, so a reading
  would be fresh by construction until the next one replaced it, and no invalidation timer
  would exist to get the clock, the process or the precision wrong. What makes that
  defensible rather than a shrug is *why* the duty cycle slows down: it backs off because
  the phone is stationary (`SPEC.md` §6.7), so an old reading at rest is an **accurate**
  reading, not merely an old one — and the case where the number would genuinely mislead,
  somebody moving, is exactly the case where readings keep arriving. The degradation paths
  that stop readings for other reasons already clear the row through `onTrackingChanged`.
  What it costs: the row would carry no freshness promise of its own, which is a weakening
  of principle 2 to weigh against three ways of getting the timer wrong.

  Parked with this row's remaining open question rather than answered now — rounding by the
  reading's own confidence — which changes what the row shows and which the maintainer has
  not seen on a handset yet (2026-09-08, mid-demo). The row's wording is settled:
  `Leaving?`, chosen over `Confirming`, `Checking`, `Leaving` and `Ending` because the row is
  reached only in the uncertain case and the question mark carries that doubt without
  promising an ending. The Wi-Fi case has since been built, and it narrows this finding rather than
  widening it: the row now says something durable for the whole time the anchor's network is
  associated, which is most of the resting period a stale distance would otherwise sit
  through. Settling how the expiry is delivered before settling what it
  expires would be building the mechanism twice.

## Deferred review findings (Codex, PR #217)

- [ ] **A refused font-size save is silent unless the user is on Settings.** The pinch
  works on every screen (`SPEC.md` §4.8), but `scaleSaveRefused` / `pinchSaveRefused` are
  rendered by `SettingsScreen` alone. Pinch on Main, the welcome flow, Licenses or the
  tile's end-condition sheet, have the write refused, and the text simply springs back to
  the stored size with nothing saying why — principle 2's failure, and the more visible
  for being a gesture the user just made.

  **This is the third finding in the same mechanism** (Codex, PR #217: reconciling the
  displayed value, then reporting per field, then this), which by `AGENTS.md` makes it
  evidence about the design rather than another bug — and the same shape is already
  deferred from PR #206 for the telemetry opt-out. Both are one question: **where does a
  refused settings write get reported when the user is not on the screen that owns the
  setting?** Fixing either one alone builds half of a mechanism the other then needs.

  What it costs to answer: a place to say it (a snackbar host above every screen, or the
  ongoing notification, or the next visit to Settings), new user-facing copy — which waits
  for the maintainer either way (`AGENTS.md`, *Translations*) — and a decision about
  whether a gesture's failure is worth interrupting whatever the user was doing for. The
  springing back is itself feedback that it did not take; what is missing is why.

## Deferred review findings (Codex, PR #206)

- [ ] **A refused telemetry opt-out is silent once the welcome flow is left.**
  A user who had already opted in, replays the flow and taps `No thanks` has
  their answer written on the crash-reporting worker; if that write is refused,
  `CrashReportingStore` restores the previous value and `lastSaveRefused` goes
  true — but `crashReportingSaveFailed` is rendered on `SettingsScreen` alone.
  `MainScreen` draws its telemetry card only while the question is unanswered,
  which this user is not, so reporting quietly resumes with nothing anywhere
  saying the tap did not take. Principle 2's failure.

  **Not introduced by this PR**: before it, the card recorded the answer and
  stayed put, and `TelemetryCard` has never taken a failure line either — the
  user read the same clean card, pressed `Done`, and landed on the same silent
  `MainScreen`. What changed is when they leave, not what they are told.

  Exiting only once the write succeeds is the wrong half of the fix and is
  specifically unsafe here: that completion callback belongs to the instance
  that made the tap, so a configuration change mid-write leaves the flow with
  no exit at all — the failure `watchSaveOutcome` and the write counter exist
  for (Codex, PR #113 and #166). The right half is to surface the failure where
  the user actually lands, which needs a line of new user-facing copy and so
  waits for the maintainer, alongside the same question for `SettingsScreen`'s
  other save-failure lines: what clears it, and whether it offers a retry.

## Deferred review findings (Codex, PR #204)

- **A capability other than Do Not Disturb access that is still unread when the
  user leaves the welcome flow is not recapped.** `welcomeExitNeedsRecap` reads
  an unread capability as not-missing — deliberately, the same "briefly absent
  rather than briefly wrong" rule the rows themselves follow — so a `Skip` that
  beats the notification, location or calendar reading exits to `MainScreen`,
  and nothing re-asks the question afterwards. Access itself is covered: the
  exit no longer spends `applyAccess`'s once-only route, so a `DENIED` landing
  after the tap still shows the interstitial. The rest is not.

  Narrow in practice — the readings land within the seconds it takes to read
  card 1, and the help icon replays the flow at any time — and the fix costs
  real mechanism: a pending marker set at the exit and consumed by whichever
  reading lands last, with its own once-ness and its own save/restore. That is
  more state in the one exit that has already produced four findings, so it is
  recorded rather than built. Reconsider if the recap turns out to be missed in
  practice on a real device, where the reading latencies are the ones that
  matter rather than Robolectric's.

## Deferred review findings (Codex, PR #176)

- [x] **The ongoing card can lag a ringer the user turns up mid-snooze.** *(Bounded 2026-09-04
  under autopilot, the first of the two options below — read on a wake the snooze already
  pays for: the backstop's warm wake restates the card, which re-reads the clause, so the
  30-minute bound named here now holds for a live process as well as a dead one; see
  *Decisions needing review*.)* The shortfall
  clause (`SPEC.md` §5.9) is read when the card is posted, and nothing listens for
  `AudioManager.RINGER_MODE_CHANGED_ACTION` — so on a duration-only snooze a phone
  turned back up above its ceiling may keep a healthy-looking card until the next
  unrelated repost, up to the 30-minute backstop.

  Deferred because the obvious fix does not close the case it is for. That broadcast
  is implicit, so since Android 8 it reaches only a **dynamically registered**
  receiver — which needs a live process, and a duration-only snooze is exactly the
  one that may not have one. Building it would add a registration to the snooze
  lifecycle and still miss the named scenario. The honest options are to read the
  mode when something already wakes (the cap alarm, a restore, an app open) or to
  accept the lag and say so in the spec; that is a product call, and it comes with a
  battery line either way (`SPEC.md` §9).

- [x] **The ceiling in force is not tied to the snooze that set it.** `activeChoice`
  is a single record, cleared on the release, on a disowned loan, and by the idle
  check. A failed clear is now retried on the hand-back ladder, but the retry can
  still lose a race to a cold tile arm, and the next arm then reuses the previous
  snooze's choice — a stale `Silent` quieting a snooze the user configured as `Ring`.

  Deferred because the durable fix is an identity, not a retry: the record would carry
  the snooze it belongs to, and `inForce` would honor it only for that snooze. `:dnd`
  cannot see `:app`'s active-snooze record — the idle check already has its predicate
  passed in for that reason — so this needs the snooze identity threaded through
  `setSnoozed` into the ringer, which is a wider change than this PR should carry.

  Landed: `SnoozeIdentity` (the start instant) travels `setSnoozed` → `RingerController.quiet`,
  the record stores its owner, and `inForce` honors a record only for its owner — one naming
  another snooze is re-read from the setting, and one naming none (the pre-owner form) takes
  the more audible of itself and the setting. The shortfall is judged the same way.

- [ ] **The loan cannot tell Snoozemo's own write from the user's across a process
  boundary.** Two review findings reduce to this. The identity above now exists, but it
  names the snooze, not the write; neither is fixable without the loan carrying *when* and
  *by whom* as well:

  - A hand-back whose writes are all *accepted but unverifiable* reports `Refused` and
    keeps its applied loan, so a zen release refused in the same call re-applies nothing:
    `RingerHandover.quiet` reads `applied = true` and takes no action even though the
    phone may now be back at `NORMAL`. Re-applying `setTo` there would be right — but from
    the decision's side, "the loan says vibrate and the phone says normal" is exactly the
    *user takeover* signal rule 4 disowns on, so it cannot be acted on without knowing who
    wrote last.
  - A confirmed write whose `applied = true` marker fails to persist leaves the loan
    reading unapplied. If the user then deliberately returns the ringer to `restoreTo` and
    the process dies, the re-assertion's evidence test (`current == restoreTo`) reads their
    change as proof the borrow never landed and quiets the phone again.

  Both need the record to say *when* and *by whom*, building on the identity the entry
  above landed — a marker retry closes neither, because what is ambiguous is the state, not
  its durability. Both are compound storage failures (a `commit` returning false, or three
  writes accepted with every read-back throwing) and in both the card still reports the
  shortfall honestly, so nothing is silently wrong; what is missing is the correction.

- [ ] **A stuck-ringer notice cannot reach a user who has denied notifications.** The
  terminal warning (`SPEC.md` §5.9 rule 5) is posted with `notify`, which silently
  no-ops when notifications are off or the channel is disabled, and the app has no
  in-app surface for the same state.

  Not deferred for lack of a replay — the loan plus its spent tally *is* the durable
  record, and both the process-start and app-open checks re-run the hand-back, which
  re-escalates and re-posts the notice, including the `onStart` right after a user
  grants the permission. What is genuinely missing is a surface for someone who never
  grants it, and that is a product decision about where it lives and what it says
  (the main screen is the obvious home), so it waits for approved copy rather than
  being guessed at.

## Deferred review findings (Codex, PR #171)

- [ ] **TalkBack announces the disabled-rule button as "Allow Do Not Disturb access".**
  `SetupRow` builds each button's accessible name from the visible action plus the row
  title (`setup_row_action_description`, `%2$s %1$s`), which is right for every other
  state of that row and wrong for this one: access is already granted, and the button
  opens Snoozemo's own mode in system settings rather than the access screen.

  Deferred because the fix is a string — an action-specific description naming the
  destination — and new user-facing copy waits for the maintainer. It is a refinement
  rather than a defect that misleads: a sighted user reads the same button under the
  same title, and what disambiguates it for both is the row's status line, which
  TalkBack also reads.

## Deferred review findings (Codex, PR #165)

- [x] **Two `deliver` calls can publish their updates out of order.** *(Landed 2026-09-04, as
  prescribed below: publication is ordered by the sequence `deliver` already takes under
  `feedLock`, a superseded transition's event still goes out on the newer levels, and only
  a superseded update with no event is dropped — `publication` in the monitor's companion,
  pinned by test.)* `feedLock` serializes the
  feed transition, but the `trySend` that follows it is outside the lock, so two callbacks on
  different platform threads can transition in one order and publish in the other. The stale
  update lands last and the controller holds its levels until the next signal happens to correct
  them — a restored snooze that keeps reading `Timer only`, say.

  **Half of it is fixed.** Each update now carries the levels its *own* transition produced,
  captured under `feedLock` and passed into `send`, so no update is internally inconsistent — an
  event is never paired with another transition's grace or suppression state.

  **What is left is publication order**, which predates PR #165 and applies to `graceActive`
  exactly as it does to the suppressor: the fix is a sequence guard on `trySend`, using the
  `deliverySequence` the persistence side already carries. It was not taken in that PR because
  dropping a superseded update outright would drop its `PresenceEvent` with it — a departure —
  so the guard has to publish the event while refusing the stale levels, which is a change to the
  delivery contract rather than a lock widening. Bounded by the next signal, and every signal
  restates the levels, so nothing is permanently wrong.

## Deferred review findings (Codex, PR #8)

Real but non-blocking, deferred rather than dismissed: the PR took every P1 and parked these. All
five are staleness, attribution or missing-status bugs — nothing here leaves the phone silently
quiet, and nothing here loses an exit. Two of them are in `MainActivity`, which Phase 4 replaces
with real onboarding and settings, so they may be fixed by deletion.

- [x] **The tile warms the zen rule *id*, but not the rule itself.** `onStartListening` calls
  `ruleId()`, which fills the cache from disk — it does not check that the rule still exists.
  Where the id is absent or stale (rule deleted in Settings, or the process died while the
  user was granting access), the next tap reaches `setSnoozed`'s slow path and does a
  policy-access check, a rule lookup, possibly a creation, and a persist — all before
  `STATE_TRUE`, on the one path `SPEC.md` §4.1 says must not wait.
  - **Consequence is latency, not correctness**: the slow path still creates the rule and
    arms. So this is a quality bug on the primary interaction, not a snooze that fails.
  - **Not a one-line fix, which is why it waits.** `ensureRule()` lives on
    `AndroidZenController`, which needs a `ComponentName` for the rule's
    `configurationActivity` pointing at `MainActivity` in `:app` — and `:tile` deliberately
    holds no compile-time reference to `:app` (it launches the trampoline by action for the
    same reason). Doing this properly needs a seam: either the reverse of
    `SnoozeTileBridge`, or letting `:dnd` resolve the configuration activity itself so the
    controller can be built without `:app`.
  - It must also stay **off the main thread** — `ensureRule` can create a rule, which is a
    heavier binder call than the id read, and `onStartListening` runs while the shade is
    opening.
  - **Landed** (2026-08-21), via the second of the two seams this entry sketched: `:dnd`
    resolves the configuration activity itself. `AndroidZenController.CONFIGURATION_ACTIVITY_CLASS`
    names `MainActivity` by string — the same shape as the tile's explicit trampoline intent,
    pinned to the real class by a test in `:app` — and `AndroidZenController.default(context)`
    is now the one construction every production caller shares (the service, the receivers,
    the screen, and the tile's new warm). `onStartListening` verifies-and-recreates the rule
    on a daemon thread beside the existing id read; a tap that outraces it is no worse off
    than before.

- [x] **A stale `Couldn't end the snooze` survives the retry that succeeds.** `showEnded` drops
  `ID_ONGOING` only, so a failure posted under `ID_FAILURE` by an earlier refusal stays in the shade
  after a later cap or manual retry works. Same class as the successful-arm cleanup, on the other
  path. Fix: cancel `ID_FAILURE` on the successful-release path.
  **Fixed, but not by the recorded fix** — the card moved to its own id instead (see *Decisions
  needing review*): canceling the shared `ID_FAILURE` wholesale would also take down whichever
  unrelated explanation was posted last, such as the access-revocation message an ending posts
  moments before completing. It now comes down at every point the rule is confirmed off — the same
  set of places the stuck-rule card does, because both are claims that it might not be.

- [x] **A stale "rule is switched off in Settings" survives the user re-enabling it.**
  `ensureRuleInBackground` returns early on `READY`/`MISSING_ACCESS` without touching `lastOutcome`,
  so the screen keeps claiming the rule is disabled after arming works again. Fix: retire *only* the
  stale rule-status message — `lastOutcome` is shared with the arm/end paths, so blanket-clearing it
  would wipe messages that are still true. (`MainActivity`; may be moot after Phase 4.)
  **Fixed as recorded** (2026-08-22): a `READY` answer retires the two rule-status messages and
  nothing else; the decision (`StaleRuleClaim`) lives in `:core` with the rationale for why
  `MISSING_ACCESS` retires nothing — it observes nothing about the rule.

- [x] **A manual release through the no-service fallback is attributed to automation.**
  `releaseDirectly` hard-codes `ZenTrigger.CONTEXT`, so on API 35+ the platform Modes UI credits the
  user's own `End now` to the app deciding by itself, contrary to `SPEC.md` §5.4 — which is explicit
  that the source lets the user tell "I did this" from "my phone did this". Fix: pass the trigger
  through, `USER_ACTION` for `EndReason.MANUAL`, as the controller path already does. **Fixed as
  recorded**, with both directions pinned in `ReceiverRefusalTest`.

- [x] **An access read can survive `onStop` and act after the next `onStart`.** The lifecycle guard
  and the generation counter together still leave a window: the same activity instance can become
  `STARTED` again, and a worker holding a stale `DENIED` can land after that but before the deferred
  refresh bumps the generation — ending a snooze armed in between. Fix: increment
  `latestAccessRefresh` in `onStop`, invalidating everything from the previous visible session.
  (`MainActivity`; may be moot after Phase 4.)
  **Fixed as recorded** (2026-08-22), pinned by `MainActivityLifecycleTest`, which fails without
  the bump.

- [x] **A refused manual `End now` waits for the original cap instead of retrying soon.**
  When the zen write returns `PLATFORM_REFUSED` and `ensureCapAfterRefusedEnd` manages to re-arm
  the *original* cap, it returns satisfied — but on an early end that deadline can be hours away,
  so the phone stays quiet until then while the notification says Snoozemo is trying again. The
  no-service path already handles this by picking `ACTION_CAP_LOST` (which means "end it, whatever
  the clock says") over a plain cap check; the service path was never given the same treatment.
  Fix: arm the identified short release retry as well as restoring the cap, so the retry happens in
  minutes rather than at the deadline. Costs one extra wake-up, and only on a refused end.
  **Already fixed by the §7.1 unification** — `ensureCapAfterRefusedEnd` now escalates through the
  ladder unless the re-armed cap is already due, which arms exactly that identified retry; pinned
  by `a refused manual end keeps trying rather than waiting for a distant cap`. Checked off on
  re-reading rather than re-implemented.

- [x] **A failed arm doesn't discharge an outstanding stuck-rule obligation.** `ACTION_ARM` is
  excluded from the reconcile on purpose — a preferences read and a possible zen write between the
  tap and `STATE_TRUE` is what `SPEC.md` §4.1 forbids — and that was justified by "a successful arm
  clears the flag anyway". True of a *successful* arm; not of one that fails **before** reaching zen,
  which is what a refused `CapAlarm.arm()` is. The service then stops with the tile inactive, a
  one-shot `Couldn't snooze`, and nothing scheduled, while an older rule may still be silencing the
  phone.
  - **The `Dismiss` action is what sharpens it.** Giving the card its own id protects it from being
    *replaced*, not from being deliberately removed — and dismissing it is a supported action. Once
    it is gone the notification is no longer a successor, so the flag is the only thing left, and
    this is the path that skips it.
  - Fix: reconcile after an arm that fails **without taking ownership of the rule**, rather than on
    the way in — which keeps the arm path clean while giving the failed-arm branch the discharge
    every other start already has.
  - Bounded meanwhile: the snooze that left the rule on still has its own cap, and any later
    non-arm start still discharges the obligation.
  - **Fixed as recorded**: the discharge is one shared helper, run by every non-arm start on the
    way in and by the two arm branches that fail without touching or taking over the rule — the
    refused cap alarm, and a zen refusal that means nothing is silencing the phone. The
    `PLATFORM_REFUSED` arm branch already hands the obligation to the ladder, and the failed-save
    unwind owns the rule it is releasing, so neither needed it.

- [x] **A refused `notify` leaves the ongoing notification missing for the whole snooze.**
  **Landed 2026-09-04, the cheap version the entry itself names**: the backstop's warm wake
  now restates the ongoing card from the in-memory record, so a refused post is retried
  at the wake's own cadence with no wake-up added (`SPEC.md` §6.10). The history stands.
  `showOngoing` discards `post`'s result, so a transient throw with `POST_NOTIFICATIONS` *granted*
  loses the countdown, the degraded-mode line, `End now` and `+30 min` until something else happens
  to re-post — and on a duration-only snooze nothing does, because there are no intermediate
  wake-ups between the arm and the cap.
  - **Deferred because the honest fix is a battery decision, not a one-liner.** Retrying in
    process dies with the service, which is the case that matters; scheduling a retry alarm buys
    a rare recovery with a wake-up on every snooze, against `SPEC.md` §9's budget. The cheap
    version — re-post on the *next* wake-up the snooze already pays for — is free but does
    nothing for the duration-only snooze this is about. Phase 3's `WorkManager` backstop changes
    that arithmetic: once there is a periodic wake-up anyway, the re-post rides along for nothing.
  - **Not an exit lost, which is why it is a P2.** The tile still renders active and still ends
    the snooze on a tap, and the cap still fires. What is lost is the status surface, and only
    on a throw the platform does not usually make.

## Maintainer decisions
- [ ] **Decide whether "we don't hold a user's data captive" belongs in this
      file's quality bar, not only in `MONETIZATION.md`.** Recorded 2026-09-03
      as the reason backup and restore of a user's own data is never paywalled —
      the neighbor of "never lose the user's work": never withhold it either.
      The 2027 platform mandate requiring backup and restore is the deadline,
      not the justification, so the principle has to stand on its own. It
      currently lives in the monetization page, which binds pricing decisions
      only; if it is meant to bind design generally it wants promoting. Not
      decided here.


New questions that are not autopilot's to guess go here, unchecked, with the options and what each
costs.

- [ ] **Is the stuck-rule notification right to be non-dismissible?** Started at `setOngoing(true)`
  on the maintainer's lean (2026-08-12), paired with an explicit `Dismiss` action so a deliberate
  "I know, leave me alone" is available while an accidental swipe is not. The argument for is that
  this card is the only thing pointing at a rule that may still be silencing the phone, so losing it
  to a stray swipe reopens the dead end it was added to close. The argument against is that it is
  insistent about a rule that only *might* be stuck, and the title says so.
  - Worth knowing before deciding: on API 34+ `setOngoing` is a strong hint rather than a lock —
    Android 14 made ongoing notifications user-dismissible in most cases. What it reliably buys is
    exclusion from `Clear all`, which is the accidental loss that actually matters. So the choice is
    softer than it looks either way.
  - Settle it on a device, once there is one to look at: does an un-swipeable card here read as
    protective or as nagging? Reversible in one line.

- [x] **Resolved 2026-08-12 — `SPEC.md` §3.4 said the `play` flavor had "no ongoing notification";
  §4.2 said the countdown, the degraded-mode reason and the way to end a snooze live *only* there.**
  Both could not hold for a 1x1 icon-only tile. Maintainer had no strong preference and delegated
  the call. Decided: **both flavors post it**, and §3.4's wording was what was wrong — what option B
  buys is the absence of a *foreground service*, not of notifications. Full reasoning is recorded
  inline in `SPEC.md` §3.4 as a dated amendment, which is the authoritative copy; §9's battery table
  carried the same conflation and was corrected with it. No code change: this is what the code
  already did.

- [x] **Resolved 2026-08-12 — nothing watches for a revoked Do Not Disturb grant for most of a
  snooze.** The policy-access receiver is registered dynamically by `SnoozeService`, which is an
  ordinary started service (no `startForeground` anywhere). Android can stop it once the app is
  backgrounded, and `START_STICKY` does not restore a service the system stopped under
  background-execution limits — so on an eight-hour snooze a revocation at hour one may go unnoticed
  until the cap fires.

  **Decided: build nothing now.** Two maintainer principles settled it. *A permission is not spent
  on revocation handling* — on the `play` flavor a foreground service buys nothing the Geofencing
  API does not already do, so it would exist only for this watch and some retry state. And *the most
  battery-efficient option wins*: an idle foreground service is effectively free, but we are not
  entitled to one here, and the remaining option — a self-rescheduling ~15 minute
  `setAndAllowWhileIdle` chain — is the *expensive* one. It would add ~32 wakeups per eight-hour
  snooze and put a floor under §6.7's duty cycle, which exists to drive work to zero while the phone
  is stationary.

  The distinction that decides it is **new wakeups versus wakeups already being paid for.** §9
  already budgets a 15–30 minute `WorkManager` backstop for the `play` flavor in Phase 3 — and it is
  there for geofence unreliability (§6.10), not for this. Reconciling policy access on a wake-up
  that is happening anyway costs nothing extra; building a fresh alarm chain now, when there are
  currently *zero* wakeups between arming and the cap, adds every one of them. Same for `direct`,
  whose Phase 7 foreground service makes the watch event-driven and free.

  So the ranking is: an idle foreground service (event-driven, no wakeups) is cheapest but we are
  not entitled to one; piggybacking an existing wake-up is next and is what Phase 3 gives us; a
  purpose-built periodic chain is the most expensive and is the only thing available today. Hence
  wait.

  **And the gap fails in the safe direction, which is the strongest reason of all.** §8.2: once
  access is revoked the platform has already deleted the rule, so *nothing is silencing the phone* —
  DND is off and calls ring through. Noticing late therefore costs a stale `Snoozing` on the tile
  and in the notification, not a phone stuck quiet. That is principle 2 (the UI lying), not
  principle 1 (silent through something that mattered), and the user finds out the moment their
  phone rings. A `WorkManager` backstop deferring in Doze is acceptable precisely because the
  failure it is late to notice is one the platform has already resolved safely.

  Worth stating what would change that: if a future design ever made revocation leave DND *on* —
  a rule the platform keeps rather than deletes — this stops being a cosmetic gap and becomes a
  principle 1 one, and the decision above has to be re-taken.

  Cheapest to reverse: if it turns out to matter before Phase 3, the alarm chain is a small,
  self-contained addition. **Phase 3 must confirm the backstop actually reconciles policy access**,
  or this reopens.

  The `specialUse` justification worth keeping if core functionality ever needs a foreground
  service is recorded in `SPEC.md` §3.3; the plan for losing a mechanism entirely is §3.6.

- [x] **Resolved 2026-08-12 — the recordless release's bounded give-up was a dead end.**
  After an uncertain arm (the platform accepted `STATE_TRUE` on a rule it then refused to
  reset), the record is erased, no alarm will schedule, and the in-process retry gives up
  after ten attempts — leaving no record, no alarm and no obligation. The tile read inactive
  and the failure notification had no action, so the user had no affordance either.

  **Decided: option B, give the user the affordance.** The give-up now posts
  `Do Not Disturb may still be on` / `Snoozemo couldn't turn it off.` with `Unsnooze` and
  `Dismiss` actions (copy approved by the maintainer in chat, 2026-08-12).

  What settled it was noticing that **the notification is itself the durable part**, which
  makes B strictly less machinery than A rather than more. It is posted from the code that
  is giving up — no detection after the fact is needed — and once in the shade it outlives
  the process, with its action still live. So no state is persisted, nothing has to be read
  back, identified against a later snooze, or retired when stale, which is the class of
  state that produced most of this PR's findings. And it cannot misfire: it only acts when
  the user taps it, and a user asking for Do Not Disturb off always wants exactly that.
  Option A's automatic recovery had the opposite property.

  **Amended the same day, twice, because the "no persisted state" claim did not survive
  review.** The notification is durable *once posted* — but Codex showed two lifecycles
  where it is never posted or never seen, and in both the app was left exactly where this
  entry says it should not be. So the obligation is now persisted after all
  (`PendingFailureStore.rememberRuleMayBeStuck`), written *before* the first attempt rather
  than at the give-up:
  - **The service can be stopped mid-retry.** It is an ordinary started service, so Android
    may stop it under background-execution limits, and `onDestroy` cancels the delayed
    callback — the code that posts the give-up notification is simply never reached.
    Recording the obligation at the give-up meant the common teardown recorded nothing.
  - **`POST_NOTIFICATIONS` may be denied**, which this entry originally waved off by saying
    the existing replay covers it. It did not: `ACTION_REFRESH` replayed only `ArmFailure`,
    never the stuck-rule card, so on a tile-first install the exit was permanently absent.
    `ACTION_REFRESH` now re-attempts the release and re-posts if it is still refused.

  The flag carries **no identity**, unlike every other retry here, and that is what keeps it
  from being the state-sync hazard this entry feared: it means "our own rule may be on with
  no snooze behind it", every reader re-checks that there is still no record before acting,
  and driving an already-off rule off is a no-op. It is cleared on a confirmed release, on a
  new snooze taking ownership, and on a successful arm.

  The user can still swipe the card away, but it is `setOngoing` now (maintainer lean), so
  it survives `Clear all`; whether that is right is the open item above.

  `releaseDirectly`'s last-resort branch now posts the same notification, replacing a
  `Couldn't end the snooze — trying again` that was false on that path in both directions.

Guessed while making the access flow tappable (autopilot, 2026-08-12):

- **The permission allowlist cannot be installed from inside this repo, and the attempt was
  dropped.** `.claude/settings.json` is broadened here — it is read by desktop and CLI sessions
  rooted in this repo — but Claude Code on the web does not read it, and a `SessionStart` hook
  cannot fix that: it runs after the client has loaded its permission settings, and the sandbox is
  ephemeral, so a `$HOME/.claude/settings.json` written from the hook helps neither this session nor
  the next (maintainer, 2026-08-13; independently flagged by Codex on PR #18 after the hook version
  was pushed). **The durable fix is the environment's own setup script**, configured in the Claude
  Code web environment and not in version control — so it is the maintainer's to apply. The list it
  needs is the `permissions.allow` array in `.claude/settings.json`; the scheduler entries are the
  load-bearing ones, since the PR-watch loop arms its next check with no human present and a prompt
  there ends the watch silently.

- **New user-facing copy that did not go through the propose-in-chat step.** Six strings, all on
  the setup rows: `Do Not Disturb access` / `Granted` / `Snoozemo can't snooze without it`,
  `Notifications` / `Allowed` / `Snoozemo can't show what a snooze is doing`, plus the two action
  lines and a `Couldn't open Settings` failure. It replaces `Snoozemo needs Do Not Disturb access`,
  `Grant access` and the transient `Notifications are off — …`. Reversible — no locales yet, and
  this screen's copy is already in the wording pass the maintainer has open. **Approved as they
  stand** (maintainer, 2026-08-12: "strings seem ok"), so they are the current answer rather than
  an open question; they still belong to that later wording pass like the rest of the screen's
  copy. **The action lines were replaced on 2026-08-13** at the maintainer's request: `Opens
  Settings` and `Tap to allow` and `Tap to add` are now the buttons `Grant`, `Allow` and `Add`,
  and they are absent entirely once the capability is in place. (Superseded 2026-08-24: `Grant`
  is gone too — every row now says `Allow`/`Allowed`, `SPEC.md` §5.2.)
- ~~**The rows stay tappable once granted**~~ — **reversed** (maintainer, 2026-08-13: "if it's
  allowed i'm not sure we need a button at all"). A granted row now shows its state and no control,
  which is the sibling Simmo repo's `GrantRow` shape. The objection recorded here still stands and
  is the cost being paid: there is no route from this screen to the Do Not Disturb access toggle
  for a user who wants to revoke it, and no route to the notification settings for one who wants to
  mute the app. Reversible — the `action` argument becomes unconditional again.
- ~~**Tapping the notifications row when the permission is granted opens the app's notification
  settings**~~ — **reversed** with the item above, and only for the fully-working state: held but
  blocked in Settings still shows `Allow`, because that one is broken and repairable.
- **A new one-boolean preferences file (`notification_prompt`) rather than a key on an existing
  one.** `PendingFailureStore`'s file is about a snooze that failed; this is about the app's own
  request history and is read by two activities. Reversible — one key, one file, and nothing
  depends on the separation.
- **`checkSelfPermission` and `shouldShowRequestPermissionRationale` are read on the main thread**,
  unlike the policy-access and record reads beside them, which are off-thread. Neither is a binder
  round trip and both run after the first frame, so this adds nothing to the frame; the
  alternative is a third generation-counter dance for a read that cannot block. Reversible if a
  device shows otherwise.
- **`startActivity` for a Settings screen is contained and reports failure** rather than crashing
  or being swallowed. An OEM build or a restricted profile without the screen would otherwise take
  the app down from a tap on a row describing a problem. Reversible, but reversing it picks one of
  those two outcomes.

- **The privacy policy is written for v1 as specified, not for the code as it stands.** It
  names location, background location and the Wi-Fi read, none of which the app declares
  yet. The alternative — describe only today's permissions — produces a document that is
  accurate this week and understates the app by the first release, and understating is the
  harmful direction for a privacy policy. Reversible by trimming those sections; the
  re-verify item in Phase 0 is what stops it being forgotten either way.

- ~~**The policy's contact is the repo's issue tracker, not an email address**~~
  **Answered: `mikel@mikelward.com`** (maintainer, 2026-08-13), matching the sibling apps
  — Simmo's policy closes with the same address under the same `## Contact` heading and
  the same sentence, so Snoozemo now reads identically. Autopilot had left this open on
  the grounds that publishing an address cannot be undone; the maintainer's steer was to
  use theirs "or whatever we use in the other app privacy policies", which turned out to
  be the same thing.

- ~~**The BSSID is disclosed as an open question rather than justified or removed**~~
  **Answered: it stays** (maintainer, 2026-08-13). Codex asked in PR #23 whether
  `Anchor.bssid` earned its place, since the diagnostic that would consume it may not
  record a full BSSID and the field dies with the anchor. The maintainer named the use
  autopilot could not: *"a way to know if I've left a meeting room"*. Diagnostics was never
  the interesting justification — **a room is smaller than an SSID**, and room-scale is
  exactly what this app is for. Recorded in `SPEC.md` §6.2 with the platform constraints
  that bound it, and `docs/PRIVACY.md` now says the field is captured-and-unacted-on rather
  than under review. The feature itself is the item below.

## Review and merge gates

- [x] Add the shared consumer check (`codex-review-check.yml` from
      mikelward/codex-review) if it applies to this repository's
      codex-review setup — see its `docs/CONSUMER.md`. `codex-review.yml`
      already publishes the `codex` status here, and it must remain the
      only workflow holding `statuses: write`.
- [ ] Verify the settings half of the fleet's bar: a ruleset on the
      default branch requiring `ci.yml`'s always-reporting `gate`
      job and the `codex` status, plus conversation resolution and
      up-to-date branches, with the auto-merge setting enabled.

- [ ] **Following the push rules correctly red-lines `gate`/`lanes` every time**
      (observed twice on PR #141, 2026-08-30). `ci.yml` triggers on
      `pull_request: [opened, synchronize, reopened, edited]`, and `edited` is there
      deliberately — a retarget changes what the diff is measured against while the head,
      and any `gate`/`lanes` run already minted on it, stays put. `AGENTS.md` separately
      requires the PR title and body to be refreshed *with* the push rather than after it.
      Together those make a second run inevitable seconds after the first: push starts run
      A, the body refresh starts run B, the concurrency group cancels A's heavy jobs, and
      A's `gate`/`lanes` — `if: always()` over `needs: [classify, build, screenshot-tests,
      sync-screenshots]` — read `build=cancelled` and report **failure** on the same head.
      Self-clearing (branch protection reads the most recent run per check name, and B
      mints its own), so it costs noise and a wasted CI cycle rather than a merge — but it
      fires on every correctly-followed push, which is exactly the shape that trains a
      reader to ignore a red required check.
      **The obvious one-liner is a fail-open trap, so this is not a quick fix.** Swapping
      `if: always()` for `if: ${{ !cancelled() }}` makes the superseded run's gate *skip*
      instead of fail — and `ci.yml`'s own trigger comment already records that **GitHub
      counts a SKIPPED required check as satisfied**. A head whose runs were all cancelled
      would then show a satisfied gate having verified nothing, which is the one direction
      the whole gate design refuses. A correct fix has to let `gate` tell "my run was
      superseded" from "the heavy jobs genuinely failed" — report neutral or leave it
      pending rather than skipped, or look up whether a newer run exists for the same head
      — and since that changes the required check's own semantics it is the maintainer's
      call, and it may belong in `mikelward/lanes` rather than here.
      **Cheap partial mitigation meanwhile**: when a push needs no body change, don't make
      one; a lone `synchronize` runs uncancelled and goes green.
      **That mitigation does not cover a UI-touching PR** (observed on PR #144,
      2026-08-30). `sync-screenshots` auto-commits `ci: refresh recorded screenshots` to
      the branch, which is itself a `synchronize` — so any PR that records a new snapshot
      gets its second run from CI rather than from the author, and cancels the first no
      matter how the push was made. Same self-clearing failure, same wasted cycle, and
      nothing the author can decline to do. It strengthens the case for fixing this in
      `gate` itself rather than by pushing more carefully.
      **Better mitigation, when a body change *is* needed: edit the body first, then push**
      (PR #150, 2026-08-30). `AGENTS.md` asks for the refresh *with* the push, which the
      earlier reading took as "push, then edit" — and that is the ordering that lands the
      cancelled run's red `gate` on the **current** head, where branch protection reads it.
      Editing first fires the `edited` run against the *old* head, so when the push
      supersedes it the failure is minted on a SHA nothing gates on, and the push's own run
      is the newest on the head that matters. Same number of runs, same wasted cycle; the
      noise just stops landing where it can be mistaken for a real failure. Does not help
      the `sync-screenshots` case above, which the author does not control.

- [x] **`deploy`'s display name is load-bearing and now inaccurate.** The job
      was still called `Build and release` after the release build moved to
      `release-build`, because `Build release notes` selects it by name
      against the Actions API in two places: the release-notes range base,
      and the guard that stops a rerun re-uploading a versionCode. Caught by
      Codex on PR #133. **Renamed to `Publish`** (2026-10-13), with both
      selectors accepting the old name too.
  - [ ] **Drop `Build and release` from the two selectors** once a run named
        `Publish` has uploaded to Play: the walk stops at the first publish it
        finds, so no older run is read after that, and the rerun guard only
        reads attempts of its own run. Play publishing is on (the 2026-10-13 run
        for versionCode 632 uploaded as `Build and release`), but a push of only
        `ci:`/`docs:` changes makes no release, so the first upload under the new
        name is the next release-worthy push to `main`. Drop the old name after
        that run's `Upload to Play Store internal track` step succeeds.

## Precise readings near the fence edge degraded a snooze (field log, 2026-10-05)

- [x] **An inconclusive reading counts as a weak signal only when it is vague.**
      `Departure.couldSettle` splits inconclusive fixes by precision. A precise one near the
      edge is health, and three in a row stand the check down instead of degrading
      (`Presence.EDGE_READINGS_BEFORE_STANDING_DOWN`, `SPEC.md` §6.6). Reversible: one constant
      and one predicate.
- [x] **A genuinely vague check still polls at the checking rate indefinitely** (fixed
      2026-10-05: `CheckingFixes` now paces a vague delivered fix like no answer, so three of
      them drop the burst to the backoff, now half the grace window; the fixes still reach the engine). A run of
      vague fixes degrades but leaves the engine `CHECKING`, so a fix is asked for every 30 s
      until something settles it. That was mostly hidden while the degraded service died;
      with the foreground service now held through a fix-quality degradation (PR #309) it is a
      real battery cost. Candidate: stand a degraded check down too, or back off its cadence
      the way `CheckingCadence` already backs off for unanswered requests.

## The backstop tests departure when it cannot start the service (field log, 2026-10-05)

- [x] **A refused backstop wake runs §6.6 itself** (maintainer chose this over exact alarms,
      2026-10-05). `BackstopProbe` in `:core`, the platform half in `BackstopProbePlatform`, ending
      through `releaseDirectly(DEPARTURE)` (`SPEC.md` §6.10).
- [ ] **Verify on a handset, and follow up if it is not reliable** (maintainer, 2026-10-05).
      What to read in the debug log after a walk away: `backstop probe:` lines, and whether their
      fixes arrive fresh. Background Location Limits allow a background app a few fixes an hour and
      `getCurrentLocation` may answer from cache (`BackstopProbe.isFresh` rejects anything older
      than the confirmation gap), so a probe that keeps logging `NoFix` is the sign. Follow-ups to
      weigh then, cheapest first:
      - take the probe from the `ACTION_RESTORE` retry alarm's receiver too (`goAsync`), since an
        alarm wake lands sooner in Doze than `WorkManager`'s;
      - an expedited worker for the probe, so it runs before the next maintenance window;
      - exact alarms, whose delivery can start a foreground service — costs
        `SCHEDULE_EXACT_ALARM`, a Play policy question for the maintainer (`SPEC.md` §3).
- [x] **A failed worker-side probe is not said on the card** (Codex, PR #310, deferred;
      built 2026-10-05). The probe now reports a stated cause (`BackstopProbe.Outcome.Unavailable`)
      and the worker writes it to the record and reposts the card. Lowering only: a restored
      service lifts it once its watch is back (Codex, PR #312). See *Decisions needing review* for the two calls made. When
      the restore is refused and the probe finds the location grant gone, location services
      off, or no fix at all, it ends nothing and the record and ongoing card go on claiming
      full tracking, with the cap as the only exit. Not a regression — before the probe a
      refused wake said nothing either — but it is principle 2's failure. The fix is to map
      the requester's `PermissionLost` / `ServicesOff` outcomes to a degradation, write it to
      the record and repost the card from the worker. Deferred because that is a record write
      outside the service racing a retry alarm that may be starting it, which wants its own
      design and tests.
- [ ] **No-service releases check the record, then act on it, with no lock between**
      (Codex, PR #310, second finding on the same check; maintainer's call). The worker
      probe's identity check now runs inside `releaseDirectly`, against the record it loads,
      but the store has no lock, so a service writing a newer record between that load and
      the zen write can still be undone. Every no-service release (`releaseDirectlyIfStillOurs`,
      the erase and discard retries) has the same shape. Closing it for real means a
      compare-and-release under a lock the service's own writes also take — a store-wide
      design change, not a patch to one caller. **Deferred by the maintainer (2026-10-05)**:
      the window is milliseconds, it fails open (the phone rings), and the fix risks the arm
      path and the release path. Revisit only if a field log shows a snooze ending right
      after it was armed.
      The same gap with a service on the other side (Codex, PR #310, third finding): a restore
      left pending by another path (`presenceWake`'s in-process retry, a scheduling-rejection
      retry, an earlier `ACTION_RESTORE`) can start the service during the worker's multi-minute
      probe, and `releaseDirectly` then clears the record under a live controller, which may
      repost the card or record a second ending. It fails open too — the rule is off. The same
      coordination would cover it: the release taking the lock the service's adoption takes, or
      the worker handing a confirmed departure to a service that turns out to be running.
- [x] **The backstop reposts the card only when one is already up** (Codex, PR #312,
      deferred there). `repostIfStillShowing` refused to create a missing card, so a live snooze
      whose card was never posted, or was cleared across a reboot whose restore was then refused,
      got its record lowered with nothing on screen saying so. The worry was a teardown that
      cancels the card before it clears the record. **None does**: the service forgets the record
      before `showEnded`, the no-service release marks it released first, and a foreign record
      never reads as live. (If that mark itself fails to write, the record reads as live to every
      reader, the next restore included, so a card agreeing with it is not the contradiction.) So the worker now posts the card while the record reads as live
      (`postIfStillLive`, under the ongoing lock and generation), and `TeardownOrderTest` pins
      that order for both release paths so a later ending cannot quietly reverse it.
- [ ] **The worker-side probe does not remove the fence or the grace alarm** when it ends a
      snooze, matching the cap's no-service fallback: a leftover fence wakes a restore that finds
      no record, and the backstop retires itself on its next empty wake. Worth tidying if those
      empty wakes show up in a field log.

## An anchor as vague as the radius can never confirm presence (field log, 2026-09-08)

Found reading a field debug log from a `play` build: a snooze armed, captured an
anchor at 100 m accuracy, and degraded to duration-only with `FIXES_TOO_VAGUE`
after three confirming fixes.

**The cause is arithmetic, and the reported cause is a misnomer.**
`Departure.confirmsPresence` needs `distance + uncertainty <= radius`, where the
uncertainty is both endpoints' accuracies in quadrature. Once the anchor's own
accuracy reaches the radius, that term alone is at least the radius, so no fix of
any precision — including a hypothetical exact one — can confirm presence. Every
reading is then `INCONCLUSIVE`, three of them trip
`DEGRADED_AFTER_USELESS_OBSERVATIONS`, and the card says `weak location signal`
about fixes that may have been excellent. `qualifies` is reachable but only at
around 250-290 m of separation, so the snooze cannot end on departure either.

**Two gates disagree.** `AnchorCapture` accepts anything up to
`Anchor.MAX_ANCHOR_ACCURACY_M` (200 m) and `Anchor.hasUsableFix` then calls it
trackable, so the arm reports `FULL` and the ongoing card promises departure
tracking. Anything at or above `DEFAULT_RADIUS_M` (100 m) is guaranteed to
degrade within a couple of checking cycles. The band between them is a mode the
app advertises and cannot deliver.

Not fixed here; this branch only added the departure line to the log
(`SnoozeDebugLog`, `DepartureObservation.logSummary`) so the next capture of this
shape shows the fix accuracies rather than leaving them to be inferred. Options,
for the maintainer:

- [ ] **Tighten `MAX_ANCHOR_ACCURACY_M` below the radius**, so a vague capture
      reports Wi-Fi-only at arm time (SPEC.md §8.4 already describes that mode)
      instead of promising `FULL` and failing 90 seconds later. Smallest change;
      costs departure tracking for anyone whose arm-time fix is poor, which on
      this evidence is anyone indoors on a cold start.
- [ ] **Widen the effective radius by the anchor's own accuracy**, so the test
      stays coherent at any capture quality. Keeps tracking at the cost of a
      larger "here" exactly where the app is least sure where "here" is — which
      is arguably the honest trade, and arguably principle 1's failure
      direction.
- [ ] **Re-anchor on the first better fix that arrives while presence still
      holds.** Fixes the underlying problem — the 10 s arming ceiling (§4.1)
      takes whatever the fused provider has, and indoors from cold that is a
      network fix — without slowing the tap. Largest change, and it needs the
      instrumentation above to say whether a better fix actually turns up: in
      the log that prompted this, a later checking window got no fix at all.

`SPEC.md` §6.6 already warns that its list of contributing terms is not closed
and does not rank them; this is a case where two of them multiply.

## A snooze that outlived a 300 m walk (field log, 2026-10-05)

A `play` build on a Pixel stayed silent after the user walked well clear of the anchor. The
log showed three faults in a row; the first is fixed, the other two are open.

- [x] **A fix-quality degradation gave the foreground service back.** Three inconclusive
      fixes near the fence edge degraded a fenced, no-SSID snooze to duration-only
      (`FIXES_TOO_VAGUE`), the service demoted, Android reclaimed it about three minutes later,
      and the motion trigger died with it. The fence then woke a restore that recovered to
      `FULL`, but its `startForeground` came a minute after the wake and was refused. Fixed:
      `ActiveSnooze.watchesInProcess` keeps the service through `NO_LOCATION_FIX`,
      `FIXES_TOO_VAGUE` and `LOCATION_SERVICES_OFF` on a fenced anchor (`SPEC.md` §3.4).
- [x] **The backstop cannot restore anything from the background.** Addressed by running
      the departure test in the worker (see *The backstop tests departure when it cannot start
      the service*, above in this file). Every `BackstopWorker`
      wake and every `ACTION_RESTORE` retry alarm was refused (`startService` from a
      background `WorkManager` worker, and from an inexact `setAndAllowWhileIdle` alarm), three
      backstop wakes in a row, so the ladder ended on "the cap bounds the snooze" each time.
      `SPEC.md` §6.10 says each wake restores the service, and on this device none did. Options
      for the maintainer: run the resting probe and §6.6 test **inside the worker** (background
      location is granted, so `getCurrentLocation` works without the service) and end via the
      no-service release path; or an exact alarm, which costs `SCHEDULE_EXACT_ALARM` (a Play
      policy question, `SPEC.md` §3). The first needs no new permission.
- [x] **A rejected geofence exit leaves the fence spent.** The exit fired, one fix put the user
      inside (`STILL_HERE`), and the fence was re-registered with no initial trigger. Play
      Services already believed the device was outside, and it fires an exit only on an
      inside-to-outside crossing, so the real departure that followed never fired one.
      **Fixed** (maintainer chose the re-registration, 2026-10-13): a rejected exit registers
      the fence again with `INITIAL_TRIGGER_EXIT`, at most three times per snooze, persisted
      (`FenceRearm`, `SPEC.md` §6.10). A restore and a repair ask for the same trigger while
      the budget lasts; the arm and a retake do not. Device check: *Hardware verification*,
      item 21.
