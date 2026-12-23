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
