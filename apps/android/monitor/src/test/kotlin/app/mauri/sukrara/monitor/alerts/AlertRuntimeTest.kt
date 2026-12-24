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
import app.mauri.sukrara.alerts.SensorWindow
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.SentLog
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.time.Instant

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

    /**
     * The wearer phone: monitoring of [source] has started (the scenarios begin with readings). The source matters where the
     * runtime itself knows more than the timeline says: from one that dates its glucose it takes no number that repeats.
     */
    private class RuntimeDevice(settings: AlertSettings, t0: Long, source: SourceSpec) : ScenarioDevice {
        private val clock = FakeClock(Instant.ofEpochSecond(t0))
        private val rig = AlertRig(clock)
        private var runtime = rig.runtime()
        private val started = clock.now()

        init {
            runBlocking {
                rig.store.setSettings(settings)
                runtime.onState(rig.wearerState(latest = null).copy(spec = source))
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

        override fun shownUntil(t: Long): Long? = rig.published.shownUntil?.epochSecond

        override fun imported(mgdl: Int, at: Long, t: Long, elapsed: Long) =
            runBlocking {
                clock.instant = Instant.ofEpochSecond(t)
                rig.elapsed = elapsed
                val r = rig.reading(mgdl, Instant.ofEpochSecond(at)).copy(source = SourceId("import-file"))
                // monitoring since the start, as before
                runtime.onState(rig.wearerState(latest = null).copy(latest = r, recent = listOf(r), monitoringStartedAt = started))
            }

        // the runtime's own account of what its watches say (#248), as the watches get it
        override fun wrist(): Set<String> = rig.published.wristKinds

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
        val source = if (sc.file == "dexcomapp.txt") SourceSpec(Person.Yours, SourceKind.DexcomApp) else SourceSpec.YourSensor
        val errors = AlertScenarios.run(sc) { settings, t0 -> RuntimeDevice(settings, t0, source) }
        if (errors.isNotEmpty()) fail("$name\n" + errors.joinToString("\n"))
    }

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
