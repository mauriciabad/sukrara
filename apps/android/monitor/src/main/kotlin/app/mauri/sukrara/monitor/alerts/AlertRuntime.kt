// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import app.mauri.sukrara.alerts.AlertEffect
import app.mauri.sukrara.alerts.AlertEngine
import app.mauri.sukrara.alerts.AlertEvent
import app.mauri.sukrara.alerts.AlertGroup
import app.mauri.sukrara.alerts.AlertInput
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertMachine
import app.mauri.sukrara.alerts.AlertReading
import app.mauri.sukrara.alerts.AlertRole
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.AlertSource
import app.mauri.sukrara.alerts.AlertState
import app.mauri.sukrara.alerts.AlertStatus
import app.mauri.sukrara.alerts.Doses
import app.mauri.sukrara.alerts.Firing
import app.mauri.sukrara.alerts.HighCheck
import app.mauri.sukrara.alerts.HighCheckEffect
import app.mauri.sukrara.alerts.PumpAlertEffect
import app.mauri.sukrara.alerts.PumpAlertKind
import app.mauri.sukrara.alerts.PumpAlerts
import app.mauri.sukrara.alerts.PumpSetNow
import app.mauri.sukrara.alerts.QuietReason
import app.mauri.sukrara.alerts.Rules
import app.mauri.sukrara.alerts.SameNumberMemory
import app.mauri.sukrara.alerts.SensorEndNow
import app.mauri.sukrara.alerts.SensorEndedEffect
import app.mauri.sukrara.alerts.SensorEndedNotice
import app.mauri.sukrara.alerts.SensorWindow
import app.mauri.sukrara.alerts.ShownNumber
import app.mauri.sukrara.alerts.Side
import app.mauri.sukrara.core.model.AlertControls
import app.mauri.sukrara.core.model.AlertQuietReason
import app.mauri.sukrara.core.model.AlertQuietSide
import app.mauri.sukrara.core.model.AlertUiState
import app.mauri.sukrara.core.model.CardStatus
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.HeldLow
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SameNumber
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SensorTiming
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceProblem
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentQuiet
import app.mauri.sukrara.core.model.UndatedNumber
import app.mauri.sukrara.core.model.WearerSource
import app.mauri.sukrara.core.model.keep
import app.mauri.sukrara.core.model.pump.PumpAlarmsNow
import app.mauri.sukrara.core.model.repeatsHere
import app.mauri.sukrara.core.model.sameNumber
import app.mauri.sukrara.core.model.startS
import app.mauri.sukrara.graph.Freshness
import app.mauri.sukrara.graph.stats.GlucosePoint
import app.mauri.sukrara.graph.stats.toPoint
import app.mauri.sukrara.monitor.hub.GlucoseHubImpl
import app.mauri.sukrara.monitor.lockedboot.LockedBootPlan
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import app.mauri.sukrara.alerts.AlertUiState as EngineUiState
import app.mauri.sukrara.alerts.TreatmentKind as EngineTreatmentKind

/**
 * THE alert runtime of this process: the one owner of the [AlertMachine] (the rules). The monitoring service
 * feeds it ([observe]: hub state, settings, treatments, the wearer's mirrored settings and `alert` events), the alarm
 * receiver ticks it with the service dead ([tick]: it resumes from the saved [AlertRecord]), and every surface acts on
 * it ([AlertControls]). Because both paths go through this one object, an alert can't post twice.
 *
 * Every input runs under one [Mutex], in this order: the machine decides → the effects are applied (notifications,
 * followers, the one exact alarm) → the state is saved → the summary is published to the hub. Applying before saving
 * means a process death in between rings again after the restart (the safe failure) instead of resuming silently.
 *
 * What the machine decided is done to the end ([decided]): it counts as rung from then on, so a check that runs out of its
 * time, or a service that stops, may cut off only what comes before (#361). It is saved as rung only once it has sounded, by
 * Android or by Sukrara's own player ([settle], [RingProof], #372).
 *
 * Android's services may hang, and a call into them then never returns (#367): the followers are told before anything is shown
 * here, and every such call has a time limit ([android]), so it costs neither the next alert nor this one's sound.
 *
 * No phantom alarms: until the hub says monitoring started, `no_data` is off; without a role (setup not
 * done, or the hub still loading) nothing runs.
 */
