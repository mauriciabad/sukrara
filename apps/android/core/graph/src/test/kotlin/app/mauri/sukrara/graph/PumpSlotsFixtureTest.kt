// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.pump.AlarmKind
import app.mauri.sukrara.core.model.pump.OverrideKind
import app.mauri.sukrara.core.model.pump.PumpFlow
import app.mauri.sukrara.graph.Fixtures.bool
import app.mauri.sukrara.graph.Fixtures.double
import app.mauri.sukrara.graph.Fixtures.long
import app.mauri.sukrara.graph.Fixtures.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.util.Locale

/**
 * A pump card's header slots against contracts/graph/pump/slots.json (the Mac's PumpSlotsFixtureTests runs the same
 * file): which state each slot takes, ring or square, its words, the rings and the treatment after them, a pill taking
 * slot 3's room, and the shape's outside ring only where no slot shows the bolus.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PumpSlotsFixtureTest {
    private val root = Fixtures.read("pump/slots.json")
    private val now = root["now"].long()!!

    private fun card(c: JsonObject) = PumpFixture.card(c, now)

    private fun treatment(o: JsonObject): Treatment {
        val at = Instant.ofEpochSecond(now - o["age"].long()!!)
        return Treatment(
            "t",
            TreatmentKind.entries.first { it.id == o["k"].str() },
            o["a"].double()!!,
            at,
            modifiedAt = at,
            origin = TreatmentOrigin.Phone,
        )
    }

    private fun last(o: JsonObject?): LastTreatment.Info? =
        o?.let {
            LastTreatment.Info(
                treatment(it),
                it["until"].long()?.let { u -> now + u },
                (it["carbs"] as? JsonObject)?.let { c -> LastTreatment.Info(treatment(c), c["until"].long()?.let { u -> now + u }) },
            )
        }

    @Test
    fun slots() {
        val cases = root["cases"]!!.jsonArray.map { it.jsonObject }
        assertTrue(cases.isNotEmpty())
        val failures = mutableListOf<String>()
        for (c in cases) {
            val name = c["name"].str()!!
            val w = Scenes.words(if (c["lang"].str() == "es") Locale.forLanguageTag("es-ES") else Locale.ENGLISH)
            val unit = GlucoseUnit.of(c["unit"].str())
            val p = card(c["pump"]!!.jsonObject)
            val logged = GlucoseCard.pumpLast(last(c["last"] as? JsonObject))
            val pill = c["pill"].bool() ?: (StatusBadge.pump(p, now, w) != null)
            val rings = c["rings"].long()?.toInt() ?: 2
            for ((n, want) in c["expect"]!!.jsonObject) {
                val total = if (pill) minOf(n.toInt(), 2) else n.toInt()
                val states = PumpSlots.of(p, now, unit, w)
                val picks = PumpSlots.order(states, logged != null, rings, total - if (p.sendsIob) 1 else 0)
                val shown = picks.filterIsInstance<PumpSlots.Pick.State>().map { it.slot.kind }.toSet()
                val face = PumpFace.of(p, PumpShapeKind.DROP, now, 1.2, shown, w)
                val got =
                    listOfNotNull(face?.let { if (it.ring != null) "shape ring" else "shape" }) +
                        picks.map {
                            when (it) {
                                is PumpSlots.Pick.State -> it.slot.describe
                                PumpSlots.Pick.Treatment -> "treatment ${checkNotNull(logged).tr.k}"
                                is PumpSlots.Pick.Ring -> "ring ${it.i}"
                            }
                        }
                val expected = want.jsonArray.map { it.str()!! }
                if (got != expected) failures += "$name [$n]: expected $expected, got $got"
            }
        }
        assertEquals("", failures.joinToString("\n"))
    }
}
