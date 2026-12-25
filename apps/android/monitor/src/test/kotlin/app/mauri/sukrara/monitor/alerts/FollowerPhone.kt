// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import app.mauri.sukrara.alerts.AlertEvent
import app.mauri.sukrara.alerts.AlertGroup
import app.mauri.sukrara.alerts.AlertInput
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertReading
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.AlertSource
import app.mauri.sukrara.alerts.Firing
import app.mauri.sukrara.alerts.FollowerWitness
import app.mauri.sukrara.alerts.Headlines
import app.mauri.sukrara.alerts.NightProfile
import app.mauri.sukrara.alerts.PumpAlertKind
import app.mauri.sukrara.alerts.Rules
import app.mauri.sukrara.alerts.SensorEndNow
import app.mauri.sukrara.alerts.Side
import app.mauri.sukrara.core.model.AlertNoteType
import app.mauri.sukrara.core.model.AlertUiState
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.LinkState
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ReadingSource
import app.mauri.sukrara.core.model.ReadingTrend
import app.mauri.sukrara.core.model.SensorPhase
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SensorTiming
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TrendFrom
import app.mauri.sukrara.core.model.TrendRate
import app.mauri.sukrara.core.model.WearerSource
import app.mauri.sukrara.core.model.pump.PumpAlarm
import app.mauri.sukrara.core.model.pump.PumpAlarmsNow
import app.mauri.sukrara.core.testing.InMemoryReadingsRepository
import app.mauri.sukrara.core.testing.InMemorySettingsRepository
import app.mauri.sukrara.core.testing.InMemoryStateStore
import app.mauri.sukrara.core.testing.TestDispatchers
import app.mauri.sukrara.monitor.hub.GlucoseHubImpl
import app.mauri.sukrara.monitor.hub.MonitorRecord
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.TreeMap

