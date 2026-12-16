// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.wake

import app.mauri.sukrara.core.testing.SleepingPhone
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Loops that wait between calls, on a phone that sleeps ([SleepingPhone]): when they ask, and how often they wake it. */
class WakesTest {
    private val calls = mutableListOf<Long>()

    /** A source asked every [planS] awake, left until [asleepS] asleep; a call takes [takesMs]. */
    private fun TestScope.source(
        phone: SleepingPhone,
        planS: Long,
        asleepS: Long? = planS,
        calls: MutableList<Long> = this@WakesTest.calls,
        takesMs: Long = 500,
        held: () -> Boolean = { false },
    ): WakeTimer {
        val timer = phone.wakes.timer()
        backgroundScope.launch {
            timer.running {
                while (true) {
                    calls += phone.nowS
                    delay(takesMs)
                    timer.await(planS, asleepS, held)
                }
            }
        }
        runCurrent()
        return timer
    }

    private fun gaps() = calls.zipWithNext { a, b -> b - a }

    @Test
    fun `a sleeping phone asks on time, where the uptime alone asked 10 times later`() =
        runTest {
            val phone = SleepingPhone(this)
            source(phone, 60, 300)
            phone.awake(5)
            phone.sleep(3600)
            assertTrue("${gaps()}", gaps().all { it in 299..304 })
            assertTrue("${phone.rings}", phone.rings.size in 11..12)

            // the same loop on a delay, the phone awake 3 s every 5 min for something else: what it was before
            val before = mutableListOf<Long>()
            val old = SleepingPhone(this)
            backgroundScope.launch {
                while (true) {
                    before += old.nowS
                    delay(60_000)
                }
            }
            old.awake(5)
            old.sleep(6 * 3600, everyS = 300)
            assertTrue("$before", before.zipWithNext { a, b -> b - a }.all { it >= 5000 })
        }

    @Test
    fun `awake, it asks as planned and nothing is woken`() =
        runTest {
            val phone = SleepingPhone(this)
            source(phone, 60, 300)
            phone.awake(600)
            assertTrue("${gaps()}", gaps().all { it in 60..62 })
            assertEquals(0, phone.rings.size)
        }

    @Test
    fun `two sources share one wake-up, also when they started apart`() =
        runTest {
            val phone = SleepingPhone(this)
            val pump = mutableListOf<Long>()
            source(phone, 60, 300)
            phone.awake(40)
            source(phone, 120, 300, pump)
            phone.awake(5)
            phone.sleep(3600)
            assertTrue("${phone.rings}", phone.rings.size <= 13)
            assertTrue(pump.size in 12..14)
        }

    @Test
    fun `refused exact alarms, it asks at the next moment awake past its time`() =
        runTest {
            val phone = SleepingPhone(this)
            source(phone, 60, 300)
            phone.awake(5)
            phone.sleep(2 * 3600, alarms = false, everyS = 300, awakeS = 31)
            assertTrue("${gaps()}", gaps().drop(1).all { it <= 340 })
        }

    @Test
    fun `a call the sleep cut short gets the phone awake again, and the next ones are on time`() =
        runTest {
            val phone = SleepingPhone(this)
            // 8 s a call, 3 s awake a wake-up
            source(phone, 60, 300, takesMs = 8_000)
            phone.awake(1)
            phone.sleep(3600)
            assertTrue("${gaps()}", gaps().all { it <= 300 + 3 * Wakes.GUARD_MS / 1000 })
        }

    @Test
    fun `a kick asks at once unless held, and one while the loop asks counts after it`() =
        runTest {
            val phone = SleepingPhone(this)
            var held = false
            val timer = source(phone, 600, held = { held })
            phone.awake(5)
            timer.kick()
            phone.awake(2)
            assertEquals(2, calls.size)
            held = true
            timer.kick()
            phone.awake(2)
            assertEquals(2, calls.size)
        }

    @Test
    fun `a loop that ended wakes nothing`() =
        runTest {
            val phone = SleepingPhone(this)
            val timer = phone.wakes.timer()
            val job = backgroundScope.launch { timer.running { while (true) timer.await(60) } }
            runCurrent()
            job.cancel()
            runCurrent()
            phone.sleep(3600)
            assertEquals(0, phone.rings.size)
        }

    @Test
    fun `a wake-up of its own rings once`() =
        runTest {
            val phone = SleepingPhone(this)
            var rang = 0
            phone.wakes.slot { rang++ }.plan(420_000)
            phone.sleep(3600)
            assertEquals(1, rang)
            assertEquals(listOf(420L), phone.rings)
        }
}