class AlertRuntime(
    private val store: AlertStateStore,
    private val treatments: Flow<List<Treatment>>,
    private val presenter: AlertPresenter,
    private val alarm: AlertAlarm,
    private val events: AlertEventSink,
    private val publish: (AlertUiState) -> Unit,
    private val clock: Clock,
    private val newId: () -> String = AlertEngine::randomId,
    /** The diagnostic log (`DiagLog`): step names and exception classes only, never values. */
    private val log: (String) -> Unit = {},
    /** The diagnostic log's plain events: what rang or couldn't and what the person answered, by the alert's name only. */
    private val logEvent: (String) -> Unit = {},
    /** Saves what the phone needs before the first unlock after a restart (`LockedBootStore`), with every save. */
    private val lockedBoot: (LockedBootPlan) -> Unit = {},
    /** The monotonic clock in s (`SystemClock.elapsedRealtime`): a wall clock set back is measured exactly. */
    private val elapsed: () -> Long? = { null },
    /** The phone's time zone now (it changes when travelling): the night alerts' window is read in it (#38). */
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
    /** Whether the phone is locked now ([PhoneLock]): read at every ring, for the wrist (#248); unknown = locked. */
    private val locked: () -> Boolean = { true },
    /** The unexplained-high checklist's notification (SPEC §9); null = not wired (it never asks). */
    private val highCheckPresenter: HighCheckPresenter? = null,
    /**
     * Whether where her alarms ring (SPEC §2 "Alert sources"), answered for a pump, still holds at a time (epoch s): while
     * that pump isn't the one in use or its data stopped, nobody knows that it rings, so Sukrara rings as set.
     */
    private val ringsHold: (answeredFor: String, now: Long) -> Boolean = { _, _ -> true },
    /** What shows on this phone, with its time limit; and the alarm, which may hang on its own. */
    private val calls: AndroidCalls = AndroidCalls.Direct,
    private val alarmCalls: AndroidCalls = AndroidCalls.Direct,
) : AlertControls {
    private val mutex = Mutex()
    private var started = false
    private var machine: AlertMachine? = null
    private var own = AlertSettings()

    /** Whether the machine runs with her *Alert sources* ([ringsHold]), as [effectiveSettings] last said. */
    private var ringsHeld = true
    private var wearer: AlertSettings? = null
    private var role: AlertSide? = null
    private var monitoring = false
    private var doses = Doses()
    private var sensor: SensorWindow? = null

    /** The sensor [sensor] is for (its id; null = none known). */
    private var sensorId: String? = null

    /**
     * When monitoring started (epoch s) as last given to the machine (it keeps its own copy): no data counts from it
     * until the source delivers a reading, also with none ever.
     */
    private var sourceStart: Long? = null

    /** [sourceStart] as the hub said it: another start in the same second is another one. */
    private var hubStart: Instant? = null
    private var who: String? = null

    /** The last reading given to the machine: its time and value (the same one again is no news, another value is). */
    private var fedReading: Pair<Long, Int>? = null

    /** What the source last said of a glucose it can't date; null = nothing yet in this process. */
    private var undated: UndatedFeed? = null

    /** The source's numbers of unknown age the machine has: each goes once ([onUndated]). */
    private var heldFed: List<AlertReading> = emptyList()

    /** The last end of a number it still shows the source said, and the one the machine got for it. */
    private var sameFed: Pair<SameNumber, Long>? = null

    /** The recent history (Settings › Alerts › Lately), oldest first, saved with the record. */
    private var notes: List<SavedNote> = emptyList()

    /** When Mute all ends as the history last saw it (0 = off), saved: its end by itself gets one *Alerts back on*. */
    private var muteAllSeen = 0L

    /** Which alert each group's notification shows (from the effects), and the muted cards up. */
    private val firing = HashMap<AlertGroup, Firing>()

    /** The kind each group last rang (shown or not since): a level change inside one alert gets its history line. */
    private val lastFired = HashMap<AlertGroup, AlertKind>()
    private val mutedCards = HashMap<AlertGroup, Pair<Side, Long>>()
    private val shownRelax = HashMap<AlertGroup, Int>()

    /**
     * What failed on its last attempt (a step, or a step for one group's notification) and the exception's class:
     * listed in the hub's alert state until that same thing works again.
     */
    private val failed = HashMap<String, String>()

    /**
     * Alerts whose own notification wasn't shown, and whether the next try is silent: true when a stand-in (the plain
     * alert or the problem notice) already rang as the alert was meant to, else the sound the alert should have had.
     * Posted again on the next input.
     */
    private val unposted = HashMap<AlertGroup, Boolean>()

    /**
     * What else rang and nobody heard, and when first and last (epoch s): a pump alarm by its kind ([PumpAlertKind.wire]),
     * [DueRing.SENSOR_ENDED]. It is due again a minute later ([ringUnheard]), as an alert whose [unposted] is false, until it has
     * sounded, the person has answered it or it is over, and only while it is still news ([inTime]); saved, so also in the next process.
     */
    private val unheard = HashMap<String, Unheard>()

    private class Unheard(
        val first: Long,
        val last: Long,
    )

    /**
     * #195, SPEC §1 "Showing an alert": the newest reading (what an alert shows while it is up), what each group's
     * notification says about it (its look when last posted), when each group last rang, and the groups the person
     * swiped or tapped away: those stay hidden until the next ring (an update or a silent show never brings them back).
     */
    private var latest: AlertReading? = null

    /** The age the newest reading turns old at (its [GlucosePoint.staleS]): an alert's value ages as the card's. */
    private var staleS: Long? = null
    private val shownLook = HashMap<AlertGroup, AlertLiveValue.Look>()
    private val rangAt = HashMap<AlertGroup, Long>()

    /** The firing each group last rang for, read without this runtime's turn ([swiped], [silence]). */
    private val rung = ConcurrentHashMap<AlertGroup, Firing>()
    private val dismissed = HashSet<AlertGroup>()

    /**
     * #248, SPEC §1 "On the wrist": the groups whose last ring found the phone locked, with no unlock since (the person
     * saw it). Only a ring puts one here; a ring with the phone in the hand, an unlock, a swipe or the alert's end take it
     * away; a restart keeps it (saved: a resume is no ring).
     */
    private val onWrist = HashSet<AlertGroup>()

    /** When each group's alert was last posted (a notification Android hasn't listed yet isn't gone). */
    private val postedAt = HashMap<AlertGroup, Long>()

    /**
     * SPEC §8: a follower's alerts for the wearer's pump alarms, and the newest pump event's alarms as last heard (null:
     * none in this run, which changes nothing).
     */
    private var pumpAlerts = PumpAlerts()
    private var pumpFeed: PumpAlarmsNow? = null

    /**
     * SPEC §10: *Sensor ended* on a phone that doesn't read your own glucose, what the hub last said of that sensor's end and
     * of its source's newest reading (epoch s), and when the notice needs to look again.
     */
    private var sensorEnded = SensorEndedNotice()
    private var sensorEnd: SensorEndNow? = null
    private var newestRead: Long? = null
    private var sensorEndedAt: Long? = null

    /**
     * The end of the last sensor known, also once the source has said that there is none: a source that then says *ended*,
     * without its date, means this one, and what its readings have disproved stays so (#362). null = a sensor runs whose end
     * nobody knows, or none was known yet.
     */
    private var lastEnd: SavedSensorEnd? = null

    /** The last reading that came here while it was new, and of which sensor: that one's end is news however late. */
    private var sensorRead: SavedSensorRead? = null

    /** When this run first heard the hub: before it, no reading could come (a source that says *ended* itself has no start). */
    private var heardSince: Long? = null

    /** Your own source's start after which its app has shown the last number ([AlertUiState.startHeard]). */
    private var startHeard: Instant? = null

    /** Since when the readings get their 15 min to come after a start; saved ([waitFrom]). */
    private var waitsSince: Long? = null

    /** SPEC §9: the unexplained-high checklist on the wearer's own phone, and her pump's set (null = no pump). */
    private var highCheck = HighCheck()
    private var pumpSet: PumpSetNow? = null

    /**
     * Whether [pumpSet] was heard in this run: until then (a restart, the alarm receiver with the service dead) the
     * checklist keeps what it showed instead of reading "no pump" and taking it away.
     */
    private var pumpSetHeard = false

    private val nowUp = MutableStateFlow(AlertsUp())

    /**
     * What is up on this phone now, for an alarm's page over the lock screen (#368): told with every [publishUi], after the
     * notifications. Nothing here waits for it.
     */
    val up: StateFlow<AlertsUp> = nowUp

    /** An update held back by the guard after a ring: when it may be posted (the runtime wakes then). */
    private var deferredAt: Long? = null

    /** What a [reset] leaves for the next machine: how old the doses of the log are (#359), as another source has the same log. */
    private var ages: AlertState? = null

    /** How much of [AlertMachine.movedBack] what this runtime keeps has moved too ([clockSeen]). */
    private var movedBack = 0L

    /** The hub's state ([observe]), read again when a [reset]'s change never came. */
    private var hub: Flow<GlucoseState>? = null

    /** The reading given before a [reset]: still there after it, it is no news of a source that starts then. */
    private var before: Pair<Long, Int>? = null

    /** A [reset] waits for its change: the source's start known before it, and when the reset was (epoch s). */
    private class Waiting(
        val start: Instant,
        val since: Long,
    )

    private var waiting: Waiting? = null

    /** When the hub's state is taken as it is, no change having come (null: no reset waits). */
    private val resumeAt: Long? get() = waiting?.let { it.since + RESUME_AFTER_S }

    /**
     * The exact alarm the rules asked for last (the engine's next check, or earlier: a shown value's next freshness step);
     * [setAlarm] sets it, or [sensorEndedAt] when that is earlier.
     */
    private var alarmAt: Long? = null

    /**
     * While a ring is on its way ([turn]) until it is saved, the alarm is no later than this: an app that Android ends before it
     * sounded starts again by it and rings, instead of at the ring's repeat; and a phone that falls asleep in that second wakes.
     */
    private var ringing: Long? = null

    /** The words last published for the sensor's end ([endSure]). */
    private var saidSure = true

    /** The rings of this input: posted, not yet proven ([settle]). */
    private val due = mutableListOf<Due>()

    /** [what] rang, for the log; to ring again when nobody hears it: [group] whose alert it is, or else [other], its key in [unheard]. */
    private class Due(
        val ring: DueRing,
        val what: String,
        val group: AlertGroup? = null,
    ) {
        val other get() = ring.slot.takeIf { group == null }
    }

    /**
     * What nobody heard doesn't ring now. The input under way is something the person does ([decided]): nothing rings at their touch,
     * neither the alert they answer nor another one, and what is still due rings when its minute is over. Or it brings a new reading,
     * which may end the alert and has its turn after the source's start and the sensor ([feed]).
     */
    private var holding = false

    /** The time last wanted of the alarm: an older one that lands late is set right by it. */
    @Volatile
    private var alarmWanted: Long? = null

    private fun now(): Long = clock.now().epochSecond

    /**
     * [block] as this runtime's one input at a time. Waiting for its turn and reading what was saved ([ensureStarted]) can be
     * cut off, and then nothing has been decided. From there on [block] runs to its end, also in a check whose time is over: the
     * rules note a ring before it sounds, and a ring may wait a second for its turn ([AlertPresenter.beforeRing]). [answer]: the
     * person's doing ([holding]), also where it starts this process.
     */
    private suspend fun <T> decided(
        answer: Boolean = false,
        block: suspend () -> T,
    ): T =
        mutex.withLock {
            holding = answer
            try {
                ensureStarted()
                withContext(NonCancellable) { block() }
            } finally {
                holding = false
            }
        }

    /** Feeds the runtime while the monitoring service runs (cancelled with [scope]). */
    fun observe(
        scope: CoroutineScope,
        state: Flow<GlucoseState>,
        wearerSettings: Flow<AlertSettings?>,
        remoteEvents: Flow<AlertEvent>,
        phoneLocked: Flow<Boolean> = emptyFlow(),
        pumpAlarms: Flow<PumpAlarmsNow?> = emptyFlow(),
        pumpSet: Flow<PumpSetNow?> = emptyFlow(),
    ) {
        hub = state
        scope.keep("alerts", vital = true) { store.settings.collect { safely { onSettings(it) } } }
        // beside the readings: each waits for the reading it is about ([onUndated])
        scope.keep("alerts", vital = true) {
            state.map(UndatedFeed::of).distinctUntilChanged().collect { u -> if (u != null) safely { onUndated(u) } }
        }
        scope.keep("alerts", vital = true) { wearerSettings.collect { safely { onWearerSettings(it) } } }
        scope.keep("alerts", vital = true) { treatments.collect { safely { onDoses(dosesOf(it)) } } }
        // only what the rules read: the hub's alerts field is this runtime's own output (publishUi → hub.setAlerts), so
        // observing the whole state took the mutex again after every publish (#44)
        scope.keep("alerts", vital = true) {
            state.distinctUntilChangedBy(AlertFeed::of).collect {
                safely { onFeed(it) }
                // after the reading: the end of a number that repeats never comes before the reading that ends it
                safely { undatedAgain() }
            }
        }
        scope.keep("alerts", vital = true) { remoteEvents.collect { safely { process(AlertInput.Remote(it)) } } }
        scope.keep("alerts", vital = true) { phoneLocked.filter { !it }.collect { safely { unlocked() } } }
        scope.keep("alerts", vital = true) { pumpAlarms.distinctUntilChanged().collect { safely { onPumpAlarms(it) } } }
        scope.keep("alerts", vital = true) { pumpSet.distinctUntilChanged().collect { safely { onPumpSet(it) } } }
    }

    /**
     * One failing input (a load that failed, a broken store) never stops the collectors that follow: it is logged and
     * the next input or the exact alarm tries again. Effect failures don't reach here ([applyAndSave] isolates them).
     */
    private suspend fun safely(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("input failed: ${e.javaClass.simpleName}")
        }
    }

    /**
     * "Start fresh" / leaving a role: every alert notification goes, the alarm is cancelled, the saved state
     * is dropped and nothing runs until the hub reports what the reset was for: another start of a source (or none). Until
     * then it still tells of the source before, half gone: the old start without its readings would ring no data at once.
     * A change that never comes (it failed half way, its screen was closed) leaves that source reading on: its alerts go
     * on [RESUME_AFTER_S] later (#354), by the exact alarm, so also on a sleeping phone.
     */
    suspend fun reset() {
        mutex.withLock { withContext(NonCancellable) { forgetAll() } }
    }

    private suspend fun forgetAll() {
        started = true
        // a second reset for the same change still knows the first one's start
        waiting = (hubStart ?: waiting?.start)?.let { Waiting(it, now()) }
        before = fedReading ?: before
        (firing.keys + mutedCards.keys).forEach { g -> android(Step.Notify, g) { presenter.clear(g) } }
        applyPump(pumpAlerts.clearAll())
        pumpAlerts = PumpAlerts()
        pumpFeed = null
        applyHigh(highCheck.clearAll())
        applySensorEnded(sensorEnded.clear())
        sensorEnd = null
        newestRead = null
        sensorEndedAt = null
        sensorRead = null
        lastEnd = null
        waitsSince = null
        startHeard = null
        firing.clear()
        lastFired.clear()
        mutedCards.clear()
        shownRelax.clear()
        ages = machine?.snapshot()?.let { AlertState(role = it.role, lastNow = it.lastNow, doses = it.doses) } ?: ages
        machine = null
        role = null
        monitoring = false
        sensor = null
        sourceStart = null
        hubStart = null
        fedReading = null
        heldFed = emptyList()
        sameFed = null
        failed.clear()
        notes = emptyList()
        muteAllSeen = 0
        unposted.clear()
        unheard.clear()
        forgetShown()
        latest = null
        ringing = null
        attempt(Step.Alarm) { setAlarm(resumeAt) }
        attempt(Step.Save) {
            store.save { AlertRecord() }
            lockedBoot(LockedBootPlan())
        }
        attempt(Step.Publish) { publishUi(now()) }
    }

    /** Publishes the alert state now, without an input. */
    suspend fun refreshUi() {
        mutex.withLock { publishUi(now()) }
    }

    /** The exact alarm fired (or a boot / clock change): evaluate now, also with the service dead. */
    suspend fun tick() {
        mutex.withLock {
            if (waiting == null) return@withLock
            safely {
                // read in its turn: read before it, the state from before a change could follow the one of the change
                val state = hub?.first()
                if (state?.spec != null) withContext(NonCancellable) { feed(state) }
            }
            // the alarm runs by the time that passed: early by the phone's clock when that was set back meanwhile
            resumeAt?.takeIf { it > now() }?.let { at -> attempt(Step.Alarm) { setAlarm(at) } }
        }
        process(AlertInput.Tick)
    }

    /** The person acts on [kind]'s side: what rings for it stops at once. Highs and lows share a slot, and the other one rings on. */
    private fun silence(kind: String) {
        val k = AlertKind.fromWire(kind) ?: return
        if (rung[k.group]?.kind?.side == k.side) presenter.answered(k.group.wire)
    }

    /** [silence] in this runtime's turn: a ring of [kind]'s side that nobody heard is no longer due. */
    private fun sideAnswered(kind: AlertKind): Boolean = firing[kind.group]?.kind?.side == kind.side && answered(kind.group)

    override suspend fun mute(kind: String, minutes: Int) {
        silence(kind)
        logEvent("$kind: muted for ${minutes * 60} s")
        action(kind) { AlertInput.Mute(it, minutes) }
    }

    override suspend fun unmute(kind: String) {
        silence(kind)
        logEvent("$kind: unmuted")
        action(kind) { AlertInput.Unmute(it) }
    }

    override suspend fun remindLess(kind: String) {
        silence(kind)
        logEvent("$kind: remind less")
        action(kind) { AlertInput.RemindLess(it) }
    }

    override suspend fun remindAsUsual(kind: String) {
        silence(kind)
        logEvent("$kind: remind as usual")
        action(kind) { AlertInput.RemindAsUsual(it) }
    }

    override suspend fun muteAll(minutes: Int?) {
        presenter.answered(null)
        logEvent("all alerts: muted ${minutes?.let { "for ${it * 60} s" } ?: "until turned on"}")
        process(AlertInput.MuteAll(if (minutes == null) Rules.NEVER else now() + minutes * 60L))
    }

    override suspend fun unmuteAll() {
        presenter.answered(null)
        logEvent("all alerts: unmuted")
        process(AlertInput.UnmuteAll)
    }

    /**
     * The person swipes [kind]'s alert away, told before [acknowledge] and [dismissed], which wait for their turn: what rings for it
     * stops. The swipe of an older notification leaves the ring of the one up now.
     */
    fun swiped(
        kind: String,
        firingId: String?,
    ) {
        val group = AlertKind.fromWire(kind)?.group ?: return
        if (firingId != null && rung[group]?.id == firingId) presenter.answered(group.wire)
    }

    /**
     * #39: the person tapped or swiped an alert, or opened the app: an answer to a very low showing on this phone (the
     * followers' escalation doesn't come, or is withdrawn). [kind] null = whatever alert is up (the app opened). In a
     * process Android had stopped (the swipe's broadcast or the app's start brought it back) the saved alerts are read
     * first: an answer is never lost to a runtime that hasn't started yet. A store that fails is logged (the app's
     * start must never crash on it). Sukrara's own sound stops at once, as Android's does with the notification that was tapped: any
     * alert's as the app opens, else [kind]'s side. [swipe]: [swiped] has seen to that, by the ring the swiped notification was for.
     */
    suspend fun acknowledge(
        kind: String? = null,
        swipe: Boolean = false,
    ) {
        if (kind == null) {
            presenter.answered(null)
        } else if (!swipe) {
            silence(kind)
        }
        safely {
            val named = kind?.let(AlertKind::fromWire)
            // seen, so a ring that nobody heard is no longer due, whoever's glucose it is; the app shows them all
            decided(answer = true) {
                var due = named?.let(::sideAnswered) ?: (AlertGroup.entries.count(::answered) > 0)
                if (named == null && unheard.isNotEmpty()) {
                    unheard.clear()
                    due = true
                }
                if (due) saved()
            }
            val k = named ?: firing[AlertGroup.LEVEL]?.kind ?: return@safely
            if (machine?.role == AlertRole.WEARER) process(AlertInput.Acknowledge(k))
        }
    }

    /**
     * Shows [kind]'s notification again without sound: a *Mute…* reply that wasn't a length changes nothing, and the
     * re-post takes the reply's spinner away.
     */
    suspend fun reshow(kind: String) {
        silence(kind)
        decided(answer = true) {
            val group = AlertKind.fromWire(kind)?.group ?: return@decided
            val m = machine ?: return@decided
            val f = firing[group]
            if (f != null) {
                dismissed.remove(group) // the person acted on it: it is on screen
                answered(group)
                post(m, group, f, silent = true, relaxedMin(m, group, now()))
            } else {
                mutedCards.remove(group)
                reconcileMutedCards(now())
            }
            attempt(Step.Publish) { publishUi(now()) }
        }
    }

    /**
     * The app's language changed: every alert, *Sensor ended* and muted note on screen is said again in it, without sound.
     * One the person swiped away stays away.
     */
    suspend fun retell() {
        mutex.withLock {
            val m = machine ?: return
            val now = now()
            for ((group, f) in firing.toMap()) {
                if (group !in dismissed && group !in unposted && showing(group)) post(m, group, f, silent = true, relaxedMin(m, group, now))
            }
            mutedCards.keys.removeAll(mutedCards.keys.filter { showing(it) }.toSet())
            reconcileMutedCards(now)
            applySensorEnded(sensorEnded.resume())
            attempt(Step.Publish) { publishUi(now()) }
        }
    }

    private suspend fun action(kind: String, input: (AlertKind) -> AlertInput) {
        AlertKind.fromWire(kind)?.let { process(input(it)) }
    }

    internal suspend fun onState(state: GlucoseState) {
        onFeed(state)
        UndatedFeed.of(state)?.let { onUndated(it) }
    }

    private suspend fun onFeed(state: GlucoseState) {
        if (state.spec != null) decided { feed(state) }
    }

    private suspend fun feed(hubState: GlucoseState) {
        val state = AlertFeed.of(hubState)
        val r = state.role ?: return // setup not done, or the hub hasn't loaded yet: never act on that
        val now = now()
        clockSeen(now)
        val hubStarted = state.monitoringStartedAt
        val started = hubStarted?.epochSecond
        // the change a reset was made for hasn't come yet
        if (waiting?.let { hubStarted == it.start && now >= it.since && now < it.since + RESUME_AFTER_S } == true) return
        waiting = null
        hubStart = hubStarted
        who = state.wearerName
        val since = heardSince ?: now.also { heardSince = it }
        val waited = waitsSince
        // what the rules have been given: they judge the sensor's life by it until this state's reading has its turn
        val given = newestRead ?: fedReading?.first
        val newest = state.latest?.let { it.t.epochSecond to it.mgdl }
        // one dated after now counts as taken now, once: the hub hands it on with every change (SPEC §1 "The clock")
        if (newest == null || newestRead == null || newest != fedReading) newestRead = newest?.first?.let { minOf(it, now) }
        sensorEnd =
            endOf(state.sensor, sensorEnd ?: sensor?.knownEnd?.let(::SensorEndNow) ?: lastEnd?.now, now, since)
                ?.let {
                    it.copy(
                        sourceStart = waitFrom(it.sourceStart, now),
                        saidAt = Rules.NEVER.takeIf { state.says },
                        dated = state.dated,
                    )
                }
        lastEnd = lastEndAfter(state.sensor, lastEnd)
        newestRead?.takeIf { now - it <= SensorTiming.STOPPED_AFTER_S }?.let {
            sensorRead = SavedSensorRead(it, sensorEnd?.end ?: 0, sensorEnd?.id)
        }
        val monitoringNow = hubStarted != null
        val id = idOf(state.sensor)
        val window = windowAfter(state.sensor, sensor.takeIf { id == sensorId }, now)?.let { withWhatIsKnown(it, given) }
        sensorId = id
        // what an alert up shows is the newest reading, also for what this input posts before the reading's turn
        state.latest?.let(::readingOf)?.let { n -> if (latest.let { it == null || n.t >= it.t }) latest = n }
        state.latest?.let { staleS = it.toPoint().staleS }
        // a source that still shows this reading's number: rules that start now hear it with the reading, or it would ring at once
        val sameUntil = (hubState.sameNumber() as? SameNumber.Until)?.let { believed(it, it.at, now) }?.takeIf { it > now } ?: 0
        val reading =
            state.latest?.let {
                AlertInput.Reading(readingOf(it), delivered = state.delivered && newest != before, sameUntil = sameUntil)
            }
        holding = reading != null && newest != fedReading
        // before no data turns on: it counts from the source's start, never from an older source's last reading
        if (started != sourceStart) {
            sourceStart = started
            // the rules forget with it what they were told of numbers nobody can date: this start's own are given again
            heldFed = emptyList()
            run(AlertInput.Source(started), now)
        }
        if (r != role || monitoringNow != monitoring) {
            monitoring = monitoringNow
            // a machine that starts evaluates every input at once: the sensor comes first, then the newer of the reading and
            // the source's start; the older one alone would ring no data for a moment
            val first = reading?.takeIf { machine == null && started != null && it.reading.t > started }
            if (machine == null) sensor = window
            rebuildOrUpdate(r, now, first)
        }
        if (window != sensor) {
            sensor = window
            run(AlertInput.Sensor(window), now)
        }
        holding = false
        if (reading != null && newest != fedReading) {
            fedReading = newest
            run(reading, now)
        }
        // what the engine doesn't see: a source that has just started, readings that are back after the end
        val kept = sensorEnded.state
        sensorEndedStep(now)
        // readings of another sensor, for an hour now: from here on no data counts whatever the end known is
        val known = sensor?.let { withWhatIsKnown(it, newestRead) }
        if (known != sensor) {
            sensor = known
            run(AlertInput.Sensor(known), now)
        }
        if (sensorEnded.state != kept || waitsSince != waited) {
            saved()
            // it may have rung, gone or found other words here, after the last input told what is up
            attempt(Step.Publish) { publishUi(now()) }
        }
    }

    /**
     * [window] with what else is known of its end: when it was, for a sensor that only has *ended*, and that another sensor
     * is on, its newest reading being the one at [read] ([SensorEndedNotice.disproves]).
     */
    private fun withWhatIsKnown(
        window: SensorWindow,
        read: Long?,
    ): SensorWindow {
        val end = sensorEnd?.takeIf { it.endedAt == Rules.NEVER && it.end > 0 }?.end ?: window.endEpoch
        return window.copy(endEpoch = end, disproved = sensorEnded.disproves(sensorEnd, read))
    }

    /** What the source knows of a glucose it can't date changed ([UndatedFeed]). */
    internal suspend fun onUndated(u: UndatedFeed) {
        decided {
            undated = u
            if (machine != null) onUndated(u, now())
        }
    }

    /** The same again: the reading it waited for is here, or the rules started again. */
    private suspend fun undatedAgain() {
        decided { if (machine != null) undated?.let { onUndated(it, now()) } }
    }

    /**
     * SPEC §1 "The same number", "A number of unknown age", "A low that lasts": [u] for the machine that has it
     * otherwise, once it knows the source's start and has the reading [u] is about ([onFeed] brings both, and [undatedAgain]
     * asks again): what one source said never goes into another one's alerts, also of a start in the same second. A source
     * that dates its glucose never has anything to say, so no input runs for it. *Unknown* changes nothing: the machine
     * keeps what it saved until its own time is over.
     */
    private suspend fun onUndated(
        u: UndatedFeed,
        now: Long,
    ) {
        if (u.started != hubStart || (u.latest != null && u.latest != fedReading)) return
        val engine = machine?.engine ?: return
        // someone else's held numbers come with the wearer's `alert` events, never from here
        if (!u.stream) {
            if (!u.canBeUndated) {
                if (engine.sameNumber != null || engine.held.isNotEmpty()) run(AlertInput.Dated, now)
                heldFed = emptyList()
                return
            }
            val held = u.held.map { AlertReading(it.at.epochSecond, it.mgdl) }
            for (number in held) if (number !in heldFed) run(AlertInput.Held(number), now)
            heldFed = held
        }
        val knows = engine.sameNumber
        val (until, shown) =
            when (val same = u.same) {
                SameNumber.Unknown -> return

                SameNumber.No -> 0L to ShownNumber.STEADY

                // from when it was heard, and never longer than it was believed
                SameNumber.ReadingDue -> minOf(knows?.until ?: 0L, now + SameNumber.DUE_S) to (knows?.shown ?: ShownNumber.STEADY)

                is SameNumber.Until -> believed(same, same.at, now) to ShownNumber.STEADY

                is SameNumber.Old -> believed(same, same.at, now) to ShownNumber.OLD

                is SameNumber.Held -> believed(same, same.at, now) to ShownNumber.HELD
            }
        // of unknown age, and this phone was never given one: a mirroring follower hears of it as the wearer's alert
        if (shown == ShownNumber.HELD && engine.held.isEmpty()) return
        if (tells(knows, until, shown, now)) run(AlertInput.SameNumber(until, shown), now)
        // once the rules have that word: before it nothing would put *Sensor ended* off
        if (u.startHeard != null && u.startHeard != startHeard) {
            startHeard = u.startHeard
            attempt(Step.Publish) { publishUi(now) }
        }
    }

    /** The machine that [knows] this has something to hear: another end, or another number. One over already is no news. */
    private fun tells(
        knows: SameNumberMemory?,
        until: Long,
        shown: ShownNumber,
        now: Long,
    ): Boolean {
        val had = knows?.until ?: 0L
        return (until > now || had > now) && (until != had || shown != knows?.shown)
    }

    /**
     * Until when [same] ([at], its own end) is believed: a wearer's clock ahead of this phone's never stretches it, the end
     * counts from when it was first heard.
     */
    private fun believed(
        same: SameNumber,
        at: Instant,
        now: Long,
    ): Long {
        val first = sameFed?.takeIf { it.first == same }?.second ?: at.epochSecond
        return minOf(first, now + WearerSource.SAME_FOR_S).also { sameFed = same to it }
    }

    internal suspend fun onSettings(settings: AlertSettings) {
        decided {
            val sourceChanged = settings.source != own.source
            own = settings
            if (sourceChanged) rebuildOrUpdate(role, now()) else run(AlertInput.Settings(effectiveSettings()), now())
        }
    }

    internal suspend fun onWearerSettings(settings: AlertSettings?) {
        decided {
            wearer = settings
            run(AlertInput.Settings(effectiveSettings()), now())
        }
    }

    internal suspend fun onDoses(d: Doses) {
        decided(answer = true) {
            doses = d
            run(AlertInput.Treatments(d), now())
        }
    }

    /** The wearer's pump alarms as the newest pump event says them (SPEC §8): a follower's pump alerts. */
    internal suspend fun onPumpAlarms(feed: PumpAlarmsNow?) {
        decided {
            pumpFeed = feed
            pumpAlerts.feed(feed)
            pumpStep(now())
            // at once, not a minute later: data that is always almost old would be old again by then
            machine?.let { ringUnheard(it, now()) }
            saved()
        }
    }

    /** The wearer's pump set as the checklist reads it (SPEC §9): null = not a pump wearer. */
    internal suspend fun onPumpSet(set: PumpSetNow?) {
        decided {
            pumpSet = set
            pumpSetHeard = true
            highStep(now())
            saved()
        }
    }

    /** The person swiped the checklist away (SPEC §9): it stays away for the rest of the high. */
    suspend fun highCheckSeen() {
        decided {
            highCheck.seen()
            saved()
        }
    }

    /**
     * SPEC §9 at [now]: the checklist on the wearer's own phone (this phone's own settings, her boluses, Mute all); on any
     * other role it never asks (what was up goes).
     */
    private suspend fun highStep(now: Long) {
        val m = machine ?: return
        latest?.let(highCheck::reading)
        if (!pumpSetHeard) return
        val set = pumpSet.takeIf { m.role == AlertRole.WEARER }
        applyHigh(highCheck.evaluate(own, set, m.doses.rapid, m.uiState(now).muteAllUntil, now, zone()))
    }

    private suspend fun applyHigh(effects: List<HighCheckEffect>) {
        val p = highCheckPresenter ?: return
        for (e in effects) {
            when (e) {
                is HighCheckEffect.Ask -> android(Step.Notify) { p.ask(silent = e.quiet) }
                HighCheckEffect.Resume -> android(Step.Notify) { p.ask(silent = true) }
                HighCheckEffect.Clear -> android(Step.Notify) { p.clear() }
            }
        }
    }

    /** The person swiped a pump alarm away (SPEC §8): it stays away until its next ring. */
    suspend fun pumpSeen(kind: String) {
        val alarm = PumpAlertKind.fromWire(kind) ?: return
        presenter.answered(alarm.wire)
        decided(answer = true) {
            pumpAlerts.seen(alarm)
            unheard.remove(kind)
            android(Step.Notify) { presenter.pumpSeen(alarm) }
            saved()
        }
    }

    /**
     * SPEC §8 at [now]: a follower's pump alerts with this phone's own kinds (none while its alerts are off) and its Mute
     * all; on the wearer's phone none (what was up goes). Before a role is known nothing changes (a restart resumes),
     * unless the pump went away.
     */
    private suspend fun pumpStep(now: Long) {
        val m = machine
        if (m == null && pumpFeed?.pump != false) return
        val follower = m != null && m.role != AlertRole.WEARER
        val kinds = if (follower && own.on) own.pump else emptySet()
        val effects = pumpAlerts.evaluate(kinds, m?.uiState(now)?.muteAllUntil ?: 0, now)
        // another alarm of the kind, with a time of its own
        effects.forEach { if (it is PumpAlertEffect.Ring) unheard.remove(it.kind.wire) }
        applyPump(effects)
    }

    /** Until when *Sensor ended* is held without sound: no data is off now, by the night rule or by the day's alone (0 = it isn't). */
    private fun noDataOffUntil(now: Long): Long = machine?.settings?.noDataOffUntil(now, zone()) ?: 0

    /**
     * SPEC §10 at [now]: *Sensor ended* here, with this phone's switch and its Mute all. The phone that reads your own glucose
     * says it by itself (`SensorEndNotifier`), so what was up goes. Its next look rides on the runtime's one alarm: the
     * readings stop without a word, also while the phone sleeps.
     */
    private suspend fun sensorEndedStep(now: Long) {
        val m = machine ?: return
        sensorIs(m, now)
        val muteAll = m.uiState(now).muteAllUntil
        val follower = m.role != AlertRole.WEARER
        applySensorEnded(
            if (follower) {
                val read = sensorEnd?.let { sensorRead?.isOf(it, newestRead) } == true
                sensorEnded.evaluate(endShown(m, now), newestRead, own.on && own.sensorEnded, muteAll, now, read, noDataOffUntil(now))
            } else {
                sensorEnded.clear()
            },
        )
        if (endSure() != saidSure) attempt(Step.Publish) { publishUi(now) }
        planSensorEnded(m, now)
    }

    /** [sensorEnd], and until when its source's app still shows the last number ([AlertEngine.shownUntil]): that puts the notice off. */
    private fun endShown(
        m: AlertMachine,
        now: Long,
    ): SensorEndNow? = sensorEnd?.copy(shownUntil = m.engine.shownUntil(m.settings, now))

    /** The rules hear what the sensor is doing by all that is known now, before anything changes it ([AlertEngine.sensorIs]). */
    private fun sensorIs(
        m: AlertMachine,
        now: Long,
    ) = m.engine.sensorIs(endShown(m, now)?.phase(newestRead, now))

    /** When *Sensor ended* is looked at next without an input: none once the person has seen one that was held without sound. */
    private suspend fun planSensorEnded(
        m: AlertMachine,
        now: Long,
    ) {
        val on = m.role != AlertRole.WEARER && own.on && own.sensorEnded
        val muteAll = m.uiState(now).muteAllUntil
        val next = if (on) sensorEnded.nextCheckAt(endShown(m, now), newestRead, muteAll, now, noDataOffUntil(now)) else null
        if (next == sensorEndedAt) return
        sensorEndedAt = next
        attempt(Step.Alarm) { setAlarm(alarmAt) }
    }

    /** *Sensor ended*, or only *No readings* ([SensorEndedNotice.sureOf]): your own glucose has its own notice, always sure. */
    private fun endSure(): Boolean = machine?.role.let { it == null || it == AlertRole.WEARER } || sensorEnded.sureOf(sensorEnd, newestRead)

    private suspend fun applySensorEnded(effect: SensorEndedEffect?) {
        when (effect) {
            SensorEndedEffect.RING -> {
                turn()
                val alarm = noDataAlarm()
                val posted = android(Step.Notify) { presenter.showSensorEnded(who, sensorEnded.sure, alarm, silent = false) }
                // no data is off: it shows without sound
                if (alarm != null) {
                    val ring = DueRing(DueRing.SENSOR_ENDED, AlertKind.NO_DATA, alarm, posted, gaveUp(Step.Notify))
                    due += Due(ring, if (sensorEnded.sure) "sensor ended" else "sensor ended, not sure")
                }
            }

            SensorEndedEffect.SHOW -> {
                android(Step.Notify) { presenter.showSensorEnded(who, sensorEnded.sure, noDataAlarm(), silent = true) }
            }

            SensorEndedEffect.CLEAR -> {
                android(Step.Notify) { presenter.clearSensorEnded() }
            }

            null -> {
                Unit
            }
        }
    }

    /**
     * The source's start that *Sensor ended* waits from: [start], or the one before while no reading has come since. Another
     * start in those 15 min gives the readings no more, so an app that Android ends again and again still says it.
     */
    private fun waitFrom(
        start: Long?,
        now: Long,
    ): Long? {
        val latest = newestRead
        val was = waitsSince?.takeIf { now - it in 0..2 * SensorTiming.STOPPED_AFTER_S && (latest == null || latest < it) }
        waitsSince = start?.let { if (was != null && was < it) was else it }
        return waitsSince
    }

    /** How *Sensor ended* sounds: as no data does here now, like an alarm or not; null = no data is off, so it is quiet. */
    private fun noDataAlarm(): Boolean? {
        val set = machine?.settingsAt(now()) ?: own
        return set.rule(AlertKind.NO_DATA).takeIf { it.on }?.alarm
    }

    /** The person swiped *Sensor ended* away (SPEC §10): it stays away until it rings again. */
    suspend fun sensorEndedSeen() {
        presenter.answered(DueRing.SENSOR_ENDED)
        decided(answer = true) {
            sensorEnded.seen()
            unheard.remove(DueRing.SENSOR_ENDED)
            machine?.let { planSensorEnded(it, now()) }
            android(Step.Notify) { presenter.sensorEndedSeen() }
            saved()
            attempt(Step.Publish) { publishUi(now()) }
        }
    }

    private suspend fun applyPump(effects: List<PumpAlertEffect>) {
        for (e in effects) {
            when (e) {
                is PumpAlertEffect.Ring -> {
                    turn()
                    val posted = android(Step.Notify) { presenter.showPump(e.kind, e.cause, who, silent = false) }
                    val ring = DueRing(e.kind.wire, AlertKind.NO_DATA, alarm = false, posted, gaveUp(Step.Notify))
                    due += Due(ring, "pump alert")
                }

                is PumpAlertEffect.Show -> {
                    android(Step.Notify) { presenter.showPump(e.kind, e.cause, who, silent = true) }
                }

                is PumpAlertEffect.Clear -> {
                    android(Step.Notify) { presenter.clearPump(e.kind) }
                }
            }
        }
    }

    /** Runs [input] and returns the effects applied (the scenario tests read them). */
    internal suspend fun process(input: AlertInput): List<AlertEffect> =
        decided(answer = isAnswer(input)) {
            clockSeen(now())
            when (input) {
                is AlertInput.Mute -> sideAnswered(input.kind)
                is AlertInput.RemindLess -> sideAnswered(input.kind)
                is AlertInput.RemindAsUsual -> sideAnswered(input.kind)
                is AlertInput.Settings -> own = input.settings
                is AlertInput.Treatments -> doses = input.doses
                is AlertInput.Sensor -> sensor = input.sensor
                is AlertInput.Source -> sourceStart = input.startedAt
                is AlertInput.Reading -> if (latest.let { it == null || input.reading.t >= it.t }) latest = input.reading
                else -> Unit
            }
            val now = now()
            val done = run(input, now)
            // the rules may have started again with this alarm
            if (input == AlertInput.Tick) undated?.let { onUndated(it, now) }
            done
        }

    /** What the person does about an alert (SPEC §4 "an answer"). What an *Unmute* itself brings back is a new ring, and sounds. */
    private fun isAnswer(input: AlertInput): Boolean =
        when (input) {
            is AlertInput.Mute, is AlertInput.MuteAll, is AlertInput.RemindLess -> true
            is AlertInput.Unmute, is AlertInput.UnmuteAll, is AlertInput.RemindAsUsual -> true
            is AlertInput.Acknowledge, is AlertInput.Treatments -> true
            else -> false
        }

    /** Resumes from the saved record (first input of this process); returns what resuming applied. */
    internal suspend fun start(): List<AlertEffect> = mutex.withLock { ensureStarted() }

    private suspend fun ensureStarted(): List<AlertEffect> {
        if (started) return emptyList()
        // everything is read before the runtime counts as started: a failed or cancelled load is tried again next time
        val settings = reading("the settings") { store.settings.first() }
        val loadedDoses = dosesOf(reading("the treatments") { treatments.first() })
        val record = reading("the saved alerts") { store.load() }
        return withContext(NonCancellable) { resume(settings, loadedDoses, record) }
    }

    /** One read of the start; cut off by its caller's time limit, the log says which one took it. */
    private suspend fun <T> reading(
        what: String,
        read: suspend () -> T,
    ): T =
        try {
            read()
        } catch (e: CancellationException) {
            log("start cut off while reading $what")
            // the alarm that woke this check is used up, and nothing is known yet that could set the next one
            attempt(Step.Alarm) { alarm.set(now() + RING_AGAIN_S) }
            throw e
        }

    private suspend fun resume(
        settings: AlertSettings,
        loadedDoses: Doses,
        record: AlertRecord,
    ): List<AlertEffect> {
        own = settings
        doses = loadedDoses
        started = true
        monitoring = record.monitoring
        who = record.who
        notes = record.notes
        muteAllSeen = record.muteAllUntil
        dismissed.clear()
        dismissed += record.dismissed
        for ((key, first) in record.unheardSince) {
            val group = AlertGroup.entries.find { it.wire == key }
            if (group != null) unposted[group] = false else unheard[key] = Unheard(first, last = 0)
        }
        onWrist.clear()
        // unlocked meanwhile (the process was dead): seen
        if (calls.runOr(true) { locked() }) onWrist += record.wrist
        sensor = record.sensor?.window
        // a follower's pump alarms still up show again without sound (a swiped one stays away)
        pumpAlerts = PumpAlerts(record.pump)
        applyPump(pumpAlerts.resume())
        highCheck = HighCheck(record.highCheck)
        applyHigh(highCheck.resume())
        sensorEnded = SensorEndedNotice(record.sensorEnded)
        applySensorEnded(sensorEnded.resume())
        waitsSince = record.sensorWaits
        sensorRead = record.sensorRead
        lastEnd = record.sensorEnd
        val saved = record.machine ?: return emptyList()
        latest = saved.local.last
        role = if (saved.role == AlertRole.WEARER) AlertSide.Wearer else AlertSide.Stream
        return startMachine(saved.role, saved, now())
    }

    private suspend fun rebuildOrUpdate(
        newRole: AlertSide?,
        now: Long,
        first: AlertInput.Reading? = null,
    ) {
        val alertRole = newRole?.let(::alertRoleOf)
        role = newRole
        val m = machine
        if (m != null && m.role == alertRole) {
            run(AlertInput.Settings(effectiveSettings()), now)
            return
        }
        // a new role: the old role's notifications go; the machine drops a saved state of another role
        firing.keys.toList().forEach { g -> android(Step.Notify, g) { presenter.clear(g) } }
        if (alertRole == AlertRole.WEARER) applyPump(pumpAlerts.clearAll())
        firing.clear()
        lastFired.clear()
        mutedCards.clear()
        unposted.clear()
        unheard.clear()
        forgetShown()
        if (alertRole == null) {
            machine = null
            attempt(Step.Alarm) { setAlarm(resumeAt) }
            saved()
            attempt(Step.Publish) { publishUi(now) }
        } else {
            startMachine(alertRole, m?.snapshot(), now, first)
        }
    }

    /** [first]: a reading newer than the source's start, given before it. */
    private suspend fun startMachine(
        alertRole: AlertRole,
        saved: AlertState?,
        now: Long,
        first: AlertInput.Reading? = null,
    ): List<AlertEffect> {
        val m = AlertMachine(alertRole, effectiveSettings(alertRole), doses, newId, zone)
        machine = m
        movedBack = 0
        val effects = m.start(saved ?: ages, saved?.local?.last, sensor, now, elapsed())
        ages = null
        moveBack(m)
        fedReading = (first?.reading ?: saved?.local?.last)?.let { it.t to it.mgdl }
        val reading = first?.let { m.handle(it, now, elapsed()) }.orEmpty()
        // a machine that starts without a saved state of its role (a new role) learns when monitoring started
        val fresh = saved?.role != alertRole && sourceStart != null
        val source = if (fresh) m.handle(AlertInput.Source(sourceStart, first?.sameUntil ?: 0), now, elapsed()) else emptyList()
        return applyAndSave(m, effects + reading + source, now)
    }

    /**
     * The phone's clock at [now]: when it was set back, what this runtime keeps beside the rules moves with what they keep
     * ([AlertMachine.observe]). Before an input's reading is compared with [latest]: the one from before the clock went back
     * would pass for the newest until the clock caught up (#355).
     */
    private fun clockSeen(now: Long) {
        val m = machine ?: return
        m.observe(now, elapsed())
        moveBack(m)
    }

    private fun moveBack(m: AlertMachine) {
        val delta = m.movedBack - movedBack
        if (delta <= 0) return
        movedBack = m.movedBack
        latest = latest?.shiftedBack(delta)
        firing.replaceAll { _, f -> f.shiftedBack(delta) }
        highCheck.shiftBack(delta)
        unheard.replaceAll { _, rang -> Unheard(rang.first - delta, rang.last - delta) }
        newestRead = newestRead?.minus(delta)
        sensorEnded.shiftBack(delta)
        sensorRead = sensorRead?.let { it.copy(t = it.t - delta) }
    }

    private suspend fun run(input: AlertInput, now: Long): List<AlertEffect> {
        val m = machine ?: return emptyList()
        clockSeen(now)
        sensorIs(m, now)
        if (input is AlertInput.Settings) {
            return applyAndSave(m, m.handle(AlertInput.Settings(effectiveSettings()), now, elapsed()), now, input)
        }
        // her pump's data stopped or came back since the last input: this one already rings by it
        val before =
            if (held(now) != ringsHeld) m.handle(AlertInput.Settings(effectiveSettings()), now, elapsed()) else emptyList()
        return applyAndSave(m, before + m.handle(input, now, elapsed()), now, input)
    }

    /**
     * Applies [effects], then saves and publishes. Every step is attempted on its own: a notification Android refused
     * never costs the exact alarm (the only thing that re-checks with the service dead), the saved state or the other
     * notifications. The alarm goes first for the same reason. A failed step is logged and listed in the hub's alert
     * state ([AlertUiState.failedSteps]: the checklist's AlertShown / AlertDelivery) until it works again. An alert
     * whose own notification can't be shown is never silent ([post]): it is shown plain, else as a problem notice, and
     * its own notification is tried again on the next input.
     */
    private suspend fun applyAndSave(
        m: AlertMachine,
        effects: List<AlertEffect>,
        now: Long,
        input: AlertInput? = null,
    ): List<AlertEffect> {
        val muteAll = m.uiState(now).muteAllUntil
        val told = effects.none { it is AlertEffect.Escalated || it is AlertEffect.Mirror } || events.listening()
        val notice = firing[AlertGroup.NO_DATA]?.takeIf { it.waiting }?.id
        notes = AlertNotes.append(notes, AlertNotes.of(input, effects, now, muteAllSeen, muteAll, lastFired, told, notice))
        muteAllSeen = muteAll
        effects.filterIsInstance<AlertEffect.Fire>().forEach { if (!it.firing.waiting) lastFired[it.firing.kind.group] = it.firing.kind }
        // the followers first: whatever happens on this phone, they know
        effects.filterIsInstance<AlertEffect.Mirror>().forEach { e -> attempt(Step.Mirror) { events.publish(e.event) } }
        val scheduled = effects.filterIsInstance<AlertEffect.Schedule>()
        // after a restart the rules only show what is up; one that nobody has heard still rings, unless they end it in the same breath
        val over = effects.filterIsInstance<AlertEffect.Clear>().map { it.id }.toSet()
        val shown =
            effects.map { e ->
                val due = e is AlertEffect.Fire && !e.quiet && e.firing.id !in over && isDue(e.firing.kind.group, now)
                if (due) e.copy(silent = false) else e
            }
        if (shown.any { it is AlertEffect.Fire && !it.silent && !it.quiet }) ringing = now + RING_AGAIN_S
        scheduled.forEach { e -> attempt(Step.Alarm) { setAlarm(earliest(e.at, valueStepAt(now))) } }
        // what this input rings, shows, answers or ends isn't rung as it was first: each says below how it goes on
        val goesOn = effects.mapNotNull(::groupOf).toSet()
        val again = retryUnposted(m, now, skip = goesOn)
        for (e in ringOrder(shown, m.settingsAt(now), again)) {
            when (e) {
                is AlertEffect.Fire -> {
                    val group = e.firing.kind.group
                    firing[group] = e.firing
                    mutedCards.remove(group)
                    val relax = relaxedMin(m, group, now)
                    shownRelax[group] = relax
                    post(m, group, e.firing, e.silent, relax, quiet = e.quiet)
                }

                // the episode's alert on screen again without sound (a reading back out of range, a milder kind), unless
                // the person swiped or tapped it away: then it waits for the next ring
                is AlertEffect.Show -> {
                    val group = e.firing.kind.group
                    firing[group] = e.firing
                    mutedCards.remove(group)
                    // no data's silent notice is news, not an alert back on screen: a swipe hid the one before it
                    if (e.firing.waiting) {
                        dismissed.remove(group)
                        // a no data that nobody heard is over: what is said now has no sound
                        answered(group)
                        logEvent("${e.firing.kind.wire}: the same number, shown without sound")
                    }
                    if (group !in dismissed) {
                        val relax = relaxedMin(m, group, now)
                        shownRelax[group] = relax
                        post(m, group, e.firing, silent = !isDue(group, now), relax)
                    }
                }

                is AlertEffect.Clear -> {
                    val group = e.kind.group
                    if (firing[group].let { it == null || it.id == e.id }) {
                        // gone from the screen before its end: the person swiped or tapped it (it stays away until a ring)
                        if (firing[group] != null && group !in unposted && group !in dismissed && !showing(group)) dismissed += group
                        firing.remove(group)
                        // a ring that nobody heard is over too, unless the next thing said is a milder kind: that one rings then
                        if (unposted[group] != false) unposted.remove(group)
                        shownLook.remove(group)
                        onWrist.remove(group)
                        android(Step.Notify, group) { presenter.clear(group) }
                    }
                }

                is AlertEffect.Back -> {
                    Unit
                }

                // the history line is the (it reads the state)
                is AlertEffect.Mirror -> {
                    Unit
                }

                // #39: the wearer answered the escalated very low: shown again plain, without sound
                is AlertEffect.Answered -> {
                    val group = e.firing.kind.group
                    if (firing[group]?.id == e.firing.id) {
                        firing[group] = e.firing
                        // a sound of Sukrara's own hangs on no notification
                        presenter.answered(group.wire)
                        answered(group)
                        post(m, group, e.firing, silent = true, relaxedMin(m, group, now))
                    }
                }

                // the history line (above)
                is AlertEffect.Escalated -> {
                    Unit
                }

                is AlertEffect.Schedule -> {
                    Unit
                } // applied first, above
            }
        }
        refreshRelaxed(m, now)
        refreshValues(m, now)
        reconcileMutedCards(now)
        // the pump alarms with this input's settings and Mute all (its end wakes the engine: SPEC §8)
        pumpStep(now)
        // *Sensor ended* with this input's settings and Mute all, or the moment the readings have stopped (SPEC §10)
        sensorEndedStep(now)
        ringUnheard(m, now)
        // the unexplained-high checklist with this input's reading, boluses and settings (SPEC §9)
        highStep(now)
        // a value on screen that turns late or stale needs a wake before the engine's own next check
        saved(if (scheduled.isEmpty()) alarmAt else earliest(scheduled.last().at, valueStepAt(now)))
        attempt(Step.Publish) { publishUi(now) }
        return effects
    }

    /**
     * Posts [f] in [group]'s slot. When its notification can't be built or posted (0.14.1: strings missing from the
     * release build, and every alert went unseen), it is shown plain on the same channel (its sound, vibration and Do
     * Not Disturb behaviour), else as a problem notice on *Monitoring problems*; each failure is listed (step +
     * exception class) and logged, and none stops what follows. The alert itself is tried again by [retryUnposted]:
     * silently when a stand-in already rang, else as loud as it was meant to be.
     */
    private suspend fun post(
        m: AlertMachine,
        group: AlertGroup,
        f: Firing,
        silent: Boolean,
        relax: Int,
        quiet: Boolean = false,
    ) {
        // her Alert sources quiet it (SPEC §2): a new alert, shown without sound and never on the wrist
        if (quiet) {
            dismissed.remove(group)
            onWrist -= group
            answered(group)
            logEvent("${f.kind.wire}: shown without sound, another app rings")
            return post(m, group, f, silent = true, relax)
        }
        // swiped or tapped away: only a ring brings it back
        if (silent && group in dismissed) return
        if (!silent) turn()
        val now = now()
        if (!silent) {
            dismissed.remove(group)
            rangAt[group] = now
            rung[group] = f
            // a new notification, judged by the lock at this moment (#248): on the wrist only with the phone locked
            if (calls.runOr(true) { locked() }) onWrist += group else onWrist -= group
        }
        val settings = m.settingsAt(now)
        val who = whoFor(m)
        val shown = withLatest(f)
        val landed = { if (!silent) presenter.late(group) }

        /** Rings from here on, until it has sounded ([settle]). */
        fun ring(
            posted: Boolean,
            how: String = "",
            late: Boolean = false,
        ) {
            if (silent) return
            due += Due(DueRing(group.wire, f.kind, settings.rule(f.kind).alarm || f.escalated, posted, late), f.kind.wire + how, group)
        }
        if (android(Step.Show, group, landed) { presenter.show(shown, settings, silent, who, relax, now) }) {
            postedAt[group] = now
            shown.reading?.let { shownLook[group] = AlertLiveValue.look(it, now, staleS) } ?: shownLook.remove(group)
            // shown, not heard: the ring is still due
            if (!silent || unposted[group] != false) unposted.remove(group)
            forget(Step.Plain, group)
            forget(Step.Problem, group)
            ring(posted = true)
            return
        }
        // given up: it may still land, and while Android hangs its stand-ins wouldn't show either
        val late = gaveUp(Step.Show, group)
        val standIn =
            if (late) {
                false
            } else if (android(Step.Plain, group, landed) { presenter.showPlain(f, settings, silent, who) }) {
                forget(Step.Problem, group)
                true
            } else {
                android(Step.Problem, group, landed) { presenter.showProblem(group, f.kind, silent) }
            }
        val standInLate = !standIn && (gaveUp(Step.Plain, group) || gaveUp(Step.Problem, group))
        ring(standIn, if (standIn) ", as a plain notification" else "", late || standInLate)
        unposted[group] = standIn || (silent && unposted[group] != false) // nothing rang: a loud post stays loud
    }

    /**
     * What of the earlier alerts is still due (unless [skip]: this input says how it goes on): those that rang, but whose own notification
     * Android refused, are posted again without sound; those that are to ring again are returned, to be posted in one order with what this
     * input rings ([ringOrder]).
     */
    private suspend fun retryUnposted(
        m: AlertMachine,
        now: Long,
        skip: Set<AlertGroup>,
    ): List<Firing> {
        val again = mutableListOf<Firing>()
        for ((group, silent) in unposted.toMap()) {
            if (group in skip) continue
            val f = firing[group]
            when {
                // gone meanwhile
                f == null -> unposted.remove(group)

                silent -> post(m, group, f, silent = true, relaxedMin(m, group, now))

                isDue(group, now) -> again += f
            }
        }
        return again
    }

    /** The group whose alert [effect] rings, shows, answers or ends. */
    private fun groupOf(effect: AlertEffect): AlertGroup? =
        when (effect) {
            is AlertEffect.Fire -> effect.firing.kind.group
            is AlertEffect.Show -> effect.firing.kind.group
            is AlertEffect.Answered -> effect.firing.kind.group
            is AlertEffect.Clear -> effect.kind.group
            else -> null
        }

    /** Whether the last ring of [group]'s alert is to ring again: nobody heard it, it isn't of this very moment, and nobody answers now. */
    private fun isDue(
        group: AlertGroup,
        now: Long,
    ) = !holding && unposted[group] == false && isNews(group, now) && now - (rangAt[group] ?: 0) !in 0 until TRY_AGAIN_S

    /**
     * Whether what [group]'s alert says is still known: the newer of its own reading and the last one is at most 15 min old, the age at
     * which the rules end an alert. The wearer's alerts on a follower's phone end only by the wearer's word, which may never come (#372):
     * there a new reading says nothing of the alert, so its own counts alone, and the wearer's repeat brings a newer one. No data stays
     * true without a reading. A low that its source still shows (SPEC §1 "A low that lasts") has an old reading by its nature: it counts
     * from its ring, which comes again every few minutes for as long as the source shows it.
     */
    private fun isNews(
        group: AlertGroup,
        now: Long,
    ): Boolean {
        if (group == AlertGroup.NO_DATA) return true
        val own = firing[group]?.let { f -> f.reading?.t.takeIf { !f.still } ?: f.at }
        val last = latest?.t.takeIf { machine?.role != AlertRole.FOLLOWER_MIRROR }
        val newest = listOfNotNull(own, last).maxOrNull() ?: return true
        return now - newest <= SensorTiming.STOPPED_AFTER_S
    }

    /** The person has seen [group]'s alert (or her other app rings for it): a ring that nobody heard is no longer due. Was one? */
    private fun answered(group: AlertGroup): Boolean {
        if (unposted[group] != false) return false
        unposted[group] = true // shown once more, without sound: Android may never have shown it
        return true
    }

    /** The pump alarms and *Sensor ended* that rang and nobody heard ([unheard]) ring again; those that are over or seen don't. */
    private suspend fun ringUnheard(
        m: AlertMachine,
        now: Long,
    ) {
        if (unheard.isEmpty() || holding) return
        val pump = pumpAlerts.resume().filterIsInstance<PumpAlertEffect.Show>().associateBy { it.kind.wire }
        val ended = noDataAlarm() != null && sensorEnded.state?.let { it.visible && it.rang && !it.seen } == true
        unheard.keys.retainAll { it in pump || (it == DueRing.SENSOR_ENDED && ended) }
        // Mute all holds them as it holds the first ring (SPEC §8, §10)
        if (m.uiState(now).muteAllUntil > now) return
        val again =
            unheard
                .filter { (key, rang) -> inTime(key, now) && now - rang.last !in 0 until TRY_AGAIN_S && due.none { it.other == key } }
                .keys
        applyPump(again.mapNotNull { pump[it] }.map { PumpAlertEffect.Ring(it.kind, it.cause) })
        if (DueRing.SENSOR_ENDED in again) applySensorEnded(SensorEndedEffect.RING)
    }

    /**
     * Whether [key]'s ring that nobody heard is still news, as a glucose alert's is ([isNews]): for 15 min from its first ring, the age at
     * which a reading ends its alert; a pump alarm also as long as the pump's fresh data has it, however long that is (SPEC §8, §10).
     */
    private fun inTime(
        key: String,
        now: Long,
    ): Boolean =
        if (key == DueRing.SENSOR_ENDED) {
            sensorEnded.state?.rangAt?.let { now - it in 0..SensorTiming.STOPPED_AFTER_S } == true
        } else {
            pumpFeed?.fresh(now) == true || unheard[key]?.let { now - it.first in 0..SensorTiming.STOPPED_AFTER_S } == true
        }

    /** Whether something rang that nobody heard and that is still to ring: the alarm is a minute away then. */
    private fun owesRing(now: Long): Boolean =
        (machine?.uiState(now)?.muteAllUntil ?: 0) <= now &&
            (
                unheard.keys.any { inTime(it, now) } ||
                    unposted.any { (group, silent) -> !silent && group in firing && isNews(group, now) }
            )

    /**
     * Runs one effect step (one real call; [group] for a notification slot); a failure is logged (step + exception
     * class, no health data) and remembered until the same step (for the same group) works again.
     */
    private suspend fun attempt(step: Step, group: AlertGroup? = null, block: suspend () -> Unit): Boolean {
        val key = key(step, group)
        return try {
            block()
            failed.remove(key)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failed[key] = e.javaClass.simpleName
            log("${step.name.lowercase()} failed: ${e.javaClass.simpleName}")
            false
        }
    }

    /**
     * [attempt] for a call that shows something on this phone: it is given up when Android doesn't return from it (#367). One that
     * gets to run in time finds no earlier one inside Android, and says so at that very moment ([AlertPresenter.landed]): asked any
     * sooner, Android may return in between, and the new alert's sound would be taken for the late one's.
     */
    private suspend fun android(
        step: Step,
        group: AlertGroup? = null,
        late: () -> Unit = {},
        block: () -> Unit,
    ): Boolean {
        val over = AtomicBoolean()
        return attempt(step, group) {
            try {
                calls.run(late) {
                    if (!over.get()) presenter.landed()
                    block()
                }
            } catch (e: AndroidHangs) {
                over.set(true)
                throw e
            }
        }
    }

    /** [step] was given up the last time ([AndroidHangs]): what it shows may still land. */
    private fun gaveUp(
        step: Step,
        group: AlertGroup? = null,
    ) = failed[key(step, group)] == AndroidHangs::class.java.simpleName

    private fun key(step: Step, group: AlertGroup?) = if (group == null) step.name else "${step.name}:${group.wire}"

    /** [step] of [group] is no longer listed (the alert it stood in for showed). */
    private fun forget(step: Step, group: AlertGroup) {
        failed.remove(key(step, group))
    }

    /**
     * The kinds of effect step [attempt] tracks: [Show] = an alert's own notification (listed as AlertShown until an
     * alert of its group shows again); [Plain] / [Problem] = its stand-ins; [Notify] = updating or removing a shown
     * one, and the muted cards; [Prove] = whether a ring sounded.
     */
    internal enum class Step { Alarm, Show, Plain, Problem, Notify, Prove, Mirror, Save, Publish }

    /**
     * A side muted by this device (from the notification or the app) shows "… alerts muted" with its count-down and
     * the ways out in its group's slot, unless an alert of that group is up; it goes when the mute ends.
     */
    private suspend fun reconcileMutedCards(now: Long) {
        val m = machine ?: return
        val want =
            m
                .uiState(now)
                .quiet
                .filter { it.reason == QuietReason.NOTIFICATION && it.until in (now + 1) until Rules.NEVER }
                .associateBy { it.kind.group }
                .filterKeys { it !in firing }
        for (group in mutedCards.keys - want.keys) android(Step.Notify, group) { presenter.clear(group) }
        mutedCards.keys.retainAll(want.keys)
        for ((group, q) in want) {
            val card = q.kind.side to q.until
            if (mutedCards[group] == card) continue
            // only once shown: a refused post is tried again next time
            if (android(Step.Notify, group) { presenter.showMuted(group, q.kind.side, q.kind, q.until, m.settingsAt(now), now) }) {
                mutedCards[group] = card
            }
        }
    }

    /** *Remind less* / *as usual* swaps the alert's button and interval line: shown again silently. */
    private suspend fun refreshRelaxed(m: AlertMachine, now: Long) {
        for ((group, f) in firing) {
            val relax = relaxedMin(m, group, now)
            if (shownRelax[group] == relax || group in unposted || group in dismissed) continue
            val shown = withLatest(f)
            val posted =
                android(Step.Notify, group) {
                    presenter.show(shown, m.settingsAt(now), silent = true, who = whoFor(m), relaxedMin = relax, now = now)
                }
            if (!posted) continue
            postedAt[group] = now
            shownRelax[group] = relax
            shown.reading?.let { shownLook[group] = AlertLiveValue.look(it, now, staleS) }
        }
    }

    /**
     * #195: every alert up shows the newest reading, posted again without sound when what it says changed enough
     * ([AlertLiveValue]: the value, the arrow, LO / HI or the freshness step changed; never right after it rang).
     * One the person swiped or tapped away stays away (it is noted here when it is found gone). No data's alert keeps
     * its last value: a new reading ends it.
     */
    private suspend fun refreshValues(m: AlertMachine, now: Long) {
        val r = latest ?: return
        deferredAt = null
        for ((group, f) in firing.toMap()) {
            if (f.kind == AlertKind.NO_DATA || group in dismissed || group in unposted) continue
            val shown = shownLook[group] ?: continue
            // its own number isn't dated or is old: only a newer reading has something to say
            if (f.reading.let { it != null && (it.t > r.t || (it.t == r.t && (f.unsure || f.still))) }) continue
            val next = AlertLiveValue.look(r, now, staleS)
            // a reading after such a number: the words change also when the value doesn't
            val dated = f.unsure || f.still
            if (!dated && !AlertLiveValue.changed(shown, next)) continue
            if (AlertLiveValue.justRang(rangAt[group], now)) {
                // it just rang: the update waits for the end of the guard (a wake then, not the next step)
                rangAt[group]?.let { deferredAt = earliest(deferredAt, it + AlertLiveValue.AFTER_RING_S) }
                continue
            }
            if (!showing(group)) {
                dismissed += group
                continue
            }
            val shows = f.copy(reading = r, unsure = false, still = false)
            val posted =
                android(Step.Notify, group) {
                    presenter.show(
                        shows,
                        m.settingsAt(now),
                        silent = true,
                        who = whoFor(m),
                        relaxedMin = relaxedMin(m, group, now),
                        now = now,
                    )
                }
            // not shown: it still says the number nobody can date, so the next input tries again
            if (!posted) continue
            if (dated) firing[group] = shows
            postedAt[group] = now
            shownLook[group] = next
        }
    }

    /** [f] with the newest reading (a level or rate alert shows the value now; no data keeps its last one). */
    private fun withLatest(f: Firing): Firing {
        val r = latest ?: return f
        if (f.kind == AlertKind.NO_DATA || f.reading.let { it != null && it.t >= r.t }) return f
        return f.copy(reading = r, unsure = false, still = false)
    }

    /**
     * Whether [group]'s alert is still on screen; a presenter that can't tell counts as yes, and so does a post of the
     * last [GONE_GRACE_S] (Android lists a notification only once it has handled the post: missing then isn't a swipe).
     */
    private suspend fun showing(group: AlertGroup): Boolean {
        if (postedAt[group].let { it != null && now() - it in 0 until GONE_GRACE_S }) return true
        return calls.runOr(true) { presenter.isShowing(group) }
    }

    /** When a value on screen turns late or stale next (the card's next freshness step), or null. */
    private fun valueStepAt(now: Long): Long? {
        val r = latest ?: return null
        val up = firing.any { (g, f) -> f.kind != AlertKind.NO_DATA && g !in dismissed && g in shownLook }
        return if (up) earliest(AlertLiveValue.nextStepAt(r, now, staleS), deferredAt?.takeIf { it > now }) else null
    }

    private fun earliest(
        a: Long?,
        b: Long?,
    ): Long? = listOfNotNull(a, b).minOrNull()

    private suspend fun setAlarm(at: Long?) {
        val wanted = earliest(earliest(at, sensorEndedAt?.takeIf { it > now() }), ringing)
        alarmWanted = wanted
        alarmCalls.run(late = { alarm.set(alarmWanted) }) { alarm.set(wanted) }
        alarmAt = at
    }

    /** Whose alerts the device shows changed (a role, Start fresh): nothing shown is remembered. */
    private fun forgetShown() {
        shownLook.clear()
        rangAt.clear()
        rung.clear()
        dismissed.clear()
        onWrist.clear()
        postedAt.clear()
    }

    /** The person swiped [kind]'s alert away (#195): it stays away until the next ring. */
    suspend fun dismissed(
        kind: String,
        firingId: String?,
    ) {
        mutex.withLock {
            val group = AlertKind.fromWire(kind)?.group ?: return
            // the swipe of an older notification (a new ring replaced it meanwhile) changes nothing
            if (firingId == null || firing[group]?.id != firingId) return
            dismissed += group
            onWrist -= group
            answered(group)
            saved()
            // the watches stop saying it at once (#248: the wrist says only what the phone shows)
            attempt(Step.Publish) { publishUi(now()) }
        }
    }

    /**
     * The phone was unlocked (#248): the person saw what is up, so it leaves the wrist, and locking again doesn't bring
     * it back: only its next ring with the phone locked does.
     */
    suspend fun unlocked() {
        mutex.withLock {
            if (onWrist.isEmpty()) return
            onWrist.clear()
            saved()
            attempt(Step.Publish) { publishUi(now()) }
        }
    }

    private fun whoFor(m: AlertMachine) = who.takeIf { m.role != AlertRole.WEARER }

    private fun relaxedMin(m: AlertMachine, group: AlertGroup, now: Long) =
        m
            .uiState(now)
            .quiet
            .firstOrNull { it.kind.group == group }
            ?.relaxMin ?: 0

    /**
     * Right before a ring: its turn to sound, with the alarm a minute away until it is [saved]. The phone is kept awake first: a
     * reading over Bluetooth holds nothing, and asleep even the time limits of what hangs stand still.
     */
    private suspend fun turn() {
        ringing = now() + RING_AGAIN_S
        presenter.awake()
        attempt(Step.Alarm) { setAlarm(alarmAt) }
        presenter.beforeRing()
    }

    /**
     * Saves the state, with what rang as rung once it has sounded ([settle]); then nothing is on its way any more and the alarm
     * is the rules' own, [at]. A ring that nobody heard is saved as still due and keeps the alarm a minute away from it, whatever
     * else is saved meanwhile ([owesRing]).
     */
    private suspend fun saved(at: Long? = alarmAt) {
        settle()
        attempt(Step.Save) { save() }
        val now = now()
        val again = if (owesRing(now)) ringing?.takeIf { it > now } ?: (now + RING_AGAIN_S) else null
        if (again == null && ringing == null && at == alarmAt) return
        ringing = again
        attempt(Step.Alarm) { setAlarm(at) }
    }

    /**
     * Waits until everything that is to be heard has sounded, and Sukrara plays what Android didn't ([AlertPresenter.prove]);
     * what nobody heard stays due ([unposted], [unheard]). On a normal ring Android's sound starts at once. Until this is over
     * nothing is saved as rung, so an app that ends here rings again when it is back.
     */
    private suspend fun settle() {
        if (due.isEmpty()) return
        val rings = due.toList()
        due.clear()
        // what is up is told without waiting for its sound
        attempt(Step.Publish) { publishUi(now()) }
        var how = emptyList<Rang>()
        attempt(Step.Prove) {
            how = presenter.prove(rings.map { it.ring })
            if (how.any { it.by == Rang.By.NOBODY }) throw NotHeard()
        }
        rings.forEachIndexed { i, r ->
            val rang = how.getOrNull(i) ?: Rang(Rang.By.NOBODY, "not known whether it sounded")
            logEvent("${r.what}: ${rang.words}")
            r.other?.let { key ->
                if (rang.by == Rang.By.NOBODY) {
                    unheard[key] = Unheard(unheard[key]?.first ?: now(), now())
                } else {
                    unheard.remove(key)
                }
            }
            val group = r.group?.takeIf { it in firing } ?: return@forEachIndexed
            // not heard: again, with its sound; heard but not shown: it still has to show, without a second one
            if (rang.by == Rang.By.NOBODY) {
                unposted[group] = false
            } else if (!r.ring.posted) {
                unposted[group] = true
            }
        }
    }

    /**
     * [ring], which [settle] took for unheard, was heard after all, [how]: a slow phone's player needs longer than anybody waits for it
     * ([RingProof]). It isn't due again. One that was answered, is over or has rung again meanwhile stays as it is.
     */
    suspend fun heardLate(
        ring: DueRing,
        how: String,
    ) {
        mutex.withLock {
            val group = AlertGroup.entries.firstOrNull { it.wire == ring.slot }
            val due = if (group == null) unheard.remove(ring.slot) != null else rung[group]?.kind == ring.kind && answered(group)
            if (!due) return
            logEvent("${if (group == null) ring.slot else ring.kind.wire}: $how")
            failed.remove(key(Step.Prove, null))
            saved()
            attempt(Step.Publish) { publishUi(now()) }
        }
    }

    /** A ring that neither Android nor Sukrara sounded. */
    private class NotHeard : Exception()

    private suspend fun save() {
        val m = machine
        val snapshot = m?.snapshot()
        store.save {
            it.copy(
                machine = snapshot,
                monitoring = monitoring,
                who = who,
                sensor = sensor?.let(::SavedSensor),
                notes = notes,
                muteAllUntil = muteAllSeen,
                dismissed = dismissed.toSet(),
                wrist = onWrist.toSet(),
                unheardSince =
                    unheard.mapValues { (_, rang) -> rang.first } +
                        unposted.filterValues { silent -> !silent }.keys.associate { it.wire to (rangAt[it] ?: 0) },
                pump = pumpAlerts.snapshot(),
                highCheck = highCheck.snapshot(),
                sensorEnded = sensorEnded.state,
                sensorRead = sensorRead,
                sensorEnd = lastEnd,
                sensorWaits = waitsSince,
            )
        }
        val now = now()
        // *Sensor ended* waits without sound until no data is on again: the locked phone's one ring waits too, by the rule of then
        val held = if (sensorEnded.state?.let { it.up && it.shown } == true) noDataOffUntil(now) else 0
        // the machine's settings already have no data off before monitoring started
        lockedBoot(
            LockedBootPlan.of(
                if (held in 1 until Rules.NEVER) m?.settingsAt(held) else m?.settings,
                monitoring,
                m?.engine?.noDataSince(),
                maxOf(m?.uiState(now)?.muteAllUntil ?: 0, held),
                sensor?.with(m?.engine?.last?.t),
                pastEnd = untoldPastEnd(now),
            ),
        )
    }

    /**
     * Whether nobody has told yet that the readings stop past the sensor's end, for a phone that restarts and stays locked
     * ([LockedBootPlan.pastEnd]). Told: they had stopped while this ran, so the notice of this phone's kind has rung, or
     * *Sensor ended* is off, or it was no news here. *Mute all* and no data off for the night only hold it.
     */
    private fun untoldPastEnd(now: Long): Boolean {
        val m = machine ?: return false
        val stops =
            maxOf(
                sensor?.knownEnd ?: 0,
                (m.engine.last?.t ?: 0) + SensorTiming.STOPPED_AFTER_S,
                m.engine.shownUntil(m.settings, now) ?: 0,
            )
        // your own glucose: SensorEndNotifier tells it by itself
        if (m.role == AlertRole.WEARER) return now < stops
        if (!own.sensorEnded) return false
        val up = sensorEnded.state?.takeIf { it.up } ?: return now <= stops || sensorEndedAt != null
        // rang, unless it still has another stop to tell
        return !up.rang || sensorEndedAt != null
    }

    private fun publishUi(now: Long) {
        val m = machine
        val ui = m?.uiState(now) ?: EngineUiState()
        saidSure = endSure()
        val state =
            AlertUiState(
                sensorEndSure = saidSure,
                shownUntil = m?.engine?.shownUntil(m.settings, now)?.let(Instant::ofEpochSecond),
                startHeard = startHeard,
                // no data's silent notice while the number repeats is no alert going off (SPEC §1)
                firingKinds =
                    firing.values
                        .filter { !it.waiting }
                        .map { it.kind.wire }
                        .toSet(),
                // what the wrist says (#248): an alert whose notification is up, its own or a stand-in that rang, and
                // whose ring found the phone locked, with no unlock since
                wristKinds =
                    firing
                        .filter { (g, _) -> g in onWrist && g !in dismissed && unposted[g] != false }
                        .values
                        .map { it.kind.wire }
                        .toSet(),
                status = m?.status(now)?.let(::cardStatusOf) ?: CardStatus.None,
                treatmentQuiet = m?.let { treatmentQuietOf(it.settings, ui) } ?: TreatmentQuiet(),
                mutedUntil = instantOf(ui.muteAllUntil),
                nightUntil = ui.nightUntil.takeIf { it > 0 }?.let(Instant::ofEpochSecond),
                quiet =
                    ui.quiet.map { q ->
                        AlertQuietSide(
                            kind = q.kind.wire,
                            matching = q.matching,
                            reason =
                                when (q.reason) {
                                    QuietReason.NOTIFICATION -> AlertQuietReason.Muted
                                    QuietReason.CARBS -> AlertQuietReason.AfterCarbs
                                    QuietReason.INSULIN -> AlertQuietReason.AfterInsulin
                                    QuietReason.FALLING -> AlertQuietReason.FallingBack
                                    QuietReason.RISING -> AlertQuietReason.RisingBack
                                    null -> null
                                },
                            until = q.until.takeIf { it in 1 until Rules.NEVER }?.let(Instant::ofEpochSecond),
                            relaxMin = q.relaxMin,
                            canRemindLess = q.canRelax,
                        )
                    },
                failedSteps = if (m == null) emptySet() else failed.map { (step, error) -> "$step $error" }.toSet(),
                lately = notes.asReversed().mapNotNull { it.note() },
                heldLow = heldLow(m, now),
            )
        runCatching { nowUp.value = upAt(now, state.quiet, calm = state.heldLow == null) }
        publish(state)
    }

    /**
     * What is up at [now], the newest ring first (two of one reading: the more severe); not what the person swiped away, nor no data's
     * silent notice while the number repeats. [calm]: no low that nobody can date is known beside the last reading.
     */
    private fun upAt(
        now: Long,
        quiet: List<AlertQuietSide>,
        calm: Boolean,
    ): AlertsUp {
        val m = machine ?: return AlertsUp()
        val settings = m.settingsAt(now)
        val value = latest?.takeIf { now - it.t <= SensorTiming.STOPPED_AFTER_S }?.mgdl
        val range = settings.rule(AlertKind.LOW).threshold..<settings.rule(AlertKind.HIGH).threshold
        val ended = sensorEnded.state?.takeIf { it.visible && it.rang && !it.seen }
        return AlertsUp(
            firing
                .filter { (group, f) -> group !in dismissed && !f.waiting }
                .entries
                .sortedWith(compareBy({ -(rangAt[it.key] ?: 0) }, { -it.value.kind.severity }, { it.key.ordinal }))
                .map { (group, f) -> AlertsUp.Alert(withLatest(f), settings, whoFor(m), relaxedMin(m, group, now)) },
            ended?.let { AlertsUp.Ended(whoFor(m), it.sure, alarm = noDataAlarm() == true) },
            quiet,
            calm = calm && value != null && value.toDouble() in range,
        )
    }

    /**
     * The low that is about a number of unknown age, until it is too old to be one, or about one that lasts: its alert's, or with
     * the alert quiet the rules' own, so home goes on saying it.
     */
    private fun heldLow(
        m: AlertMachine?,
        now: Long,
    ): HeldLow? {
        fun low(
            kind: AlertKind,
            r: AlertReading,
            still: Boolean,
            quiet: Boolean,
        ) = HeldLow(kind.wire, UndatedNumber(Instant.ofEpochSecond(r.t), r.mgdl), (m?.settings ?: own).actions.muteMin, still, quiet)
        val f = firing[AlertGroup.LEVEL]
        if (f != null) {
            val r = f.reading?.takeIf { f.still || (f.unsure && Rules.fresh(it, now)) } ?: return null
            return low(f.kind, r, f.still, quiet = false)
        }
        if (m == null || m.role == AlertRole.FOLLOWER_MIRROR) return null
        val (r, still) = m.engine.doubtedLow(m.settings, now) ?: return null
        return low(Rules.kindOf(r, m.settingsAt(now)) ?: return null, r, still, quiet = true)
    }

    private fun alertRoleOf(r: AlertSide): AlertRole =
        when {
            r == AlertSide.Wearer -> AlertRole.WEARER
            r == AlertSide.Stream && own.source == AlertSource.WEARER -> AlertRole.FOLLOWER_MIRROR
            else -> AlertRole.FOLLOWER_OWN
        }

    private fun held(now: Long) = own.rings.isEmpty() || ringsHold(own.ringsPump, now)

    private fun effectiveSettings(alertRole: AlertRole? = machine?.role): AlertSettings {
        ringsHeld = held(now())
        val wearers = if (ringsHeld) own else own.copy(rings = emptySet())
        val base = if (alertRole == null || alertRole == AlertRole.WEARER) wearers else AlertMirror.effective(own, wearer)
        if (monitoring) return base
        return base.withRule(AlertKind.NO_DATA, base.rule(AlertKind.NO_DATA).copy(on = false))
    }

    companion object {
        /** A post this recent (s) is on screen whatever Android lists yet ([showing]). */
        const val GONE_GRACE_S = 5L

        /** A ring that nobody heard isn't tried again for this long (s), whatever comes in: its minute does. */
        private const val TRY_AGAIN_S = 10L

        /** The alarm while a ring is on its way, or after a start that was cut off (s from now). */
        private const val RING_AGAIN_S = 60L

        /** How long after a [reset] the hub's state is taken as it is (s): longer than a change of source takes. */
        private const val RESUME_AFTER_S = 60L

        /** [r] with THE trend it was read with (`TrendRate.annotate`): its rate, what the fast alerts judge, its band. */
        fun readingOf(r: Reading) = AlertReading(r.t.epochSecond, r.mgdl, r.rate, r.trend?.held, r.trend?.band)

        fun dosesOf(treatments: List<Treatment>) =
            Doses(
                carbs = treatments.filter { !it.deleted && it.kind == TreatmentKind.Carbs }.map { it.at.epochSecond }.sorted(),
                rapid = treatments.filter { !it.deleted && it.kind == TreatmentKind.RapidInsulin }.map { it.at.epochSecond }.sorted(),
            )

        /**
         * The engine's window for [s] after [warming], the window it has for the same sensor: a sensor just out of its
         * warm-up keeps its start and warm-up end, so the engine ends the warm-up itself, at the first reading it gets
         * (`SensorTiming.warming`). The hub shows the sensor running as soon as its source has that reading, which can
         * reach the engine a moment later (through the store, or after the sensor in the same state): no data rang for
         * that moment (the owner's phone, 2026-11-18, a new Libre 3 behind LibreLinkUp). A warm-up the source only said is
         * over at [now], when it stops saying it ([SensorWindow.running]). The end is the one the source says now, or none:
         * never one from the warm-up, also in a window saved by a version that made one up (#344).
         */
        fun windowAfter(
            s: SensorState,
            warming: SensorWindow?,
            now: Long,
        ): SensorWindow? {
            val w = windowOf(s)
            if (s !is SensorState.Active || warming == null || warming.warmupEndEpoch == 0L) return w
            return warming.running(now).copy(endEpoch = w?.endEpoch ?: Rules.NEVER)
        }

        /**
         * What [s] says of the sensor's end for *Sensor ended* (SPEC §10), after [before]; null = nothing now (no sensor, its
         * source has just started, Bluetooth off). The hub's *ended* has no date: the end known until then stays. [since]: the
         * hub is heard since then.
         */
        fun endOf(
            s: SensorState,
            before: SensorEndNow?,
            now: Long,
            since: Long,
        ): SensorEndNow? =
            when (s) {
                is SensorState.Active -> {
                    s.endsAt?.let { SensorEndNow(it.epochSecond, id = s.id) }
                }

                is SensorState.PastEnd -> {
                    SensorEndNow(s.endedAt.epochSecond, sourceStart = s.sourceStart?.epochSecond, id = s.id)
                }

                is SensorState.WarmingUp -> {
                    SensorEndNow(Rules.NEVER, id = s.id)
                }

                SensorState.Ended -> {
                    SensorEndNow(before?.end?.takeIf { it <= now } ?: 0, endedAt = Rules.NEVER, sourceStart = since, id = before?.id)
                }

                else -> {
                    null
                }
            }

        /** The last sensor's end after [s]: its own, none for one that runs without a known end, [before] when [s] says nothing. */
        fun lastEndAfter(
            s: SensorState,
            before: SavedSensorEnd?,
        ): SavedSensorEnd? =
            when (s) {
                is SensorState.Active -> s.endsAt?.let { SavedSensorEnd(it.epochSecond, s.id) }
                is SensorState.PastEnd -> SavedSensorEnd(s.endedAt.epochSecond, s.id)
                is SensorState.WarmingUp -> null
                else -> before
            }

        /** The sensor's id in [s] (null: none known, or no sensor). */
        fun idOf(s: SensorState): String? =
            when (s) {
                is SensorState.Active -> s.id
                is SensorState.PastEnd -> s.id
                is SensorState.WarmingUp -> s.id
                else -> null
            }

        /** The engine's sensor life from what the hub shows (null: no window known, no data counts as usual). */
        fun windowOf(s: SensorState): SensorWindow? =
            when (s) {
                is SensorState.Active -> {
                    s.endsAt?.let { SensorWindow(startEpoch = 0, endEpoch = it.epochSecond, warmupEndEpoch = 0) }
                }

                // no data stays quiet from the end on, whether readings still come or not (SPEC §1); every other alert goes on
                is SensorState.PastEnd -> {
                    SensorWindow(startEpoch = 0, endEpoch = s.endedAt.epochSecond, warmupEndEpoch = 0)
                }

                // the card's dates for the same state (`cardInfo`): start = ready − the default warm-up, or its pairing when
                // later. An end the source doesn't know: *No data* is quiet for the longest warm-up from when it said so (#344).
                // A warm-up says nothing of the sensor's end: a made-up one would silence *No data* from that day on
                is SensorState.WarmingUp -> {
                    val ready = s.readyAt?.epochSecond
                    if (ready == null) {
                        s.saidAt?.let { SensorWindow.said(it.epochSecond) }
                    } else {
                        SensorWindow(s.startS(ready), Rules.NEVER, ready)
                    }
                }

                SensorState.Ended -> {
                    SensorWindow(startEpoch = 0, endEpoch = 1, warmupEndEpoch = 0)
                }

                else -> {
                    null
                }
            }

        /**
         * How long each treatment quiets alerts under [s], the rules the engine runs (`Rules.coveringDose`: a dose quiets
         * while `now − t < quietSeconds`), for the cards' mute lines and last-treatment ring; a rule that's off quiets
         * nothing (as the Mac's `CardAlertsMapping.muteEnd`). A quiet the person lifted (*Alert me anyway* on the high /
         * low side, [ui]'s `lifted`) ends for the doses logged up to then, as in the engine.
         */
        fun treatmentQuietOf(s: AlertSettings, ui: EngineUiState = EngineUiState()): TreatmentQuiet =
            TreatmentQuiet(
                rapidS = s.quietSeconds(EngineTreatmentKind.RAPID).takeIf { s.afterInsulin.on },
                carbsS = s.quietSeconds(EngineTreatmentKind.CARBS).takeIf { s.afterCarbs.on },
                rapidLiftedAt = ui.lifted[Side.HIGH] ?: 0,
                carbsLiftedAt = ui.lifted[Side.LOW] ?: 0,
            )

        /** The badge's answer in the card's terms (contracts/graph/status.json). */
        fun cardStatusOf(s: AlertStatus): CardStatus =
            when (s) {
                AlertStatus.None -> {
                    CardStatus.None
                }

                is AlertStatus.Needed -> {
                    CardStatus.Needed(lowSide(s.kind))
                }

                is AlertStatus.Taken -> {
                    CardStatus.Taken(
                        if (s.treatment == EngineTreatmentKind.RAPID) TreatmentKind.RapidInsulin else TreatmentKind.Carbs,
                        s.at,
                        cardEnd(s.until),
                    )
                }

                is AlertStatus.Paused -> {
                    CardStatus.Paused(lowSide(s.kind), cardEnd(s.until))
                }

                is AlertStatus.Muted -> {
                    CardStatus.Muted(cardEnd(s.until))
                }
            }

        /** The card's low side: very low, low and falling fast (what carbs answer). */
        private fun lowSide(k: AlertKind) = k.side == Side.LOW || k.side == Side.FALLING_FAST

        private fun cardEnd(until: Long) = if (until >= Rules.NEVER) CardStatus.NEVER else until

        fun instantOf(muteAllUntil: Long): Instant? =
            when {
                muteAllUntil <= 0 -> null
                muteAllUntil >= Rules.NEVER -> AlertUiState.UNTIL_TURNED_OFF
                else -> Instant.ofEpochSecond(muteAllUntil)
            }
    }
}

