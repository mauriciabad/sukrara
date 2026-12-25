// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import app.mauri.sukrara.alerts.AlertEffect
import app.mauri.sukrara.alerts.AlertInput
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertScenarios
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.Doses
import app.mauri.sukrara.alerts.ScenarioDevice
import app.mauri.sukrara.alerts.ScenarioWays
import app.mauri.sukrara.alerts.SensorWindow
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.SentLog
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.time.Instant
import java.time.ZoneOffset

/**
 * Every timeline of contracts/alerts/scenarios through the Android runtime (fake shade and alarm, virtual time): the
 * runtime must apply exactly what the engine decides, and a restart is a real process death (a new runtime over the
 * same stores). Expectations never change here (CLAUDE.md).
 */
@RunWith(Parameterized::class)
class AlertRuntimeTest(private val name: String, private val sc: AlertScenarios.Scenario) {
    /** Every line logged here could go in a report (#312). */
    @get:Rule
    val sentLog = SentLog()

    /** The wearer phone: monitoring has started (the scenarios begin with readings). */
    private class RuntimeDevice(settings: AlertSettings, t0: Long) : ScenarioDevice {
        private val clock = FakeClock(Instant.ofEpochSecond(t0))
        private val rig = AlertRig(clock)
        private var runtime = rig.runtime()
        private val started = clock.now()

        init {
            runBlocking {
                rig.store.setSettings(settings)
                runtime.onState(rig.wearerState(latest = null))
            }
        }

        override fun handle(input: AlertInput, t: Long, elapsed: Long): List<AlertEffect> =
            runBlocking {
                clock.instant = Instant.ofEpochSecond(t)
                rig.elapsed = elapsed
                when (input) {
                    is AlertInput.Settings -> rig.store.setSettings(input.settings)
                    is AlertInput.Treatments -> rig.treatments.value = treatmentsOf(input.doses)
                    else -> Unit
                }
                runtime.process(input)
            }

        override fun restart(settings: AlertSettings, doses: Doses, sensor: SensorWindow?, t: Long, elapsed: Long): List<AlertEffect> =
            runBlocking {
                clock.instant = Instant.ofEpochSecond(t)
                rig.elapsed = elapsed
                // a process death: a new runtime over the same stores (settings, treatments, saved record)
                runtime = rig.runtime()
                runtime.start()
            }

        override fun imported(mgdl: Int, at: Long, t: Long, elapsed: Long) =
            runBlocking {
                clock.instant = Instant.ofEpochSecond(t)
                rig.elapsed = elapsed
                val r = rig.reading(mgdl, Instant.ofEpochSecond(at)).copy(source = SourceId("import-file"))
                // monitoring since the start, as before
                runtime.onState(rig.wearerState(latest = null).copy(latest = r, recent = listOf(r), monitoringStartedAt = started))
            }

        override fun zone(zone: ZoneOffset) {
            rig.zone = zone
        }

        // the runtime's own account of what its watches say (#248), as the watches get it
        override fun wrist(): Set<String> = rig.published.wristKinds

        // as the notifier was asked to post it, by the rules of now and her Alert sources
        override fun alarm(id: String): Boolean =
            rig.presenter.posts
                .last { it.id == id && !it.silent }
                .alarm

        override fun lock(locked: Boolean) =
            runBlocking {
                rig.locked = locked
                if (!locked) runtime.unlocked()
            }

        override fun swiped(kind: AlertKind) =
            runBlocking {
                // the notification's delete intent names the firing it showed
                val id =
                    rig.presenter.posts
                        .last { it.kind.group == kind.group }
                        .id
                rig.presenter.gone += kind.group
                runtime.dismissed(kind.wire, id)
            }
    }

    @Test fun timeline() {
        val errors = AlertScenarios.run(sc, device = ::RuntimeDevice)
        if (errors.isNotEmpty()) fail("$name\n" + errors.joinToString("\n"))
    }

    /** #394: whatever comes in as the timer is due does all of the timer's work: here somebody taps a *No data*. */
    @Test fun withoutItsTimer() =
        assertEquals(emptyList<String>(), ScenarioWays.withoutTheTimer(sc, ScenarioWays.IDLE.first(), ::RuntimeDevice))

    @Test fun leavesNothingDue() = ScenarioWays.nothingLeft(sc, ::RuntimeDevice)

    /** The process ends after every single input: the same rings here and for the followers, no more and no fewer. */
    @Test fun withARestartAfterEveryInput() =
        assertEquals(ScenarioWays.rings(sc, dies = false, ::RuntimeDevice), ScenarioWays.rings(sc, dies = true, ::RuntimeDevice))

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun scenarios(): List<Array<Any>> =
            AlertScenarios
                .load()
                .also { assertTrue("no scenarios found", it.isNotEmpty()) }
                .map { arrayOf("${it.file}: ${it.title}", it) }
    }
}
