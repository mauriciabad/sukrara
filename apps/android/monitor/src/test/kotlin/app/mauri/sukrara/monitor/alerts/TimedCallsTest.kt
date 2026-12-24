// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch

/** #367: a call into Android has a time limit, and one that is stuck holds nobody else back. */
class TimedCallsTest {
    private val calls = TimedCalls(100)

    @Test fun `what returns in time returns its value or throws what it threw`() {
        assertEquals(7, runBlocking { calls.run { 7 } })
        assertNull(runBlocking { calls.run<Int?> { null } })
        assertThrows(SecurityException::class.java) { runBlocking { calls.run<Unit> { throw SecurityException("refused") } } }
        assertFalse(calls.stuck)
    }

    @Test fun `what doesn't return is given up, the next fails at once, and after it came back all is well`() {
        val hang = CountDownLatch(1)
        var late = 0
        assertThrows(AndroidHangs::class.java) { runBlocking { calls.run(late = { late++ }) { hang.await() } } }
        assertTrue(calls.stuck)
        val from = System.nanoTime()
        assertThrows(AndroidHangs::class.java) { runBlocking { calls.run { } } }
        assertEquals("other", runBlocking { calls.runOr("other") { "never" } })
        assertTrue("at once", System.nanoTime() - from < 80_000_000)
        hang.countDown()
        while (calls.stuck) Thread.sleep(5)
        assertEquals(1, late)
        assertEquals("works", runBlocking { calls.run { "works" } })
    }
}
