// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.wake

import app.mauri.sukrara.core.testing.SleepingPhone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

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

    /**
     * The alarm rings in the very moment it is set (CI, 2026-12-16: a ring between the alarm and the count of the wait returned at
     * once and took the round's alarm away): it holds the phone until the round it started is over.
     */
    @Test
    fun `an alarm that rings as it is set waits for its round`() =
        runTest(UnconfinedTestDispatcher()) {
            var nowMs = 0L
            var alarm: Long? = null
            var rounds = 0
            var over: Int? = null
            lateinit var wakes: Wakes
            wakes =
                Wakes({ nowMs }) { inMs ->
                    alarm = inMs
                    if (rounds == 1 && inMs == 60_000L) {
                        nowMs += inMs
                        backgroundScope.launch {
                            wakes.rang()
                            over = rounds
                        }
                    }
                }
            val timer = wakes.timer()
            backgroundScope.launch {
                timer.running {
                    while (true) {
                        delay(500)
                        rounds++
                        timer.await(60)
                    }
                }
            }
            advanceTimeBy(700)
            assertEquals("the round is running: guarded, not over", Wakes.GUARD_MS to null, alarm to over)
            advanceTimeBy(1_300)
            assertEquals("over with its round, the next alarm set", 60_000L to 2, alarm to over)
        }

    /**
     * The loop went on by itself just before the alarm rang (#332): nothing is due any more, and the phone is held until the
     * round already running is over and the next alarm set.
     */
    @Test
    fun `an alarm that rings just after the round started waits for that round`() =
        runTest {
            var nowMs = 0L
            var alarm: Long? = null
            val wakes = Wakes({ nowMs }) { alarm = it }
            val timer = wakes.timer()
            var rounds = 0
            backgroundScope.launch {
                timer.running {
                    while (true) {
                        rounds++
                        delay(500)
                        timer.await(60)
                    }
                }
            }
            advanceTimeBy(600)
            assertEquals(1 to 60_000L, rounds to alarm)
            // the loop sees its time has come before the alarm does
            nowMs += 60_000
            advanceTimeBy(30_000)
            assertEquals("the round runs, guarded", 2 to Wakes.GUARD_MS, rounds to alarm)
            var woke: Boolean? = null
            backgroundScope.launch { woke = wakes.rang() }
            runCurrent()
            assertEquals("held while it runs, the guard still set", null to Wakes.GUARD_MS, woke to alarm)
            advanceTimeBy(600)
            assertEquals("over with it, the next alarm set, no round more", Triple(true, 2, 60_000L), Triple(woke, rounds, alarm))
        }

    /** A round that never ends holds the phone until its guard, whose alarm stays set and starts it again. */
    @Test
    fun `a running round that never ends is waited for until its guard, never without an alarm`() =
        runTest {
            var nowMs = 0L
            var alarm: Long? = null
            val wakes = Wakes({ nowMs }) { alarm = it }
            var pokes = 0
            val slot = wakes.loopSlot { pokes++ }
            slot.started()
            nowMs += 20_000
            var woke: Boolean? = null
            backgroundScope.launch { woke = wakes.rang() }
            advanceTimeBy(Wakes.GUARD_MS - 20_000 - 1)
            assertEquals(null to Wakes.GUARD_MS - 20_000, woke to alarm)
            advanceTimeBy(2)
            assertEquals("let go, the guard's alarm still set", true to Wakes.GUARD_MS - 20_000, woke to alarm)
            nowMs += Wakes.GUARD_MS - 20_000
            val again = backgroundScope.launch { wakes.rang() }
            runCurrent()
            assertEquals("the guard's alarm starts it again, guarded again", 1 to Wakes.GUARD_MS, pokes to alarm)
            again.cancel()
        }

    /**
     * The alarm rings the moment it is set, on another thread than the loop's, thousands of times (CI, 2026-12-16: a ring
     * between the alarm and the count of the wait returned at once): it always holds the phone until the round it started is over
     * and the next alarm is set.
     */
    @Test
    fun `an alarm that rings as it is set waits for its round, on real threads`() =
        runBlocking {
            val nowMs = AtomicLong(0)
            val alarm = AtomicReference<Long?>(null)
            val rounds = AtomicInteger(0)
            val wakes = Wakes(nowMs::get) { alarm.set(it) }
            val timer = wakes.timer()
            val loop =
                launch(Dispatchers.Default) {
                    timer.running {
                        while (true) {
                            rounds.incrementAndGet()
                            timer.await(60)
                        }
                    }
                }
            withContext(Dispatchers.IO) {
                while (alarm.get() != 60_000L) Thread.onSpinWait()
                repeat(5_000) { i ->
                    val before = rounds.get()
                    nowMs.addAndGet(60_000)
                    withTimeout(10_000) { wakes.rang() }
                    assertEquals("ring $i: its round ran", before + 1, rounds.get())
                    assertEquals("ring $i: the next alarm is set", 60_000L, alarm.get())
                }
            }
            loop.cancel()
        }
}