/**
 * A follower's phone, wired as the app wires it (`AppGraph`, `AlertsModule.attach`): THE hub over its stores with the follow as its one
 * source, THE alert runtime that observes the hub, and one exact alarm. The world comes from a timeline ([FollowerWitness]); the
 * follower engine's part, what a wearer's phone told, is played here ([sensorNow], [link]). Its time is the scheduler's.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class FollowerPhone(
    /** *Their settings* (it mirrors the wearer's alerts), or this phone's own rules. */
    val mirror: Boolean,
    settings: AlertSettings,
    private val t0: Long,
    private val life: Life,
    /** The wearer's alert is heard before this phone's own alarm of that second, as when Android is late with it. */
    private val alarmLate: Boolean = false,
    /** [Life.PUSHES]: what comes in the way of its looks. */
    private val chaos: Chaos? = null,
) : FollowerWitness {
    enum class Life {
        /** The process never ends. */
        STAYS,

        /** It ends and starts again, service and all, after everything that happens. */
        RESTARTS,

        /** It ends after everything that happens, and until something comes only the alarm runs, in a process without the service. */
        ALARM_ONLY,

        /** An iPhone: it ends after everything that happens, each thing is a look ([AlertWakes]), and in between only the system rings. */
        LOOKS,

        /** The same, and the app never comes back after its first minute: what comes is a push, to an extension without a hub. */
        PUSHES,
        ;

        /** Only the system rings between two looks. */
        val sleeps get() = this == LOOKS || this == PUSHES
    }

    private val sleeps = life.sleeps

    private val scheduler = TestCoroutineScheduler()
    private val dispatchers = TestDispatchers(StandardTestDispatcher(scheduler))
    private val clock =
        object : Clock {
            override fun now(): Instant = Instant.ofEpochMilli((t0 + offset) * 1000 + scheduler.currentTime)

            override val zone: ZoneId = ZoneOffset.UTC
        }
    private val now get() = clock.now().epochSecond

    /** This phone's clock against the timeline's time (s), which goes by [time]. */
    var offset = 0L
        private set
    private val time get() = t0 + scheduler.currentTime / 1000

    // what outlives the process
    private val settingsRepo = InMemorySettingsRepository()
    private val store = AlertStateStore(settingsRepo, InMemoryStateStore(AlertRecord()))
    private val readings = InMemoryReadingsRepository()
    private val monitorRecord = InMemoryStateStore(MonitorRecord())
    private val spec = MutableStateFlow<SourceSpec?>(SourceSpec.TheirSukrara)
    private val treatments = MutableStateFlow<List<Treatment>>(emptyList())
    private val wearers = MutableStateFlow<AlertSettings?>(null)
    private val pump = MutableStateFlow<PumpAlarmsNow?>(null)
    private val locked = MutableStateFlow(true)
    private var sensorLife: SensorEndNow? = null
    private var newest: Long? = null
    private val shade = Shade()
    private var alarmAt: Long? = null

    /** What the phone did, as the timelines say it (without `follower `), and when (epoch s). */
    val said = mutableListOf<Pair<Long, String>>()

    /** What went wrong inside the phone (its own work never ends by it, so a test has to ask). */
    val faults = mutableListOf<String>()

    /** When a reading came (epoch s); whether the timeline starts the app again, and whether a sensor ends in it. */
    val heardAt = HashSet<Long>()
    var restarted = false
        private set
    var sensorEnds = false
        private set

    /** What stands on the screen after each thing that came (epoch s): each place with its words, and the glucose they were said with. */
    val stands = TreeMap<Long, List<String>>()
    private var came = false

    /** When an alert of the wearer's first stood here (epoch s). */
    var theirsAt: Long? = null
        private set

    /** What rang, by the second. */
    fun rings() = said.filter { (_, what) -> QUIET.none(what::startsWith) }

    var trace: MutableList<String>? = null

    /** [Life.LOOKS]: the system, and what outlives the looks. */
    val iPhone = WakePhone(t0, { scheduler.currentTime }, { chaos?.before(it) }, { delay(it) })
    private val looks = AlertWakes(iPhone, iPhone)

    /** With [chaos]: the looks as they were claimed, and the processes they run in, which nothing here ends. */
    val wakes = WakeLooks(iPhone) { scheduler.currentTime / 1000 }
    private val alone = CoroutineScope(SupervisorJob() + dispatchers.dispatcher + CoroutineExceptionHandler { _, e -> faults += "$e" })

    /** [hears]: nobody hears this phone ring, and nothing runs, its alarm neither. */
    private var off = false

    private suspend fun look(e: WakeEvent) {
        if (chaos != null) return wakes.look(listOf(e))
        val alert = ((e as? WakeEvent.Given)?.input as? AlertInput.Remote)?.event
        val hush =
            alert?.let {
                iPhone.files
                    .lastEntry()
                    ?.value
                    ?.let(AlertWakes::decode)
                    ?.hush
            }
        val rang = looks.look(listOf(e)).rings
        // who rings first without the rules must say the same as they
        if (alert != null && hush != null && hush.rings(alert, now) != rang.any { it.id == Ring.of(alert) }) {
            faults += "the table says ${hush.rings(alert, now)} for ${alert.k.wire}, the rules the other: $hush"
        }
    }

    /** `follower asleep`: its alarm waits until it is awake. An iPhone's system rings the plan all the same. */
    private var asleep = false

    /** Whether it was in this timeline. */
    var slept = false
        private set

    /** The follower engine, as the hub has it. */
    private inner class Follow : ReadingSource {
        override val readings = MutableSharedFlow<List<Reading>>(extraBufferCapacity = 64)
        override val sensor = MutableStateFlow(sensorNow())
        override val status = MutableStateFlow<SourceStatus>(SourceStatus.Connecting)

        override fun onBluetoothOn() = Unit

        override fun onBluetoothOff() = Unit
    }

    private inner class Process {
        val scope = CoroutineScope(SupervisorJob() + dispatchers.dispatcher + CoroutineExceptionHandler { _, e -> faults += "$e" })
        val remote = Channel<AlertEvent>(Channel.UNLIMITED)
        val hub = GlucoseHubImpl(scope, dispatchers, clock, readings, monitorRecord, spec)
        val runtime =
            AlertRuntime(
                store,
                treatments,
                shade,
                {
                    alarmAt = it
                    trace?.add("${now - t0} alarm ${it?.minus(t0)}")
                },
                { error("a follower never publishes") },
                {
                    hub.setAlerts(it)
                    told(it)
                },
                clock,
                // while nobody is to hear it ring, it says that nobody did
                log = { if (!off || it != "prove failed: NotHeard") faults += it },
                elapsed = { scheduler.currentTime / 1000 },
                zone = { ZoneOffset.UTC },
                locked = { locked.value },
            )
        val follow = Follow()

        /** The monitoring service: the hub, the alerts, then the source. */
        fun serve() {
            hub.start()
            hub.setLink(link())
            hub.expectReadings(SourceSpec.TheirSukrara)
            scheduler.runCurrent()
            if (sleeps) return listen()
            runtime.observe(scope, hub.state, wearers, remote.receiveAsFlow(), locked, pump)
            scheduler.runCurrent()
            scope.launch { hub.attach(follow) }
            scheduler.runCurrent()
        }

        /** What `AlertRuntime.observe` hears, each a look of its own, one after the other. */
        private fun listen() {
            val turn = Mutex()

            fun <T> Flow<T>.each(event: (T) -> WakeEvent) {
                scope.launch { distinctUntilChanged().collect { turn.withLock { look(event(it)) } } }
            }
            store.settings.each { WakeEvent.Own(it) }
            wearers.each { WakeEvent.Wearers(it) }
            treatments.each { WakeEvent.Log(AlertRuntime.dosesOf(it)) }
            hub.state.map(AlertFeed::of).each { WakeEvent.Hub(it) }
            remote.receiveAsFlow().each { WakeEvent.Given(AlertInput.Remote(it)) }
            pump.each { WakeEvent.Pump(it) }
            scheduler.runCurrent()
            scope.launch { hub.attach(follow) }
            scheduler.runCurrent()
        }

        fun does(block: suspend () -> Unit) {
            scope.launch { block() }
            scheduler.runCurrent()
        }
    }

    private var process: Process

    init {
        put(settings)
        process = Process().also { it.serve() }
        chaos?.began = true
    }

    /** [s], the rules a timeline runs with: what is mirrored comes from the wearer, the rest is this phone's own ([AlertMirror]). */
    private fun put(s: AlertSettings) {
        val noData = AlertKind.NO_DATA
        val own =
            if (mirror) {
                AlertSettings(source = AlertSource.WEARER)
                    .copy(
                        on = s.on,
                        sounds = s.sounds,
                        actions = s.actions,
                        escalation = s.escalation,
                        pump = s.pump,
                        sensorEnded = s.sensorEnded,
                        // its page can't change whether there is a night, nor its hours: they stay as they were made
                        night = NightProfile().withRule(noData, s.night.rule(noData)),
                    ).withRule(noData, s.rule(noData))
            } else {
                s.copy(source = AlertSource.OWN)
            }
        val scope = CoroutineScope(dispatchers.dispatcher)
        scope.launch { store.setSettings(own) }
        wearers.value = s.takeIf { mirror }
        scheduler.runCurrent()
    }

    // region what the follower engine makes of the wearer's events

    /** `FollowerEngine.sensorState`: by the wearer's dates, and their phone's *ended* once the end is over. */
    private fun sensorNow(): SensorState {
        val life = sensorLife ?: return SensorState.None
        // one that fails early sends its new end
        val s = life.copy(end = minOf(life.end, life.endedAt ?: life.end))
        if (now < s.start + WARMUP_S) return SensorState.WarmingUp(Instant.ofEpochSecond(s.start + WARMUP_S))
        val endedAt = s.endedAt?.takeIf { now >= s.end }
        val end = Instant.ofEpochSecond(s.end)
        return when (SensorTiming.phase(s.start, s.start, s.end, newest, now, endedAt)) {
            SensorPhase.WARMING, SensorPhase.ACTIVE -> SensorState.Active(end)
            SensorPhase.PAST_END -> SensorState.PastEnd(end)
            SensorPhase.ENDED -> if (endedAt != null) SensorState.Ended else SensorState.PastEnd(end)
        }
    }

    private fun link(): LinkState {
        val ended = sensorLife?.endedAt
        val st = if (ended != null) "ended" else "live"
        val status = WearerSource(SourceKind.Sensor.id, st, every = 60, at = Instant.ofEpochSecond(ended ?: now))
        return LinkState("Nuri", newest?.let(Instant::ofEpochSecond), active = true, source = status)
    }

    private fun heard() {
        process.follow.sensor.value = sensorNow()
        process.hub.setLink(link())
        scheduler.runCurrent()
    }

    // endregion

    /** The time goes on until [t]: the alarm rings on its time, and what the hub looks at by itself runs. [at]: also what is due at [t]. */
    fun until(t: Long, at: Boolean = false) {
        hearAlerts()
        var again = 0
        while (true) {
            val due = alarmAt?.minus(offset)?.takeIf { !asleep && if (at) it <= t else it < t }
            val next = maxOf(time, due ?: t)
            if (next > time) {
                // its second is over, with all that was due in it
                if (came) stands[time] = (if (sleeps) iPhone.standing.map(::words) else shade.stands()).sorted()
                came = false
                again = 0
                scheduler.advanceTimeBy((next - t0) * 1000 - scheduler.currentTime)
                scheduler.runCurrent()
            }
            val rings = alarmAt?.minus(offset)?.takeIf { !asleep && it <= time && (at || it < t) }
            if (rings == null) {
                if (due == null) return
                continue
            }
            check(again++ < 5) { "the alarm asks for a time that is over, again and again" }
            alarmAt = null
            trace?.add("${now - t0} tick")
            if (life == Life.ALARM_ONLY) again()
            process.does { process.runtime.tick() }
            die()
        }
    }

    /** A new process, the last one gone for good. */
    private fun again(): Process {
        process.scope.cancel()
        scheduler.runCurrent()
        return Process().also { process = it }
    }

    /** The process's end after what just happened. */
    private fun die() {
        if (life == Life.STAYS) return
        process.scope.cancel()
        scheduler.runCurrent()
        if (life == Life.ALARM_ONLY || sleeps) return
        process = Process().also { it.serve() }
    }

    private fun input(t: Long, block: () -> Unit) {
        looksForNothing(t)
        until(t)
        if (life == Life.ALARM_ONLY || life == Life.LOOKS) again().serve()
        if (life == Life.PUSHES) again()
        block()
        scheduler.runCurrent()
        // a look for nothing in the middle of the other, and a second can have more than one thing in it
        if (chaos?.two == true) {
            launch { delay(chaos.random.nextLong(18, 50)).also { wakes.look(emptyList()) } }
            scheduler.advanceTimeBy(300)
        }
        die()
        came = true
    }

    private fun launch(look: suspend () -> Unit) {
        (if (chaos == null) process.scope else alone).launch { look() }
        scheduler.runCurrent()
    }

    /** [Chaos.moments]: at any moment before [t]. */
    private fun looksForNothing(t: Long) {
        while (chaos?.moments == true && chaos.random.nextInt(3) == 0 && time + 1 < t - 1) {
            until(chaos.random.nextLong(time + 1, t - 1))
            launch { wakes.look(emptyList()) }
        }
    }

    /**
     * What the [look] of an iPhone took, at that moment. Where that one ended half way, nobody hears this one ring, and it is off until
     * the next.
     */
    fun hears(look: Looked) {
        val t = t0 + look.moment.elapsed
        if (off) alarmAt = null
        until(t)
        off = !look.done
        for (e in look.events) {
            when (e) {
                is WakeEvent.Push -> reads(e.readings)

                is WakeEvent.Log -> treatments.value = treatmentsOf(e.doses)

                is WakeEvent.Own -> process.does { store.setSettings(e.settings) }

                is WakeEvent.Wearers -> wearers.value = e.settings

                // until when, not for how long
                is WakeEvent.Given if e.input is AlertInput.MuteAll -> process.does { process.runtime.process(e.input) }

                is WakeEvent.Given -> applies(e.input)

                // how it began, which this one hears from its own hub
                else -> Unit
            }
            scheduler.runCurrent()
        }
        // a look looks at its rules whatever came: also for a reading that this one's hub keeps from them, impossible or an older one
        val last = look.events.lastOrNull()
        if (last !is WakeEvent.Given && last !is WakeEvent.Log) process.does { process.runtime.tick() }
    }

    private fun reads(new: List<Reading>) {
        newest = maxOf(newest ?: 0, new.maxOf { it.t.epochSecond })
        process.follow.status.value = SourceStatus.Live(Instant.ofEpochSecond(newest!!))
        process.follow.readings.tryEmit(new)
        scheduler.runCurrent()
        heard()
    }

    private fun words(s: Standing) =
        s.mutedUntil?.let { muted(s.slot, it) }
            ?: s.firing?.let(::words)
            ?: PumpAlertKind.fromWire(s.slot)?.let(Headlines::pump)
            ?: endedWords(s.sure)

    private fun words(f: Firing) = "${Headlines.english(f.kind, f.treated, f.escalated)} at ${f.reading?.mgdl}"

    private fun muted(slot: String, until: Long) = "$slot muted until ${until - t0}"

    private fun endedWords(sure: Boolean) = if (sure) ENDED.first() else ENDED.last()

    /** The wearer's alerts of a second, which come after its reading: the driver gives them before it. */
    private val alerts = mutableListOf<Pair<Long, AlertInput.Remote>>()

    private fun hearAlerts() {
        val now = alerts.toList()
        alerts.clear()
        for ((t, alert) in now) {
            if (!alarmLate) until(t, at = true)
            takes(alert, t)
        }
    }

    override fun gets(input: AlertInput, t: Long) {
        if (input is AlertInput.Tick || input is AlertInput.Sensor || input is AlertInput.Source) return
        if (input is AlertInput.Remote) {
            alerts += t to input
            return
        }
        // a reading and the alert it set off are one moment, in this order
        if (input is AlertInput.Reading) heardAt += t
        val heard = if (input is AlertInput.Reading) alerts.filter { it.first == t } else emptyList()
        alerts -= heard.toSet()
        takes(input, t)
        alerts += heard
    }

    private fun takes(input: AlertInput, t: Long) {
        input(t) {
            if (life == Life.PUSHES) return@input launch { push(input) }
            if (life == Life.LOOKS && input.isTheirs()) return@input process.does { look(WakeEvent.Given(input)) }
            applies(input)
        }
    }

    private fun applies(input: AlertInput) {
        val alerts = process.runtime
        when (input) {
            is AlertInput.Reading -> {
                reads(listOf(readingOf(input.reading)))
            }

            is AlertInput.Remote -> {
                process.remote.trySend(checkNotNull(AlertEvent.decode(AlertEvent.encode(input.event))))
            }

            is AlertInput.Treatments -> {
                treatments.value = treatmentsOf(input.doses)
            }

            is AlertInput.Settings -> {
                put(input.settings)
            }

            is AlertInput.Mute -> {
                process.does { alerts.mute(input.kind.wire, input.minutes) }
            }

            is AlertInput.RemindLess -> {
                process.does { alerts.remindLess(input.kind.wire) }
            }

            is AlertInput.RemindAsUsual -> {
                process.does { alerts.remindAsUsual(input.kind.wire) }
            }

            is AlertInput.Unmute -> {
                process.does { alerts.unmute(input.kind.wire) }
            }

            is AlertInput.MuteAll -> {
                process.does {
                    val minutes = ((input.until - now) / 60).toInt()
                    alerts.muteAll(minutes.takeIf { input.until != Rules.NEVER })
                }
            }

            AlertInput.UnmuteAll -> {
                process.does { alerts.unmuteAll() }
            }

            else -> {
                error("no input of a follower: $input")
            }
        }
    }

    /** Without a hub: each input as the extension gets it, and what the person does. */
    private suspend fun push(input: AlertInput) =
        when (input) {
            is AlertInput.Reading -> {
                newest = maxOf(newest ?: 0, input.reading.t)
                look(WakeEvent.Push(listOf(readingOf(input.reading)), sensorNow(), link().source))
            }

            is AlertInput.Remote -> {
                look(WakeEvent.Given(AlertInput.Remote(checkNotNull(AlertEvent.decode(AlertEvent.encode(input.event))))))
            }

            is AlertInput.Treatments -> {
                look(WakeEvent.Log(input.doses))
            }

            is AlertInput.Settings -> {
                put(input.settings)
                look(WakeEvent.Own(store.settings.first()))
                look(WakeEvent.Wearers(wearers.value))
            }

            else -> {
                look(WakeEvent.Given(input))
            }
        }

    /** What the person does on this phone. */
    private fun AlertInput.isTheirs() =
        this is AlertInput.Mute || this is AlertInput.RemindLess || this is AlertInput.RemindAsUsual || this is AlertInput.Unmute ||
            this is AlertInput.MuteAll || this is AlertInput.UnmuteAll

    private fun readingOf(r: AlertReading) =
        Reading(
            Instant.ofEpochSecond(r.t),
            r.mgdl,
            r.rate,
            SourceId.Relay,
            r.rate?.let { ReadingTrend(it, TrendRate.plainBand(it), TrendFrom.entries.first(), r.held) },
        )

    override fun pump(feed: PumpAlarmsNow, t: Long) =
        input(t) {
            pump.value = feed
            if (life == Life.PUSHES) process.does { look(WakeEvent.Pump(feed)) }
        }

    override fun sensor(end: SensorEndNow?, t: Long) =
        input(t) {
            sensorLife = end
            sensorEnds = true
            if (life == Life.PUSHES) process.does { look(WakeEvent.Push(emptyList(), sensorNow(), link().source)) } else heard()
        }

    override fun restarts(t: Long) {
        restarted = true
        until(t)
        process.scope.cancel()
        scheduler.runCurrent()
        // nothing of the extension's outlives a push anyway
        process = Process().also { if (life != Life.PUSHES) it.serve() }
    }

    /** Somebody opens the app, or a push says nothing new: an app that never ends notices nothing. */
    fun looks(t: Long) = input(t) { if (sleeps) process.does { looks.look(emptyList()) } }

    /** The phone itself starts again. */
    fun startsAgain(t: Long) {
        until(t)
        if (sleeps) iPhone.restarts()
        restarts(t)
        looks(t)
    }

    override fun swipes(what: String, t: Long) =
        input(t) {
            val alerts = process.runtime
            val pumps = PumpAlertKind.fromWire(what)
            val kind = AlertKind.fromWire(what)
            process.does {
                when {
                    sleeps -> {
                        val slot = kind?.group?.wire ?: what
                        look(
                            WakeEvent.Seen(
                                slot,
                                iPhone.standing
                                    .firstOrNull { it.slot == slot }
                                    ?.firing
                                    ?.id,
                            ),
                        )
                    }

                    what == DueRing.SENSOR_ENDED -> {
                        shade.endedGone()
                        alerts.sensorEndedSeen()
                    }

                    pumps != null -> {
                        shade.pumpGone(pumps)
                        alerts.pumpSeen(what)
                    }

                    else -> {
                        val id = shade.up.getValue(kind!!.group).id
                        shade.gone += kind.group
                        alerts.swiped(what, id)
                        alerts.acknowledge(what, swipe = true)
                        alerts.dismissed(what, id)
                    }
                }
            }
        }

    override fun lock(locked: Boolean, t: Long) = input(t) { this.locked.value = locked }

    override fun asleep(on: Boolean, t: Long) {
        until(t)
        asleep = on
        slept = true
    }

    override fun clock(offset: Long, t: Long) {
        until(t)
        this.offset = offset
        iPhone.offset = offset
        // the system's notice; an app that sleeps doesn't hear it
        if (!sleeps) input(t) { process.does { process.runtime.tick() } }
    }

    override fun says(what: String, t: Long) = Unit

    /** The timeline's last second (epoch s). */
    var over = 0L
        private set

    override fun ends(t: Long) {
        over = t
        if (off) alarmAt = null
        until(t, at = true)
        if (!sleeps) return
        iPhone.settle()
        said += iPhone.heard.map { t0 + it.s to it.what }
    }

    private fun note(what: String) {
        trace?.add("${now - t0} $what")
        said += time to what
    }

    private val backs = HashSet<Pair<Instant, String?>>()

    /** *Back by the margin* shows no notification: its line under *Lately* is all that a person sees of it. */
    private fun told(ui: AlertUiState) =
        ui.lately
            .filter { it.type == AlertNoteType.Back && backs.add(it.at to it.kind) }
            .forEach { note("back ${AlertKind.fromWire(it.kind!!)!!.side.wire}") }

    /** The notifications, which outlive the process, told in the timelines' words: a new value in one that is up is no news. */
    private inner class Shade : AlertPresenter {
        val up = HashMap<AlertGroup, Firing>()
        val gone = HashSet<AlertGroup>()
        private val pumps = HashMap<PumpAlertKind, PumpAlarm>()
        private var ended: Boolean? = null
        private val cards = HashMap<AlertGroup, String>()
        private val seen = HashSet<PumpAlertKind>()
        private var endedSeen = false

        fun stands(): List<String> =
            cards.filterKeys { it !in gone }.values + (pumps.keys - seen).map(Headlines::pump) +
                listOfNotNull(ended?.takeIf { !endedSeen }?.let(::endedWords))

        override fun show(firing: Firing, settings: AlertSettings, silent: Boolean, who: String?, relaxedMin: Int, now: Long) {
            val group = firing.kind.group
            val was = up.put(group, firing)
            cards[group] = words(firing)
            if (group != AlertGroup.NO_DATA && theirsAt == null) theirsAt = time
            val headline = Headlines.english(firing.kind, firing.treated, firing.escalated)
            when {
                !silent -> if (!off) note(headline)
                was?.id != firing.id -> note("show $headline")
                was.escalated && !firing.escalated -> note("answered ${firing.kind.wire}")
            }
            gone -= group
        }

        override suspend fun prove(due: List<DueRing>): List<Rang> =
            if (off) due.map { Rang(Rang.By.NOBODY, "") } else super<AlertPresenter>.prove(due)

        override fun isShowing(group: AlertGroup) = group in up && group !in gone

        override fun showPlain(firing: Firing, settings: AlertSettings, silent: Boolean, who: String?) = error("never plain")

        override fun showProblem(group: AlertGroup, kind: AlertKind, silent: Boolean) = error("never a problem")

        override fun showMuted(group: AlertGroup, side: Side, kind: AlertKind, until: Long, settings: AlertSettings, now: Long) {
            cards[group] = muted(group.wire, until)
        }

        override fun clear(group: AlertGroup) {
            gone -= group
            cards -= group
            up.remove(group)?.let { note("clear ${it.kind.wire}") }
        }

        override fun showPump(kind: PumpAlertKind, cause: PumpAlarm, who: String?, silent: Boolean) {
            val was = pumps.put(kind, cause)
            seen -= kind
            if (!silent) {
                note(Headlines.pump(kind))
            } else if (was?.kind != cause.kind) {
                note("show ${Headlines.pump(kind)}")
            }
        }

        override fun clearPump(kind: PumpAlertKind) {
            if (pumps.remove(kind) != null) note("clear ${kind.wire}")
        }

        override fun showSensorEnded(who: String?, sure: Boolean, alarm: Boolean?, silent: Boolean) {
            if (!silent) {
                note("Sensor ended")
            } else if (ended != sure) {
                note("resume sensor_ended")
            }
            ended = sure
            endedSeen = false
        }

        /** The person swiped it away, which Android does by itself. */
        fun pumpGone(kind: PumpAlertKind) {
            seen += kind
        }

        fun endedGone() {
            endedSeen = true
        }

        override fun clearSensorEnded() {
            if (ended != null) note("clear sensor_ended")
            ended = null
        }
    }

    internal companion object {
        const val WARMUP_S = 3600L

        /** *Sensor ended* as it stands: sure of it, or not. */
        val ENDED = listOf("Sensor ended", "No readings")

        /** What is no ring. */
        val QUIET = listOf("clear ", "show ", "resume ", "answered ", "back ", "wrist ")
    }
}
