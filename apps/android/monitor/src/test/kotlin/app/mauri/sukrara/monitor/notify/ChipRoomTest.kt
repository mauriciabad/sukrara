// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.notify

import android.content.Context
import android.graphics.Typeface
import android.text.TextPaint
import android.util.TypedValue
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.graph.ArrowStyle
import app.mauri.sukrara.graph.BarParts
import app.mauri.sukrara.graph.BarText
import app.mauri.sukrara.graph.ChipRoom
import app.mauri.sukrara.graph.ClockText
import app.mauri.sukrara.graph.PumpGlance
import app.mauri.sukrara.monitor.LiveNotification
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import java.time.Instant
import java.util.Locale
import java.util.TimeZone

/**
 * The glucose never leaves the Live Update's chip: System UI doesn't draw a text too wide for it, so what goes out always
 * fits, at every text size, for every value with and without active insulin (docs/05 "Live Update chip").
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "en-rUS-w411dp-h891dp-420dpi")
class ChipRoomTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private val scales = listOf(1f, 1.15f, 1.3f, 1.5f, 2f)
    private val insulin = listOf(null, 0.0, 0.04, 0.4, 10.0, 2.4, 25.0, 0.25, 12.5, 28.5, -0.3, -1.2)
    private val zone = TimeZone.getDefault()
    private val locale = Locale.getDefault()

    @Before fun utc() = TimeZone.setDefault(TimeZone.getTimeZone("UTC"))

    @After fun restore() {
        TimeZone.setDefault(zone)
        Locale.setDefault(locale)
        ClockText.hour24Source = null
        RuntimeEnvironment.setFontScale(1f)
    }

    /** The widest this text is drawn (dp): the chip's 14 sp, semi-bold. */
    private fun width(s: String): Float {
        val dm = ctx.resources.displayMetrics
        val p = TextPaint(TextPaint.ANTI_ALIAS_FLAG)
        p.typeface = Typeface.create(Typeface.DEFAULT, 600, false)
        p.textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 14f, dm)
        return p.measureText(s) / dm.density
    }

    private fun chip(
        mgdl: Int,
        unit: GlucoseUnit = GlucoseUnit.MGDL,
        iob: Double? = null,
        now: Instant = Instant.parse("2026-01-14T12:00:00Z"),
        ageS: Long = 30,
    ): String? {
        val reading = Reading(now.minusSeconds(ageS), mgdl, 1.2, SourceId.Libre3)
        val state =
            GlucoseState.Initial.copy(
                spec = SourceSpec.YourSensor,
                latest = reading,
                recent = listOf(reading),
                sensor = SensorState.Active(null),
                monitoringStartedAt = now - Duration.ofHours(1),
            )
        val pump =
            iob?.let {
                PumpGlance(
                    PumpGlance.Fresh.LIVE,
                    now.epochSecond,
                    BarParts.units(it),
                    "0.85u/h",
                    null,
                    null,
                    "",
                    units = it,
                )
            }
        val prefs = NotificationPrefs(chip = true, promotionAllowed = true, unit = unit, pump = pump, shows = BarText.WITH_INSULIN)
        return LiveNotification(ctx).chipText(LiveNotificationContent.from(state, now, LiveNotification::face, prefs), now)
    }

    @Test fun `every value is in the chip at every text size, with active insulin only where it fits`() {
        for ((scale, tag) in scales.map { it to "en-US" } + scales.map { it to "es-ES" }) {
            RuntimeEnvironment.setFontScale(scale)
            Locale.setDefault(Locale.forLanguageTag(tag))
            for (unit in GlucoseUnit.entries) {
                for (mgdl in listOf(39, 54, 98, 101, 124, 188, 388, 400, 401)) {
                    val alone = chip(mgdl, unit)
                    for (iob in insulin) {
                        val shown = chip(mgdl, unit, iob)
                        val what = "$mgdl $unit $iob at $scale: $shown"
                        assertEquals(what, alone == null, shown == null)
                        if (shown == null) {
                            // the number is the icon then: only at the largest text
                            assertTrue(what, scale >= 2f)
                            continue
                        }
                        val both = iob?.let { "$alone ${BarParts.units(it)}" } ?: alone
                        assertTrue(what, shown == alone || shown == both)
                        assertTrue(what, width(shown) <= ChipRoom.MAX - ChipRoom.SLACK)
                        if (scale == 1f) assertEquals("nothing goes at the default size", both, shown)
                    }
                }
            }
        }
    }

    @Test fun `active insulin gives way, the glucose stays`() {
        RuntimeEnvironment.setFontScale(1.3f)
        assertEquals("124", chip(124, iob = 12.5))
        assertEquals("10.1", chip(182, GlucoseUnit.MMOL, 12.5))
        assertEquals("LO", chip(39, iob = 0.25))
        // without room for its widest it is never there: it doesn't come and go with a reading
        RuntimeEnvironment.setFontScale(1.15f)
        assertEquals("124", chip(124, iob = 2.4))
        assertEquals("124", chip(124, iob = 12.5))
    }

    @Test fun `an old reading's time loses its day, then its AM or PM, never itself`() {
        // 00:05 on Thursday, the reading from Wednesday 23:58
        val midnight = Instant.parse("2026-01-15T00:05:00Z")
        for ((tag, hour24) in listOf("en-US" to true, "en-US" to false, "es-ES" to true, "es-ES" to false)) {
            Locale.setDefault(Locale.forLanguageTag(tag))
            ClockText.hour24Source = { hour24 }
            for (scale in scales) {
                RuntimeEnvironment.setFontScale(scale)
                val shown = chip(124, now = midnight, ageS = 7 * 60)
                val what = "$tag $hour24 at $scale: $shown"
                if (shown == null) {
                    // the number, struck through, is the icon then
                    assertTrue(what, scale >= 1.5f)
                    continue
                }
                assertTrue(what, (if (hour24) "23:58" else "11:58") in shown)
                assertTrue(what, width(shown) <= ChipRoom.MAX - ChipRoom.SLACK)
            }
        }
        RuntimeEnvironment.setFontScale(1f)
        Locale.setDefault(Locale.US)
        ClockText.hour24Source = { false }
        assertEquals("the day and the time don't fit even at the default size", 0, chip(124, now = midnight, ageS = 420)!!.indexOf("11:58"))
    }

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h640dp-xhdpi")
    fun `no room beside the clock for the number itself, so it goes in the icon`() {
        RuntimeEnvironment.setFontScale(2f)
        assertNull(chip(124))
        RuntimeEnvironment.setFontScale(1f)
        assertEquals("124", chip(124, iob = 2.4))
    }

    @Test fun `the number as the icon keeps clear of the edges System UI cuts`() {
        for (text in listOf("98", "124", "388", "22.2", "10,1", "LO", "HI")) {
            val look = LiveNotification.face(GlucoseState.Initial, Instant.EPOCH, GlucoseUnit.MGDL).copy(text = text)
            val icon = ChipRoom.icon(look, ArrowStyle.TURNING)
            val edge = (ChipRoom.ICON_PX * (1 - ChipRoom.ICON_SEEN) / 2).toInt() - 1
            val seen = edge until ChipRoom.ICON_PX - edge
            var ink = 0
            for (x in 0 until icon.width) {
                for (y in 0 until icon.height) {
                    if (icon.getColor(x, y).alpha() < 0.1f) continue
                    ink++
                    assertTrue("$text: ink at $x, $y", x in seen && y in seen)
                }
            }
            assertTrue("$text is drawn", ink > 200)
        }
    }

    /**
     * What Android 17's emulator drew and didn't (2026-12-16, Roboto, a clock of 5 digits): the screen, the clock, the
     * camera in its corner, the widest text drawn and the narrowest left out, in dp. Never more room than it has.
     */
    @Test fun `never more room than Android 17 gives`() {
        val measured =
            listOf(
                listOf(411.4f, 35.8f, 0f, 69.7f, 90.7f),
                listOf(411.4f, 41.6f, 0f, 73.9f, 74.7f),
                listOf(411.4f, 47.6f, 0f, 73.5f, 74.7f),
                listOf(411.4f, 55.7f, 0f, 73.9f, 80.0f),
                listOf(411.4f, 66.7f, 0f, 66.7f, 87.6f),
                listOf(411.4f, 66.7f, 51.8f, 44.6f, 51.8f),
                listOf(320f, 35.9f, 0f, 55.1f, 63.1f),
                listOf(320f, 47.7f, 0f, 37.3f, 47.7f),
                listOf(320f, 55.7f, 0f, 37.3f, 43.6f),
                listOf(320f, 66.4f, 0f, 25.8f, 29.6f),
                listOf(320f, 35.9f, 40.3f, 35.9f, 52.4f),
                listOf(320f, 47.7f, 40.3f, 22.5f, 32.0f),
                listOf(320f, 66.4f, 40.3f, 0f, 25.8f),
            )
        for ((screen, clock, camera, drawn, dropped) in measured) {
            val room = ChipRoom.room(screen, clock, corner = 0f, camera = (0f to camera).takeIf { camera > 0f })
            assertTrue("$screen dp, clock $clock, camera $camera: room $room, dropped $dropped", room < dropped)
            assertTrue("$screen dp, clock $clock, camera $camera: room $room, drawn $drawn", room > drawn - 20)
        }
    }

    @Test fun `a phone with a smaller limit, rounder corners or a camera in the middle has less room`() {
        assertEquals(70f, ChipRoom.room(411.4f, 36f), 0.01f)
        assertEquals("a tablet's wider limit isn't used", 70f, ChipRoom.room(800f, 36f, limit = 98f), 0.01f)
        assertEquals(56f, ChipRoom.room(411.4f, 36f, limit = 60f), 0.01f)
        assertEquals(58f, ChipRoom.room(411.4f, 36f, camera = 178f to 233f), 0.01f)
        assertTrue(ChipRoom.room(411.4f, 60f, corner = 20f) < ChipRoom.room(411.4f, 60f, corner = 0f))
    }
}
