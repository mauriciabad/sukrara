// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class SurviveTest {
    private val noted = mutableListOf<String>()

    @Before
    fun note() {
        Survived.note = { what, e -> noted += "$what: ${e.javaClass.simpleName}" }
    }

    @After
    fun forget() {
        Survived.note = { _, _ -> }
    }

    @Test
    fun `kept work starts again after any failure, slower each time`() =
        runTest {
            var runs = 0
            val job =
                backgroundScope.keep("store") {
                    runs++
                    if (runs == 1) throw IOException()
                    if (runs == 2) throw OutOfMemoryError()
                    if (runs == 3) withTimeout(1) { awaitCancellation() }
                    awaitCancellation()
                }
            runCurrent()
            assertEquals(1, runs)
            advanceTimeBy(2_001)
            assertEquals(2, runs)
            advanceTimeBy(3_000)
            assertEquals("the second wait is longer", 2, runs)
            advanceTimeBy(60_000)
            assertEquals(4, runs)
            assertTrue(job.isActive)
            assertEquals(3, noted.size)
            job.cancelAndJoin()
            advanceTimeBy(600_000)
            assertEquals("cancelled: over", 4, runs)
        }

    @Test
    fun `kept work that ends is done`() =
        runTest {
            val job = backgroundScope.keep("once") { }
            runCurrent()
            assertFalse(job.isActive)
            assertEquals(emptyList<String>(), noted)
        }

    @Test
    fun `a stored flow never fails its collectors`() =
        runTest {
            var reads = 0
            val stored =
                flow {
                    when (++reads) {
                        1 -> {
                            throw IOException()
                        }

                        2 -> {
                            emit(7)
                            throw IOException()
                        }

                        else -> {
                            emit(8)
                        }
                    }
                }
            // the fallback only until a value came: a later failure keeps the last one shown
            assertEquals(listOf(0, 7, 8), stored.keptReading("store") { 0 }.take(3).toList())
            assertEquals(2, noted.size)
        }

    @Test
    fun `vital work that keeps failing is told, until it works again`() =
        runTest {
            var broken = true
            val job =
                backgroundScope.keep("glucose hub", vital = true) {
                    if (broken) throw IOException()
                    awaitCancellation()
                }
            runCurrent()
            advanceTimeBy(2_500)
            assertEquals("twice may pass by itself", emptySet<String>(), Struggling.now.value)
            advanceTimeBy(10_000)
            assertEquals(setOf("glucose hub"), Struggling.now.value)
            broken = false
            advanceTimeBy(31_000)
            assertEquals("started, not proven yet", setOf("glucose hub"), Struggling.now.value)
            advanceTimeBy(61_000)
            assertEquals(emptySet<String>(), Struggling.now.value)
            assertTrue(job.isActive)
        }

    @Test
    fun `work that ended or was cancelled is no longer told`() =
        runTest {
            val job = backgroundScope.keep("sharing", vital = true) { throw IOException() }
            advanceTimeBy(60_000)
            assertEquals(setOf("sharing"), Struggling.now.value)
            job.cancelAndJoin()
            assertEquals(emptySet<String>(), Struggling.now.value)
        }

    @Test
    fun `other work that keeps failing is only noted`() =
        runTest {
            val job = backgroundScope.keep("tidepool") { throw IOException() }
            advanceTimeBy(120_000)
            assertEquals(emptySet<String>(), Struggling.now.value)
            assertTrue(noted.size > 4)
            job.cancelAndJoin()
        }

    /**
     * A test worker ran at a full core for half an hour and the restarting work was the first suspect (#315; it was
     * Robolectric). Whatever the work fails with, at once and for good, and whatever pause it was given: an hour of it is
     * some hundred tries at most, and none once it was cancelled.
     */
    @Test
    fun `work that fails at once never spins`() =
        runTest {
            val failures = listOf({ error("no") }, { throw OutOfMemoryError() }, { throw CancellationException("from inside") })
            for (fail in failures) {
                for (vital in listOf(true, false)) {
                    for (pause in listOf(null, Duration.ZERO)) {
                        var tries = 0
                        val work: suspend CoroutineScope.() -> Unit = {
                            // a spin stops here, so the count below says so instead of the test hanging
                            if (++tries > 10_000) awaitCancellation()
                            fail()
                        }
                        val job =
                            if (pause == null) {
                                backgroundScope.keep("busy", vital = vital, block = work)
                            } else {
                                backgroundScope.keep("busy", vital = vital, first = pause, most = 30.seconds, block = work)
                            }
                        advanceTimeBy(1.hours)
                        assertTrue("$tries tries in an hour", tries in 2..130)
                        job.cancel()
                        val then = tries
                        advanceTimeBy(1.hours)
                        assertEquals("cancelled: over", then, tries)
                    }
                }
            }
        }

    @Test
    fun `a stored flow that fails at once never spins`() =
        runTest {
            for (pause in listOf(15.seconds, Duration.ZERO)) {
                var reads = 0
                val job =
                    backgroundScope.launch {
                        flow<Int> {
                            if (++reads > 10_000) awaitCancellation()
                            error("no")
                        }.keptReading("busy", every = pause) { 0 }.collect {}
                    }
                advanceTimeBy(1.minutes)
                assertTrue("$reads reads in a minute", reads in 2..61)
                job.cancel()
                val then = reads
                advanceTimeBy(1.hours)
                assertEquals(then, reads)
            }
        }
}
