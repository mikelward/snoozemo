package app.snoozemo.snooze

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.annotation.VisibleForTesting
import app.snoozemo.R
import app.snoozemo.core.RingerMode
import app.snoozemo.core.SnoozeDebugLog
import app.snoozemo.degradationReasonRes
import app.snoozemo.distanceText
import app.snoozemo.distanceUnitFor
import app.snoozemo.dnd.AudioRingerController
import app.snoozemo.dnd.RingerShortfall
import app.snoozemo.dnd.R as DndR
import app.snoozemo.core.ActiveSnooze
import app.snoozemo.core.identity
import app.snoozemo.core.DegradationCause
import app.snoozemo.core.DepartureObservation
import app.snoozemo.core.EndReason
import app.snoozemo.core.EndingSoon
import app.snoozemo.core.EndingSoonCause
import app.snoozemo.core.KeepSnoozing
import app.snoozemo.core.TrackingMode
import app.snoozemo.core.MeetingEnd
import app.snoozemo.core.ZenFailure
import app.snoozemo.ui.ACTION_RESTORE_RINGER
import app.snoozemo.ui.MainActivity
import app.snoozemo.ui.formatSheetTime
import java.time.Duration
import java.time.Instant
import app.snoozemo.tile.TileReadout
import app.snoozemo.tile.TileReadoutStore
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/**
 * The "you are snoozed" affordance (SPEC.md §4.3) and every reason a snooze
 * ended (§4.5).
 *
 * This is where degraded modes get said out loud: a snooze that is really only a
 * timer must never look like a tracked one, and the notification is where the
 * user is already looking.
 */
class SnoozeNotifications(private val context: Context) {

    private val manager = context.getSystemService(NotificationManager::class.java)

    /**
     * How the ongoing card reaches the shade, when something more than
     * `notify` is available.
     *
     * Null by default, and null in every instance but the running service's:
     * this class is constructed fresh wherever a card has to be posted — an
     * alarm receiver, the screen — and only a live [SnoozeService] can hold a
     * foreground service. Those other posts still land, because a `notify` on
     * [ID_ONGOING] updates the same card whether or not a service is attached
     * to it.
     */
    internal var ongoingForegroundHost: OngoingForegroundHost? = null

    /**
     * The seam a running service installs so the card it posts and the
     * notification the platform ties its foreground service to are one object
     * rather than two competing for [ID_ONGOING].
     *
     * The service decides whether it *wants* the foreground service at all —
     * that turns on the snooze's tracking mode, which is the service's to know
     * — so [promote] returning false is an ordinary answer, not a failure, and
     * the card is posted the plain way instead.
     */
    internal interface OngoingForegroundHost {
        /**
         * Makes [notification] the foreground service's own, posting it.
         *
         * @return true if it reached the shade that way. False means the card
         *   still has to be posted — no foreground service is wanted here, or
         *   the platform refused one.
         */
        fun promote(notification: android.app.Notification): Boolean

        /** Releases the foreground service, so the card can be taken down. */
        fun demote()

        /**
         * Whether this snooze wants a foreground service and does not have
         * one — the platform refused it, or its prerequisites are gone.
         *
         * Read while the card is *built*, not while it is posted: a value read
         * at post time would describe the previous card. Null where nobody can
         * say — every instance but the running service's — and a clause is
         * omitted there rather than guessed, since those posts happen while a
         * service may well be holding one.
         */
        fun watchIsUnprotected(): Boolean

        /**
         * Whether the anchor's own network is associated, straight from the
         * controller (`SPEC.md` §4.6).
         *
         * **Asked rather than mirrored** (maintainer, 2026-09-08). A
         * process-wide copy of this level produced four bugs of one shape, all
         * of them the copy outliving what reported it; the controller is the
         * only thing that knows, so it is the only thing asked. Absent where
         * no service is running, and the row goes quiet there rather than
         * guessing — a card posted with no live service genuinely cannot say.
         */
        fun atAnchorWifi(): Boolean

        /**
         * The running Wi-Fi grace period's deadline, in elapsed realtime, or
         * null — asked from the controller for [atAnchorWifi]'s reasons. The
         * card counts down to it during grace rather than to the cap.
         */
        fun graceDeadlineMs(): Long? = null
    }

    init {
        ensureChannels()
    }

    /**
     * Creates the four channels, once per process.
     *
     * `createNotificationChannel` is a synchronous binder call and this class is
     * constructed in the service's `onCreate` — which, on a cold tile tap, sits
     * between the tap and the zen rule going on. The flag keeps that to the
     * *first* construction in the process, and [warm] moves that first one
     * ahead of the tap. Idempotent either way: creating a channel that already
     * exists is a no-op to the platform, so a missed warm-up costs latency, not
     * correctness — the channels always exist before anything is posted.
     *
     * Contained for the same reason [post] is, and with more at stake. This runs
     * in the service's `onCreate`, so a throw here doesn't degrade a
     * notification — it takes the whole service down before `onStartCommand`
     * ever runs. On the cap path that is the snooze's last exit: the alarm that
     * woke us is one-shot and spent, and its receiver has already treated the
     * accepted `startService` as sufficient and skipped its own release. The
     * phone would stay silent with nothing left scheduled to bring it back.
     *
     * So a refusal here leaves the app without notifications and lets the
     * release proceed. `channelsCreated` stays false, so the next construction
     * tries again — and posting to a channel that was never created throws,
     * which [post] already contains.
     */
    private fun ensureChannels() {
        if (channelsCreated) return
        runCatching {
            createChannels()
            channelsCreated = true
        }.onFailure {
            Log.e(TAG, "Creating the notification channels failed; continuing without them.", it)
        }
    }

