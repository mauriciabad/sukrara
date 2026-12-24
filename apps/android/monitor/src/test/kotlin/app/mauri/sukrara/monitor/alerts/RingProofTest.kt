// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.monitor.alerts.Rang.By
import app.mauri.sukrara.monitor.notify.SoundGap
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch

/** A phone for [RingProof]: what the person chose, what Android would say, and every sound of Sukrara's own player. */
class FakeRingPhone : RingPhone {
    var chosen: (AlertKind, Boolean) -> RingFacts = { kind, alarm -> RingFacts(kind, alarm, usage = if (alarm) 4 else 10) }
    var silencer: Silencer? = null
    var sounds = 0

    /** Whether a sound starts: it vibrates all the same. */
    var works = true
    var audible = true

    /** What happens while Sukrara's player starts. */
    var starting: () -> Unit = {}

    data class Own(
        val kind: AlertKind,
        val sound: Boolean,
        val vibrate: Boolean,
        val inCall: Boolean,
    )

    val played = mutableListOf<Own>()
    var vibrating = false

    /** The last [play] is over by itself, whatever there was of it. */
    var over: () -> Unit = {}

    /** The ring that plays now ends by itself: it was heard. */
    var heard: (() -> Unit)? = null
    val sounding get() = heard != null

    var woken = 0

    override fun awake() {
        woken++
    }

    override fun facts(
        channelId: String,
        kind: AlertKind,
        alarm: Boolean,
    ) = chosen(kind, alarm)

    override fun playing(usage: Int) = sounds

    override fun inCall() = silencer == Silencer.CALL

    override fun silencer() = silencer.takeIf { it != Silencer.CALL }

    override fun play(
        ring: RingFacts,
        sound: Boolean,
        vibrate: Boolean,
        inCall: Boolean,
        ended: () -> Unit,
    ): Boolean {
        starting()
        vibrating = vibrate
        over = ended
        if (!works) return false
        played += Own(ring.kind, sound, vibrate, inCall)
        this.heard = {
            this.heard = null
            ended()
        }
        return true
    }

    /** Whether the sound of the n-th [play] comes out. */
    var comesOut: (Int) -> Boolean = { true }

    override fun cameOut() = comesOut(played.size)

    override fun audible() = audible

    override fun stop() {
        heard = null
        vibrating = false
    }
}

/**
 * #361, #367, #372: a ring counts as rung once Android has played it, else Sukrara plays it, whatever kept Android quiet: once,
 * and never what the person silenced.
 */
class RingProofTest {
    private val phone = FakeRingPhone()
    private val low = DueRing("level", AlertKind.LOW, alarm = true)
    private val falling = DueRing("rate", AlertKind.FALLING_FAST, alarm = false)

    private fun TestScope.proof() = RingProof(phone, clock = { currentTime })

    private fun RingProof.expect(ring: DueRing) = expect(ring.slot, "channel", ring.kind, ring.alarm)

    private suspend fun RingProof.ring(ring: DueRing = low): Rang {
        expect(ring)
        return prove(listOf(ring)).single()
    }

    private fun own(
        kind: AlertKind = AlertKind.LOW,
        sound: Boolean = true,
        vibrate: Boolean = true,
        inCall: Boolean = false,
    ) = FakeRingPhone.Own(kind, sound, vibrate, inCall)

    @Test fun `a ring that Android plays costs nothing and has no second sound`() =
        runTest {
            val proof = proof()
            proof.expect(low)
            launch {
                delay(300)
                assertTrue(proof.asked(AlertKind.LOW))
            }
            assertEquals(By.ANDROID, proof.prove(listOf(low)).single().by)
            assertTrue("$currentTime ms", currentTime <= 350)
            assertEquals(emptyList<Any>(), phone.played)
        }

    @Test fun `asked before anybody waits for it, it has rung as well`() =
        runTest {
            val proof = proof()
            proof.expect(low)
            proof.asked(AlertKind.LOW)
            delay(20)
            assertEquals(By.ANDROID, proof.prove(listOf(low)).single().by)
            assertEquals(20L, currentTime)
        }

