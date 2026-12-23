// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SensorState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Past a sensor's end, every stop of the readings is told by a sound (contracts/alerts/SPEC.md §1 "A disproved end", §10):
 * whole nights minute by minute, with what sounded and when. Minutes count from the sensor's end; the Mac's are in
 * `SensorEndedStopsTests`.
 */
class SensorEndedStopsTest {
    private val rig = AlertRig()
    private val end = rig.clock.now()
    private var runtime = rig.runtime()
    private var reading: Reading = rig.reading(120)

    /** What sounded: the minute, and *ended* or *no data*. */
    private val sounds = mutableListOf<Pair<Int, String>>()

    /** How far after this phone's clock the source dates its readings (s). */
    private var ahead = 0L

    private fun minute(
        m: Int,
        reads: Boolean,
    ) {
        rig.clock.instant = end.plusSeconds(m * 60L - ahead)
        if (reads) reading = rig.reading(120, rig.clock.now().plusSeconds(ahead))
        val now = rig.clock.now()
        val sensor =
            when {
                now < end -> SensorState.Active(end)
                now.epochSecond - reading.t.epochSecond <= 900 -> SensorState.PastEnd(end)
                else -> SensorState.Ended
            }
        val before = rig.presenter.endedLog.size to rig.presenter.log.size
        runBlocking {
            runtime.onState(rig.followerState(reading).copy(sensor = sensor, monitoringStartedAt = end.minusSeconds(86_400)))
            runtime.tick()
        }
        if (rig.presenter.endedLog
                .drop(before.first)
                .any { it.startsWith("ring") }
        ) {
            sounds += m to "ended"
        }
        if ("show no_data" in rig.presenter.log.drop(before.second)) sounds += m to "no data"
    }

    /** From [from] to [to], with a reading each minute or none. */
    private fun walk(
        from: Int,
        to: Int,
        reads: Boolean,
    ) {
        for (m in from..to) minute(m, reads)
    }

    /** Android ends the app; it opens again at the next [minute]. */
    private fun restart() {
        runtime = rig.runtime()
    }

    /** It rings at the end, once. */
    private fun ended() {
        walk(-30, 0, reads = true)
        walk(1, 30, reads = false)
        assertEquals(listOf(16 to "ended"), sounds)
    }

    /** The sensor was changed at 10 pm and nobody logged it; its readings are back an hour later and stop past midnight. */
    @Test fun `readings back for 50 min and a stop in the night ring again`() {
        ended()
        walk(80, 130, reads = true)
        walk(131, 600, reads = false)
        assertEquals(listOf(16 to "ended", 146 to "ended"), sounds)
    }

    /** A bad signal: the rings have an end, because an hour after the first reading back *No data*'s own rules count. */
    @Test fun `a reading every 18 min for 12 h rings three times, and the last stop within 20 min`() {
        ended()
        for (m in 31..751) minute(m, reads = (m - 31) % 18 == 0)
        assertEquals(listOf(16 to "ended", 65 to "ended", 101 to "ended"), sounds)
        walk(752, 800, reads = false)
        assertEquals(listOf(771 to "no data"), sounds.drop(3))
    }

    @Test fun `less than 15 min of readings stay without sound`() {
        ended()
        walk(40, 54, reads = true)
        walk(55, 300, reads = false)
        assertEquals(listOf(16 to "ended"), sounds)
        assertEquals("show Ana, not sure", rig.presenter.endedLog.last())
    }

    /** Killed before the readings came back, it opens when they are about to stop, or once they have. */
    @Test fun `readings that this phone missed count`() {
        ended()
        restart()
        reading = rig.reading(118, end.plusSeconds(300 * 60))
        walk(340, 400, reads = false)
        assertEquals(listOf(16 to "ended", 356 to "ended"), sounds)
        restart()
        walk(640, 680, reads = true)
        walk(681, 900, reads = false)
        assertEquals(listOf(16 to "ended", 356 to "ended", 696 to "ended"), sounds)
    }

    /** From [from] to [to] on a sleeping phone: only the runtime's exact alarm wakes it. */
    private fun asleep(
        from: Int,
        to: Int,
    ) {
        for (m in from..to) {
            rig.clock.instant = end.plusSeconds(m * 60L)
            if (rig.alarm.at?.let { it <= rig.clock.now().epochSecond } != true) continue
            val before = rig.presenter.endedLog.size
            runBlocking { runtime.tick() }
            if (rig.presenter.endedLog
                    .drop(before)
                    .any { it.startsWith("ring") }
            ) {
                sounds += m to "ended"
            }
        }
    }

