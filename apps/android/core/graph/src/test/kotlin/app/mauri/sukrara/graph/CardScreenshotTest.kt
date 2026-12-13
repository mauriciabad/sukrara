// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import app.mauri.sukrara.core.model.CardStatus
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.graph.stats.Bands
import app.mauri.sukrara.graph.stats.GlucosePoint
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.RoborazziTaskType
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale
import java.util.TimeZone

/**
 * Roborazzi goldens of the card (synthetic readings only): one phone-width card per scene, light + dark, default +
 * largest font (the card scales its text with the box, so "largest font" is the taller box a surface gives it); the
 * same scenes in Spanish (the longest words: range words, warm-up, sensor ended, no readings); and the app panel as
 * it draws itself (its style, header over chart). The widgets' and the notification's goldens are their modules'
 * (WidgetShotsTest, NotificationCardShotsTest). Drawn into build/goldens; `verifyGoldens` compares them with goldens/
 * (docs/DEVELOPMENT.md "Screenshot goldens").
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class CardScreenshotTest {
    private val d = 3f
    private val savedZone = TimeZone.getDefault()
    private val savedLocale = Locale.getDefault()

    @Before
    fun setUp() {
        // goldens independent of the machine: UTC, US English (12-hour clock)
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        Locale.setDefault(Locale.US)
        RoundedFont.init(RuntimeEnvironment.getApplication())
    }

    @After
    fun tearDown() {
        TimeZone.setDefault(savedZone)
        Locale.setDefault(savedLocale)
    }

    private val style =
        CardStyle(
            rings = listOf(RingSpec(86_400), RingSpec(7 * 86_400L)),
            last = LastPlace.NEAR_VALUE,
            sensorTime = true,
            bands = Bands(),
            unit = GlucoseUnit.MGDL,
        )

    private fun scenes(w: CardWords = Scenes.words()): List<Pair<String, CardModel>> {
        val meal =
            listOf(
                Scenes.treatment("i1", TreatmentKind.RapidInsulin, 4.5, 40 * 60),
                Scenes.treatment("c1", TreatmentKind.Carbs, 45.0, 38 * 60),
            )
        return listOf(
            "in-range" to Scenes.model(Scenes.day(125), w, treatments = meal),
            "low" to Scenes.model(Scenes.day(69, rate = -2.2, swing = 12), w, status = CardStatus.Needed(lowSide = true)),
            // out of range without an action pill: the range in words (#26)
            "low-no-alert" to Scenes.model(Scenes.day(64, rate = -1.2, swing = 8), w),
            "high" to Scenes.model(Scenes.day(230, rate = 1.4), w, status = CardStatus.Paused(false, Scenes.NOW + 45 * 60)),
            "stale-6min" to Scenes.model(Scenes.day(140, ageS = 6 * 60), w),
            "stale-25min" to Scenes.model(Scenes.day(140, ageS = 25 * 60), w),
            "no-data" to Scenes.model(emptyList<GlucosePoint>(), w),
            "warm-up" to
                Scenes.model(Scenes.day(140, ageS = 3 * 3600), w, sensor = SensorInfo(Scenes.NOW - 18 * 60, Scenes.NOW + 15 * 86_400)),
            "sensor-ended" to
                Scenes.model(Scenes.day(140, ageS = 30 * 60), w, sensor = SensorInfo(Scenes.NOW - 15 * 86_400, Scenes.NOW - 20 * 60)),
            // past its end but still sending (#3): the value with the "Ended · Replace sensor" pill
            "sensor-ended-sending" to
                Scenes.model(Scenes.day(140, ageS = 60), w, sensor = SensorInfo(Scenes.NOW - 15 * 86_400, Scenes.NOW - 20 * 60)),
        )
    }

    private fun shoot(
        name: String,
        model: CardModel,
        dark: Boolean,
        large: Boolean,
        st: CardStyle = style,
    ) {
        val hDp = if (large) 300f else 240f
        val pal = GraphPalette.of(dark)
        val card = GlucoseCard.image(379f, hDp, d, model, st, pal, CardSurface.TEST)
        // the card is transparent (each surface paints its own background): shot on the palette's background
        val bmp = Bitmap.createBitmap(card.width, card.height, Bitmap.Config.ARGB_8888)
        Canvas(bmp).apply {
            drawColor(pal.bg)
            drawBitmap(card, 0f, 0f, null)
        }
        bmp.captureRoboImage(
            "build/goldens/card-$name-${if (dark) "dark" else "light"}${if (large) "-largest" else ""}.png",
            roborazziOptions = GOLDEN,
        )
    }

    @Test
    fun cards() {
        for ((name, model) in scenes()) {
            for (dark in listOf(false, true)) for (large in listOf(false, true)) shoot(name, model, dark, large)
        }
    }

    /** Every scene in Spanish, light: the words and the 24-hour clock of a Spanish phone (`card-es-<scene>-light`). */
    @Test
    fun spanish() {
        val es = Locale.forLanguageTag("es-ES")
        Locale.setDefault(es)
        for ((name, model) in scenes(Scenes.words(es))) shoot("es-$name", model, dark = false, large = false)
    }

    /**
     * *Arrow style › Stacked arrows* (#295): the card with one, two and three arrows up and down
     * (`card-stacked-<dir><n>-<theme>`), and the small glyphs that draw them for every band, ↓↓↓ … ↑↑↑: the Live Update
     * chip / notification icon (63 px) over the status bar icon under its number (66 px), black on white
     * (`glyphs-stacked`).
     */
    @Test
    fun stackedArrows() {
        val st = style.copy(arrows = ArrowStyle.STACKED)
        val w = Scenes.words()
        val rates = listOf("up1" to 1.4, "up2" to 2.4, "up3" to 3.4, "down1" to -1.2, "down2" to -2.2, "down3" to -3.4)
        for ((name, rate) in rates) {
            val model = Scenes.model(Scenes.day(140, rate = rate), w)
            for (dark in listOf(false, true)) shoot("stacked-$name", model, dark, large = false, st = st)
        }
        val n = 63
        val cell = n + 12
        val bmp = Bitmap.createBitmap(cell * 7, n * 2 + 3, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp).apply { drawColor(Color.WHITE) }
        val ink = Paint().apply { color = Color.BLACK }
        for ((i, band) in (-3..3).withIndex()) {
            cv.drawBitmap(ValueGlyphs.trendIcon(band * 0.9, band, ArrowStyle.STACKED, n), i * cell + 6f, 0f, ink)
            val look = Freshness.look(sgv = 140, t = Scenes.NOW - 30, rate = band * 0.9, nowS = Scenes.NOW, band = band)
            cv.drawBitmap(ValueGlyphs.icon(look, ArrowStyle.STACKED, n + 3), i * cell + 4.5f, n.toFloat(), ink)
        }
        bmp.captureRoboImage("build/goldens/glyphs-stacked.png", roborazziOptions = GOLDEN)
    }

    /**
     * *Arrow style › Arrow in steps*: the card's arrow at its band's angle, flat at 0.5 mg/dL/min, 45° at 1.1, straight
     * at 2.4 and doubled at 3.4 (`card-stepped-<dir><n>-<theme>`), and the small glyphs for every band, ⇊ … ⇈: the Live
     * Update chip / notification icon (63 px) over the status bar icon under its number (66 px), black on white
     * (`glyphs-stepped`).
     */
    @Test
    fun steppedArrow() {
        val st = style.copy(arrows = ArrowStyle.STEPPED)
        val w = Scenes.words()
        val rates = listOf("flat" to 0.5, "up1" to 1.1, "up2" to 2.4, "up3" to 3.4, "down1" to -1.2, "down3" to -3.4)
        for ((name, rate) in rates) {
            val model = Scenes.model(Scenes.day(140, rate = rate), w)
            for (dark in listOf(false, true)) shoot("stepped-$name", model, dark, large = false, st = st)
        }
        val n = 63
        val cell = n + 12
        val bmp = Bitmap.createBitmap(cell * 7, n * 2 + 3, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp).apply { drawColor(Color.WHITE) }
        val ink = Paint().apply { color = Color.BLACK }
        for ((i, band) in (-3..3).withIndex()) {
            cv.drawBitmap(ValueGlyphs.trendIcon(band * 0.7, band, ArrowStyle.STEPPED, n), i * cell + 6f, 0f, ink)
            val look = Freshness.look(sgv = 140, t = Scenes.NOW - 30, rate = band * 0.7, nowS = Scenes.NOW, band = band)
            cv.drawBitmap(ValueGlyphs.icon(look, ArrowStyle.STEPPED, n + 3), i * cell + 4.5f, n.toFloat(), ink)
        }
        bmp.captureRoboImage("build/goldens/glyphs-stepped.png", roborazziOptions = GOLDEN)
    }

    /**
     * The app panel as PanelCard draws it: [GraphConfig.appPanelStyle] (the default settings), the header row over the
     * chart at the registry's widest size (`panel-<scene>-<theme>`).
     */
    @Test
    fun appPanel() {
        val st = GraphConfig().appPanelStyle()
        val w = Scenes.words()
        val panel =
            listOf(
                "in-range" to scenes(w).first { it.first == "in-range" }.second,
                "low" to scenes(w).first { it.first == "low" }.second,
            )
        for ((name, model) in panel) {
            for (dark in listOf(false, true)) {
                val pal = GraphPalette.of(dark)
                val header = GlucoseCard.image(379f, 120f, d, model, st, pal, CardSurface.APP_PANEL, CardPart.HEADER)
                val graph = GlucoseCard.image(379f, 180f, d, model, st, pal, CardSurface.APP_PANEL, CardPart.GRAPH)
                val bmp = Bitmap.createBitmap(header.width, header.height + graph.height, Bitmap.Config.ARGB_8888)
                Canvas(bmp).apply {
                    drawColor(pal.bg)
                    drawBitmap(header, 0f, 0f, null)
                    drawBitmap(graph, 0f, header.height.toFloat(), null)
                }
                bmp.captureRoboImage("build/goldens/panel-$name-${if (dark) "dark" else "light"}.png", roborazziOptions = GOLDEN)
            }
        }
    }

    /**
     * The last-treatment slot on its own (`last-slot-<theme>`, #206): rapid insulin, carbs and insulin with carbs, each
     * at the largest slot (radius 42 dp), the smallest (15 dp) and the smallest beside a laurel (10 dp), with the widest
     * times the slot shows ("3h 59m") and "now".
     */
    @Test
    fun lastSlots() {
        val w = Scenes.words()
        val rapid = Scenes.treatment("i", TreatmentKind.RapidInsulin, 4.5, 12 * 60)
        val late = Scenes.treatment("i2", TreatmentKind.RapidInsulin, 12.5, 239 * 60)
        val carbs = Scenes.treatment("c", TreatmentKind.Carbs, 45.0, 65 * 60)
        val fresh = Scenes.treatment("c2", TreatmentKind.Carbs, 30.0, 20)
        val pairCarbs = LastTreatment.Info(Scenes.treatment("c3", TreatmentKind.Carbs, 30.0, 8 * 60), Scenes.NOW + 60 * 60)
        val infos =
            listOf(
                LastTreatment.Info(rapid, Scenes.NOW + 50 * 60),
                LastTreatment.Info(late, Scenes.NOW + 60),
                LastTreatment.Info(carbs, Scenes.NOW + 20 * 60),
                LastTreatment.Info(fresh, Scenes.NOW + 90 * 60),
                LastTreatment.Info(rapid, Scenes.NOW + 50 * 60, carbs = pairCarbs),
            )
        val radii = listOf(42f, 15f, 10f)
        val cell = 92f
        val rows = radii.map { 2 * it + 8 }
        for (dark in listOf(false, true)) {
            val pal = GraphPalette.of(dark)
            val bmp = Bitmap.createBitmap((cell * infos.size * d).toInt(), (rows.sum() * d).toInt(), Bitmap.Config.ARGB_8888)
            val cv = Canvas(bmp).apply { drawColor(pal.bg) }
            var top = 0f
            for ((row, r) in radii.withIndex()) {
                for ((col, info) in infos.withIndex()) {
                    LastSlot.draw(cv, (col + 0.5f) * cell * d, (top + rows[row] / 2) * d, r * d, info, Scenes.NOW, pal, d, w)
                }
                top += rows[row]
            }
            bmp.captureRoboImage("build/goldens/last-slot-${if (dark) "dark" else "light"}.png", roborazziOptions = GOLDEN)
        }
    }

    /** The card in mmol/L (contracts/settings/units.json): the value, the range labels and the slots' numbers. */
    @Test
    fun mmol() {
        val mmol = style.copy(graph = style.graph?.copy(unit = GlucoseUnit.MMOL), unit = GlucoseUnit.MMOL)
        val model = Scenes.model(Scenes.day(69, rate = -2.2, swing = 12), Scenes.words(), status = CardStatus.Needed(lowSide = true))
        for (dark in listOf(false, true)) shoot("low-mmol", model, dark, large = false, st = mmol)
    }
}

/** A golden: always drawn into build/goldens, whatever Roborazzi's task; `verifyGoldens` compares its fingerprint. */
@OptIn(ExperimentalRoborazziApi::class)
private val GOLDEN = RoborazziOptions(taskType = RoborazziTaskType.Record)
