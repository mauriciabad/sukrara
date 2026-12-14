// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.notify

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.model.AlertUiState
import app.mauri.sukrara.core.model.CardStatus
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.pump.OverrideKind
import app.mauri.sukrara.core.model.pump.PumpFlow
import app.mauri.sukrara.graph.CardWords
import app.mauri.sukrara.graph.Freshness
import app.mauri.sukrara.graph.GlucoseCard
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.PumpCard
import app.mauri.sukrara.graph.RingSpec
import app.mauri.sukrara.graph.cardModelOf
import app.mauri.sukrara.graph.notificationCardStyle
import app.mauri.sukrara.graph.stats.toPoint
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
import java.time.Duration
import java.time.Instant
import java.util.Locale
import java.util.TimeZone
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Roborazzi goldens of the glucose notification's custom card ([NotificationCard.renderNotificationArt]: header,
 * collapsed header and chart stacked as the shade shows them), synthetic readings only: light + dark × fresh, struck
 * (8 min old), with the status pill. Drawn into build/goldens; `verifyGoldens` compares them with goldens/.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class NotificationCardShotsTest {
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
    }

    /** A synthetic day ending [age] before now (every 5 min, a slow wave around 140), the last value [last]. */
    private fun frame(
        age: Duration,
        dark: Boolean,
        last: Int? = null,
        status: CardStatus = CardStatus.None,
        storedDays: Long = 0,
        config: GraphConfig = GraphConfig(),
    ): CardFrame {
        val end = now.minus(age)

        fun wave(i: Int) = (140 + 60 * sin(2 * PI * i / 96.0) + 8 * sin(2 * PI * i / 11.0)).roundToInt()
        val readings =
            (288 downTo 0).map { i -> Reading(end.minusSeconds(i * 300L), if (i == 0 && last != null) last else wave(i), 0.6, SYNTH) }
        // the stored days before the live window: high all along (250), every 5 min
        val older =
            (storedDays * 288 downTo 1).map { i -> Reading(readings.first().t.minusSeconds(i * 300L), 250, null, SYNTH) }
        val g =
            GlucoseState.Initial.copy(
                spec = SourceSpec.YourSensor,
                latest = readings.last(),
                recent = readings,
                sensor = SensorState.Active(now.plus(Duration.ofDays(6))),
                alerts = AlertUiState(status = status),
            )
        return CardFrame(g, emptyList(), config, dark, older)
    }

    private fun shoot(
        frame: CardFrame,
        name: String,
        pump: PumpCard? = null,
    ) {
        val model = cardModelOf(frame.state, frame.treatments, now, CardWords.of(context.resources), frame.slots(now), pump)
        val latest = frame.state.latest!!
        val look = Freshness.look(latest.mgdl, latest.t.epochSecond, latest.rate, now.epochSecond, latest.trend?.band)
        val bg = NotificationCard.background(look, latest.mgdl, frame.config)
        val art = NotificationCard.renderNotificationArt(context, model, frame.config, bg, frame.dark, 300f)
        val gap = 8
        val parts = listOfNotNull(art.header, art.collapsed, art.graph)
        val out = Bitmap.createBitmap(parts.maxOf { it.width }, parts.sumOf { it.height } + gap * (parts.size + 1), Bitmap.Config.ARGB_8888)
        Canvas(out).apply {
            drawColor(if (frame.dark) Color.rgb(0x1B, 0x1B, 0x1F) else Color.rgb(0xF4, 0xF3, 0xF8))
            var y = gap.toFloat()
            for ((i, p) in parts.withIndex()) {
                // the header pictures sit on the card's range colour, the chart on the theme's surface
                if (i < 2) drawRect(0f, y, p.width.toFloat(), y + p.height, android.graphics.Paint().apply { color = bg })
                drawBitmap(p, 0f, y, null)
                y += p.height + gap
            }
        }
        out.captureRoboImage("build/goldens/notification-card-$name.png", roborazziOptions = GOLDEN)
    }

    @Test
    fun cards() {
        for (dark in listOf(false, true)) {
            val theme = if (dark) "dark" else "light"
            shoot(frame(Duration.ofMinutes(1), dark), "fresh-$theme")
            shoot(frame(Duration.ofMinutes(8), dark), "struck-$theme")
            shoot(frame(Duration.ofMinutes(1), dark, last = 62, status = CardStatus.Needed(lowSide = true)), "pill-$theme")
            // a pump card (docs/54 G7, S5): active insulin and a pause with its end
            val pump =
                PumpCard(
                    t = now.epochSecond - 60,
                    iob = 2.4,
                    rate = 0.0,
                    flow = PumpFlow.Paused,
                    states = listOf(PumpCard.State(OverrideKind.Paused, now.epochSecond - 1200, now.epochSecond + 1800)),
                )
            shoot(frame(Duration.ofMinutes(1), dark), "pump-$theme", pump)
        }
    }

    /**
     * Without the range colour the notification's ground is System UI's own (see-through over the blur on a Pixel,
     * [ShadeColor]): the chart sits on it, an opaque panel would show as a box of another colour. On the range colour the
     * chart keeps its panel in the theme's surface.
     */
    @Test
    fun `the chart has a panel of its own only on the range colour`() {
        for (dark in listOf(false, true)) {
            val f = frame(Duration.ofMinutes(1), dark)
            val model = cardModelOf(f.state, f.treatments, now, CardWords.of(context.resources), f.slots(now))
            val plain = NotificationCard.renderNotificationArt(context, model, f.config, null, dark, 300f).graph!!
            // the top edge's middle: the panel only (the plot is inset by its padding)
            assertEquals("no panel on the system's ground (dark=$dark)", 0, Color.alpha(plain.getPixel(plain.width / 2, 1)))
            val ranged = NotificationCard.renderNotificationArt(context, model, f.config, 0xFF4CAF50.toInt(), dark, 300f).graph!!
            assertEquals("the panel on the range colour (dark=$dark)", 255, Color.alpha(ranged.getPixel(ranged.width / 2, 1)))
        }
    }

    @Test
    fun `the slots count the stored days like home, not only the live 24 h`() {
        fun texts(f: CardFrame) =
            GlucoseCard.slotTexts(
                cardModelOf(f.state, f.treatments, now, CardWords.of(context.resources), f.slots(now)),
                notificationCardStyle(f.config),
                3,
            )
        // two slots, time in range 1 d and 7 d: a 7-day window needs the stored days (≥ 25 % covered); no recent
        // treatment's 30 days never are here
        val dayAndWeek =
            GraphConfig(
                slots = listOf(RingSpec(86_400L), RingSpec(7 * 86_400L), RingSpec(14 * 86_400L, on = false)),
                lastElse = RingSpec(30 * 86_400L),
            )
        val live = texts(frame(Duration.ofMinutes(1), false, config = dayAndWeek))
        val week = texts(frame(Duration.ofMinutes(1), false, storedDays = 6, config = dayAndWeek))
        assertEquals(1, live.size)
        assertEquals(2, week.size)
        assertEquals(live[0], week[0])

        fun pct(s: Pair<String, String>) = s.first.removeSuffix("%").toInt()
        assertTrue("7 days of mostly high read lower than the last day: $week", pct(week[1]) < pct(week[0]))
    }

    private companion object {
        val SYNTH = SourceId("synthetic")
    }
}

/** A golden: always drawn into build/goldens, whatever Roborazzi's task; `verifyGoldens` compares its fingerprint. */
@OptIn(ExperimentalRoborazziApi::class)
private val GOLDEN = RoborazziOptions(taskType = RoborazziTaskType.Record)