    /** The wearer's phone sends what this one missed over Bluetooth, the oldest hour first, and the sensor still sends. */
    @Test fun `missed hours that arrive oldest first ring nothing`() {
        ended()
        walk(31, 299, reads = false)
        for (h in listOf(119, 179, 239, 299)) {
            reading = rig.reading(120, end.plusSeconds(h * 60L))
            minute(300, reads = false)
        }
        assertEquals(listOf(16 to "ended"), sounds)
        assertEquals("the readings are back", "clear", rig.presenter.endedLog.last())
    }

    /** They stopped after all: told 15 min after the last of them came, also asleep. */
    @Test fun `missed hours without the last ones ring once they had their time`() {
        ended()
        walk(31, 299, reads = false)
        for (h in listOf(119, 179)) {
            reading = rig.reading(120, end.plusSeconds(h * 60L))
            minute(300, reads = false)
        }
        asleep(301, 600)
        assertEquals(listOf(16 to "ended", 316 to "ended"), sounds)
    }

    /** Another stop to tell while the notice is still up from the last ring. */
    @Test fun `a phone asleep since the app opened again tells the stop on time`() {
        ended()
        restart()
        reading = rig.reading(118, end.plusSeconds(300 * 60))
        minute(340, reads = false)
        asleep(341, 900)
        assertEquals(listOf(16 to "ended", 356 to "ended"), sounds)
    }

    @Test fun `so does one whose Mute all ended while the app was closed`() {
        walk(-30, 0, reads = true)
        runBlocking { runtime.muteAll(300) }
        walk(1, 200, reads = false)
        restart()
        minute(340, reads = false)
        asleep(341, 900)
        assertEquals(listOf(356 to "ended"), sounds)
    }

    @Test fun `a phone off from before the end until 13 h after it says that the readings stopped`() {
        walk(-60, -10, reads = true)
        restart()
        walk(780, 1200, reads = false)
        assertEquals(listOf(796 to "ended"), sounds)
    }

    /** The readings went on without this phone, and the first answer brings them all. */
    @Test fun `so does one that missed the last readings`() {
        walk(-60, -10, reads = true)
        restart()
        reading = rig.reading(118, end.plusSeconds(180 * 60))
        walk(1200, 1300, reads = false)
        assertEquals(listOf(1216 to "ended"), sounds)
    }

    /** Joined today: the sensor of last week, whose readings came as history, is no news, also once the app has restarted. */
    @Test fun `who follows since today hears nothing of last week's sensor`() {
        walk(780, 900, reads = false)
        restart()
        walk(1000, 1100, reads = false)
        assertEquals(emptyList<Pair<Int, String>>(), sounds)
    }

    /** A flight: the answer that brings the first reading a day past the end also proves another sensor. */
    @Test fun `readings that come back a day past the end ring nothing`() {
        walk(-30, 23 * 60, reads = true)
        walk(23 * 60 + 1, 25 * 60, reads = false)
        val was = sounds.toList()
        val log = rig.presenter.log.toList()
        walk(25 * 60 + 1, 25 * 60 + 5, reads = true)
        assertEquals(was, sounds)
        assertEquals("not even for a moment", log, rig.presenter.log)
    }

    /** It rang while the clock was 3 h ahead. Put right, the readings that this phone then misses still count from that ring. */
    @Test fun `a clock put right after the ring hides no later stop`() {
        rig.elapsed = 1_000
        walk(180, 180, reads = true)
        rig.elapsed = 1_000 + 16 * 60
        walk(196, 196, reads = false)
        assertEquals(listOf(196 to "ended"), sounds)
        ahead = 3 * 3600L
        rig.elapsed = 1_000 + 17 * 60
        minute(197, reads = false)
        restart()
        // on the clock that is right now: minute 17, then 2 h closed, with readings for an hour of them
        reading = rig.reading(118, end.plusSeconds(80 * 60))
        for (m in 317..340) {
            rig.elapsed = 1_000L + (m - 180) * 60
            minute(m, reads = false)
        }
        assertEquals(listOf(196 to "ended", 333 to "ended"), sounds)
    }

    /** The clock goes back 3 h, and the readings keep the source's own time: they count as taken now, and age from there. */
    @Test fun `a clock set back puts nothing off`() {
        rig.elapsed = 1_000
        walk(300, 310, reads = true)
        ahead = 3 * 3600L
        for (m in 311..500) {
            rig.elapsed = 1_000L + (m - 310) * 60
            minute(m, reads = m <= 315)
        }
        assertEquals(listOf(331 to "ended"), sounds)
    }
}
