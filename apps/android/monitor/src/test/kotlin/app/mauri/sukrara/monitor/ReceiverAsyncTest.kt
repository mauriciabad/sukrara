// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** #361: a broadcast ends in Android's time whatever runs in it, and an alert on its way is heard all the same. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ReceiverAsyncTest {
    private val log = mutableListOf<String>()

    /** A check that reads for [readMs] and then rings, which takes [ringMs] and can't be cut off. */
    private suspend fun check(
        readMs: Long,
        ringMs: Long,
        now: () -> Long,
    ) {
        delay(readMs)
        withContext(NonCancellable) {
            delay(ringMs)
            log += "rang ${now()}"
        }
    }

    @Test fun `the service starts when the check's time is over, and the broadcast waits for the ring`() =
        runTest {
            runBroadcast("test", { log += "finished $currentTime" }) {
                afterAlertCheck({ check(5_900, 1_000) { currentTime } }) { log += "started $currentTime" }
            }.join()
            assertEquals(listOf("started 6000", "rang 6900", "finished 6900"), log)
        }

    @Test fun `a check that hangs before it decided is cut off, and the service starts`() =
        runTest {
            runBroadcast("test", { log += "finished $currentTime" }) {
                afterAlertCheck({ awaitCancellation() }) { log += "started $currentTime" }
            }.join()
            assertEquals(listOf("started 6000", "finished 6000"), log)
        }

    @Test fun `the broadcast ends in its time also when what can't be cut off takes longer`() =
        runTest {
            runBroadcast("test", { log += "finished $currentTime" }) {
                afterAlertCheck({ check(5_900, 20_000) { currentTime } }) {}
            }.join()
            assertEquals(listOf("finished 9000", "rang 25900"), log)
            assertTrue(RECEIVER_BUDGET_MS < 10_000)
        }

    @Test fun `a failure ends the broadcast and nothing else`() =
        runTest {
            runBroadcast("test", { log += "finished" }) { error("broken") }.join()
            assertEquals(listOf("finished"), log)
        }
}