    @Test fun `whatever silences Android, Sukrara rings once, with the vibration`() =
        runTest {
            // Android Auto; a call; a watch's app, the second within a second, a listener's quiet, System UI that restarts
            for (why in listOf(Silencer.CAR, Silencer.CALL, null)) {
                phone.played.clear()
                phone.silencer = why
                val from = currentTime
                val rang = proof().ring()
                assertEquals("$why", By.SUKRARA, rang.by)
                assertEquals("$why", listOf(own(inCall = why == Silencer.CALL)), phone.played)
                val wait = if (why == null) RingProof.ASKS_MS else RingProof.EXPECTED_MS
                assertEquals("$why", wait, currentTime - from)
                assertTrue(rang.words, "Sukrara's own player" in rang.words && why?.words.orEmpty() in rang.words)
            }
        }

    @Test fun `an older ring's sound is no sign for the new one`() =
        runTest {
            val proof = proof()
            proof.expect(low)
            proof.asked(AlertKind.LOW)
            proof.prove(listOf(low))
            delay(5 * 60_000)
            assertEquals(By.SUKRARA, proof.ring().by)
        }

    @Test fun `Android's sound comes late, while Sukrara's plays, and Sukrara's stops`() =
        runTest {
            val proof = proof()
            assertEquals(By.SUKRARA, proof.ring().by)
            assertTrue(phone.sounding)
            delay(700)
            assertTrue("Android gets its sound", proof.asked(AlertKind.LOW))
            assertFalse("one sound", phone.sounding)
        }

    @Test fun `Android's sound comes after Sukrara's was heard, and gets none`() =
        runTest {
            val proof = proof()
            proof.ring()
            phone.heard!!()
            delay(1_000)
            assertFalse(proof.asked(AlertKind.LOW))
            assertTrue("another alert's does play", proof.asked(AlertKind.VERY_LOW))
            delay(RingProof.LATE_MS)
            assertTrue("and so does the next of the same", proof.asked(AlertKind.LOW))
        }

    @Test fun `the next ring of the same alert always gets its sound`() =
        runTest {
            val proof = proof()
            proof.ring()
            phone.heard!!()
            delay(1_000)
            proof.expect(low)
            assertTrue(proof.asked(AlertKind.LOW))
            assertEquals(By.ANDROID, proof.prove(listOf(low)).single().by)
        }

    @Test fun `Android's sound comes in the moment Sukrara's starts, and Sukrara's doesn't go on`() =
        runTest {
            val proof = proof()
            phone.starting = { assertTrue(proof.asked(AlertKind.LOW)) }
            assertEquals(By.ANDROID, proof.ring().by)
            assertFalse(phone.sounding)
        }

    @Test fun `what the person silenced stays silent`() =
        runTest {
            phone.silencer = Silencer.CAR
            phone.chosen = { kind, alarm -> RingFacts(kind, alarm, sounds = false, vibrates = false) }
            assertEquals(By.QUIET, proof().ring().by)
            assertEquals(emptyList<Any>(), phone.played)
            assertEquals("at once", 0L, currentTime)
            // also when Android didn't even show it
            val proof = proof()
            proof.expect(low)
            assertEquals(By.QUIET, proof.prove(listOf(low.copy(posted = false))).single().by)
            assertEquals(emptyList<Any>(), phone.played)
        }

    @Test fun `a ring that only vibrates is vibrated where Android surely didn't`() =
        runTest {
            phone.chosen = { kind, alarm -> RingFacts(kind, alarm, sounds = false) }
            assertEquals("nothing says that it didn't", By.ANDROID, proof().ring().by)
            assertEquals(emptyList<Any>(), phone.played)
            for (why in listOf(Silencer.CAR, Silencer.CALL)) {
                phone.played.clear()
                phone.silencer = why
                assertEquals(By.SUKRARA, proof().ring().by)
                assertEquals(listOf(own(sound = false, inCall = why == Silencer.CALL)), phone.played)
            }
            phone.silencer = null
            phone.played.clear()
            val proof = proof()
            proof.expect(low)
            assertEquals("Android didn't show it", By.SUKRARA, proof.prove(listOf(low.copy(posted = false))).single().by)
            assertEquals(listOf(own(sound = false)), phone.played)
        }

