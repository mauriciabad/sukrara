// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import app.mauri.sukrara.alerts.AlertKind
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The bench's three failures of 24 December (#372) with the times of its logs: an emulator on Android Auto, on a very busy Mac.
 * Before, the first two alerts were silent and the third sounded twice, cut off both times.
 */
class SlowRingTest {
    /** Its player sounds [comes] ms after it is asked for (null: it can't), at [speed], for [length] ms of sound. */
    private class Slow(
        private val scope: TestScope,
        val comes: Long?,
        val speed: Double,
        val length: Long,
    ) : RingPhone by FakeRingPhone() {
        private var from: Long? = null
        private var plays: Job? = null

        /** How much of each player's sound came out (ms). */
        val out = mutableListOf<Long>()

        /** What was heard after [RingProof.prove] had said nobody. */
        val late = mutableListOf<DueRing>()

        private fun real(sound: Long) = (sound / speed).toLong()

        override fun silencer() = Silencer.CAR

        override fun play(
            ring: RingFacts,
            sound: Boolean,
            vibrate: Boolean,
            inCall: Boolean,
            now: (OwnRing) -> Unit,
        ) {
            stop("the next ring")
            if (comes == null) return now(OwnRing.NONE)
            from = scope.currentTime + comes
            plays =
                scope.launch {
                    val enough = minOf(RingProof.ENOUGH_MS, length)
                    delay(comes + real(enough))
                    now(OwnRing.HEARD)
                    delay(real(length - enough))
                    now(OwnRing.ENDED)
                }
        }

        override fun stop(by: String) {
            from?.let { out += ((scope.currentTime - it) * speed).toLong().coerceIn(0, length) }
            from = null
            plays?.cancel()
        }

        /** Rings [kind], and again a minute later if nobody heard it, as the runtime does; then it plays to its end. */
        suspend fun ring(kind: AlertKind): Rang {
            val proof = RingProof(this, clock = { scope.currentTime }, later = { ring, _ -> late += ring })
            val due = DueRing("level", kind, alarm = true)

            suspend fun once(): Rang {
                proof.expect(due.slot, "channel", kind, alarm = true)
                return proof.prove(listOf(due)).single()
            }
            val rang = once()
            delay(60_000)
            if (rang.by == Rang.By.NOBODY && late.isEmpty()) once()
            delay(60_000)
            stop("the end of the test")
            return rang
        }
    }

    @Test fun `very low, its player starts after 3,95 s and sounds 1,2 s later - heard once, to its end`() =
        runTest {
            val phone = Slow(this, comes = 3_950 + 1_200, speed = 1.0, length = 4_600)
            assertEquals("not yet", Rang.By.NOBODY, phone.ring(AlertKind.VERY_LOW).by)
            assertEquals(listOf(4_600L), phone.out)
            assertEquals("said once it was", listOf(AlertKind.VERY_LOW), phone.late.map { it.kind })
        }

    @Test fun `low, its player starts after 2,06 s and sounds 2,8 s later - heard once, to its end`() =
        runTest {
            val phone = Slow(this, comes = 2_060 + 2_800, speed = 1.0, length = 1_300)
            assertEquals(Rang.By.NOBODY, phone.ring(AlertKind.LOW).by)
            assertEquals(listOf(1_300L), phone.out)
            assertEquals(1, phone.late.size)
        }

    @Test fun `no data, its sound comes out at 40 percent of its speed - heard once, to its end`() =
        runTest {
            val phone = Slow(this, comes = 2_000, speed = 0.4, length = 1_900)
            val rang = phone.ring(AlertKind.NO_DATA)
            assertEquals(listOf(1_900L), phone.out)
            assertTrue(rang.words, rang.by == Rang.By.SUKRARA || phone.late.isNotEmpty())
        }

    @Test fun `half a minute late it is still heard once, and never twice however slowly it comes`() =
        runTest {
            for (comes in 0L..45_000L step 1_500) {
                for (speed in listOf(1.0, 0.4, 0.2)) {
                    val phone = Slow(this, comes, speed, length = 1_900)
                    val rang = phone.ring(AlertKind.LOW)
                    assertEquals("after $comes ms at $speed", listOf(1_900L), phone.out)
                    assertEquals("after $comes ms at $speed", rang.by == Rang.By.NOBODY, phone.late.isNotEmpty())
                }
            }
        }

    @Test fun `one that can't sound is tried again, and never said to have rung`() =
        runTest {
            val phone = Slow(this, comes = null, speed = 1.0, length = 1_900)
            assertEquals(Rang.By.NOBODY, phone.ring(AlertKind.LOW).by)
            assertEquals(emptyList<Long>(), phone.out)
            assertFalse(phone.late.isNotEmpty())
        }
}
