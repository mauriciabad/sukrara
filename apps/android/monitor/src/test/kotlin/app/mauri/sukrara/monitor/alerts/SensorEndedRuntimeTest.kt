// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceProblem
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.WearerSource
import app.mauri.sukrara.core.testing.SentLog
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.time.Instant

/**
 * contracts/alerts/SPEC.md §10 in the Android runtime (the rules themselves: the scenarios `sensor-ended.txt`): a phone that
 * doesn't read your own glucose says once that the sensor ended, by its own alarm, and the wearer's phone never does here.
 */
class SensorEndedRuntimeTest {
    /** Every line logged here could go in a report (#312). */
    @get:Rule
    val sentLog = SentLog()

    private val rig = AlertRig()
    private val t0 = rig.clock.now()
    private var runtime = rig.runtime()
    private val log get() = rig.presenter.endedLog
    private val last = rig.reading(120)

    /** Its end was a minute before the last reading. */
    private val end = t0.minusSeconds(60)

    private fun at(s: Long) {
        rig.clock.instant = t0.plusSeconds(s)
    }

    private fun hub(
        sensor: SensorState,
        latest: Reading = last,
        state: GlucoseState = said(rig.followerState(latest)),
    ) = runBlocking { runtime.onState(state.copy(sensor = sensor, monitoringStartedAt = t0.minusSeconds(3600))) }

    /** The wearer's phone says itself that its sensor ended. */
    private fun said(s: GlucoseState) =
        s.copy(link = s.link!!.copy(source = WearerSource(SourceKind.Sensor.id, "ended", at = rig.clock.now())))

    private fun tick() = runBlocking { runtime.tick() }

    @Test fun `the runtime's own alarm tells it, 15 min after the last reading, and the hub's word later adds nothing`() {
        hub(SensorState.PastEnd(end))
        assertEquals(emptyList<String>(), log)
        assertEquals("the phone sleeps until then", t0.epochSecond + 901, rig.alarm.at)
        at(901)
        tick()
        assertEquals(listOf("ring Ana"), log)
        hub(SensorState.Ended)
        at(8 * 3600)
        tick()
        assertEquals(listOf("ring Ana"), log)
    }

    @Test fun `someone else's glucose from another source says it too, your own never here`() {
        hub(
            SensorState.PastEnd(end),
            state = rig.wearerState(last).copy(spec = SourceSpec(Person.Theirs, SourceKind.LibreLinkUp), source = SourceStatus.Live(t0)),
        )
        at(901)
        tick()
        assertEquals(listOf("ring null"), log)
        hub(SensorState.Ended, state = rig.wearerState(last))
        assertEquals("the wearer's own notice says it", listOf("ring null", "clear"), log)
        at(3600)
        tick()
        assertEquals(2, log.size)
    }

    @Test fun `a source that has just started gets 15 min, and a restart never tells it twice`() {
        at(2400)
        hub(SensorState.PastEnd(end, sourceStart = rig.clock.now()))
        assertEquals(emptyList<String>(), log)
        assertEquals(t0.epochSecond + 2400 + 901, rig.alarm.at)
        at(2400 + 901)
        hub(SensorState.Ended)
        assertEquals(listOf("ring Ana"), log)
        runtime = rig.runtime()
        at(4000)
        hub(SensorState.PastEnd(end, sourceStart = rig.clock.now()))
        at(5000)
        hub(SensorState.Ended)
        assertEquals(listOf("ring Ana", "show Ana"), log)
        runBlocking { runtime.sensorEndedSeen() }
        runtime = rig.runtime()
        hub(SensorState.Ended)
        assertEquals("swiped: nothing more", listOf("ring Ana", "show Ana"), log)
    }

    /** Sukrara 0.26.0 on the wearer's phone says *ended* at the planned end, also each time it starts again after it. */
    @Test fun `the wearer's phone saying it rings nothing while the sensor still sends, nor before the readings had their time here`() {
        hub(SensorState.Ended)
        at(600)
        hub(SensorState.Ended, rig.reading(118))
        at(901)
        tick()
        assertEquals(emptyList<String>(), log)
        assertEquals(t0.epochSecond + 600 + 901, rig.alarm.at)
        // this phone's app starts again: the stored reading is old, the next one is on its way
        runtime = rig.runtime()
        at(1600)
        hub(SensorState.Ended, rig.reading(118, t0.plusSeconds(600)))
        tick()
        assertEquals(emptyList<String>(), log)
        at(1600 + 901)
        tick()
        assertEquals(listOf("ring Ana"), log)
    }

