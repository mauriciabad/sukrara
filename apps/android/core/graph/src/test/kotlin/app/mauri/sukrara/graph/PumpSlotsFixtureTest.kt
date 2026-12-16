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
import app.mauri.sukrara.graph.stats.GlucoseMetrics
import app.mauri.sukrara.graph.stats.TimeInRange
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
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
 * What a card shows beside the glucose against contracts/graph/pump/slots.json (the Mac's PumpSlotsFixtureTests runs the
 * same file), through the renderer's own decision ([GlucoseCard.arranged]) and order on the card ([Slots.centers]): which
 * metrics and temporary ones, left to right, each status a ring or a square with its words, what is dimmed, and the
 * shape's outside ring only where no slot shows the bolus.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PumpSlotsFixtureTest {
    private val root = Fixtures.read("pump/slots.json")
    private val now = root["now"].long()!!
    private val cases = root["cases"]!!.jsonArray.map { it.jsonObject }
    private val grid = root["grid"]!!.jsonArray.map { it.jsonObject }

    private val named =
        mapOf(
            "iob" to RingSpec.INSULIN,
            "7d" to RingSpec(7 * DAY, faded = false),
            "30d" to RingSpec(30 * DAY),
            "1d" to RingSpec(DAY),
            "gmi" to RingSpec(14 * DAY, kind = SlotKind.GMI),
        )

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

    private fun metrics(covered: Boolean) =
        GlucoseMetrics(
            TimeInRange(0.0, 0.0, 0.5, 0.3, 0.2, 0.0, coverage = if (covered) 1.0 else 0.1),
            mean = 140.0,
            sd = 40.0,
            readings = 100,
        )

    /** The card's answer for [c] where [n] fit, left to right. */
    private fun got(
        c: JsonObject,
        pump: PumpCard?,
        last: LastTreatment.Info?,
        n: Int,
        words: CardWords,
    ): List<String> {
        val noData = c["noData"]?.jsonArray.orEmpty().map { named.getValue(it.str()!!).windowS }
        val chosen = c["metrics"]?.jsonArray?.map { named.getValue(it.str()!!) }
        val config =
            GraphConfig(
                slots = chosen,
                appMetrics = c["count"].long()?.toInt() ?: 3,
                mainLeft = c["side"].str() == GraphSettings.SIDE_LEFT,
                temporaryBefore = c["temporary"].str() == GraphSettings.TEMPORARY_BEFORE,
                unit = GlucoseUnit.of(c["unit"].str()),
                pump =
                    PumpLook(
                        scale =
                            app.mauri.sukrara.core.model.pump
                                .PumpScale(auto = false, tipTimes = 0.0, tipExtra = 1.2),
                        modeNames = PumpLook.modeNames(c["names"]?.toString().orEmpty()),
                        statuses =
                            c["status"]?.jsonArray?.let { s -> PumpLook.statuses(s.joinToString(",") { it.str()!! }) }
                                ?: PumpLook.STATUSES.toSet(),
                    ),
            )
        val st =
            config.appPanelStyle().let {
                if ((c["count"].long() ?: 0) >
                    Slots.MAX
                ) {
                    it.copy(maxSlots = c["count"].long()!!.toInt())
                } else {
                    it
                }
            }
        val model =
            CardModel(emptyList(), emptyList(), now, words, pump = pump, metricsOf = {
                spec,
                _,
                ->
                metrics(spec.windowS !in noData)
            })
        val pill = c["pill"].bool() ?: (StatusBadge.pump(pump, now, words) != null)
        val items = GlucoseCard.arranged(st, model, last, minOf(n, st.maxSlots), pill, GraphPalette.LIGHT).items
        val cx = Slots.centers(items, 1000f, 60f, 8f, st.mainLeft)
        return items.indices.sortedBy { cx[it] }.map { i ->
            when (val item = items[i]) {
                is SlotItem.Pump -> {
                    if (item.face.ring != null) "shape ring" else "shape"
                }

                is SlotItem.State -> {
                    item.slot.describe
                }

                is SlotItem.Last -> {
                    "treatment ${item.info.tr.k}"
                }

                is SlotItem.Metric -> {
                    named.entries.first { it.value.windowS == item.spec.windowS }.key +
                        if (item.emphasis < 1f) " dimmed" else ""
                }
            }
        }
    }

    @Test
    fun slots() {
        assertTrue(cases.isNotEmpty())
        val failures = mutableListOf<String>()
        for (c in cases) {
            val w = Scenes.words(if (c["lang"].str() == "es") Locale.forLanguageTag("es-ES") else Locale.ENGLISH)
            val pump = (c["pump"] as? JsonObject)?.let { PumpFixture.card(it, now) }
            for ((n, want) in c["expect"]!!.jsonObject) {
                val expected = want.jsonArray.map { it.str()!! }
                val got = got(c, pump, last(c["last"] as? JsonObject), n.toInt(), w)
                if (got != expected) failures += "${c["name"].str()} [$n]: expected $expected, got $got"
            }
        }
        assertEquals("", failures.joinToString("\n"))
    }

    /** Every mix of where active insulin is, the statuses, a treatment, the sides and the places. */
    @Test
    fun everyMix() {
        assertEquals(96, grid.size)
        val states = root["gridStates"]!!.jsonArray.map { it.jsonObject }
        val carbs =
            last(
                JsonObject(
                    mapOf(
                        "k" to JsonPrimitive("carbs"),
                        "a" to JsonPrimitive(20),
                        "age" to JsonPrimitive(900),
                        "until" to JsonPrimitive(1800),
                    ),
                ),
            )
        val failures = mutableListOf<String>()
        for (c in grid) {
            val k = c["states"].long()!!.toInt()
            // the second state alone is the limited one: one status = paused
            val pump = PumpFixture.card(JsonObject(mapOf("states" to JsonArray(states.take(k)))), now)
            for ((n, want) in c["expect"]!!.jsonObject) {
                val expected = want.jsonArray.map { it.str()!! }
                val got =
                    got(
                        JsonObject(c + ("pill" to JsonPrimitive(false))),
                        pump,
                        carbs.takeIf { c["carbs"].bool() == true },
                        n.toInt(),
                        Scenes.words(),
                    ).map { if (" square " in it) it.substringBefore(' ') else it }
                if (got != expected) failures += "$c [$n]: got $got"
            }
        }
        assertEquals("", failures.joinToString("\n"))
    }

    private companion object {
        const val DAY = 86_400L
    }
}
