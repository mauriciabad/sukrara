// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import app.mauri.sukrara.alerts.AlertEffect
import app.mauri.sukrara.alerts.AlertEvent
import app.mauri.sukrara.alerts.AlertInput
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertMachine
import app.mauri.sukrara.alerts.AlertReading
import app.mauri.sukrara.alerts.AlertRinger
import app.mauri.sukrara.alerts.AlertRole
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.AlertSource
import app.mauri.sukrara.alerts.AlertStateCodec
import app.mauri.sukrara.alerts.Doses
import app.mauri.sukrara.alerts.Escalation
import app.mauri.sukrara.alerts.Firing
import app.mauri.sukrara.alerts.KindRule
import app.mauri.sukrara.alerts.NightProfile
import app.mauri.sukrara.alerts.NotificationActions
import app.mauri.sukrara.alerts.Persistence
import app.mauri.sukrara.alerts.QuietRule
import app.mauri.sukrara.alerts.Rules
import app.mauri.sukrara.alerts.SensorWindow
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ReadingTrend
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.TrendFrom
import app.mauri.sukrara.core.model.TrendRate
import app.mauri.sukrara.core.testing.FakeClock
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.io.Writer
import java.time.Instant
import java.time.ZoneOffset
import java.util.Random

/**
 * THROWAWAY, never lands: random timelines of a phone, written down step by step (what rang, what went, what stands, the next
 * wake-up, what is saved). The same file runs in a checkout of the rules before and in one of the rules now, with the same seeds, and
 * the two texts are compared: so it uses only what both have.
 */
class PhoneTraceTest {
    @Test fun trace() {
        val out = System.getenv("SUKRARA_TRACE")
        assumeTrue(out != null)
        File(out!!).bufferedWriter().use { w ->
            val counts = sortedMapOf<String, Int>()
            for (role in AlertRole.entries) for (seed in 0 until MACHINES) Machine(role, seed.toLong(), w, counts).run()
            for (phone in Phone.entries) for (seed in 0 until RUNTIMES) runBlocking { Runtime(phone, 1_000_000L + seed, w, counts).run() }
            println("COUNTS: $counts")
            w.write("COUNTS $counts\n")
        }
    }