/**
 * The part of the hub's [GlucoseState] the alert rules read: the alert side, the stream's name, when monitoring started,
 * the sensor and the source's newest reading: never one Import history brought back, which would put off *No data* while the
 * source is silent (SPEC §1 "Imported readings", #324). Never the hub's `alerts` (the runtime's own output), so publishing the alert state
 * doesn't feed back into the runtime (#44).
 */
internal data class AlertFeed(
    val role: AlertSide?,
    val wearerName: String?,
    val monitoringStartedAt: Instant?,
    val sensor: SensorState,
    val latest: Reading?,
    /** The source in use brought [latest]: the one before it left a reading that is no news of this one. */
    val delivered: Boolean,
    /**
     * The source stands behind its sensor's end now (SPEC §10): a followed phone says itself that it ended or that it has none,
     * an online source answers and knows no other. false = it can't be reached, so a new sensor may have started.
     */
    val says: Boolean,
    /** The sensor's dates are its own: a Nightscout site's start is typed in, and may be an old sensor's. */
    val dated: Boolean,
) {
    companion object {
        fun of(s: GlucoseState): AlertFeed {
            val own = s.lastHeard
            return AlertFeed(
                s.spec?.let(AlertSide::of),
                s.name,
                s.monitoringStartedAt,
                s.sensor,
                own,
                own?.let { GlucoseHubImpl.comesFrom(it, s.spec) } ?: false,
                if (s.spec?.stream == true) s.link?.source?.st in NO_SENSOR else answers(s.source),
                s.spec?.kind != SourceKind.Nightscout,
            )
        }

        /** What a followed phone says when no reading is to come (contracts/sources/status.json). */
        private val NO_SENSOR = setOf("ended", "noSensor")

        private fun answers(s: SourceStatus): Boolean =
            s is SourceStatus.Live || (s is SourceStatus.Interrupted && s.problem == SourceProblem.NoNewReadings)
    }
}

