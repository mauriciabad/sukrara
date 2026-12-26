// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.alerts.AlertEffect
import app.mauri.sukrara.alerts.AlertEvent
import app.mauri.sukrara.alerts.AlertInput
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertReading
import app.mauri.sukrara.alerts.AlertScenarios
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.AlertSettingsCodec
import app.mauri.sukrara.alerts.Doses
import app.mauri.sukrara.alerts.Firing
import app.mauri.sukrara.alerts.Rules
import app.mauri.sukrara.alerts.ScenarioDevice
import app.mauri.sukrara.alerts.SensorWindow
import app.mauri.sukrara.alerts.Side
import kotlinx.serialization.json.JsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.ZoneOffset
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * The shared timelines over the real process (`--test`), as the windows' process drives it: its messages in, its rings and clears out,
 * a process a timeline. What a timeline needs of a phone (its lock, its watch, a swipe, an import) isn't in the interface: those are
 * left to Android's own tests.
 */
class ProcessTimelinesTest {
    @get:Rule val folder = TemporaryFolder()
    private val running = ConcurrentLinkedQueue<Child>()

    @After fun end() = running.forEach { it.kill() }

    private class Child(dir: File) {
        private val process =
            ProcessBuilder(
                File(System.getProperty("java.home"), "bin/java").path,
                "-Xmx256m",
                "-XX:TieredStopAtLevel=1",
                "-cp",
                System.getProperty("sukrara.logic"),
                "app.mauri.sukrara.desktop.MainKt",
                "--test",
            ).redirectError(ProcessBuilder.Redirect.INHERIT).start()
        private val input = process.outputStream.bufferedWriter()
        private val output = process.inputStream.bufferedReader()
        private var q = 0

        init {
            send(Start(VERSION, dir.path, "en", "UTC", JsonObject(emptyMap()), online = true))
            while (next() != Ready) Unit
        }

        private fun send(m: ToLogic) {
            input.write(Wire.encodeToString(ToLogic.serializer(), m))
            input.write("\n")
            input.flush()
        }

        private fun next(): ToWindow = messageOf(checkNotNull(output.readLine()) { "the logic ended" })

        /** Asks, hears every ring, and gives all that came before the answer. */
        fun ask(question: (Int) -> Question): List<ToWindow> {
            val asked = ++q
            send(question(asked))
            val got = mutableListOf<ToWindow>()
            while (true) {
                val m = next()
                got += m
                if (m is Ring && m.q != null) send(RangSo(m.q, m.id, Heard.SUKRARA))
                if (m is Failed && m.q == asked) error("refused: ${m.why}")
                if (m is Ok && m.q == asked) return got
            }
        }

        fun kill() {
            process.destroyForcibly().waitFor()
        }
    }

