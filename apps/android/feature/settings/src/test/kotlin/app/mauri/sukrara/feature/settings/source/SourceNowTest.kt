// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.source

import app.mauri.sukrara.core.model.OnlineHealth
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceProblem
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.UndatedNumber
import app.mauri.sukrara.core.model.WearerSource
import app.mauri.sukrara.core.model.flow.FlowMap
import app.mauri.sukrara.core.model.flow.FlowNow
import app.mauri.sukrara.core.model.flow.FlowPlace
import app.mauri.sukrara.core.model.flow.FlowVia
import app.mauri.sukrara.core.model.pump.PumpSystem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** The map and the rows of Settings › Source say what the hubs say: a pump that isn't on the card never looks in use. */
class SourceNowTest {
    private val s = SourceScenes
    private val now = s.NOW.epochSecond

    private fun SourceNow.ways() = FlowMap.of(flow(now)).ways

    /** The ways that reach Sukrara whole, from these places. */
    private fun SourceNow.arrive() = ways().filter { it.to == FlowPlace.Sukrara && it.now == FlowNow.Works }.map { it.from }.toSet()

    @Test
    fun `what arrives is drawn whole`() {
        assertEquals(setOf(FlowPlace.MiniMed, FlowPlace.CareLink), s.M780G.arrive())
        assertEquals(setOf(FlowPlace.Sensor, FlowPlace.Omnipod5), s.OMNIPOD.arrive())
        assertEquals(setOf(FlowPlace.LibreLinkUp, FlowPlace.Omnipod5), s.OMNIPOD_LIBRE.arrive())
        assertEquals(setOf(FlowPlace.Juggluco, FlowPlace.Aaps), s.AAPS.arrive())
        assertEquals(setOf(FlowPlace.Nightscout), s.LOOP.arrive())
        assertEquals(setOf(FlowPlace.Other), s.ANA.arrive())
        assertEquals(setOf(FlowPlace.Sensor, FlowPlace.EasyView), s.MEDTRUM_YOURS.arrive())
        assertEquals(setOf(FlowPlace.LibreLinkUp, FlowPlace.Omnipod5), s.ANA_HER_OMNIPOD.arrive())
    }

    @Test
    fun `a pump that isn't on the card never reaches Sukrara, and says why`() {
        val held =
            mapOf(
                s.MEDTRUM_ASKS to PumpHeld.NotSaid,
                s.ANA_MEDTRUM_ASKS to PumpHeld.NotSaid,
                s.MEDTRUM_ELSE to PumpHeld.SomeoneElses,
                s.ANA_YOUR_OMNIPOD to PumpHeld.GlucoseElse,
                s.M780G_LIBRE3 to PumpHeld.OwnGlucose,
            )
        for ((n, why) in held) {
            assertEquals("$n", why, n.held)
            val from = setOf(FlowPlace.EasyView, FlowPlace.Omnipod5, FlowPlace.MiniMed, FlowPlace.CareLink, FlowPlace.Pump)
            assertTrue("$n", n.arrive().none { it in from })
        }
        // said to be theirs, and the hub hasn't let it through yet: not whole either
        val late = s.MEDTRUM_YOURS.copy(pumpState = s.MEDTRUM_ASKS.pumpState)
        assertFalse(FlowPlace.EasyView in late.arrive())
        for (n in listOf(s.OMNIPOD, s.AAPS, s.MEDTRUM_YOURS, s.ANA_HER_OMNIPOD, s.TANDEM, s.NOT_LISTED)) assertNull("$n", n.held)
    }

    @Test
    fun `what stopped breaks where it broke, and the rest still arrives`() {
        assertEquals(setOf(FlowPlace.Sensor), s.OMNIPOD_BLOCKED.arrive())
        assertEquals(
            FlowNow.Broken,
            s.OMNIPOD_BLOCKED
                .ways()
                .first { it.from == FlowPlace.Omnipod5 }
                .now,
        )
        assertEquals(
            FlowNow.Broken,
            s.M780G_LOST
                .ways()
                .first { it.from == FlowPlace.Pump }
                .now,
        )
        // old pump data never looks as if it came
        val old =
            s.OMNIPOD.copy(
                pumpState =
                    s.OMNIPOD.pumpState.copy(
                        status =
                            s.OMNIPOD.pumpState.status!!
                                .copy(t = now - 7200),
                    ),
            )
        assertEquals(setOf(FlowPlace.Sensor), old.arrive())
        // another source's data in the hub isn't this pump's
        val another = s.OMNIPOD.copy(pumpState = s.AAPS.pumpState)
        assertNull(another.pumpAt)
        assertEquals(setOf(FlowPlace.Sensor), another.arrive())
    }

    /** A first number nobody can date came all the same; on a follower's phone their app's repeated number is no fault either. */
    @Test
    fun `a number nobody can date draws nothing broken, here and on a follower's phone`() {
        val first = s.DEXCOM_APP_SAME.copy(latest = null, shows = UndatedNumber(s.NOW, 39))
        assertEquals(setOf(FlowPlace.DexcomApp), first.arrive())
        val dead = first.copy(status = SourceStatus.Interrupted(s.NOW, SourceProblem.DexcomQuiet))
        assertEquals("its app is gone", emptySet<FlowPlace>(), dead.arrive())
        for (st in WearerSource.STILL_SHOWN) {
            val ana = s.ANA.copy(other = s.ANA.other!!.copy(src = "dexcomApp", st = st))
            assertTrue(st, ana.ways().none { it.now == FlowNow.Broken })
        }
    }

