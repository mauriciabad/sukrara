// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import android.graphics.Bitmap
import app.mauri.sukrara.core.data.readings.TrendReadings
import app.mauri.sukrara.core.data.settings.SurfaceSettings
import app.mauri.sukrara.core.model.TrendSame
import app.mauri.sukrara.core.model.pump.OverrideKind
import app.mauri.sukrara.core.testing.Contracts
import app.mauri.sukrara.core.testing.InMemorySettingsRepository
import app.mauri.sukrara.graph.stats.GlucosePoint
import app.mauri.sukrara.graph.stats.TirRange
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** [GraphSettings.config]: the person's `graph.*` settings reach every card surface's style, and the drawn card. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GraphSettingsTest {
    private val settings = InMemorySettingsRepository()
    private val now = 1_800_000_000L

    @Before
    fun setUp() = RoundedFont.init(RuntimeEnvironment.getApplication())

    @Test fun defaultsAreTheSchemas() =
        runTest {
            assertEquals(GraphConfig(), GraphSettings.config(settings).first())
        }

    /** #289, #315: *Same as your pump* (on with a pump until the person chooses) draws the pump's arrows; off, the person's own look. */
    @Test fun theArrowsLookIsThePumpsWhileItIsTheSame() =
        runTest {
            suspend fun drawn(pump: Boolean) = GraphSettings.config(settings, flowOf(pump)).first().arrows
            assertEquals(ArrowStyle.TURNING, drawn(pump = false))
            assertEquals(ArrowStyle.STACKED, drawn(pump = true))
            settings.set(TrendReadings.Same, TrendSame.Off.id)
            assertEquals(ArrowStyle.TURNING, drawn(pump = true))
            settings.set(GraphSettings.Arrows, ArrowStyle.STEPPED.key)
            assertEquals("the person's own", ArrowStyle.STEPPED, drawn(pump = true))
            settings.set(GraphSettings.Arrows, ArrowStyle.TURNING.key)
            settings.set(TrendReadings.Same, TrendSame.On.id)
            assertEquals("as the sensor's app", ArrowStyle.STEPPED, drawn(pump = false))
        }

    @Test fun everyReadKeyLandsInTheConfig() =
        runTest {
            settings.set(GraphSettings.Hours, 6.0)
            settings.set(GraphSettings.GridHours, 2.0)
            settings.set(GraphSettings.Slots, "TIR:86400:1,IOB:0:0,GMI:1209600:1")
            settings.set(GraphSettings.Last, false)
            settings.set(GraphSettings.Side, false)
            settings.set(GraphSettings.ColumnCrown, false)
            settings.set(GraphSettings.RingMarks, false)
            settings.set(GraphSettings.RingRange, "TIGHT")
            settings.set(GraphSettings.LastRapidHours, 2.5)
            settings.set(GraphSettings.LastCarbsHours, 0.5)
            settings.set(GraphSettings.MetricsCount, "2")
            settings.set(GraphSettings.MetricsCountPlace.getValue(GraphPlace.NOTIFICATION), "0")
            settings.set(GraphSettings.MetricsFit, "smaller")
            settings.set(GraphSettings.MetricsSide, "left")
            settings.set(GraphSettings.TemporaryPlace, "before")
            settings.set(GraphSettings.PumpStatus, "limited,sleep,stopped")
            val c = GraphSettings.config(settings).first()
            assertEquals(6, c.hours(GraphPlace.APP))
            assertEquals(6, c.hours(GraphPlace.WIDGETS))
            assertEquals(2, c.gridHours)
            assertEquals(listOf(SlotKind.TIR, SlotKind.IOB, SlotKind.GMI), c.metrics(sendsIob = false).map { it.kind })
            assertEquals(RingSpec.INSULIN, c.metrics(sendsIob = true)[1])
            assertFalse(c.lastOn)
            assertEquals("how long it shows is kept while it's off", LastShown(9_000, 1_800), c.lastShown)
            assertEquals(listOf(2, 0, 2), GraphPlace.entries.map(c::metricsShown))
            assertTrue(c.metricsSmaller && c.mainLeft && c.temporaryBefore)
            assertEquals("insulin stopped isn't a choice", setOf(OverrideKind.Limited, OverrideKind.Sleep), c.pump.statuses)
            val st = c.appPanelStyle()
            assertEquals(2, st.maxSlots)
            assertEquals(null, st.last)
            assertEquals(0, notificationCardStyle(c).maxSlots)
            assertEquals("a widget's own", 3, widgetCardStyle(CardSurface.WIDGET_VALUE, c, PlaceOverrides(slots = 3)).maxSlots)
            assertFalse(c.side || c.columnCrown || c.ringMarks)
            assertEquals(TirRange.TIGHT, c.ringRange)
        }

    /** *Countdown starts* moves the card's ring too: the ring of a sensor 5 h from its end shows with 8 h, not with 4. */
    @Test fun theCountdownRingFollowsItsHours() =
        runTest {
            val model =
                CardModel(
                    // a week of them: a ring shows only over enough readings
                    readings = (0..8 * 288).map { GlucosePoint(now - it * 300L, 110, 0.0) },
                    treatments = emptyList(),
                    nowS = now,
                    words = Scenes.words(),
                    sensor = SensorInfo(now - 10 * 86_400, now + 5 * 3_600),
                )

            suspend fun draw(style: (GraphConfig) -> CardStyle): Bitmap {
                val st = style(GraphSettings.config(settings).first())
                return GlucoseCard.image(379f, 300f, 2f, model, st, GraphPalette.of(false), CardSurface.TEST)
            }
            val styles =
                listOf<(GraphConfig) -> CardStyle>(
                    { it.appPanelStyle() },
                    { widgetCardStyle(CardSurface.WIDGET_COMBINED, it) },
                    { notificationCardStyle(it) },
                    { lockWidgetCardStyle(it) },
                )
            val ring = styles.map { draw(it) }
            settings.set(SurfaceSettings.CountdownHours, 4.0)
            assertEquals(4, GraphSettings.config(settings).first().countdownHours)
            for ((i, style) in styles.withIndex()) assertFalse("style $i", ring[i].sameAs(draw(style)))
        }

    /** #315: not chosen = by the pump; a text that isn't exactly three metrics (an older app's too) reads the same. */
    @Test fun theMetricsNotChosenAreByThePump() =
        runTest {
            val day = 86_400L
            for (text in listOf(
                "",
                "TIR:604800:1:1,TIR:2592000:1:1,GMI:1209600:1:0",
                "TIR:86400:0,GMI:604800:1",
                "IOB:0:0,IOB:0:0,TIR:86400:1",
            )) {
                settings.set(GraphSettings.Slots, text)
                val c = GraphSettings.config(settings).first()
                assertEquals(text, null, c.slots)
                assertEquals(
                    listOf(SlotKind.IOB to 0L, SlotKind.TIR to 7 * day, SlotKind.TIR to 30 * day),
                    c.metrics(true).map {
                        it.kind to
                            it.windowS
                    },
                )
                assertEquals(listOf(7 * day to false, 30 * day to true, day to true), c.metrics(false).map { it.windowS to it.faded })
                // the card makes the same list for its own pump
                val st = c.appPanelStyle()
                assertEquals(c.metrics(true), st.metrics(PumpCard(0, 1.0, true, 0.5)))
                assertEquals(c.metrics(false), st.metrics(PumpCard(0, null, false, 0.5)))
                assertEquals(c.metrics(false), st.metrics(null))
            }
            val own = listOf(RingSpec(day, faded = false), RingSpec.INSULIN, RingSpec(14 * day, kind = SlotKind.GMI))
            assertEquals("TIR:86400:0,IOB:0:0,GMI:1209600:1", GraphText.slotsText(own))
            assertEquals(own, GraphText.parseSlots(GraphText.slotsText(own)))
        }

    @Test fun theStructuredKeysLandInTheConfig() =
        runTest {
            settings.set(GraphSettings.Slots, "GMI:86400:0,AVERAGE:604800:1,CV:2592000:0")
            settings.set(GraphSettings.RingOrder, "VERY_HIGH,HIGH,TARGET,TIGHT,LOW,VERY_LOW")
            settings.set(GraphSettings.Lines, "120,80")
            settings.set(GraphSettings.Marks, "rapid:point,long:point,carbs:point+amount,note:")
            settings.set(GraphSettings.PlaceHours.getValue(GraphPlace.NOTIFICATION), 3.0)
            settings.set(GraphSettings.SensorTimePlace.getValue(GraphPlace.WIDGETS), "off")
            val c = GraphSettings.config(settings).first()
            assertEquals(listOf(SlotKind.GMI, SlotKind.AVERAGE, SlotKind.CV), c.slots!!.map { it.kind })
            assertFalse(c.slots!![0].faded)
            assertEquals("a GMI covers a week at least", 7 * 86_400L, c.slots!![0].windowS)
            assertEquals(
                "VERY_HIGH,HIGH,TARGET,TIGHT,LOW,VERY_LOW",
                GraphText.ringOrderText(c.ringOrder),
            )
            assertEquals(listOf(80, 120), c.lines)
            assertTrue(c.marks.has("carbs", MarkShow.AMOUNT))
            assertFalse(c.marks.has("rapid", MarkShow.LINE))
            assertEquals(3, c.hours(GraphPlace.NOTIFICATION))
            assertEquals(c.appHours, c.hours(GraphPlace.APP))
            assertFalse(c.sensorTime(GraphPlace.WIDGETS))
            assertTrue(c.sensorTime(GraphPlace.APP))
        }

    /** #209: the app's time shown is the shared one; a place follows it (0) or has its own. The app has no own value. */
    @Test fun theAppUsesTheSharedTimeShownAndAPlaceItsOwn() =
        runTest {
            settings.set(GraphSettings.Hours, 6.0)
            settings.set(GraphSettings.PlaceHours.getValue(GraphPlace.WIDGETS), 24.0)
            var c = GraphSettings.config(settings).first()
            assertEquals(listOf(6, 6, 24), GraphPlace.entries.map(c::hours))
            assertEquals(6L * 3600, c.appPanelStyle().graph?.windowS)
            assertEquals(mapOf(GraphPlace.WIDGETS to 24), c.placeHours)
            settings.set(GraphSettings.PlaceHours.getValue(GraphPlace.WIDGETS), 0.0)
            c = GraphSettings.config(settings).first()
            assertEquals(emptyMap<GraphPlace, Int>(), c.placeHours)
            assertEquals(6, c.hours(GraphPlace.WIDGETS))
            assertFalse(
                "the app has no place key",
                GraphPlace.APP in GraphSettings.PlaceHours || GraphPlace.APP in GraphSettings.SensorTimePlace,
            )
        }

    /** The places that can differ are the schema's `places.android`, by name, each with its own key in that order. */
    @Test fun thePlacesAreTheSchemas() {
        val schema = Json.parseToJsonElement(Contracts.file("settings/settings.json").readText()).jsonObject
        val settings = schema.getValue("settings").jsonArray.map { it.jsonObject }
        for (id in listOf("graph.hours.place", "graph.sensorTime.place")) {
            val s = settings.single { it.getValue("id").jsonPrimitive.content == id }
            val places =
                s
                    .getValue("places")
                    .jsonObject
                    .getValue("android")
                    .jsonArray
                    .map { it.jsonPrimitive.content }
            assertEquals(id, places, GraphPlace.OWN_NAMES)
            val keys =
                s
                    .getValue("android")
                    .jsonObject
                    .getValue("key")
                    .jsonPrimitive.content
                    .split(',')
            val ours = if (id == "graph.hours.place") GraphSettings.PlaceHours else GraphSettings.SensorTimePlace
            assertEquals(id, keys, GraphPlace.OWN.map { ours.getValue(it).key })
        }
    }

    /** #209: the sensor's time left is the app's, every place follows it; a place's Same / On / Off is its own. */
    @Test fun eachPlaceFollowsTheAppsSensorTimeUnlessItHasItsOwn() =
        runTest {
            settings.set(GraphSettings.SensorTime, false)
            settings.set(GraphSettings.SensorTimePlace.getValue(GraphPlace.NOTIFICATION), "on")
            var c = GraphSettings.config(settings).first()
            assertFalse(c.sensorTime(GraphPlace.APP))
            assertTrue(c.sensorTime(GraphPlace.NOTIFICATION))
            assertFalse(c.sensorTime(GraphPlace.WIDGETS))
            settings.set(GraphSettings.SensorTime, true)
            settings.set(GraphSettings.SensorTimePlace.getValue(GraphPlace.WIDGETS), "off")
            settings.set(GraphSettings.SensorTimePlace.getValue(GraphPlace.NOTIFICATION), "same")
            c = GraphSettings.config(settings).first()
            assertEquals(mapOf(GraphPlace.WIDGETS to false), c.sensorPlace)
            assertTrue(c.sensorTime(GraphPlace.APP) && c.sensorTime(GraphPlace.NOTIFICATION))
            // an unknown stored name reads as Same
            settings.set(GraphSettings.SensorTimePlace.getValue(GraphPlace.WIDGETS), "maybe")
            assertTrue(GraphSettings.config(settings).first().sensorTime(GraphPlace.WIDGETS))
            // the values are the schema's option list, in order
            assertEquals(
                app.mauri.sukrara.settings.SettingsSpec.OPTIONS
                    .getValue("placeOverride"),
                PlaceOverride.entries.map { it.key },
            )
        }

    @Test fun damagedTextReadsAsTheDefault() =
        runTest {
            settings.set(GraphSettings.Slots, "TIR:86400:1")
            settings.set(GraphSettings.RingOrder, "TIGHT,TIGHT,LOW")
            settings.set(GraphSettings.Lines, "abc,5,100,100,999")
            val c = GraphSettings.config(settings).first()
            assertEquals(null, c.slots)
            assertEquals(RingSpec.DEFAULT_RING_ORDER, c.ringOrder)
            assertEquals(listOf(100), c.lines)
        }

    @Test fun bandsStayInOrderWhateverIsStored() =
        runTest {
            // a high range below the low one can't be drawn: the config clamps it like the renderer does
            settings.set(GraphSettings.Bands[1], 90.0)
            settings.set(GraphSettings.Bands[3], 95.0)
            val b = GraphSettings.config(settings).first().bands
            assertTrue("$b", b.low < b.tight && b.tight <= b.high && b.high < b.veryHigh)
        }

    /** A changed range changes the card the widgets and home draw (not only the settings page). */
    @Test fun aChangedRangeChangesTheDrawnCard() =
        runTest {
            val model =
                CardModel(
                    readings = (0..60).map { GlucosePoint(now - (60 - it) * 60L, 170, 0.0) },
                    treatments = emptyList(),
                    nowS = now,
                    words = Scenes.words(),
                )

            fun draw(c: GraphConfig) =
                GlucoseCard.image(
                    200f,
                    100f,
                    2f,
                    model,
                    widgetCardStyle(CardSurface.WIDGET_VALUE, c),
                    GraphPalette.of(false),
                    CardSurface.WIDGET_VALUE,
                )

            val before = GraphSettings.config(settings).first()
            // "high above" 160: the reading of 170 is high now
            settings.set(GraphSettings.Bands[3], 160.0)
            val after = GraphSettings.config(settings).first()
            assertEquals(160, after.bands.high)
            assertEquals(after.bands, after.appPanelStyle().bands)
            assertEquals(after.bands, widgetCardStyle(CardSurface.WIDGET_GRAPH, after).graph?.bands)
            assertFalse("the value's colour follows the new range", draw(before).sameAs(draw(after)))
        }
}
