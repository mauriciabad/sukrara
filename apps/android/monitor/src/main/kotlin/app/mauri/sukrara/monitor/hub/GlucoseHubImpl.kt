// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.hub

import app.mauri.sukrara.core.data.readings.EarlierClock
import app.mauri.sukrara.core.model.AlertUiState
import app.mauri.sukrara.core.model.CardStatus
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.ClockBehind
import app.mauri.sukrara.core.model.DispatcherProvider
import app.mauri.sukrara.core.model.GlucoseHub
import app.mauri.sukrara.core.model.GlucoseRange
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.LinkState
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ReadingSource
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SensorTiming
import app.mauri.sukrara.core.model.ServiceState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.at
import app.mauri.sukrara.core.model.keep
import app.mauri.sukrara.core.model.nextPhaseAt
import app.mauri.sukrara.core.model.storage.ReadingsRepository
import app.mauri.sukrara.core.model.storage.StateStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import java.time.Duration
import java.time.Instant

/** What the hub keeps across process restarts (a typed state file). */
@Serializable
data class MonitorRecord(
    /** [GlucoseState.monitoringStartedAt] in epoch ms; null = not monitoring yet. */
    val startedAtEpochMs: Long? = null,
    /**
     * Readings stamped at or before this (epoch ms) don't arm monitoring ([GlucoseHubImpl.resetMonitoring] with a
     * fence: a forgotten sensor, a follow that ended); saved, so a restart can't drop it (#128). null = no fence.
     */
    val armAfterEpochMs: Long? = null,
    /** The source [startedAtEpochMs] is of ([GlucoseHubImpl.sourceId]); null = saved before it was kept. */
    val source: String? = null,
    /** [GlucoseState.startedAnew]; with no start yet, the one that comes next of [source] is it. */
    val anew: Boolean = false,
)

