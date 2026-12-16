// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.pump.OverrideKind
import app.mauri.sukrara.core.model.pump.PumpFlow
import app.mauri.sukrara.core.model.pump.PumpUsual
import app.mauri.sukrara.graph.stats.Bands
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
 * Goldens of the active-insulin shape (synthetic data only, docs/54 G1): every state of docs/50 on one sheet per shape
 * and theme (`pump-states-<drop|cookie>-<theme>`), the intensity strip 0 … 12.6u over drop and cookie
 * (`pump-intensity-<theme>`), and the card with a pump (`pump-card-<theme>`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class PumpShapeShotsTest {
    private val d = 3f
    private val savedZone = TimeZone.getDefault()
    private val savedLocale = Locale.getDefault()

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

    private val now = Scenes.NOW

    private fun card(
        iob: Double?,
        rate: Double? = 0.57,
        flow: PumpFlow = PumpFlow.Flowing,
        age: Long = 60,
        overrides: List<OverrideKind> = emptyList(),
        bolus: PumpCard.Bolus? = null,
        ext: PumpCard.Extended? = null,
    ) = PumpCard(
        now - age,
        iob,
        rate = rate,
        flow = flow,
        usual = 0.57,
        bolus = bolus,
        extended = ext,
        states =
            overrides.map {
                PumpCard.State(it)
            },
    )

    private val states: List<Triple<String, PumpCard, Set<OverrideKind>>> =
        listOf(
            Triple("Fresh", card(1.8), emptySet()),
            Triple("Low rate", card(1.8, rate = 0.28), emptySet()),
            Triple("A lot", card(1.8, rate = 1.4), emptySet()),
            Triple("0u", card(0.0), emptySet()),
            Triple("0.25u", card(0.25), emptySet()),
            Triple("−0.3", card(-0.3, rate = 0.17), emptySet()),
            Triple("Holding", card(0.4, rate = 0.0, flow = PumpFlow.Holding), emptySet()),
            Triple("Old", card(1.8, age = 22 * 60L), emptySet()),
            Triple("No data", card(null), emptySet()),
            Triple("No rate", card(2.0, rate = null), emptySet()),
            Triple("Paused alone", card(0.9, 0.0, PumpFlow.Paused, overrides = listOf(OverrideKind.Paused)), emptySet()),
            Triple("Paused beside", card(0.9, 0.0, PumpFlow.Paused, overrides = listOf(OverrideKind.Paused)), setOf(OverrideKind.Paused)),
            Triple("Stopped alone", card(1.8, 0.0, PumpFlow.Stopped, overrides = listOf(OverrideKind.Stopped)), emptySet()),
            Triple(
                "Stopped beside",
                card(1.8, 0.0, PumpFlow.Stopped, overrides = listOf(OverrideKind.Stopped)),
                setOf(OverrideKind.Stopped),
            ),
            Triple("Sport alone", card(0.3, 0.34, overrides = listOf(OverrideKind.Less)), emptySet()),
            Triple("Boost alone", card(2.2, 0.91, overrides = listOf(OverrideKind.More)), emptySet()),
            Triple("Limited alone", card(1.2, overrides = listOf(OverrideKind.Limited)), emptySet()),
            Triple("Manual alone", card(1.2, overrides = listOf(OverrideKind.Manual)), emptySet()),
            Triple("Sleep alone", card(1.2, overrides = listOf(OverrideKind.Sleep)), emptySet()),
            Triple("Bolus", card(3.0, overrides = listOf(OverrideKind.Bolus), bolus = PumpCard.Bolus(3.0, 6.5)), emptySet()),
            Triple(
                "Extended",
                card(2.7, overrides = listOf(OverrideKind.Extended), ext = PumpCard.Extended(now + 62 * 60, 7200)),
                emptySet(),
            ),
            Triple("12.6u", card(12.6), emptySet()),
        )

    private fun shape(
        cv: Canvas,
        p: PumpCard,
        kind: PumpShapeKind,
        cx: Float,
        cy: Float,
        r: Float,
        pal: GraphPalette,
        shown: Set<OverrideKind> = emptySet(),
    ) {
        val f = PumpFace.of(p, kind, now, PumpUsual.full(p.usual, null), shown, Scenes.words()) ?: return
        PumpShape.draw(cv, f, PumpInks.of(f, p.peak, PumpRgb.of(pal.bg), pal), cx, cy, r, d)
    }

    private fun save(
        bmp: Bitmap,
        name: String,
    ) = bmp.captureRoboImage("build/goldens/$name.png", roborazziOptions = GOLDEN)

    @Test
    fun states() {
        for (dark in listOf(false, true)) {
            val pal = GraphPalette.of(dark)
            val theme = if (dark) "dark" else "light"
            for (kind in PumpShapeKind.entries) {
                val cols = 6
                val cell = 110 * d
                val rows = (states.size + cols - 1) / cols
                val bmp = Bitmap.createBitmap((cols * cell).toInt(), (rows * (cell + 16 * d)).toInt(), Bitmap.Config.ARGB_8888)
                val cv = Canvas(bmp).apply { drawColor(pal.bg) }
                val label =
                    Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = pal.inkSoft
                        textSize = 10 * d
                        textAlign = Paint.Align.CENTER
                    }
                for ((i, s) in states.withIndex()) {
                    val (name, p, shown) = s
                    val x = (i % cols) * cell
                    val y = (i / cols) * (cell + 16 * d)
                    shape(cv, p, kind, x + cell / 2, y + cell / 2 + 4 * d, 40 * d, pal, shown)
                    cv.drawText(name, x + cell / 2, y + cell + 10 * d, label)
                }
                save(bmp, "pump-states-${kind.id}-$theme")
            }
        }
    }

    /** 0, 0.25, 0.5, 1, 2, 4, 8, 12.6u: the drop over the cookie (the prototype's `iob-intensity`). */
    @Test
    fun intensity() {
        val vs = listOf(0.0, 0.25, 0.5, 1.0, 2.0, 4.0, 8.0, 12.6)
        for (dark in listOf(false, true)) {
            val pal = GraphPalette.of(dark)
            val cell = 96 * d
            val bmp = Bitmap.createBitmap((vs.size * cell + 16 * d).toInt(), (2 * cell + 16 * d).toInt(), Bitmap.Config.ARGB_8888)
            val cv = Canvas(bmp).apply { drawColor(pal.bg) }
            for ((row, kind) in PumpShapeKind.entries.withIndex()) {
                for ((i, v) in vs.withIndex()) {
                    shape(cv, card(v), kind, 8 * d + cell / 2 + i * cell, 8 * d + cell / 2 + row * cell, 36 * d, pal)
                }
            }
            save(bmp, "pump-intensity-${if (dark) "dark" else "light"}")
        }
    }

    /** The card with a pump: the shape in the main slot, rightmost. */
    @Test
    fun card() {
        val st =
            CardStyle(
                rings = listOf(RingSpec(86_400), RingSpec(7 * 86_400L)),
                byPump = true,
                sensorTime = true,
                bands = Bands(),
                unit = GlucoseUnit.MGDL,
            )
        for (dark in listOf(false, true)) {
            val pal = GraphPalette.of(dark)
            val model = Scenes.model(Scenes.day(125), Scenes.words()).copy(pump = card(2.4))
            val img = GlucoseCard.image(379f, 240f, d, model, st, pal, CardSurface.TEST)
            val bmp = Bitmap.createBitmap(img.width, img.height, Bitmap.Config.ARGB_8888)
            Canvas(bmp).apply {
                drawColor(pal.bg)
                drawBitmap(img, 0f, 0f, null)
            }
            save(bmp, "pump-card-${if (dark) "dark" else "light"}")
        }
    }
}

private val GOLDEN = RoborazziOptions(taskType = RoborazziTaskType.Record)
