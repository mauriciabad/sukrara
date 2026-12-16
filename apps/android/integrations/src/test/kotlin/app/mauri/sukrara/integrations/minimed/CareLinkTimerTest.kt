// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.minimed

import app.mauri.sukrara.core.data.carelink.CareLinkPoll
import app.mauri.sukrara.core.model.wake.Wakes
import app.mauri.sukrara.core.testing.FakeClock
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

/**
 * The CareLink channel's timer on a phone that sleeps (#315): the coroutines' time ([TestScope]) is the CPU's uptime, the
 * [FakeClock] the wall's, and they part while the phone sleeps. MiniMed Mobile wakes it every 5 minutes for a few seconds.
 */
class CareLinkTimerTest {
    private val start = 1_800_000_000L
    private val clock = FakeClock(Instant.ofEpochSecond(start))
    private var alarm: Long? = null
    private val wakes = Wakes({ clock.now().toEpochMilli() }) { inMs -> alarm = inMs?.let { nowS() + it / 1000 } }
    private val timer = CareLinkTimer(clock, wakes)
    private val calls = mutableListOf<Long>()

    private fun nowS() = clock.now().epochSecond

    /** CareLink: each reading (on the 5-min grid) there 80 s later. */
    private fun newest() = (nowS() - 80 - start) / 300 * 300 + start

    /** The channel's loop, each call an answer at once ([outcome]). */
    private suspend fun loop(outcome: () -> CareLinkPoll.Outcome = { CareLinkPoll.Outcome.Ok }) {
        var before = 0L
        var margin = CareLinkPoll.MARGIN_S
        var failures = 0
        while (true) {
            timer.asking()
            calls += nowS()
            val o = outcome()
            failures = if (o == CareLinkPoll.Outcome.Ok) 0 else failures + 1
            val next = CareLinkPoll.after(o, nowS(), newest(), fresh = newest() > before, marginS = margin, failures = failures)
            before = newest()
            margin = next.marginS
            timer.asked(o, next.atS, heardS = newest() + 80)
            timer.await {}
        }
    }

    /** [seconds] with the phone awake: both clocks run. */
    private fun TestScope.awake(seconds: Int) =
        repeat(seconds) {
            clock.advance(Duration.ofSeconds(1))
            advanceTimeBy(1_000)
            runCurrent()
        }

    /** The phone asleep to [until], woken by its alarm ([alarms]) and by MiniMed's post at each reading + 65 s ([posts]). */
    private fun TestScope.sleep(
        until: Long,
        alarms: Boolean = true,
        posts: Boolean = true,
        awakeS: Int = 8,
    ) {
        var post = (nowS() - 65 - start) / 300 * 300 + start + 365
        while (nowS() < until) {
            val ring = alarm?.takeIf { alarms && it > nowS() } ?: Long.MAX_VALUE
            val at = minOf(post, ring, until)
            clock.instant = Instant.ofEpochSecond(maxOf(at, nowS()))
            if (at == ring) backgroundScope.launch { wakes.rang() }
            if (at == post) {
                if (posts) timer.news(post)
                post += 300
            }
            runCurrent()
            awake(awakeS)
        }
    }

    @Test
    fun `a sleeping phone asks every 5 minutes, right after MiniMed's upload`() =
        runTest {
            backgroundScope.launch { loop() }
            runCurrent()
            awake(90)
            calls.clear()
            sleep(start + 2 * 3600)
            val gaps = calls.zipWithNext { a, b -> b - a }
            assertTrue("$gaps", gaps.all { it in 290..310 })
            assertTrue("no more than the 12 calls an hour of a phone awake: ${calls.size}", calls.size <= 24)
            // each call 15 s after the post (80 s after the reading): CareLink has it by then
            assertTrue(calls.all { (it - start) % 300 in 80..95 })
        }

    @Test
    fun `without the notification the alarm alone keeps the 5 minutes`() =
        runTest {
            backgroundScope.launch { loop() }
            runCurrent()
            awake(90)
            calls.clear()
            sleep(start + 2 * 3600, posts = false)
            assertTrue("${calls.zipWithNext { a, b -> b - a }}", calls.zipWithNext { a, b -> b - a }.all { it in 290..310 })
        }

    @Test
    fun `with neither, the wait ends at the first moment awake past its time, not after 5 minutes awake`() =
        runTest {
            backgroundScope.launch { loop() }
            runCurrent()
            awake(90)
            calls.clear()
            sleep(start + 2 * 3600, alarms = false, posts = false, awakeS = 31)
            assertTrue("${calls.zipWithNext { a, b -> b - a }}", calls.zipWithNext { a, b -> b - a }.all { it <= 610 })
        }

    @Test
    fun `a change asks at once and once more, six an hour at most`() =
        runTest {
            backgroundScope.launch { loop() }
            runCurrent()
            awake(100)
            assertEquals(1, calls.size)
            // the pause 100 s in: CareLink's status is older, so it is asked twice before the next timed call
            timer.changed(nowS())
            awake(100)
            assertEquals(listOf(start, start + 115, start + 175), calls)
            // a picture that flickers every 20 s
            val before = calls.size
            repeat(90) {
                timer.changed(nowS())
                awake(20)
            }
            assertTrue("${calls.size - before} calls in 30 min", calls.size - before <= 6 + 2 * CareLinkPoll.NEWS_CHANGES_H)
        }

    @Test
    fun `CareLink asking to wait is never asked sooner, whatever comes`() =
        runTest {
            backgroundScope.launch { loop { CareLinkPoll.Outcome.RateLimited } }
            runCurrent()
            awake(60)
            timer.news(nowS())
            timer.changed(nowS())
            timer.ask()
            awake(500)
            assertEquals(1, calls.size)
            awake(60)
            assertEquals(2, calls.size)
        }

    @Test
    fun `a channel started again inside a 429's wait waits it out, a new sign-in ends it`() =
        runTest {
            val first = backgroundScope.launch { loop { CareLinkPoll.Outcome.RateLimited } }
            runCurrent()
            first.cancel()
            timer.stop()
            var started = 0L
            backgroundScope.launch {
                timer.held()
                started = nowS()
            }
            awake(120)
            assertEquals(0L, started)
            assertEquals(start + CareLinkPoll.RATE_LIMITED_MIN_S, alarm)
            awake(490)
            assertEquals(start + CareLinkPoll.RATE_LIMITED_MIN_S, started)
            timer.asking()
            timer.asked(CareLinkPoll.Outcome.RateLimited, nowS() + 600, null)
            var again = false
            backgroundScope.launch {
                timer.held()
                again = true
            }
            runCurrent()
            assertEquals(false, again)
            timer.release()
            runCurrent()
            assertEquals(true, again)
        }

    @Test
    fun `stopping leaves no alarm`() =
        runTest {
            val job = backgroundScope.launch { loop() }
            runCurrent()
            assertTrue(alarm != null)
            job.cancel()
            timer.stop()
            assertNull(alarm)
            delay(1)
        }
}
