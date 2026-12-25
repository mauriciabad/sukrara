// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.car

import android.graphics.Bitmap
import android.graphics.Color
import app.mauri.sukrara.core.model.CarChoices
import app.mauri.sukrara.core.model.CoverSize
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.graph.CoverLook
import app.mauri.sukrara.graph.CoverShape
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.RoundedFont
import app.mauri.sukrara.graph.cover
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

/** What really lies on the two pictures: the glucose only where [Faces] says (#366). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GlucosePainterTest {
    private val app = RuntimeEnvironment.getApplication()
    private val clock = FakeClock()
    private val cover = Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF336699.toInt()) }
    private val song = Song("Song", "Artist", null, 0, cover)

    private fun request(
        faces: Faces,
        size: CoverSize = CoverSize.ANY,
        song: Song? = this.song,
        letter: Char? = null,
    ): CoverRequest {
        val r = Reading(clock.instant, 124, null, SourceId.Libre3)
        val config = GraphConfig()
        val state = GlucoseState.Initial.copy(spec = SourceSpec.YourSensor, latest = r, recent = listOf(r))
        return CoverRequest(
            glucose = state,
            treatments = emptyList(),
            pump = PumpState.None,
            config = config,
            stored = emptyList(),
            older = emptyList(),
            cover = CarChoices(size = size).cover(config),
            song = song,
            faces = faces,
            wheel = WheelRule.of(state, clock.instant.epochSecond, null).takeIf { faces.bitmap == Face.Glucose },
            step = null,
            oldAt = null,
            written = "",
            letter = letter,
        )
    }

    private fun draws(test: suspend (GlucosePainter) -> Unit) =
        runTest { test(GlucosePainter(app, clock, StandardTestDispatcher(testScheduler))) }

    @Before fun setUp() = RoundedFont.init(app)

    @Test fun `apart, the car's own screens get the song's cover untouched`() =
        draws { p ->
            val c = p.paint(request(Faces(Face.Glucose, Face.Plain)))!!
            assertSame(cover, c.bitmap)
            assertFalse("the glucose is on the other", c.address.sameAs(cover))
            assertEquals(CoverShape.CROPPED.height(c.address.width), c.address.height)
            assertNotNull(c.accent)
            assertSame("without a cover a dark picture", DARK, p.paint(request(Faces(Face.Glucose, Face.Plain), song = null))!!.bitmap)
        }

    /** Android Auto's card may show the bitmap for a moment too: there *Whole cover*'s number would lose its first digit (docs/58). */
    @Test fun `with a number behind the wheel the car's own screens have it in the card's size, whatever the look`() =
        draws { p ->
            val both = request(Faces(Face.Glucose, Face.Glucose))
            val any = p.paint(both)!!
            assertNotNull(any.wheel)
            assertFalse(any.address.sameAs(any.bitmap))
            assertEquals("a square", any.bitmap.width, any.bitmap.height)
            val sides = any.bitmap.width * 2 / 10
            for (x in listOf(sides, any.bitmap.width - 1 - sides)) {
                val column = (0 until any.bitmap.height).map { any.bitmap.getPixel(x, it) }.toSet()
                assertEquals("nothing but the darkened cover at $x", true, column.all { Color.blue(it) >= Color.green(it) })
            }
            val graph = p.paint(both.copy(cover = CarChoices(look = CoverLook.GRAPH.key).cover(both.config)))!!
            assertTrue("the same in every look", any.bitmap.sameAs(graph.bitmap))
            val whole = p.paint(request(Faces(Face.Glucose, Face.Glucose), CoverSize.WHOLE))!!
            assertFalse(any.bitmap.sameAs(whole.bitmap))
        }

    @Test fun `a number that got old while it waited, or a new sensor's warm-up, is no number behind the wheel`() =
        draws { p ->
            val r = request(Faces(Face.Glucose, Face.Glucose))
            clock.advance(Duration.ofMinutes(1))
            assertNotNull(p.paint(r)!!.wheel)
            val warming = p.paint(r.copy(glucose = r.glucose.copy(sensor = SensorState.WarmingUp(readyAt = null))))!!
            assertSame("words in the number's place", cover, warming.bitmap)
            assertNull(warming.wheel)
            clock.advance(Duration.ofMinutes(5))
            val old = p.paint(r)!!
            assertSame(cover, old.bitmap)
            assertNull(old.wheel)
        }

    @Test fun `an old value gives the car no colour`() =
        draws { p ->
            val r = request(Faces(Face.Glucose, Face.Plain))
            clock.advance(Duration.ofMinutes(6))
            assertNull(p.paint(r)!!.accent)
        }

    @Test fun `a letter is on both pictures, with no glucose and no colour`() =
        draws { p ->
            val a = p.paint(request(Faces(Face.Plain, Face.Plain), letter = 'A'))!!
            val b = p.paint(request(Faces(Face.Glucose, Face.Glucose), letter = 'B'))!!
            assertSame(a.address, a.bitmap)
            assertFalse(a.address.sameAs(b.address))
            assertNull(b.accent)
        }
}