    /** What happens, the same for the rules alone and the whole runtime. */
    private abstract class World(
        seed: Long,
        private val out: Writer,
        private val name: String,
        private val counts: MutableMap<String, Int>,
    ) {
        protected val r = Random(seed)
        protected val t0 = 1_760_000_040L + r.nextInt(86_400)
        protected var elapsed = 0L
        protected var offset = 0L
        protected var glucose = 60 + r.nextInt(180) + 0.0
        protected var slope = 0.0
        protected var every = if (chance(0.7)) 60L else 300L
        protected var doses = Doses()
        private var step = 0
        private val ids = mutableListOf("w0")

        protected fun now() = t0 + elapsed + offset

        protected fun chance(p: Double) = r.nextDouble() < p

        protected fun <T> pick(vararg of: T): T = of[r.nextInt(of.size)]

        protected fun count(what: String) {
            counts.merge(what, 1, Int::plus)
        }

        protected fun line(text: String) {
            count("steps")
            out.write("$name ${step++} +$elapsed ${if (offset != 0L) "clock $offset " else ""}$text\n")
        }

        protected fun rules(): Map<AlertKind, KindRule> =
            AlertSettings.DEFAULT_RULES.mapValues { (k, d) ->
                val threshold =
                    when (k) {
                        AlertKind.NO_DATA -> pick(10.0, 20.0, 20.0, 30.0)
                        AlertKind.FALLING_FAST, AlertKind.RISING_FAST -> pick(1.5, 2.0, 3.0)
                        else -> d.threshold + pick(-5.0, 0.0, 0.0, 10.0)
                    }
                KindRule(chance(0.85), threshold, pick(0, 5, 10, 15, 60), chance(0.5))
            }

        protected fun settings(): AlertSettings =
            AlertSettings(
                on = chance(0.97),
                rules = rules(),
                afterInsulin = QuietRule(chance(0.7), pick(30, 60)),
                fallingHigh = QuietRule(chance(0.7), pick(10, 20)),
                risingLow = QuietRule(chance(0.7), pick(10, 20)),
                afterCarbs = QuietRule(chance(0.7), pick(10, 15, 30)),
                actions = NotificationActions(pick(5, 15, 30), pick(5, 15, 30), pick(0, 10), pick(0, 5, 10)),
                persistence = Persistence(pick(0, 0, 5, 15), pick(0, 0, 30), pick(0, 0, 5)),
                night = NightProfile(chance(0.5), 22 * 60, 7 * 60, rules()),
                escalation = Escalation(chance(0.7), pick(5, 10), chance(0.7)),
                sensorEnded = chance(0.8),
                source = if (chance(0.5)) AlertSource.WEARER else AlertSource.OWN,
                rings =
                    pick<Set<AlertRinger>>(
                        emptySet(),
                        emptySet(),
                        setOf(AlertRinger.PUMP),
                        setOf(AlertRinger.PUMP, AlertRinger.SUKRARA),
                    ),
                highCheck = chance(0.7),
            )

        /** The next measurement: a walk through lows and highs, sometimes beyond what a sensor measures. */
        protected fun measured(): Triple<Int, Double?, Double?> {
            if (chance(0.12)) slope = pick(-3.0, -2.0, -1.0, -0.5, 0.0, 0.0, 0.5, 1.0, 2.0, 3.0)
            if (glucose < 45) slope = pick(0.5, 1.0, 2.0)
            if (glucose > 330) slope = pick(-1.0, -2.0, -3.0)
            glucose += slope * every / 60 + r.nextInt(3) - 1
            val rate = if (chance(0.1)) null else slope
            val mgdl = if (chance(0.01)) pick(39, 401) else glucose.toInt().coerceIn(39, 401)
            return Triple(mgdl, rate, rate?.takeUnless { chance(0.15) })
        }

        protected fun treated() {
            doses =
                when {
                    chance(0.1) -> Doses()
                    chance(0.6) -> doses.copy(carbs = (doses.carbs + (now() - pick(0, 0, 300, 1_800))).sorted())
                    else -> doses.copy(rapid = (doses.rapid + (now() - pick(0, 0, 300, 1_800))).sorted())
                }
            count("treatments")
        }

        protected fun wearersAlert(): AlertEvent {
            val kind = AlertKind.entries.filter { it != AlertKind.NO_DATA }.let { it[r.nextInt(it.size)] }
            val state =
                pick(AlertEvent.State.FIRE, AlertEvent.State.FIRE, AlertEvent.State.SHOW, AlertEvent.State.CLEAR, AlertEvent.State.ANSWERED)
            if (state == AlertEvent.State.FIRE) ids += "w${ids.size}"
            count("the wearer's events")
            return AlertEvent(
                id = ids[maxOf(0, ids.size - 1 - r.nextInt(2))],
                k = kind,
                state = state,
                at = now() - pick(0, 5, 60, 1_000),
                t = now() - pick(10, 60),
                sgv = glucose.toInt().coerceIn(39, 401),
                th = 70.0,
                n = r.nextInt(3),
                esc = if (chance(0.1)) 5 else null,
            )
        }

        protected fun action(): AlertInput {
            count("answers")
            val kind = AlertKind.entries[r.nextInt(AlertKind.entries.size)]
            return when (r.nextInt(8)) {
                0, 1 -> AlertInput.Mute(kind, pick(5, 30, 120))
                2 -> AlertInput.Unmute(kind)
                3 -> AlertInput.RemindLess(kind)
                4 -> AlertInput.RemindAsUsual(kind)
                5 -> AlertInput.MuteAll(if (chance(0.3)) Rules.NEVER else now() + pick(300, 3_600))
                6 -> AlertInput.UnmuteAll
                else -> AlertInput.Acknowledge(kind)
            }
        }

        /** The clock is set, by hand or by the network: back or forward; or right again. */
        protected fun setClock() {
            offset = if (offset != 0L && chance(0.6)) 0L else pick(-7_200L, -3_600L, -600L, -90L, 90L, 600L, 3_600L, 7_200L)
            count("clock changes")
        }

        protected fun wait(): Long =
            when {
                chance(0.03) -> pick(20, 40, 180, 480) * 60L
                chance(0.1) -> r.nextInt(60).toLong()
                else -> every
            }

        /** When the timer set for [at] (wall time) is due, on the clock that runs on. */
        protected fun due(at: Long?) = at?.let { it - offset - t0 }

        /** What is saved, without the names of what a phone never has. */
        protected fun saved(json: String) = json.replace(Regex(""","(asking|saidAt)":null"""), "")

        protected fun short(s: String) = "${s.length}/${Integer.toHexString(s.hashCode())}"
    }

