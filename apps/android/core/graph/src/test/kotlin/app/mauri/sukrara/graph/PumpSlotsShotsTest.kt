// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.pump.AlarmKind
import app.mauri.sukrara.core.model.pump.OverrideKind
import app.mauri.sukrara.core.model.pump.PumpFlow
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
 * Goldens of a pump card's header slots (synthetic data only, docs/54 G2): each state on the app panel (two slots) and
 * the 332×138 widget (three), one sheet per theme (`pump-slots-<theme>`): one override, two at once, the boluses, a
 * pill taking slot 3's room, a treatment logged in Sukrara.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class PumpSlotsShotsTest {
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

    private fun state(
        kind: OverrideKind,
        since: Int? = null,
        end: Int? = null,
        name: String? = null,
        target: Double? = null,
        percent: Double? = null,
    ) = PumpCard.State(kind, since?.let { now + it * 60L }, end?.let { now + it * 60L }, name, target, percent)

    private fun pump(
        vararg states: PumpCard.State,
        iob: Double = 2.4,
        flow: PumpFlow = PumpFlow.Flowing,
        bolus: PumpCard.Bolus? = null,
        ext: PumpCard.Extended? = null,
        alarm: AlarmKind? = null,
    ) = PumpCard(
        now - 60,
        iob,
        rate = if (flow == PumpFlow.Flowing) 0.57 else 0.0,
        flow = flow,
        usual = 0.57,
        bolus = bolus,
        extended = ext,
        states = states.toList(),
        alarm = alarm,
    )

    private class Shot(
        val title: String,
        val pump: PumpCard,
        val carbs: Boolean = false,
    )

    private val shots =
        listOf(
            Shot("Activity", pump(state(OverrideKind.Less, -90, 75, "Activity", 150.0))),
            Shot("Paused 40m left", pump(state(OverrideKind.Paused, -20, 40), flow = PumpFlow.Paused, iob = 0.9)),
            Shot("Paused, no end", pump(state(OverrideKind.Paused, -15), flow = PumpFlow.Paused, iob = 0.9)),
            Shot(
                "Stopped (occlusion)",
                pump(state(OverrideKind.Stopped, -15), flow = PumpFlow.Stopped, iob = 1.8, alarm = AlarmKind.Occlusion),
            ),
            Shot("Pause over", pump(state(OverrideKind.PauseOver, -10), flow = PumpFlow.PauseOver, iob = 1.1)),
            Shot("Bolus", pump(state(OverrideKind.Bolus), iob = 3.4, bolus = PumpCard.Bolus(3.0, 6.5))),
            Shot(
                "Extended + exercise",
                pump(
                    state(OverrideKind.Extended, end = 112),
                    state(OverrideKind.Less, -40, 50, "Exercise", 140.0),
                    ext =
                        PumpCard.Extended(now + 112 * 60, 7200, 3.0),
                ),
            ),
            Shot(
                "Dual wave",
                pump(
                    state(OverrideKind.Bolus),
                    state(OverrideKind.Extended, end = 121),
                    iob = 2.2,
                    bolus = PumpCard.Bolus(1.2, 3.0),
                    ext =
                        PumpCard.Extended(now + 121 * 60, 7200, 3.0),
                ),
            ),
            Shot(
                "Manual + square wave",
                pump(
                    state(OverrideKind.Extended, end = 62),
                    state(OverrideKind.Manual, -130),
                    ext =
                        PumpCard.Extended(now + 62 * 60, 7200, 3.0),
                ),
            ),
            Shot(
                "Limited + more",
                pump(
                    state(OverrideKind.Limited, -35),
                    state(OverrideKind.More, -70, 50, "Pizza", percent = 120.0),
                    alarm = AlarmKind.PumpLinkLost,
                ),
            ),
            Shot(
                "Safe Basal, Enter BG",
                pump(
                    state(OverrideKind.Limited, -105, 135, "Safe Basal"),
                    state(OverrideKind.Less, -90, 75, "Temp Target", 150.0),
                    alarm = AlarmKind.BgRequired,
                ),
            ),
            Shot("Boost", pump(state(OverrideKind.More, -70, 50, "Boost", percent = 135.0), iob = 4.1)),
            Shot("Sleep + carbs", pump(state(OverrideKind.Sleep, -450, 30)), carbs = true),
            Shot("Less + carbs", pump(state(OverrideKind.Less, -90, 75, "Activity")), carbs = true),
        )

    /** Eight days of readings (the 7-day ring has its data), the last one fresh at 118. */
    private val week =
        (1..7).flatMap { k -> Scenes.day(125, ageS = k * 86_400L + 60, rate = 0.1).dropLast(1) } + Scenes.day(118, rate = 0.2)

    private val style =
        CardStyle(
            rings = listOf(RingSpec(7 * 86_400L, faded = false), RingSpec(30 * 86_400L)),
            byPump = true,
            last = LastShown(),
            sensorTime = true,
            bands = Bands(),
            unit = GlucoseUnit.MGDL,
        )

    /**
     * Where the slots fit (docs/50 "Slots and their priority"): the 332×138 widget shows three (the shape, slot 2,
     * slot 3), the app panel and the notification two; a pill under the value takes slot 3's room.
     */
    @Test
    fun slotCounts() {
        val words = Scenes.words()
        val cfg = PumpDayScene.CONFIG
        val two = pump(state(OverrideKind.Less, -90, 75, "Activity", 150.0), state(OverrideKind.Limited, -35))

        fun count(
            p: PumpCard,
            st: CardStyle,
            w: Float,
            h: Float,
            part: CardPart,
        ): String? {
            val model = Scenes.model(week, words).copy(pump = p)
            val bmp = Bitmap.createBitmap((w * d).toInt(), (h * d).toInt(), Bitmap.Config.ARGB_8888)
            val rec = GlucoseCard.draw(Canvas(bmp), w * d, h * d, model, st, GraphPalette.of(false), d, CardSurface.TEST, part)
            return rec.first("slots")?.info
        }
        val widget = widgetCardStyle(CardSurface.WIDGET_COMBINED, cfg)
        org.junit.Assert.assertEquals("332×138 widget", "3", count(two, widget, 332f, 138f, CardPart.ALL))
        org.junit.Assert.assertEquals("app panel", "2", count(two, cfg.appPanelStyle(), 379f, 120f, CardPart.HEADER))
        org.junit.Assert.assertEquals("notification", "2", count(two, notificationCardStyle(cfg), 134f, 64f, CardPart.SLOTS))
        val stopped = pump(state(OverrideKind.Stopped, -15), state(OverrideKind.Less, -90, 75), flow = PumpFlow.Stopped)
        org.junit.Assert.assertEquals("332×138 widget with a pill", "2", count(stopped, widget, 332f, 138f, CardPart.ALL))
    }

    @Test
    fun slots() {
        val words = Scenes.words()
        for (dark in listOf(false, true)) {
            val pal = GraphPalette.of(dark)
            val panelW = 380f
            val panelH = 260f
            val wW = 332f
            val wH = 138f
            val cols = 3
            val cellW = (panelW + 16) * d
            val cellH = (20 + panelH + 8 + wH + 16) * d
            val rows = (shots.size + cols - 1) / cols
            val bmp = Bitmap.createBitmap((cols * cellW).toInt(), (rows * cellH).toInt(), Bitmap.Config.ARGB_8888)
            val cv = Canvas(bmp).apply { drawColor(pal.bg) }
            val label =
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = pal.ink
                    textSize = 13 * d
                }
            for ((i, s) in shots.withIndex()) {
                val x = (i % cols) * cellW
                val y = (i / cols) * cellH
                cv.drawText(s.title, x + 4 * d, y + 15 * d, label)
                val trs = if (s.carbs) listOf(Scenes.treatment("c", TreatmentKind.Carbs, 20.0, 15 * 60)) else emptyList()
                val model =
                    Scenes
                        .model(week, words, treatments = trs)
                        .copy(pump = s.pump, muteRule = MuteRule { t -> t.at.epochSecond + 30 * 60 })
                cv.drawBitmap(GlucoseCard.image(panelW, panelH, d, model, style, pal, CardSurface.TEST), x, y + 20 * d, null)
                cv.drawBitmap(GlucoseCard.image(wW, wH, d, model, style, pal, CardSurface.TEST), x, y + (20 + panelH + 8) * d, null)
            }
            bmp.captureRoboImage("build/goldens/pump-slots-${if (dark) "dark" else "light"}.png", roborazziOptions = SLOTS_GOLDEN)
        }
    }
}

private val SLOTS_GOLDEN = RoborazziOptions(taskType = RoborazziTaskType.Record)
