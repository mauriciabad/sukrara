// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.widgets

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.LockAppearance
import app.mauri.sukrara.core.model.LockBackground
import app.mauri.sukrara.core.model.LockLook
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.graph.CardSurface
import app.mauri.sukrara.graph.ClockText
import app.mauri.sukrara.graph.GlucoseCard
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.GraphPalette
import app.mauri.sukrara.graph.LockHole
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.RoborazziTaskType
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration
import java.time.Instant
import java.util.Locale
import java.util.TimeZone
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Roborazzi goldens of the three widgets through [renderWidget] (synthetic readings only) at 2×2 and 4×2 on one phone:
 * light + dark × default + largest font (a taller cell) while fresh; stale (6 min) and hidden (25 min) in light; the
 * situations the owner checks against the PoC (#181, [situations]: high, low, no readings, no metrics, Spanish, each in
 * light and dark on the phone's dynamic colours); the lock-screen widget through [renderLockWidget] in its looks and
 * freshness steps. What a widget shows is pinned against the PoC by contracts/graph/widgets/poc.json; these show it.
 * Drawn into build/goldens; `verifyGoldens` compares them with goldens/.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class WidgetShotsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val now = Instant.parse("2026-10-27T08:00:00Z")
    private val savedZone = TimeZone.getDefault()
    private val savedLocale = Locale.getDefault()

    @Before
    fun setUp() {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        Locale.setDefault(Locale.US)
    }

    @After
    fun tearDown() {
        TimeZone.setDefault(savedZone)
        Locale.setDefault(savedLocale)
        ClockText.hour24Source = null
    }

    /** A synthetic day ending [age] before now (every 5 min, a slow wave around 140). */
    private fun frame(
        age: Duration,
        dark: Boolean,
        centre: Int = 140,
        rate: Double = 0.6,
    ): WidgetFrame {
        val end = now.minus(age)
        val readings =
            (288 downTo 0).map { i ->
                val t = end.minusSeconds(i * 300L)
                val v = centre + 60 * sin(2 * PI * i / 96.0) + 8 * sin(2 * PI * i / 11.0)
                Reading(t, v.roundToInt().coerceAtLeast(40), rate, SourceId("synthetic"))
            }
        val g =
            GlucoseState.Initial.copy(
                spec = SourceSpec.YourSensor,
                latest = readings.last(),
                recent = readings,
                sensor = SensorState.Active(now.plus(Duration.ofDays(6))),
            )
        return WidgetFrame(g, emptyList(), GraphConfig(), WidgetPlacements(), now, dark)
    }

    private fun shoot(
        kind: WidgetKind,
        cell: String,
        wDp: Float,
        hDp: Float,
        frame: WidgetFrame,
        name: String,
        overrides: WidgetOverrides = WidgetOverrides(),
        screen: WidgetScreen = WidgetScreen.PHONE,
    ) {
        val card = renderWidget(context, kind, wDp, hDp, frame, overrides, screen)
        val bmp = Bitmap.createBitmap(card.width, card.height, Bitmap.Config.ARGB_8888)
        Canvas(bmp).apply {
            // what the widget sits on: its dynamic background ([widgetPalette])
            drawColor(widgetPalette(context, frame.dark).bg)
            drawBitmap(card, 0f, 0f, null)
        }
        bmp.captureRoboImage("build/goldens/widget-${kind.name.lowercase()}-$cell-$name.png", roborazziOptions = GOLDEN)
        val description = describeCard(context, kind, frame, WidgetOverrides())
        assertTrue("$kind $name has a description", description.isNotBlank())
    }

    @Test
    fun `the description takes the value from the renderer's face`() {
        val seen = mutableListOf<CardSurface>()
        GlucoseCard.faceObserver = { surface, _ -> seen += surface }
        try {
            describeCard(context, WidgetKind.COMBINED, frame(Duration.ofMinutes(1), false), WidgetOverrides())
        } finally {
            GlucoseCard.faceObserver = null
        }
        assertTrue(CardSurface.WIDGET_DESCRIPTION in seen)
    }

    /**
     * The situations the owner compares with the PoC (#181), on the combined 4×2 and the value 2×1, light and dark: a
     * high rising, a low falling, no readings at all, the metrics turned off for this placement.
     */
    @Test
    fun situations() {
        for (dark in listOf(false, true)) {
            val look = if (dark) "dark" else "light"
            val high = frame(Duration.ofMinutes(1), dark, centre = 215, rate = 2.2)
            val low =
                frame(Duration.ofMinutes(1), dark, centre = 105, rate = -1.4).let { f ->
                    // the newest reading at 58: under the low band
                    val recent =
                        f.glucose.recent.dropLast(1) +
                            f.glucose.recent
                                .last()
                                .copy(mgdl = 58)
                    f.copy(glucose = f.glucose.copy(latest = recent.last(), recent = recent))
                }
            val none = frame(Duration.ofMinutes(1), dark).let { f -> f.copy(glucose = f.glucose.copy(latest = null, recent = emptyList())) }
            for ((kind, cell, w, h) in listOf(Cell(WidgetKind.COMBINED, "4x2", 320f, 170f), Cell(WidgetKind.VALUE, "2x1", 170f, 80f))) {
                shoot(kind, cell, w, h, high, "high-$look")
                shoot(kind, cell, w, h, low, "low-$look")
                shoot(kind, cell, w, h, none, "none-$look")
                shoot(kind, cell, w, h, frame(Duration.ofMinutes(1), dark), "metrics-off-$look", WidgetOverrides(slots = 0))
            }
        }
    }

    /** The same card in Spanish (the phone's language): its words, never English ones (#77, #83). */
    @Test
    @Config(qualifiers = "es-w411dp-h891dp-xxhdpi")
    fun spanish() {
        Locale.setDefault(Locale.forLanguageTag("es-ES"))
        for (dark in listOf(false, true)) {
            val look = if (dark) "dark" else "light"
            shoot(WidgetKind.COMBINED, "4x2", 320f, 170f, frame(Duration.ofMinutes(6), dark), "es-stale-$look")
            shoot(WidgetKind.GRAPH, "4x2", 320f, 170f, frame(Duration.ofMinutes(1), dark), "es-fresh-$look")
        }
    }

    private data class Cell(
        val kind: WidgetKind,
        val name: String,
        val w: Float,
        val h: Float,
    )

    /**
     * On a car's screen (#366), at the density it is drawn for there: the square card beside the map (330 to 390 dp), by day and by
     * night, old readings too, and the larger panel.
     */
    @Test
    fun car() {
        val screen = WidgetScreen(WidgetScreen.CAR_DENSITY, car = true)
        for (dark in listOf(false, true)) {
            val look = if (dark) "dark" else "light"
            for (kind in WidgetKind.entries) {
                shoot(kind, "car-330", 330f, 330f, frame(Duration.ofMinutes(1), dark), "fresh-$look", screen = screen)
            }
        }
        shoot(WidgetKind.COMBINED, "car-390", 390f, 390f, frame(Duration.ofMinutes(6), true), "stale-dark", screen = screen)
        shoot(WidgetKind.VALUE, "car-390", 390f, 390f, frame(Duration.ofMinutes(25), true), "hidden-dark", screen = screen)
        shoot(WidgetKind.COMBINED, "car-panel", 760f, 560f, frame(Duration.ofMinutes(1), true), "fresh-dark", screen = screen)
    }

    /** The value widget resized to one cell: the renderer keeps the value and its arrow (rings drop for room). */
    @Test
    fun oneCell() {
        for (dark in listOf(false, true)) {
            shoot(WidgetKind.VALUE, "1x1", 57f, 57f, frame(Duration.ofMinutes(1), dark), "fresh-${if (dark) "dark" else "light"}")
        }
    }

    /** The picker's and the pin dialog's generated previews: the renderer over the sample day, at each preview size. */
    @Test
    fun previews() {
        val sample = previewFrame(now, dark = false)
        val latest = sample.glucose.latest!!
        assertTrue("the sample sits in range", latest.mgdl in 70..180)
        assertEquals("with the arrow, not the no-trend ring", 1, latest.trend?.band)
        assertTrue("and rises", latest.mgdl > sample.glucose.recent[sample.glucose.recent.size - 4].mgdl)
        assertTrue("never the person's readings", sample.glucose.recent.all { it.source == SourceId("widget-preview") })
        for (kind in WidgetKind.entries) {
            for (size in kind.previewSizes) {
                val w = size.width.value
                val h = size.height.value
                shoot(kind, "preview-${w.roundToInt()}x${h.roundToInt()}", w, h, sample, "light")
            }
        }
    }

    /**
     * The same pictures for the static preview layouts (before Sukrara's first start, and before Android 15): after a
     * change to the card, `tools/img/widget-previews.sh` makes the WebP files in res/ from these.
     */
    @Test
    fun staticPreviews() {
        // one picture for every language and clock: 24 hours needs no "PM"
        ClockText.hour24Source = { true }
        for (kind in WidgetKind.entries) {
            for (dark in listOf(false, true)) {
                val size = kind.previewSizes.maxBy { it.height }
                val card = renderWidget(context, kind, size.width.value, size.height.value, previewFrame(now, dark), WidgetOverrides())
                val dir = File("build/picker", if (dark) "drawable-night-xxhdpi" else "drawable-xxhdpi").apply { mkdirs() }
                val name = "widget_preview_${kind.name.lowercase()}_card"
                File(dir, "$name.png").outputStream().use { card.compress(Bitmap.CompressFormat.PNG, 100, it) }
                assertTrue("$dir/$name in res/", File("src/main/res/${dir.name}/$name.webp").isFile)
            }
        }
    }

    /**
     * The lock-screen widget (#66) as System UI shows it: over a wallpaper, with what the module draws behind it (the
     * frosted glass or card stand-in, a ring where the fingerprint icon is) so the review sees the whole lock screen.
     */
    @Test
    fun lockWidget() {
        val hole = LockHole(146f, 233f, 75f)
        val cases =
            listOf(
                Triple("fresh-dark", Duration.ofMinutes(1), LockLook(appearance = LockAppearance.DARK)),
                Triple("fresh-light", Duration.ofMinutes(1), LockLook(appearance = LockAppearance.LIGHT)),
                Triple("none-dark", Duration.ofMinutes(1), LockLook(LockBackground.NONE, LockAppearance.DARK)),
                Triple("shadow-light", Duration.ofMinutes(1), LockLook(LockBackground.SHADOW, LockAppearance.LIGHT)),
                Triple("stale-dark", Duration.ofMinutes(6), LockLook(appearance = LockAppearance.DARK)),
                Triple("hidden-dark", Duration.ofMinutes(25), LockLook(appearance = LockAppearance.DARK)),
            )
        for ((name, age, look) in cases) {
            val dark = look.appearance == LockAppearance.DARK
            val f = frame(age, dark).copy(lock = look)
            val card = renderLockWidget(context, 380f, 190f, hole, f)
            val d = card.width / 380f
            val bmp = Bitmap.createBitmap(card.width, card.height, Bitmap.Config.ARGB_8888)
            Canvas(bmp).apply {
                // a wallpaper: the owner's green, darker or lighter
                drawColor(if (dark) 0xFF1F3A2B.toInt() else 0xFFB9D8C2.toInt())
                val paint = Paint(Paint.ANTI_ALIAS_FLAG)
                if (look.background.boxed) {
                    paint.color = if (dark) 0xB0101010.toInt() else 0xCCFFFFFF.toInt()
                    drawRoundRect(0f, 0f, card.width.toFloat(), card.height.toFloat(), 28 * d, 28 * d, paint)
                }
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 2 * d
                paint.color = if (dark) 0x99FFFFFF.toInt() else 0x99000000.toInt()
                val r = (hole.right - hole.left - 12) / 2 * d
                drawCircle((hole.left + hole.right) / 2 * d, hole.bottom / 2 * d, r, paint)
                drawBitmap(card, 0f, 0f, null)
            }
            bmp.captureRoboImage("build/goldens/widget-lock-$name.png", roborazziOptions = GOLDEN)
            assertTrue("lock $name has a description", describeLock(context, f).isNotBlank())
        }
    }

    /**
     * A new sensor warming up (#226), the old one's readings ending 5 h before, on every widget kind at the sizes the
     * owner uses (the combined one at 367 × 306 dp on a Pixel) and the smallest, light and dark; *Almost ready* past
     * the warm-up's end; and the lock-screen widget. The value's place draws the warm-up, never a figure that could
     * pass for a value (#27).
     */
    @Test
    fun warmUp() {
        fun warming(
            dark: Boolean,
            left: Duration,
        ): WidgetFrame {
            val f = frame(Duration.ofHours(5), dark)
            return f.copy(glucose = f.glucose.copy(sensor = SensorState.WarmingUp(now.plus(left))))
        }
        val cells =
            listOf(
                Cell(WidgetKind.COMBINED, "4x2", 320f, 170f),
                Cell(WidgetKind.COMBINED, "4x3", 367f, 306f),
                Cell(WidgetKind.COMBINED, "2x2", 170f, 170f),
                Cell(WidgetKind.VALUE, "2x1", 170f, 80f),
                Cell(WidgetKind.VALUE, "2x2", 170f, 170f),
                Cell(WidgetKind.VALUE, "1x1", 57f, 57f),
                Cell(WidgetKind.GRAPH, "4x2", 320f, 170f),
            )
        for (dark in listOf(false, true)) {
            val look = if (dark) "dark" else "light"
            for ((kind, cell, w, h) in cells) shoot(kind, cell, w, h, warming(dark, Duration.ofMinutes(42)), "warmup-$look")
        }
        shoot(WidgetKind.COMBINED, "4x2", 320f, 170f, warming(false, Duration.ofMinutes(-2)), "warmup-waiting-light")
        shoot(WidgetKind.VALUE, "2x1", 170f, 80f, warming(false, Duration.ofMinutes(-2)), "warmup-waiting-light")
        val f = warming(true, Duration.ofMinutes(42)).copy(lock = LockLook(appearance = LockAppearance.DARK))
        val card = renderLockWidget(context, 380f, 190f, LockHole(146f, 233f, 75f), f)
        val bmp = Bitmap.createBitmap(card.width, card.height, Bitmap.Config.ARGB_8888)
        Canvas(bmp).apply {
            drawColor(0xFF1F3A2B.toInt())
            drawBitmap(card, 0f, 0f, null)
        }
        bmp.captureRoboImage("build/goldens/widget-lock-warmup-dark.png", roborazziOptions = GOLDEN)
    }

    @Test
    fun widgets() {
        val cells = listOf("2x2" to (170f to 170f), "4x2" to (320f to 170f))
        for (kind in WidgetKind.entries) {
            for ((cell, size) in cells) {
                val (w, h) = size
                for (dark in listOf(false, true)) {
                    for (large in listOf(false, true)) {
                        val name = "fresh-${if (dark) "dark" else "light"}${if (large) "-largest" else ""}"
                        shoot(kind, cell, w, if (large) h * 1.3f else h, frame(Duration.ofMinutes(1), dark), name)
                    }
                }
                shoot(kind, cell, w, h, frame(Duration.ofMinutes(6), false), "stale-light")
                shoot(kind, cell, w, h, frame(Duration.ofMinutes(25), false), "hidden-light")
            }
        }
    }
}

/** A golden: always drawn into build/goldens, whatever Roborazzi's task; `verifyGoldens` compares its fingerprint. */
@OptIn(ExperimentalRoborazziApi::class)
private val GOLDEN = RoborazziOptions(taskType = RoborazziTaskType.Record)