    @Test fun `without vibration it only sounds, and in use it doesn't vibrate twice`() =
        runTest {
            phone.chosen = { kind, alarm -> RingFacts(kind, alarm, vibrates = false) }
            proof().ring()
            phone.chosen = { kind, alarm -> RingFacts(kind, alarm) }
            phone.silencer = Silencer.UNLOCKED
            val from = currentTime
            proof().ring()
            assertEquals("soon after the vibration", RingProof.EXPECTED_MS, currentTime - from)
            assertEquals(listOf(own(vibrate = false), own(vibrate = false)), phone.played)
        }

    @Test fun `a sound the person chose never asks us, so one that starts is the sign`() =
        runTest {
            phone.chosen = { kind, alarm -> RingFacts(kind, alarm, asksUs = false, usage = 4) }
            val proof = proof()
            // another sound of the same usage plays already: that isn't it
            phone.sounds = 1
            proof.expect(low)
            launch {
                delay(1_200)
                phone.sounds = 2
            }
            assertEquals(By.ANDROID, proof.prove(listOf(low)).single().by)
            assertEquals(emptyList<Any>(), phone.played)
            // the older one ends and Android's starts: as many as before, and still a new one
            proof.expect(low)
            launch {
                delay(200)
                phone.sounds = 0
                delay(800)
                phone.sounds = 1
            }
            phone.sounds = 2
            assertEquals(By.ANDROID, proof.prove(listOf(low)).single().by)
            // and none starts, also where a car is known: such a sound can't yield
            phone.silencer = Silencer.CAR
            val from = currentTime
            assertEquals(By.SUKRARA, proof.ring().by)
            assertEquals(RingProof.PLAYS_MS, currentTime - from)
            assertEquals(listOf(own()), phone.played)
        }

    @Test fun `a phone that keeps a copy of our sound and never asks doesn't ring twice`() =
        runTest {
            val proof = proof()
            proof.expect(low)
            launch {
                delay(900)
                phone.sounds = 1
            }
            assertEquals(By.ANDROID, proof.prove(listOf(low)).single().by)
            phone.sounds = 0
            // one that does ask is believed on that alone: a clock that rings at that moment isn't the alert
            proof.asked(AlertKind.LOW)
            delay(60_000)
            proof.expect(low)
            launch {
                delay(900)
                phone.sounds = 1
            }
            assertEquals(By.SUKRARA, proof.prove(listOf(low)).single().by)
        }

    @Test fun `a post that never returned rings at once, by what the person chose last`() =
        runTest {
            val proof = proof()
            val hung = low.copy(posted = false)
            assertEquals("nothing is known: the alert's own sound", By.SUKRARA, proof.prove(listOf(hung)).single().by)
            assertEquals(0L, currentTime)
            assertEquals(listOf(own()), phone.played)
            phone.played.clear()
            // it hung after the choices were read
            proof.expect(low)
            assertEquals(By.SUKRARA, proof.prove(listOf(hung)).single().by)
            // and before: as they were
            phone.chosen = { kind, alarm -> RingFacts(kind, alarm, vibrates = false) }
            proof.expect(low)
            proof.asked(AlertKind.LOW)
            proof.prove(listOf(low))
            delay(60_000)
            proof.prove(listOf(hung))
            assertEquals(listOf(own(), own(vibrate = false)), phone.played)
        }

    /** Alarm volume 0, or Do Not Disturb without alarms: the vibration is all that is left of a ring in the car. */
    @Test fun `where Sukrara can't sound its vibration goes on, until an answer`() =
        runTest {
            phone.silencer = Silencer.CAR
            phone.works = false
            val proof = proof()
            assertEquals("it rings again", By.NOBODY, proof.ring().by)
            assertTrue("it vibrates to its end", phone.vibrating)
            proof.stop("rate")
            assertTrue("another alert's answer", phone.vibrating)
            proof.stop(low.slot)
            assertFalse(phone.vibrating)
            // over by itself, nobody has heard it: Android's sound that comes very late is no second one
            assertEquals(By.NOBODY, proof.ring().by)
            phone.over()
            assertTrue(proof.asked(AlertKind.LOW))
        }