/**
 * How a source alerts (contracts/sources/sources.json `keying`, [SourceSpec.alertRole]): your glucose read here as the
 * wearer; a Sukrara stream mirroring the wearer's alerts or running this phone's rules (*Settings from*); any other
 * source (someone else's glucose from Juggluco) this phone's rules. The same machine roles the wearer / follower roles
 * had, so alerts don't change for them.
 */
internal enum class AlertSide {
    Wearer,
    Stream,
    Other,
    ;

    companion object {
        fun of(spec: SourceSpec): AlertSide =
            when {
                spec.owner -> Wearer
                spec.stream -> Stream
                else -> Other
            }
    }
}

/**
 * What the alert rules read of a glucose the source can't date (docs/56, SPEC §1), beside [AlertFeed] and never without the
 * reading it is about: [latest] = the source's newest reading then (its time and value), [started] = when that source started
 * ([AlertRuntime] compares it as the hub said it). [canBeUndated]: the source is such a one (the Dexcom app's notification);
 * [stream]: another Sukrara's, whose status says it.
 */
internal data class UndatedFeed(
    val started: Instant?,
    val latest: Pair<Long, Int>?,
    val stream: Boolean,
    val canBeUndated: Boolean,
    val same: SameNumber,
    val held: List<UndatedNumber>,
    /** Your own source's start, while the sensor's state waits by it and its app shows the last number since ([repeatsHere]). */
    val startHeard: Instant? = null,
) {
    companion object {
        fun of(s: GlucoseState): UndatedFeed? {
            val spec = s.spec ?: return null
            val undated = spec.kind == SourceKind.DexcomApp
            return UndatedFeed(
                started = s.monitoringStartedAt,
                latest = s.lastHeard?.let { it.t.epochSecond to it.mgdl },
                stream = spec.stream,
                canBeUndated = undated,
                same = s.sameNumber(),
                held = if (undated) s.undated?.held.orEmpty() else emptyList(),
                startHeard = (s.sensor as? SensorState.PastEnd)?.sourceStart?.takeIf { s.repeatsHere() },
            )
        }
    }
}
