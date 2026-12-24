// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import app.mauri.sukrara.alerts.AlertEffect
import app.mauri.sukrara.alerts.AlertGroup
import app.mauri.sukrara.alerts.AlertInput
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertReading
import app.mauri.sukrara.alerts.AlertScenarios
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.Doses
import app.mauri.sukrara.alerts.Firing
import app.mauri.sukrara.alerts.MachineDevice
import app.mauri.sukrara.alerts.ScenarioDevice
import app.mauri.sukrara.alerts.SensorWindow
import app.mauri.sukrara.alerts.Side
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ReadingTrend
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.TrendFrom
import app.mauri.sukrara.core.model.TrendRate
import app.mauri.sukrara.core.testing.FakeClock
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.time.Instant

/**
 * PROBE, never lands: every shared timeline through Android's real [AlertRuntime] twice, once as it is and once with the process
 * dying after every single input (a new runtime over the saved state). Compared after each input: what rang, and what stands on
 * the phone (each notification's kind, value, reading and age, its button's interval, the muted cards), the wake-up and the state
 * the card and the watches read. It fails nothing: it prints every difference (`DIFF`).
 */
class AlertRestartEveryStepTest {
    /** The shade: what [FakePresenter] keeps, with all of what each notification says. */
    private class Shade(private val base: FakePresenter, private val now: () -> Long) : AlertPresenter by base {
        val says = mutableMapOf<AlertGroup, String>()
        val header = mutableMapOf<AlertGroup, String>()
        val rings = mutableListOf<String>()

        override fun show(firing: Firing, settings: AlertSettings, silent: Boolean, who: String?, relaxedMin: Int, now: Long) {
            base.show(firing, settings, silent, who, relaxedMin, now)
            val r = firing.reading
            val look = r?.let { AlertLiveValue.look(it, now) }
            says[firing.kind.group] =
                "${firing.kind.wire} value=${r?.mgdl} arrow=${look?.arrow} late=${look?.late} old=${look?.struck} " +
                "treated=${firing.treated} escalated=${firing.escalated} remind=$relaxedMin threshold=${firing.threshold}"
            header[firing.kind.group] = r?.t.toString()
            if (!silent) rings += "${now()} ${firing.kind.wire} value=${r?.mgdl} treated=${firing.treated}"
        }

        override fun showMuted(group: AlertGroup, side: Side, kind: AlertKind, until: Long, settings: AlertSettings, now: Long) {
            base.showMuted(group, side, kind, until, settings, now)
            says[group] = "muted ${side.wire} until=$until"
        }

        override fun clear(group: AlertGroup) {
            base.clear(group)
            says.remove(group)
        }

        fun up(group: AlertGroup) = if (base.isShowing(group)) says[group] ?: "?" else "-"
    }

    private class Device(settings: AlertSettings, t0: Long, private val dies: Boolean, private val feeds: Boolean) : ScenarioDevice {
        private val clock = FakeClock(Instant.ofEpochSecond(t0))
        private val rig = AlertRig(clock)
        val shade = Shade(rig.presenter) { rig.elapsed ?: t0 }
        private var runtime = rig.runtime(presenter = shade)
        private var started = clock.now()
        private var newest: Reading? = null

        /** The scenario's time -> what stands then. */
        val seen = java.util.TreeMap<Long, Map<String, String>>()

        init {
            runBlocking {
                rig.store.setSettings(settings)
                runtime.onState(rig.wearerState(latest = null))
            }
        }

        private fun at(t: Long, elapsed: Long) {
            clock.instant = Instant.ofEpochSecond(t)
            rig.elapsed = elapsed
        }

        private suspend fun feed() {
            if (!feeds) return
            runtime.onState(rig.wearerState(latest = null).copy(latest = newest, recent = listOfNotNull(newest), monitoringStartedAt = started))
        }

