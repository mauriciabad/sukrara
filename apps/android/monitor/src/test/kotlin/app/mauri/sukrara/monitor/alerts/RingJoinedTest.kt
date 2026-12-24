// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import app.mauri.sukrara.alerts.AlertEvent
import app.mauri.sukrara.alerts.AlertGroup
import app.mauri.sukrara.alerts.AlertInput
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.Firing
import app.mauri.sukrara.alerts.Side
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.testing.SentLog
import app.mauri.sukrara.core.testing.trended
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

    /** A tap takes Android's notification away and its sound with it; Sukrara's own sound hangs on no notification. */
    @Test fun `whatever answers an alert stops Sukrara's own sound at once`() =
        runTest {
            fun answer(
                name: String,
                how: suspend (AlertRuntime, String) -> Unit,
            ) = name to how
            val answers =
                listOf(
                    answer("the app opened, or a tap that opens it") { r, _ -> r.acknowledge() },
                    answer("Treatment, or the lengths of Mute") { r, _ -> r.acknowledge("low") },
                    answer("a length of Mute, here or on the watch") { r, _ -> r.mute("low", 30) },
                    answer("a length that is none") { r, _ -> r.reshow("low") },
                    answer("Mute all") { r, _ -> r.muteAll(30) },
                    answer("Unmute all") { r, _ -> r.unmuteAll() },
                    answer("Remind less") { r, _ -> r.remindLess("low") },
                    answer("Remind as usual") { r, _ -> r.remindAsUsual("low") },
                    answer("Unmute") { r, _ -> r.unmute("low") },
                    answer("a swipe") { r, id -> r.swipe("low", id) },
                )
            val others =
                listOf(
                    answer("a swipe of an older one") { r, _ -> r.swipe("low", "older") },
                    answer("the highs' Mute") { r, _ -> r.mute("high", 30) },
                    answer("the highs' lengths") { r, _ -> r.acknowledge("high") },
                )
            for ((name, answer) in answers + others) {
                val rig = AlertRig()
                val runtime = rig.runtime(presenter = Shade(rig.presenter, proof()))
                phone.played.clear()
                runtime.onState(rig.wearerState(rig.reading(60)))
                assertEquals(name, 1, phone.played.size)
                assertTrue(name, phone.sounding)
                val rung = rig.presenter.posts.last()
                answer(runtime, rung.id)
                assertEquals(name, others.any { it.first == name }, phone.sounding)
                assertEquals(name, 1, phone.played.size)
                phone.stop("the next answer")
            }
        }

    /** What the swipe's broadcast does (`AlertActionReceiver`). */
    private suspend fun AlertRuntime.swipe(
        kind: String,
        id: String,
    ) {
        swiped(kind, id)
        acknowledge(kind, swipe = true)
        dismissed(kind, id)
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
                        r.swipe("low", id)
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

    /** A runtime whose own sounds need longer than anybody waits, wired as in the app. */
    private class SlowPlayer(
        scope: TestScope,
        val rig: AlertRig,
        val phone: FakeRingPhone,
        shade: (RingProof) -> AlertPresenter,
    ) {
        private lateinit var runtime: AlertRuntime
        val proof =
            RingProof(phone, clock = { scope.currentTime }, later = { ring, how -> scope.launch { runtime.heardLate(ring, how) } })
        private val made = rig.runtime(presenter = shade(proof)).also { runtime = it }

        /** [s] seconds later, on the phone's clock too. */
        suspend fun wait(s: Long) {
            delay(s * 1_000)
            rig.clock.instant = rig.clock.now().plusSeconds(s)
        }

        fun runtime() = made
    }

    private fun TestScope.slow() =
        SlowPlayer(this, rig, phone) { Shade(rig.presenter, it) }.also {
            phone.silencer = Silencer.CAR
            phone.comesOut = { false }
        }

    /** The bench, 24 December: a sound that came out was counted as failed, and would have rung a minute later again. */
    @Test fun `a sound that comes out late has rung, and doesn't ring again`() =
        runTest {
            val slow = slow()
            slow.runtime().onState(low)
            val minute = rig.clock.now().epochSecond + 60
            assertEquals("still due, should it never come", minute, rig.alarm.at)
            assertTrue(rig.published.failedSteps.isNotEmpty())
            slow.wait(4)
            phone.says(OwnRing.HEARD)
            advanceUntilIdle()
            assertEquals("low: rang late, with Sukrara's own player", rig.said.last())
            assertTrue(rig.published.failedSteps.isEmpty())
            assertTrue("no minute's alarm any more", rig.alarm.at!! > minute)
            for (i in 1..3) {
                slow.wait(60)
                slow.runtime().tick()
            }
            assertEquals(1, phone.played.size)
            // nor in the next process
            rig.runtime(presenter = Shade(rig.presenter, slow.proof)).tick()
            assertEquals(1, phone.played.size)
        }

    @Test fun `a new reading or the next try never cuts off a sound on its way, and one that never comes rings again`() =
        runTest {
            val slow = slow()
            slow.runtime().onState(low)
            slow.wait(15)
            slow.runtime().onState(rig.wearerState(rig.reading(59)))
            assertEquals(1, phone.played.size)
            assertEquals(emptyList<String>(), phone.stops)
            slow.wait(60)
            phone.comesOut = { true }
            slow.runtime().tick()
            assertEquals(2, phone.played.size)
            slow.wait(60)
            slow.runtime().tick()
            assertEquals("heard", 2, phone.played.size)
        }

    @Test fun `an answer while the sound is on its way ends it for good`() =
        runTest {
            val slow = slow()
            slow.runtime().onState(low)
            slow.runtime().acknowledge("low")
            assertEquals(false, phone.sounding)
            phone.says(OwnRing.HEARD)
            advanceUntilIdle()
            slow.wait(60)
            slow.runtime().tick()
            assertEquals(1, phone.played.size)
            assertTrue(rig.said.none { "rang late" in it })
        }

    /** *Falling fast* on, at notification volume; what a source says that has run since the start of the test, falling 3 mg/dL a minute. */
    private suspend fun fallingFast(): (Int) -> GlucoseState {
        val s = AlertSettings()
        rig.store.setSettings(s.withRule(AlertKind.FALLING_FAST, s.rule(AlertKind.FALLING_FAST).copy(on = true, alarm = false)))
        val start = rig.clock.now()
        return { mgdl ->
            rig.wearerState(Reading(rig.clock.now(), mgdl, -3.0, SourceId.Libre3).trended()).copy(monitoringStartedAt = start)
        }
    }

    @Test fun `a very low sounds itself as a milder alert that nobody heard is tried again`() =
        runTest {
            val falls = fallingFast()
            val slow = slow()
            slow.runtime().onState(falls(100))
            assertEquals(listOf("falling_fast"), phone.played.map { it.kind.wire })
            slow.wait(15)
            phone.comesOut = { true }
            rig.presenter.log.clear()
            slow.runtime().onState(falls(50))
            assertEquals(listOf("falling_fast", "very_low"), phone.played.map { it.kind.wire })
            assertEquals("the first is the one that Android plays", listOf("show very_low", "show falling_fast"), rig.presenter.log)
            for (i in 1..3) {
                slow.wait(60)
                slow.runtime().tick()
            }
            assertEquals("one sound with the very low", 2, phone.played.size)
        }

    @Test fun `the late sound of two alerts of one reading is both of theirs, and neither rings a minute later`() =
        runTest {
            val falls = fallingFast()
            val slow = slow()
            slow.runtime().onState(falls(62))
            assertEquals(listOf("low"), phone.played.map { it.kind.wire })
            slow.wait(2)
            phone.says(OwnRing.HEARD)
            advanceUntilIdle()
            val said = setOf("low: rang late, with Sukrara's own player", "falling_fast: shown, one sound with the other alert")
            assertEquals(said, rig.said.takeLast(2).toSet())
            for (i in 1..3) {
                slow.wait(60)
                slow.runtime().tick()
            }
            assertEquals(1, phone.played.size)
        }

    /** #39: it shows again without sound here, and Sukrara's own sound hangs on no notification. */
    @Test fun `the wearer's answer stops a sound on its way on the follower's phone`() =
        runTest {
            val slow = slow()
            val runtime = slow.runtime()
            runtime.onState(rig.followerState(rig.reading(45)))

            suspend fun wearer(state: AlertEvent.State) {
                val now = rig.clock.now().epochSecond
                val event = AlertEvent(id = "a", k = AlertKind.VERY_LOW, state = state, at = now, t = now, sgv = 45, th = 55.0, esc = 5)
                runtime.process(AlertInput.Remote(event))
            }
            wearer(AlertEvent.State.FIRE)
            assertTrue(phone.sounding)
            slow.wait(3)
            wearer(AlertEvent.State.ANSWERED)
            assertEquals(false, phone.sounding)
            phone.says(OwnRing.HEARD)
            advanceUntilIdle()
            assertTrue(rig.said.none { "rang late" in it })
        }

    /** The word of the low's late sound comes as the very low that nobody heard has taken its place. */
    @Test fun `a late sound counts for its own alert only`() =
        runTest {
            val slow = slow()
            slow.runtime().onState(low)
            slow.wait(60)
            slow.runtime().onState(rig.wearerState(rig.reading(45)))
            assertEquals(listOf("low", "very_low"), phone.played.map { it.kind.wire })
            slow.runtime().heardLate(DueRing(AlertGroup.LEVEL.wire, AlertKind.LOW, alarm = true), "rang late")
            assertEquals("the very low is still due", rig.clock.now().epochSecond + 60, rig.alarm.at)
            slow.wait(60)
            phone.comesOut = { true }
            slow.runtime().tick()
            assertEquals(listOf("low", "very_low", "very_low"), phone.played.map { it.kind.wire })
        }
}
