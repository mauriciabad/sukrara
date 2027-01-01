// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.auto

import android.graphics.Color
import android.graphics.Rect
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalCoroutinesApi::class)
class FullAreaTest {
    @Test fun stalledWriterCannotPostponeFallbackWithMoreCallbacks() =
        runTest {
            var failures = 0
            val deadline = FrameDeadline(this) { failures++ }
            deadline.awaitPost()
            advanceTimeBy(5000)
            deadline.awaitPost()
            assertEquals(0, failures)
            advanceTimeBy(1001)
            assertEquals(1, failures)
        }

    @Test fun everyFrameAfterASuccessfulPostHasItsOwnDeadline() =
        runTest {
            var failures = 0
            val deadline = FrameDeadline(this) { failures++ }
            deadline.awaitPost()
            advanceTimeBy(100)
            deadline.posted()
            advanceTimeBy(7000)
            assertEquals(0, failures)
            deadline.awaitPost()
            advanceTimeBy(6001)
            assertEquals(1, failures)
        }

    @Test fun closingTheSurfaceCancelsItsFallbackOnReconnect() =
        runTest {
            var failures = 0
            val previous = CoroutineScope(coroutineContext + Job())
            FrameDeadline(previous) { failures++ }.awaitPost()
            advanceTimeBy(5000)
            previous.cancel()
            val current = FrameDeadline(this) { failures++ }
            current.awaitPost()
            advanceTimeBy(1001)
            current.posted()
            advanceTimeBy(6000)
            assertEquals(0, failures)
        }

    @Test fun onlyAUsableVisibleRegionEndsTheFallbackTimer() {
        for (area in listOf(null, Rect(), Rect(0, 0, 60, 800), Rect(450, 470, 600, 580), Rect(0, 800, 700, 900))) {
            assertNull(visibleRegion(500, 500, area))
        }
        assertEquals(Rect(0, 130, 500, 500), visibleRegion(500, 500, Rect(-10, 130, 550, 525)))
    }

    @Test fun theCardStaysStillWhileTheDropDisappearsAndReturns() {
        val shown = Rect(18, 132, 1137, 936)
        val hidden = Rect(18, 18, 1137, 936)
        for (area in listOf(shown, hidden, shown)) {
            assertEquals(shown, visibleRegion(1155, 954, area, shown))
        }
        assertEquals(Rect(18, 18, 1137, 936), hidden)
        assertEquals(shown, visibleRegion(1155, 954, shown, Rect()))
        assertEquals(shown, visibleRegion(1155, 954, shown, null))
        assertNull(visibleRegion(1155, 954, null, shown))
        assertNull(visibleRegion(1155, 954, Rect(), shown))
    }

    @Test fun aStableAreaNeverExpandsTheVisibleRegionOrPermitsAPartialReading() {
        val stable = Rect(18, 132, 1137, 936)
        val overlay = Rect(120, 18, 1100, 850)
        assertEquals(Rect(120, 132, 1100, 850), visibleRegion(1155, 954, overlay, stable))
        assertEquals(Rect(18, 132, 1137, 936), stable)
        assertNull(visibleRegion(1155, 954, Rect(0, 0, 1155, 100), stable))
        assertNull(visibleRegion(1155, 954, Rect(0, 0, 1155, 150), stable))
    }

    @Test fun noticesRespectHostInsetsAndDayNight() {
        val visible = Rect(20, 130, 480, 450)
        for (dark in listOf(false, true)) {
            val result = notice("No current reading. Check Sukrara on your phone when parked.", 500, 500, dark, visible)
            val background = if (dark) Color.BLACK else Color.WHITE
            val pixels = IntArray(500 * 500)
            result.getPixels(pixels, 0, 500, 0, 0, 500, 500)
            var ink = 0
            for ((i, pixel) in pixels.withIndex()) {
                if (pixel != background) {
                    assertTrue(visible.contains(i % 500, i / 500))
                    ink++
                }
            }
            assertTrue(ink > 200)
        }
    }
}