        /** The process dies and starts again over what it saved; gives what the driver must know of it: never its silent shows. */
        private suspend fun dieAndStart(): List<AlertEffect> {
            if (!dies) return emptyList()
            runtime = rig.runtime(presenter = shade)
            val back = runtime.start().filterNot { it is AlertEffect.Fire && it.silent || it is AlertEffect.Show }
            feed()
            return back
        }

        private fun look() {
            val p = rig.published
            seen[rig.elapsed!!] =
                AlertGroup.entries.associate { "shade ${it.wire}" to shade.up(it) } +
                AlertGroup.entries.associate { "header ${it.wire}" to if (shade.up(it) == "-") "-" else shade.header[it].orEmpty() } +
                mapOf(
                    "alarm" to rig.alarm.at.toString(),
                    "firing" to p.firingKinds.sorted().toString(),
                    "wrist" to p.wristKinds.sorted().toString(),
                    "status" to p.status.toString(),
                    "quiet" to p.quiet.toString(),
                    "treatmentQuiet" to p.treatmentQuiet.toString(),
                    "mutedUntil" to p.mutedUntil.toString(),
                    "nightUntil" to p.nightUntil.toString(),
                    "failed" to p.failedSteps.toString(),
                    "lately" to p.lately.toString(),
                )
        }

        override fun handle(input: AlertInput, t: Long, elapsed: Long): List<AlertEffect> =
            runBlocking {
                at(t, elapsed)
                when (input) {
                    is AlertInput.Settings -> rig.store.setSettings(input.settings)
                    is AlertInput.Treatments -> rig.treatments.value = treatmentsOf(input.doses)
                    is AlertInput.Source -> started = Instant.ofEpochSecond(input.startedAt ?: t)
                    is AlertInput.Reading -> newest = readingOf(input.reading)
                    else -> Unit
                }
                val did = runtime.process(input)
                feed()
                (did + dieAndStart()).also { look() }
            }

        private fun readingOf(r: AlertReading) =
            Reading(Instant.ofEpochSecond(r.t), r.mgdl, null, SourceId.Libre3, r.rate?.let { ReadingTrend(it, TrendRate.plainBand(it), TrendFrom.entries.first(), r.held) })

        override fun restart(settings: AlertSettings, doses: Doses, sensor: SensorWindow?, t: Long, elapsed: Long): List<AlertEffect> =
            runBlocking {
                at(t, elapsed)
                runtime = rig.runtime(presenter = shade)
                val back = runtime.start()
                feed()
                (back + dieAndStart()).also { look() }
            }

        override fun imported(mgdl: Int, at: Long, t: Long, elapsed: Long) =
            runBlocking {
                at(t, elapsed)
                val r = rig.reading(mgdl, Instant.ofEpochSecond(at)).copy(source = SourceId("import-file"))
                runtime.onState(rig.wearerState(latest = null).copy(latest = r, recent = listOf(r), monitoringStartedAt = started))
                dieAndStart()
                look()
            }

        override fun wrist(): Set<String> = rig.published.wristKinds

        override fun lock(locked: Boolean) =
            runBlocking {
                rig.locked = locked
                if (!locked) runtime.unlocked()
                dieAndStart()
                Unit
            }

        override fun swiped(kind: AlertKind) =
            runBlocking {
                val id =
                    rig.presenter.posts
                        .last { it.kind.group == kind.group }
                        .id
                rig.presenter.gone += kind.group
                runtime.dismissed(kind.wire, id)
                dieAndStart()
                Unit
            }
    }

