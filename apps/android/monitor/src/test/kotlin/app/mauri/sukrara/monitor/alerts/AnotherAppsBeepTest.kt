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
import org.junit.Test

/**
 * #431: Android withholds an alert's sound while another app listens, and that app beeps itself: Google's recogniser for 0.3 to 0.7 s, as
 * it ends, with the usage of a notification's sound (measured on Android 14 and 16). A beep is no alert, whenever Sukrara started and
 * whatever kept Android quiet.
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

    /** When the beep begins, from the post on (ms): told to stop for an alert, the recogniser beeps from right before it to right after. */
    private val beeps = listOf(-500L, -100L, 0L, 200L, 300L, 500L, 900L)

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
            delay(at + 500)
            phone.sounds++
            delay(ms)
            phone.sounds--
        }
        delay(500)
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
                    for (at in beeps) for (ms in listOf(300L, 700L)) {
                        ours(alert, beside(proof(), alert, at, ms), "${alert.kind}, $why, a beep of $ms ms, $at ms from the post")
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

    @Test fun `nor does a beep pass for a sound the person chose in Android's settings`() =
        runTest {
            phone.chosen = { kind, alarm -> RingFacts(kind, alarm, asksUs = false, usage = if (alarm) 4 else 10) }
            for (alert in alerts) {
                for (why in silencers) {
                    phone.silencer = why
                    for (at in beeps) for (ms in listOf(300L, 700L)) {
                        ours(alert, beside(proof(), alert, at, ms), "${alert.kind}, $why, a beep of $ms ms, $at ms from the post")
                    }
                }
            }
        }
}
