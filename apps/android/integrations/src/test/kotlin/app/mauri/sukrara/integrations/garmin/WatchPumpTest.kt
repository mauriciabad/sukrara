// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.garmin

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.pump.OverrideKind
import app.mauri.sukrara.graph.CardWords
import app.mauri.sukrara.graph.PumpCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The watch's pump ([WatchPump.of]) from the card's: its times, its active insulin, its state in the card's words. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WatchPumpTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val words = CardWords.of(app.resources)
    private val now = 1_794_823_776L

    private fun card(
        states: List<PumpCard.State> = emptyList(),
        t: Long = now - 120,
        sendsIob: Boolean = true,
    ) = PumpCard(t = t, iob = 2.4123, sendsIob = sendsIob, rate = 0.8, states = states, stale = 900, lost = 3600)

    @Test
    fun noPumpCardNoPump() {
        assertNull(WatchPump.of(null, now, GlucoseUnit.MGDL, words))
    }

    @Test
    fun itsTimesAndActiveInsulin() {
        val w = WatchPump.of(card(), now, GlucoseUnit.MGDL, words)!!
        assertEquals(now - 120, w.t)
        assertEquals(now - 120 + 900, w.old)
        assertEquals(now - 120 + 3600, w.lost)
        assertEquals(2.4123, w.iob!!, 1e-9)
        assertNull(w.mode)
    }

    @Test
    fun aSourceWithoutActiveInsulinSendsNone() {
        assertNull(WatchPump.of(card(sendsIob = false), now, GlucoseUnit.MGDL, words)!!.iob)
    }

    @Test
    fun theStateInTheCardsWords() {
        val more = PumpCard.State(OverrideKind.More, since = now - 600, end = now + 1800, percent = 135.0)
        val sleep = PumpCard.State(OverrideKind.Sleep, since = now - 3600)
        val w = WatchPump.of(card(listOf(more, sleep)), now, GlucoseUnit.MGDL, words)!!
        // the most important state, its value as the card's slot says it, its set end
        assertEquals(WatchPump.Mode("more", "+35%", now + 1800), w.mode)
        val paused = PumpCard.State(OverrideKind.Paused, since = now - 600)
        assertEquals(
            WatchPump.Mode("paused", words.pumpPaused, null),
            WatchPump.of(card(listOf(paused)), now, GlucoseUnit.MGDL, words)!!.mode,
        )
        // her own name for a mode takes its place
        val named = WatchPump.of(card(listOf(sleep)), now, GlucoseUnit.MGDL, words, mapOf(OverrideKind.Sleep to "Night"))!!
        assertEquals("Night", named.mode!!.w)
    }

    @Test
    fun oldDataHasNoState() {
        val sleep = PumpCard.State(OverrideKind.Sleep, since = now - 3600)
        val w = WatchPump.of(card(listOf(sleep), t = now - 1000), now, GlucoseUnit.MGDL, words)!!
        assertNull(w.mode)
        assertEquals(2.4123, w.iob!!, 1e-9)
    }
}
