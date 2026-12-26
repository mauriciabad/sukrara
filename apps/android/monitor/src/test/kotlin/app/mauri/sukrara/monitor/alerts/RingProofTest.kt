// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.monitor.alerts.Rang.By
import app.mauri.sukrara.monitor.notify.SoundGap
import kotlinx.coroutines.async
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

    /** Who plays on the phone what sounds as the ring does, and how many they are. */
    var players: Set<Any> = emptySet()
    var sounds
        get() = players.size
        set(n) {
            players = (0 until n).toSet()
        }

    /** How long the ring's sound is, null = Sukrara can't read it. */
    var length: Long? = null

    /** Whether a sound starts: it vibrates all the same. */
    var works = true
    var audible = true

    /** What happens while Sukrara's player starts. */
    var starting: () -> Unit = {}

    data class Own(
        val kind: AlertKind,
        val sound: Boolean,
        val vibrate: Boolean,
    )

    val played = mutableListOf<Own>()
    var vibrating = false

    /** What the last [play] says of itself, as Android gets on with it. */
    var says: (OwnRing) -> Unit = {}

    /** Who stopped a sound that played or was on its way. */
    val stops = mutableListOf<String>()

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

    override fun playing(ring: RingFacts) = players

    override fun length(ring: RingFacts) = length

    override fun inCall() = silencer == Silencer.CALL

    override fun silencer() = silencer.takeIf { it != Silencer.CALL }

    override fun play(
        ring: RingFacts,
        sound: Boolean,
        vibrate: Boolean,
        now: (OwnRing) -> Unit,
    ) {
        stop("the next ring")
        vibrating = vibrate
        says = now
        if (!works) return now(OwnRing.NONE)
        played += Own(ring.kind, sound, vibrate)
        heard = {
            heard = null
            now(OwnRing.ENDED)
        }
        starting()
        if (comesOut(played.size)) now(OwnRing.HEARD)
    }

    /** Whether the sound of the n-th [play] comes out at once. */
    var comesOut: (Int) -> Boolean = { true }

    override fun audible() = audible

    override fun stop(by: String) {
        if (heard != null) stops += by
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
    private val veryLow = DueRing("level", AlertKind.VERY_LOW, alarm = true)
    private val pump = DueRing("pump_blocked", AlertKind.NO_DATA, alarm = false)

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
    ) = FakeRingPhone.Own(kind, sound, vibrate)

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
                assertEquals("$why", listOf(own()), phone.played)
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
                assertEquals(listOf(own(sound = false)), phone.played)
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
            assertTrue("once it has gone on: $currentTime ms", currentTime in 1_200 + RingProof.BEEP_MS - 100..1_200 + RingProof.BEEP_MS)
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

    /** A clock that rings at that moment. No phone is known that plays Sukrara's sound without asking for it: there it would ring twice. */
    @Test fun `Sukrara's own sound that nobody asked for isn't the one that plays, however long`() =
        runTest {
            val proof = proof()
            proof.expect(low)
            launch {
                delay(900)
                phone.sounds = 1
            }
            assertEquals(By.SUKRARA, proof.prove(listOf(low)).single().by)
            assertEquals(listOf(own()), phone.played)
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
            // nobody has heard it: Android's sound that comes very late is no second one
            assertEquals(By.NOBODY, proof.ring().by)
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
                val proof = RingProof(stuck, clock = { currentTime }, questions = limit(), others = limit())
                val hung = low.copy(posted = false, late = true)
                assertEquals(By.SUKRARA, proof.prove(listOf(hung)).single().by)
                assertEquals(listOf(own()), phone.played)
                phone.silencer = Silencer.CALL
                val rang = proof.prove(listOf(hung)).single()
                assertEquals(By.SUKRARA, rang.by)
                assertTrue("Android Auto is still stuck, the call is known: ${rang.words}", Silencer.CALL.words in rang.words)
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

    /** A falling fast that nobody heard is tried again as the next reading brings a very low. */
    @Test fun `the one that must be heard sounds for all, whatever order they come in`() =
        runTest {
            val quietLow = low.copy(alarm = false)
            val moments =
                listOf(
                    veryLow to listOf(falling, pump),
                    low to listOf(falling, pump),
                    quietLow to listOf(falling, pump),
                    falling.copy(alarm = true) to listOf(quietLow, pump),
                )
            for ((first, others) in moments) {
                for (due in listOf(listOf(first) + others, others + first)) {
                    phone.played.clear()
                    val proof = proof()
                    due.forEach { proof.expect(it) }
                    val rang = due.zip(proof.prove(due)).toMap()
                    assertEquals("$due", By.SUKRARA, rang.getValue(first).by)
                    assertEquals("$due", listOf(By.QUIET, By.QUIET), others.map { rang.getValue(it).by })
                    assertEquals("$due", listOf(first.kind), phone.played.map { it.kind })
                }
            }
            // Android played the milder one, and with it dropped the other
            val proof = proof()
            phone.played.clear()
            proof.expect(falling)
            proof.expect(veryLow)
            proof.asked(AlertKind.FALLING_FAST)
            assertEquals(listOf(By.QUIET, By.SUKRARA), proof.prove(listOf(falling, veryLow)).map { it.by })
            assertEquals(listOf(own(AlertKind.VERY_LOW)), phone.played)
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
            // both at notification volume, and as severe as each other: the level's goes first all the same
            val plain = low.copy(alarm = false)
            assertEquals(By.QUIET, second(plain, falling))
            assertEquals(By.SUKRARA, second(falling, plain))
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

    /** The bench, 24 December: the players of a very low and a low were stopped as Android made their decoders. */
    @Test fun `a sound that needs longer than anybody waits is never stopped, and told when it is heard`() =
        runTest {
            phone.silencer = Silencer.CAR
            phone.comesOut = { false }
            val late = mutableListOf<DueRing>()
            val proof = RingProof(phone, clock = { currentTime }, later = { ring, _ -> late += ring })
            val rang = proof.ring()
            assertEquals("it rings again, should this one never come", By.NOBODY, rang.by)
            assertTrue(rang.words, "isn't out yet" in rang.words)
            assertEquals("nobody else waits longer", RingProof.EXPECTED_MS + RingProof.COMES_OUT_MS, currentTime)
            delay(20_000)
            assertTrue(phone.sounding)
            assertEquals(emptyList<DueRing>(), late)
            phone.says(OwnRing.HEARD)
            assertEquals(listOf(low), late)
            phone.heard!!()
            assertEquals("told once", listOf(low), late)
            assertEquals("one sound", listOf(own()), phone.played)
            assertEquals(emptyList<String>(), phone.stops)
            assertFalse("Android's own of the same alert is late too", proof.asked(AlertKind.LOW))
        }

    @Test fun `the next try waits for the sound on its way, and only one that is lost gets a new one`() =
        runTest {
            phone.silencer = Silencer.CAR
            phone.comesOut = { false }
            val proof = proof()
            assertEquals(By.NOBODY, proof.ring().by)
            // a new reading, 12 s later
            delay(6_000)
            launch {
                delay(RingProof.EXPECTED_MS + 2_000)
                phone.says(OwnRing.HEARD)
            }
            assertEquals(By.SUKRARA, proof.ring().by)
            assertEquals(1, phone.played.size)
            delay(60_000)
            // its own player says nothing any more: a call into Android that never returns
            phone.heard = null
            assertEquals(By.NOBODY, proof.ring().by)
            delay(RingProof.LATEST_MS)
            phone.comesOut = { true }
            assertEquals(By.SUKRARA, proof.ring().by)
            assertEquals(3, phone.played.size)
        }

    /** The car test, 24 December: a player that started 35 s after it was asked for, and moved 14 s later. */
    @Test fun `a sound that begins to come out at last is waited for, not replaced by the next try`() =
        runTest {
            phone.silencer = Silencer.CAR
            phone.comesOut = { false }
            val proof = proof()
            assertEquals(By.NOBODY, proof.ring().by)
            delay(53_000 - currentTime)
            phone.says(OwnRing.COMING)
            delay(5_000)
            launch {
                delay(RingProof.EXPECTED_MS + 1_000)
                phone.says(OwnRing.HEARD)
            }
            assertEquals(By.SUKRARA, proof.ring().by)
            assertEquals(1, phone.played.size)
            assertEquals(emptyList<String>(), phone.stops)
        }

    @Test fun `a sound on its way that comes out while the next try waits for Android is that try's`() =
        runTest {
            phone.comesOut = { false }
            val proof = proof()
            assertEquals(By.NOBODY, proof.ring().by)
            delay(60_000)
            launch {
                delay(1_000)
                phone.says(OwnRing.HEARD)
                phone.heard!!()
            }
            assertEquals(By.SUKRARA, proof.ring().by)
            assertEquals(1, phone.played.size)
        }

    /** The runtime was already posting the next try, which takes seconds on a phone that slow. */
    @Test fun `a sound that comes out right before the next try is posted is that try's, and only that one's`() =
        runTest {
            phone.comesOut = { false }
            val proof = proof()
            assertEquals(By.NOBODY, proof.ring().by)
            delay(20_000)
            phone.says(OwnRing.HEARD)
            phone.heard!!()
            delay(3_000)
            proof.expect(low)
            assertFalse("nor does Android play it once more", proof.asked(AlertKind.LOW))
            assertEquals(By.SUKRARA, proof.prove(listOf(low)).single().by)
            assertEquals(1, phone.played.size)
            // the alert's next ring sounds again
            phone.comesOut = { true }
            delay(1_000)
            assertEquals(By.SUKRARA, proof.ring().by)
            assertEquals(2, phone.played.size)
        }

    @Test fun `one that came out long ago is no answer for a new ring`() =
        runTest {
            phone.comesOut = { false }
            val proof = proof()
            proof.ring()
            // its thread is stuck in Android: it never says that it ended
            phone.says(OwnRing.HEARD)
            delay(5 * 60_000)
            phone.comesOut = { true }
            assertEquals(By.SUKRARA, proof.ring().by)
            assertEquals(2, phone.played.size)
        }

    @Test fun `answered or replaced by Android while on its way, it never sounds`() =
        runTest {
            phone.silencer = Silencer.CAR
            phone.comesOut = { false }
            val late = mutableListOf<DueRing>()
            val proof = RingProof(phone, clock = { currentTime }, later = { ring, _ -> late += ring })
            proof.ring()
            proof.stop("rate")
            assertTrue("another alert's answer", phone.sounding)
            proof.stop(low.slot)
            assertFalse(phone.sounding)
            phone.says(OwnRing.HEARD)
            assertEquals("nobody heard it", emptyList<DueRing>(), late)
            // Android's own sound for the same alert is that ring, another alert's isn't
            delay(60_000)
            proof.ring()
            assertTrue(proof.asked(AlertKind.HIGH))
            assertFalse(phone.sounding)
            assertEquals(emptyList<DueRing>(), late)
            delay(60_000)
            proof.ring()
            assertTrue(proof.asked(AlertKind.LOW))
            assertFalse(phone.sounding)
            assertEquals(listOf(low), late)
        }

    /** Low and Falling fast of one reading: the second one rang a minute later, though the first was heard. */
    @Test fun `a sound that comes late was heard for every alert that waits for it`() =
        runTest {
            phone.silencer = Silencer.CAR
            phone.comesOut = { false }
            val late = mutableListOf<Pair<DueRing, String>>()
            val proof = RingProof(phone, clock = { currentTime }, later = { ring, how -> late += ring to how })

            suspend fun both() {
                late.clear()
                proof.expect(falling)
                proof.expect(low)
                assertEquals(listOf(By.NOBODY, By.NOBODY), proof.prove(listOf(falling, low)).map { it.by })
            }
            both()
            phone.says(OwnRing.HEARD)
            val said = mapOf(low to "rang late, with Sukrara's own player", falling to "shown, one sound with the other alert")
            assertEquals(said, late.toMap())
            // Android's own: the low's counts for both, the falling fast's leaves the low due
            delay(60_000)
            both()
            assertTrue(proof.asked(AlertKind.LOW))
            assertEquals(mapOf(low to "rang late", falling to "shown, one sound with the other alert"), late.toMap())
            delay(60_000)
            both()
            assertTrue(proof.asked(AlertKind.FALLING_FAST))
            assertEquals(mapOf(falling to "rang late"), late.toMap())
        }

    @Test fun `a milder alert waits for the one on its way, and a worse one takes its place`() =
        runTest {
            phone.silencer = Silencer.CAR
            phone.comesOut = { false }
            val late = mutableListOf<DueRing>()
            val proof = RingProof(phone, clock = { currentTime }, later = { ring, _ -> late += ring })
            assertEquals(By.NOBODY, proof.ring(low).by)
            delay(3_000)
            launch {
                delay(RingProof.EXPECTED_MS + 2_000)
                phone.says(OwnRing.HEARD)
            }
            assertEquals("one sound for both", By.QUIET, proof.ring(falling).by)
            assertEquals("and the low isn't due any more", listOf(low), late)
            assertEquals(listOf(own()), phone.played)
            // it comes after both have waited
            delay(60_000)
            late.clear()
            assertEquals(By.NOBODY, proof.ring(low).by)
            assertEquals(By.NOBODY, proof.ring(falling).by)
            assertEquals(2, phone.played.size)
            assertEquals(emptyList<DueRing>(), late)
            phone.says(OwnRing.HEARD)
            assertEquals(setOf(low, falling), late.toSet())
            // the very low doesn't wait for anything
            delay(60_000)
            assertEquals(By.NOBODY, proof.ring(low).by)
            phone.comesOut = { true }
            assertEquals(By.SUKRARA, proof.ring(veryLow).by)
            assertEquals(AlertKind.VERY_LOW, phone.played.last().kind)
        }

    /** A follower's phone in the car: the *Low* muted there, or on the watch, which never shows a pump alarm. */
    @Test fun `an answer to one of two alerts of one moment is that one's only`() =
        runTest {
            phone.silencer = Silencer.CAR
            phone.comesOut = { false }

            /** How the low and [other] come out, with [slot] answered [ms] after their post. */
            suspend fun answered(
                slot: String?,
                ms: Long,
                other: DueRing = pump,
            ): Pair<By, By> {
                val proof = proof()
                proof.expect(other)
                proof.expect(low)
                launch {
                    delay(ms)
                    proof.stop(slot)
                }
                val (of, ofLow) = proof.prove(listOf(other, low))
                delay(60_000)
                return ofLow.by to of.by
            }
            // while Android's sound is still waited for, and with Sukrara's own on its way
            for (ms in listOf(200L, RingProof.EXPECTED_MS + 500)) {
                assertEquals("$ms ms", By.QUIET to By.STOPPED, answered(low.slot, ms))
                assertEquals("$ms ms", By.QUIET to By.STOPPED, answered(low.slot, ms, falling))
                assertEquals("Mute all, the app opened, $ms ms", By.QUIET to By.QUIET, answered(null, ms))
            }
            // the other one's leaves the low's sound on its way
            phone.stops.clear()
            launch {
                delay(RingProof.EXPECTED_MS + 2_000)
                phone.says(OwnRing.HEARD)
            }
            assertEquals(By.SUKRARA to By.QUIET, answered(pump.slot, RingProof.EXPECTED_MS + 500))
            assertEquals(emptyList<String>(), phone.stops)
        }

    @Test fun `an answer to the alert whose sound is on its way isn't the one's that waits for it`() =
        runTest {
            phone.silencer = Silencer.CAR
            phone.comesOut = { false }
            for ((slot, by) in listOf(low.slot to By.STOPPED, null to By.QUIET, pump.slot to By.QUIET)) {
                val proof = proof()
                phone.played.clear()
                assertEquals(By.NOBODY, proof.ring(low).by)
                delay(3_000)
                launch {
                    delay(RingProof.EXPECTED_MS + 500)
                    proof.stop(slot)
                    delay(1_000)
                    if (phone.sounding) phone.says(OwnRing.HEARD)
                }
                val rang = proof.ring(pump)
                assertEquals("$slot", by, rang.by)
                assertEquals("$slot", slot == low.slot, "the other alert's sound was stopped" in rang.words)
                assertEquals("$slot", listOf(own()), phone.played)
                delay(60_000)
            }
        }

    /** The owner, 24 December: *Close* stops the sound, and is no answer. */
    @Test fun `Close stops the sound, and what nobody has heard is still due`() =
        runTest {
            phone.silencer = Silencer.CAR
            phone.comesOut = { false }

            /** How the low and [other] come out, with the low's page closed [ms] after their post, and [then]. */
            suspend fun closed(
                ms: Long,
                other: DueRing = pump,
                then: (RingProof) -> Unit = {},
            ): Pair<By, By> {
                val proof = proof()
                phone.played.clear()
                proof.expect(other)
                proof.expect(low)
                launch {
                    delay(ms)
                    proof.close(low.slot)
                    then(proof)
                }
                val (of, ofLow) = proof.prove(listOf(other, low))
                assertFalse("$ms ms", phone.sounding)
                assertFalse("nor does Android's come after it", proof.asked(AlertKind.LOW))
                delay(60_000)
                return ofLow.by to of.by
            }
            assertEquals(By.STOPPED to By.STOPPED, closed(200))
            assertEquals("it never began", emptyList<Any>(), phone.played)
            assertEquals(By.STOPPED to By.STOPPED, closed(RingProof.EXPECTED_MS + 500))
            assertEquals(1, phone.played.size)
            // with an answer beside it, before or after: that counts, for its own alert
            assertEquals(By.QUIET to By.STOPPED, closed(200) { it.stop(low.slot) })
            assertEquals(By.QUIET to By.STOPPED, closed(RingProof.EXPECTED_MS + 500) { it.stop(low.slot) })
            assertEquals(By.STOPPED to By.QUIET, closed(200) { it.stop(pump.slot) })
            // the next try sounds as ever
            val proof = proof()
            proof.close(low.slot)
            delay(1_000)
            phone.comesOut = { true }
            assertEquals(By.SUKRARA, proof.ring().by)
            // heard, and stopped all the same; another alert's page leaves it alone
            proof.close(pump.slot)
            assertTrue(phone.sounding)
            proof.close(low.slot)
            assertFalse(phone.sounding)
        }

    /** System UI asks for a sound 0.7 s before it plays it: who closes the page then has heard nothing. */
    @Test fun `Close in the first moment of Android's own sound leaves due all it was for`() =
        runTest {
            /** What comes of the pump alarm and the low, and what *Close* says [ms] after System UI asked, once [before]. */
            suspend fun closed(
                ms: Long,
                before: (RingProof) -> Unit = {},
            ): Pair<List<By>, Set<String>> {
                val proof = proof()
                proof.expect(pump)
                proof.expect(low)
                var due = emptySet<String>()
                val page =
                    launch {
                        delay(210)
                        assertTrue(proof.asked(AlertKind.LOW))
                        delay(ms)
                        before(proof)
                        due = proof.close(low.slot)
                    }
                val rang = proof.prove(listOf(pump, low)).map { it.by }
                page.join()
                return rang to due
            }
            val byAndroid = listOf(By.QUIET, By.ANDROID)
            val both = setOf(pump.slot, low.slot)
            val enough = RingProof.FADES_MS + RingProof.ENOUGH_MS
            assertEquals("nobody has looked yet whether it sounds", listOf(By.STOPPED, By.STOPPED), closed(20).first)
            for (ms in listOf(100L, enough - 1)) assertEquals("$ms ms", byAndroid to both, closed(ms))
            assertEquals("heard", byAndroid to emptySet<String>(), closed(enough))
            // what was answered is no longer due
            assertEquals(byAndroid to setOf(low.slot), closed(100) { it.stop(pump.slot) })
            assertEquals(byAndroid to emptySet<String>(), closed(100) { it.stop(low.slot) })
            assertEquals(byAndroid to emptySet<String>(), closed(100) { it.stop(null) })
            // the next alert comes in the same second, when Android plays no other sound: that one did for nobody
            val proof = proof()
            launch {
                delay(10)
                proof.asked(AlertKind.LOW)
                delay(100)
                proof.close(low.slot)
            }
            assertEquals(By.ANDROID, proof.ring().by)
            delay(200)
            assertEquals(By.SUKRARA, proof.ring(falling).by)
        }

    /** *Close* means the ring before it, and whoever carries it out later asks here which one that was. */
    @Test fun `a ring that begins after Close isn't the closed page's`() =
        runTest {
            val proof = proof()
            proof.expect(pump)
            proof.expect(low)
            assertFalse("never closed", proof.rangAfterClose(low.slot))
            delay(1)
            proof.close(pump.slot)
            proof.close(low.slot)
            assertFalse("the ring before it", proof.rangAfterClose(low.slot))
            // within the same ms: it isn't stopped, so it isn't the closed one either
            proof.expect(low)
            assertTrue(proof.rangAfterClose(low.slot))
            assertFalse("of its own alert only", proof.rangAfterClose(pump.slot))
            launch {
                delay(200)
                assertTrue(proof.asked(AlertKind.LOW))
            }
            assertEquals(By.ANDROID, proof.prove(listOf(low)).single().by)
            proof.close(low.slot)
            assertFalse(proof.rangAfterClose(low.slot))
            delay(1)
            // Android hangs before the post came as far as its sound: Sukrara rings for it
            assertEquals(By.SUKRARA, proof.prove(listOf(low.copy(posted = false, late = true))).single().by)
            assertTrue(proof.rangAfterClose(low.slot))
            delay(1)
            proof.close(low.slot)
            delay(1)
            proof.expect(low)
            assertFalse("the given-up post lands, which is no ring", proof.rangAfterClose(low.slot))
        }

    /** Reading the person's choices is a call into Android: *Close* tapped meanwhile was for the ring before. */
    @Test fun `a ring begins once it is ready for its post, not as it is decided`() =
        runTest {
            var passed = 0L
            val proof = RingProof(phone, clock = { currentTime + passed })
            proof.expect(low)
            val chosen = phone.chosen
            phone.chosen = { kind, alarm ->
                passed += 5
                proof.close(low.slot)
                passed += 5
                chosen(kind, alarm)
            }
            launch {
                delay(200)
                assertTrue(proof.asked(AlertKind.LOW))
            }
            proof.expect(low)
            assertTrue(proof.rangAfterClose(low.slot))
            assertEquals(By.ANDROID, proof.prove(listOf(low)).single().by)
        }

    // A milder alert that is only a line on the notification which a louder one rings by: whether that one's sound does for it

    private fun RingProof.line(ring: DueRing) = expect(ring.slot, "channel", ring.kind, ring.alarm, line = true)

    @Test fun `a line has the louder one's sound, and is due with it when that is closed in its first moment`() =
        runTest {
            val proof = proof()
            launch {
                delay(200)
                proof.asked(AlertKind.LOW)
            }
            assertEquals(By.ANDROID, proof.ring().by)
            proof.line(falling)
            assertEquals(By.QUIET, proof.prove(listOf(falling)).single().by)
            assertEquals(emptyList<Any>(), phone.played)
            assertEquals(setOf(low.slot, falling.slot), proof.close(low.slot))
        }

    @Test fun `a line of the same moment rings itself where the person silenced the louder one alone`() =
        runTest {
            phone.chosen = { kind, alarm ->
                val on = kind != AlertKind.LOW
                RingFacts(kind, alarm, sounds = on, vibrates = on, usage = 4)
            }
            val proof = proof()
            proof.expect(low)
            proof.line(falling)
            assertEquals(listOf(By.QUIET, By.SUKRARA), proof.prove(listOf(low, falling)).map { it.by })
            assertEquals(listOf(own(AlertKind.FALLING_FAST)), phone.played)
        }

    @Test fun `a line rings itself where nobody heard the louder one, and waits for one that is still on its way`() =
        runTest {
            phone.silencer = Silencer.CAR
            phone.works = false
            val failed = proof()
            assertEquals(By.NOBODY, failed.ring().by)
            phone.works = true
            delay(5_000)
            failed.line(falling)
            assertEquals(By.SUKRARA, failed.prove(listOf(falling)).single().by)
            phone.stop("the next one")
            phone.played.clear()
            phone.comesOut = { false }
            val late = mutableListOf<DueRing>()
            val proof = RingProof(phone, clock = { currentTime }, later = { ring, _ -> late += ring })
            assertEquals(By.NOBODY, proof.ring().by)
            proof.line(falling)
            assertEquals("not yet", By.NOBODY, proof.prove(listOf(falling)).single().by)
            assertEquals("no second sound", listOf(own()), phone.played)
            phone.says(OwnRing.HEARD)
            assertEquals(setOf(low, falling), late.toSet())
        }

    @Test fun `a line shares the sound of a ring that goes before it, not of any`() =
        runTest {
            val proof = proof()
            launch {
                delay(200)
                proof.asked(AlertKind.NO_DATA)
            }
            assertEquals(By.ANDROID, proof.ring(pump).by)
            delay(2_000)
            proof.line(falling)
            assertEquals(By.SUKRARA, proof.prove(listOf(falling)).single().by)
        }

    @Test fun `a vibration does for a line that only vibrates, and for none that has a sound`() =
        runTest {
            for (loud in listOf(false, true)) {
                phone.played.clear()
                phone.chosen = { kind, alarm -> RingFacts(kind, alarm, sounds = loud && kind != AlertKind.LOW, usage = 4) }
                val proof = proof()
                val first = proof.ring()
                assertEquals("Android vibrates for it", By.ANDROID, first.by)
                delay(2_000)
                proof.line(falling)
                val rang = proof.prove(listOf(falling)).single()
                assertEquals("loud $loud", if (loud) By.SUKRARA else By.QUIET, rang.by)
                assertEquals("loud $loud", listOf(own(AlertKind.FALLING_FAST)).filter { loud }, phone.played)
            }
        }

    @Test fun `a line that shares a sound answers for itself alone`() =
        runTest {
            val proof = proof()
            launch {
                delay(200)
                proof.asked(AlertKind.LOW)
            }
            assertEquals(By.ANDROID, proof.ring().by)
            delay(3_000)
            proof.line(falling)
            proof.expect(pump)
            assertEquals(listOf(By.QUIET, By.SUKRARA), proof.prove(listOf(falling, pump)).map { it.by })
            assertEquals(listOf(own(AlertKind.NO_DATA)), phone.played)
        }

    /** A slow phone: the louder one's sound comes right after the line did, by Sukrara's player or by Android's. */
    @Test fun `a line never cuts off a louder sound that was on its way`() =
        runTest {
            for (android in listOf(false, true)) {
                phone.stop("the next one")
                phone.played.clear()
                phone.comesOut = { false }
                val proof = proof()
                assertEquals(By.NOBODY, proof.ring().by)
                proof.line(falling)
                delay(1)
                if (android) assertTrue(proof.asked(AlertKind.LOW)) else phone.says(OwnRing.HEARD)
                assertEquals("Android's $android", By.QUIET, proof.prove(listOf(falling)).single().by)
                assertEquals("Android's $android", listOf(own()), phone.played)
            }
        }

    /** Its sound is seen up to half a second after it began: an answer in between has stopped it. */
    @Test fun `an answer right as the louder one sounds leaves the line to ring`() =
        runTest {
            val proof = proof()
            launch {
                delay(210)
                proof.asked(AlertKind.LOW)
                delay(10)
                proof.stop(low.slot)
            }
            assertEquals(By.ANDROID, proof.ring().by)
            delay(2_000)
            proof.line(falling)
            assertEquals(By.SUKRARA, proof.prove(listOf(falling)).single().by)
        }

    @Test fun `a test alert's sound is none of a real alert's`() =
        runTest {
            val proof = proof()
            val test = DueRing(DueRing.TEST, AlertKind.VERY_LOW, alarm = true)
            launch {
                delay(200)
                proof.asked(AlertKind.VERY_LOW)
            }
            assertEquals(By.ANDROID, proof.ring(test).by)
            assertEquals(By.SUKRARA, proof.ring(low).by)
        }

    /** Nothing asks for a tone picked in Android's settings: its player is seen to start. */
    @Test fun `Close on a tone picked in Android's settings goes by when that was seen to start`() =
        runTest {
            phone.chosen = { kind, alarm -> RingFacts(kind, alarm, usage = 4, asksUs = false) }
            for ((ms, due) in listOf(RingProof.ENOUGH_MS - 100 to setOf(low.slot), RingProof.ENOUGH_MS + 100 to emptySet<String>())) {
                phone.sounds = 0
                val proof = proof()
                val from = currentTime
                launch {
                    delay(900)
                    phone.sounds = 1
                }
                assertEquals(By.ANDROID, proof.ring().by)
                delay(from + 900 + ms - currentTime)
                assertEquals("$ms ms", due, proof.close(low.slot))
            }
        }

    /** Sukrara's own sound is a new alarm sound on the phone too, all there is of one that the person chose. */
    @Test fun `Sukrara's own sound, stopped by an answer as it starts, never passes for Android's`() =
        runTest {
            phone.silencer = Silencer.CAR
            phone.chosen = { kind, alarm -> RingFacts(kind, alarm, usage = 4, asksUs = false) }
            phone.comesOut = { false }
            phone.starting = { phone.sounds = 1 }
            val proof = proof()
            proof.expect(pump)
            proof.expect(low)
            launch {
                delay(RingProof.PLAYS_MS + 500)
                proof.stop(low.slot)
            }
            assertEquals(listOf(By.STOPPED, By.QUIET), proof.prove(listOf(pump, low)).map { it.by })
        }

    /** #39: *Very low* at notification volume here, and nobody answers it on the wearer's phone. */
    @Test fun `an escalated very low rings as the alarm it is, whatever has become of the plain one's sound`() =
        runTest {
            phone.silencer = Silencer.CAR
            val plain = veryLow.copy(alarm = false)
            for (late in listOf(false, true)) {
                val proof = proof()
                phone.played.clear()
                phone.comesOut = { false }
                assertEquals(By.NOBODY, proof.ring(plain).by)
                delay(3_000)
                if (late) {
                    phone.says(OwnRing.HEARD)
                    phone.heard!!()
                    delay(2_000)
                }
                phone.comesOut = { true }
                assertEquals(By.SUKRARA, proof.ring(veryLow).by)
                assertEquals("came out late: $late", 2, phone.played.size)
                delay(60_000)
            }
            // the plain one's next try waits for the escalated one's
            val proof = proof()
            phone.played.clear()
            phone.comesOut = { false }
            assertEquals(By.NOBODY, proof.ring(veryLow).by)
            assertEquals(By.NOBODY, proof.ring(plain).by)
            assertEquals(1, phone.played.size)
        }

    @Test fun `of two equals the later waits for the same sound, never for another`() =
        runTest {
            phone.silencer = Silencer.CAR
            phone.comesOut = { false }
            val late = mutableListOf<DueRing>()
            val proof = RingProof(phone, clock = { currentTime }, later = { ring, _ -> late += ring })
            val empty = pump.copy(slot = "pump_empty")
            assertEquals(By.NOBODY, proof.ring(pump).by)
            assertEquals(By.NOBODY, proof.ring(empty).by)
            assertEquals("the first one's next try", By.NOBODY, proof.ring(pump).by)
            assertEquals(listOf(own(AlertKind.NO_DATA)), phone.played)
            phone.says(OwnRing.HEARD)
            assertEquals(setOf(pump, empty), late.toSet())
            // a high's sound says nothing of a low, nor the other way round
            val high = low.copy(kind = AlertKind.HIGH)
            for ((first, then) in listOf(high to low, low to high)) {
                delay(60_000)
                phone.played.clear()
                proof.ring(first)
                proof.ring(then)
                assertEquals(listOf(first.kind, then.kind), phone.played.map { it.kind })
            }
        }

    @Test fun `a sound that came out late is none for an alert that comes after it`() =
        runTest {
            phone.silencer = Silencer.CAR
            phone.comesOut = { false }
            val proof = proof()
            assertEquals(By.NOBODY, proof.ring(low).by)
            phone.says(OwnRing.HEARD)
            phone.heard!!()
            delay(3_000)
            phone.comesOut = { true }
            assertEquals(By.SUKRARA, proof.ring(pump).by)
            assertEquals(listOf(AlertKind.LOW, AlertKind.NO_DATA), phone.played.map { it.kind })
        }

    @Test fun `a sound that another one ends before anybody hears it isn't answered`() =
        runTest {
            phone.silencer = Silencer.CAR
            phone.comesOut = { false }
            val proof = proof()
            proof.expect(low)
            launch {
                delay(RingProof.EXPECTED_MS + 500)
                assertTrue(proof.asked(AlertKind.HIGH))
            }
            val rang = proof.prove(listOf(low)).single()
            assertEquals(rang.words, By.NOBODY, rang.by)
        }

    /** *Send a test alert*, whatever alert it tries. */
    @Test fun `a test alert waits for a real one, and none waits for a test`() =
        runTest {
            phone.silencer = Silencer.CAR
            phone.comesOut = { false }
            val test = DueRing(DueRing.TEST, AlertKind.VERY_LOW, alarm = true)
            val proof = proof()
            proof.expect(low)
            val sent =
                async {
                    delay(RingProof.EXPECTED_MS + 500)
                    proof.ring(test)
                }
            launch {
                delay(RingProof.EXPECTED_MS + 3_000)
                phone.says(OwnRing.HEARD)
            }
            assertEquals(By.SUKRARA, proof.prove(listOf(low)).single().by)
            assertEquals(By.QUIET, sent.await().by)
            assertEquals(listOf(own()), phone.played)
            delay(60_000)
            phone.played.clear()
            val alone = async { proof.ring(test) }
            delay(RingProof.EXPECTED_MS + 500)
            assertEquals(By.NOBODY, proof.ring(low).by)
            assertEquals(listOf(AlertKind.VERY_LOW, AlertKind.LOW), phone.played.map { it.kind })
            assertEquals(By.NOBODY, alone.await().by)
        }

    /** *No data*, *Sensor ended* and the pump alarms have one sound. */
    @Test fun `Android's sound of a pump alarm isn't the No data's that is on its way`() =
        runTest {
            phone.silencer = Silencer.CAR
            phone.comesOut = { false }
            val late = mutableListOf<DueRing>()
            val proof = RingProof(phone, clock = { currentTime }, later = { ring, _ -> late += ring })
            assertEquals(By.NOBODY, proof.ring(DueRing("no_data", AlertKind.NO_DATA, alarm = true)).by)
            proof.expect(pump)
            assertTrue(proof.asked(AlertKind.NO_DATA))
            assertEquals(emptyList<DueRing>(), late)
        }

    @Test fun `a sound that comes late where Android lets nobody hear it stops, and still rings again`() =
        runTest {
            phone.silencer = Silencer.CAR
            phone.comesOut = { false }
            val late = mutableListOf<DueRing>()
            val proof = RingProof(phone, clock = { currentTime }, later = { ring, _ -> late += ring })
            proof.ring()
            phone.audible = false
            phone.says(OwnRing.HEARD)
            assertFalse(phone.sounding)
            assertEquals(emptyList<DueRing>(), late)
        }

    @Test fun `a player that can't sound is said so at once`() =
        runTest {
            phone.silencer = Silencer.CAR
            phone.comesOut = { false }
            launch {
                delay(RingProof.EXPECTED_MS + 500)
                phone.says(OwnRing.NONE)
            }
            val rang = proof().ring()
            assertEquals(By.NOBODY, rang.by)
            assertTrue(rang.words, "couldn't sound" in rang.words)
            assertTrue("$currentTime ms", currentTime < RingProof.EXPECTED_MS + 700)
        }

    @Test fun `an answer or Android's own sound while Sukrara's is on its way ends the wait`() =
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
