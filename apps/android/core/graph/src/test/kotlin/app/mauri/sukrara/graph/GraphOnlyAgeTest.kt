// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import android.graphics.Canvas
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.graph.Fixtures.double
import app.mauri.sukrara.graph.Fixtures.long
import app.mauri.sukrara.graph.Fixtures.str
import app.mauri.sukrara.graph.stats.Bands
import app.mauri.sukrara.graph.stats.GlucosePoint
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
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
import java.time.Instant
import java.util.Locale
import java.util.TimeZone

/**
 * A card without a value (the graph widget) shows its data's age: every case of contracts/graph/freshness, drawn
 * through the widget-graph surface at 332 × 138, marks its `graph_only` (Mac: FreshnessFixtureTests.graphOnly).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GraphOnlyAgeTest {
    private val savedZone = TimeZone.getDefault()
    private val savedLocale = Locale.getDefault()
    private val now = 1_800_000_000L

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

    @Test fun everyCaseMarksItsAge() {
        val cases = Fixtures.read("freshness/freshness.json")["cases"] as JsonArray
        assertTrue(cases.isNotEmpty())
        val words = Scenes.words()
        val st =
            CardStyle(
                graph = GraphStyle(),
                rings = emptyList(),
                value = false,
                sensorTime = false,
                bands = Bands(),
                unit = GlucoseUnit.MGDL,
            )
        val fails =
            cases.mapNotNull { e ->
                val c = e.jsonObject
                val want = (c["expect"] as JsonObject)["graph_only"].str()
                val age = c["age"].long()
                val sgv = c["sgv"].long()?.toInt()
                val readings =
                    if (age == null || sgv == null) {
                        emptyList()
                    } else {
                        (60 downTo 1).map { GlucosePoint(now - age - it * 60L, 120, 0.0) } +
                            GlucosePoint(now - age, sgv, c["rate"].double(), staleS = c["stale_s"].long() ?: Freshness.STALE_S)
                    }
                val model = CardModel(readings, emptyList(), now, words)
                val lay =
                    GlucoseCard.draw(
                        Canvas(),
                        332f,
                        138f,
                        model,
                        st,
                        GraphPalette.of(false),
                        1f,
                        CardSurface.WIDGET_GRAPH,
                        CardPart.ALL,
                    )
                val mark = lay.first("graph.age")?.info
                val chart = lay.first("chart") != null
                val ok =
                    when (want) {
                        "none" -> mark == null && chart
                        "face" -> mark == null && lay.first("value.none") != null
                        else -> mark == want && chart
                    }
                if (ok) null else "${c["name"].str()}: want $want, got mark=$mark chart=$chart"
            }
        assertTrue(fails.joinToString("\n"), fails.isEmpty())
    }

    private fun graphOnly(
        age: Long,
        w: Float,
        h: Float = 138f,
    ): CardLayout {
        val readings = (60 downTo 1).map { GlucosePoint(now - age - it * 60L, 120, 0.0) } + GlucosePoint(now - age, 118, 0.2)
        val st =
            CardStyle(
                graph = GraphStyle(),
                rings = emptyList(),
                value = false,
                sensorTime = false,
                bands = Bands(),
                unit = GlucoseUnit.MGDL,
            )
        val model = CardModel(readings, emptyList(), now, Scenes.words())
        return GlucoseCard.draw(Canvas(), w, h, model, st, GraphPalette.of(false), 1f, CardSurface.WIDGET_GRAPH, CardPart.ALL)
    }

    /** G2 review: a widget drawn while fresh that the launcher stops redrawing still says when its data is from. */
    @Test fun freshChartShowsTheReadingTime() {
        val lay = graphOnly(age = 10, w = 332f)
        assertEquals("time", lay.first("graph.age")?.info)
        val time = Freshness.timeText(now - 10, now)
        assertTrue("$time in ${lay.all("time.text").map { it.info }}", lay.all("time.text").any { it.info == time })
    }

    /**
     * An ended sensor says "Sensor ended" with the flag over the chart, never the last reading's time (a gap), at every
     * graph widget size (Mac: FreshnessFixtureTests.anEndedSensorIsNeverAGap).
     */
    @Test fun endedIsNeverAGap() {
        val age = 4200L
        val readings = (60 downTo 1).map { GlucosePoint(now - age - it * 60L, 120, 0.0) } + GlucosePoint(now - age, 118, 0.2)
        val sensor = SensorInfo(now - 15 * 86_400L - 3600, now - 3600, now - 15 * 86_400L)
        val st =
            CardStyle(graph = GraphStyle(), rings = emptyList(), value = false, sensorTime = true, bands = Bands(), unit = GlucoseUnit.MGDL)
        val model = CardModel(readings, emptyList(), now, Scenes.words(), sensor = sensor)
        val last = Freshness.timeText(now - age, now)
        for ((w, h) in listOf(170f to 170f, 320f to 80f, 320f to 170f, 60f to 60f)) {
            val lay = GlucoseCard.draw(Canvas(), w, h, model, st, GraphPalette.of(false), 1f, CardSurface.WIDGET_GRAPH, CardPart.ALL)
            assertEquals("${w}x$h", "ended", lay.first("graph.age")?.info)
            assertTrue("${w}x$h: ${lay.all("time.text").map { it.info }}", lay.all("time.text").none { it.info == last })
        }
    }

    /**
     * A new sensor warming up says so in the pill over the chart ("Warming up · 40m", "Almost ready" past the warm-up's
     * end), never the previous sensor's last reading time (a gap) nor the countdown at the value's size (#27), at every
     * graph widget size (Mac: FreshnessFixtureTests.aWarmingUpSensorIsNeverAGap).
     */
    @Test fun warmupIsNeverAGap() {
        val age = 7500L // off the hour: a 24-hour hour label never equals the reading's time
        val readings = (60 downTo 1).map { GlucosePoint(now - age - it * 60L, 120, 0.0) } + GlucosePoint(now - age, 110, 0.0)
        val st =
            CardStyle(graph = GraphStyle(), rings = emptyList(), value = false, sensorTime = true, bands = Bands(), unit = GlucoseUnit.MGDL)
        val last = Freshness.timeText(now - age, now)
        val cases =
            listOf(
                SensorInfo(now - 1200, now + 1_208_400, now + 2400) to "Warming up · 40m",
                SensorInfo(now - 3900, now + 1_205_700, now - 300) to "Almost ready",
            )
        for ((sensor, want) in cases) {
            val model = CardModel(readings, emptyList(), now, Scenes.words(), sensor = sensor)
            for ((w, h) in listOf(170f to 170f, 320f to 80f, 320f to 170f, 60f to 60f)) {
                val lay = GlucoseCard.draw(Canvas(), w, h, model, st, GraphPalette.of(false), 1f, CardSurface.WIDGET_GRAPH, CardPart.ALL)
                assertEquals("${w}x$h", "warmup", lay.first("graph.age")?.info)
                assertEquals("${w}x$h", want, lay.first("graph.age.text")?.info)
                assertTrue("${w}x$h: ${lay.all("time.text").map { it.info }}", lay.all("time.text").none { it.info == last })
                assertTrue("${w}x$h: no countdown at the value's size", lay.all("value.warmup").isEmpty())
                assertTrue("${w}x$h: the pill's size", lay.first("graph.age")!!.box!!.height() <= 18f * 1.7f)
            }
        }
    }

    /**
     * MiniMed's notification says that the sensor warms up, not until when: *Warming up* alone on every kind of card and
     * for TalkBack, no time, no ring, no sensor's end made up from it, nothing planned to redraw.
     */
    @Test fun aWarmUpWithoutAKnownEndSaysOnlyThat() {
        val state = SensorState.WarmingUp(readyAt = null, saidAt = Instant.ofEpochSecond(now - 3600))
        assertNull("no dates for the alarms and reminders", state.cardInfo())
        val sensor = state.cardSensor(Instant.ofEpochSecond(now))
        val readings = listOf(GlucosePoint(now - 600, 110, 0.0))
        val words = Scenes.words()
        val model = CardModel(readings, emptyList(), now, words, sensor = sensor)
        val look = SensorBadge.look(sensor, now, now - 600, words)!!
        assertNull(SensorBadge.ring(look, sensor, now, 8))
        assertNull(look.warmupLine(now, words))
        assertNull(GlucoseState.Initial.copy(sensor = state).nextCardChangeAt(now))
        for (value in listOf(true, false)) {
            val st =
                CardStyle(
                    graph = GraphStyle(),
                    rings = emptyList(),
                    value = value,
                    sensorTime = true,
                    bands = Bands(),
                    unit = GlucoseUnit.MGDL,
                )
            for ((w, h) in listOf(170f to 170f, 320f to 80f, 320f to 170f, 60f to 60f)) {
                val lay = GlucoseCard.draw(Canvas(), w, h, model, st, GraphPalette.of(false), 1f, CardSurface.WIDGET_GRAPH, CardPart.ALL)
                val said = lay.first(if (value) "value.warmup.text" else "graph.age.text")?.info
                assertEquals("${w}x$h value=$value", "Warming up", said)
                // the chart's hour labels alone: no "Ready at", nor the old sensor's last reading
                val times = lay.all("time.text").map { it.info.orEmpty() }
                assertTrue("${w}x$h value=$value: $times", times.none { "eady" in it || it == Freshness.timeText(now - 600, now) })
            }
        }
        val spoken = A11y.value(model, Bands(), CardSurface.WIDGET_GRAPH, GlucoseUnit.MGDL)
        assertEquals("Sensor warming up", spoken)
        val face = GlucoseCard.face(GlucoseState.Initial.copy(sensor = state), now, CardSurface.QUICK_TILE, GlucoseUnit.MGDL)
        assertEquals(GlucoseLook.State.WARMING_UP, face.state)
        assertNull(face.warmup)
        assertEquals(listOf(BarParts.Sign(BarParts.Mark.NO_READINGS)), BarParts.of(face, null, BarText.GLUCOSE).parts)
    }

    /** The pill never grows past the chart, however narrow the widget (the widest label: icon + time). */
    @Test fun pillStaysInsideTheChart() {
        for (w in listOf(40f, 60f, 90f, 140f, 332f)) {
            for (age in listOf(10L, 400L, 1500L)) {
                val lay = graphOnly(age, w, h = 60f)
                val chart = checkNotNull(lay.first("chart")?.box) { "w=$w age=$age: no chart" }
                val pill = checkNotNull(lay.first("graph.age")?.box) { "w=$w age=$age: no pill" }
                assertTrue("w=$w age=$age: $pill outside $chart", pill.left >= chart.left && pill.right <= chart.right)
            }
        }
    }
}
