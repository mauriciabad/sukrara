// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.monitor.alerts.Rang.By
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
 * #431: Android withholds an alert's sound while another app listens, and that app beeps itself: Google's recogniser for 0.3 to 0.7 s, as
 * it starts and as it ends, with the usage of a notification's sound (measured on Android 14 and 16). A beep is no alert, whenever Sukrara
 * started, whatever kept Android quiet and wherever in the wait it comes.
 */
class AnotherAppsBeepTest {
    private val phone = FakeRingPhone()

    /** A very low, a low at notification volume and *No data*. */
    private val alerts =
        listOf(
            DueRing("level", AlertKind.VERY_LOW, alarm = true),
            DueRing("level", AlertKind.LOW, alarm = false),
            DueRing("no_data", AlertKind.NO_DATA, alarm = false),
        )

    /**
     * When the beep begins, from the post on (ms): told to stop for an alert, the recogniser beeps from right before it to right after;
     * ending by itself at any moment (the low that stayed silent: 1.6 s). The wait is over after 3 s, or 4.
     */
    private val beeps = listOf(-700L, -100L, 0L, 200L, 300L, 500L, 900L, 1_600L, 2_500L, 2_900L, 3_500L, 3_900L)

    private val silencers = listOf(null, Silencer.UNLOCKED, Silencer.CAR)

    private fun TestScope.proof() = RingProof(phone, clock = { currentTime })

    private fun RingProof.expect(ring: DueRing) = expect(ring.slot, "channel", ring.kind, ring.alarm)

    /** Android withholds [alert]'s sound, and another app beeps [at] ms after the post for [ms]. */
    private suspend fun TestScope.beside(
        proof: RingProof,
        alert: DueRing,
        at: Long,
        ms: Long,
    ): Rang {
        phone.played.clear()
        launch {
            delay(at + 700)
            phone.sounds++
            delay(ms)
            phone.sounds--
        }
        delay(700)
        proof.expect(alert)
        return proof.prove(listOf(alert)).single().also { delay(60_000) }
    }

    /** Whatever beeps, [rang] is Sukrara's own ring of [alert], once. */
    private fun ours(
        alert: DueRing,
        rang: Rang,
        what: String,
    ) {
        assertEquals("$what: ${rang.words}", By.SUKRARA, rang.by)
        assertEquals(what, listOf(alert.kind), phone.played.map { it.kind })
    }

    @Test fun `beside another app's beep the first alert after a start rings with Sukrara's own player`() =
        runTest {
            for (alert in alerts) {
                for (why in silencers) {
                    phone.silencer = why
                    for (at in beeps) {
                        for (ms in listOf(300L, 700L)) {
                            ours(alert, beside(proof(), alert, at, ms), "${alert.kind}, $why, a beep of $ms ms, $at ms from the post")
                        }
                    }
                }
            }
        }

    @Test fun `and so does a later one`() =
        runTest {
            for (alert in alerts) {
                val proof = proof()
                proof.expect(alert)
                proof.asked(alert.kind)
                assertEquals(By.ANDROID, proof.prove(listOf(alert)).single().by)
                delay(5 * 60_000)
                for (at in beeps) ours(alert, beside(proof, alert, at, 700), "${alert.kind}, $at ms from the post")
            }
        }

    /** A sound that nothing asks Sukrara for: all there is of it is that it plays. */
    private fun chosenInAndroidsSettings() {
        phone.chosen = { kind, alarm -> RingFacts(kind, alarm, asksUs = false, usage = if (alarm) 4 else 10) }
    }

    @Test fun `nor does a beep pass for a sound the person chose in Android's settings`() =
        runTest {
            chosenInAndroidsSettings()
            for (alert in alerts) {
                for (why in silencers) {
                    phone.silencer = why
                    for (at in beeps) {
                        for (ms in listOf(300L, 700L)) {
                            ours(alert, beside(proof(), alert, at, ms), "${alert.kind}, $why, a beep of $ms ms, $at ms from the post")
                        }
                    }
                }
            }
        }