    private fun compare(feeds: Boolean) {
        val name = if (feeds) "start+hub" else "start"
        var ran = 0
        var differ = 0
        var against = 0
        var idle = 0
        var rang = 0
        var stands = 0
        for (sc in AlertScenarios.load()) {
            // the hub's state would need the scenario's sensor, imports and clock: those run without it only
            if (feeds && sc.lines.any { l -> l.events.any { it.startsWith("sensor") || it.startsWith("import") || it.startsWith("clock") } }) continue
            ran++
            lateinit var whole: Device
            lateinit var dying: Device
            val wholeErrors = AlertScenarios.run(sc) { s, t -> Device(s, t, dies = false, feeds).also { whole = it } }
            val errors = AlertScenarios.run(sc) { s, t -> Device(s, t, dies = true, feeds).also { dying = it } }
            if (wholeErrors.isNotEmpty()) println("BASE $name ${sc.file}: ${sc.title}: $wholeErrors")
            if (errors.isNotEmpty()) {
                against++
                errors.forEach { println("CONTRACT $name ${sc.file}: ${sc.title}: $it") }
            }
            // only a follower's pump or sensor in it: the wearer's phone, which this is about, heard nothing
            if (whole.seen.isEmpty()) {
                idle++
                continue
            }
            val t0 = whole.seen.firstKey()
            val out = mutableListOf<String>()

            fun clock(t: Long) = "%d:%02d".format((t - t0) / 60, (t - t0) % 60)
            val a = whole.shade.rings
            val b = dying.shade.rings
            if (a != b) out += "rings | only whole ${a - b.toSet()} | only dying ${b - a.toSet()} | ${a.size}/${b.size}"
            val open = mutableMapOf<String, Triple<Long, String, String>>()
            val times = (whole.seen.keys + dying.seen.keys).sorted()
            for (t in times) {
                val x = whole.seen.floorEntry(t)?.value ?: continue
                val y = dying.seen.floorEntry(t)?.value ?: continue
                for (k in x.keys) {
                    val was = open[k]
                    if (x[k] == y[k]) {
                        open.remove(k)?.let { (from, p, q) -> out += "$k | ${clock(from)}-${clock(t)} | $p | $q" }
                    } else if (was == null) {
                        open[k] = Triple(t, x.getValue(k), y.getValue(k))
                    }
                }
            }
            open.forEach { (k, v) -> out += "$k | ${clock(v.first)}-end | ${v.second} | ${v.third}" }
            if (out.isNotEmpty()) differ++
            if (out.any { it.startsWith("rings") }) rang++
            if (out.any { it.startsWith("shade") }) stands++
            out.forEach { println("DIFF $name ${sc.file}: ${sc.title} | $it") }
        }
        println("SUMMARY $name: $ran timelines ($idle without an input here), $differ differ in anything, $rang in what rang, $stands in what stands, $against against the contract's own expectations")
    }

    /** The rules alone, without Android's runtime around them: the same restart after every input. */
    private class DyingMachine(settings: AlertSettings, t0: Long) : ScenarioDevice {
        private val machine = MachineDevice(settings, t0)
        private var settings = settings
        private var doses = Doses()
        private var sensor: SensorWindow? = null

        override fun handle(input: AlertInput, t: Long, elapsed: Long): List<AlertEffect> {
            when (input) {
                is AlertInput.Settings -> settings = input.settings
                is AlertInput.Treatments -> doses = input.doses
                is AlertInput.Sensor -> sensor = input.sensor
                else -> Unit
            }
            val did = machine.handle(input, t, elapsed)
            return did + machine.restart(settings, doses, sensor, t, elapsed).filterNot { it is AlertEffect.Fire && it.silent || it is AlertEffect.Show }
        }

        override fun restart(settings: AlertSettings, doses: Doses, sensor: SensorWindow?, t: Long, elapsed: Long) =
            machine.restart(settings, doses, sensor, t, elapsed)
    }

    @Test fun theRulesAlone() {
        val wrong = AlertScenarios.load().associateWith { AlertScenarios.run(it, ::DyingMachine) }.filterValues { it.isNotEmpty() }
        wrong.forEach { (sc, e) -> e.forEach { println("CONTRACT engine ${sc.file}: ${sc.title}: $it") } }
        println("SUMMARY engine: ${wrong.size} timelines against the contract's own expectations")
    }

    @Test fun startAlone() = compare(feeds = false)

    @Test fun startAndTheHub() = compare(feeds = true)
}