/**
 * The one glucose state source ([GlucoseHub]). Its inputs:
 *  - whose glucose and where from (the source store),
 *  - the stored readings of the last [WINDOW] (`ReadingsRepository`, which every accepted reading goes through first),
 *  - [MonitorRecord] (when monitoring started),
 *  - exactly one attached [ReadingSource] at a time ([attach], run by the monitoring service),
 *  - the setters of the alert runtime / follower engine and the service's own state.
 *
 * Bookkeeping runs on one serial dispatcher; [state] is updated atomically.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class GlucoseHubImpl(
    private val scope: CoroutineScope,
    dispatchers: DispatcherProvider,
    private val clock: Clock,
    private val readings: ReadingsRepository,
    private val record: StateStore<MonitorRecord>,
    private val spec: kotlinx.coroutines.flow.Flow<SourceSpec?>,
) : GlucoseHub {
    private val serial = dispatchers.default.limitedParallelism(1)
    private val mutableState = MutableStateFlow(GlucoseState.Initial)
    override val state: StateFlow<GlucoseState> = mutableState.asStateFlow()

    private val sourceSensor = MutableStateFlow<SensorState>(SensorState.None)

    /** The follower engine's link, kept while another source is in use: shown only while the stream is the source. */
    private val followLink = MutableStateFlow<LinkState?>(null)

    /** The name each other source gives whose glucose it reads ([setName]). */
    private val names = MutableStateFlow<Map<SourceKind, String>>(emptyMap())
    private val bluetoothOn = MutableStateFlow(true)

    /**
     * When the source last started ([attach]; for a sensor read here, Bluetooth back on): a sensor past its end isn't said to
     * have ended before its readings had the time to come ([SensorState.PastEnd.sourceStart], #343).
     */
    private val sourceStart = MutableStateFlow<Instant?>(null)

    /** The source [sourceStart] is of. */
    private var startOf: SourceSpec? = null

    // serial dispatcher only
    private var attachedJob: Job? = null

    @Volatile private var attachedSource: ReadingSource? = null

    private val inputsLoaded = CompletableDeferred<Unit>()

    /** What is set up to read, as the starter last found it ([expectReadings]); null = nothing, or not asked yet. */
    private val expected = MutableStateFlow<SourceSpec?>(null)

    /** The starter found nothing set up to read: a source that connects all the same (no account yet) arms nothing. */
    @Volatile private var nothingToRead = false

    /** Counts [resetMonitoring]: each is followed by a look at whether a source still reads. */
    private val resets = MutableStateFlow(0)

    /** Counts [reread]s, and the last one whose readings are in [state]. */
    private val asked = MutableStateFlow(0)
    private val read = MutableStateFlow(0)

    /** Reads the stored readings anew: once this returns, [state] holds none that was deleted before the call. */
    suspend fun reread() {
        val n = asked.updateAndGet { it + 1 }
        read.first { it >= n }
    }

    /** Completes once the source and the record have been read (after [start]). */
    suspend fun awaitInputs() = inputsLoaded.await()

    /** Follows the source, the stored readings and the record. Call once, after the app's storage is ready. */
    fun start(): Job =
        scope.keep("glucose hub", serial, vital = true) {
            // source and record land in one update: a state with the source but not yet `monitoringStartedAt` would
            // briefly look "not monitoring" to the alert runtime (no data off, a showing no-data alert cleared)
            launch {
                combine(spec, record.data, ::Pair).collect { (r, rec) ->
                    val startedAt = rec.startedAtEpochMs?.let(Instant::ofEpochMilli)
                    // what the last source said of the time is no word of this one's
                    if (state.value.spec.let { it != null && it != r }) clock.forget()
                    stamps(r, emptyList())
                    mutableState.update {
                        named(it.copy(spec = r, monitoringStartedAt = startedAt, startedAnew = startedAt != null && rec.anew))
                    }
                    inputsLoaded.complete(Unit)
                }
            }
            // a source that starts arms monitoring, also before its first reading: a sensor paired but silent from the
            // start still rings no data, counted from then. On the start itself (a transition): it needs no
            // word of the starter (Android brought the service back)
            launch {
                state.map { sourceStarted(it) }.distinctUntilChanged().collect { started ->
                    if (started && !nothingToRead) state.value.spec?.let { arm(it) }
                }
            }
            // the start is one moment, and a reset can land after it while the source reads on (another person's glucose, a
            // sign-in into a source already attached): then nothing would arm no data until a reading comes, maybe never.
            // So what is set up to read and runs is armed whatever came first (#354)
            launch {
                combine(state.map { it.spec to sourceStarted(it) }.distinctUntilChanged(), expected, resets) { (now, started), e, _ ->
                    e.takeIf { started && it == now }
                }.collect { reads ->
                    // THE source, not the hub's copy: one just replaced by a source that doesn't run yet arms nothing
                    if (reads != null && spec.first() == reads) arm(reads) { expected.value == reads }
                }
            }
            launch {
                combine(windowStarts(), asked, ::Pair)
                    .flatMapLatest { (from, n) -> readings.window(from).map { n to it } }
                    .collect { (n, stored) ->
                        applyWindow(stored)
                        read.value = n
                    }
            }
            launch {
                // your glucose read here: its sensor needs Bluetooth (a stream has its own Bluetooth state; an online source
                // needs none)
                val wearer = state.map(::readsSensor).distinctUntilChanged()
                val latest = state.map { it.latest?.t?.epochSecond }.distinctUntilChanged()
                combine(sourceSensor, bluetoothOn, wearer, latest, sourceStart) { sensor, on, isWearer, latestS, start ->
                    Triple(if (isWearer && !on) SensorState.BluetoothOff else sensor, latestS, start?.epochSecond)
                }.collectLatest { (sensor, latestS, startS) -> showSensor(sensor, latestS, startS) }
            }
        }

    /**
     * Makes [source] the hub's one input until the caller is cancelled. Attaching another source first stops this one
     * (its collection is cancelled, so it stops), so two sources never feed the hub together.
     */
    suspend fun attach(source: ReadingSource) {
        withContext(serial) {
            attachedJob?.cancelAndJoin()
            val self = coroutineContext[Job]
            attachedJob = self
            attachedSource = source
            sourceStarts()
            // what was shown while nothing was read (its readings stopped with the source) never passes for this one's word
            sourceSensor.value = source.sensor.value
            mutableState.update {
                val sensor = if (readsSensor(it) && !bluetoothOn.value) SensorState.BluetoothOff else sourceSensor.value
                val now = clock.now().epochSecond
                it.copy(sensor = sensor.at(it.latest?.t?.epochSecond, now, sourceStart.value?.epochSecond), sensorOf = it.spec)
            }
            // a source attached while Bluetooth is off hears it now, not only at the next change
            if (!bluetoothOn.value) source.onBluetoothOff()
            try {
                coroutineScope {
                    launch { source.sensor.collect(::onSourceSensor) }
                    launch { source.status.collect { s -> mutableState.update { it.copy(source = s) } } }
                    launch { source.readings.collect(::accept) }
                }
            } finally {
                if (attachedJob === self) {
                    attachedJob = null
                    attachedSource = null
                    mutableState.update { it.copy(source = SourceStatus.NotStarted) }
                }
            }
        }
    }

    /** Readings from outside the attached source's flow are accepted only while a source is attached. */
    override suspend fun ingest(
        readings: List<Reading>,
        from: SourceId,
    ) {
        if (attachedSource != null) accept(readings)
    }

    override fun setSource(status: SourceStatus) = mutableState.update { it.copy(source = status) }

    override fun setSensor(sensor: SensorState) = onSourceSensor(sensor)

    /** The alert runtime's own answer; the state shows it through [shown]. */
    private val alertsSaid = MutableStateFlow(AlertUiState())

    private val pumpUnheard = MutableStateFlow(false)

    override fun setAlerts(alerts: AlertUiState) {
        alertsSaid.value = alerts
        mutableState.update { it.copy(alerts = shown()) }
    }

    /**
     * A pump is used here and nothing is heard of it (none chosen yet after an update, its data never came): it may correct
     * highs by itself, so no surface asks for insulin (contracts/alerts/SPEC.md §2 "Automatic doses"; with data the renderer
     * answers, `StatusBadge.shown`). The alerts themselves ring as always.
     */
    fun setPumpUnheard(on: Boolean) {
        pumpUnheard.value = on
        mutableState.update { it.copy(alerts = shown()) }
    }

    private fun shown(): AlertUiState =
        alertsSaid.value.let {
            if (pumpUnheard.value &&
                it.status == CardStatus.Needed(lowSide = false)
            ) {
                it.copy(status = CardStatus.None)
            } else {
                it
            }
        }

    /** The follower engine's link: the state shows it (and its wearer's name) only while a stream is the source. */
    override fun setLink(link: LinkState?) {
        followLink.value = link
        mutableState.update(::named)
    }

    /** The name [kind] gives whose glucose it reads (LibreLinkUp's person; null = none), shown while it is the source. */
    fun setName(
        kind: SourceKind,
        name: String?,
    ) {
        names.update { if (name.isNullOrBlank()) it - kind else it + (kind to name) }
        mutableState.update(::named)
    }

    /** [s] with the link and the name of its source only: another source's never show (Appendix G finding 3). */
    private fun named(s: GlucoseState): GlucoseState {
        val spec = s.spec
        val link = followLink.value.takeIf { spec?.stream == true }
        val name =
            when {
                spec == null -> null
                spec.stream -> link?.wearerName
                else -> names.value[spec.kind]
            }?.takeIf { it.isNotBlank() }
        return if (s.link == link && s.name == name) s else s.copy(link = link, name = name)
    }

    /**
     * Back to "Not monitoring" after the person removed the sensor, changed whose glucose or a follow ended (an explicit
     * action or ending only: a source glitch never disarms the no-data alarm). With [fence] (a forgotten sensor; a
     * follow that ended, was stopped or whose nearby codes differed, #128) a reading still on its way (queued in the
     * source, a relay or Bluetooth before it stopped) is stored but doesn't arm monitoring again: only a reading
     * stamped after this moment does. Without (a join: its backfill is stamped before the join, and must arm no data)
     * any earlier fence goes, and a source that is set up and reads on counts again from now ([expectReadings]). The
     * fence is saved with the record.
     */
    suspend fun resetMonitoring(fence: Boolean = false) {
        // an ending: nothing is expected until a start finds something to read
        if (fence) expected.value = null
        val at = if (fence) clock.now().toEpochMilli() else null
        try {
            record.update { MonitorRecord(armAfterEpochMs = at) }
        } finally {
            resets.update { it + 1 }
        }
    }

    /**
     * [source] is set up to read ([Readiness.Ready][app.mauri.sukrara.monitor.service.Readiness]): said by the starter on
     * every start and health check. As long as it is the source and runs, no data is armed: counted from its start, or
     * from the reset that came after it. The same again changes nothing.
     */
    fun expectReadings(source: SourceSpec) {
        nothingToRead = false
        expected.value = source
    }

    /** Nothing is set up to read: not monitoring, as after an ending, until [expectReadings]. */
    suspend fun expectNothing() {
        nothingToRead = true
        expected.value = null
        // the record itself, not the state's copy of it: a source that connected just now armed it
        if (record.data.first().startedAtEpochMs != null) resetMonitoring(fence = true)
    }

    /**
     * The phone's clock or its zone changed: what a clock set back leaves out goes from the state at once ([readings]), not
     * only with the next reading (#355).
     */
    suspend fun onClockChanged() {
        readings.clockChanged()
        noteClock(null, null, clock.now())
    }

    fun setService(service: ServiceState) = mutableState.update { it.copy(service = service) }

    /**
     * The source starts: its readings get their time to come from now. Not again while the same source's last start still
     * waits for one: starts a few minutes apart would keep a sensor that has ended past its end for ever.
     */
    private fun sourceStarts() {
        val now = clock.now()
        val s = state.value
        val waits =
            sourceStart.value?.let { was ->
                startOf == s.spec &&
                    s.latest?.t.let { it == null || it < was } &&
                    Duration.between(was, now).seconds in 0..SensorTiming.STOPPED_AFTER_S
            } == true
        if (waits) return
        startOf = s.spec
        sourceStart.value = now
    }

    /** Bluetooth power changed (the service's receiver): the wearer sees "Bluetooth off"; the source reconnects. */
    fun onBluetoothChanged(on: Boolean) {
        if (bluetoothOn.value == on) return
        if (on && readsSensor(state.value)) sourceStarts()
        bluetoothOn.value = on
        attachedSource?.let { if (on) it.onBluetoothOn() else it.onBluetoothOff() }
    }

    private suspend fun accept(batch: List<Reading>) {
        hears(batch)
        val now = clock.now()
        // with this phone's clock behind, [clock] goes by the readings (#396); one stamped ahead of that too would look fresh for too long (and the same reading delivered
        // again can't be stored under a substitute time): dropped; the missing data then shows and alarms as no data,
        // and home says the phone's clock is behind (#50); every LO / HI is stored as the flag (39 / 401, no rate)
        // whichever source sent which raw number
        // a reading still on its way from the source used before a source change is dropped: after a change of whose
        // glucose it would be the previous person's (docs/44 edge case 15)
        val spec = state.value.spec
        val current = batch.filter { comesFrom(it, spec) }
        val (future, valid) = current.mapNotNull(GlucoseRange::normalise).partition { it.t.isAfter(now + FUTURE_TOLERANCE) }
        noteClock(future.maxOfOrNull { it.t }, valid.maxOfOrNull { it.t }, now)
        if (valid.isEmpty()) return
        readings.upsert(valid)
        val startedAt = now.toEpochMilli()
        val of = spec?.let(::sourceId)
        record.update {
            // the fence is read inside the update (and saved with it): a reset landing meanwhile still holds
            val fence = it.armAfterEpochMs?.let(Instant::ofEpochMilli)
            val arms = fence == null || valid.any { r -> r.t.isAfter(fence) }
            if (it.startedAtEpochMs == null && arms) MonitorRecord(startedAt, source = of, anew = it.anew && it.source == of) else it
        }
    }

    /**
     * Monitoring [source] starts now, unless it already has (the first reading, or its start) or is no longer [wanted].
     * Another source than the one it started with counts anew, never from the older one's last reading (SPEC §1).
     */
    private suspend fun arm(
        source: SourceSpec,
        wanted: () -> Boolean = { true },
    ) {
        val at = clock.now().toEpochMilli()
        val of = sourceId(source)
        record.update {
            when {
                // read inside the update: an ending that landed meanwhile holds
                !wanted() || (it.startedAtEpochMs != null && it.source == of) -> it

                // armed by a version that didn't say of what: the start stays
                it.startedAtEpochMs != null && it.source == null -> it.copy(source = of)

                else -> MonitorRecord(at, source = of, anew = it.startedAtEpochMs == null && it.anew && it.source == of)
            }
        }
    }

    /**
     * A scan paired the sensor that this phone reads itself, the same one again or another in its place: a new start, also when the
     * sensor was the source already (SPEC §1 "The same source started anew by hand"). [state] has it once this returns, so whoever
     * starts the sensor over after it can't have *No data* ring for the silence before the scan. With nothing monitored before, the
     * sensor's own start is the one ([arm]). A scan that is noted nowhere (a full storage) leaves *No data* as it was.
     */
    suspend fun sensorScanned() {
        val source = SourceSpec.of(spec.first()?.person ?: Person.Yours, SourceKind.Sensor) ?: return
        val of = sourceId(source)
        val at = clock.now()
        record.update {
            when (it.startedAtEpochMs) {
                null -> it.copy(source = of, anew = true)
                else -> MonitorRecord(at.toEpochMilli(), source = of, anew = true)
            }
        }
        withTimeoutOrNull(SCAN_SHOWS_MS) {
            combine(record.data, state) { r, s -> r.startedAtEpochMs == s.monitoringStartedAt?.toEpochMilli() }.first { it }
        }
    }

    /**
     * An account's or a site's newest reading says what time it is at least ([Clock.heard]); another Sukrara's messages say it
     * themselves. (The sources that leave out what is dated after now say it before they do.)
     */
    private fun hears(batch: List<Reading>) {
        val s = state.value
        val spec = s.spec ?: return
        stamps(spec, batch + s.recent)
        val mine = spec.kind.readings(spec.person)
        clock.heard(batch.filter { it.source in mine && it.source in SourceId.Online }.map { it.t })
    }

    /**
     * Whether this phone's clock stamps what [spec] reads, the [near] readings too ([Clock.stamps]): its own sensor, an app on it,
     * MiniMed's notification beside CareLink.
     */
    private fun stamps(spec: SourceSpec?, near: List<Reading>) {
        val mine = spec?.let { it.kind.readings(it.person) }.orEmpty()
        clock.stamps(
            (mine.isNotEmpty() && mine.all(EarlierClock::stampedHere)) ||
                near.any { it.source in mine && EarlierClock.stampedHere(it.source) },
        )
    }

    /** [GlucoseState.clockBehind] is [clock]'s word: the readings are taken in all the same. */
    private var corrected = false

    /**
     * The clock state after a batch whose newest dropped reading is [dropped] and newest accepted one [accepted]: behind
     * while the newest reading heard is a dropped one; an accepted reading at least as new (the clock was set right)
     * clears it, an older one (backfill) doesn't.
     */
    private fun noteClock(
        dropped: Instant?,
        accepted: Instant?,
        now: Instant,
    ) {
        val by = clock.behind
        val was = corrected
        corrected = by != null
        mutableState.update { s ->
            val behind = s.clockBehind.takeUnless { was }
            when {
                by != null -> {
                    s.copy(clockBehind = ClockBehind(accepted ?: s.latest?.t ?: now, by, dropped = false))
                }

                was && dropped == null -> {
                    s.copy(clockBehind = null)
                }

                dropped != null && (behind == null || dropped >= behind.readingAt) -> {
                    s.copy(clockBehind = ClockBehind(dropped, Duration.between(now, dropped)))
                }

                behind != null && accepted != null && accepted >= behind.readingAt -> {
                    s.copy(clockBehind = null)
                }

                else -> {
                    s
                }
            }
        }
    }

    /**
     * [sensor] in the state, and again by itself at its end and when its readings have stopped after it (#343: a source that
     * polls, or a wearer's phone, says nothing at those moments). The source started at [startS].
     */
    private suspend fun showSensor(
        sensor: SensorState,
        latestS: Long?,
        startS: Long?,
    ) {
        // running → past its end → ended: two moments at most
        repeat(3) {
            val now = clock.now().epochSecond
            mutableState.update { it.copy(sensor = sensor.at(latestS, now, startS)) }
            val next = sensor.nextPhaseAt(latestS, now, startS) ?: return
            delay((next - now) * 1000)
        }
    }

    private fun onSourceSensor(sensor: SensorState) {
        sourceSensor.value = sensor
    }

    private suspend fun applyWindow(stored: List<Reading>) {
        // after a start with the clock behind, nothing says how old the last reading is until the source is heard
        val read = state.value.spec ?: spec.first()
        val mine = read?.let { it.kind.readings(it.person) }.orEmpty()
        stamps(read, stored)
        stored.lastOrNull { it.source in mine }?.let { clock.stored(it.t) }
        val now = clock.now()
        val from = now - WINDOW
        // a reading dated after now is never the newest: it would look fresh until its time comes
        val recent =
            stored.filter {
                !it.t.isBefore(
                    from,
                ) && (EarlierClock.stampedHere(it.source) || !it.t.isAfter(now + FUTURE_TOLERANCE))
            }
        mutableState.update { it.copy(latest = recent.lastOrNull(), recent = recent) }
    }

    /** The window's start, moved forward every [WINDOW_REFRESH] so the subscription doesn't grow for days. */
    private fun windowStarts() =
        flow {
            while (true) {
                emit(clock.now() - WINDOW - WINDOW_REFRESH)
                delay(WINDOW_REFRESH.toMillis())
            }
        }

    companion object {
        /** How long a scan waits for [state] to have it. */
        private const val SCAN_SHOWS_MS = 2_000L

        /**
         * The source runs and readings are expected: the sensor source started (a pairing connecting, Juggluco chosen),
         * a follow the other Sukrara allowed.
         */
        fun sourceStarted(s: GlucoseState): Boolean {
            val spec = s.spec ?: return false
            return if (spec.stream) s.link?.active == true else s.source !is SourceStatus.NotStarted
        }

        /** Your glucose read on this phone: its sensor needs Bluetooth. */
        private fun readsSensor(s: GlucoseState): Boolean = s.spec?.let { it.owner && it.kind.offline } == true

        /** [MonitorRecord.source]: whose glucose and where from. */
        private fun sourceId(s: SourceSpec) = "${s.person.id}:${s.kind.id}"

        /** Every reading id a source declares (contracts/sources): one of another source is dropped ([accept]). */
        private val SOURCE_READINGS = SourceKind.entries.flatMapTo(HashSet()) { it.readings }

        /** [r] isn't another source's than [spec] (an id no source declares is anyone's). */
        fun comesFrom(
            r: Reading,
            spec: SourceSpec?,
        ): Boolean = spec == null || r.source !in SOURCE_READINGS || r.source in spec.kind.readings(spec.person)

        /** The recent window every surface can draw (the graph's longest setting is 24 h). */
        val WINDOW: Duration = Duration.ofHours(24)
        private val WINDOW_REFRESH: Duration = Duration.ofHours(1)

        /** A reading stamped further ahead of the phone's clock than this is dropped. */
        val FUTURE_TOLERANCE: Duration = Duration.ofMinutes(5)
    }
}
