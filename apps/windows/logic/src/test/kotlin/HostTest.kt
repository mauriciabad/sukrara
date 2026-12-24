// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.alerts.AlertInput
import app.mauri.sukrara.alerts.AlertReading
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.Firing
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.monitor.alerts.AlertPresenter
import app.mauri.sukrara.monitor.alerts.AlertRig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.util.concurrent.CountDownLatch

/** What the guard and the window learn of the rules: the beat, a sleep, what is quiet. */
class HostTest {
    private val rig = AlertRig()

    /** The beat comes from the rules' own turn: while they hang there is none, and it goes on when they do. */
    @Test fun rulesThatHangDontBeat() =
        runBlocking {
            val hangs = CountDownLatch(1)
            val presenter =
                object : AlertPresenter by rig.presenter {
                    override fun show(
                        firing: Firing,
                        settings: AlertSettings,
                        silent: Boolean,
                        who: String?,
                        relaxedMin: Int,
                        now: Long,
                    ) = hangs.await()
                }
            val beats = java.util.Collections.synchronizedList(mutableListOf<Beat>())
            var loop: RulesLoop? = null
            val runtime = rig.runtime(presenter = presenter, alarm = { loop?.set(it) })
            loop = RulesLoop(rig.clock, { runtime }, { if (it is Beat) beats += it }) { }
            val scope = CoroutineScope(Dispatchers.Default)
            runtime.onState(rig.wearerState(latest = null))
            scope.launch { loop.run() }
            delay(5_500)
            assertTrue("${beats.size} beats", beats.size >= 2)
            scope.launch { runtime.process(AlertInput.Reading(AlertReading(rig.clock.now().epochSecond, 50))) }
            delay(300)
            val before = beats.size
            delay(11_000)
            assertEquals("beats over rules that hang", before, beats.size)
            hangs.countDown()
            delay(5_500)
            assertTrue(beats.size > before)
            scope.cancel()
        }

    /** Both clocks count: a counter that stands still in a sleep, or a wall clock that nobody moved. */
    @Test fun aSleepByEitherClock() {
        var counter = 0L
        var wall = 1_000_000L
        val said = mutableListOf<String>()
        val time = RealTime({ counter }, { wall }, said::add, watch = false)

        fun pass(
            byCounter: Long,
            byWall: Long,
        ) {
            counter += byCounter * 1_000
            wall += byWall * 1_000
            time.look()
        }
        repeat(20) { pass(5, 5) }
        assertEquals(0L, time.slept())
        pass(8 * 3_600, 8 * 3_600)
        pass(5, 5)
        assertEquals(8 * 3_600L, time.slept())
        assertEquals(0L, time.slept())
        // the counter stood still
        pass(5, 8 * 3_600)
        assertEquals(8 * 3_600L, time.slept())
        // the clock was put back while it slept
        pass(3_600, -7_200)
        assertEquals(3_600L, time.slept())
        // short wakings: every sleep counts
        repeat(3) {
            pass(893, 893)
            pass(5, 5)
        }
        assertEquals(3 * 893L, time.slept())
        assertEquals(6, said.size)
    }

    /** While a trend keeps a high quiet, the window learns it by the alert's own kind, whatever the badge under the value says (#388). */
    @Test fun aTrendsQuietIsToldByKind() =
        runBlocking {
            val s = AlertSettings()
            rig.store.setSettings(s.copy(fallingHigh = s.fallingHigh.copy(on = true)))
            val runtime = rig.runtime()
            val t0 = rig.clock.now().epochSecond
            runtime.onState(rig.wearerState(latest = null))
            for (i in 0..15) {
                rig.clock.instant = Instant.ofEpochSecond(t0 + i * 60)
                runtime.process(AlertInput.Reading(AlertReading(t0 + i * 60, 220 - 2 * i)))
            }
            val told = States.alertsOf(runtime.up.value, GlucoseState.Initial.copy(alerts = rig.published), null, s) as Alerts
            assertEquals(listOf("high" to QuietSo("falling_back")), told.quiets.filter { it.on }.map { it.kind to it.reason })
            assertTrue("${told.active}", told.active.values.all { it.kind == "high" })
        }
}
