// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.alerts.AlertEffect
import app.mauri.sukrara.alerts.AlertEvent
import app.mauri.sukrara.alerts.AlertInput
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertReading
import app.mauri.sukrara.alerts.Doses
import app.mauri.sukrara.alerts.PumpSetNow
import app.mauri.sukrara.alerts.Rules
import app.mauri.sukrara.alerts.SensorWindow
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.LinkState
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ReadingTrend
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.TrendFrom
import app.mauri.sukrara.core.model.TrendRate
import app.mauri.sukrara.core.model.WearerSource
import app.mauri.sukrara.core.model.pump.AlarmKind
import app.mauri.sukrara.core.model.pump.PumpAlarm
import app.mauri.sukrara.core.model.pump.PumpAlarmsNow
import app.mauri.sukrara.monitor.alerts.AlertEventSink
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.TimeZone

/** The test build's `--test`; the release build has none (`src/release`). */
fun stageOf(args: Array<String>): Stage? = if ("--test" in args) TestStage("disk" in args) else null

private class TestStage(private val disk: Boolean) : Stage {
    override val moment = ToldTime()

    override suspend fun open(
        logic: Logic,
        dir: File,
        send: (ToWindow) -> Unit,
    ): suspend (Question) -> Unit {
        val world = TestWorld(logic, moment, File(dir, "test-world.json").takeIf { disk }, send)
        logic.startTest()
        world.open()
        return { world.answer(it) }
    }
}

/** `--test`: the time the messages say. */
class ToldTime : Moment {
    @Volatile var t = 0L

    @Volatile var elapsed = 0L

    @Volatile var told = 0L
    override val clock =
        object : Clock {
            override fun now(): Instant = Instant.ofEpochSecond(t)

            override val zone: ZoneId get() = ZoneId.systemDefault()
        }

    override fun elapsedMs() = elapsed * 1_000

    override fun slept() = told.also { told = 0 }
}

/**
 * `--test`: the timelines of contracts/alerts/scenarios over a real process. The messages are the clock and the world, given to THE
 * alert runtime as they are; what rings goes the same way as ever. No source, no network, no loop. [file] (`--test disk`): what its
 * sources would hold stands there, so a process that was killed goes on in the timeline it was in; else null.
 */
