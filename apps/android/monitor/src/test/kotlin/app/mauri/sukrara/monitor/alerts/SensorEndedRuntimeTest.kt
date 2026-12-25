// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.SensorEndedNotice
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceProblem
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.WearerSource
import app.mauri.sukrara.core.model.pump.AlarmKind
import app.mauri.sukrara.core.model.pump.PumpAlarm
import app.mauri.sukrara.core.model.pump.PumpAlarmsNow
import app.mauri.sukrara.core.testing.SentLog
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import java.time.Duration
import java.time.Instant

/**
 * contracts/alerts/SPEC.md §10 in the Android runtime (the rules themselves: the scenarios `sensor-ended.txt`): a phone that
 * doesn't read your own glucose says that the sensor ended, by its own alarm, and the wearer's phone never does here.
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

    /** #394: the one alarm is set again when a ring is over: what came due while it sounded isn't lost with the old one. */
    @Test fun `it is told too when it came due while another ring took its time`() {
        val slow =
            object : AlertPresenter by rig.presenter {
                override suspend fun prove(due: List<DueRing>): List<Rang> {
                    rig.clock.advance(Duration.ofSeconds(3))
                    return rig.presenter.prove(due)
                }
            }
        runtime = rig.runtime(presenter = slow)
        at(2400)
        hub(SensorState.PastEnd(end, sourceStart = rig.clock.now()))
        assertEquals(t0.epochSecond + 3301, rig.alarm.at)
        at(3300)
        val blocked = PumpAlarm(AlarmKind.Occlusion, "occlusion", rig.clock.now().epochSecond)
        runBlocking { runtime.onPumpAlarms(PumpAlarmsNow(rig.clock.now().epochSecond, 3600, listOf(blocked))) }
        assertEquals(listOf("ring pump_blocked"), rig.presenter.pumpLog)
        assertEquals("a minute after the ring was over", t0.epochSecond + 3363, rig.alarm.at)
        at(3363)
        tick()
        assertEquals(listOf("ring Ana"), log)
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

    @Test fun `a reading back for a moment brings it back without sound, and the next stop rings, also after a restart`() {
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
        assertEquals(listOf("ring Ana", "clear", "show Ana", "clear", "ring Ana"), log)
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
        assertEquals("the glucose notification has its words", false, rig.published.sensorEndSure)
        at(4000)
        hub(SensorState.Ended, state = said(cut))
        assertEquals(true, rig.published.sensorEndSure)
        assertEquals("the same notice, now for sure", listOf("ring Ana, not sure", "show Ana"), log)
        at(5000)
        hub(SensorState.Ended, state = cut)
        assertEquals(2, log.size)
        assertEquals("said for sure once, both keep it", true, rig.published.sensorEndSure)
    }

    /** #369, with the notice off, before it rings, and on the wearer's phone. */
    @Test fun `the glucose notification's words follow the same rule while no notice is up`() {
        val cut = rig.followerState(last)
        hub(SensorState.PastEnd(end))
        assertEquals(true, rig.published.sensorEndSure)
        hub(SensorState.PastEnd(end), state = cut)
        assertEquals("before the ring", false, rig.published.sensorEndSure)
        runBlocking { runtime.onSettings(AlertSettings(sensorEnded = false)) }
        at(901)
        hub(SensorState.Ended, state = cut)
        assertEquals(emptyList<String>(), log)
        assertEquals("the notice is off", false, rig.published.sensorEndSure)
        hub(SensorState.Ended, state = rig.wearerState(last))
        assertEquals("your own", true, rig.published.sensorEndSure)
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

    private val noData get() = rig.presenter.log.filter { it.endsWith("no_data") }

    /** Readings every five minutes from [from] to [to] (s), past the end known. */
    private fun reads(
        from: Long,
        to: Long,
    ) {
        for (s in from..to step 300) {
            at(s)
            hub(SensorState.PastEnd(end), rig.reading(118))
        }
    }

    /** At [s], the hub's word once the readings (the newest at [newest]) have stopped: *ended*, without its date. */
    private fun stop(
        newest: Long,
        s: Long,
    ) {
        at(s)
        hub(SensorState.Ended, rig.reading(118, t0.plusSeconds(newest)))
        tick()
    }

    /** Nobody logged the new sensor on the site: one ring, and then silence for every later gap (#353). */
    @Test fun `once readings have come back for an hour no data counts again, also after a restart`() {
        ended()
        reads(1200, 4800)
        stop(4800, 4800 + 901)
        assertEquals("nothing of an end that is over", listOf("ring Ana", "clear"), log)
        assertEquals(emptyList<String>(), noData)
        runtime = rig.runtime()
        stop(4800, 4800 + 1200)
        assertEquals(listOf("show no_data"), noData)
        assertEquals(listOf("ring Ana", "clear"), log)
    }

    @Test fun `readings that come back for less than an hour ring it again when they stop, once`() {
        ended()
        reads(1200, 4500)
        stop(4500, 4500 + 901)
        stop(4500, 4500 + 1200)
        assertEquals(listOf("ring Ana", "clear", "ring Ana"), log)
        assertEquals(emptyList<String>(), noData)
    }

    @Test fun `a reading a day past the end is another sensor's, on the wearer's phone too`() {
        for (wearer in listOf(false, true)) {
            val rig = AlertRig()
            val t = rig.clock.now()
            val end = t.minusSeconds(86_400 + 60)
            val runtime = rig.runtime()
            val r = rig.reading(118)

            fun hub(sensor: SensorState) =
                runBlocking {
                    val s = if (wearer) rig.wearerState(r) else rig.followerState(r)
                    runtime.onState(s.copy(sensor = sensor, monitoringStartedAt = t.minusSeconds(3600)))
                }
            hub(SensorState.PastEnd(end))
            rig.clock.instant = t.plusSeconds(901)
            hub(SensorState.Ended)
            rig.clock.instant = t.plusSeconds(1200)
            runBlocking { runtime.tick() }
            assertEquals("wearer $wearer", listOf("show no_data"), rig.presenter.log)
            assertEquals(emptyList<String>(), rig.presenter.endedLog)
        }
    }

    /** The internet was away for 25 min, and one answer brings the readings and the source's word: they are one state here. */
    @Test fun `an answer that brings readings never says that they stopped`() {
        hub(SensorState.PastEnd(end))
        // Android held the alarm back while the phone slept
        at(1500)
        hub(SensorState.Ended, rig.reading(118))
        hub(SensorState.PastEnd(end), rig.reading(118))
        assertEquals(emptyList<String>(), log)
    }

    /**
     * Whatever comes and goes past an end that a new sensor's readings may have outlived: 45 min without a reading, and one of
     * the two has sounded since the last one, or no data in the last hour (its repeat). But for what SPEC §10 leaves silent: it
     * rang, and readings came back for less than 15 min. Some come while the app is closed, and it gets them on opening. The
     * Mac walks the same (`NoDataAlarmTests`).
     */
    @Test fun `no data and Sensor ended are never both quiet`() {
        for (seed in 1..150) Walk(seed).run()
    }

    private class Walk(
        val seed: Int,
    ) {
        private val random = kotlin.random.Random(seed)
        private val rig = AlertRig()
        private val start = rig.clock.now()
        private val end = start.plusSeconds(random.nextLong(20) * 1800)
        private var runtime = rig.runtime()
        private var reading = rig.reading(120)

        /** When this run of the app began. */
        private var started = start

        private fun hub() {
            val now = rig.clock.now()
            val heard = maxOf(reading.t, started)
            val sensor =
                when {
                    now < end -> SensorState.Active(end)
                    now.epochSecond - heard.epochSecond <= 900 -> SensorState.PastEnd(end, sourceStart = started.takeIf { it > reading.t })
                    else -> SensorState.Ended
                }
            runBlocking { runtime.onState(rig.followerState(reading).copy(sensor = sensor, monitoringStartedAt = start)) }
        }

        fun run() {
            // when the notice last rang and the first reading back since (0 = none), whether anything sounded since the last one
            var rang = 0L
            var back = 0L
            var missed = false
            var told = false
            var noDataAt = 0L
            val log = mutableListOf<String>()

            fun min(t: Long) = (t - end.epochSecond) / 60
            var seen = 0 to 0
            hub()
            for (step in 0..<60) {
                val reads = random.nextInt(4) == 0
                if (random.nextInt(6) == 0) {
                    val closed = random.nextLong(16) * 3600 + 5
                    if (random.nextInt(3) == 0) {
                        // it gets the last one only: until it sees one come, how long they were back counts from the ring
                        val ago = random.nextLong(closed)
                        reading = rig.reading(120, rig.clock.now().plusSeconds(closed - ago))
                        if (back == 0L || missed) {
                            missed = ago > 900
                            back = if (missed) rang else reading.t.epochSecond
                        }
                        told = false
                    }
                    rig.clock.instant = rig.clock.now().plusSeconds(closed)
                    runtime = rig.runtime()
                    started = rig.clock.now()
                    log += "opens ${min(started.epochSecond)}, last ${min(reading.t.epochSecond)}"
                }
                if (reads) log += "reads ${min(rig.clock.now().epochSecond)}"
                repeat(random.nextInt(70) + 1) {
                    rig.clock.instant = rig.clock.now().plusSeconds(60)
                    val now = rig.clock.now().epochSecond
                    if (reads) {
                        if (back == 0L || missed) back = now
                        missed = false
                        reading = rig.reading(120)
                        told = false
                    }
                    hub()
                    runBlocking { runtime.tick() }
                    val ended =
                        rig.presenter.endedLog
                            .drop(seen.first)
                            .any { it.startsWith("ring") }
                    val noData =
                        rig.presenter.log
                            .drop(seen.second)
                            .any { it == "show no_data" }
                    seen = rig.presenter.endedLog.size to rig.presenter.log.size
                    if (ended || noData) log += "rang ${min(now)}"
                    if (ended) {
                        rang = now
                        back = 0
                        missed = false
                    }
                    if (noData) noDataAt = now
                    told = told || ended || now - noDataAt < 3600
                    val short =
                        rang > 0 && back > 0 && reading.t.epochSecond - back < SensorEndedNotice.AGAIN_S &&
                            reading.t.epochSecond - end.epochSecond <= 86_400
                    val quiet = now - maxOf(reading.t, started).epochSecond
                    assertFalse("both quiet, seed $seed, step $step, ${min(now)}: ${log.takeLast(10)}", quiet >= 45 * 60 && !told && !short)
                }
            }
        }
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

    /** #362: the night rule has no data off from 8:00 to 12:00 here, and the day's hasn't. */
    @Test fun `no data off only at night shows it without sound and rings when the night ends, also after a restart then`() {
        val set = AlertSettings()
        val off = set.rule(AlertKind.NO_DATA).copy(on = false)
        val night = set.night.copy(on = true, fromMin = 8 * 60, toMin = 12 * 60).withRule(AlertKind.NO_DATA, off)
        val noon = t0.epochSecond / 86_400 * 86_400 + 12 * 3600
        runBlocking { rig.store.setSettings(set.copy(night = night)) }
        hub(SensorState.PastEnd(end))
        at(901)
        tick()
        assertEquals(listOf("show Ana"), log)
        assertEquals("the phone sleeps until the night ends", noon, rig.alarm.at)
        // the app was dead at the night's end, and opens ten minutes later: the readings get their time first
        runtime = rig.runtime()
        at(noon + 600 - t0.epochSecond)
        hub(SensorState.PastEnd(end, sourceStart = rig.clock.now()))
        assertEquals(listOf("show Ana", "show Ana"), log)
        assertEquals(noon + 600 + 901, rig.alarm.at)
        at(noon + 600 + 901 - t0.epochSecond)
        tick()
        assertEquals("ring Ana", log.last())
        assertEquals("as no data does by day", set.rule(AlertKind.NO_DATA).alarm, rig.presenter.endedAlarm.last())
        at(noon + 7200 - t0.epochSecond)
        tick()
        assertEquals("once", 3, log.size)
    }

    /** #362: the hub says first *no sensor* and then *ended* without a date; the end that was disproved is still the one meant. */
    @Test fun `an end that readings have disproved stays so when its source no longer says when it was`() {
        ended()
        reads(1200, 14 * 3600)
        val last = rig.reading(118, t0.plusSeconds(14 * 3600))
        at(14 * 3600 + 1200)
        hub(SensorState.Ended, last)
        tick()
        assertEquals(listOf("show no_data"), noData)
        for (restart in listOf(false, true)) {
            if (restart) runtime = rig.runtime()
            hub(SensorState.None, last)
            hub(SensorState.Ended, last)
            at(14 * 3600 + 3000)
            hub(SensorState.Ended, last)
            tick()
        }
        assertEquals("never Sensor ended", listOf("ring Ana", "clear"), log)
        assertFalse("no data stays", "clear no_data" in rig.presenter.log)
    }

    /** It ended and its readings have stopped: it rings here. */
    private fun ended() {
        hub(SensorState.PastEnd(end))
        at(901)
        hub(SensorState.Ended)
    }
}