    private class Machine(
        private val role: AlertRole,
        seed: Long,
        out: Writer,
        counts: MutableMap<String, Int>,
    ) : World(seed, out, "machine $role $seed", counts) {
        private var n = 0
        private var settings: AlertSettings = settings()
        private var sensor: SensorWindow? = null
        private var last: AlertReading? = null
        private var next: Long? = null
        private var machine: AlertMachine = make()

        private fun make(): AlertMachine = AlertMachine(role, settings, doses, { "id${++n}" }, { ZoneOffset.UTC })

        private fun did(
            what: String,
            effects: List<AlertEffect>,
        ) {
            effects.forEach { count("machine: " + (if (it is AlertEffect.Fire) "Fire, silent=${it.silent}" else it.javaClass.simpleName)) }
            next = effects.filterIsInstance<AlertEffect.Schedule>().lastOrNull()?.at
            val stands = "${machine.uiState(now())} ${machine.status(now())}"
            line("$what | $effects | ${short(stands)} | ${short(saved(AlertStateCodec.encode(machine.snapshot())))}")
        }

        private fun give(
            what: String,
            input: AlertInput,
        ) = did(what, machine.handle(input, now(), elapsed))

        private fun pass(seconds: Long) {
            val until = elapsed + seconds
            repeat(300) {
                val at = due(next) ?: return@repeat
                if (at > until) return@repeat
                elapsed = maxOf(elapsed, at)
                give("tick", AlertInput.Tick)
            }
            elapsed = until
        }

        fun run() {
            count("timelines of the rules")
            did("start", machine.start(null, null, null, now(), elapsed))
            give("source", AlertInput.Source(now()))
            repeat(STEPS) {
                pass(wait())
                val p = r.nextDouble()
                when {
                    p < 0.72 -> {
                        val (mgdl, rate, held) = measured()
                        // late, or dated ahead, now and then
                        val t = now() - (if (chance(0.03)) pick(-120, 120, 600) else 0)
                        val reading = AlertReading(t, mgdl, rate, held)
                        if (last.let { it == null || t >= it.t }) last = reading
                        give("reading $mgdl $rate $held", AlertInput.Reading(reading, delivered = !chance(0.02)))
                    }

                    p < 0.75 -> {
                        val was = last ?: return@repeat
                        count("corrections")
                        give("corrected", AlertInput.Reading(was.copy(mgdl = (was.mgdl + pick(-30, -10, 10, 30)).coerceIn(39, 401))))
                    }

                    p < 0.80 -> {
                        treated()
                        give("doses $doses", AlertInput.Treatments(doses))
                    }

                    p < 0.86 -> {
                        action().let { give("$it", it) }
                    }

                    p < 0.88 -> {
                        settings = settings()
                        give("settings", AlertInput.Settings(settings))
                    }

                    p < 0.90 -> {
                        sensor =
                            when (r.nextInt(5)) {
                                0 -> {
                                    null
                                }

                                1 -> {
                                    SensorWindow.started(now(), 14 * 1_440)
                                }

                                2 -> {
                                    SensorWindow.said(now())
                                }

                                3 -> {
                                    SensorWindow(
                                        now() - 14 * 86_400,
                                        now() + pick(0, 1_800),
                                        now() - 14 * 86_400 + 3_600,
                                        disproved = chance(0.2),
                                    )
                                }

                                else -> {
                                    SensorWindow(now() - 86_400, now() + 13 * 86_400, now() - 82_800)
                                }
                            }
                        count("sensors")
                        give("sensor ${sensor?.endEpoch}", AlertInput.Sensor(sensor))
                    }

                    p < 0.91 -> {
                        give("source", AlertInput.Source(if (chance(0.1)) null else now()))
                    }

                    p < 0.93 -> {
                        setClock()
                        give("clock", AlertInput.Tick)
                    }

                    p < 0.96 -> {
                        val e = wearersAlert()
                        give("$e", AlertInput.Remote(e))
                    }

                    else -> {
                        val state = AlertStateCodec.decode(AlertStateCodec.encode(machine.snapshot()))
                        elapsed += pick(0, 0, 5, 300, 3_600, 8 * 3_600)
                        machine = make()
                        count("restarts of the rules")
                        did("restart", machine.start(state, last, sensor, now(), elapsed))
                    }
                }
            }
        }
    }