    /** The runtime takes such a post away as it lands, with its sound: half a second of it is all that would be heard. */
    @Test fun `a post that was given up and lands late never silences Sukrara's own ring`() =
        runTest {
            val hung = low.copy(posted = false, late = true)
            // it hung after its choices were read, and before
            for (readFirst in listOf(true, false)) {
                val proof = proof()
                if (readFirst) proof.expect(low)
                assertEquals(By.SUKRARA, proof.prove(listOf(hung)).single().by)
                delay(400)
                if (!readFirst) proof.expect(low)
                assertFalse("while Sukrara's plays", proof.asked(AlertKind.LOW))
                assertTrue(phone.sounding)
                phone.heard!!()
                delay(60_000)
                assertFalse("however late", proof.asked(AlertKind.LOW))
                assertTrue("another alert's does play", proof.asked(AlertKind.HIGH))
                // the next ring of the same alert is Android's as ever
                proof.landed()
                proof.expect(low)
                assertTrue(proof.asked(AlertKind.LOW))
                assertEquals(By.ANDROID, proof.prove(listOf(low)).single().by)
            }
        }

    /** #367's own case: Android hangs, and so do the questions why it was silent. */
    @Test fun `a question that hangs keeps neither the player nor a call's quiet from the ring`() =
        runTest {
            val hang = CountDownLatch(1)
            try {
                var carHangs = true
                val stuck =
                    object : RingPhone by phone {
                        override fun inCall(): Boolean {
                            if (!carHangs) hang.await()
                            return phone.inCall()
                        }

                        override fun silencer(): Silencer? {
                            hang.await()
                            return Silencer.CAR
                        }
                    }
                val limit = { TimedCalls(50) }
                val proof = RingProof(stuck, clock = { currentTime }, calls = TimedCalls(5_000), questions = limit(), others = limit())
                val hung = low.copy(posted = false, late = true)
                assertEquals(By.SUKRARA, proof.prove(listOf(hung)).single().by)
                assertEquals(listOf(own()), phone.played)
                phone.silencer = Silencer.CALL
                assertEquals(By.SUKRARA, proof.prove(listOf(hung)).single().by)
                assertEquals("Android Auto is still stuck, the call is known", own(inCall = true), phone.played.last())
                carHangs = false
                assertEquals("nothing answers any more", By.SUKRARA, proof.prove(listOf(hung)).single().by)
                assertEquals(3, phone.played.size)
            } finally {
                hang.countDown()
            }
        }

    @Test fun `a phone that can't say its settings still gets its alert`() =
        runTest {
            phone.chosen = { _, _ -> throw SecurityException("refused") }
            assertEquals(By.SUKRARA, proof().ring().by)
            assertEquals(listOf(own()), phone.played)
        }

    @Test fun `alerts of one moment have one sound, the first one's`() =
        runTest {
            val proof = proof()
            proof.expect(low)
            proof.expect(falling)
            assertEquals(listOf(By.SUKRARA, By.QUIET), proof.prove(listOf(low, falling)).map { it.by })
            assertEquals(listOf(own()), phone.played)
            // posted without a sound of its own, under a louder one that rings already
            assertEquals(listOf(By.QUIET), proof.prove(listOf(falling)).map { it.by })
            assertEquals(1, phone.played.size)
            // the first is silenced: the other one rings
            phone.chosen = { kind, alarm -> RingFacts(kind, alarm, sounds = kind != AlertKind.LOW, vibrates = false) }
            delay(60_000)
            proof.expect(low)
            proof.expect(falling)
            assertEquals(listOf(By.QUIET, By.SUKRARA), proof.prove(listOf(low, falling)).map { it.by })
            assertEquals(AlertKind.FALLING_FAST, phone.played.last().kind)
        }

    @Test fun `right after another alert's sound Android drops the next, and only a worse one still rings`() =
        runTest {
            suspend fun second(
                first: DueRing,
                then: DueRing,
            ): By {
                val proof = proof()
                proof.expect(first)
                proof.asked(first.kind)
                proof.prove(listOf(first))
                delay(SoundGap.GAP_MS / 2)
                return proof.ring(then).by
            }
            assertEquals(By.QUIET, second(low, falling))
            assertEquals(By.SUKRARA, second(falling, low))
            assertEquals(By.SUKRARA, second(low, DueRing("level", AlertKind.VERY_LOW, alarm = true)))
        }