    /** The Dexcom app's number can repeat for a steady glucose: nothing is known to be broken, unlike its access taken away. */
    @Test
    fun `a number that repeats in the Dexcom app isn't a broken way`() {
        assertEquals(FlowNow.Works, s.DEXCOM_APP.glucoseNow)
        assertEquals(FlowNow.Works, s.DEXCOM_APP_SAME.glucoseNow)
        assertEquals(setOf(FlowPlace.DexcomApp), s.DEXCOM_APP_SAME.arrive())
        assertEquals(FlowNow.Broken, s.DEXCOM_APP_BLOCKED.glucoseNow)
        assertTrue(s.DEXCOM_APP_BLOCKED.arrive().isEmpty())
        // any other source that stopped is broken
        assertEquals(FlowNow.Broken, s.LIBRE3.copy(status = s.DEXCOM_APP_SAME.status).glucoseNow)
    }

    /** What the followed phone says of its own source: how its sensor reaches it, and whether it does. */
    @Test
    fun `the followed phone's own source is on the map`() {
        fun SourceNow.toOther() = ways().first { it.from == FlowPlace.Sensor && it.to == FlowPlace.Other }
        assertEquals(FlowVia.Bluetooth, s.ANA.toOther().via)
        assertEquals(
            FlowVia.Either,
            s.ANA
                .copy(other = null)
                .toOther()
                .via,
        )
        assertEquals(
            FlowVia.Either,
            s.ANA
                .copy(other = s.ANA.other!!.copy(src = "nightscout"))
                .toOther()
                .via,
        )
        assertEquals(
            FlowNow.Broken,
            s.ANA
                .copy(other = s.ANA.other!!.copy(st = "noReadings"))
                .toOther()
                .now,
        )
    }

    /** The owner, 2026-12-16: a 780G's sensor is on the pump by Bluetooth, whatever is ticked on its page. */
    @Test
    fun `a 780G's page always draws its sensor on the pump, and ticks it only when there is no glucose to swap`() {
        for (n in listOf(s.NONE, s.LIBRE3, s.DEXCOM, s.AAPS)) {
            val page = ConnectPumpState(PumpSystem.MiniMed, n)
            for (from in listOf(null, GlucoseWith.PumpSensor)) {
                val way = FlowMap.of(page.flow(from)).ways.first { it.from == FlowPlace.Sensor }
                assertEquals(FlowPlace.Pump, way.to)
                assertEquals(FlowVia.Bluetooth, way.via)
                assertEquals(FlowNow.Works, way.now)
            }
            assertEquals(GlucoseWith.PumpSensor.takeIf { n == s.NONE }, page.start)
        }
        assertNull(ConnectPumpState(PumpSystem.Omnipod5, s.M780G).start)
        assertEquals(GlucoseWith.Now, ConnectPumpState(PumpSystem.Omnipod5, s.LIBRE3).start)
    }

    @Test
    fun `a pump's page offers only a glucose that can go with it`() {
        fun choices(
            system: app.mauri.sukrara.core.model.pump.PumpSystem,
            n: SourceNow,
        ) = ConnectPumpState(system, n).choices
        val p =
            app.mauri.sukrara.core.model.pump.PumpSystem.entries
                .associateBy { it.id }
        val omnipod = p.getValue("omnipod5")
        assertEquals(
            listOf(GlucoseWith.Now, GlucoseWith.Dexcom, GlucoseWith.DexcomApp, GlucoseWith.DexcomShare, GlucoseWith.LibrePlus),
            choices(omnipod, s.LIBRE3),
        )
        val beside = listOf(GlucoseWith.DexcomApp, GlucoseWith.DexcomShare)
        assertEquals(listOf(GlucoseWith.Now) + beside + GlucoseWith.LibrePlus, choices(omnipod, s.DEXCOM))
        // from a 780G, whose glucose goes with it: nothing to keep
        assertEquals(listOf(GlucoseWith.Dexcom) + beside + GlucoseWith.LibrePlus, choices(omnipod, s.M780G))
        assertTrue(ConnectPumpState(omnipod, s.M780G).leaves)
        assertFalse(ConnectPumpState(omnipod, s.LIBRE3).leaves)
        assertEquals(listOf(GlucoseWith.PumpSensor), choices(p.getValue("miniMed"), s.LIBRE3))
        assertEquals(listOf(GlucoseWith.Now, GlucoseWith.Dexcom) + beside, choices(p.getValue("tandem"), s.LIBRE3))
    }

    /** The third walk: Dexcom Share had stopped answering, and its row said only that the last glucose was a minute old. */
    @Test
    fun `an online source that stopped says why, also with a new reading or none`() {
        val now = Instant.parse("2026-12-23T18:00:00Z")

        fun source(
            kind: SourceKind,
            problem: SourceProblem?,
            latest: Instant? = now.minusSeconds(60),
        ) = SourceNow(SourceSpec(Person.Yours, kind), latest = latest, status = SourceStatus.Interrupted(now, problem))
        for (kind in listOf(SourceKind.DexcomShare, SourceKind.LibreLinkUp, SourceKind.Nightscout)) {
            assertEquals(OnlineHealth.Stopped, source(kind, SourceProblem.Stopped).trouble)
            assertEquals(OnlineHealth.Offline, source(kind, SourceProblem.Offline, latest = null).trouble)
            // its age says it, and signed out has its own words
            assertNull(source(kind, SourceProblem.NoNewReadings).trouble)
            assertNull(source(kind, SourceProblem.SignedOut).copy(signedOut = true).trouble)
            assertNull(SourceNow(SourceSpec(Person.Yours, kind), latest = now, status = SourceStatus.Live(now)).trouble)
        }
        assertNull(source(SourceKind.MiniMed, SourceProblem.Offline).trouble)
        assertNull(source(SourceKind.Sensor, null).trouble)
    }
}