    private enum class Phone { WEARER, FOLLOWER, ONLINE }

    /** The whole runtime of a phone over the tests' fakes, fed as the hub, the stores and the person feed it. */
    private class Runtime(
        private val phone: Phone,
        seed: Long,
        out: Writer,
        counts: MutableMap<String, Int>,
    ) : World(seed, out, "runtime $phone $seed", counts) {
        private val rig = AlertRig(FakeClock(Instant.ofEpochSecond(t0)))
        private val notes = mutableListOf<String>()
        private val json = Json { encodeDefaults = false }
        private var up: String? = null
        private val presenter =
            object : AlertPresenter by rig.presenter {
                override fun show(
                    firing: Firing,
                    settings: AlertSettings,
                    silent: Boolean,
                    who: String?,
                    relaxedMin: Int,
                    now: Long,
                ) {
                    rig.presenter.show(firing, settings, silent, who, relaxedMin, now)
                    up = firing.id
                    count(if (silent) "runtime: shown" else "runtime: rings")
                    notes += "show silent=$silent $who $relaxedMin $firing"
                }

                override fun clear(group: app.mauri.sukrara.alerts.AlertGroup) {
                    rig.presenter.clear(group)
                    count("runtime: clears")
                    notes += "clear $group"
                }

                override fun showSensorEnded(
                    who: String?,
                    sure: Boolean,
                    alarm: Boolean?,
                    silent: Boolean,
                ) {
                    rig.presenter.showSensorEnded(who, sure, alarm, silent)
                    count("runtime: Sensor ended")
                    notes += "sensor ended $who $sure $alarm $silent"
                }

                override suspend fun prove(due: List<DueRing>): List<Rang> =
                    due.map {
                        notes += "prove $it"
                        if (chance(
                                0.08,
                            )
                        ) {
                            Rang(Rang.By.NOBODY, "no").also { count("runtime: heard by nobody") }
                        } else {
                            Rang(Rang.By.SUKRARA, "rang")
                        }
                    }
            }
        private var runtime: AlertRuntime = make()
        private var started: Instant? = Instant.ofEpochSecond(t0)
        private var recent = listOf<Reading>()
        private var sensor: SensorState = SensorState.Active(null)

        private fun make(): AlertRuntime = rig.runtime(presenter = presenter, events = { notes += "tells ${AlertEvent.encode(it)}" })

        private fun state(): GlucoseState {
            val base = if (phone == Phone.FOLLOWER) rig.followerState(null) else rig.wearerState(null)
            val spec = if (phone == Phone.ONLINE) SourceSpec(Person.Theirs, SourceKind.LibreLinkUp) else base.spec
            return base.copy(spec = spec, latest = recent.lastOrNull(), recent = recent, monitoringStartedAt = started, sensor = sensor)
        }

        private fun time() {
            rig.clock.instant = Instant.ofEpochSecond(now())
            rig.elapsed = elapsed
        }

        private suspend fun did(what: String) {
            val record = json.encodeToString(AlertRecord.serializer(), rig.record.data.first())
            val stands = "${rig.presenter.slots} ${rig.published} ${runtime.up.value} ${rig.highCheck.calls.size}"
            line("$what | $notes | next ${rig.alarm.at} | ${short(stands)} | ${short(saved(record))}")
            notes.clear()
        }

        private suspend fun pass(seconds: Long) {
            val until = elapsed + seconds
            repeat(300) {
                val at = due(rig.alarm.at) ?: return@repeat
                if (at > until) return@repeat
                elapsed = maxOf(elapsed, at)
                rig.alarm.at = null
                time()
                runtime.tick()
                did("tick")
            }
            elapsed = until
            time()
        }

        @Suppress("CyclomaticComplexMethod")
        suspend fun run() {
            count("timelines of the runtime")
            time()
            rig.store.setSettings(settings())
            runtime.onState(state())
            did("start")
            repeat(RUNTIME_STEPS) {
                pass(wait())
                val p = r.nextDouble()
                when {
                    p < 0.70 -> {
                        val (mgdl, rate, held) = measured()
                        val trend = rate?.let { ReadingTrend(it, TrendRate.plainBand(it), TrendFrom.entries.first(), held) }
                        val from = if (phone == Phone.FOLLOWER) SourceId.Relay else SourceId.Libre3
                        val reading =
                            Reading(Instant.ofEpochSecond(now() - (if (chance(0.03)) pick(-120, 120) else 0)), mgdl, null, from, trend)
                        recent = (recent + reading).sortedBy { it.t }.takeLast(20)
                        runtime.onState(state())
                        did("reading $mgdl $rate $held")
                    }

                    p < 0.73 -> {
                        val was = recent.lastOrNull() ?: return@repeat
                        count("corrections")
                        recent = recent.dropLast(1) + was.copy(mgdl = (was.mgdl + pick(-30, 30)).coerceIn(39, 401))
                        runtime.onState(state())
                        did("corrected")
                    }

                    p < 0.77 -> {
                        treated()
                        rig.treatments.value = treatmentsOf(doses)
                        runtime.onDoses(doses)
                        did("doses $doses")
                    }

                    p < 0.82 -> {
                        val input = action()
                        runtime.process(input)
                        did("$input")
                    }

                    p < 0.84 -> {
                        val kind = AlertKind.entries[r.nextInt(AlertKind.entries.size)]
                        if (chance(
                                0.5,
                            )
                        ) {
                            runtime.dismissed(
                                kind.wire,
                                up,
                            )
                        } else {
                            runtime.acknowledge(kind.wire.takeIf { chance(0.6) }, swipe = chance(0.5))
                        }
                        did("seen $kind")
                    }

                    p < 0.86 -> {
                        val s = settings()
                        rig.store.setSettings(s)
                        runtime.onSettings(s)
                        did("settings")
                    }

                    p < 0.87 -> {
                        runtime.onWearerSettings(if (chance(0.2)) null else settings())
                        did("the wearer's settings")
                    }

                    p < 0.90 -> {
                        sensor =
                            when (r.nextInt(5)) {
                                0 -> SensorState.None
                                1 -> SensorState.WarmingUp(Instant.ofEpochSecond(now() + 3_600), "s${r.nextInt(3)}")
                                2 -> SensorState.PastEnd(Instant.ofEpochSecond(now() - pick(0, 600, 3_600)), "s${r.nextInt(3)}")
                                3 -> SensorState.Ended
                                else -> SensorState.Active(Instant.ofEpochSecond(now() + pick(600, 86_400)), "s${r.nextInt(3)}")
                            }
                        count("sensors")
                        runtime.onState(state())
                        did("sensor $sensor")
                    }

                    p < 0.91 -> {
                        started = if (chance(0.1)) null else Instant.ofEpochSecond(now())
                        runtime.onState(state())
                        did("source")
                    }

                    p < 0.93 -> {
                        setClock()
                        time()
                        runtime.tick()
                        did("clock")
                    }

                    p < 0.95 -> {
                        val e = wearersAlert()
                        runtime.process(AlertInput.Remote(e))
                        did("$e")
                    }

                    p < 0.96 -> {
                        rig.locked = !rig.locked
                        if (!rig.locked) runtime.unlocked()
                        did("lock ${rig.locked}")
                    }

                    else -> {
                        elapsed += pick(0, 0, 5, 300, 3_600, 8 * 3_600)
                        time()
                        runtime = make()
                        count("restarts of the runtime")
                        runtime.start()
                        did("restart")
                        runtime.onState(state())
                        did("the hub again")
                    }
                }
            }
        }
    }

    private companion object {
        const val MACHINES = 1_500
        const val STEPS = 250
        const val RUNTIMES = 300
        const val RUNTIME_STEPS = 150
    }
}