    private inner class Device(
        settings: AlertSettings,
        t0: Long,
        asks: Boolean,
        /** The rules start anew from the disk after each input. */
        private val dies: Boolean,
    ) : ScenarioDevice {
        val child = Child(folder.newFolder()).also { running += it }
        private val up = HashMap<String, Ring>()

        init {
            child.ask { Time(it, t0, t0) }
            child.ask { set(it, settings) }
            child.ask { Given(it, device = if (asks) "computer" else "phone") }
            child.ask { Given(it, source = t0) }
        }

        private fun time(
            t: Long,
            elapsed: Long,
        ) = child.ask { Time(it, t, elapsed) }

        private fun set(
            q: Int,
            s: AlertSettings,
        ) = SetSettings(q, JsonObject(mapOf("alerts" to AlertSettingsCodec.toJson(s))))

        private fun ended(slot: String?): List<AlertEffect> =
            slot?.let(up::remove)?.let { listOf(AlertEffect.Clear(AlertKind.fromWire(it.kind)!!, it.id)) }.orEmpty()

        /** [anew]: also what shows again as it was. Else a new value in an alert that is up is no news to the driver. */
        private fun effects(
            got: List<ToWindow>,
            anew: Boolean = false,
        ): List<AlertEffect> =
            got.sortedBy { it !is Did }.flatMap { m ->
                when (m) {
                    is Ring -> {
                        val same = up[m.slot]?.id == m.id
                        // one alert in another's place: the rules ended that one first, and said so
                        up[m.slot] = m
                        val r = m.reading?.let { AlertReading(it.t, it.mgdl, it.rate) }
                        val f = Firing(AlertKind.fromWire(m.kind)!!, m.id, m.n, r, m.threshold ?: 0.0, m.at, m.treated, m.escalated)
                        listOfNotNull(if (m.sound) AlertEffect.Fire(f) else AlertEffect.Show(f).takeIf { anew || !same })
                    }

                    is Clear -> {
                        ended(m.slot)
                    }

                    // the note takes its alert's place
                    is Muted -> {
                        ended(if (m.until == null) null else up.values.firstOrNull { it.side == m.side }?.slot)
                    }

                    is Did -> {
                        m.back.map { w -> AlertEffect.Back(Side.entries.first { it.wire == w }) } +
                            m.events.map { AlertEffect.Mirror(eventOf(it)) } + AlertEffect.Schedule(m.next)
                    }

                    else -> {
                        emptyList()
                    }
                }
            }

        private fun eventOf(e: GivenEvent) =
            AlertEvent(
                id = e.id,
                k = AlertKind.fromWire(e.kind)!!,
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

        override fun handle(
            input: AlertInput,
            t: Long,
            elapsed: Long,
        ): List<AlertEffect> {
            if (input is AlertInput.Slept) child.ask { Sleeps(it) }
            val did = effects(time(t, elapsed).filterNot { it is Did } + zoned() + child.ask { q -> question(q, input) })
            return if (dies) did + again().filterNot { it is AlertEffect.Show } else did
        }

        private fun question(
            q: Int,
            i: AlertInput,
        ): Question =
            when (i) {
                is AlertInput.Reading -> i.reading.let { Given(q, reading = GivenReading(it.t, it.mgdl, it.rate, it.band, it.held)) }
                is AlertInput.Treatments -> Given(q, doses = i.doses.carbs.map { GivenDose("carbs", it) } + i.doses.rapid.map { GivenDose("rapid", it) })
                is AlertInput.Sensor -> i.sensor!!.let { Given(q, sensor = GivenSensor(it.startEpoch, it.endEpoch, it.warmupEndEpoch, it.saidAt)) }
                AlertInput.Tick -> ClockChanged(q)
                is AlertInput.Source -> Given(q, source = i.startedAt)
                is AlertInput.Settings -> set(q, i.settings)
                is AlertInput.Slept -> Awake(q, online = true, slept = i.seconds)
                is AlertInput.Mute -> Mute(q, i.kind.side.wire, i.minutes)
                is AlertInput.Unmute -> Unmute(q, i.kind.side.wire)
                is AlertInput.RemindLess -> RemindLess(q, i.kind.side.wire)
                is AlertInput.RemindAsUsual -> RemindAsUsual(q, i.kind.side.wire)
                is AlertInput.MuteAll -> MuteAll(q, i.until.takeIf { it != Rules.NEVER })
                AlertInput.UnmuteAll -> UnmuteAll(q)
                else -> error("not in the interface: $i")
            }

        /** Told with the tick that follows, at its time. */
        private var zone: ZoneOffset? = null

        override fun zone(zone: ZoneOffset) {
            this.zone = zone
        }

        private fun zoned(): List<ToWindow> {
            val z = zone ?: return emptyList()
            zone = null
            return child.ask { Zone(it, if (z == ZoneOffset.UTC) "UTC" else "GMT$z") }.filterNot { it is Did }
        }

        private fun again() = effects(child.ask { Again(it) }, anew = true)

        override fun restart(
            settings: AlertSettings,
            doses: Doses,
            sensor: SensorWindow?,
            t: Long,
            elapsed: Long,
        ): List<AlertEffect> =
            effects(time(t, elapsed).filterNot { it is Did }) +
                again().map { if (it is AlertEffect.Show) AlertEffect.Fire(it.firing, silent = true) else it }
    }

    private fun run(
        all: List<AlertScenarios.Scenario>,
        dies: Boolean,
    ) = assertEquals(
        emptyMap<String, List<String>>(),
        all
            .parallelStream()
            .map { sc ->
                lateinit var device: Device
                sc.title to AlertScenarios.run(sc) { s, t -> Device(s, t, sc.asks, dies).also { device = it } }.also { device.child.kill() }
            }.toList()
            .toMap()
            .filterValues { it.isNotEmpty() },
    )

    /** What a phone has and the interface doesn't: nobody scans a sensor for a PC, and Android's own tests have the rules of it. */
    private fun ofAPhone(sc: AlertScenarios.Scenario) =
        sc.wrist || sc.sound || sc.lines.any { l -> l.events.any { e -> PHONES.any { e.startsWith(it) } } }

    @Test fun everyTimeline() {
        val all = AlertScenarios.load()
        val here = all.filterNot(::ofAPhone)
        println("TIMELINES: ${here.size} of ${all.size} over the process, ${all.size - here.size} are a phone's")
        assertTrue("only ${here.size} timelines", here.size > 200)
        run(here, dies = false)
    }

    /** Every tenth: a new start from the disk after each input. All of them run so inside Android's tests (AlertRestartEveryStepTest). */
    @Test fun endingAfterEveryInput() =
        run(AlertScenarios.load().filterNot(::ofAPhone).filter { it.file != "trend.txt" }.filterIndexed { i, _ -> i % 10 == 0 }, dies = true)

    @Test fun asleep() =
        run(AlertScenarios.dir().resolveSibling("proposals/sleep.txt").let { AlertScenarios.parse(it.name, it.readText()) }, dies = false)

    private companion object {
        val PHONES = listOf("lock", "unlock", "swipe", "ack", "import", "sensor scanned")
    }
}