    /**
     * A channel's importance is fixed at creation: once the user can see a
     * channel the level is theirs, and later calls with a different value are
     * ignored. So a device that already ran a build with this channel at
     * `IMPORTANCE_LOW` keeps it there until its app data is cleared — worth
     * knowing when testing, and nothing more than that while nothing has
     * shipped. After release, changing the level would need a new channel id.
     *
     * `setBypassDnd` is not fixed the same way — see [reapplyDndBypass].
     */
    private fun createChannels() {
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ACTIVE, context.getString(R.string.channel_active), NotificationManager.IMPORTANCE_DEFAULT)
                .apply { setBypassDnd(true) },
        )
        // Deliberately does NOT bypass (maintainer, 2026-08-23; SPEC.md §5.7):
        // `showEnded()` and the routine one-shot failures post here, and
        // `setBypassDnd` is global to the channel — it would let them sound
        // through a DND source that has nothing to do with Snoozemo, such as a
        // Bedtime schedule, which is the user's own choice to be quiet and not
        // this app's to override. Only the genuine emergency exit needs to
        // survive that; it has its own channel below.
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ENDED, context.getString(R.string.channel_ended), NotificationManager.IMPORTANCE_DEFAULT),
        )
        manager.createNotificationChannel(
            // Bypasses: showStuckRule() posts here, and it can fire while the
            // rule Snoozemo just turned on is still active — it is the only way
            // back from a phone that may be silenced with nothing else able to
            // un-silence it (SPEC.md §5.7), so it cannot be the one thing our
            // own DND swallows. Its own channel, separate from the routine
            // notices above, precisely so only this one alert claims that
            // exemption.
            NotificationChannel(CHANNEL_URGENT, context.getString(R.string.channel_urgent), NotificationManager.IMPORTANCE_DEFAULT)
                .apply { setBypassDnd(true) },
        )
        // The "ending soon" warning (SPEC.md §4.3). A buzz, not a sound: it
        // fires while the user is still somewhere they chose quiet for — five
        // minutes before the end of the meeting, or in the doorway on the way
        // out — so it must be felt rather than heard. Default importance, the
        // maintainer's call (2026-10-13: "vibrate, or maybe notify with
        // default priority"), so it posts visibly without peeking over the
        // screen.
        //
        // Bypasses, because the Do Not Disturb it has to reach through is
        // Snoozemo's own: under the rule's priority filter an ordinary
        // channel is silenced by exactly the snooze it is warning about. The
        // cost is the one §5.7 names — it also buzzes through an unrelated
        // Do Not Disturb — and that is the user's to switch off per channel,
        // which is also this warning's off switch.
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ENDING, context.getString(R.string.channel_ending), NotificationManager.IMPORTANCE_DEFAULT)
                .apply {
                    setSound(null, null)
                    enableVibration(true)
                    setBypassDnd(true)
                },
        )
    }

    /**
     * Re-issues the three bypassing channels so a `setBypassDnd(true)` the
     * platform rejected before this app held `ACCESS_NOTIFICATION_POLICY` is
     * honored once it does.
     *
     * The platform only honors a channel's bypass flag from a caller that
     * currently holds policy access; a channel created without it keeps
     * `bypassDnd = false` regardless of what was requested, silently, and
     * [ensureChannels]'s once-per-process guard means the ordinary construction
     * path — `warm()` at app startup, well before onboarding can have granted
     * anything — never asks again (Codex, PR #92). So this is unconditional,
     * called from wherever the app already reconciles policy access (never the
     * arm path, which cannot pay for this IPC): `createNotificationChannel` on
     * an existing channel is a no-op for whatever hasn't changed, so a call that
     * finds nothing to fix costs a couple of cheap binder round trips and
     * nothing else.
     */
    fun reapplyDndBypass() {
        runCatching { createChannels() }.onFailure {
            Log.e(TAG, "Reapplying the DND-bypass channels failed; a later reconciliation retries.", it)
        }
    }

    /**
     * Closes the one gap [reapplyDndBypass]'s own call sites don't reach: an
     * out-of-band grant, where the user grants Do Not Disturb access directly
     * from system Settings while neither `MainActivity` nor `SnoozeService` is
     * alive to notice, followed by the very first arm of a process that has
     * never observed the change (Codex, PR #92). `ACTION_ARM` deliberately
     * skips `SnoozeService.reconcilePolicyAccess` — the arm-path rule bars
     * policy IPC ahead of the tap — so that reconciliation never runs before
     * these notifications do.
     *
     * Called only from [showOngoing] and `showStuckRule()`, each immediately
     * before it posts — never from `SnoozeService.armWithCap()`, which tried
     * that and twice found the same durability problem: a refused arm can
     * still have left `STATE_TRUE` on the rule (SPEC.md §7.1) and cascade
     * straight into `beginRelease()`, and an attempt placed ahead of either
     * that call's own durable write or the arm's record save (Codex, PR #92,
     * both rounds) risked losing exactly the write meant to survive a process
     * death. Calling from the two posting sites instead means the attempt
     * never sits ahead of anything durable — only ahead of the post it is
     * fixing up for — and is still safe for the arm-path rule: `beginArming`
     * has already made its zen-state IPC by the time either site's post-path
     * reaches this, so a couple of binder round trips here cost nothing the
     * tap-to-silence stretch depends on.
     *
     * Attempted once per process, like [ensureChannels], and only marked done
     * once access is actually held — checked directly, because a caught
     * exception is the wrong signal here. `createNotificationChannel` does not
     * throw for a caller lacking `ACCESS_NOTIFICATION_POLICY`; it returns
     * normally while the platform silently keeps `bypassDnd = false` (that is
     * the whole reason this method exists). A tile tap before the user has
     * ever granted access reaches this just as surely as a granted one does,
     * and treating that "success" as done would leave the guard permanently
     * satisfied over channels that were never actually fixed (Codex, PR #92).
     * Checked before attempting, too, so a no-access arm doesn't spend binder
     * calls achieving nothing. After the first *access-holding* attempt the
     * service's own receiver is registered anyway, and every later grant is
     * caught by [reapplyDndBypass]'s regular call sites instead.
     */
    fun reapplyDndBypassOnce() {
        if (bypassReapplyAttempted) return
        // Contained like every other read here, and with more at stake than
        // most: called from a posting method right after the zen rule has
        // already gone STATE_TRUE, so an escaping exception here would not
        // just skip a convenience — it would unwind the caller before it
        // posts, over a phone DND has already silenced (Codex, PR #92).
        // Treated the same as "not granted": the guard stays false, so a
        // later arm or reconciliation retries.
        val granted = runCatching { manager?.isNotificationPolicyAccessGranted }.getOrElse {
            Log.e(TAG, "Reading policy access failed while reapplying the DND bypass; a later attempt retries.", it)
            null
        }
        if (granted != true) return
        runCatching { createChannels() }.fold(
            onSuccess = { bypassReapplyAttempted = true },
            onFailure = {
                Log.e(TAG, "Reapplying the DND-bypass channels failed; a later arm or reconciliation retries.", it)
            },
        )
    }

    /**
     * Whether anything this app posts would actually reach the shade.
     *
     * Holding `POST_NOTIFICATIONS` is not the same as being heard: the user can
     * switch the app off wholesale in Settings or block either channel
     * individually, and the system then drops the post silently. The setup row
     * would otherwise say `Allowed` over a snooze whose countdown, `End now`
     * and failure messages were all going nowhere (flagged by Codex on PR #18)
     * — principle 2's failure on the screen that exists to prevent it.
     *
     * Three channels count, and none of them is optional: the ongoing one is
     * the only visible state a 1×1 tile has (SPEC.md §4.2), the ended one
     * carries every reason a snooze stopped (§4.5), and the urgent one is the
     * sole way back from a phone that may still be silenced (§5.7). The
     * "ending soon" warning's is the one left out, deliberately: switching it
     * off is how a user turns the warning off (§4.3), and the snooze is just
     * as reachable without it.
     *
     * **A missing channel counts against us**, which is why this is an instance
     * method rather than a static read of the manager. Constructing this class
     * has already run [ensureChannels], so by the time the check happens the
     * channel is either there or its creation was refused — and a refusal is a
     * degraded state, not a neutral one, since posting to a channel that does
     * not exist throws (also Codex, PR #18, on a first version that read null
     * as "not created yet, will be fine").
     *
     * Off the arm path — only the app screen asks this, after its first frame —
     * so the binder calls are affordable here.
     */
    fun canReachTheUser(): Boolean {
        val manager = manager ?: return false
        if (!manager.areNotificationsEnabled()) return false
        return listOf(CHANNEL_ACTIVE, CHANNEL_ENDED, CHANNEL_URGENT).all { id ->
            val channel = manager.getNotificationChannel(id)
            channel != null && channel.importance != NotificationManager.IMPORTANCE_NONE
        }
    }

    /**
     * The user-facing reason behind a degraded mode, resolved for this
     * context. Which causes earn a line — and why the others don't — is
     * [degradationReasonRes]; the main screen reads the same mapping so the
     * two surfaces cannot disagree about the same snooze.
     */
    private fun reasonFor(cause: DegradationCause?): String? =
        degradationReasonRes(cause)?.let(context::getString)

    /**
     * What to say about the ceiling in force, or null when there is nothing to
     * say (SPEC.md §5.9; Codex, PR #176).
     *
     * The ceiling failing is something the user *hears* — an allowed caller
     * ringing when they chose vibrate — so the ongoing card is where it belongs;
     * the debug log alone only reaches someone who already knows to share it.
     *
     * Observed, not remembered: it re-reads the live mode on every post, so it
     * covers a refused borrow and a ringer the user turned back up mid-snooze
     * with one mechanism, and goes away by itself when either is put right.
     * One `AudioManager` read, contained, and only after the rule is on — the
     * card is posted from the arm path.
     */
    private fun ringerShortfall(snooze: ActiveSnooze): String? = runCatching {
        when (val shortfall = AudioRingerController.default(context).shortfall(snooze.identity)) {
            null -> null
            // A ceiling in force over a mode nothing could read: it is not
            // holding, and which mode the phone is in is the unknown part — so
            // the clause hedges rather than naming one (Codex, PR #176).
            RingerShortfall.Unknown -> context.getString(R.string.ongoing_cause_ringer_unknown)
            is RingerShortfall.Louder -> context.getString(
                when (shortfall.mode) {
                    RingerMode.NORMAL -> R.string.ongoing_cause_still_ringing
                    // A `Silent` ceiling over a vibrating phone. Named rather
                    // than lumped in with ringing, because "still ringing" over
                    // a phone that is buzzing is simply wrong.
                    RingerMode.VIBRATE -> R.string.ongoing_cause_still_vibrating
                    // Nothing is louder than silent, so `shortfall` never
                    // returns it; named so a fourth mode cannot ship rendering
                    // as one of these.
                    RingerMode.SILENT -> return@runCatching null
                },
            )
        }
    }.getOrElse {
        SnoozeDebugLog.failure(it, "ringer: could not tell whether the ceiling is holding; the card says nothing")
        null
    }

    /**
     * Posts or re-posts the ongoing card.
     *
     * @param silent post without alerting even if this turns out to be the
     *   platform's first sight of the card. `setOnlyAlertOnce` quiets an
     *   *update*, and a card that is genuinely up is updated — but after a
     *   refused post, or a reboot (which clears the shade), the next post is a
     *   new notification, and on a channel that bypasses Snoozemo's own DND it
     *   would sound or vibrate mid-snooze (Codex, PR #186, twice: the warm
     *   backstop restate, and the cold restore's own transition that runs
     *   ahead of it). So the default is silent, and **only the arm's own post
     *   passes `false`**: that is the one moment the alert belongs to, the
     *   user having just tapped, and every other caller — a state transition,
     *   a restore, a clock change, a tracking change, the backstop, a late
     *   notification grant — is restating a card the user was already shown.
     */
    fun showOngoing(snooze: ActiveSnooze, silent: Boolean = true) =
        showOngoing(snooze, onlyIfGeneration = null, silent = silent)

    /**
     * @param onlyIfGeneration when set, the post is abandoned if the displayed
     *   card has *changed at all* since that generation was observed — taken
     *   down, or replaced by a newer post. Only the calendar worker passes it,
     *   and it is the one caller that needs it: every other `showOngoing` runs
     *   on the service's own thread, which is where teardown runs too, so
     *   those are already serialized against it.
     *
     *   It guards the *first* post only. The follow-up below, if the offer
     *   moved, guards against the generation that first post wrote — which is
     *   the state it is actually correcting.
     */
    private fun showOngoing(snooze: ActiveSnooze, onlyIfGeneration: Long?, silent: Boolean = true) {
        reapplyDndBypassOnce()
        // Read once and threaded through both halves below, so a grant landing
        // between them cannot build a card from one answer and cache the other.
        // `checkSelfPermission` is a local package-manager cache hit rather
        // than a binder round trip, which is why it is affordable here at all —
        // the same reading the settings rows already rely on.
        val calendarReadable = NextMeetings.isReadable(context)
        val builtWith = cachedOfferFor(snooze, calendarReadable)
        // Read here rather than inside `buildOngoing`, which stays a pure
        // function of its arguments, and read *once* so the two posts below
        // cannot disagree about the same card.
        val ringerShortfall = ringerShortfall(snooze)
        // Once, beside the ringer's reading and for its reason: the follow-up
        // post below must not build a card from a newer answer than the one it
        // is correcting.
        val unprotected = ongoingForegroundHost?.watchIsUnprotected() == true
        // And this one, for the same reason and through the same seam: the
        // controller is asked once so both posts describe the same moment.
        val atAnchorWifi = ongoingForegroundHost?.atAnchorWifi() == true
        // And the grace deadline, once, for the same reason.
        val graceDeadlineMs = ongoingForegroundHost?.graceDeadlineMs()
        // Once, for the same reason: the follow-up post below must not build a
        // card from a newer reading than the one it is correcting, or the two
        // posts would differ in a second way nobody asked about.
        val departure = DepartureObservations.latest()
        // Decided once, for the card's top row and the tile alike: the row
        // reads the clock for freshness, so deciding it twice could put a
        // distance on the tile that the card had already dropped (Codex,
        // PR #323). The tile's copy is handed over only with a post that goes
        // ahead (see [postOngoing]), so a card the generation guard rejects
        // cannot leave its readout behind.
        val readout = distanceRow(snooze, departure, atAnchorWifi)
        val startedAtMs = snooze.startedAt.toEpochMilli()
        betweenReadAndPost()
        val posted = postOngoing(
            buildOngoing(snooze, builtWith, ringerShortfall, silent, readout, unprotected, graceDeadlineMs),
            onlyIfGeneration,
            readout = startedAtMs to readout,
        )
        // The cache is read above but written under the lock this post takes,
        // so the worker can commit an answer in between and lose its own
        // repost to this one — the newer post wins the generation, and the
        // card standing is the one built from the older answer. Asking again
        // afterwards is what closes that: the read now cannot be earlier than
        // the post, so an answer that beat us here is visible, and one that
        // arrives later still has its own repost to make.
        //
        // Bounded at one extra post, and only when the answer actually moved.
        // It reposts rather than recursing, so nothing re-reads the calendar
        // and nothing can chain: a card built from what the cache says after
        // the post is the freshest card there is to build.
        if (posted != null) {
            val settled = cachedOfferFor(snooze, calendarReadable)
            if (settled != builtWith) {
                betweenReadAndPost()
                postOngoing(
                    buildOngoing(snooze, settled, ringerShortfall, silent, readout, unprotected, graceDeadlineMs),
                    onlyIfGeneration = posted,
                    readout = startedAtMs to readout,
                )
            }
            armOfferExpiry(settled)
        }
        // After the card is up, never before it: this is a binder query into
        // another app's provider and the notification is on the arm path
        // (SPEC.md §4.1, §6.9). A first arm therefore shows two actions and
        // gains the third a moment later, which is the same trade the screen
        // makes everywhere else — show now, fill in when ready.
        refreshOfferIfUnknown(snooze, calendarReadable)
    }

    /**
     * How much further this snooze needs before it ends, for the card's top
     * row (`SPEC.md` §4.6).
     *
     * **Remaining, not distance away.** It sits beside the platform's own
     * countdown, so the two read as one answer to "how much longer" only if
     * both count toward zero. The meters still to go are a property of *this*
     * reading rather than of the anchor — the test subtracts the combined
     * uncertainty before comparing, so a vague fix genuinely needs more ground
     * than a sharp one, and naming the nominal radius would promise a departure
     * the current fix could not deliver.
     *
     * **`Wi-Fi` while the anchor's own network is associated** (maintainer,
     * 2026-09-08). Not a distance, because there is none to have: `Presence`
     * asks location for nothing while Wi-Fi is answering (SPEC.md §6.7), so
     * the readings stop and the row would fall silent at the freshness window
     * with nothing to say why. Naming the reason turns a blank into an answer
     * — and it is the *stronger* answer, since Wi-Fi association is what ends
     * this snooze's uncertainty, not a number counting toward a threshold.
     * Ahead of a non-qualifying reading for the same reason: a distance still
     * fresh from just before the association would be the weaker of two true
     * things. **Behind a qualifying one**, though — that is the one case where
     * the network is not the stronger answer, because the engine has evidence
     * of departure and is actively distrusting Wi-Fi to check it.
     *
     * **Null unless there is something true to say.** Three ways:
     * - Not [TrackingMode.FULL]. The other modes are measuring no distance at
     *   all, so a number from the last fix before tracking degraded would
     *   explain a threshold that is no longer what ends this snooze — the same
     *   rule `MainScreen` applies to the same reading.
     * - No reading yet, or a stale one. A distance from ten minutes ago is
     *   worse than no distance, and the resting duty cycle (§6.7) can leave a
     *   gap that long on a phone that has not moved.
     * - Qualifying already, where the answer is `Leaving?` rather than a
     *   distance (maintainer, 2026-09-08). This row is reached **only** in the
     *   uncertain case — a fix unambiguously beyond the radius ends the snooze
     *   outright without passing through it (SPEC.md §6.6) — so what is being
     *   named is one qualifying fix waiting on a second thirty seconds later,
     *   which can still revert. `Leaving?` is about the user rather than the
     *   engine's process, stays true if the confirmation does not land, and
     *   carries the doubt in its punctuation instead of promising an ending the
     *   countdown beside it still says is hours away.
     *
     * **The number and its unit, nothing else** (maintainer, 2026-09-08). The
     * countdown beside it carries no label, so a distance that explained itself
     * would be the only words in a row that is otherwise two numbers. The
     * qualifying case is the one exception, because there is no quantity to
     * print: `remainingM` is zero there, and `0 m` sitting still for the
     * thirty-second confirmation would read as stuck rather than as nearly
     * done.
     *
     * The clock is read here rather than passed in because freshness is a
     * property of *now*, not of the post: this card is rebuilt on every
     * reading, and a value captured earlier would age against a check that
     * thinks it is current. It is read **once per card**: the card's top row
     * ([distanceSubText]) and the tile's readout (`Until you leave · 45 m to
     * go`) both take this one answer, so a reading ageing out between two
     * reads cannot leave them disagreeing (Codex, PR #323).
     */
    private fun distanceRow(
        snooze: ActiveSnooze,
        departure: DepartureObservation?,
        atAnchorWifi: Boolean,
    ): TileReadout? {
        // `effectiveMode` like the lines above: nothing is measuring a distance
        // for a snooze the user narrowed to its timer. `stopDepartureWatch`
        // clears the last reading too, so this is the second of two — the
        // reading cannot be stale here, and the line cannot appear at all.
        if (snooze.effectiveMode != TrackingMode.FULL) return null
        // Nor while only the backstop watches (SPEC.md §6.10; Codex, PR #312):
        // the worker that wrote that never clears the last reading, so one from
        // the service that has since gone could still read as fresh.
        if (snooze.effectiveDegradation == DegradationCause.BACKGROUND_CHECKS_ONLY) return null
        val reading = departure?.takeIf { it.isFresh(SnoozeClock.read().uptimeMillis) }
        // Ahead of the network, and only this case is (Codex, PR #229). A
        // geofence exit escalates to `CHECKING` *without* clearing the
        // association — `Presence.escalate` does that deliberately, since the
        // two subsystems disagreeing is exactly when a fix is worth taking — so
        // a qualifying fix can arrive while Wi-Fi still reads as associated.
        // Saying `Wi-Fi` there would claim the network had settled a question
        // the engine is in the middle of distrusting, and would hide a
        // departure that is one fix from ending the snooze.
        if (reading?.qualifies == true) return TileReadout(TileReadout.Kind.LEAVING)
        if (atAnchorWifi) return TileReadout(TileReadout.Kind.ON_WIFI)
        if (reading == null) return null
        // A reading whose numbers are not numbers has no row, for the same
        // reason it has no sentence on the screen: the alternative is
        // formatting a value that throws, on a card being rebuilt under a
        // snooze that has to keep running (Codex, PR #244).
        if (!reading.isReportable) return null
        val unit = distanceUnitFor(context.resources.configuration)
        // Rounded no finer than this fix can resolve, the same rule and the
        // same step the main screen's sentence uses — the user sees both at
        // once, so a row disagreeing with the screen about how sharp the same
        // reading is would be worse than either being coarse.
        val step = unit.step(reading.uncertaintyM)
        return TileReadout(
            TileReadout.Kind.DISTANCE,
            distanceText(context, unit, unit.toGo(reading.remainingM, step), step),
        )
    }

    /**
     * The card's wording of [distanceRow]: the number and its unit, `Wi-Fi`, or
     * `Leaving?`. The tile words the same row its own way (`TileSnapshot`).
     */
    private fun distanceSubText(row: TileReadout?): String? = row?.let {
        when (it.kind) {
            TileReadout.Kind.LEAVING -> context.getString(R.string.ongoing_distance_leaving)
            TileReadout.Kind.ON_WIFI -> context.getString(R.string.ongoing_distance_wifi)
            TileReadout.Kind.DISTANCE -> it.distance
        }
    }

    /**
     * The ongoing card as it would look for [snooze], offering [until].
     *
     * Split from posting it so this part — string lookups and three
     * `PendingIntent` binder calls — happens *outside* the lock that serializes
     * the post against teardown. The offer is a parameter rather than a cache
     * read so that the caller decides which answer the card is built against,
     * and so this stays a pure function of its arguments.
     */
    /**
     * **No defaults, deliberately** (Codex, PR #230). The follow-up post above
     * rebuilds this card when the calendar answer moves, and a defaulted
     * parameter it forgot to forward silently replaced the standing card with
     * one missing that state — which the refusal clause made visible, since a
     * refusal that stays refused flips nothing and so queues no corrective
     * repost. Every one of these is a *reading taken once* in [showOngoing] and
     * threaded through both posts; a default is an invitation to build the
     * second card from less than the first.
     */
    private fun buildOngoing(
        snooze: ActiveSnooze,
        until: Instant?,
        ringerShortfall: String?,
        silent: Boolean,
        distanceRow: TileReadout?,
        unprotected: Boolean,
        graceDeadlineMs: Long?,
    ): android.app.Notification {
        // **`Timer only` says nothing true while the movement exit is armed.**
        // The clause further down appends `, or when you move`, so the two
        // composed read `Timer only, or when you move` — a card contradicting
        // itself in six words (Codex, PR #267). Reachable from a chosen time
        // followed by `Until I move`, and from a snooze that degraded past
        // departure tracking with the movement exit already on. The movement
        // exit is then the only end condition worth naming: the timer is the
        // countdown this card already carries.
        //
        // Narrower than the screen's rule, deliberately. `MainScreen` drops
        // the mode *and its cause* for any motion snooze (maintainer,
        // 2026-09-11); this drops only a mode that claims to be alone, so a
        // snooze still watching for a departure goes on naming both exits —
        // which is what the clause below exists for.
        val motionIsTheOnlyNamedExit =
            snooze.endsOnMotion && snooze.effectiveMode == TrackingMode.DURATION_ONLY
        // `effectiveMode`, not `mode`: a snooze whose user chose a time ends
        // on its timer whatever the machinery could still watch for, and a card
        // promising `Ends when you leave` over one is an exit the user cannot
        // predict (principle 2).
        // Only the backstop is watching (SPEC.md §6.10): still a departure
        // exit, so not `Timer only`, but not the watch `Ends when you leave`
        // promises either. It names no lowered mode, so no reason is joined.
        val backgroundChecksOnly =
            snooze.effectiveDegradation == DegradationCause.BACKGROUND_CHECKS_ONLY
        val body = if (motionIsTheOnlyNamedExit) {
            context.getString(R.string.ongoing_ends_when_you_move)
        } else if (backgroundChecksOnly) {
            context.getString(R.string.ongoing_checking_less_often)
        } else when (snooze.effectiveMode) {
            TrackingMode.FULL -> context.getString(R.string.ongoing_ends_when_you_leave)
            // Says what it can actually do, not what it wishes it could.
            TrackingMode.WIFI_ONLY -> context.getString(R.string.ongoing_wifi_only)
            // Unverifiable, not "tracking" — the label above this one is what
            // Wi-Fi tracking actually looks like, and this is what happens
            // the instant that stops being true (SPEC.md §6.6).
            TrackingMode.WIFI_GRACE -> context.getString(R.string.ongoing_wifi_grace)
            TrackingMode.DURATION_ONLY -> context.getString(R.string.ongoing_timer_only)
            // The anchor has not landed yet, so there is no mode to report —
            // and this card is posted before capture starts (`armWithCap`),
            // which is how it came to say `Timer only` for the whole window on
            // snoozes that went on to track perfectly (Codex, PR #221).
            TrackingMode.SETTLING -> context.getString(R.string.ongoing_settling)
        }
        // Appended only where a reason adds something. FULL carries no cause
        // by construction (`SnoozeController.modeFor` maps a null degradation
        // straight to the anchor's own capability), and WIFI_GRACE is excluded
        // deliberately: `Wi-Fi lost — ending soon` already names the thing
        // that matters, and stacking a second em-dashed clause onto a state
        // that resolves in minutes buys nothing for the length it costs
        // (AGENTS.md, *Concise copy*).
        val withReason = when (snooze.effectiveMode) {
            TrackingMode.WIFI_ONLY, TrackingMode.DURATION_ONLY ->
                // `effectiveDegradation`, matching the `effectiveMode` this
                // very `when` is over: a snooze the user narrowed to its timer
                // reads `DURATION_ONLY` here, and pairing that with a cause the
                // record still carries said `Timer only — weak signal` over a
                // choice the user made deliberately (Codex, PR #267).
                reasonFor(snooze.effectiveDegradation)?.let {
                    context.getString(R.string.ongoing_degraded_reason, body, it)
                } ?: body
            // SETTLING carries no cause for the same reason FULL doesn't:
            // nothing has degraded, and an arming record can still hold the
            // previous snooze's cause.
            TrackingMode.FULL, TrackingMode.WIFI_GRACE,
            TrackingMode.SETTLING -> body
        }
        // A second, independent clause, and independent on purpose: the mode
        // above says whether the snooze will end correctly, and this says
        // whether it is as quiet as the user asked (SPEC.md §5.9). They are
        // different axes, so this is not folded into the exclusions above —
        // `WIFI_GRACE` carries no mode reason by choice and still needs to say
        // that the phone is ringing. Both at once is rare and the extra clause
        // is two words.
        val withRinger = ringerShortfall?.let {
            context.getString(R.string.ongoing_degraded_reason, withReason, it)
        } ?: withReason
        // A third axis, and the only one about the *app* rather than the phone:
        // the mode says what can be watched, the ringer says how quiet it is,
        // and this says whether the watch will survive to do it (Codex,
        // PR #230). Without it a refused foreground service leaves the card
        // claiming a snooze that ends when you leave, while the process it
        // needs can be reclaimed and nothing but the cap would end it — a mode
        // degraded in fact and not in what the user is told, which is the
        // second principle's failure.
        //
        // Only where a mode is claimed that this could falsify. `Timer only`
        // promises nothing a dead process would break, and asks for no
        // foreground service in the first place.
        // **Or a motion exit, whatever the mode says.** `Timer only` promises
        // nothing a dead process would break — which was the whole reason
        // duration-only was excluded — but that stops being true the moment
        // `When I move` is armed on one: the exit then depends on a foreground
        // service, and a `location`-typed promotion is refused outright when
        // the location grant is missing or location services are off (see
        // `SnoozeService.foregroundHost`). That is exactly the snooze where
        // this row is the only answer, so it is exactly the one that must say
        // the watch is unprotected rather than promise an exit twice over.
        // **Or a capture still out**, which the *raw* mode is what reports:
        // a snooze given a time during the arm's anchor capture reads
        // `DURATION_ONLY` through `effectiveMode` while `mode` is still
        // `SETTLING`, and the capture is deliberately left running because its
        // anchor is what `Until I leave` goes back to (SPEC.md §4.4). The
        // service holds the process for exactly that window, so this predicate
        // has to agree with it — suppressing the warning there meant a refused
        // promotion went unsaid on the one snooze whose route home depends on
        // surviving long enough to capture (Codex, PR #267).
        // The predicate lives on the record (`watchProtectionMatters`) so the
        // main screen asks the same question.
        val protectionMatters = snooze.watchProtectionMatters
        val withProtection = if (unprotected && protectionMatters) {
            context.getString(
                R.string.ongoing_degraded_reason,
                withRinger,
                context.getString(R.string.ongoing_watch_unprotected),
            )
        } else {
            withRinger
        }
        // The fourth axis, and the only one the user *chose*: `When I move`
        // (SPEC.md §4.4) is a second exit, so a card that named only the first
        // would be hiding an ending the user has to be able to predict —
        // principle 2, the same reason a degraded mode says so here.
        //
        // **This is also the durable report of an exit a chosen time could not
        // take off** (SPEC.md §4.4). Nothing extra is needed for it: this whole
        // body is derived from the record on every post, so an exit that stayed
        // armed is named for exactly as long as the record carries it, and stops
        // being named the instant it comes off. A separate warning card had to
        // be retired by hand from every site that changes any of that, and was
        // removed for it.
        //
        // Last, after the degradations. Those explain how well the promise
        // above is being kept; this adds a promise of its own, so it reads
        // wrong wedged between a claim and its caveat.
        val withMotion = if (snooze.endsOnMotion && !motionIsTheOnlyNamedExit) {
            context.getString(R.string.ongoing_or_when_you_move, withProtection)
        } else {
            // Already named above, where it replaced a mode that would have
            // claimed to be the only one.
            withProtection
        }
        // A plain timer-only snooze folds its two lines into one headline naming
        // when it ends: "Snoozing" over "Timer only" says nothing the end time
        // doesn't say better (maintainer, 2026-09-12). Only where the body is
        // *exactly* `Timer only` — a snooze with a degraded reason, a ringer
        // shortfall, an unprotected watch or a movement exit has something the
        // headline can't carry, so it keeps the "Snoozing" title and its
        // condition line. The end time is the cap, formatted like the sheet's.
        // Never over `Checking less often` (Codex, PR #312): a timer-mode
        // record can carry it, and folding would hide the line it replaced
        // the mode with.
        val plainTimerOnly = snooze.effectiveMode == TrackingMode.DURATION_ONLY &&
            !snooze.endsOnMotion &&
            !backgroundChecksOnly &&
            withMotion == body
        val notification = android.app.Notification.Builder(context, CHANNEL_ACTIVE)
            .setSmallIcon(DndR.drawable.ic_snooze_mark)
            .setContentTitle(
                if (plainTimerOnly) {
                    context.getString(
                        R.string.snoozing_until_time,
                        formatSheetTime(context, snooze.capExpiresAt),
                    )
                } else {
                    context.getString(R.string.ongoing_title)
                },
            )
            .setContentText(if (plainTimerOnly) null else withMotion)
            // The top row, beside the app name and the countdown below
            // (maintainer, 2026-09-08). Null leaves the row as it was, which is
            // the honest rendering of "no reading yet" — an empty string would
            // reserve space for a number that is not coming.
            .setSubText(distanceSubText(distanceRow))
            .setOngoing(true)
            // This card is reposted on every ARMED/CHECKING transition, which
            // includes presence evidence flip-flopping (ProbablyLeft then
            // StillHere) while a snooze runs — routine updates, not events the
            // user needs alerted to. Without this, each repost would sound or
            // vibrate again on a channel that now bypasses Snoozemo's own DND
            // (§5.7): a snooze that used to be silent by accident (the platform's
            // own filter caught the repeat alert) would otherwise become audibly
            // noisy by design (Codex, PR #92). Only the first post of this id
            // alerts; later ones update the countdown and text quietly — and
            // `silent`, below, covers the case where a later post is the first
            // the platform has seen.
            .setOnlyAlertOnce(true)
            // The countdown is the platform's to run, not ours. Formatting it
            // into the text bakes in the value at post time, and this
            // notification is only rebuilt on a state change — so a snooze armed
            // for eight hours would still read "8h 0m left" seven hours later,
            // which is worse than no countdown because it looks current. The
            // chronometer ticks by itself against an absolute deadline.
            //
            // Translated through the remaining time rather than handed the
            // record's deadline directly. The chronometer counts against the
            // *wall* clock, which is the one frame the record's deadline may no
            // longer be in — after a backwards clock change the two disagree,
            // and the countdown would show hours that the cap has no intention
            // of honoring. `remaining` reconciles them; adding it to wall-now
            // puts the answer back in the frame the platform will tick in.
            //
            // **Only when the cap is a real deadline** (SPEC.md §4.2, §4.4,
            // `capCountdownShown`): the effective end — a chosen timer, or a cap
            // promoted to it — or a shortened chosen cap even behind an exit (the
            // `PARTIAL` removal-failure and interrupted-replacement cases a chosen
            // time can survive an exit in). On a departure or motion snooze whose
            // cap is the passive eight-hour failsafe, a ticking countdown to it
            // fronts a deadline the snooze does not expect to reach; the whole
            // time indicator is dropped (`setShowWhen(false)`, so no corner
            // timestamp stands in for it) and the card says only what ends the
            // snooze.
            //
            // **During Wi-Fi grace the countdown is the grace's** (maintainer,
            // 2026-09-13): [ActiveSnooze.countdown] picks it, or a sooner cap.
            .let { builder ->
                val countdown = snooze.countdown(SnoozeClock.read(), graceDeadlineMs)
                if (countdown != null) {
                    builder
                        .setWhen(System.currentTimeMillis() + countdown.toMillis())
                        .setUsesChronometer(true)
                        .setChronometerCountDown(true)
                } else {
                    builder.setShowWhen(false)
                }
            }
            .setContentIntent(contentPendingIntent())
            .addAction(
                android.app.Notification.Action.Builder(
                    null,
                    context.getString(R.string.action_end_now),
                    trampolinePendingIntent(SnoozeService.ACTION_END, REQUEST_END),
                ).build(),
            )
            // The way to keep snoozing, matched to what ends this snooze
            // (SPEC.md §4.3): `+30 min` for a time — the end-condition
            // sheet's step, so extending uses the same unit as choosing — and
            // `Still here` for a departure, whose cap already sits at its
            // ceiling so the step could only ever answer "at max". Absent when
            // neither would do anything.
            .let { builder ->
                EndingSoon.keepSnoozing(snooze, cause = null)
                    ?.let { builder.addAction(keepSnoozingAction(it, snooze)) }
                    ?: builder
            }
            // `Until 17:00` — the next meeting's end, and only when there is one
            // worth offering (SPEC.md §4.3). Absent rather than disabled where
            // there isn't: a third button that cannot be pressed is a worse
            // answer than two that can, and the calendar being unreadable is the
            // ordinary case, not a failure to report.
            //
            // The time is formatted through the platform's own time format, so
            // it reads 17:00 or 5:00 PM exactly as the rest of the phone does.
            .let { builder ->
                if (until == null) {
                    builder
                } else {
                    builder.addAction(
                        android.app.Notification.Action.Builder(
                            null,
                            context.getString(R.string.action_end_at, formatSheetTime(context, until)),
                            endAtPendingIntent(until, snooze),
                        ).build(),
                    )
                }
            }
            // The platform builder has no silent switch — per-notification
            // sound and vibration are the channel's since API 26 — so this is
            // the same mechanism AndroidX's `setSilent` uses: a child of a
            // group whose alerting belongs to the summary alerts for nothing,
            // summary or no summary (`suppressAlertingDueToGrouping`). A group
            // of one with no summary renders exactly as an ungrouped card, and
            // the next ordinary repost replaces it ungrouped again, quietly,
            // since by then it is an update.
            .let { builder ->
                if (silent) {
                    builder
                        .setGroup(GROUP_SILENT)
                        .setGroupAlertBehavior(android.app.Notification.GROUP_ALERT_SUMMARY)
                } else {
                    builder
                }
            }
            .build()
        return notification
    }

    /**
     * Posts the ongoing card, serialized against [cancelOngoing].
     *
     * The lock exists for one caller: the calendar worker, whose post has to be
     * atomic with the check that the snooze it is for is still running. Without
     * that, a teardown landing between the check and the post leaves `Snoozing`
     * standing over a phone that has been let ring, with nothing scheduled to
     * take it down (Codex, PR #156, second round). Everything under it is a
     * `NotificationManager` call and a preferences read — no binder round trip
     * to another app, and no work that can block for long.
     *
     * [onlyIfGeneration] carries that check the rest of the way. The worker
     * builds outside the lock and posts here, so without it a takedown in that
     * gap would be overwritten by the card it validated a moment earlier — the
     * same failure one step further along the path (Codex, PR #156).
     *
     * **It catches a replacement as well as a takedown**, since
     * [ongoingGeneration] moves on both — which is what stops a repost decided
     * against an older state from overwriting a card posted after it.
     *
     * Every post goes through here, so this is the single place the counter
     * moves in the posting direction; [dropOngoing] is the other.
     *
     * @return the generation this post wrote, or null if it was abandoned. A
     *   caller that needs to follow its own post — [showOngoing], when the
     *   offer moved underneath it — names that value in the follow-up, so the
     *   second post loses to anything that landed between the two rather than
     *   overwriting it.
     */
    private fun postOngoing(
        notification: android.app.Notification,
        onlyIfGeneration: Long? = null,
        readout: Pair<Long, TileReadout?>? = null,
    ): Long? {
        synchronized(ongoingLock) {
            if (onlyIfGeneration != null && onlyIfGeneration != ongoingGeneration) {
                SnoozeDebugLog.event("calendar: the card changed while its rebuild was being built; dropping it")
                return null
            }
            ongoingGeneration++
            ongoingUp = true
            // The tile's readout, queued under this lock so the writes land in
            // the order the cards did and a takedown's clear cannot be
            // overtaken by an older card's write (Codex, PR #323). Off this
            // thread: the store's first use is a disk read, and this card goes
            // up on the arm path (SPEC.md §4.1).
            if (readout != null) {
                val appContext = context.applicationContext
                val (startedAtMs, value) = readout
                tileReadoutWrites.execute {
                    val changed = TileReadoutStore(appContext).write(startedAtMs, value)
                    // Only a readout going away repaints an open tile. The
                    // service repaints on a state change right after posting,
                    // which can read the store before this write lands, so a
                    // transition that removes the readout (a degraded mode, no
                    // distance any more) would otherwise leave the old one up.
                    // A new distance does not: the readout is snapshot-at-open
                    // (SPEC.md §4.2) and the tile does not follow presence
                    // updates (Codex, PR #323, both ways).
                    if (changed && value == null) SnoozeTileBridge.refresh()
                }
            }
            // Through the host first where there is one: a foreground service's
            // notification is posted by `startForeground`, and posting the same
            // id separately would leave two ideas of one card. A host that
            // declines — no foreground service wanted, or the platform refused
            // one — has posted nothing, so the plain path still has to run.
            if (ongoingForegroundHost?.promote(notification) != true) {
                post(ID_ONGOING, notification)
            }
            return ongoingGeneration
        }
    }

    /**
     * The offered meeting end for [snooze], if one has already been read.
     *
     * Keyed by the snooze's identity, its cap, **and** whether the calendar was
     * readable when the answer was reached — the two times at millisecond
     * precision, because that is the precision the record survives a reload at.
     * Comparing `Instant`s exactly means a record built in memory never matches
     * the same record read back from the store, and the cache silently misses
     * on every path that reloads. The first two so the answer cannot
     * outlive what it was computed against — a `+30 min` moves the cap, and a
     * meeting inside the old one may be outside the new. The third because
     * "no permission" is cached as firmly as a time, and a grant arriving
     * mid-snooze would otherwise be answered from that cache for the rest of
     * the snooze — the third action never appearing at all for the snooze the
     * user granted access *for* (Codex, PR #156). Revocation is the same key
     * read the other way: a time offered under a permission the user has since
     * taken back is not one to keep showing.
     */
    private fun cachedOfferFor(snooze: ActiveSnooze, readable: Boolean): Instant? =
        currentOffer(snooze, readable)?.endsAt

    /** The cached answer, unless it is for another snooze or its time is now too close to choose. */
    private fun currentOffer(snooze: ActiveSnooze, readable: Boolean): MeetingOffer? =
        offer?.takeIf { it.matches(snooze, readable) && !it.isSpent(wallNow()) }

    /**
     * Rebuilds the card when the time on its button gets too close to choose,
     * which nothing else reposts for: a snooze can go hours without a state
     * change, and the button would sit there failing on every tap.
     *
     * A listener on a non-wakeup alarm: it costs no battery, since it waits for
     * the phone to be awake, which is before anyone can see the card. Dying
     * with the process is fine too, as a restored snooze posts its card again.
     */
    private fun armOfferExpiry(endsAt: Instant?) {
        if (endsAt == null) return
        val delay = Duration.between(wallNow(), endsAt.minus(ActiveSnooze.MIN_CAP)).toMillis().coerceAtLeast(0L)
        val expiry = AlarmManager.OnAlarmListener { readCalendar.execute(::replaceSpentOffer) }
        synchronized(ongoingLock) {
            disarmOfferExpiry()
            runCatching {
                context.getSystemService(AlarmManager::class.java).set(
                    AlarmManager.ELAPSED_REALTIME,
                    SystemClock.elapsedRealtime() + delay,
                    OFFER_EXPIRY_TAG,
                    expiry,
                    Handler(Looper.getMainLooper()),
                )
                offerExpiry = expiry
            }.onFailure {
                Log.w(TAG, "Arming the refresh of the meeting-end button failed; it may outlast its use.", it)
                SnoozeDebugLog.failure(it, "calendar: the button's refresh was refused")
            }
        }
    }

    private fun disarmOfferExpiry() {
        offerExpiry?.let { context.getSystemService(AlarmManager::class.java).cancel(it) }
        offerExpiry = null
    }

    /** Off the main thread, and guarded like the calendar worker's own repost. */
    private fun replaceSpentOffer() {
        val (live, generation) = synchronized(ongoingLock) {
            val live = if (ongoingUp) ActiveSnoozeStore(context).load() else null
            live?.let { it to ongoingGeneration }
        } ?: return
        SnoozeDebugLog.event("calendar: the offered end is too close to choose; rebuilding the card")
        showOngoing(live, onlyIfGeneration = generation)
    }

    /**
     * Reads the calendar off the main thread and reposts if it found a time.
     *
     * Does nothing when the answer for this exact snooze and cap is already
     * known — which is what keeps the repost below from looping, since by the
     * time it runs the cache covers the card it is rebuilding.
     */
    private fun refreshOfferIfUnknown(snooze: ActiveSnooze, readable: Boolean) {
        if (currentOffer(snooze, readable) != null) return
        if (!readable) {
            // Cached as "nothing", so a card reposted every state change does
            // not re-ask a question whose answer is a permission check — and
            // keyed on that answer, so a later grant is not served from it.
            offer = MeetingOffer(
                snooze.startedAt.toEpochMilli(),
                snooze.capExpiresAt.toEpochMilli(),
                readable = false,
                endsAt = null,
            )
            return
        }
        readCalendar.execute {
            // Asked again here, because the check above happens at *queue*
            // time: two posts in quick succession — two state transitions, or a
            // grant and the repost it triggers — both see no cache and both
            // queue. One thread runs them in order, so by now the first answer
            // may already be in hand, and re-querying for it would be two
            // provider round trips where SPEC.md §4.3 promises one per snooze.
            if (currentOffer(snooze, readable) != null) return@execute
            val now = wallNow()
            val found = MeetingEnd.offerFor(
                snooze,
                NextMeetings.endsBefore(context, snooze, now),
                now,
            )
            // **Atomic with teardown**, which is the whole point of the lock:
            // the check that this answer still belongs to the running snooze
            // and the post that acts on it cannot be separated by a
            // `cancelOngoing` landing between them. Without that, a departure
            // or the cap arriving in the gap leaves `Snoozing` standing over a
            // phone that has just been let ring, with nothing scheduled to take
            // it down (Codex, PR #156, second round).
            //
            // Two things are checked, because neither covers the other. The
            // **generation** catches a teardown that cancelled the card before
            // erasing the record, which a record check alone reads as a snooze
            // still running. The **record** catches a replacement, which no
            // cancel accompanies — and its cap as well as its identity, since a
            // `+30 min` mid-query makes this answer stale rather than wrong.
            //
            // Compared at millisecond precision, because that is the precision
            // the record survives at: the store writes epoch millis, so an
            // in-memory `Instant` carrying finer precision than a reload can
            // return would never match itself and the third action would never
            // appear at all. The service's own identity check crosses the same
            // boundary the same way.
            //
            // Dropped rather than cached when it does not match, so an answer
            // for a snooze that is over cannot clobber the entry belonging to
            // the one that replaced it.
            // The record to rebuild from when this answer's own card is stale,
            // handled after the lock is released — see below.
            val postFor = synchronized(ongoingLock) {
                val live = ActiveSnoozeStore(context).load()
                // Re-read rather than trusted from the top of `showOngoing`: a
                // revocation during the query would otherwise let this commit
                // `readable = true` over the `false` the lifecycle refresh just
                // cached, and post a three-action card built under a permission
                // the user has taken back (Codex, PR #156).
                if (!NextMeetings.isReadable(context) ||
                    live == null ||
                    live.startedAt.toEpochMilli() != snooze.startedAt.toEpochMilli() ||
                    live.capExpiresAt.toEpochMilli() != snooze.capExpiresAt.toEpochMilli()
                ) {
                    SnoozeDebugLog.event(
                        "calendar: the snooze changed while its meeting end was read; dropping it",
                    )
                    return@execute
                }
                // Cached first, and against the identity alone: the meeting
                // end does not depend on anything else about the record, so it
                // is a valid answer for this snooze whether or not the card
                // below gets posted.
                offer = MeetingOffer(
                    snooze.startedAt.toEpochMilli(),
                    snooze.capExpiresAt.toEpochMilli(),
                    readable = true,
                    endsAt = found,
                )
                // Nothing is carried across the gap but the *answer*. The
                // record to build from is the one loaded here, and the card
                // itself is built by the repost below, from that record — so
                // there is no captured card that can be stale by the time it
                // is posted, and no list of fields to keep in step with what
                // the card reads. That list, and the two windows it could not
                // close, are what this replaced (`TODO.md`, *Calendar action:
                // the last freshness windows*).
                //
                // Two facts decide whether to repost at all, and they are
                // separate questions rather than one counter answering both:
                //
                // **Is a card up?** A teardown cancels the card before erasing
                // the record, so the record alone reads as a snooze still
                // running; reposting into that window would put `Snoozing`
                // back over a phone that has just been let ring. `ongoingUp`
                // is the direct answer, maintained under this same lock.
                //
                // **Has the card changed since?** [ongoingGeneration], read
                // here and named in the repost, so anything landing in the gap
                // — a newer post or a takedown — abandons this one instead of
                // overwriting it.
                //
                // **Does the answer change the card?** No meeting means the
                // rebuilt card carries exactly what is already displayed, so
                // the repost can only do harm: the record it builds from is
                // the *persisted* one, and `onTrackingChanged` posts the
                // correct in-memory card even when its `store.save` is refused
                // — so in that window a repost that adds nothing puts the
                // pre-degradation mode line back (Codex, PR #161). The
                // condition is about this worker's own answer, not about what
                // the card reads, so it is not the field list this change
                // removed: nothing has to be added here when the card learns
                // to show something new.
                //
                // Reposting when there *is* an answer stays unconditional, and
                // that is the cost this shape trades for: about four binder
                // calls off the main thread, invisible to the user, since the
                // card is `setOngoing` + `setOnlyAlertOnce` with a stable
                // `setWhen` and so neither alerts nor re-sorts.
                if (ongoingUp && found != null) live to ongoingGeneration else null
            }

            // Outside the lock — this is where the three `PendingIntent`
            // binder calls happen, and holding the lock across them would put
            // the service's main thread behind this worker.
            //
            // Safe from looping: the offer is cached above, so this pass finds
            // it, posts, and its own `refreshOfferIfUnknown` returns on the
            // cache hit.
            //
            // A card that wins the race against this one is never the poorer
            // for it — but only because [showOngoing] asks again after its own
            // post. The cache write above is under the lock; the *read* that
            // built the winning card was not, so a card built before this
            // section can still post after it, take the generation, and leave
            // this repost abandoned. Its own re-read is what recovers the
            // action, since a read that follows its post cannot miss a write
            // that preceded it.
            postFor?.let { (live, generation) ->
                betweenAnswerAndRepost()
                showOngoing(live, onlyIfGeneration = generation)
            }
        }
    }

    /**
     * Takes the ongoing notification down without claiming a snooze ended.
     *
     * For the arm that never took: [showOngoing] has already run by then, since
     * the record and the notification go up before the rule (SPEC.md §4.1), so
     * something has to remove the "Snoozing" the user can see over a phone that
     * is about to ring.
     */
    fun cancelOngoing() = dropOngoing()

    /**
     * Posts the card from outside the service — the backstop worker — for a
     * snooze still running, creating it if it is missing (TODO.md, Codex on
     * PR #312: a live snooze whose card was never posted, or was cleared by a
     * reboot whose restore was then refused, had its mode lowered with nothing
     * on screen saying so).
     *
     * Under [ongoingLock], [stillLive] has to hold; the generation read there
     * is named in the post, so a takedown landing between this check and the
     * post abandons it, the way the calendar worker's repost is guarded.
     *
     * **Creating, not only reposting, rests on the order every ending keeps**:
     * the record stops reading as live *before* the card comes down. The
     * service forgets it before [showEnded], the no-service release marks it
     * released first, and a foreign record never reads as live at all. So
     * while [stillLive] holds under this lock, no ending has taken the card
     * down yet, and one that does so later bumps the generation this post
     * names. `TeardownOrderTest` pins that order for both release paths.
     *
     * @return whether the post went ahead.
     */
    fun postIfStillLive(snooze: ActiveSnooze, stillLive: () -> Boolean): Boolean {
        val generation = synchronized(ongoingLock) {
            if (stillLive()) ongoingGeneration else null
        }
        if (generation == null) {
            SnoozeDebugLog.event("worker post skipped: the snooze ended or changed")
            return false
        }
        if (!ongoingUp && !isOngoingShowing()) {
            SnoozeDebugLog.event("worker post: the card was missing; posting it")
        }
        showOngoing(snooze, onlyIfGeneration = generation)
        return true
    }

    private fun isOngoingShowing(): Boolean =
        runCatching { manager?.activeNotifications?.any { it.id == ID_ONGOING } == true }
            .getOrElse {
                // Unreadable: treat as down, which skips a repost rather than
                // risking one over a card that was taken down.
                SnoozeDebugLog.failure(it, "reading active notifications failed; not reposting")
                false
            }

    /**
     * Takes the ongoing card down, and is the **only** way it comes down.
     *
     * Bumped and dropped under the same lock the calendar worker posts under,
     * so a teardown can never land between that worker's check and its post.
     * The counter is what a *record* check cannot see on its own: a post
     * decided before a teardown, against a record that still read as live,
     * would otherwise land after it. Every ending also makes the record stop
     * reading as live before it gets here ([postIfStillLive] depends on that
     * order), so a decision made after the teardown sees no snooze at all.
     *
     * Every path that removes this card goes through here — the ordinary
     * ending in [showEnded] as much as [cancelOngoing]. A `drop(ID_ONGOING)`
     * that skipped it would leave the most common teardown of all outside the
     * protocol, which is the hole it was built to close (Codex, PR #156).
     */
    private fun dropOngoing() {
        synchronized(ongoingLock) {
            ongoingGeneration++
            ongoingUp = false
            disarmOfferExpiry()
            // Before the cancel, and unconditionally: the platform keeps a
            // foreground service's notification on screen through a `cancel`,
            // so releasing it is what actually lets this card go. Harmless
            // where no service is attached, which is every instance but the
            // running one's.
            ongoingForegroundHost?.demote()
            drop(ID_ONGOING)
            // A warning that the snooze is about to end is false the moment it
            // has, and this is the one takedown every ending reaches.
            drop(ID_ENDING_TIME)
            drop(ID_ENDING_PRESENCE)
            // The tile's readout goes with the card it came from, queued under
            // the same lock as the posts' writes so none can land after it.
            // Its stamp would stop a later snooze reading it anyway; this keeps
            // a finished one from leaving a distance behind on disk.
            val appContext = context.applicationContext
            tileReadoutWrites.execute {
                if (TileReadoutStore(appContext).clear()) SnoozeTileBridge.refresh()
            }
        }
    }

    /**
     * Takes down a failure message that a later success has made false.
     *
     * `setAutoCancel(true)` only dismisses on a tap, so `Couldn't snooze` sits
     * in the shade until the user swipes it — and a second tap that works would
     * otherwise leave it there beside the `Snoozing` card, two notifications
     * contradicting each other about the same phone.
     */
    fun cancelFailure() {
        drop(ID_FAILURE)
    }

    /**
     * Warns that [snooze] is about to end because of [cause] (SPEC.md §4.3,
     * "Ending soon"): a card on its own buzzing channel, carrying `End now`
     * and whichever way of keeping the snooze going would work.
     *
     * Its own card rather than the ongoing one re-alerting, so the warning can
     * come and go — a departure that turns out to be a GPS jump takes it down
     * — without the status card the user relies on flickering, and so the user
     * can turn this off without losing that one.
     *
     * Two ids, one per kind: a timed warning and a presence one can stand
     * together, and each comes down on its own condition clearing.
     * `setOnlyAlertOnce` means a repost of a card still showing — a restated
     * level after a restart — updates it without buzzing again.
     *
     * [graceDeadlineMs] is the controller's live reading, for the Wi-Fi card's
     * countdown; null wherever there is none or nobody can say.
     */
    fun showEndingSoon(snooze: ActiveSnooze, cause: EndingSoonCause, graceDeadlineMs: Long? = null): Boolean {
        reapplyDndBypassOnce()
        val now = SnoozeClock.read()
        val countdown = when (cause) {
            EndingSoonCause.TIME -> snooze.remaining(now)
            // Grace's own deadline, or a sooner cap — what the ongoing card
            // counts down to in the same state.
            EndingSoonCause.WIFI_LOST -> snooze.countdown(now, graceDeadlineMs)
            // The next fix decides, and when it lands is the platform's:
            // there is no honest number to count to.
            EndingSoonCause.LEAVING -> null
        }
        val text = when (cause) {
            EndingSoonCause.TIME -> context.getString(R.string.ending_soon_time, formatSheetTime(context, snooze.capExpiresAt))
            EndingSoonCause.WIFI_LOST -> context.getString(R.string.ending_soon_wifi_lost)
            EndingSoonCause.LEAVING -> context.getString(R.string.ending_soon_leaving)
        }
        val builder = android.app.Notification.Builder(context, CHANNEL_ENDING)
            .setSmallIcon(DndR.drawable.ic_snooze_mark)
            .setContentTitle(context.getString(R.string.ending_soon_title))
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setContentIntent(contentPendingIntent())
            // A backstop for the takedown, not the takedown: every ending
            // drops this card on its way past, but a card outliving the
            // moment it names is the one thing a warning must not do.
            .setTimeoutAfter((countdown ?: LEAVING_TIMEOUT).plus(TIMEOUT_SLACK).toMillis())
            .addAction(
                android.app.Notification.Action.Builder(
                    null,
                    context.getString(R.string.action_end_now),
                    trampolinePendingIntent(SnoozeService.ACTION_END, REQUEST_END),
                ).build(),
            )
        if (countdown != null) {
            builder
                .setWhen(System.currentTimeMillis() + countdown.toMillis())
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
        } else {
            builder.setShowWhen(false)
        }
        EndingSoon.keepSnoozing(snooze, cause)?.let { builder.addAction(keepSnoozingAction(it, snooze)) }
        val posted = post(if (cause == EndingSoonCause.TIME) ID_ENDING_TIME else ID_ENDING_PRESENCE, builder.build())
        SnoozeDebugLog.event("ending soon: warned (%s), posted=%s", cause, posted)
        return posted
    }

    /**
     * Takes down a presence warning whose condition has cleared, returning
     * whether the platform accepted the cancel — the caller's bookkeeping
     * moves only on a yes, so a refused cancel is retried (Codex, PR #330).
     */
    fun cancelPresenceWarning(): Boolean = drop(ID_ENDING_PRESENCE)

    /**
     * The action that keeps [snooze] going, as [EndingSoon.keepSnoozing]
     * chose it.
     *
     * `Still here` is the `Until I leave` row's own request — a departure
     * restore over a running snooze, which takes a fresh place and merges it
     * with the old one ([app.snoozemo.core.AnchorRetake]) — so the card and
     * the row cannot drift into two meanings of the same tap.
     */
    private fun keepSnoozingAction(choice: KeepSnoozing, snooze: ActiveSnooze): android.app.Notification.Action =
        when (choice) {
            KeepSnoozing.PLUS_THIRTY -> android.app.Notification.Action.Builder(
                null,
                context.getString(R.string.action_extend),
                trampolinePendingIntent(SnoozeService.ACTION_EXTEND, REQUEST_EXTEND),
            )
            KeepSnoozing.STILL_HERE -> android.app.Notification.Action.Builder(
                null,
                context.getString(R.string.action_still_here),
                stillHerePendingIntent(snooze),
            )
        }.build()

    fun showEnded(reason: EndReason?) {
        // Through the serialized takedown, not a bare drop: this is the
        // *ordinary* ending, so it is the teardown a stale calendar answer is
        // most likely to race.
        dropOngoing()
        val text = when (reason) {
            EndReason.DEPARTURE -> R.string.ended_departure
            // Its own line rather than sharing `ended_departure`'s. The
            // user asked for this ending, so the card is not explaining a
            // judgment the app made — but they asked for it possibly hours
            // ago, and "you left" over a phone that has not left anywhere is
            // the app describing something that did not happen. Naming the
            // movement is also what makes an over-eager firing legible as
            // one, which is the whole point of the trial (`TODO.md`).
            EndReason.MOVED -> R.string.ended_moved
            EndReason.DURATION_CAP -> R.string.ended_cap
            EndReason.LOST_CAPABILITY -> R.string.ended_lost_capability
            // Neither of these needs a notification: the user just did it and
            // can hear the result. Telling them what they already know is
            // noise, and `DND_TURNED_OFF` is the more emphatic case of it —
            // they turned Do Not Disturb off *because* they wanted the phone
            // back, so a card explaining that the phone is back is worse than
            // nothing (SPEC.md §5.7).
            EndReason.MANUAL, EndReason.DND_TURNED_OFF, null -> return
        }
        post(
            ID_ENDED,
            android.app.Notification.Builder(context, CHANNEL_ENDED)
                .setSmallIcon(DndR.drawable.ic_snooze_mark)
                .setContentTitle(context.getString(text))
                .setAutoCancel(true)
                .build(),
        )
    }

    /**
     * An arm or release that didn't take is never assumed away (SPEC.md §8.2).
     *
     * With one exclusion, and it is about honesty rather than tidiness. A
     * release that fails with [ZenFailure.nothingLeftToRelease] does not leave
     * the snooze running — nothing is silencing the phone, so the controller
     * completes the end. Saying `Couldn't end the snooze — trying again` there
     * would be false twice over: the snooze *did* end, and nothing is going to
     * try again. The ended notification the same transition posts is the true
     * report of what happened.
     *
     * The two named reasons still speak, because their copy stays true and is
     * the actionable part — a user whose access was revoked needs to know that,
     * not just that the snooze stopped.
     *
     * Returns whether the user can now see this. Callers replaying an
     * explanation they owe from an earlier failed arm keep it until this says
     * yes: the message was already dropped once, and a second silent drop
     * spends the last copy of it.
     */
    fun showFailure(failure: ZenFailure, whileArming: Boolean): Boolean {
        val text = when (failure) {
            ZenFailure.NO_POLICY_ACCESS -> R.string.failure_no_access
            ZenFailure.RULE_DISABLED -> R.string.failure_rule_disabled
            ZenFailure.NO_RULE, ZenFailure.PLATFORM_REFUSED, ZenFailure.RULE_TURNED_OFF -> when {
                whileArming -> R.string.failure_could_not_start
                // Nothing owed, deliberately — so "delivered" is the honest
                // answer, not a failure a caller should keep retrying.
                failure.nothingLeftToRelease -> return true
                // Its own id, like the stuck-rule card and for the same class
                // of reason: this is the one one-shot a later event *retires*
                // rather than replaces. A release that eventually works cancels
                // it by id — and on the shared id that cancel would also take
                // down whichever unrelated explanation happened to be posted
                // last, such as the access-revocation message an ending posts
                // moments before completing.
                else -> return post(
                    ID_END_FAILURE,
                    android.app.Notification.Builder(context, CHANNEL_ENDED)
                        .setSmallIcon(DndR.drawable.ic_snooze_mark)
                        .setContentTitle(context.getString(R.string.failure_could_not_end))
                        .setAutoCancel(true)
                        .build(),
                )
            }
        }
        return showOneShot(text)
    }

    /**
     * The arm didn't take, for a reason below the zen rule — the cap alarm
     * wouldn't schedule (SPEC.md §7), or the record wouldn't write (§8.1).
     *
     * Deliberately the same message the zen-rule failures use. Which internal
     * step gave way is a debug-log fact; what the user needs from a notification
     * is that the tile tap did not snooze their phone. Naming the step here
     * produced copy nobody outside the code could parse ("Snooze ended — it
     * couldn't be saved" — saved *where*?).
     */
    fun showCouldNotArm() = showOneShot(R.string.failure_could_not_start)

    /** A reboot couldn't reschedule the cap, so the snooze ended (SPEC.md §8.3). */
    fun showCouldNotResume() = showOneShot(R.string.failure_could_not_resume)

    /** The record wouldn't erase, so it may come back until its cap (SPEC.md §8.1). */
    fun showNotForgotten() = showOneShot(R.string.failure_not_forgotten)

    /**
     * Handing the ringer back has run out of retries, so the user is the only
     * one who can put it right (SPEC.md §5.9 rule 5).
     *
     * Posted from the code that gives up, like [showStuckRule] and for the same
     * reason: no detection after the fact is needed, and once in the shade the
     * card outlives the process that posted it. The snooze has already ended, so
     * the ongoing card — where every other ringer report goes — is gone.
     *
     * **Its own id**, not the one-shots' shared one: an unrelated failure must
     * not replace the only thing telling the user their phone is quiet. And
     * `setAutoCancel` rather than `setOngoing`, unlike the stuck-rule card: a
     * user who has read it should be able to swipe it away.
     *
     * **Tapping it puts the ringer back.** It opens the app with
     * [ACTION_RESTORE_RINGER], and the hand-back runs while the app is visible —
     * the one place Android 17 still lets it run, since background audio
     * hardening silently drops `setRingerMode` from an app with no visible
     * activity and no foreground service, which is every retry this notice
     * follows. Auto-cancel is safe for that: a tap whose hand-back is refused
     * again lands in the idle check, which posts this afresh.
     *
     * [dropRingerStuck] is the other half: a later hand-back makes this untrue,
     * and nothing else would take it down.
     */
    fun showRingerStuck(): Boolean = post(
        ID_RINGER,
        android.app.Notification.Builder(context, CHANNEL_ENDED)
            .setSmallIcon(DndR.drawable.ic_snooze_mark)
            .setContentTitle(context.getString(R.string.failure_ringer_stuck))
            .setContentText(context.getString(R.string.failure_ringer_stuck_body))
            .setContentIntent(restoreRingerPendingIntent())
            // Re-posted on every refused retry round, which runs for hours; it
            // should sound once, when the problem is first reported (Codex,
            // PR #327).
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .build(),
    )

    /**
     * Opens [MainActivity] asking for the ringer back. A plain activity launch
     * from a notification tap, which the platform always allows, and the app
     * being visible is what lets the hand-back through on Android 17.
     */
    private fun restoreRingerPendingIntent(): PendingIntent =
        PendingIntent.getActivity(
            context,
            REQUEST_RESTORE_RINGER,
            Intent(context, MainActivity::class.java)
                .setAction(ACTION_RESTORE_RINGER)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    /** Takes the notice above down once the ringer is back. */
    fun dropRingerStuck() = drop(ID_RINGER)

    /**
     * Every automatic attempt to turn the rule off has failed, so the user is
     * the only exit left — and this is what hands them one.
     *
     * The one notification here that carries an action rather than only an
     * explanation, because the state it describes has nothing else pointing at
     * it: no record (so the tile reads inactive), no alarm, and no obligation
     * left in the process. Without this the app would have silenced the phone
     * and left no way back inside the app at all.
     *
     * **The notification is the durable part.** It is posted at the moment the
     * retries are exhausted — no detection after the fact is needed, since this
     * runs from the code that is giving up — and once in the shade it outlives
     * the process that posted it, with its action still live. That is why this
     * closes the gap without persisting anything: a stored obligation would
     * have to be read back, identified against whatever snooze exists later,
     * and retired when stale, which is the class of state that has repeatedly
     * gone wrong here. This can only fire when the user taps it, and a user
     * asking for Do Not Disturb off is never the wrong thing to do.
     *
     * The copy says *may* deliberately. All that is known is that a write was
     * refused; whether the rule is actually silencing the phone is exactly what
     * could not be determined.
     *
     * A [reapplyDndBypassOnce] attempt first, deliberately, since this is the
     * *only* place on the failed-arm path that makes one: this can post well
     * after the arm that led here — release escalation can retry across
     * several alarm-scheduled rungs before giving up — and without this
     * nothing on that path would ever retry the bypass before the one alert
     * meant to survive a stuck rule posts on a channel that still doesn't
     * bypass (Codex, PR #92). Cheap and self-limiting: a no-op once it has
     * already succeeded.
     */
    fun showStuckRule(): Boolean {
        reapplyDndBypassOnce()
        return post(
            ID_STUCK,
            android.app.Notification.Builder(context, CHANNEL_URGENT)
                .setSmallIcon(DndR.drawable.ic_snooze_mark)
                .setContentTitle(context.getString(R.string.failure_rule_stuck))
                .setContentText(context.getString(R.string.failure_rule_stuck_body))
                // Ongoing, not auto-cancelling, and the reasoning is worth
                // keeping because it went the other way first. This card is the
                // *only* thing pointing at a phone that may be silenced with
                // nothing else able to un-silence it — so letting it be swiped
                // away reopens exactly the dead end it was added to close. That
                // outweighs the annoyance of an insistent notification about a
                // rule that only *might* be stuck.
                //
                // It is not a trap, which is what makes the trade acceptable:
                // `Unsnooze` clears it, and on the harmless reading — the rule
                // was never on — driving an already-off rule off is a no-op
                // that dismisses the card anyway. A successful arm takes it
                // down too, explicitly.
                //
                // Its **own** id, not the shared `ID_FAILURE` the one-shots
                // use, and that is a correctness point rather than tidiness.
                // This is the only notification in the app carrying a way out
                // of a possibly-silenced phone; on the shared id, an unrelated
                // one-shot — the very next tile tap failing early with
                // `Couldn't snooze`, say — would replace the only `Unsnooze`
                // the user had, while the persisted flag went on saying the
                // rule might be stuck.
                //
                // Worth knowing this is a strong hint rather than a lock:
                // Android 14 made ongoing notifications user-dismissible in most
                // cases, and minSdk is 34. What it reliably buys is exclusion
                // from `Clear all`, which is the accidental loss that matters.
                .setOngoing(true)
                // `Unsnooze` rather than `Turn off`, which sat under a title
                // ending in "may still be on" and read as though it dismissed
                // the notification. This one names what it acts on.
                .addAction(
                    android.app.Notification.Action.Builder(
                        null,
                        context.getString(R.string.action_unsnooze),
                        trampolinePendingIntent(SnoozeService.ACTION_RELEASE_STUCK, REQUEST_RELEASE_STUCK),
                    ).build(),
                )
                // The deliberate way out, which is the point of pairing it with
                // `setOngoing`: a swipe is usually an accident, tapping this is
                // not. A user who knows the rule is fine gets rid of the card
                // without being made to drive a release they don't need.
                //
                // A broadcast, not the trampoline: this only takes a
                // notification down, so starting an activity and a service for
                // it would be a visible flash and a process start for nothing.
                .addAction(
                    android.app.Notification.Action.Builder(
                        null,
                        context.getString(R.string.action_dismiss),
                        PendingIntent.getBroadcast(
                            context,
                            REQUEST_DISMISS_STUCK,
                            Intent(context, NotificationActionReceiver::class.java)
                                .setAction(ACTION_DISMISS_STUCK),
                            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                        ),
                    ).build(),
                )
                .build(),
        )
    }

    /** Takes the stuck-rule card down; it has its own id, so this is separate. */
    fun cancelStuckRule() {
        drop(ID_STUCK)
    }

    /**
     * Takes down a `Couldn't end the snooze — trying again` that a confirmed
     * release has made false.
     *
     * `setAutoCancel(true)` only dismisses on a tap, so once the promised retry
     * *does* end the snooze, the card would otherwise sit in the shade beside
     * `Snooze ended` claiming the opposite (flagged by Codex on PR #8). Called
     * wherever the rule is confirmed off — the same set of places the
     * stuck-rule card comes down, because both are claims that it might not be.
     */
    fun cancelEndFailure() {
        drop(ID_END_FAILURE)
    }

    /** `+30 min` couldn't move the cap alarm, so the cap stands where it was. */
    fun showCouldNotExtend() = showOneShot(R.string.failure_could_not_extend)

    /**
     * A time chosen in the end-condition sheet that the cap would not take
     * (SPEC.md §4.4).
     *
     * Its own card rather than [showCouldNotExtend]'s, because the two failures
     * leave the user in different places: a refused `+30 min` means the snooze
     * ends when it always said it would, while this means it ends *later* than
     * the moment they just picked — the one the message has to be about.
     */
    fun showCouldNotSetEnd() = showOneShot(R.string.failure_could_not_set_end)

    /**
     * `Until I leave` could not retake the place: the fresh capture came back
     * less watchable than the anchor the snooze already had, so that one is
     * kept and the snooze still ends on leaving *it*. Said, because the tap
     * reported success the moment it was taken (SPEC.md principle 2).
     */
    fun showCouldNotRetakePlace() = showOneShot(R.string.failure_could_not_retake_place)

    /**
     * A `Still here` tap that did not take — the service would not start, or
     * declined the retake — so the snooze goes on watching the place it had.
     * Not [showCouldNotRetakePlace]'s line: nothing was captured, so "couldn't
     * find where you are" would describe a search that never ran; and not
     * [showCouldNotSetEnd]'s, since the tap named no time (Codex, PR #330).
     */
    fun showCouldNotUpdatePlace() = showOneShot(R.string.failure_could_not_update_place)

    /** `+30 min` with nowhere left to go: the 24 h backstop is absolute (§7). */
    fun showAtMaxDuration() = showOneShot(R.string.extend_at_max)

    /** Returns whether the message reached the shade — see [showFailure]. */
    private fun showOneShot(text: Int): Boolean =
        post(
            ID_FAILURE,
            android.app.Notification.Builder(context, CHANNEL_ENDED)
                .setSmallIcon(DndR.drawable.ic_snooze_mark)
                .setContentTitle(context.getString(text))
                .setAutoCancel(true)
                .build(),
        )

    /**
     * Posts [notification], and never lets a refusal escape.
     *
     * Not a swallowed exception in the sense the error-handling rule bans — the
     * failure is logged and the caller's outcome is chosen deliberately here
     * rather than by default. What it must not do is *propagate*, because of
     * where the first post happens: `showOngoing` runs from the `ARMED`
     * transition, which `beginArming` delivers before returning. A throw there
     * unwinds the arm mid way and leaves a rule that is *on*, plus a record and
     * a cap, with the caller told the arm failed — and the caller's unwind
     * treats a failed arm as nothing to release.
     *
     * So a notification that won't post degrades this snooze to an invisible
     * one; it never turns it into a phantom one. The user still has the tile,
     * which shows `Snoozing` and ends it on a tap, and the cap still fires.
     */
    private fun post(id: Int, notification: android.app.Notification): Boolean =
        runCatching { manager.notify(id, notification) }.fold(
            onSuccess = { true },
            onFailure = {
                Log.e(TAG, "Posting notification $id failed; the snooze continues unseen.", it)
                false
            },
        )

    /** Takes one down, with the same containment [post] has. */
    private fun drop(id: Int): Boolean =
        runCatching { manager.cancel(id) }.fold(
            onSuccess = { true },
            onFailure = {
                Log.e(TAG, "Canceling notification $id failed; it may still be on screen.", it)
                false
            },
        )

    /**
     * Both notification actions go through the trampoline activity rather than
     * straight at the service.
     *
     * The same reasoning the tile already follows, and it applies here for the
     * same reason: a notification action firing `PendingIntent.getService` is
     * *consumed* if the platform or an OEM refuses the background start, and no
     * app code ever learns it was refused. Every other exit in the app — the
     * tile, the screen, the cap alarm's receiver — notices and recovers. These
     * two had no recovery at all.
     *
     * The stakes differ, so the recoveries do. A refused **`End now`** leaves
     * the rule on with the user's exit spent, so the trampoline releases
     * directly. A refused **`+30 min`** strands nothing — the snooze and its
     * cap are untouched and the tap can be repeated — but it must still *say*
     * so, because a button that silently does nothing is the second principle's
     * failure even when the first one is safe.
     *
     * An activity is on the documented exemption list for starting a service.
     * The visible cost is that the shade collapses, as it does for a tile tap.
     */
    private fun trampolinePendingIntent(action: String, requestCode: Int): PendingIntent =
        PendingIntent.getActivity(
            context,
            requestCode,
            Intent(context, TileTrampolineActivity::class.java)
                .setAction(action)
                // Names this surface in the debug log, so an `End now` from the
                // shade is distinguishable from the tile's own — the two are
                // otherwise the same action arriving at the same activity.
                .putExtra(
                    SnoozeService.EXTRA_REQUESTED_FROM,
                    SnoozeService.REQUESTED_FROM_NOTIFICATION,
                )
                // Started from a notification, so there is no task to land in.
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    /**
     * The `Until <time>` action: the same trampoline hop the other two take,
     * carrying the time it is offering and the snooze it was computed for.
     *
     * Through the trampoline for the reason above — a refused background start
     * of a service is consumed silently — and the recovery here is `+30 min`'s
     * rather than `End now`'s: nothing is stranded, since the snooze keeps the
     * cap it already had, but the tap has to say it did nothing.
     *
     * The snooze's identity rides along so the service can decline a tap on a
     * card that outlived the snooze it was posted for. A notification is exactly
     * where that happens: the shade holds the card while the phone is in a
     * pocket, and a snooze that ended and was replaced in between would
     * otherwise take a time chosen for the previous one.
     *
     * One request code, not one per time: `Intent.filterEquals` ignores extras,
     * so `FLAG_UPDATE_CURRENT` rewrites the offer in place rather than leaving a
     * second `PendingIntent` holding a stale one.
     */
    private fun endAtPendingIntent(endsAt: Instant, snooze: ActiveSnooze): PendingIntent =
        PendingIntent.getActivity(
            context,
            REQUEST_END_AT,
            Intent(context, TileTrampolineActivity::class.java)
                .setAction(SnoozeService.ACTION_SET_CAP)
                .putExtra(
                    SnoozeService.EXTRA_REQUESTED_FROM,
                    SnoozeService.REQUESTED_FROM_NOTIFICATION,
                )
                .putExtra(SnoozeService.EXTRA_CAP_EXPIRES_AT, endsAt.toEpochMilli())
                .putExtra(SnoozeService.EXTRA_CHOICE_FOR_SNOOZE, snooze.startedAt.toEpochMilli())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    /**
     * `Still here`: the `Until I leave` request, through the trampoline for
     * the reason every action here takes it, carrying the snooze it was
     * offered for so a card that outlived its snooze retakes nobody's place.
     *
     * Its own request code: it shares `ACTION_SET_CAP` with `Until <time>`,
     * and one code would let either offer rewrite the other's extras.
     */
    private fun stillHerePendingIntent(snooze: ActiveSnooze): PendingIntent =
        PendingIntent.getActivity(
            context,
            REQUEST_STILL_HERE,
            Intent(context, TileTrampolineActivity::class.java)
                .setAction(SnoozeService.ACTION_SET_CAP)
                .putExtra(
                    SnoozeService.EXTRA_REQUESTED_FROM,
                    SnoozeService.REQUESTED_FROM_NOTIFICATION,
                )
                .putExtra(SnoozeService.EXTRA_RESTORE_END, true)
                .putExtra(SnoozeService.EXTRA_CHOICE_FOR_SNOOZE, snooze.startedAt.toEpochMilli())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    /**
     * Tapping the card itself — not one of its actions — opens the app.
     *
     * Straight to [MainActivity], unlike the two actions above: this is a plain
     * foreground activity launch, which the platform always allows from a
     * notification tap, so there is no refused-background-start case for a
     * trampoline to recover from here. `CLEAR_TOP` collapses back onto an
     * existing instance rather than stacking a second one when the app is
     * already open behind the shade.
     */
    private fun contentPendingIntent(): PendingIntent =
        PendingIntent.getActivity(
            context,
            REQUEST_CONTENT,
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    companion object {
        /**
         * Creates the channels ahead of the first tap.
         *
         * Called from `Application.onCreate`, which on the tile path runs when
         * the shade binds the tile — before the tap, not between it and the
         * rule. Off the main thread for the same reason the stores are warmed:
         * this is two binder calls and none of them belong in front of an arm.
         */
        fun warm(context: Context) {
            val thread = Thread {
                // A bare thread has no handler, so anything escaping here takes
                // the process down — including a process that is mid-arm. The
                // construction is contained already; this covers the rest of it
                // (fetching the service, resolving the strings) for a warm-up
                // whose whole purpose is to be optional.
                runCatching { SnoozeNotifications(context.applicationContext) }.onFailure {
                    Log.e(TAG, "Warming the notification channels failed; the service retries.", it)
                }
            }
            warmThread = thread
            thread.start()
        }

        /**
         * The warm-up in flight, kept only so a test can wait for it; see
         * [awaitWarmForTest].
         */
        @Volatile
        private var warmThread: Thread? = null

        /**
         * Waits for the warm-up started by `Application.onCreate` to finish.
         *
         * A test that asserts on the *absence* of a channel is racing it:
         * `Application.onCreate` runs before the test body, but its thread need
         * not, so a channel deleted by the test can be recreated a moment later
         * and the assertion reads the opposite of what the test set up. Nothing
         * in production waits on this — the warm-up is optional by design and
         * the service creates the channels again if it has not run — so this is
         * ordering made explicit for the tests rather than a new guarantee.
         *
         * **Throws rather than returning when the wait runs out** (Codex, PR
         * #217). `Thread.join(millis)` returns normally either way, so a bare
         * join on a loaded runner would let the test proceed with that thread
         * still able to recreate the channel it just deleted — the very race
         * this seam exists to close, back again and now invisible. Failing the
         * test that waited is the honest outcome: the ordering it asked for did
         * not happen.
         */
        @VisibleForTesting
        internal fun awaitWarmForTest(timeoutMillis: Long = WARM_JOIN_MILLIS) {
            val thread = warmThread ?: return
            thread.join(timeoutMillis)
            check(!thread.isAlive) {
                "The notification-channel warm-up was still running after " +
                    "${timeoutMillis}ms, so this test cannot rely on it having " +
                    "finished; a channel it deletes may be recreated underneath it."
            }
        }

        /**
         * Plants the thread [awaitWarmForTest] waits on.
         *
         * Only a test that *is* the wedged warm-up can prove the wait fails
         * rather than returning, and no real warm-up can be made to hang on
         * demand — the same reasoning as the ordering seams below, where the
         * test drives the race rather than hoping for it.
         */
        @VisibleForTesting
        internal fun setWarmThreadForTest(thread: Thread?) {
            warmThread = thread
        }

        /**
         * How long [awaitWarmForTest] waits. Long enough for two binder calls on
         * a loaded CI runner, short enough that a warm-up wedged on something
         * fails the test that waited rather than hanging the suite.
         */
        private const val WARM_JOIN_MILLIS = 10_000L

        /**
         * Whether this process has already created the channels. Process-wide
         * rather than per-instance because the service builds its own instance
         * on every start, and the point is to pay for them once.
         */
        @Volatile
        private var channelsCreated: Boolean = false

        /** Guards [reapplyDndBypassOnce]; process-wide for the same reason [channelsCreated] is. */
        @Volatile
        private var bypassReapplyAttempted: Boolean = false

        /**
         * Test-only: clears both once-per-process guards, the same way
         * `TestSnoozeService.reset()` clears its own statics — real production
         * code never sees a second process to leak across, so nothing else
         * resets these.
         */
        /**
         * Test seam: runs after the answer is cached and before the repost.
         *
         * A no-op in production. The gap it opens is the one the generation
         * guard exists for — a post or a takedown landing between the record
         * being loaded and the card being posted — and it is not reachable any
         * other way, since both halves are inside one runnable. The same
         * reasoning as [readCalendar]: the test *is* the race, so it drives the
         * ordering rather than hoping for it.
         */
        @Volatile
        internal var betweenAnswerAndRepost: () -> Unit = {}

        /**
         * Test seam: runs before each of [showOngoing]'s posts, after the
         * offer that post was built against was read.
         *
         * A no-op in production. The window it opens is the other half of the
         * same race [betweenAnswerAndRepost] drives — a worker committing its
         * answer while a card built from the older one is still on its way to
         * the lock — and, like that one, it is not reachable from outside
         * because both halves live in one method. It fires before the
         * follow-up post as well, because that post has a guard of its own and
         * the takedown it has to lose to lands in exactly that gap.
         */
        @Volatile
        internal var betweenReadAndPost: () -> Unit = {}

        internal fun resetForTest() {
            channelsCreated = false
            bypassReapplyAttempted = false
            offer = null
            offerExpiry = null
            wallNow = { Instant.ofEpochMilli(SnoozeClock.read().wallMillis) }
            ongoingGeneration = 0L
            ongoingUp = false
            readCalendar = Executor { it.run() }
            tileReadoutWrites = Executor { it.run() }
            betweenAnswerAndRepost = {}
            betweenReadAndPost = {}
        }

        /**
         * Test-only: declares the channels already created, so nothing will
         * create them again.
         *
         * For a test that has to assert a channel is *absent*. Deleting one is
         * not enough on its own: `Application.onCreate` warms the channels on
         * its own thread, an activity launch can arm a fresh warm-up, and
         * [awaitWarmForTest] can only join the warm-up that exists when it is
         * called — so a recreation landing a moment after the delete puts the
         * channel back under the assertion. Joining narrows that race without
         * closing it, and it has been lost twice.
         *
         * Setting the flag closes it instead of racing it: [ensureChannels]
         * returns immediately, so no warm-up armed afterwards can recreate
         * anything. Ordering made explicit rather than waited on
         * (`AGENTS.md`, *Testing expectations*).
         *
         * **Call this before [awaitWarmForTest], not after.** The flag stops
         * warm-ups that have not yet reached the check; the join is what
         * clears one already past it. Flagging second leaves exactly the
         * window the flag exists to close, and the test goes back to losing
         * the race intermittently.
         */
        internal fun markChannelsCreatedForTest() {
            channelsCreated = true
        }

        /** Test-only: whether [reapplyDndBypassOnce] has marked itself done. */
        internal fun bypassReapplyAttemptedForTest(): Boolean = bypassReapplyAttempted

        /**
         * The meeting end last read for one snooze, or the fact that there
         * isn't one.
         *
         * Process-scoped, like the guards above and for the same reason: the
         * service constructs a fresh instance on every start, and the point of
         * caching a cross-process provider query is to pay for it once rather
         * than on every repost of a card that is reposted on every state
         * change.
         */
        @Volatile
        private var offer: MeetingOffer? = null

        /** The wall clock offers are judged against: a test cannot move the real one. */
        @VisibleForTesting
        internal var wallNow: () -> Instant = { Instant.ofEpochMilli(SnoozeClock.read().wallMillis) }

        /** The alarm that rebuilds the card once [offer]'s time is too close; under [ongoingLock]. */
        private var offerExpiry: AlarmManager.OnAlarmListener? = null

        /** Serializes posting the ongoing card against taking it down. */
        private val ongoingLock = Any()

        /**
         * Bumped every time the displayed ongoing card **changes** — posted or
         * taken down.
         *
         * Process-scoped like [offer]. Read under [ongoingLock] and named in
         * the repost that follows, so a value captured there answers exactly
         * one question: *is the card I validated against still the card that
         * is up?* Anything landing in between — a newer post or a takedown —
         * moves it, and the repost is abandoned rather than overwriting them.
         *
         * It counted only takedowns until the freshness rework, which is why
         * a post that should have lost to a newer post won instead.
         */
        @Volatile
        private var ongoingGeneration: Long = 0L

        /**
         * Whether an ongoing card is currently displayed.
         *
         * The separate question [ongoingGeneration] cannot answer, since a
         * takedown and a repost both move it. A teardown cancels the card
         * *before* erasing the record, so in that window the record still
         * reads as a snooze running — and reposting there would put `Snoozing`
         * back over a phone that has just been let ring (Codex, PR #156). The
         * calendar worker asks this before reposting; every other caller runs
         * on the service's own thread, where teardown runs too.
         */
        @Volatile
        private var ongoingUp: Boolean = false

        /**
         * The one thread the calendar is read on.
         *
         * A single thread rather than a pool: the reads are for one snooze,
         * ordering between them is what keeps the newest answer last, and one
         * idle thread is the cheapest thing that will never run this on the
         * main one.
         */
        /**
         * Where the tile's readout is written: one thread, so writes land in
         * the order the cards were built and the newest wins, and never the
         * caller's, since the first write loads the store from disk.
         */
        @VisibleForTesting
        internal var tileReadoutWrites: Executor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "snoozemo-tile-readout").apply { isDaemon = true }
        }

        @VisibleForTesting
        internal var readCalendar: Executor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "snoozemo-calendar").apply { isDaemon = true }
        }

        /**
         * What was read, and what it was read against.
         *
         * [endsAt] is null for "asked, and there is nothing to offer" — which is
         * the ordinary case (no calendar permission, no meeting, nothing inside
         * the cap) and has to be cached as firmly as an answer, or a card
         * reposted on every state change re-asks a question whose answer has
         * not changed.
         */
        private data class MeetingOffer(
            val forSnoozeMillis: Long,
            val capMillis: Long,
            val readable: Boolean,
            val endsAt: Instant?,
        ) {
            /** Whether this answer still speaks for [snooze] under [readable]. */
            fun matches(snooze: ActiveSnooze, readable: Boolean): Boolean =
                forSnoozeMillis == snooze.startedAt.toEpochMilli() &&
                    capMillis == snooze.capExpiresAt.toEpochMilli() &&
                    this.readable == readable

            /**
             * Whether the service would now refuse this time (SPEC.md §4.3):
             * the rule [MeetingEnd] offered it by, read again later.
             */
            fun isSpent(now: Instant): Boolean =
                endsAt != null && !endsAt.isAfter(now.plus(ActiveSnooze.MIN_CAP))
        }

        private const val TAG = "SnoozeNotifications"
        private const val OFFER_EXPIRY_TAG = "snoozemo:offer-expiry"

        const val CHANNEL_ACTIVE = "snooze_active"
        const val CHANNEL_ENDED = "snooze_ended"
        const val CHANNEL_URGENT = "snooze_urgent"
        const val CHANNEL_ENDING = "snooze_ending"
        const val ID_ONGOING = 1

        /** The group a silent post of the ongoing card is filed under; see [buildOngoing]. */
        const val GROUP_SILENT = "snooze_silent"
        const val ID_ENDED = 2
        const val ID_FAILURE = 3
        const val ID_STUCK = 4
        const val ID_END_FAILURE = 5
        const val ID_RINGER = 6

        /** The timed "ending soon" warning (SPEC.md §4.3). */
        const val ID_ENDING_TIME = 7

        /** The presence "ending soon" warning: Wi-Fi lost, or a departure confirming. */
        const val ID_ENDING_PRESENCE = 8
        const val REQUEST_END = 10
        const val REQUEST_EXTEND = 11
        const val REQUEST_RELEASE_STUCK = 12
        const val REQUEST_DISMISS_STUCK = 13
        const val REQUEST_CONTENT = 14

        /** The `Until <time>` action; see [endAtPendingIntent]. */
        const val REQUEST_END_AT = 15

        /** Tapping the stuck-ringer notice; see [restoreRingerPendingIntent]. */
        const val REQUEST_RESTORE_RINGER = 16

        /** `Still here` — see [stillHerePendingIntent]. */
        const val REQUEST_STILL_HERE = 17

        /** How long a departure warning stands, at most, with no countdown to time it out. */
        private val LEAVING_TIMEOUT: java.time.Duration = java.time.Duration.ofMinutes(15)

        /** How far past its own countdown a warning may stand before the platform takes it down. */
        private val TIMEOUT_SLACK: java.time.Duration = java.time.Duration.ofMinutes(1)

        /**
         * Rebuilds a timed warning still in the shade from [snooze] as it now
         * stands, so its `Ends at …` and its countdown follow a clock or
         * time-zone change rather than naming the old deadline (Codex,
         * PR #330). An update in place, so it does not buzz again; and only
         * while the card is showing, so a warning the user swiped away is not
         * brought back. The instance is built only then, keeping the channel
         * calls off every path that has nothing to refresh.
         */
        fun refreshTimedWarning(context: Context, snooze: ActiveSnooze) {
            val showing = runCatching {
                context.getSystemService(NotificationManager::class.java)
                    ?.activeNotifications?.any { it.id == ID_ENDING_TIME } == true
            }.getOrElse {
                SnoozeDebugLog.failure(it, "ending soon: reading active notifications failed; not refreshing")
                false
            }
            if (showing) SnoozeNotifications(context.applicationContext).showEndingSoon(snooze, EndingSoonCause.TIME)
        }

        /**
         * Takes down the timed warning from outside any instance — the cap
         * alarm's own re-arm, which knows the moment a new deadline makes it
         * false. Contained like every other takedown here.
         */
        fun cancelTimedWarning(context: Context) {
            runCatching {
                context.getSystemService(NotificationManager::class.java)?.cancel(ID_ENDING_TIME)
            }.onFailure {
                Log.e(TAG, "Canceling the ending-soon warning failed; it times out on its own.", it)
            }
        }

        /** Handled by [NotificationActionReceiver]; takes the card down and nothing else. */
        const val ACTION_DISMISS_STUCK = "app.snoozemo.action.DISMISS_STUCK"
    }
}

