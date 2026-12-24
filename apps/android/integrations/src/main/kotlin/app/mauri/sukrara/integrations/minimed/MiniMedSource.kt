// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.minimed

import app.mauri.sukrara.core.data.carelink.CareLinkSensor
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.LifeSettings
import app.mauri.sukrara.core.model.OnlineHealth
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ReadingSource
import app.mauri.sukrara.core.model.SaidSensor
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.keep
import app.mauri.sukrara.core.model.minimed.AccessRestriction
import app.mauri.sukrara.core.model.minimed.MiniMedAlertState
import app.mauri.sukrara.core.model.minimed.MiniMedAlerts
import app.mauri.sukrara.core.model.minimed.MiniMedChannelState
import app.mauri.sukrara.core.model.minimed.MiniMedCheck
import app.mauri.sukrara.core.model.minimed.MiniMedDiagnostic
import app.mauri.sukrara.core.model.minimed.MiniMedFacts
import app.mauri.sukrara.core.model.minimed.MiniMedHealth
import app.mauri.sukrara.core.model.minimed.MiniMedMessageKind
import app.mauri.sukrara.core.model.minimed.MiniMedPath
import app.mauri.sukrara.core.model.minimed.MiniMedPicture
import app.mauri.sukrara.core.model.minimed.MiniMedPost
import app.mauri.sukrara.core.model.minimed.MiniMedRead
import app.mauri.sukrara.core.model.minimed.MiniMedSlots
import app.mauri.sukrara.core.model.minimed.MiniMedSnapshot
import app.mauri.sukrara.core.model.minimed.MiniMedState
import app.mauri.sukrara.core.model.minimed.MiniMedVia
import app.mauri.sukrara.core.model.pump.AlarmKind
import app.mauri.sukrara.core.model.pump.IobPoint
import app.mauri.sukrara.core.model.pump.PumpAlarm
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.core.model.wake.Wakes
import app.mauri.sukrara.integrations.nightscout.site.NsSensor
import app.mauri.sukrara.integrations.nightscout.site.NsSensorLife
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import java.time.Duration
import java.time.Instant
import java.util.Locale
import kotlin.math.abs

/** What the phone tells the source of MiniMed Mobile and Sukrara's notification access (Android's; a fake in tests). */
interface MiniMedPhone {
    /** The MiniMed Mobile installed, null = none. */
    fun installed(): String?

    fun versionCode(pkg: String): Long?

    fun versionName(pkg: String): String?

    /** Sukrara's notification access. */
    fun accessGranted(): Boolean

    /** Android's restricted settings on the access (an install from a file): the steps past them show. */
    fun restriction(): AccessRestriction

    /** MiniMed's words at [versionCode] (on [worker]), null when they can't be loaded. */
    fun vocabulary(
        pkg: String,
        versionCode: Long,
    ): LoadedVocabulary?

    /** The self-check of [v] (on [worker]). */
    fun check(
        v: LoadedVocabulary,
        progress: (Int, Int) -> Unit,
    ): MiniMedCheckResult

    /** Developer options are on (MiniMed's blocker). */
    fun devOptionsOn(): Boolean

    /** The phone's languages in order (MiniMed shows its words in the first it carries). */
    fun languages(): List<Locale> = listOf(Locale.getDefault())

    /** Developer options turned on or off. */
    val devOptions: Flow<Boolean>

    /** The listener is bound. */
    val connected: StateFlow<Boolean>

    /** Where MiniMed's work runs: its looper. */
    val worker: CoroutineDispatcher

    fun rebind()

    fun toggle()
}

/** The check of one MiniMed version as stored. */
@Serializable
data class MiniMedCheckRecord(
    val pkg: String,
    val versionCode: Long,
    val versionName: String = "",
    val check: String,
    val passed: Int = 0,
    val total: Int = 0,
    val failed: List<String> = emptyList(),
    val atS: Long = 0,
)

/**
 * One of the pump's alerts from MiniMed Mobile's alerting posts (#288), as stored: the notification's [key], the alarm
 * [kind] (an `AlarmKind` id; `other` = a title the table lacks), MiniMed's [title], raised at the post's time [t],
 * [cleared] when the post went away (null = still showing).
 */
@Serializable
data class MiniMedAlertRecord(
    val key: String,
    val kind: String,
    val title: String? = null,
    val t: Long,
    val cleared: Long? = null,
)

/** A post waiting to settle (MiniMedSlots), as stored. */
@Serializable
data class MiniMedPendingPost(
    val t: Long,
    val state: String,
    val mgdl: Int? = null,
    val arrows: Int? = null,
)

/**
 * What the source remembers (typed state file `minimed-source`): the checks of MiniMed's versions (the one it trusts),
 * the newest post (its time, state, MiniMed's message and unit), when that state began, the newest reading's time and
 * the slots' grid. A lost file checks MiniMed again and learns the grid again: nothing is read wrong meanwhile.
 */