    @Test fun `an answer stops the sound, and one that hasn't started never starts`() =
        runTest {
            val proof = proof()
            proof.ring()
            proof.stop("rate")
            assertTrue("another alert's answer", phone.sounding)
            proof.stop(low.slot)
            assertFalse(phone.sounding)
            phone.played.clear()
            delay(60_000)
            proof.expect(low)
            launch {
                delay(500)
                proof.stop(low.slot)
            }
            assertEquals(By.QUIET, proof.prove(listOf(low)).single().by)
            assertEquals(emptyList<Any>(), phone.played)
        }

    @Test fun `an answer ends the wait at once, also a post's that was given up, and Android gets no sound for it either`() =
        runTest {
            val proof = proof()
            proof.expect(low)
            launch {
                delay(200)
                proof.stop(null) // Mute all
                assertFalse(proof.asked(AlertKind.LOW))
            }
            assertEquals(By.QUIET, proof.prove(listOf(low)).single().by)
            assertTrue("$currentTime ms", currentTime < RingProof.SOON_MS)
            // while Android hangs, answered on the app's own page as Sukrara's starts
            phone.starting = { proof.stop(low.slot) }
            assertEquals(By.QUIET, proof.prove(listOf(low.copy(posted = false, late = true))).single().by)
            assertFalse(phone.sounding)
            phone.starting = {}
            phone.played.clear()
            // the alert's next ring sounds
            proof.landed()
            delay(5 * 60_000)
            assertEquals(By.SUKRARA, proof.ring().by)
            // Sensor ended has no data's sound: as it goes, no data rings
            val ended = DueRing(DueRing.SENSOR_ENDED, AlertKind.NO_DATA, alarm = true)
            val noData = DueRing("no_data", AlertKind.NO_DATA, alarm = true)
            delay(5 * 60_000)
            proof.expect(ended)
            proof.expect(noData)
            delay(10)
            proof.stop(ended.slot)
            assertTrue(proof.asked(AlertKind.NO_DATA))
            assertEquals(By.ANDROID, proof.prove(listOf(noData)).single().by)
        }

    /** On the bench 1 of 6 players started, wasn't muted, and wrote 23 ms of its sound. */
    @Test fun `a player that starts and plays nothing starts once more, and then nobody has rung`() =
        runTest {
            phone.silencer = Silencer.CAR
            phone.comesOut = { it == 2 }
            assertEquals(By.SUKRARA, proof().ring().by)
            assertEquals("the vibration only once", listOf(own(), own(vibrate = false)), phone.played)
            phone.played.clear()
            phone.comesOut = { false }
            val from = currentTime
            assertEquals(By.NOBODY, proof().ring().by)
            assertEquals(2, phone.played.size)
            assertFalse("it doesn't come out later either", phone.sounding)
            assertEquals(RingProof.EXPECTED_MS + 2 * RingProof.COMES_OUT_MS, currentTime - from)
            // what only vibrates has nothing to come out
            phone.played.clear()
            phone.chosen = { kind, alarm -> RingFacts(kind, alarm, sounds = false) }
            assertEquals(By.SUKRARA, proof().ring().by)
            assertEquals(1, phone.played.size)
        }

    @Test fun `an answer or Android's own sound during the first try, and there is no second`() =
        runTest {
            phone.comesOut = { false }
            for (how in listOf(By.QUIET, By.ANDROID)) {
                phone.played.clear()
                val proof = proof()
                proof.expect(low)
                launch {
                    delay(RingProof.ASKS_MS + 500)
                    if (how == By.QUIET) proof.stop(low.slot) else assertTrue(proof.asked(AlertKind.LOW))
                }
                assertEquals(how, proof.prove(listOf(low)).single().by)
                assertEquals(1, phone.played.size)
                assertFalse(phone.sounding)
                delay(60_000)
            }
        }

    @Test fun `a ring that nobody can sound says so`() =
        runTest {
            phone.works = false
            assertEquals(By.NOBODY, proof().ring().by)
            // Android 17 without a foreground service: the player runs and nothing is heard
            phone.works = true
            phone.audible = false
            assertEquals(By.NOBODY, proof().ring().by)
            assertFalse("nor does it go on where nobody could stop it", phone.sounding)
        }
}
