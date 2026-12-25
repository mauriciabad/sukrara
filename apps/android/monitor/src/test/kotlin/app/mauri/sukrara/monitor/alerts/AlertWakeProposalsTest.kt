// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import app.mauri.sukrara.alerts.AlertEvent
import app.mauri.sukrara.alerts.AlertInput
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertScenarios
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.AlertSource
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.LinkState
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.pump.AlarmKind
import app.mauri.sukrara.core.model.pump.PumpAlarm
import app.mauri.sukrara.core.model.pump.PumpAlarmsNow
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** contracts/alerts/proposals/wake.txt: two processes that remember nothing, over one system that rings by itself. */
@OptIn(ExperimentalCoroutinesApi::class)
class AlertWakeProposalsTest {
    private class Ended : Exception()

    private class World(
        private val scope: TestScope,
        private val sc: AlertScenarios.Scenario,
    ) {
        private val t0 = AlertScenarios.startOf(sc)

        /** What befalls the next look that comes to a step, before it, and for how long (null = it ends there). */
        private var befalls: Pair<String, Long?>? = null
        val phone =
            WakePhone(
                t0,
                { scope.testScheduler.currentTime },
                { step ->
                    befalls?.takeIf { it.first == step }?.let { (_, length) ->
                        befalls = null
                        if (length == null) throw Ended()
                        delay(length * 60_000)
                    }
                    // both processes get their turn between any two steps
                    if (atOnce) delay(1)
                },
                { delay(it) },
            )
        private val looks = AlertWakes(phone, phone)
        private var atOnce = false
        private var settings =
            sc.settings.fold(
                AlertSettings(source = if (sc.own) AlertSource.OWN else AlertSource.WEARER),
            ) { s, kv -> AlertScenarios.set(s, kv) }
        private var sensor: SensorState = SensorState.None

        /** The newest reading each process has: the app's is as old as the app's last look. */
        private var pushed: Reading? = null
        private var apps: Reading? = null
        private var alert: AlertEvent? = null
        private var count = 0

        /** What didn't stand on the screen as `shows` has it. */
        val wrong = mutableListOf<String>()

        private fun reading(mgdl: String) = Reading(Instant.ofEpochSecond(phone.now().t), mgdl.toInt(), null, SourceId.Relay)

        private fun state(latest: Reading?) =
            WakeEvent.Hub(
                GlucoseState.Initial.copy(
                    spec = SourceSpec.TheirSukrara,
                    latest = latest,
                    link = LinkState("Nuri", latest?.t, active = true),
                    name = "Nuri",
                    monitoringStartedAt = Instant.ofEpochSecond(t0),
                    sensor = sensor,
                    sensorOf = SourceSpec.TheirSukrara,
                ),
            )

        private fun look(
            vararg events: WakeEvent,
            already: Set<String> = emptySet(),
        ) {
            scope.launch {
                try {
                    looks.look(events.toList(), already)
                } catch (_: Ended) {
                    // the process is gone
                }
            }
            if (!atOnce) scope.runCurrent()
        }

        fun begin() = look(WakeEvent.Own(settings), state(null))

        /** Two looks at once, one in each process. */
        private fun together(looks: () -> Unit) {
            atOnce = true
            looks()
            scope.advanceTimeBy(500)
            atOnce = false
        }

        fun does(event: String) {
            if (" & " in event) return together { event.split(" & ").forEach(::does) }
            val w = event.split(' ')
            val length = { from: Int -> AlertScenarios.minutes(w.drop(from).joinToString(" ")) }
            when (w[0]) {
                "push" -> {
                    pushed = reading(w[1])
                    look(state(pushed))
                }

                "app" -> {
                    if (w[1] == "old") return look(WakeEvent.Opened, state(apps))
                    apps = reading(w[1])
                    pushed = apps
                    look(state(apps))
                }

                "both" -> {
                    pushed = reading(w[1])
                    apps = pushed
                    together {
                        look(state(pushed))
                        look(state(apps))
                    }
                }

                "late" -> {
                    // the system's own clock is exact, a push never is
                    scope.advanceTimeBy(10)
                    phone.settle(before = true)
                    does(w.drop(1).joinToString(" "))
                }

                "after" -> {
                    scope.advanceTimeBy(w[1].toLong() * 1000)
                    phone.settle(before = true)
                    does(w.drop(2).joinToString(" "))
                }

                "open" -> {
                    look(WakeEvent.Opened)
                }

                "alert", "clear" -> {
                    val again = w.getOrNull(2) == "again"
                    val kind = AlertKind.fromWire(w[1])!!
                    val now = phone.now().t
                    val e =
                        alert.takeIf { again || w[0] == "clear" }
                            ?: AlertEvent(
                                id = "alert${++count}",
                                k = kind,
                                state = AlertEvent.State.FIRE,
                                at = now,
                                t = pushed?.t?.epochSecond,
                                sgv = pushed?.mgdl,
                                th = 70.0,
                                n = count,
                            )
                    alert = e
                    val sent = if (w[0] == "clear") e.copy(state = AlertEvent.State.CLEAR, at = now) else e
                    val rang = if (again) emptySet() else phone.swift(sent, anyway = w.getOrNull(2) == "loud")
                    look(WakeEvent.Given(AlertInput.Remote(sent)), already = rang)
                }

                "mute" -> {
                    look(
                        WakeEvent.Given(
                            if (w[1] == "all") {
                                AlertInput.MuteAll(phone.now().t + length(2) * 60)
                            } else {
                                AlertInput.Mute(AlertKind.fromWire(w[1])!!, length(2))
                            },
                        ),
                    )
                }

                "relax" -> {
                    look(WakeEvent.Given(AlertInput.RemindLess(AlertKind.fromWire(w[1])!!)))
                }

                "swipe" -> {
                    look(
                        WakeEvent.Seen(
                            w[1],
                            phone.standing
                                .firstOrNull { it.slot == w[1] }
                                ?.firing
                                ?.id,
                        ),
                    )
                }

                "sensor" -> {
                    sensor = SensorState.Active(Instant.ofEpochSecond(phone.now().t + length(2) * 60))
                    look(state(pushed))
                }

                "pump" -> {
                    val now = phone.now().t
                    look(WakeEvent.Pump(PumpAlarmsNow(now, 3600, listOf(PumpAlarm(AlarmKind.of(w[1])!!, null, now)))))
                }

                "theirs" -> {
                    look(WakeEvent.Wearers(w.drop(1).fold(AlertSettings()) { s, kv -> AlertScenarios.set(s, kv) }))
                }

                "from" -> {
                    settings = settings.copy(source = if (w[1] == "own") AlertSource.OWN else AlertSource.WEARER)
                    look(WakeEvent.Own(settings))
                }

                "clock" -> {
                    phone.offset -= length(2) * 60L
                }

                "reboot" -> {
                    phone.restarts()
                }

                "update" -> {
                    phone.app = "2"
                }

                "shows" -> {
                    val stands = phone.standing.map { it.firing?.kind?.wire ?: it.slot }.ifEmpty { listOf("nothing") }
                    val minute = scope.testScheduler.currentTime / 60_000.0
                    if (stands != w.drop(1)) wrong += "minute $minute: ${w.drop(1)} was to stand, but $stands"
                }

                "damage" -> {
                    phone.damages()
                }

                "refuses" -> {
                    phone.refuses = w[1] == "on"
                }

                "takes" -> {
                    phone.takes = w[1].toIntOrNull() ?: Int.MAX_VALUE
                }

                "crash" -> {
                    befalls = w[1] to null
                }

                "freeze" -> {
                    befalls = w[1] to length(2).toLong()
                }

                else -> {
                    error("unknown event: $event")
                }
            }
        }

        fun until(s: Long) {
            val ms = s * 1000 - scope.testScheduler.currentTime
            if (ms > 0) scope.advanceTimeBy(ms)
            phone.settle(before = true)
            scope.runCurrent()
        }
    }