@Serializable
data class MiniMedSourceState(
    val checks: List<MiniMedCheckRecord> = emptyList(),
    val lastPostS: Long = 0,
    val lastState: String? = null,
    val message: String? = null,
    val messageKind: String? = null,
    /** The language of [message] (a BCP 47 tag): TalkBack reads MiniMed's words in it. */
    val messageLang: String? = null,
    val refusedInARow: Int = 0,
    val removed: Boolean = false,
    /** When the newest post's state began (the pump out of range since, warming up since). */
    val sinceS: Long = 0,
    /**
     * When MiniMed first said that this sensor warms up (0 = it hasn't since the last glucose): the message may come and go
     * (the pump out of range, another of its words) and *No data*'s quiet still counts from here (#344).
     */
    val warmUpS: Long = 0,
    /** The unit MiniMed Mobile shows (`mgdl` / `mmol`), null = not seen. */
    val unit: String? = null,
    val lastReadingS: Long = 0,
    val offsets: List<Int> = emptyList(),
    val phase: Int? = null,
    val lastSlotS: Long? = null,
    val lastSlotMgdl: Int? = null,
    val beforeSlotS: Long? = null,
    val pending: MiniMedPendingPost? = null,
    /** *Show mmol/L in Sukrara too?* answered (asked once, when MiniMed's unit differs from Sukrara's). */
    val unitAsked: Boolean = false,
    /** The pump's alerts: those showing and those cleared in the last [MiniMedSource.ALERTS_KEEP_S]. */
    val alerts: List<MiniMedAlertRecord> = emptyList(),
    /** What the newest readable post showed of the pump's state besides the glucose ([MiniMedSource.shows]), null = none yet. */
    val shown: String? = null,
)

/** A self-check running now: of [versionName], [done] of [total] cases. */
data class MiniMedChecking(
    val pkg: String,
    val versionCode: Long,
    val versionName: String,
    val done: Int,
    val total: Int,
)

/**
 * What the pages show of the notification channel (setup's *Read MiniMed Mobile*, Settings › Source, home's reason):
 * notification [access] and whether the listener is bound; MiniMed installed ([pkg], [versionName]); its version's check
 * ([check] null = not run yet, [checking] while it runs, [result]); Developer options; the channel's state and the
 * source's health; the newest post and reading; MiniMed's own words when it shows a message; the unit it shows.
 */
data class MiniMedPage(
    val access: Boolean = false,
    val connected: Boolean = false,
    val restriction: AccessRestriction = AccessRestriction.None,
    val pkg: String? = null,
    val versionName: String? = null,
    val check: MiniMedCheck? = null,
    val checking: MiniMedChecking? = null,
    val result: MiniMedCheckRecord? = null,
    val devOptions: Boolean = false,
    val channel: MiniMedChannelState = MiniMedChannelState.NotPosting,
    val health: MiniMedHealth = MiniMedHealth.combine(MiniMedChannelState.NotPosting, null),
    val lastPost: Instant? = null,
    val lastReading: Instant? = null,
    val since: Instant? = null,
    val message: String? = null,
    val messageKind: MiniMedMessageKind? = null,
    val messageLang: String? = null,
    val unit: GlucoseUnit? = null,
)

/**
 * The CareLink channel as the MiniMed source reads it (docs/51 D1, [CareLinkChannel]): its [health] (null = not signed
 * in), the readings each answer brings, CareLink's 5-min grid ([phase], seconds into a slot), the sensor it says,
 * whether it is [ahead] of this phone's clock, and whether its readings are [old] ones that look new for that.
 */
class CareLinkFeed(
    val health: Flow<OnlineHealth?> = flowOf(null),
    val readings: Flow<List<Reading>> = emptyFlow(),
    val phase: Flow<Int?> = flowOf(null),
    val sensor: Flow<CareLinkSensor?> = flowOf(null),
    val ahead: Flow<Boolean> = flowOf(false),
    val old: Flow<Boolean> = flowOf(false),
) {
    companion object {
        fun of(c: CareLinkChannel) =
            CareLinkFeed(c.health, c.readings, c.phase, c.view.map { it.sensor }.distinctUntilChanged(), c.ahead, c.old)
    }
}