/**
 * Whether the channel a *running* snooze reports on is switched on.
 *
 * A top-level read taking the manager, rather than a method on
 * [SnoozeNotifications], because its two callers cannot both afford to
 * construct one: the tile trampoline asks this on a block that races the arm,
 * and constructing a `SnoozeNotifications` runs `ensureChannels()` — up to
 * four `createNotificationChannel` binder calls — on the way past. Shared
 * rather than written twice so the tile tap's gate and the main screen's banner
 * cannot come to different conclusions about the same phone.
 *
 * Narrower than [SnoozeNotifications.canReachTheUser] on purpose, and the same
 * narrowing `showEnded` needed for the ended channel (Codex, PR #212): the
 * aggregate answers "can any of our surfaces reach them", which is the wrong
 * question for the ongoing card. A user who silenced `snooze_ended` can still
 * see a snooze running and end it from the shade.
 *
 * Null is *unread*, and two different things reach it. No manager is the
 * obvious one. A channel that does not exist yet is the other, and it is
 * deliberately not `false`: absent is not switched off. `SnoozeService` creates
 * the channels as it starts, so a first-ever tile tap can read this before they
 * exist, and treating that as missing would point the user at a settings row
 * that is not there. `POST_NOTIFICATIONS` is what covers reachability until
 * then, and both callers read it alongside.
 */
internal fun activeChannelEnabled(manager: NotificationManager?): Boolean? {
    val channel = runCatching {
        manager?.getNotificationChannel(SnoozeNotifications.CHANNEL_ACTIVE)
    }.getOrElse {
        Log.w("SnoozeNotifications", "Reading the ongoing channel failed; treating it as unread.", it)
        return null
    } ?: return null
    return channel.importance != NotificationManager.IMPORTANCE_NONE
}