    @Test fun `a reading takes it away, and so do a new sensor and another person`() {
        ended()
        at(1000)
        hub(SensorState.PastEnd(end), rig.reading(118))
        assertEquals(listOf("ring Ana", "clear"), log)
        hub(SensorState.WarmingUp(rig.clock.now().plusSeconds(3600)), rig.reading(118))
        at(30 * 3600)
        val old = rig.reading(110, t0.plusSeconds(29 * 3600))
        hub(SensorState.PastEnd(t0.plusSeconds(29 * 3600)), old)
        assertEquals(listOf("ring Ana", "clear", "ring Ana"), log)
        hub(SensorState.WarmingUp(rig.clock.now().plusSeconds(3600)), old)
        assertEquals("clear", log.last())
    }

    /** The hub hands a new reading on before its sensor (`GlucoseHubImpl.start`): for a moment the sensor is still *ended*. */
    @Test fun `the first reading that comes back takes it away, before the hub's sensor follows`() {
        ended()
        at(1000)
        val back = rig.reading(118)
        hub(SensorState.Ended, back)
        assertEquals(listOf("ring Ana", "clear"), log)
        hub(SensorState.PastEnd(end), back)
        assertEquals(listOf("ring Ana", "clear"), log)
    }

    @Test fun `the same sensor never rings twice, also after a restart, and the next one does`() {
        ended()
        at(1000)
        val back = rig.reading(118)
        hub(SensorState.PastEnd(end), back)
        at(1901)
        hub(SensorState.Ended, back)
        assertEquals(listOf("ring Ana", "clear", "show Ana"), log)
        at(2000)
        val again = rig.reading(119)
        hub(SensorState.PastEnd(end), again)
        runtime = rig.runtime()
        hub(SensorState.Ended, again)
        at(2901)
        tick()
        assertEquals(listOf("ring Ana", "clear", "show Ana", "clear", "show Ana"), log)
    }

    @Test fun `with an id, another sensor rings although nobody saw it run`() {
        hub(SensorState.PastEnd(end, "a"))
        at(901)
        hub(SensorState.Ended)
        at(1000)
        val back = rig.reading(118)
        hub(SensorState.PastEnd(end.plusSeconds(900), "b"), back)
        at(1901)
        hub(SensorState.Ended, back)
        assertEquals(listOf("ring Ana", "clear", "ring Ana"), log)
    }

    /** This phone is the one cut off, and a new sensor may be on: no data is quiet past the end, so this rings, without the claim. */
    @Test fun `a source that doesn't say so rings with other words, and says it once it does`() {
        val cut = rig.followerState(last)
        hub(SensorState.PastEnd(end), state = cut)
        at(901)
        hub(SensorState.Ended, state = cut)
        assertEquals(listOf("ring Ana, not sure"), log)
        at(4000)
        hub(SensorState.Ended, state = said(cut))
        assertEquals("the same notice, now for sure", listOf("ring Ana, not sure", "show Ana"), log)
        at(5000)
        hub(SensorState.Ended, state = cut)
        assertEquals(2, log.size)
    }

    @Test fun `an online source says it while it answers, a Nightscout site never for sure`() {
        fun words(
            kind: SourceKind,
            source: SourceStatus,
        ): List<String> {
            val rig = AlertRig()
            val t = rig.clock.now()
            val runtime = rig.runtime()
            val s =
                rig.wearerState(rig.reading(120)).copy(
                    spec = SourceSpec(Person.Theirs, kind),
                    source = source,
                    sensor = SensorState.PastEnd(t.minusSeconds(60)),
                    monitoringStartedAt = t.minusSeconds(3600),
                )
            runBlocking {
                runtime.onState(s)
                rig.clock.instant = t.plusSeconds(901)
                runtime.tick()
            }
            return rig.presenter.endedLog
        }
        val answers = SourceStatus.Interrupted(t0, SourceProblem.NoNewReadings)
        val offline = SourceStatus.Interrupted(t0, SourceProblem.Offline)
        assertEquals(listOf("ring null"), words(SourceKind.LibreLinkUp, answers))
        assertEquals(listOf("ring null, not sure"), words(SourceKind.LibreLinkUp, offline))
        assertEquals(listOf("ring null, not sure"), words(SourceKind.Nightscout, answers))
    }

