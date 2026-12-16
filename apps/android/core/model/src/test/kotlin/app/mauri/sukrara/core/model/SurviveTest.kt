// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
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
}