    /** An app that dictates again and again: a beep as it starts to listen, and another as it ends. */
    @Test fun `nor do many beeps, one after the other`() =
        runTest {
            for (chosen in listOf(false, true)) {
                if (chosen) chosenInAndroidsSettings()
                for (alert in alerts) {
                    phone.played.clear()
                    val proof = proof()
                    proof.expect(alert)
                    val beeps =
                        launch {
                            repeat(20) {
                                phone.sounds = 1
                                delay(700)
                                phone.sounds = 0
                                delay(200)
                            }
                        }
                    val from = currentTime
                    ours(alert, proof.prove(listOf(alert)).single(), "${alert.kind}, chosen: $chosen")
                    assertTrue("${currentTime - from} ms", currentTime - from <= RingProof.PLAYS_MS + RingProof.ENOUGH_MS)
                    beeps.join()
                    delay(60_000)
                }
            }
        }

    /** From the first ring on, and with a beep before it or none. */
    @Test fun `where Android plays the sound the person chose it is heard once`() =
        runTest {
            chosenInAndroidsSettings()
            for (length in listOf(null, 400L, 4_000L)) {
                phone.length = length
                val lasts = length ?: 2_000
                for (alert in alerts) {
                    for (beep in listOf(0L, 700L)) {
                        val proof = proof()
                        repeat(2) {
                            val from = currentTime
                            proof.expect(alert)
                            launch {
                                phone.players += "a beep"
                                delay(beep)
                                phone.players -= "a beep"
                            }
                            launch {
                                delay(900)
                                phone.players += "Android"
                                delay(lasts)
                                phone.players -= "Android"
                            }
                            val rang = proof.prove(listOf(alert)).single()
                            assertEquals("${alert.kind}, $length ms long, a beep of $beep ms: ${rang.words}", By.ANDROID, rang.by)
                            assertTrue("${currentTime - from} ms", currentTime - from <= 900 + minOf(lasts, RingProof.ENOUGH_MS))
                            delay(60_000)
                        }
                    }
                }
            }
            assertEquals(emptyList<Any>(), phone.played)
        }

    @Test fun `a sound that is over before the one the person chose would be isn't that one`() =
        runTest {
            chosenInAndroidsSettings()
            for ((length, ms) in listOf(700L to 400L, 1_500L to 1_200L, 30_000L to 1_300L)) {
                phone.length = length
                for (alert in alerts) ours(alert, beside(proof(), alert, 900, ms), "${alert.kind}, $ms ms of $length")
            }
        }

    /** A busy phone: the wait is almost over as Android's sound begins. */
    @Test fun `the sound the person chose is heard once also where it begins late`() =
        runTest {
            chosenInAndroidsSettings()
            phone.length = 4_000
            for (alert in alerts) {
                val proof = proof()
                proof.expect(alert)
                launch {
                    delay(3_500)
                    phone.sounds = 1
                    delay(4_000)
                    phone.sounds = 0
                }
                assertEquals("${alert.kind}", By.ANDROID, proof.prove(listOf(alert)).single().by)
                delay(60_000)
            }
            assertEquals(emptyList<Any>(), phone.played)
        }

    /** Android Auto says whether a car is connected, and may have to start for it: 0.4 s after the 0.6 s that a normal ring gets. */
    private object Slow : AndroidCalls {
        override val stuck = false

        override suspend fun <T> run(
            late: () -> Unit,
            block: () -> T,
        ): T {
            delay(400)
            return block()
        }
    }

    @Test fun `the sound the person chose is heard once also where it begins while another app is asked about a car`() =
        runTest {
            chosenInAndroidsSettings()
            for (alert in alerts) {
                for (lasts in listOf(300L, 500L, 900L, 1_300L)) {
                    phone.length = lasts
                    for (at in 500L..1_100L step 25) {
                        val proof = RingProof(phone, clock = { currentTime }, others = Slow)
                        proof.expect(alert)
                        launch {
                            delay(at)
                            phone.sounds = 1
                            delay(lasts)
                            phone.sounds = 0
                        }
                        val rang = proof.prove(listOf(alert)).single()
                        assertEquals("${alert.kind}, $lasts ms long, $at ms after the post: ${rang.words}", By.ANDROID, rang.by)
                        delay(60_000)
                    }
                }
            }
            assertEquals(emptyList<Any>(), phone.played)
        }

    /** Each a player of its own, and no look falls between two. */
    @Test fun `short sounds one right after the other aren't one long one`() =
        runTest {
            chosenInAndroidsSettings()
            phone.length = 4_000
            for (alert in alerts) {
                phone.played.clear()
                val proof = proof()
                proof.expect(alert)
                val beeps =
                    launch {
                        repeat(9) {
                            phone.players = setOf(it)
                            delay(700)
                        }
                        phone.players = emptySet()
                    }
                ours(alert, proof.prove(listOf(alert)).single(), "${alert.kind}")
                beeps.join()
                delay(60_000)
            }
        }

