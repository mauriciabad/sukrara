// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.minimed

import app.mauri.sukrara.core.testing.Contracts
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Test

/** MiniMed's posts → readings over contracts/sources/minimed/slots.json (docs/51 D2, D3). */
class MiniMedSlotsTest {
    private val doc = Json.parseToJsonElement(Contracts.file("sources/minimed/slots.json").readText()).jsonObject

    private val states = MiniMedState.entries.associateBy { it.name.replace(Regex("([a-z])([A-Z])"), "$1_$2").uppercase() }

    @Test
    fun `the constants are the contract's`() {
        assertEquals(doc.getValue("delay_s").jsonPrimitive.long, MiniMedSlots.DELAY_S)
        assertEquals(doc.getValue("settle_s").jsonPrimitive.long, MiniMedSlots.SETTLE_S)
        assertEquals(doc.getValue("slot_s").jsonPrimitive.int, MiniMedSlots.SLOT_S)
        val window = doc.getValue("window_s").jsonArray.map { it.jsonPrimitive.long }
        assertEquals(listOf(MiniMedSlots.WINDOW_LO, MiniMedSlots.WINDOW_HI), window)
        assertEquals(doc.getValue("learn").jsonPrimitive.int, MiniMedSlots.LEARN)
        assertEquals(doc.getValue("learnMin").jsonPrimitive.int, MiniMedSlots.LEARN_MIN)
        assertEquals(doc.getValue("resetOff_s").jsonPrimitive.int, MiniMedSlots.RESET_OFF_S)
        assertEquals(
            doc
                .getValue("rates")
                .jsonObject
                .map { (k, v) -> k.toInt() to (v as JsonPrimitive).doubleOrNull }
                .toMap(),
            MiniMedSlots.RATES,
        )
    }

    @Test
    fun `every sequence gives the contract's readings and phase`() {
        for (c in doc.getValue("cases").jsonArray.map { it.jsonObject }) {
            val name = c.getValue("name").jsonPrimitive.content
            val slots = MiniMedSlots()
            slots.careLinkPhase((c["careLinkPhase"] as? JsonPrimitive)?.intOrNull)
            val out = mutableListOf<MiniMedSlots.Slot>()
            for (p in c.getValue("posts").jsonArray.map { it.jsonArray }) {
                val post =
                    MiniMedSlots.Post(
                        t = p[0].jsonPrimitive.long,
                        state = states.getValue(p[1].jsonPrimitive.content),
                        mgdl = (p[2] as? JsonPrimitive)?.intOrNull,
                        arrows = (p[3] as? JsonPrimitive)?.intOrNull,
                    )
                out += slots.offer(post)
            }
            out += slots.flush()
            // one reading per time: a re-send replaces it (the store's upsert)
            val got =
                out
                    .associateBy { it.t }
                    .toSortedMap()
                    .values
                    .map { listOf(it.t, it.mgdl, it.rate) }
            val want =
                c.getValue("readings").jsonArray.map { r ->
                    val a = r.jsonArray
                    listOf(
                        a[0].jsonPrimitive.long,
                        a[1].jsonPrimitive.int,
                        (a[2] as? JsonPrimitive)?.takeIf { it != JsonNull }?.doubleOrNull,
                    )
                }
            assertEquals(name, want, got)
            assertEquals(name, (c["phase"] as? JsonPrimitive)?.takeIf { it != JsonNull }?.contentOrNull?.toInt(), slots.phase)
        }
    }

    @Test
    fun `a post is held until the next comes later than the settle time, or the settle time passes`() {
        val slots = MiniMedSlots()
        assertEquals(emptyList<MiniMedSlots.Slot>(), slots.offer(MiniMedSlots.Post(100, MiniMedState.Value, 120, 0)))
        assertEquals(emptyList<MiniMedSlots.Slot>(), slots.flush(now = 105))
        assertEquals(listOf(MiniMedSlots.Slot(35, 120, 0.0)), slots.flush(now = 106))
        // a restart carries the state over: the same value in the next slot's window is its reading, a re-post after it isn't
        val again = MiniMedSlots(slots.state)
        assertEquals(emptyList<MiniMedSlots.Slot>(), again.offer(MiniMedSlots.Post(400, MiniMedState.Value, 120, 0)))
        assertEquals(listOf(MiniMedSlots.Slot(335, 120, 0.0)), again.offer(MiniMedSlots.Post(468, MiniMedState.Value, 120, 0)))
        assertEquals(emptyList<MiniMedSlots.Slot>(), again.flush())
    }
}
