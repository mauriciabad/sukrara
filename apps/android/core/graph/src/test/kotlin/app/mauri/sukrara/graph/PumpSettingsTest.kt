// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import android.graphics.Bitmap
import app.mauri.sukrara.core.data.settings.Setting
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.pump.AutoDose
import app.mauri.sukrara.core.model.pump.OverrideKind
import app.mauri.sukrara.core.model.pump.PartKind
import app.mauri.sukrara.core.model.pump.PumpAlgorithm
import app.mauri.sukrara.core.model.pump.PumpCaps
import app.mauri.sukrara.core.model.pump.PumpRank
import app.mauri.sukrara.core.model.pump.PumpRate
import app.mauri.sukrara.core.model.pump.PumpScale
import app.mauri.sukrara.core.model.pump.PumpSourceInfo
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.PumpSystem
import app.mauri.sukrara.core.testing.InMemorySettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import java.time.ZoneOffset

/**
 * Settings › Pump (schema section `pump`) through [GraphSettings.pumpLook]: every setting lands in [GraphConfig.pump],
 * and changing it changes the drawn card or the rate the pump logic computes (docs/54 S1). The made-up day of
 * [PumpDayScene]; the Mac's PumpSettingsTests the same.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PumpSettingsTest {
    private val settings = InMemorySettingsRepository()
    private val now = PumpDayScene.NOW
    private val p = GraphSettings.Pump

    @Before
    fun setUp() = RoundedFont.init(RuntimeEnvironment.getApplication())

    private suspend fun config() = GraphSettings.config(settings).first()

    @Test fun defaultsAreTheSchemas() =
        runTest {
            assertEquals(PumpLook(), config().pump)
            assertEquals(PumpBands.DEFAULTS, PumpLook().bands)
            assertEquals("not answered", "", settings.flow(p.System).first())
            assertFalse(GraphSettings.usesPump(settings).first())
            assertEquals(BarText.GLUCOSE.key, settings.flow(p.IobBeside).first())
        }

    @Test fun everySettingLandsInTheLook() =
        runTest {
            settings.set(p.Shape, "cookie")
            settings.set(p.Corrections, false)
            settings.set(p.Window, 60.0)
            settings.set(p.ScaleAuto, false)
            settings.set(p.TipTimes, 0.0)
            settings.set(p.TipExtra, 1.5)
            settings.set(p.ColourDays, 14.0)
            settings.set(p.Reservoir, "timeFirst")
            settings.set(p.Battery, "units")
            settings.set(p.ModeNames, """{"less":"Gym","more":" ","nope":"x"}""")
            settings.set(p.Line, "paused,less")
            settings.set(p.Bands, "paused,sleep")
            val l = config().pump
            assertEquals(PumpShapeKind.COOKIE, l.shape)
            assertFalse(l.corrections)
            assertEquals(60, l.windowMin)
            assertEquals(PumpScale(auto = false, colourDays = 14, tipTimes = 0.0, tipExtra = 1.5), l.scale)
            assertEquals(BadgeFormat.TIME_FIRST, l.reservoir)
            assertEquals(BadgeFormat.UNITS, l.battery)
            assertEquals(mapOf(OverrideKind.Less to "Gym"), l.modeNames)
            assertEquals("insulin stopped always shows", setOf(FloorKind.PAUSED, FloorKind.LESS, FloorKind.STOPPED), l.line)
            assertEquals("and always shades", setOf(FloorKind.PAUSED, FloorKind.SLEEP, FloorKind.STOPPED), l.bands)
        }

    /** Each part of the graph is the app's, a place's own over it, and lands in that place's card. */
    @Test fun eachPartIsThePlacesOwnOverTheApps() =
        runTest {
            assertEquals(emptyMap<GraphPart, PartShow>(), config().parts)
            settings.set(GraphSettings.Parts.getValue(GraphPart.LINE), false)
            settings.set(GraphSettings.PartPlaces.getValue(GraphPart.LINE).getValue(GraphPlace.WIDGETS), "on")
            settings.set(GraphSettings.PartPlaces.getValue(GraphPart.SET).getValue(GraphPlace.NOTIFICATION), "off")
            val c = config()
            assertEquals(PartShow(app = false, own = mapOf(GraphPlace.WIDGETS to true)), c.part(GraphPart.LINE))
            assertEquals("no line and no shading in the app", emptySet<FloorKind>(), c.graphStyle(3, GraphPlace.APP).pumpLine)
            assertEquals(PumpLook.LINE, c.graphStyle(3, GraphPlace.WIDGETS).pumpLine)
            assertFalse(PartKind.Site in c.graphStyle(3, GraphPlace.NOTIFICATION).pumpParts)
            assertTrue(PartKind.Site in c.graphStyle(3, GraphPlace.APP).pumpParts)
            for (k in GraphPart.entries) {
                assertEquals(
                    k.places,
                    GraphSettings.PartPlaces
                        .getValue(k)
                        .keys
                        .toList(),
                )
            }
        }

    @Test fun theOptionListsAreTheSchemas() {
        val o = app.mauri.sukrara.settings.SettingsSpec.OPTIONS
        assertEquals(o["pumpShape"], PumpShapeKind.entries.map { it.id })
        assertEquals(o["pumpBadges"], BadgeFormat.entries.map { it.id })
        assertEquals(o["pumpLine"], PumpLook.LINE_OPTIONS.map { it.id })
        assertEquals(o["pumpBand"], PumpLook.BAND_OPTIONS.map { it.id })
        assertEquals(o["pumpMode"], PumpLook.MODES.keys.toList())
        assertEquals("paused,limited,manual,less,more,sleep", p.Line.default)
        assertEquals("less,more,paused,limited,manual,holding", p.Bands.default)
    }

    @Test fun theStoredFormsGoBothWays() {
        assertEquals(PumpBands.DEFAULTS, PumpLook.kinds(PumpLook.bandsText(PumpBands.DEFAULTS)))
        assertEquals(
            "less,more,paused,limited,manual,holding".split(',').toSet(),
            PumpLook.bandsText(PumpBands.DEFAULTS).split(',').toSet(),
        )
        assertEquals(PumpLook.LINE, PumpLook.kinds(PumpLook.kindsText(PumpLook.LINE)))
        val names = mapOf(OverrideKind.Less to "Gym \"A\"", OverrideKind.Sleep to "Night")
        assertEquals(names, PumpLook.modeNames(PumpLook.modeNamesText(names)))
        assertEquals("", PumpLook.modeNamesText(emptyMap()))
        assertEquals(emptyMap<OverrideKind, String>(), PumpLook.modeNames("not json"))
        // a number beside the glucose reads as a glucose, a goal or insulin: never a name, also from a wearer's phone
        val numbers = """{"less":"120","more":"5.5","sleep":"2nd shift"}"""
        assertEquals(mapOf(OverrideKind.Sleep to "2nd shift"), PumpLook.modeNames(numbers))
        assertEquals("", PumpLook.modeNamesText(mapOf(OverrideKind.Less to "120")))
    }

    /** Yes to the pump takes every treatment's mute line off; no puts them back as Sukrara starts them. */
    @Test fun usingAPumpSetsItsDefaults() =
        runTest {
            GraphSettings.choosePump(settings, PumpSystem.Omnipod5)
            assertTrue(GraphSettings.usesPump(settings).first())
            val m = config().marks
            assertTrue(MarkShow.KINDS.none { m.has(it, MarkShow.LINE) })
            assertTrue("the rest stays", m.has("rapid", MarkShow.POINT) && m.has("rapid", MarkShow.AMOUNT))
            // another pump is no first one: a mute line put back by hand stays
            settings.update(GraphSettings.Marks) { GraphSettings.pumpMarks(MarkShow.parse(it), pump = false).text }
            GraphSettings.choosePump(settings, PumpSystem.Other)
            assertEquals(MarkShow.DEFAULT, config().marks)
            GraphSettings.choosePump(settings, null)
            assertFalse(GraphSettings.usesPump(settings).first())
            assertEquals(PumpSystem.NONE, settings.flow(p.System).first())
            assertEquals(MarkShow.DEFAULT, config().marks)
        }

    // the drawn card: the made-up day on the app panel with a pump state in the slots and parts in the badge stack

    private val boluses =
        listOf(8 * 60L to 6.0).map { (ago, u) ->
            Treatment(
                "b$ago",
                TreatmentKind.RapidInsulin,
                u,
                Instant.ofEpochSecond(now - ago),
                modifiedAt = Instant.ofEpochSecond(now - ago),
                origin = TreatmentOrigin.Phone,
            )
        }

    private fun pixels(
        c: GraphConfig,
        states: Set<String> = setOf("less", "temp"),
    ): IntArray {
        val card =
            PumpDayScene.card(states).copy(
                states = listOf(PumpCard.State(OverrideKind.Less, now - 1800, now + 3600)),
                parts = listOf(PumpCard.Part(app.mauri.sukrara.core.model.pump.PartKind.Insulin, units = 112.0, leftS = 180_000)),
            )
        val model =
            CardModel(
                readings = PumpDayScene.readings(),
                treatments = boluses,
                nowS = now,
                words = Scenes.words(),
                muteRule = MuteRule { t -> t.at.epochSecond + 3 * 3600 },
                pump = card,
            )
        val st = c.appPanelStyle().let { s -> s.copy(graph = s.graph?.copy(windowS = 4 * 3600L)) }
        val bmp: Bitmap = GlucoseCard.image(379f, 320f, 2f, model, st, GraphPalette.of(false), CardSurface.APP_PANEL)
        return IntArray(bmp.width * bmp.height).also { bmp.getPixels(it, 0, bmp.width, 0, 0, bmp.width, bmp.height) }
    }

    private suspend fun <T : Any> changesTheCard(
        s: Setting<T>,
        v: T,
        states: Set<String> = setOf("less", "temp"),
    ) {
        val before = pixels(config(), states)
        settings.set(s, v)
        assertFalse("${s.id} changes the card", before.contentEquals(pixels(config(), states)))
        settings.set(s, s.default)
    }

    @Test fun eachLookSettingChangesTheCard() =
        runTest {
            changesTheCard(p.Shape, "cookie")
            changesTheCard(p.ModeNames, """{"less":"Gym"}""")
            changesTheCard(p.Reservoir, "units")
            changesTheCard(p.Line, "paused")
            changesTheCard(p.Bands, "")
            for (k in listOf(GraphPart.IOB, GraphPart.LINE, GraphPart.RESERVOIR)) changesTheCard(GraphSettings.Parts.getValue(k), false)
            settings.set(p.ScaleAuto, false)
            changesTheCard(p.TipTimes, 4.0)
            changesTheCard(p.ColourExtra, 40.0)
            changesTheCard(GraphSettings.Marks, GraphSettings.pumpMarks(MarkShow.DEFAULT, pump = true).text)
        }

    // the rate: the made-up 780G-like day (dose-only, automatic boluses told apart)

    private val info =
        PumpSourceInfo(
            "test",
            "minimed_780g",
            PumpAlgorithm.Pump,
            PumpCaps(
                liveRate = false,
                separatesAutoBoluses = true,
                sendsIob = true,
                sendsMinus = false,
                sendsMax = false,
                liveBolus = false,
            ),
            PumpRank.Pump,
            300,
            60,
        )

    /**
     * Two days of 0.05u auto basal every 5 min (0.6 u/h) and an automatic 0.3u correction every 3 h, the last one 20 min
     * ago: in 30 min it counts, in 15 it doesn't; with corrections off nothing of it does.
     */
    private val state: PumpState =
        run {
            val doses = ArrayList<AutoDose>()
            var t = now - 2 * 86_400L
            while (t <= now) {
                doses += AutoDose(t, 0.05, bolus = false)
                if ((now - 20 * 60 - t) % (3 * 3600L) == 0L) doses += AutoDose(t, 0.3, bolus = true)
                t += 300
            }
            PumpDayScene.state().copy(
                source = info,
                doses = doses,
                slots = PumpRate.slots(doses),
                intervals = emptyList(),
                modes = emptyList(),
            )
        }

    private fun rate(c: GraphConfig) = state.now(now, c.pumpParams().copy(zone = ZoneOffset.UTC))!!

    @Test fun eachRateSettingChangesTheRate() =
        runTest {
            val base = rate(config())
            settings.set(p.Corrections, false)
            val basal = rate(config())
            assertNotEquals("corrections", base.usual, basal.usual)
            assertNotEquals("corrections", base.rate.uh, basal.rate.uh)
            settings.set(p.Corrections, true)
            settings.set(p.Window, 15.0)
            assertNotEquals("the time counted", base.rate.uh, rate(config()).rate.uh)
            settings.set(p.Window, 30.0)
            settings.set(p.ScaleAuto, false)
            settings.set(p.TipTimes, 0.0)
            settings.set(p.TipExtra, 3.0)
            assertEquals("the longest tip of her own", 3.0, rate(config()).full!!, 1e-9)
            assertEquals("twice her usual otherwise", 2 * base.usual!!, base.full!!, 1e-9)
            // the card the panel builds reads the same params
            val card = PumpCard.of(state, now, config().pumpParams().copy(zone = ZoneOffset.UTC))!!
            assertEquals(rate(config()).rate.uh, card.rate)
        }
}