/**
 * Glucose from a MiniMed 780G (docs/51): MiniMed Mobile's notification on this phone, read by [MiniMedListener] and
 * decided here: a new MiniMed version is checked on the phone before anything it posts is trusted ([MiniMedSelfCheck]);
 * each post through THE reader ([MiniMedRead]) and the slots ([MiniMedSlots]: the pump's grid, its arrow as the sensor
 * rate); the channel's state from what the phone knows ([MiniMedHealth]). Readings wait in a buffer until the hub
 * collects them (a post at the listener's connect, before the hub runs, isn't lost).
 *
 * CareLink is the second channel ([careLink]): its health is combined with the notification's ([MiniMedHealth.combine]:
 * the notification speaks while it's live), its grid places the notification's slots ([MiniMedSlots.careLinkPhase]), its
 * readings join the same [readings] (the hub ranks them under the notification's: CareLink fills gaps, D2) and the
 * sensor's end it says is the sensor's life (`maybeEnd`). Someone else's MiniMed, and yours picked as *MiniMed CareLink*
 * ([setCareLinkOnly]), are CareLink alone: the notification is never read, nor asked for.
 */
class MiniMedSource(
    private val phone: MiniMedPhone,
    private val store: StateStore<MiniMedSourceState>,
    private val clock: Clock,
    /** The person's side of the sensor's life: the wear length and a manual start (the notification says neither). */
    private val life: Flow<LifeSettings> = flowOf(LifeSettings()),
    /** The CareLink channel (docs/51 M3): its health (null = not signed in), readings, grid and sensor. */
    private val careLink: CareLinkFeed = CareLinkFeed(),
    private val log: (String) -> Unit = {},
    /** The notification showed a new reading at this time (epoch s): worth asking CareLink ([CareLinkChannel.news]). */
    private val onNews: (Long) -> Unit = {},
    /** Its picture or message changed, or a pump alert came or went: CareLink says what it means ([CareLinkChannel.changed]). */
    private val onChanged: (Long) -> Unit = {},
    /** Wakes a sleeping phone to decide a post that waits for its double ([settle]). */
    wakes: Wakes = Wakes.none { clock.now().toEpochMilli() },
    /** The monotonic clock in ms (`SystemClock.elapsedRealtime`), null = unknown: a phone's clock that was changed shows. */
    private val elapsed: () -> Long? = { null },
) : ReadingSource,
    MiniMedFeed.Receiver {
    private sealed interface Event {
        class Posted(
            val pkg: String,
            val versionCode: Long,
            val snapshot: MiniMedSnapshot,
            val vocabulary: LoadedVocabulary,
        ) : Event

        class Refused(
            val pkg: String,
        ) : Event

        class Alert(
            val pkg: String,
            val versionCode: Long,
            val key: String,
            val snapshot: MiniMedSnapshot,
            val vocabulary: LoadedVocabulary,
        ) : Event

        class AlertRemoved(
            val key: String,
        ) : Event

        class AlertsShowing(
            val keys: Set<String>,
        ) : Event

        data object Removed : Event

        /** Check the installed version (again with [force]: *Check again*, MiniMed updated). */
        class Check(
            val force: Boolean,
        ) : Event

        data object Refresh : Event

        class Phase(
            val phase: Int?,
        ) : Event

        /** CareLink brought readings up to [newestS]. */
        class CareLinkRead(
            val newestS: Long,
        ) : Event
    }

    private val events = Channel<Event>(Channel.UNLIMITED)

    private val out = Channel<List<Reading>>(BUFFERED_BATCHES, BufferOverflow.DROP_OLDEST)

    private val statusFlow = MutableStateFlow<SourceStatus>(SourceStatus.Connecting)
    override val status: StateFlow<SourceStatus> = statusFlow.asStateFlow()

    private val sensorFlow = MutableStateFlow<SensorState>(SensorState.Active(endsAt = null))
    override val sensor: StateFlow<SensorState> = sensorFlow.asStateFlow()

    private val pageFlow = MutableStateFlow(MiniMedPage())

    /** What the pages show. */
    val page: StateFlow<MiniMedPage> = pageFlow.asStateFlow()

    private val checking = MutableStateFlow<MiniMedChecking?>(null)

    /**
     * The pump's alarms from MiniMed Mobile's alerts (#288): showing, and cleared in the last [ALERTS_KEEP_S]. The
     * MiniMed pump ([MiniMedPumpSource]) hands them to the pump hub with CareLink's.
     */
    val pumpAlarms: Flow<List<PumpAlarm>> =
        store.data
            .map { st -> st.alerts.map { PumpAlarm(AlarmKind.of(it.kind) ?: AlarmKind.Other, it.title, it.t, it.cleared) } }
            .distinctUntilChanged()

    private val iobOut = MutableSharedFlow<IobPoint>(extraBufferCapacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /**
     * The pump's active insulin as MiniMed Mobile's notification shows it, at the post's time (#315): about a minute
     * after the sensor's reading, without internet. Only from the layout's own view, while the pump is in range.
     */
    val pumpIob: Flow<IobPoint> = iobOut.asSharedFlow()

    /** The diagnostic lines already written in this process: one line per distinct post. */
    private val logged = LinkedHashSet<String>()

    /**
     * The sensor's life (sources.json `maybeEnd`): CareLink's end less the wear length, or a manual start with it (the
     * notification says neither).
     */
    val sensorLife: Flow<NsSensor?> =
        combine(life, careLink.sensor) { lf, s -> lifeOf(lf, s, clock.now()) }.distinctUntilChanged()

    private fun lifeOf(
        lf: LifeSettings,
        s: CareLinkSensor?,
        now: Instant,
    ): NsSensor? = NsSensorLife.effective(SourceKind.MiniMed, s?.let { SaidSensor.ending(it.id, it.end) }, lf, now)

    private var slots = MiniMedSlots()

    private val source = MutableStateFlow(false)
    private val careLinkOnly = MutableStateFlow(false)
    private val holds = MutableStateFlow(0)
    private val keeper = ListenerKeeper({ phone.accessGranted() }, phone.connected, { phone.rebind() }, { phone.toggle() })

    override val readings: Flow<List<Reading>> = out.receiveAsFlow()

    /** Another person's glucose from now on: readings the hub hasn't taken yet go with the history, not into theirs. */
    fun leavePerson() {
        while (out.tryReceive().isSuccess) Unit
    }

    override fun onBluetoothOn() = Unit

    override fun onBluetoothOff() = Unit

    /** MiniMed is the source (the app's): the listener stays bound while it is, or while a page [hold]s it. */
    fun setSource(on: Boolean) {
        source.value = on
    }

    /**
     * CareLink alone: someone else's MiniMed (the notification is the wearer's phone's), or yours picked as *MiniMed
     * CareLink* (schema `source.careLinkOnly`).
     */
    fun setCareLinkOnly(on: Boolean) {
        careLinkOnly.value = on
    }

    /** A page that reads the channel is open (setup's step, Settings › Source › MiniMed): keeps the listener bound. */
    fun hold(): AutoCloseable {
        holds.value += 1
        return AutoCloseable { holds.value -= 1 }
    }

    /** Look again now (a page resumed: access may have changed). */
    fun refresh() {
        keeper.look()
        events.trySend(Event.Refresh)
    }

    /** Check the installed MiniMed version now, even if it was checked (*Check again*). */
    fun checkAgain() {
        events.trySend(Event.Check(force = true))
    }

    /** Check the installed version when it hasn't been (setup, as soon as access is on). */
    fun ensureChecked() {
        events.trySend(Event.Check(force = false))
    }

    /** The unit question answered (either way): never asked again. */
    suspend fun unitAnswered() {
        store.update { it.copy(unitAsked = true) }
    }

    /** The question answered, for the pages. */
    val unitAsked: Flow<Boolean> = store.data.map { it.unitAsked }.distinctUntilChanged()

    // MARK: MiniMedFeed.Receiver (MiniMed's looper: hand off only)

    override fun posted(
        pkg: String,
        versionCode: Long,
        snapshot: MiniMedSnapshot,
        vocabulary: LoadedVocabulary,
    ) {
        events.trySend(Event.Posted(pkg, versionCode, snapshot, vocabulary))
    }

    override fun refused(pkg: String) {
        events.trySend(Event.Refused(pkg))
    }

    override fun alert(
        pkg: String,
        versionCode: Long,
        key: String,
        snapshot: MiniMedSnapshot,
        vocabulary: LoadedVocabulary,
    ) {
        events.trySend(Event.Alert(pkg, versionCode, key, snapshot, vocabulary))
    }

    override fun alertRemoved(key: String) {
        events.trySend(Event.AlertRemoved(key))
    }

    override fun alertsShowing(keys: Set<String>) {
        events.trySend(Event.AlertsShowing(keys))
    }

    override fun removed() {
        events.trySend(Event.Removed)
    }

    override fun updated(pkg: String) {
        events.trySend(Event.Check(force = false))
    }

    /** Runs for the app's life: posts are decided whether or not the hub collects (it gets them when it does). */
    fun start(scope: CoroutineScope) {
        MiniMedFeed.receiver = this
        scope.keep("minimed") {
            combine(source, holds) { s, h -> s || h > 0 }.distinctUntilChanged().collect { w ->
                MiniMedFeed.wanted.value = w
                // the listener may be bound already (*Hide the chip*, or before this ran): it hands what shows now, read from here on
                if (w) MiniMedFeed.reread?.invoke()
                events.trySend(Event.Refresh)
            }
        }
        scope.keep("minimed") { keeper.keep(MiniMedFeed.wanted.map { it == true }) }
        scope.keep("minimed") { phone.connected.collect { events.trySend(Event.Refresh) } }
        scope.keep("minimed") { phone.devOptions.collect { events.trySend(Event.Refresh) } }
        scope.keep("minimed") { careLink.health.collect { events.trySend(Event.Refresh) } }
        scope.keep("minimed") { careLink.sensor.collect { events.trySend(Event.Refresh) } }
        scope.keep("minimed") { careLinkOnly.collect { events.trySend(Event.Refresh) } }
        // CareLink's grid places the notification's slots (its time is exact), unless the phone's clock isn't on it
        scope.keep("minimed") {
            combine(careLink.phase, careLink.ahead) { p, ahead -> p.takeUnless { ahead } }
                .distinctUntilChanged()
                .collect { events.trySend(Event.Phase(it)) }
        }
        // CareLink's readings join the notification's: the hub ranks them (D2: CareLink only fills gaps). Not old ones
        // while the phone's clock is behind CareLink's: the notification is on the phone's, and beside it a value CareLink
        // read an hour ago would pass for the newest, and ring (#355)
        scope.keep("minimed") {
            careLink.readings.collect { batch ->
                if (batch.isNotEmpty() && (careLinkOnly.value || !careLink.old.first())) {
                    out.trySend(batch)
                    events.trySend(Event.CareLinkRead(batch.maxOf { it.t.epochSecond }))
                }
            }
        }
        scope.keep("minimed") { life.collect { events.trySend(Event.Refresh) } }
        scope.keep("minimed") { checking.collect { events.trySend(Event.Refresh) } }
        scope.keep("minimed") {
            slots = slotsOf(store.data.first())
            while (true) {
                val wait = if (slots.state.pending != null) SETTLE_TICK_MS else TICK_MS
                val e = withTimeoutOrNull(wait) { events.receive() }
                try {
                    e?.let { handle(it) }
                    flush()
                    publish()
                    settle()
                } catch (x: CancellationException) {
                    throw x
                } catch (x: Exception) {
                    log("minimed source: ${x.javaClass.simpleName}")
                }
            }
        }
    }

    private suspend fun handle(e: Event) {
        when (e) {
            is Event.Posted -> {
                posted(e)
            }

            is Event.Refused -> {
                val now = clock.now().epochSecond
                store.update { it.copy(lastPostS = now, lastState = MiniMedState.NotRecognised.name, refusedInARow = it.refusedInARow + 1) }
            }

            Event.Removed -> {
                store.update { it.copy(removed = true) }
            }

            is Event.Alert -> {
                alert(e)
            }

            is Event.AlertRemoved -> {
                clearAlerts { it.key == e.key }
            }

            is Event.AlertsShowing -> {
                clearAlerts { it.key !in e.keys }
            }

            is Event.Check -> {
                val pkg = phone.installed() ?: return
                val code = phone.versionCode(pkg) ?: return
                if (!e.force && record(store.data.first(), pkg, code) != null) return
                val v = withContext(phone.worker) { phone.vocabulary(pkg, code) }
                if (v == null) {
                    save(MiniMedCheckRecord(pkg, code, phone.versionName(pkg).orEmpty(), MiniMedCheck.Failed.id, 0, 1, listOf("words")))
                } else {
                    check(v)
                }
            }

            Event.Refresh -> {
                Unit
            }

            is Event.Phase -> {
                slots.careLinkPhase(e.phase)
            }

            is Event.CareLinkRead -> {
                store.update { it.copy(lastReadingS = maxOf(it.lastReadingS, e.newestS)) }
            }
        }
    }

    private suspend fun posted(e: Event.Posted) {
        // CareLink alone: someone else's MiniMed (this phone's MiniMed Mobile is another person's pump), or not picked
        if (careLinkOnly.value) return
        var st = store.data.first()
        val t = e.snapshot.postTime.epochSecond
        // the last post is later than now: the phone's clock was set back since (#355)
        val now = clock.now().epochSecond
        val back = st.lastPostS > now
        if (clockJumped() || back) slots.restart()
        // the listener's connect hands the current post again: one already read is skipped
        val read = if (back) t >= st.lastPostS else t <= st.lastPostS
        if (read && st.lastState != null) return
        if (back) {
            store.update {
                it.copy(
                    lastReadingS = minOf(it.lastReadingS, now),
                    sinceS = minOf(it.sinceS, now),
                    warmUpS = minOf(it.warmUpS, now),
                )
            }
        }
        val rec = record(st, e.pkg, e.versionCode) ?: check(e.vocabulary)
        st = store.data.first()
        if (rec.check == MiniMedCheck.Failed.id) {
            // nothing it posts is read: the check failed (AppChanged), MiniMed is still posting
            store.update { it.copy(lastPostS = t, removed = false) }
            return
        }
        val post = MiniMedRead.decide(e.snapshot, e.vocabulary.words)
        if (post.state == MiniMedState.Ignored || post.state == MiniMedState.NotRecognised) {
            diagnostic(post.state.name, e.versionCode, e.snapshot)
        }
        if (post.state == MiniMedState.Ignored) return
        val changed = st.lastState != post.state.name || st.message != post.message
        // what the post shows of the pump; the pump out of range or the app updating says nothing new of it
        val shown = if (post.state in LINKED) shows(e.snapshot, post.message) else null
        val another = shown != null && st.shown != null && shown != st.shown
        if (shown != null && shown != st.shown) log("minimed shows: $shown")
        store.update {
            it.copy(
                lastPostS = t,
                lastState = post.state.name,
                message = post.message,
                messageKind = post.messageKind?.id,
                messageLang = post.message?.let { m -> e.vocabulary.language(m, phone.languages()) },
                refusedInARow = if (post.state == MiniMedState.NotRecognised) it.refusedInARow + 1 else 0,
                removed = false,
                sinceS = if (changed || it.sinceS == 0L) t else it.sinceS,
                warmUpS = warmUpS(it, post, changed, t),
                unit = post.unit?.key ?: it.unit,
                shown = shown ?: it.shown,
            )
        }
        if (another) onChanged(t)
        val iobShown =
            post.via == MiniMedVia.Layout && e.snapshot.views
                ?.get(IOB_VIEW)
                ?.shown == true
        if (shown != null && iobShown) post.iob?.let { iobOut.tryEmit(IobPoint(t, it)) }
        emit(slots.offer(MiniMedSlots.Post(t, post.state, post.mgdl, post.arrows)))
    }

    /** [MiniMedSourceState.warmUpS] after [post] at [t]: a glucose since, MiniMed's or CareLink's, makes the next message a new sensor's. */
    private fun warmUpS(
        st: MiniMedSourceState,
        post: MiniMedPost,
        changed: Boolean,
        t: Long,
    ): Long =
        when {
            post.state.glucose -> 0
            post.messageKind != MiniMedMessageKind.WarmUp -> st.warmUpS
            st.warmUpS > 0 && (!changed || st.lastReadingS <= st.warmUpS) -> st.warmUpS
            else -> t
        }

    /** The phone's clock and the monotonic one at the last post. */
    private var seen: Pair<Long, Long>? = null

    /** The phone's clock was changed since the last post, either way: the pump's grid falls elsewhere on it now. */
    private fun clockJumped(): Boolean {
        val mono = elapsed() ?: return false
        val now = clock.now().toEpochMilli()
        val was = seen
        seen = now to mono
        return was != null && abs((now - was.first) - (mono - was.second)) > JUMP_MS
    }

    /**
     * An alerting post (#288): a pump alert opens an alarm until its post goes; a documented glucose alert is not a pump
     * alarm; any post Sukrara doesn't recognise writes its diagnostic line. Read only from a version whose check
     * passed, never for CareLink alone.
     */
    private suspend fun alert(e: Event.Alert) {
        if (careLinkOnly.value) return
        val rec = record(store.data.first(), e.pkg, e.versionCode)
        if (rec == null || rec.check == MiniMedCheck.Failed.id) return
        val a = MiniMedAlerts.decide(e.snapshot, e.vocabulary.words.alerts)
        if (a.state == MiniMedAlertState.NotRecognised || a.state == MiniMedAlertState.NotAlert) {
            diagnostic("alert ${a.state.name}", e.versionCode, e.snapshot)
        }
        val t = e.snapshot.postTime.epochSecond
        val kind = a.kind?.takeIf { a.state == MiniMedAlertState.Alarm || a.state == MiniMedAlertState.NotRecognised }
        store.update { st ->
            val same = st.alerts.any { it.key == e.key && it.cleared == null && it.kind == kind?.id && it.title == a.title }
            if (same) return@update st
            // the post updated with other words: the old alert ends there
            val kept = st.alerts.map { if (it.key == e.key && it.cleared == null) it.copy(cleared = maxOf(it.t, t)) else it }
            val added = kind?.let { listOf(MiniMedAlertRecord(e.key, it.id, a.title, t)) }.orEmpty()
            st.copy(alerts = keep(kept + added))
        }
        if (kind != null) onChanged(t)
    }

    /** The alerts showing that [gone] says went away end now. */
    private suspend fun clearAlerts(gone: (MiniMedAlertRecord) -> Boolean) {
        val now = clock.now().epochSecond
        if (store.data
                .first()
                .alerts
                .any { it.cleared == null && gone(it) }
        ) {
            onChanged(now)
        }
        store.update { st ->
            if (st.alerts.none { it.cleared == null && gone(it) }) return@update st
            st.copy(alerts = keep(st.alerts.map { if (it.cleared == null && gone(it)) it.copy(cleared = maxOf(it.t, now)) else it }))
        }
    }

    /** Those showing and those cleared in the last [ALERTS_KEEP_S], at most [MAX_ALERTS], oldest first. */
    private fun keep(alerts: List<MiniMedAlertRecord>): List<MiniMedAlertRecord> {
        val from = clock.now().epochSecond - ALERTS_KEEP_S
        return alerts.filter { (it.cleared ?: Long.MAX_VALUE) >= from }.sortedBy { it.t }.takeLast(MAX_ALERTS)
    }

    /** The post's diagnostic line ([MiniMedDiagnostic]), once per distinct line in this process. */
    private fun diagnostic(
        why: String,
        versionCode: Long,
        snapshot: MiniMedSnapshot,
    ) {
        val line = MiniMedDiagnostic.line(why, versionCode, snapshot)
        if (!logged.add(line)) return
        if (logged.size > MAX_LOGGED) logged.remove(logged.first())
        log(line)
    }

    /** Runs the self-check of [v], stores and returns its record. */
    private suspend fun check(v: LoadedVocabulary): MiniMedCheckRecord {
        val name = phone.versionName(v.pkg).orEmpty()
        checking.value = MiniMedChecking(v.pkg, v.versionCode, name, 0, 0)
        val r =
            try {
                withContext(phone.worker) {
                    phone.check(v) { done, total -> checking.value = MiniMedChecking(v.pkg, v.versionCode, name, done, total) }
                }
            } finally {
                checking.value = null
            }
        log("minimed check ${v.pkg} version ${v.versionCode}: ${r.check.id}, ${r.passed} of ${r.total} checks")
        val rec =
            MiniMedCheckRecord(
                v.pkg,
                v.versionCode,
                name,
                r.check.id,
                r.passed,
                r.total,
                r.failed.take(MAX_FAILED),
                clock.now().epochSecond,
            )
        save(rec)
        return rec
    }

    private suspend fun save(rec: MiniMedCheckRecord) {
        store.update { st ->
            st.copy(checks = (st.checks.filterNot { it.pkg == rec.pkg && it.versionCode == rec.versionCode } + rec).takeLast(KEEP_CHECKS))
        }
    }

    private fun record(
        st: MiniMedSourceState,
        pkg: String?,
        code: Long?,
    ): MiniMedCheckRecord? = st.checks.lastOrNull { it.pkg == pkg && it.versionCode == code }

    private suspend fun flush() {
        if (slots.state.pending == null) return
        emit(slots.flush(clock.now().epochSecond))
    }

    /** A glucose waiting for its post's double is decided within seconds also when the phone falls asleep first. */
    private val settling =
        wakes.slot {
            events.trySend(Event.Refresh)
            waiting.first { it == null }
        }
    private val waiting = MutableStateFlow<Long?>(null)

    private fun settle() {
        val t = slots.state.pending?.t
        if (t == waiting.value) return
        waiting.value = t
        if (t == null) settling.cancel() else settling.plan(SETTLED_MS)
    }

    private suspend fun emit(found: List<MiniMedSlots.Slot>) {
        val s = slots.state
        store.update {
            it.copy(
                offsets = s.offsets,
                phase = s.phase,
                lastSlotS = s.lastT,
                lastSlotMgdl = s.lastMgdl,
                beforeSlotS = s.beforeT,
                pending = s.pending?.let { p -> MiniMedPendingPost(p.t, p.state.name, p.mgdl, p.arrows) },
                lastReadingS = maxOf(it.lastReadingS, found.maxOfOrNull { r -> r.t } ?: 0L),
            )
        }
        if (found.isEmpty()) return
        onNews(clock.now().epochSecond - MiniMedSlots.SETTLE_S)
        out.trySend(found.map { Reading(Instant.ofEpochSecond(it.t), it.mgdl, it.rate, SourceId.MiniMed) })
    }

    private fun slotsOf(st: MiniMedSourceState): MiniMedSlots =
        MiniMedSlots(
            MiniMedSlots.State(
                offsets = st.offsets,
                phase = st.phase,
                lastT = st.lastSlotS,
                lastMgdl = st.lastSlotMgdl,
                beforeT = st.beforeSlotS,
                pending =
                    st.pending?.let { p ->
                        MiniMedState.entries.firstOrNull { it.name == p.state }?.let { MiniMedSlots.Post(p.t, it, p.mgdl, p.arrows) }
                    },
            ),
        )

    private suspend fun publish() {
        val now = clock.now()
        val st = store.data.first()
        val access = phone.accessGranted()
        val connected = phone.connected.value
        val pkg = phone.installed()
        val code = pkg?.let(phone::versionCode)
        val rec = record(st, pkg, code)
        val running = checking.value?.takeIf { it.pkg == pkg && it.versionCode == code }
        val check =
            if (running !=
                null
            ) {
                MiniMedCheck.Checking
            } else {
                rec?.check?.let { id -> MiniMedCheck.entries.firstOrNull { it.id == id } }
            }
        val last = st.lastState?.let { s -> MiniMedState.entries.firstOrNull { it.name == s } }
        val kind = MiniMedMessageKind.of(st.messageKind)
        val facts =
            MiniMedFacts(
                access = access,
                installed = pkg != null,
                check = check ?: MiniMedCheck.Checking,
                removed = st.removed,
                lastPostAge =
                    st.lastPostS.takeIf { it > 0 }?.let {
                        Duration
                            .between(
                                Instant.ofEpochSecond(it),
                                now,
                            ).coerceAtLeast(Duration.ZERO)
                    },
                lastPost = last,
                refusedInARow = st.refusedInARow,
                messageKind = kind,
            )
        // no MiniMed Mobile here: that says it all (not whether Sukrara may read notifications)
        val channel = if (pkg == null) MiniMedChannelState.AppMissing else MiniMedHealth.channel(facts)
        // CareLink alone (someone else's, or yours picked so): the notification channel isn't in use
        val online = careLinkOnly.value
        val health = MiniMedHealth.combine(channel.takeIf { !online }, careLink.health.first())
        val lastReading = st.lastReadingS.takeIf { it > 0 }?.let(Instant::ofEpochSecond)
        val waitingForListener = !online && access && !connected && st.lastPostS == 0L
        val said = careLink.sensor.first()
        statusFlow.value =
            when {
                health.path != MiniMedPath.None -> {
                    lastReading?.let { SourceStatus.Live(it) } ?: SourceStatus.Connecting
                }

                waitingForListener ||
                    health.notification == MiniMedChannelState.WarmingUp ||
                    (health.notification == null && health.careLink == OnlineHealth.Connecting) -> {
                    SourceStatus.Connecting
                }

                else -> {
                    SourceStatus.Interrupted(
                        lastReading ?: st.lastPostS.takeIf { it > 0 }?.let(Instant::ofEpochSecond) ?: now,
                        health.notification?.problem ?: health.careLink?.problem,
                    )
                }
            }
        sensorFlow.value =
            when {
                !online &&
                    last == MiniMedState.Message &&
                    kind == MiniMedMessageKind.WarmUp &&
                    channel == MiniMedChannelState.WarmingUp &&
                    // a reading since (CareLink's) ends it: a value never waits behind an older message
                    st.lastReadingS <= st.warmUpS -> {
                    // MiniMed says that it warms up, not until when
                    SensorState.WarmingUp(readyAt = null, saidAt = Instant.ofEpochSecond(st.warmUpS))
                }

                else -> {
                    lifeOf(life.first(), said, now)?.said(lastReading, now) ?: SensorState.Active(endsAt = null)
                }
            }
        pageFlow.value =
            MiniMedPage(
                access = access,
                connected = connected,
                restriction = phone.restriction(),
                pkg = pkg,
                versionName = pkg?.let(phone::versionName),
                check = check,
                checking = running,
                result = rec,
                devOptions = phone.devOptionsOn(),
                channel = channel,
                health = health,
                lastPost = st.lastPostS.takeIf { it > 0 }?.let(Instant::ofEpochSecond),
                lastReading = lastReading,
                since = st.sinceS.takeIf { it > 0 }?.let(Instant::ofEpochSecond),
                message = st.message,
                messageKind = kind,
                messageLang = st.messageLang,
                unit = GlucoseUnit.entries.firstOrNull { it.key == st.unit },
            )
    }

    companion object {
        private const val TICK_MS = 30_000L
        private const val SETTLE_TICK_MS = 1_000L

        /** When a waiting post is decided at the latest: a moment past [MiniMedSlots.SETTLE_S]. */
        private const val SETTLED_MS = (MiniMedSlots.SETTLE_S + 2) * 1000

        /** The clock moved by more than this between two posts: changed. The slots' windows forgive less. */
        private const val JUMP_MS = 15_000L
        private const val BUFFERED_BATCHES = 64
        private const val KEEP_CHECKS = 3
        private const val MAX_FAILED = 20
        private const val MAX_ALERTS = 50
        private const val MAX_LOGGED = 64
        private const val IOB_VIEW = "message_active_insulin_value"

        /** The states in which MiniMed Mobile shows the pump as it is now. */
        private val LINKED =
            setOf(MiniMedState.Value, MiniMedState.High, MiniMedState.Low, MiniMedState.NoValue, MiniMedState.Message)
        private val DIGITS = Regex("[0-9]")

        /** What [s] shows of the pump's state: each picture as facts and MiniMed's message, its digits masked. */
        fun shows(
            s: MiniMedSnapshot,
            message: String?,
        ): String {
            val pictures = MiniMedPicture.VIEWS.map { name -> name + "=" + (s.pictures[name]?.line ?: "-") }
            return (pictures + listOfNotNull(message?.let { "message=" + it.replace(DIGITS, "#") })).joinToString(" ")
        }

        /** How long a cleared alert stays in [pumpAlarms] (the hub keeps its own history). */
        const val ALERTS_KEEP_S = 86_400L
    }
}
