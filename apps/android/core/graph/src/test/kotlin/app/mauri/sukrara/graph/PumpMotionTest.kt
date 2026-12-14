// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.pump.OverrideKind
import app.mauri.sukrara.core.model.pump.PumpFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The pump card's slots in motion on the app panel (docs/54 G7, [SlotTrack]): the first picture still, a slot coming in
 * grows and fades in, one going fades out where it was, the others slide, a pause past its end turns from ring to
 * square, all settled after [SlotTrack.DURATION_MS].
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PumpMotionTest {
    private val now = Scenes.NOW
    private val w by lazy { Scenes.words() }

    private fun state(
        kind: OverrideKind,
        end: Long?,
        flow: PumpFlow = PumpFlow.Paused,
    ): SlotItem.State {
        val p = PumpCard(now - 60, 2.4, rate = 0.8, flow = flow, states = listOf(PumpCard.State(kind, now - 900, end)))
        val slot = PumpSlots.of(p, now, GlucoseUnit.MGDL, w).single()
        return SlotItem.State(slot, PumpSlots.inks(slot.kind, GraphPalette.of(false), PumpRgb.of(GraphPalette.of(false).bg)))
    }

    private val last by lazy {
        SlotItem.Last(LastTreatment.Info(Scenes.treatment("carbs", app.mauri.sukrara.core.model.TreatmentKind.Carbs, 30.0, 600), null))
    }

    @Test
    fun theFirstPictureIsStill() {
        val t = SlotTrack()
        val f = t.frame(listOf(last), listOf(100f), 1_000)
        assertEquals(1f, f.single().alpha)
        assertEquals(1f, f.single().scale)
        assertFalse(t.running)
    }

    @Test
    fun aTransitionNoFrameFinishesStopsAskingForFrames() {
        val t = SlotTrack()
        t.frame(listOf(last), listOf(100f), 1_000)
        // a state comes in, then the slots stop being drawn mid-move (the pump gone): the frames still stop
        t.frame(listOf(state(OverrideKind.Paused, now + 600), last), listOf(100f, 50f), 2_000)
        assertTrue(t.runningAt(2_100))
        assertTrue(t.running)
        assertFalse(t.runningAt(2_000 + 2 * SlotTrack.DURATION_MS))
    }

    @Test
    fun aSlotComesInTheOthersSlideAndOneGoes() {
        val t = SlotTrack()
        val paused = state(OverrideKind.Paused, now + 600)
        t.frame(listOf(last), listOf(100f), 1_000)
        // a state comes in at 100, the treatment slides to 50
        val mid = t.frame(listOf(paused, last), listOf(100f, 50f), 2_000)
        assertTrue(t.running)
        val coming = mid.first { it.item == paused }
        assertEquals(0f, coming.alpha)
        assertEquals(0.6f, coming.scale, 0.001f)
        assertEquals(100f, mid.first { it.item == last }.x)
        val done = t.frame(listOf(paused, last), listOf(100f, 50f), 2_000 + SlotTrack.DURATION_MS)
        assertFalse(t.running)
        assertEquals(1f, done.first { it.item == paused }.alpha)
        assertEquals(50f, done.first { it.item == last }.x)
        // the state goes: it fades out where it was, under the others
        val going = t.frame(listOf(last), listOf(100f), 3_000).first()
        assertNull(going.index)
        assertEquals(paused, going.item)
        assertEquals(1f, going.alpha)
        assertEquals(1, t.frame(listOf(last), listOf(100f), 3_000 + SlotTrack.DURATION_MS).size)
    }

    @Test
    fun aPausePastItsEndTurnsFromRingToSquare() {
        val t = SlotTrack()
        val ring = state(OverrideKind.Paused, now + 600)
        val square = state(OverrideKind.PauseOver, null, PumpFlow.PauseOver)
        t.frame(listOf(ring), listOf(100f), 1_000)
        assertEquals(0f, t.frame(listOf(square), listOf(100f), 2_000).single().square)
        val half = t.frame(listOf(square), listOf(100f), 2_000 + SlotTrack.DURATION_MS / 3).single().square!!
        assertTrue("squareness $half", half > 0f && half < 1f)
        assertEquals(1f, t.frame(listOf(square), listOf(100f), 2_000 + SlotTrack.DURATION_MS).single().square)
    }
}
