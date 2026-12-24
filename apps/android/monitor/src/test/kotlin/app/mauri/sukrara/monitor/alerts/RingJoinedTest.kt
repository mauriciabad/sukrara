// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import app.mauri.sukrara.alerts.AlertGroup
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.Firing
import app.mauri.sukrara.alerts.Side
import app.mauri.sukrara.core.testing.SentLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** The runtime and [RingProof] together, as the app wires them, over a made-up shade and player: what is heard in the end. */
class RingJoinedTest {
    /** Every line logged here could go in a report (#312). */
    @get:Rule
    val sentLog = SentLog()

    private val rig = AlertRig()
    private val phone = FakeRingPhone()

    /** A post that Android takes too long for. */
    private class Slow : RuntimeException()

    /** The shade with [proof] behind it, as `AlertNotifier`. */
    private class Shade(
        private val inner: FakePresenter,
        private val proof: RingProof,
    ) : AlertPresenter by inner {
        /** The next post of an alert lands only after it was given up. */
        var slow = false

        override fun show(
            firing: Firing,
            settings: AlertSettings,
            silent: Boolean,
            who: String?,
            relaxedMin: Int,
            now: Long,
        ) {
            if (slow) throw Slow()
            if (!silent) proof.expect(firing.kind.group.wire, "channel", firing.kind, settings.rule(firing.kind).alarm)
            inner.show(firing, settings, silent, who, relaxedMin, now)
        }

        override fun showMuted(
            group: AlertGroup,
            side: Side,
            kind: AlertKind,
            until: Long,
            settings: AlertSettings,
            now: Long,
        ) {
            proof.stop(group.wire)
            inner.showMuted(group, side, kind, until, settings, now)
        }

        override fun clear(group: AlertGroup) {
            proof.stop(group.wire)
            inner.clear(group)
        }

        override suspend fun prove(due: List<DueRing>) = proof.prove(due)

        override fun answered(slot: String?) = proof.stop(slot)

        override fun landed() = proof.landed()

        override fun late(group: AlertGroup) {
            inner.log += "late ${group.wire}"
        }
    }

    /** Gives a [Slow] post up after 3 s; it lands [lands] ms later, and [then]. */
    private class Slowly(
        private val scope: CoroutineScope,
        private val shade: Shade,
        private val lands: Long,
        private val then: suspend () -> Unit,
    ) : AndroidCalls {
        override var stuck = false

        override suspend fun <T> run(
            late: () -> Unit,
            block: () -> T,
        ): T {
            if (stuck) throw AndroidHangs()
            try {
                return block()
            } catch (_: Slow) {
                delay(3_000)
                stuck = true
                scope.launch {
                    delay(lands)
                    shade.slow = false
                    block()
                    late()
                    stuck = false
                    then()
                }
                throw AndroidHangs()
            }
        }
    }

    private fun TestScope.proof() = RingProof(phone, clock = { currentTime })

    private val low get() = rig.wearerState(rig.reading(60))

    private fun later(min: Long) {
        rig.clock.instant = rig.clock.now().plusSeconds(min * 60)
    }

    @Test fun `a post that lands after it was given up doesn't cut Sukrara's ring short, and the next one is Android's again`() =
        runTest {
            val proof = proof()
            val shade = Shade(rig.presenter, proof)
            shade.slow = true
            val asked = mutableListOf<Boolean>()
            val calls =
                Slowly(this, shade, lands = 400) {
                    delay(200)
                    asked += proof.asked(AlertKind.LOW)
                }
            val runtime = rig.runtime(presenter = shade, calls = calls)
            runtime.onState(low)
            assertEquals(listOf("low"), phone.played.map { it.kind.wire })
            advanceUntilIdle()
            assertEquals("System UI asked, and got nothing", listOf(false), asked)
            assertTrue("Sukrara's goes on", phone.sounding)
            assertEquals(listOf("show low", "late level"), rig.presenter.log)
            later(1)
            launch {
                delay(300)
                asked += proof.asked(AlertKind.VERY_LOW)
            }
            runtime.onState(rig.wearerState(rig.reading(45)))
            assertEquals(listOf(false, true), asked)
            assertEquals("Android rang", 1, phone.played.size)
        }

    /** The next alert waits for its turn while Android still hangs, and Android returns in that second. */
    @Test fun `an alert that is posted just as Android returns has a sound of its own`() =
        runTest {
            val proof = proof()
            val shade = Shade(rig.presenter, proof)
            shade.slow = true
            // the first post is given up at 3 s and lands at 8
            val runtime = rig.runtime(presenter = shade, calls = Slowly(this, shade, lands = 5_000) {})
            runtime.onState(low)
            assertEquals(listOf("low"), phone.played.map { it.kind.wire })
            delay(7_500 - currentTime)
            later(1)
            rig.presenter.turn = 1_000
            var asked: Boolean? = null
            launch {
                delay(1_200)
                asked = proof.asked(AlertKind.VERY_LOW)
            }
            runtime.onState(rig.wearerState(rig.reading(45)))
            assertEquals("System UI asked, and got it", true, asked)
            assertEquals("Android rang", 1, phone.played.size)
            assertEquals("very_low: rang (volume unknown)", rig.said.last())
        }

    /** The answer waits for its turn while the ring is being proven, and the ring must not come first. */
    @Test fun `answered while Android's sound is still waited for, it never sounds`() =
        runTest {
            val answers =
                listOf<suspend (AlertRuntime, String) -> Unit>(
                    { r, _ -> r.mute("low", 30) },
                    { r, _ -> r.muteAll(30) },
                    { r, _ -> r.remindLess("low") },
                    { r, id ->
                        r.swiped("low", id)
                        r.acknowledge("low")
                        r.dismissed("low", id)
                    },
                )
            answers.forEachIndexed { i, answer ->
                val rig = AlertRig()
                val runtime = rig.runtime(presenter = Shade(rig.presenter, proof()))
                launch { runtime.onState(rig.wearerState(rig.reading(60))) }
                launch {
                    delay(500)
                    val rung = rig.presenter.posts.single()
                    answer(runtime, rung.id)
                }
                advanceUntilIdle()
                assertEquals("$i", emptyList<Any>(), phone.played)
            }
            // the swipe of an older notification leaves the ring alone, and so does what is said about the highs
            val runtime = rig.runtime(presenter = Shade(rig.presenter, proof()))
            launch { runtime.onState(low) }
            launch {
                delay(500)
                runtime.swiped("low", "older")
                runtime.mute("high", 30)
            }
            advanceUntilIdle()
            assertEquals(1, phone.played.size)
        }
}
