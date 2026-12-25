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
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset
import java.util.TreeMap

/**
 * Every shared timeline through the real [AlertRuntime] twice: as it is, and with the process ending after every single input
 * (a new runtime over what was saved). What rings must be the same, and so must what stands on the phone, except in [KNOWN].
 */
class AlertRestartEveryStepTest {
    /** The shade: what [FakePresenter] keeps, with all of what each notification says. */
    private class Shade(private val base: FakePresenter, private val now: () -> Long) : AlertPresenter by base {
        val says = mutableMapOf<AlertGroup, String>()
        val rings = mutableListOf<String>()

        override fun show(firing: Firing, settings: AlertSettings, silent: Boolean, who: String?, relaxedMin: Int, now: Long) {
            base.show(firing, settings, silent, who, relaxedMin, now)
            val r = firing.reading
            val look = r?.let { AlertLiveValue.look(it, now) }
            says[firing.kind.group] =
                "${firing.kind.wire} value=${r?.mgdl} arrow=${look?.arrow} late=${look?.late} old=${look?.struck} " +
                "treated=${firing.treated} escalated=${firing.escalated} remind=$relaxedMin threshold=${firing.threshold}"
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
        val seen = TreeMap<Long, Map<String, String>>()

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
            runtime.onState(
                rig.wearerState(latest = null).copy(latest = newest, recent = listOfNotNull(newest), monitoringStartedAt = started),
            )
        }

        /** The process dies and starts again over what it saved; gives what the driver must know of it: never its silent shows. */
        private suspend fun dieAndStart(): List<AlertEffect> {
            if (!dies) return emptyList()
            runtime = rig.runtime(presenter = shade)
            val back = runtime.start().filterNot { (it is AlertEffect.Fire && it.silent) || it is AlertEffect.Show }
            feed()
            return back
        }

        private fun look() {
            seen[rig.elapsed!!] = AlertGroup.entries.associate { it.wire to shade.up(it) }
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
            Reading(
                Instant.ofEpochSecond(r.t),
                r.mgdl,
                null,
                SourceId.Libre3,
                r.rate?.let {
                    ReadingTrend(it, TrendRate.plainBand(it), TrendFrom.entries.first(), r.held)
                },
            )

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

        override fun zone(zone: ZoneOffset) {
            rig.zone = zone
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

    /** The first moment where the two phones show something else, or null. */
    private fun differs(
        whole: Device,
        dying: Device,
    ): String? {
        val t0 = whole.seen.keys.firstOrNull() ?: return null
        return (whole.seen.keys + dying.seen.keys).sorted().firstNotNullOfOrNull { t ->
            val a = whole.seen.floorEntry(t)?.value
            val b = dying.seen.floorEntry(t)?.value
            if (a == null || b == null || a == b) null else "minute ${(t - t0) / 60}: $a, but $b when it ends after every input"
        }
    }

    private fun compare(feeds: Boolean) {
        val wrong = mutableListOf<String>()
        for (sc in AlertScenarios.load()) {
            // the hub's state would need the scenario's sensor, imports and clock: those run without it only
            if (feeds &&
                sc.lines.any { l -> l.events.any { it.startsWith("sensor") || it.startsWith("import") || it.startsWith("clock") } }
            ) {
                continue
            }
            lateinit var whole: Device
            lateinit var dying: Device
            AlertScenarios.run(sc) { s, t -> Device(s, t, dies = false, feeds).also { whole = it } }
            AlertScenarios.run(sc) { s, t -> Device(s, t, dies = true, feeds).also { dying = it } }
            if (whole.shade.rings !=
                dying.shade.rings
            ) {
                wrong += "${sc.file}: ${sc.title}: rang ${whole.shade.rings}, but ${dying.shade.rings}"
            }
            if (KNOWN.none { sc.title.startsWith(it) }) differs(whole, dying)?.let { wrong += "${sc.file}: ${sc.title}: $it" }
        }
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }

    @Test fun startAlone() = compare(feeds = false)

    @Test fun startAndTheHub() = compare(feeds = true)

    private companion object {
        /**
         * Timelines whose notification differs without a ring lost or added: a very low cleared up to a minute early during a rise
         * (the restart judges the same reading again), the value from before a correction until the next reading (also shown as old
         * from a clock put right until then), and an imported one's (this driver's own way of giving it).
         */
        val KNOWN =
            listOf(
                "Mute all ending during a rise",
                "The escalation from low to very low is never held",
                "Alert me anyway during a rise",
                "Alert me anyway while the clock is set back",
                "Readings that arrive out of order",
                "The newest reading corrected back into range",
                "Import history never puts off No data",
                "Nor on a follower's device: it gets the imported readings",
            )
    }
}