    private fun run(sc: AlertScenarios.Scenario): List<String> {
        val wrong = mutableListOf<String>()
        runTest {
            val world = World(this, sc)
            world.begin()
            val stops = HashMap<Int, Int>()
            for (line in sc.lines) {
                world.until(line.at.toLong())
                val before = world.phone.stopped.size
                line.events.forEach(world::does)
                if (world.phone.stopped.size > before) stops[line.minute] = 1
            }
            world.until((sc.end + 1) * 60L)
            wrong += world.wrong
            val got = world.phone.heard.groupBy({ (it.s / 60).toInt() }, { it.what })
            val want = sc.lines.associate { it.minute to it.expect }
            for (m in 0..sc.end) {
                val w = want[m].orEmpty()
                val g = got[m].orEmpty() + List(stops[m] ?: 0) { "stopped" }
                if (w != g) wrong += "minute $m: expected ${w.ifEmpty { "nothing" }}, heard ${g.ifEmpty { "nothing" }}"
            }
        }
        return wrong
    }

    /** What is due in the second of a look rings by it, not by a plan that begins in the past; the plan goes on after it. */
    @Test fun whatIsDueNowRingsNow() =
        runTest {
            fun moment(s: Long) = Moment(1_760_000_040 + s, s, "1")
            val low = Reading(Instant.ofEpochSecond(moment(0).t), 65, null, SourceId.Libre3)
            val hub = GlucoseState.Initial.copy(spec = SourceSpec.YourSensor, latest = low, monitoringStartedAt = low.t)
            val saved = wake(Saved(), listOf(WakeEvent.Own(AlertSettings()), WakeEvent.Hub(hub)), moment(0)).done(taken = 0)
            val looked = wake(saved, emptyList(), moment(300))
            assertEquals(listOf(300L), looked.rings.map { it.elapsed })
            assertEquals(600L, looked.plan.first().elapsed)
        }

    @Test fun proposals() {
        val file = AlertScenarios.dir().resolveSibling("proposals/wake.txt")
        val all = AlertScenarios.parse(file.name, file.readText())
        assertTrue("only ${all.size}", all.size > 25)
        val wrong = all.associate { it.title to run(it) }.filterValues { it.isNotEmpty() }
        println("WAKE proposals: ${all.size}, ${wrong.size} wrong")
        wrong.forEach { (title, w) -> println("WAKE PROPOSAL $title | ${w.take(5)}") }
        assertEquals(emptyMap<String, List<String>>(), wrong)
    }
}
