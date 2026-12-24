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
import app.mauri.sukrara.alerts.Firing
import app.mauri.sukrara.alerts.Headlines
import app.mauri.sukrara.alerts.ScenarioDevice
import app.mauri.sukrara.alerts.SensorWindow
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.testing.FakeClock
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

/**
 * Every shared timeline twice: on a phone that never sleeps (Android's [AlertRuntime], its alarm on time), and on one where Sukrara
 * runs only for the moment in which something comes ([AlertWakes]), dead in between, so that whatever is due there rings by the plan or
 * not at all. Both must ring the same, at the same second: none lost and none more.
 */
class AlertWakeTimelinesTest {
    private data class Rang(
        val s: Long,
        val what: String,
    )

    private class Awake(
        settings: AlertSettings,
        private val t0: Long,
    ) : ScenarioDevice {
        private val clock = FakeClock(Instant.ofEpochSecond(t0))
        private val rig = AlertRig(clock)
        val rang = mutableListOf<Rang>()
        private val shade =
            object : AlertPresenter by rig.presenter {
                override fun show(firing: Firing, settings: AlertSettings, silent: Boolean, who: String?, relaxedMin: Int, now: Long) {
                    rig.presenter.show(firing, settings, silent, who, relaxedMin, now)
                    if (!silent) rang += Rang((rig.elapsed ?: t0) - t0, Headlines.english(firing.kind, firing.treated, firing.escalated))
                }
            }
        private var runtime = rig.runtime(presenter = shade)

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

        override fun handle(input: AlertInput, t: Long, elapsed: Long): List<AlertEffect> =
            runBlocking {
                at(t, elapsed)
                if (input is AlertInput.Settings) rig.store.setSettings(input.settings)
                if (input is AlertInput.Treatments) rig.treatments.value = treatmentsOf(input.doses)
                runtime.process(input)
            }

        override fun restart(settings: AlertSettings, doses: Doses, sensor: SensorWindow?, t: Long, elapsed: Long): List<AlertEffect> =
            runBlocking {
                at(t, elapsed)
                runtime = rig.runtime(presenter = shade)
                runtime.start()
            }

        override fun swiped(kind: AlertKind) =
            runBlocking {
                val id = rig.presenter.posts.last { it.kind.group == kind.group }.id
                rig.presenter.gone += kind.group
                runtime.dismissed(kind.wire, id)
            }
    }

    private class Asleep(
        settings: AlertSettings,
        private val t0: Long,
    ) : ScenarioDevice {
        private var ms = 0L
        val phone = WakePhone(t0, { ms })
        private val looks = AlertWakes(phone, phone)
        var count = 0

        init {
            val state = GlucoseState.Initial.copy(spec = SourceSpec.YourSensor, monitoringStartedAt = Instant.ofEpochSecond(t0))
            look(WakeEvent.Own(settings), WakeEvent.Hub(state))
        }

        private fun look(vararg events: WakeEvent) =
            runBlocking {
                count++
                looks.look(events.toList())
                Unit
            }

        fun at(t: Long, elapsed: Long) {
            ms = (elapsed - t0) * 1000
            phone.offset = t - elapsed
            phone.settle(before = true)
        }

        override fun handle(input: AlertInput, t: Long, elapsed: Long): List<AlertEffect> {
            at(t, elapsed)
            // its own timer is what this phone hasn't; the notice of another clock comes with the next thing that wakes it
            if (input !is AlertInput.Tick) look(WakeEvent.Given(input))
            return emptyList()
        }

        /** Nothing: it ends after every look as it is. */
        override fun restart(settings: AlertSettings, doses: Doses, sensor: SensorWindow?, t: Long, elapsed: Long): List<AlertEffect> {
            at(t, elapsed)
            return emptyList()
        }

        override fun swiped(kind: AlertKind) = look(WakeEvent.Seen(kind.group.wire, phone.standing.firstOrNull { it.slot == kind.group.wire }?.firing?.id))
    }

    @Test fun everyTimeline() {
        val all = AlertScenarios.load()
        val wrong =
            all
                .parallelStream()
                .map { sc ->
                    lateinit var awake: Awake
                    lateinit var asleep: Asleep
                    AlertScenarios.run(sc) { s, t0 -> Awake(s, t0).also { awake = it } }
                    AlertScenarios.run(sc) { s, t0 -> Asleep(s, t0).also { asleep = it } }
                    val end = (sc.end + 1) * 60L
                    asleep.at(AlertScenarios.startOf(sc) + end, AlertScenarios.startOf(sc) + end)
                    val a = awake.rang.sortedBy { "${it.s} ${it.what}" }
                    val b = asleep.phone.heard.map { Rang(it.s, it.what) }.sortedBy { "${it.s} ${it.what}" }
                    Triple("${sc.file}: ${sc.title}", a to b, asleep)
                }.toList()
        val rings = wrong.sumOf { it.second.first.size }
        val byPlan = wrong.sumOf { it.third.phone.heard.count { h -> h.planned } }
        val lost = wrong.sumOf { (_, r) -> (r.first - r.second.toSet()).size }
        val more = wrong.sumOf { (_, r) -> (r.second - r.first.toSet()).size }
        println("WAKE timelines: ${all.size}, ${wrong.sumOf { it.third.count }} looks, $rings rings, $byPlan of them by the plan, $lost lost, $more more")
        val differ = wrong.filter { (_, r) -> r.first != r.second }
        differ.forEach { (title, r) -> println("WAKE DIFF $title | lost ${(r.first - r.second.toSet()).take(4)} more ${(r.second - r.first.toSet()).take(4)}") }
        assertEquals(emptyList<String>(), differ.map { it.first })
    }
}
