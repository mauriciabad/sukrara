// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.car

import android.graphics.Bitmap
import app.mauri.sukrara.core.model.CarChoices
import app.mauri.sukrara.core.model.CoverSize
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.testing.FakeClock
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
        return CoverRequest(
            glucose = GlucoseState.Initial.copy(spec = SourceSpec.YourSensor, latest = r, recent = listOf(r)),
            treatments = emptyList(),
            pump = PumpState.None,
            config = config,
            stored = emptyList(),
            older = emptyList(),
            cover = CarChoices(size = size).cover(config),
            song = song,
            faces = faces,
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

    @Test fun `after a passed check both have the glucose, the car's own screens whole`() =
        draws { p ->
            val any = p.paint(request(Faces(Face.Glucose, Face.Glucose)))!!
            assertFalse(any.address.sameAs(any.bitmap))
            assertFalse(any.bitmap.sameAs(cover))
            val whole = p.paint(request(Faces(Face.Glucose, Face.Glucose), CoverSize.WHOLE))!!
            assertSame("one drawing for both", whole.address, whole.bitmap)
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
