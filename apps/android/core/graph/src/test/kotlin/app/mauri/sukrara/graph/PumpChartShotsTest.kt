// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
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
import java.time.Instant
import java.util.Locale
import java.util.TimeZone

/**
 * Goldens of the pump's band under the plot (synthetic only, docs/54 G3): the made-up day on the app panel and two
 * widget sizes (`pump-day-panel-<theme>`, `pump-day-widgets-<theme>`: the 170 dp one gives way), and the floor line's
 * states over the last 4 hours (`pump-floor-states-<theme>`); the mode bands, each alone with every band switched on
 * (`pump-bands-<theme>`, docs/54 G4; the day's own panel shows the defaults: sport with a pause); the treatment row's
 * pump marks (`pump-marks-<theme>`, docs/54 G5: the ball pile, a meal's level, carbs riding on their bolus, the alarm
 * icons) and the treatment icon set at badge and chart size (`treatment-icons-<theme>`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class PumpChartShotsTest {
    private val d = 3f
    private val savedZone = TimeZone.getDefault()
    private val savedLocale = Locale.getDefault()
    private val now = PumpDayScene.NOW

    @Before
    fun setUp() {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        Locale.setDefault(Locale.US)
        RoundedFont.init(RuntimeEnvironment.getApplication())
    }

    @After
    fun tearDown() {
        TimeZone.setDefault(savedZone)
        Locale.setDefault(savedLocale)
    }

    /** The day's meal boluses as she logged them: the ▼ marks (no mute lines for a pump user). */
    private val boluses =
        listOf(11 * 3600L - 5 * 60 to 5.2, 5 * 3600L + 5 * 60 to 6.5, 8 * 60L to 6.0).map { (ago, u) ->
            Treatment(
                "b$ago",
                TreatmentKind.RapidInsulin,
                u,
                Instant.ofEpochSecond(now - ago),
                modifiedAt = Instant.ofEpochSecond(now - ago),
                origin = TreatmentOrigin.Phone,
            )
        }

    private fun model(states: Set<String> = emptySet()) =
        CardModel(
            readings = PumpDayScene.readings(),
            treatments = boluses,
            nowS = now,
            words = Scenes.words(),
            muteRule = MuteRule { t -> if (t.kind == TreatmentKind.RapidInsulin) t.at.epochSecond + 3 * 3600 else null },
            sensor = SensorInfo(now - 2 * 86_400, now + 13 * 86_400),
            pump = PumpDayScene.card(states),
        )

    private fun save(
        bmp: Bitmap,
        name: String,
    ) = bmp.captureRoboImage("build/goldens/$name.png", roborazziOptions = GOLDEN)

    @Test
    fun panel() {
        val st = PumpDayScene.CONFIG.appPanelStyle()
        for (dark in listOf(false, true)) {
            val pal = GraphPalette.of(dark)
            val m = model(setOf("extended"))
            val header = GlucoseCard.image(379f, 120f, d, m, st, pal, CardSurface.APP_PANEL, CardPart.HEADER)
            val graph = GlucoseCard.image(379f, 200f, d, m, st, pal, CardSurface.APP_PANEL, CardPart.GRAPH)
            val bmp = Bitmap.createBitmap(header.width, header.height + graph.height, Bitmap.Config.ARGB_8888)
            Canvas(bmp).apply {
                drawColor(pal.bg)
                drawBitmap(header, 0f, 0f, null)
                drawBitmap(graph, 0f, header.height.toFloat(), null)
            }
            save(bmp, "pump-day-panel-${if (dark) "dark" else "light"}")
        }
    }

    @Test
    fun widgets() {
        val st = widgetCardStyle(CardSurface.WIDGET_COMBINED, PumpDayScene.CONFIG)
        for (dark in listOf(false, true)) {
            val pal = GraphPalette.of(dark)
            val big = GlucoseCard.image(400f, 250f, d, model(setOf("holding")), st, pal, CardSurface.WIDGET_COMBINED)
            val small = GlucoseCard.image(320f, 170f, d, model(setOf("holding")), st, pal, CardSurface.WIDGET_COMBINED)
            val bmp = Bitmap.createBitmap(big.width + small.width + (12 * d).toInt(), big.height, Bitmap.Config.ARGB_8888)
            Canvas(bmp).apply {
                drawColor(pal.bg)
                drawBitmap(big, 0f, 0f, null)
                drawBitmap(small, big.width + 12 * d, 0f, null)
            }
            save(bmp, "pump-day-widgets-${if (dark) "dark" else "light"}")
        }
    }

    @Test
    fun floorStates() {
        val states = listOf("holding", "pause", "stopped", "less", "more", "limited", "temp", "sleep", "extended")
        val cfg = PumpDayScene.CONFIG
        val st = cfg.appPanelStyle().let { s -> s.copy(graph = s.graph?.copy(windowS = 4 * 3600L)) }
        val rowH = 150f
        for (dark in listOf(false, true)) {
            val pal = GraphPalette.of(dark)
            val labelW = 70f
            val bmp = Bitmap.createBitmap(((labelW + 379f) * d).toInt(), (states.size * rowH * d).toInt(), Bitmap.Config.ARGB_8888)
            val cv = Canvas(bmp).apply { drawColor(pal.bg) }
            val label =
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = pal.ink
                    textSize = 11 * d
                }
            for ((i, s) in states.withIndex()) {
                val img = GlucoseCard.image(379f, rowH, d, model(setOf(s)), st, pal, CardSurface.APP_PANEL, CardPart.GRAPH)
                cv.drawBitmap(img, labelW * d, i * rowH * d, null)
                cv.drawText(s, 6 * d, (i * rowH + rowH / 2) * d, label)
            }
            save(bmp, "pump-floor-states-${if (dark) "dark" else "light"}")
        }
    }

    @Test
    fun bands() {
        val states = listOf("less", "more", "pause", "stopped", "over", "limited", "temp", "sleep", "holding")
        val all = PumpBands.DEFAULTS + FloorKind.SLEEP + FloorKind.HOLDING
        val st = PumpDayScene.CONFIG.appPanelStyle().let { s -> s.copy(graph = s.graph?.copy(windowS = 4 * 3600L, pumpBands = all)) }
        val rowH = 150f
        for (dark in listOf(false, true)) {
            val pal = GraphPalette.of(dark)
            val labelW = 70f
            val bmp = Bitmap.createBitmap(((labelW + 379f) * d).toInt(), (states.size * rowH * d).toInt(), Bitmap.Config.ARGB_8888)
            val cv = Canvas(bmp).apply { drawColor(pal.bg) }
            val label =
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = pal.ink
                    textSize = 11 * d
                }
            for ((i, s) in states.withIndex()) {
                val img = GlucoseCard.image(379f, rowH, d, model(setOf(s)), st, pal, CardSurface.APP_PANEL, CardPart.GRAPH)
                cv.drawBitmap(img, labelW * d, i * rowH * d, null)
                cv.drawText(s, 6 * d, (i * rowH + rowH / 2) * d, label)
            }
            save(bmp, "pump-bands-${if (dark) "dark" else "light"}")
        }
    }

    @Test
    fun marks() {
        val st = PumpDayScene.CONFIG.appPanelStyle().let { s -> s.copy(graph = s.graph?.copy(windowS = 4 * 3600L)) }
        // the 13:55 meal's carbs with its bolus: they ride on its ▼; a snack alone keeps its dot
        val carbs =
            listOf(5 * 3600L + 5 * 60 to 60.0, 3 * 3600L + 40 * 60 to 15.0).map { (ago, g) ->
                Treatment(
                    "c$ago",
                    TreatmentKind.Carbs,
                    g,
                    Instant.ofEpochSecond(now - ago),
                    modifiedAt = Instant.ofEpochSecond(now - ago),
                    origin = TreatmentOrigin.Phone,
                )
            }
        for (dark in listOf(false, true)) {
            val pal = GraphPalette.of(dark)
            val m = model(setOf("marks")).copy(treatments = boluses + carbs)
            val img = GlucoseCard.image(379f, 200f, d, m, st, pal, CardSurface.APP_PANEL, CardPart.GRAPH)
            val bmp = Bitmap.createBitmap(img.width, img.height, Bitmap.Config.ARGB_8888)
            Canvas(bmp).apply {
                drawColor(pal.bg)
                drawBitmap(img, 0f, 0f, null)
            }
            save(bmp, "pump-marks-${if (dark) "dark" else "light"}")
        }
    }

    @Test
    fun icons() {
        val kinds = listOf("rapid", "long", "carbs", "note") + MarkLook.entries.map { it.id }
        val cell = 48f
        for (dark in listOf(false, true)) {
            val pal = GraphPalette.of(dark)
            val bmp = Bitmap.createBitmap((kinds.size * cell * d).toInt(), (3 * cell * d).toInt(), Bitmap.Config.ARGB_8888)
            val cv = Canvas(bmp).apply { drawColor(pal.bg) }
            for ((i, k) in kinds.withIndex()) {
                val cx = (i + 0.5f) * cell * d
                // a list row's badge (TreatmentKindBadge: 36 dp, the marker 0.39 of it, tonal ink on tonal tint)
                val tint = TreatmentMarks.tonalTint(TreatmentMarks.color(TreatmentMarks.palette(dark), k), dark)
                cv.drawCircle(cx, cell / 2 * d, 18 * d, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = tint })
                TreatmentMarks.marker(cv, k, cx, cell / 2 * d, 18 * 0.39f * d, TreatmentMarks.tonalInk(k, dark))
                // the chart's marker (r 4.5 dp), then three times as big
                val ink = TreatmentMarks.color(TreatmentMarks.palette(dark), k)
                TreatmentMarks.marker(cv, k, cx, 1.5f * cell * d, 4.5f * d, ink)
                TreatmentMarks.marker(cv, k, cx, 2.5f * cell * d, 13.5f * d, ink)
            }
            save(bmp, "treatment-icons-${if (dark) "dark" else "light"}")
        }
    }
}

private val GOLDEN = RoborazziOptions(taskType = RoborazziTaskType.Record)