class TestWorld(
    private val logic: Logic,
    private val time: ToldTime,
    private val file: File?,
    private val send: (ToWindow) -> Unit,
) {
    /** What the logic's other files would hold: the time, and the last that was given of each thing. */
    @Serializable
    private data class World(
        val t: Long = 0,
        val elapsed: Long = 0,
        val device: String = "computer",
        /** When its source started; null = none has: no reading is missed. */
        val began: Long? = null,
        val doses: List<GivenDose> = emptyList(),
        val reading: GivenReading? = null,
        val sensor: GivenSensor? = null,
        val end: GivenEnd? = null,
    )

    private var world = World()

    /** Where this PC is as a timeline begins. */
    private val home = TimeZone.getDefault()

    /** Between `sleeps` and `awake`: no timer runs. */
    private var asleep = false
    private val treatments = MutableStateFlow<List<Treatment>>(emptyList())
    private val events = mutableListOf<GivenEvent>()
    private var said: ToWindow? = null

    /** Before `ready`: the timeline a killed process was in goes on. */
    suspend fun open() {
        val saved = file?.takeIf { it.exists() }?.readText() ?: return
        world = Wire.decodeFromString(World.serializer(), saved)
        time.t = world.t
        time.elapsed = world.elapsed
        begin()
        alertsNow()
    }

    suspend fun answer(m: Question) {
        val refused =
            runCatching { act(m) }.getOrElse {
                System.err.println("test: ${m.javaClass.simpleName}: $it")
                "error"
            }
        send(if (refused == null) Ok(m.q) else Failed(m.q, refused))
    }

    private suspend fun act(m: Question): String? {
        val done: List<AlertEffect> =
            when (m) {
                is Time -> {
                    set(m.t, m.elapsed)
                    emptyList()
                }

                is ClockChanged -> {
                    if (asleep) emptyList() else tick()
                }

                is Zone -> {
                    TimeZone.setDefault(TimeZone.getTimeZone(m.id))
                    if (asleep) emptyList() else tick()
                }

                is Awake -> {
                    asleep = false
                    time.told = m.slept ?: 0
                    tick()
                }

                is Given -> {
                    given(m)
                }

                is Again -> {
                    begin()
                }

                is SetSettings -> {
                    logic.given.put(m.settings)
                    logic.alerts.process(AlertInput.Settings(logic.alertSettings.first()))
                }

                is Seen -> {
                    logic.seen(m.slot, m.id)
                    emptyList()
                }

                is Opened -> {
                    logic.alerts.acknowledge()
                    emptyList()
                }

                is Sleeps -> {
                    asleep = true
                    emptyList()
                }

                else -> {
                    logic.alerts.process(Answers.inputOf(m, time.t) ?: return "unknown")
                }
            }
        alertsNow()
        send(Did(done.filterIsInstance<AlertEffect.Back>().map { it.side.wire }, events.toList(), logic.loop.at))
        send(Plan(logic.alerts.noDataRingsAt()))
        events.clear()
        file?.writeText(Wire.encodeToString(World.serializer(), world))
        return null
    }

    private fun set(
        t: Long,
        elapsed: Long?,
    ) {
        val back = maxOf(0, time.t - t)
        time.elapsed = elapsed ?: (time.elapsed + maxOf(0, t - time.t))
        time.t = t
        // the clock was set back: what was read is as old as it was
        world = world.copy(t = t, elapsed = time.elapsed, reading = world.reading?.let { it.copy(t = it.t - back) })
        send(Beat(ran = t))
    }

    private suspend fun tick(): List<AlertEffect> {
        told()
        return logic.alerts.process(AlertInput.Tick)
    }

    private suspend fun given(m: Given): List<AlertEffect> {
        when {
            m.device != null -> return newTimeline(m.device)
            m.pump != null -> logic.alerts.onPumpAlarms(m.pump.run { PumpAlarmsNow(t, staleS, open.map(::alarm), pump) })
            m.pumpSet != null -> logic.alerts.onPumpSet(PumpSetNow(m.pumpSet.since))
            m.event != null -> return logic.alerts.process(AlertInput.Remote(event(m.event)))
            m.doses != null -> return doses(m.doses)
            else -> return source(m)
        }
        return emptyList()
    }

    /** What its source says: over the hub's state in a timeline that tells of the sensor's end ([told]), else the engine's input. */
    private suspend fun source(m: Given): List<AlertEffect> {
        m.reading?.let { r -> if (world.reading.let { it == null || it.t <= r.t }) world = world.copy(reading = r) }
        m.sensor?.let { world = world.copy(sensor = it) }
        val first = world.began == null
        m.source?.let { world = world.copy(began = it, reading = null) }
        m.end?.let { world = world.copy(end = it) }
        if (told()) return emptyList()
        if (m.source != null && first) {
            // the saved record knows from here on that it is monitoring, also after a restart
            logic.alerts.onState(GlucoseState.Initial.copy(spec = spec(world.device), monitoringStartedAt = Instant.ofEpochSecond(m.source)))
            return emptyList()
        }
        return logic.alerts.process(
            when {
                m.reading != null -> m.reading.run { AlertInput.Reading(AlertReading(t, mgdl, rate, held, band)) }
                m.sensor != null -> m.sensor.run { AlertInput.Sensor(SensorWindow(start, end, warmUntil, saidAt = said)) }
                m.source != null -> AlertInput.Source(m.source)
                else -> return emptyList()
            },
        )
    }

    private suspend fun doses(given: List<GivenDose>): List<AlertEffect> {
        world = world.copy(doses = given)
        treatments.value = treatmentsOf(given)
        fun of(kind: TreatmentKind) = given.filter { kindOf(it) == kind }.map { it.at }
        return logic.alerts.process(AlertInput.Treatments(Doses(carbs = of(TreatmentKind.Carbs), rapid = of(TreatmentKind.RapidInsulin))))
    }

    /** Nothing of the timeline before is up, saved or read. */
    private suspend fun newTimeline(device: String): List<AlertEffect> {
        spec(device)
        TimeZone.setDefault(home)
        logic.alerts.reset()
        asleep = false
        world = World(time.t, time.elapsed, device)
        val back = begin()
        logic.alerts.onState(GlucoseState.Initial.copy(spec = spec(device)))
        return back
    }

    /** The rules start over what is saved, as the timeline's device. */
    private suspend fun begin(): List<AlertEffect> {
        treatments.value = treatmentsOf(world.doses)
        logic.startAgain(computer = world.device != "phone", treatments, AlertEventSink { events += given(it) })
        return logic.alerts.start()
    }

    private fun spec(device: String) =
        when (device) {
            "computer" -> SourceSpec(Person.Theirs, SourceKind.LibreLinkUp)
            "mirror" -> SourceSpec(Person.Theirs, SourceKind.Sukrara)
            "phone" -> SourceSpec(Person.Yours, SourceKind.Sensor)
            else -> error("no device $device")
        }

    /** The alerts' state, when it changed. */
    private suspend fun alertsNow() {
        logic.alerts.refreshUi()
        val now = States.alertsOf(logic.alerts.up.value, logic.hub.state.value, null, logic.alertSettings.first())
        if (now != said) send(now)
        said = now
    }

    /** The hub's state now, once the timeline has told of the sensor's end: *Sensor ended* is judged by it. False = it hasn't. */
    private suspend fun told(): Boolean {
        val end = world.end ?: return false
        // it answers, and goes on doing so
        val says = end.saidAt == Rules.NEVER
        logic.alerts.onAnswered(if (says) Rules.NEVER else null)
        val now = Instant.ofEpochSecond(time.t)
        val latest = world.reading?.let(::readingOf)
        logic.alerts.onState(
            GlucoseState.Initial.copy(
                spec = spec(world.device),
                latest = latest,
                recent = listOfNotNull(latest),
                sensor = sensorOf(end, now),
                source = if (says) SourceStatus.Live(now) else SourceStatus.Connecting,
                link =
                    LinkState(null, now, active = true, source = if (says) WearerSource(SourceKind.Sensor.id, "ended", at = now) else null)
                        .takeIf { world.device == "mirror" },
                monitoringStartedAt = world.began?.let(Instant::ofEpochSecond),
            ),
        )
        return true
    }

    private fun sensorOf(
        end: GivenEnd,
        now: Instant,
    ): SensorState {
        val ends = end.end?.let(Instant::ofEpochSecond)
        val warm = world.sensor?.takeIf { it.start <= now.epochSecond && now.epochSecond < it.warmUntil }
        return when {
            warm != null -> SensorState.WarmingUp(Instant.ofEpochSecond(warm.warmUntil), end.id, from = Instant.ofEpochSecond(warm.start))
            end.endedAt != null -> SensorState.Ended
            ends != null && ends <= now -> SensorState.PastEnd(ends, end.id, end.sourceStart?.let(Instant::ofEpochSecond))
            else -> SensorState.Active(ends, end.id)
        }
    }

    private fun readingOf(r: GivenReading) =
        Reading(
            Instant.ofEpochSecond(r.t),
            r.mgdl,
            r.rate,
            if (world.device == "mirror") SourceId.Relay else SourceId.LibreLinkUp,
            trend = r.rate?.let { ReadingTrend(it, r.band ?: TrendRate.plainBand(it), TrendFrom.Readings, r.held) },
        )

    private fun alarm(a: GivenAlarm) = PumpAlarm(AlarmKind.entries.first { it.id == a.kind }, a.code, a.t, a.cleared)

    private fun event(e: GivenEvent) =
        AlertEvent(
            id = e.id,
            k = requireNotNull(AlertKind.fromWire(e.kind)),
            state = AlertEvent.State.entries.first { it.name.lowercase() == e.state },
            at = e.at,
            t = e.reading?.t,
            sgv = e.reading?.mgdl,
            r = e.reading?.rate,
            th = e.threshold,
            n = e.n,
            tr = e.treated,
            esc = e.esc,
        )

    private fun given(e: AlertEvent): GivenEvent {
        val t = e.t
        val mgdl = e.sgv
        val reading = if (t != null && mgdl != null) GivenReading(t, mgdl, e.r) else null
        return GivenEvent(e.state.name.lowercase(), e.id, e.k.wire, e.at, reading, e.th, e.n, e.tr, e.esc)
    }

    private fun kindOf(d: GivenDose) =
        when (d.kind) {
            "carbs" -> TreatmentKind.Carbs
            "rapid" -> TreatmentKind.RapidInsulin
            else -> error("no dose ${d.kind}")
        }

    private fun treatmentsOf(doses: List<GivenDose>): List<Treatment> =
        doses.mapIndexed { i, d ->
            val at = Instant.ofEpochSecond(d.at)
            Treatment("d$i", kindOf(d), 1.0, at, modifiedAt = at, origin = TreatmentOrigin.Phone)
        }
}
