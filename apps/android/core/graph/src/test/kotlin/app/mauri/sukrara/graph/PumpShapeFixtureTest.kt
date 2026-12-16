// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import app.mauri.sukrara.core.model.pump.OverrideKind
import app.mauri.sukrara.core.model.pump.PumpFlow
import app.mauri.sukrara.core.model.pump.PumpUsual
import app.mauri.sukrara.graph.Fixtures.bool
import app.mauri.sukrara.graph.Fixtures.double
import app.mauri.sukrara.graph.Fixtures.long
import app.mauri.sukrara.graph.Fixtures.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale
import kotlin.math.abs

/**
 * The active-insulin shape against contracts/graph/pump/shape.json (the Mac's PumpShapeFixtureTests runs the same file):
 * the log fill, its L*, the text picked by APCA and its contrast, the border fade, the number's size by its length, and
 * what the shape shows in every state of docs/50.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PumpShapeFixtureTest {
    private val root = Fixtures.read("pump/shape.json")

    private fun list(key: String) = root[key]!!.jsonArray.map { it.jsonObject }

    private fun ground(theme: String) =
        PumpRgb.of(
            root["grounds"]!!
                .jsonObject[theme]
                .str()!!
                .drop(1)
                .toLong(16)
                .toInt(),
        )

    @Test
    fun tone() {
        val cases = list("tone")
        assertTrue(cases.size >= 16)
        for (c in cases) {
            val theme = c["theme"].str()!!
            val v = c["v"].double()!!
            val peak = c["peak"].double()!!
            val name = "$theme ${v}u peak $peak"
            val t = PumpTone.tone(v, peak, ground(theme))
            assertEquals("$name strength", c["strength"].double()!!, t.strength, 0.0001)
            assertEquals("$name L*", c["lstar"].double()!!, PumpTone.lightness(t.fill), 0.06)
            assertEquals("$name fill", c["fill"].str(), t.fill.hex)
            assertEquals("$name ink", c["ink"].str(), if (t.white) "white" else "navy")
            assertEquals("$name ink colour", c["inkHex"].str(), t.ink.hex)
            assertEquals("$name rate", c["rate"].str(), t.rate.hex)
            assertEquals("$name unit", c["unit"].str(), t.unit.hex)
            val ratio = c["ratio"]!!.jsonObject
            assertEquals("$name number ratio", ratio["number"].double()!!, PumpTone.contrast(t.ink, t.fill), 0.006)
            assertEquals("$name rate ratio", ratio["rate"].double()!!, PumpTone.contrast(t.rate, t.fill), 0.006)
            assertEquals("$name unit ratio", ratio["unit"].double()!!, PumpTone.contrast(t.unit, t.fill), 0.006)
        }
    }

    /** The floors hold at every active insulin, both themes: number ≥ 3:1, digits ≥ 4.5:1 (or Lc 60), units ≥ 2.5:1 (or Lc 45). */
    @Test
    fun contrastFloors() {
        for (theme in listOf("light", "dark")) {
            for (peak in listOf(2.0, 5.0, 12.0)) {
                for (i in 0..300) {
                    val v = i * 0.05
                    val t = PumpTone.tone(v, peak, ground(theme))
                    assertTrue("$theme $v number", PumpTone.contrast(t.ink, t.fill) >= 3 - 1e-9)
                    assertTrue("$theme $v rate", PumpTone.contrast(t.rate, t.fill) >= 4.5 || abs(PumpTone.apca(t.rate, t.fill)) >= 60)
                    assertTrue("$theme $v unit", PumpTone.contrast(t.unit, t.fill) >= 2.5 || abs(PumpTone.apca(t.unit, t.fill)) >= 45)
                }
            }
        }
    }

    @Test
    fun border() {
        for (c in list("border")) assertEquals("${c["v"]}", c["weight"].double()!!, PumpTone.borderWeight(c["v"].double()!!), 0.0001)
    }

    @Test
    fun size() {
        for (c in list("size")) assertEquals(c["text"].str(), c["size"].double()!!, PumpTone.size(c["text"].str()!!), 0.0)
    }

    private fun card(j: JsonObject): PumpCard {
        val c = j["card"]!!.jsonObject
        val bolus = (
            (c["bolus"] as? JsonArray)?.let { PumpCard.Bolus(it[0].double()!!, it[1].double()!!) }
                ?: c["bolusPercent"]?.double()?.let { PumpCard.Bolus(0.0, 0.0, it) }
        )
        val ext = (c["extended"] as? JsonArray)?.let { PumpCard.Extended(NOW + it[0].long()!!, it[1].long()!!) }
        return PumpCard(
            t = NOW - (c["age"].long() ?: 0L),
            iob = c["iob"].double(),
            sendsIob = c["sendsIob"].bool() ?: true,
            rate = c["rate"].double(),
            flow = PumpFlow.of(c["flow"].str() ?: "flowing")!!,
            usual = c["usual"].double(),
            bolus = bolus,
            extended = ext,
            iobT = c["iobAge"].long()?.let { NOW - it },
            states = (c["overrides"] as? JsonArray)?.map { PumpCard.State(OverrideKind.of(it.str())!!) } ?: emptyList(),
        )
    }

    @Test
    fun faces() {
        val cases = list("faces")
        assertTrue(cases.size >= 25)
        val words = mapOf("en" to Scenes.words(Locale.ENGLISH), "es" to Scenes.words(Locale.forLanguageTag("es-ES")))
        for (j in cases) {
            val name = j["name"].str()!!
            val p = card(j)
            val full = PumpUsual.full(p.usual, j["fixed"].double())
            val shown = (j["shown"] as? JsonArray)?.map { OverrideKind.of(it.str())!! }?.toSet() ?: emptySet()
            val f = PumpFace.of(p, PumpShapeKind.of(j["kind"].str()), NOW, full, shown, words.getValue(j["locale"].str()!!))
            val e = j["expect"]
            if (e == null || e is JsonNull) {
                assertNull(name, f)
                continue
            }
            val x = e.jsonObject
            checkNotNull(f) { "$name: no shape" }
            assertEquals("$name outline", x["outline"].str(), f.outline.id)
            assertEquals("$name level", x["level"].double()!!, f.level, 0.005)
            assertEquals("$name body", x["body"].str(), f.body.id)
            assertEquals("$name border", x["border"].str(), f.border.id)
            assertEquals("$name main", x["main"].str(), f.main)
            assertEquals("$name under", x["under"].str(), f.under)
            assertEquals("$name underKind", x["underKind"].str(), f.underKind.id)
            assertEquals("$name icon", x["icon"].str(), f.icon?.id)
            assertEquals("$name strike", x["strike"].bool(), f.strike)
            val ring = x["ring"].double()
            if (ring == null) assertNull("$name ring", f.ring) else assertEquals("$name ring", ring, f.ring ?: -1.0, 0.0001)
        }
    }

    private companion object {
        const val NOW = 1_800_000_000L
    }
}
