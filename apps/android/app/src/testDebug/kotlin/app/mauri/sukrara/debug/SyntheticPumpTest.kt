// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.debug

import app.mauri.sukrara.core.model.pump.ModeKind
import app.mauri.sukrara.core.model.pump.PartKind
import app.mauri.sukrara.core.model.pump.PumpDays
import app.mauri.sukrara.core.model.pump.PumpFeed
import app.mauri.sukrara.core.model.pump.PumpFlow
import app.mauri.sukrara.core.model.pump.PumpParams
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.testing.Contracts
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

/** Every state of contracts/pump/synthetic.json through the hub's rules (the Mac runs the same: SyntheticPumpTests). */
class SyntheticPumpTest {
    private val doc = Json.parseToJsonElement(Contracts.file("pump/synthetic.json").readText()).jsonObject
    private val now = doc.getValue("now").jsonPrimitive.long
    private val params =
        PumpParams(
            dayStartMin = doc.getValue("dayStartMin").jsonPrimitive.int,
            zone = ZoneId.of(doc.getValue("zone").jsonPrimitive.content),
        )

    private fun check(
        name: String,
        kind: SyntheticPump.Kind,
        states: Set<String>,
        e: JsonObject,
    ) {
        val feed = PumpFeed(SyntheticPump.info(kind)).apply(SyntheticPump.day(now, kind, states), now)
        val state = PumpState.of(now, listOf(feed))
        val n = state.now(now, params)!!
        val why = "$name: " + SyntheticPump.describe(state, now, params)
        assertEquals(why, e.getValue("flow").jsonPrimitive.content, n.rate.flow.id)
        assertEquals(
            why,
            (e["override"] as? JsonPrimitive)?.takeIf { it != JsonNull }?.content,
            n.overrides
                .firstOrNull()
                ?.kind
                ?.id,
        )
        assertEquals(why, e.getValue("link").jsonPrimitive.content, n.link.id)
        val rate = e.getValue("rate")
        when {
            rate == JsonNull -> assertNull(why, n.rate.uh)
            rate.jsonPrimitive.isString -> assertTrue(why, (n.rate.uh ?: 0.0) > 0)
            else -> assertEquals(why, rate.jsonPrimitive.double, n.rate.uh!!, 1e-9)
        }
        e["siteLeft"]?.let {
            val site = state.parts.filter { p -> p.kind == PartKind.Site }.maxBy { p -> p.start }
            assertEquals(why, it.jsonPrimitive.int, PumpDays.left(site.start, site.lifeDays!!, now, params.dayStartMin, params.zone))
        }
        e["alarm"]?.let { assertEquals(why, it.jsonPrimitive.content, n.alarm?.kind?.id) }
        e["uncertain"]?.let { assertEquals(why, it.jsonPrimitive.boolean, state.status!!.uncertain) }
    }

    @Test
    fun everyStateOfTheContractIsDrivenAndReadByTheHub() {
        val states = doc.getValue("states").jsonArray.map { it.jsonObject }
        assertEquals(SyntheticPump.STATES, states.map { it.getValue("id").jsonPrimitive.content })
        for (s in states) {
            val id = s.getValue("id").jsonPrimitive.content
            check(id, SyntheticPump.Kind.Pump, setOf(id), s.getValue("expect").jsonObject)
        }
        for (c in doc.getValue("loop").jsonArray.map { it.jsonObject }) {
            val ids =
                c
                    .getValue("states")
                    .jsonArray
                    .map { it.jsonPrimitive.content }
                    .toSet()
            check("loop $ids", SyntheticPump.Kind.Loop, ids, c.getValue("expect").jsonObject)
        }
    }

    @Test
    fun theMadeUpDayIsAHistoryForTheCharts() {
        val day = SyntheticPump.day(now, SyntheticPump.Kind.Pump, emptySet())
        val feed = PumpFeed(SyntheticPump.info(SyntheticPump.Kind.Pump)).apply(day, now)
        val n = PumpState.of(now, listOf(feed)).now(now, params)!!
        // nine days of 5-min slots: her usual, Full at and her typical peak exist
        assertTrue(feed.iob.size >= SyntheticPump.DAYS * 288)
        assertTrue(n.usual!! in 0.3..1.0)
        assertEquals(n.usual!! * 2, n.full!!, 1e-9)
        assertTrue(n.peak >= 2.0)
        // the day's sport: a temp target and a pause, ended; holds before the low: no auto basal for 15 min and more
        assertTrue(feed.modes.any { it.kind == ModeKind.Less && it.end != null })
        assertTrue(feed.modes.any { it.kind == ModeKind.Pause && it.end != null })
        val starts =
            feed.doses
                .filter { !it.bolus }
                .map { it.t }
                .toSet()
        val gaps = starts.sorted().zipWithNext { a, b -> b - a }
        assertTrue(gaps.any { it >= 20 * 60 })
        assertTrue(feed.doses.any { it.bolus })
        // a phone-run loop's active insulin goes below 0 somewhere, and its rates are kept
        val loop =
            PumpFeed(
                SyntheticPump.info(SyntheticPump.Kind.Loop),
            ).apply(SyntheticPump.day(now, SyntheticPump.Kind.Loop, emptySet()), now)
        assertTrue(loop.iob.any { it.units < 0 })
        assertTrue(loop.intervals.any { (it.rate ?: 0.0) > 0 })
        assertEquals(3.0, loop.maxBasal!!, 1e-9)
        assertEquals(
            PumpFlow.Flowing,
            PumpState
                .of(now, listOf(loop))
                .now(now, params)!!
                .rate.flow,
        )
    }
}