    /** The owner's reason for it: a parent asleep would otherwise not know that the alerts have stopped. */
    @Test fun `it sounds as no data does on this phone, at night by the night's own rule`() {
        fun alarm(s: AlertSettings): Boolean? {
            val rig = AlertRig()
            val t = rig.clock.now()
            runBlocking { rig.store.setSettings(s) }
            val runtime = rig.runtime()
            val state = rig.followerState(rig.reading(120)).copy(sensor = SensorState.PastEnd(t.minusSeconds(60)), monitoringStartedAt = t)
            runBlocking {
                runtime.onState(state)
                rig.clock.instant = t.plusSeconds(901)
                runtime.tick()
            }
            return rig.presenter.endedAlarm.single()
        }
        val set = AlertSettings()
        val rule = set.rule(AlertKind.NO_DATA)
        assertEquals(true, alarm(set.withRule(AlertKind.NO_DATA, rule.copy(on = true, alarm = true))))
        assertEquals(false, alarm(set.withRule(AlertKind.NO_DATA, rule.copy(on = true, alarm = false))))
        assertEquals("no data off: without sound", null, alarm(set.withRule(AlertKind.NO_DATA, rule.copy(on = false))))
        val always = set.night.copy(on = true, fromMin = 0, toMin = 1439)
        val night = always.copy(rules = always.rules + (AlertKind.NO_DATA to rule.copy(on = true, alarm = true)))
        assertEquals(true, alarm(set.withRule(AlertKind.NO_DATA, rule.copy(on = false)).copy(night = night)))
    }

    @Test fun `an app that Android ends every few minutes still says it`() {
        for (s in listOf(2400L, 2800L, 3200L)) {
            runtime = rig.runtime()
            at(s)
            hub(SensorState.Ended)
        }
        assertEquals(emptyList<String>(), log)
        runtime = rig.runtime()
        at(2400 + 901)
        hub(SensorState.Ended)
        assertEquals(listOf("ring Ana"), log)
    }

    /** The app's language changed (`MonitorModule`): the notice says it in the new one, never a sound, and not once swiped away. */
    @Test fun `a new language says it again without sound`() {
        runBlocking { runtime.retell() }
        ended()
        runBlocking { runtime.retell() }
        assertEquals(listOf("ring Ana", "show Ana"), log)
        runBlocking {
            runtime.sensorEndedSeen()
            runtime.retell()
        }
        assertEquals(2, log.size)
    }

    @Test fun `another person takes it away`() {
        ended()
        runBlocking { runtime.reset() }
        assertEquals(listOf("ring Ana", "clear"), log)
    }

    @Test fun `a sensor that ended yesterday is no news, nor one with the switch off`() {
        val yesterday = rig.reading(120, t0.minusSeconds(13 * 3600L))
        hub(SensorState.Ended, yesterday)
        at(901)
        tick()
        assertEquals(emptyList<String>(), log)
        runBlocking { rig.store.setSettings(AlertSettings(sensorEnded = false)) }
        runtime = rig.runtime()
        ended()
        assertEquals(emptyList<String>(), log)
    }

    /** The clock an hour back (#355): a reading since still takes it away. */
    @Test fun `a phone's clock set back changes nothing of it`() {
        rig.elapsed = 1_000
        ended()
        rig.elapsed = 1_060
        rig.clock.instant = Instant.ofEpochSecond(t0.epochSecond + 961 - 3600)
        tick()
        assertEquals(listOf("ring Ana"), log)
        hub(SensorState.PastEnd(end.minusSeconds(3600)), rig.reading(118))
        assertEquals(listOf("ring Ana", "clear"), log)
    }

    /** It ended and its readings have stopped: it rings here. */
    private fun ended() {
        hub(SensorState.PastEnd(end))
        at(901)
        hub(SensorState.Ended)
    }
}
