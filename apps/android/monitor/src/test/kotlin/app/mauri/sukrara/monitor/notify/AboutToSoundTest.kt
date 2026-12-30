// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.notify

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.coroutines.EmptyCoroutineContext

/** What gives way to a sound of Sukrara's (the treatment form's microphone, #200): from when, and for how long. */
@OptIn(ExperimentalCoroutinesApi::class)
class AboutToSoundTest {
    @Test fun `it holds from the start of a ring until Android has decided about its sound`() =
        runTest {
            val ahead = AboutToSound({ currentTime }, EmptyCoroutineContext)
            val said = mutableListOf<Pair<Boolean, Long>>()
            backgroundScope.launch { ahead.now.collect { said += it to currentTime } }
            runCurrent()
            advanceTimeBy(1_000)
            ahead.begins()
            runCurrent()
            advanceTimeBy(2_000)
            // the other alert of that moment
            ahead.begins()
            advanceTimeBy(60_000)
            // it repeats
            ahead.begins()
            advanceTimeBy(60_000)
            val decided = AboutToSound.DECIDED_MS
            assertEquals(
                listOf(false to 0L, true to 1_000L, false to 3_000 + decided, true to 63_000L, false to 63_000 + decided),
                said,
            )
        }

    @Test fun `one who looks and never comes back keeps it from nobody else`() =
        runTest {
            val ahead = AboutToSound({ currentTime }, EmptyCoroutineContext)
            backgroundScope.launch { ahead.now.collect { awaitCancellation() } }
            runCurrent()
            val said = mutableListOf<Boolean>()
            backgroundScope.launch { ahead.now.collect { said += it } }
            runCurrent()
            ahead.begins()
            runCurrent()
            assertEquals(listOf(false, true), said)
        }

    @Test fun `nothing that goes wrong here reaches the ring`() = AboutToSound({ error("no clock") }).begins()

    /** Also who looks "right here", as a screen on the main thread does: a ring said on that thread is done before that one looks. */
    @Test fun `the ring goes on while the one who looks hangs`() {
        val ahead = AboutToSound({ 0 })
        val looks = CountDownLatch(1)
        val hangs = CountDownLatch(1)
        val scope = CoroutineScope(Dispatchers.Unconfined)
        scope.launch {
            ahead.now.collect {
                if (it) {
                    looks.countDown()
                    hangs.await()
                }
            }
        }
        val ring = thread(isDaemon = true) { ahead.begins() }
        ring.join(5_000)
        assertFalse("the ring goes on", ring.isAlive)
        assertTrue("it was told", looks.await(20, TimeUnit.SECONDS))
        hangs.countDown()
        scope.cancel()
    }
}