    /** A *Very low* with a sound of Android's settings sounds, and Android withholds *No data*, which comes once that is known. */
    @Test fun `a milder alert after the first second of a sound the person chose has to be heard itself`() =
        runTest {
            phone.chosen = { kind, alarm -> RingFacts(kind, alarm, asksUs = kind != AlertKind.VERY_LOW, usage = if (alarm) 4 else 10) }
            val (veryLow, _, noData) = alerts
            phone.length = 8_000
            val proof = proof()
            proof.expect(veryLow)
            launch {
                delay(900)
                phone.sounds = 1
                delay(8_000)
                phone.sounds = 0
            }
            assertEquals(By.ANDROID, proof.prove(listOf(veryLow)).single().by)
            proof.expect(noData)
            ours(noData, proof.prove(listOf(noData)).single(), "No data")
        }

    @Test fun `once Sukrara's own sound for another alert has failed, the one the person chose is heard once`() =
        runTest {
            chosenInAndroidsSettings()
            phone.works = false
            val proof = proof()
            val falling = DueRing("rate", AlertKind.FALLING_FAST, alarm = false)
            proof.expect(falling)
            assertEquals(By.NOBODY, proof.prove(listOf(falling)).single().by)
            phone.works = true
            val veryLow = alerts.first()
            proof.expect(veryLow)
            launch {
                delay(900)
                phone.sounds = 1
            }
            assertEquals(By.ANDROID, proof.prove(listOf(veryLow)).single().by)
            assertEquals(emptyList<Any>(), phone.played)
        }

    /** #377: *Falling fast* waits for Sukrara's own sound, which a slow phone lets out only as the *Very low* is posted. */
    @Test fun `Sukrara's own late sound for another alert isn't the one the person chose`() =
        runTest {
            chosenInAndroidsSettings()
            phone.comesOut = { it > 1 }
            val proof = proof()
            val falling = DueRing("rate", AlertKind.FALLING_FAST, alarm = false)
            proof.expect(falling)
            assertEquals(By.NOBODY, proof.prove(listOf(falling)).single().by)
            val its = phone.says
            val veryLow = alerts.first()
            proof.expect(veryLow)
            launch {
                delay(500)
                phone.sounds = 1
                its(OwnRing.COMING)
                delay(1_500)
                its(OwnRing.HEARD)
            }
            val rang = proof.prove(listOf(veryLow)).single()
            assertEquals(rang.words, By.SUKRARA, rang.by)
            assertEquals(listOf(AlertKind.FALLING_FAST, AlertKind.VERY_LOW), phone.played.map { it.kind })
        }

    /** System UI lets go of the last alert's player as the new one's starts. */
    @Test fun `the sound of an alert that takes the last one's place is the new one's`() =
        runTest {
            chosenInAndroidsSettings()
            val proof = proof()
            val alert = alerts.first()
            phone.players = setOf("the last alert's")
            proof.expect(alert)
            launch {
                delay(900)
                phone.players = setOf("the new one's")
            }
            assertEquals(By.ANDROID, proof.prove(listOf(alert)).single().by)
            assertEquals(emptyList<Any>(), phone.played)
        }

    @Test fun `answered while it is listened to, nothing of Sukrara's sounds`() =
        runTest {
            chosenInAndroidsSettings()
            val alert = alerts.first()
            val proof = proof()
            proof.expect(alert)
            launch {
                delay(900)
                phone.sounds = 1
                delay(300)
                proof.stop(alert.slot)
                phone.sounds = 0
            }
            assertEquals(By.QUIET, proof.prove(listOf(alert)).single().by)
            assertTrue("at once: $currentTime ms", currentTime <= 1_250)
            assertEquals(emptyList<Any>(), phone.played)
        }

    /** A phone that is slow right after a start: one sound at a time, and the first alert is heard. */
    @Test fun `the first ring after a start that Android plays late is handed over to it`() =
        runTest {
            for (alert in alerts) {
                phone.played.clear()
                val proof = proof()
                proof.expect(alert)
                assertEquals(By.SUKRARA, proof.prove(listOf(alert)).single().by)
                assertTrue(phone.sounding)
                delay(400)
                assertTrue("Android gets its sound", proof.asked(alert.kind))
                assertFalse("and Sukrara's stops", phone.sounding)
                assertEquals(1, phone.played.size)
                delay(60_000)
            }
        }
}
