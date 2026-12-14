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
import app.mauri.sukrara.core.model.pump.CareLevel
import app.mauri.sukrara.core.model.pump.PartKind
import app.mauri.sukrara.core.model.pump.SiteLook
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
 * Goldens of the badge stack and the dent (synthetic only, docs/54 G6): the made-up day with 1 to 4 items, a late set,
 * low insulin, a low battery, charging and a pod, on the app panel's chart (`pump-badges-panel-<theme>`: the band, three
 * rows) and the 320×170 combined widget (`pump-badges-widget-<theme>`: no band, one row, the most urgent).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class PumpBadgesShotsTest {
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

    private val cases: List<Pair<String, List<PumpCard.Part>>> =
        listOf(
            "4 items" to
                listOf(
                    PumpCard.Part(PartKind.Site, SiteLook.Set, days = 3),
                    PumpCard.Part(PartKind.Insulin, units = 112.0, leftS = 2 * 86_400L + 3600),
                    PumpCard.Part(PartKind.Battery, pct = 80.0, leftS = 4 * 86_400L + 7200),
                ),
            "late, low" to
                listOf(
                    PumpCard.Part(PartKind.Site, SiteLook.Set, days = -1),
                    PumpCard.Part(PartKind.Insulin, units = 18.0, leftS = 9 * 3600L),
                    PumpCard.Part(PartKind.Battery, pct = 80.0, leftS = 4 * 86_400L),
                ),
            "battery" to
                listOf(
                    PumpCard.Part(PartKind.Site, SiteLook.Set, days = 0),
                    PumpCard.Part(PartKind.Insulin, units = 112.0, leftS = 2 * 86_400L),
                    PumpCard.Part(PartKind.Battery, pct = 12.0, leftS = 10 * 3600L, alarm = CareLevel.Warning),
                ),
            "charging" to
                listOf(
                    PumpCard.Part(PartKind.Site, SiteLook.Set, days = 2),
                    PumpCard.Part(PartKind.Insulin, units = 112.0, leftS = 2 * 86_400L),
                    PumpCard.Part(PartKind.Battery, pct = 40.0, charging = true),
                ),
            "pod" to listOf(PumpCard.Part(PartKind.Site, SiteLook.Pod, days = 1), PumpCard.Part(PartKind.Insulin, atLeast = 50.0)),
            "2 items" to listOf(PumpCard.Part(PartKind.Insulin, units = 112.0, leftS = 2 * 86_400L)),
            "sensor" to emptyList(),
        )

    private fun model(parts: List<PumpCard.Part>) =
        CardModel(
            readings = PumpDayScene.readings(),
            treatments = boluses,
            nowS = now,
            words = Scenes.words(),
            sensor = SensorInfo(now - 3 * 86_400, now + 11 * 86_400 + 3600),
            pump = PumpDayScene.card(setOf("less")).copy(parts = parts),
        )

    private fun sheet(
        name: String,
        w: Float,
        h: Float,
        draw: (CardModel, GraphPalette) -> Bitmap,
    ) {
        for (dark in listOf(false, true)) {
            val pal = GraphPalette.of(dark)
            val labelW = 70f
            val bmp = Bitmap.createBitmap(((labelW + w) * d).toInt(), (cases.size * h * d).toInt(), Bitmap.Config.ARGB_8888)
            val cv = Canvas(bmp).apply { drawColor(pal.bg) }
            val label =
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = pal.ink
                    textSize = 11 * d
                }
            for ((i, c) in cases.withIndex()) {
                cv.drawBitmap(draw(model(c.second), pal), labelW * d, i * h * d, null)
                cv.drawText(c.first, 6 * d, (i * h + h / 2) * d, label)
            }
            bmp.captureRoboImage("build/goldens/$name-${if (dark) "dark" else "light"}.png", roborazziOptions = GOLDEN)
        }
    }

    @Test
    fun panel() {
        val st = PumpDayScene.CONFIG.appPanelStyle()
        sheet("pump-badges-panel", 379f, 200f) { m, pal ->
            GlucoseCard.image(379f, 200f, d, m, st, pal, CardSurface.APP_PANEL, CardPart.GRAPH)
        }
    }

    @Test
    fun widget() {
        val st = widgetCardStyle(CardSurface.WIDGET_COMBINED, PumpDayScene.CONFIG)
        sheet("pump-badges-widget", 320f, 170f) { m, pal ->
            GlucoseCard.image(320f, 170f, d, m, st, pal, CardSurface.WIDGET_COMBINED)
        }
    }
}

private val GOLDEN = RoborazziOptions(taskType = RoborazziTaskType.Record)
