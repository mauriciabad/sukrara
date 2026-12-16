// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import app.mauri.sukrara.core.model.pump.AutoSlot
import app.mauri.sukrara.core.model.pump.Automation
import app.mauri.sukrara.core.model.pump.BolusEnd
import app.mauri.sukrara.core.model.pump.BolusPhase
import app.mauri.sukrara.core.model.pump.DeliveryInterval
import app.mauri.sukrara.core.model.pump.DeliveryKind
import app.mauri.sukrara.core.model.pump.IobPoint
import app.mauri.sukrara.core.model.pump.ModeKind
import app.mauri.sukrara.core.model.pump.PumpAutomation
import app.mauri.sukrara.core.model.pump.PumpBolus
import app.mauri.sukrara.core.model.pump.PumpMode
import app.mauri.sukrara.core.model.pump.PumpStatus
import app.mauri.sukrara.core.model.pump.SuspendWhy
import app.mauri.sukrara.graph.Fixtures.bool
import app.mauri.sukrara.graph.Fixtures.double
import app.mauri.sukrara.graph.Fixtures.long
import app.mauri.sukrara.graph.Fixtures.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale
import kotlin.math.abs

/**
 * The floor line and the pump's band against contracts/graph/pump/floor.json (the Mac's PumpFloorFixtureTests runs the
 * same file): the hub's data → segments, their layout on a plot, the band's room rule, what TalkBack says.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PumpFloorFixtureTest {
    private val root = Fixtures.read("pump/floor.json")
    private val now = root["now"].long()!!

    private fun list(key: String) = root[key]!!.jsonArray.map { it.jsonObject }

    private fun t(e: JsonElement?) = now + e.long()!!

    private fun tn(e: JsonElement?) = e.long()?.let { now + it }

    private fun segs(a: JsonArray?) =
        a.orEmpty().map { s ->
            val x = s.jsonArray
            FloorSegment(FloorKind.entries.first { it.id == x[0].str() }, t(x[1]), t(x[2]), x[3].bool()!!, x.getOrNull(4)?.long()?.toInt())
        }

    private fun spans(a: JsonArray?) = a.orEmpty().map { s -> s.jsonArray.let { ExtendedSpan(t(it[0]), t(it[1]), it[2].bool()!!) } }

    @Test
    fun segments() {
        val cases = list("segments")
        assertTrue(cases.size >= 20)
        for (c in cases) {
            val name = c["name"].str()!!
            val (status, slots, intervals, modes, iob) = PumpHubCase.of(c, now)
            val ex = c["expect"]!!.jsonObject
            assertEquals(name, segs(ex["segments"]?.jsonArray), PumpFloor.segments(status, slots, intervals, modes, iob, now))
            assertEquals("$name extended", spans(ex["extended"]?.jsonArray), PumpFloor.extended(status.bolus, now))
        }
    }

    @Test
    fun layout() {
        for (c in list("layout")) {
            val name = c["name"].str()!!
            val w = c["window"]!!.jsonArray
            val p = c["plot"]!!.jsonArray
            val from = t(w[0])
            val end = t(w[1])
            val left = p[0].double()!!.toFloat()
            val right = p[1].double()!!.toFloat()
            val drawn = PumpFloor.layout(segs(c["segments"]?.jsonArray), from, end, left, right, 1f)
            val ex = c["expect"]!!.jsonObject
            val want = ex["drawn"]!!.jsonArray.map { it.jsonArray }
            assertEquals("$name count: $drawn", want.size, drawn.size)
            for ((d, e) in drawn.zip(want)) {
                assertEquals(name, e[0].str(), d.kind.id)
                assertEquals("$name a", e[1].double()!!, d.a.toDouble(), 0.01)
                assertEquals("$name b", e[2].double()!!, d.b.toDouble(), 0.01)
                val ix = e[3].takeIf { it !is JsonNull }?.double()
                if (ix == null) {
                    assertEquals("$name icon", null, d.iconX)
                } else {
                    assertEquals("$name icon", ix, d.iconX!!.toDouble(), 0.01)
                }
            }
            val stretches = PumpFloor.stretches(spans(c["extended"]?.jsonArray), from, end, left, right, 1f)
            val ws = ex["stretches"]?.jsonArray?.map { it.jsonArray }.orEmpty()
            assertEquals("$name stretches: $stretches", ws.size, stretches.size)
            for ((s, e) in stretches.zip(ws)) {
                assertTrue(name, abs(e[0].double()!! - s.a) < 0.01 && abs(e[1].double()!! - s.b) < 0.01)
                assertEquals(name, e[2].bool(), s.running)
            }
        }
    }

    @Test
    fun band() {
        for (c in list("band")) {
            val t = GlucoseGraph.textScale(c["fontScale"].double()!!.toFloat())
            assertEquals(
                c["name"].str(),
                c["fits"].bool(),
                PumpArea.fits(
                    c["h"].double()!!.toFloat(),
                    1f,
                    t,
                    PumpArea.Strip(c["area"].bool() != false, c["line"].bool() != false),
                ),
            )
        }
    }

    @Test
    fun spoken() {
        for (lang in listOf("en", "es")) {
            val w = Scenes.words(Locale.forLanguageTag(lang))
            for (c in list("spoken")) {
                val chart =
                    PumpChart(
                        iob = c["iob"]!!.jsonArray.map { e -> e.jsonArray.let { IobPoint(t(it[0]), it[1].double()!!) } },
                        floor = segs(c["floor"]?.jsonArray),
                        extended = spans(c["extended"]?.jsonArray),
                    )
                val card =
                    PumpCard(
                        t = now - (c["age"].double() ?: 0.0).toLong(),
                        iob = c["iobNow"].double(),
                        rate = null,
                        stale = 360,
                        chart = chart,
                    )
                val want = (c["expect"] as JsonObject)[lang].str()
                assertEquals("${c["name"].str()} $lang", want, PumpArea.spoken(card, now, w, line = PumpLook.LINE + FloorKind.HOLDING))
            }
        }
    }
}

/** A fixture case's hub data (floor.json "segments", bands.json "states"), times relative to [now]. */
internal data class PumpHubCase(
    val status: PumpStatus,
    val slots: List<AutoSlot>,
    val intervals: List<DeliveryInterval>,
    val modes: List<PumpMode>,
    val iob: List<IobPoint>,
) {
    companion object {
        fun of(
            c: JsonObject,
            now: Long,
        ): PumpHubCase {
            fun t(e: JsonElement?) = now + e.long()!!

            fun tn(e: JsonElement?) = e.long()?.let { now + it }
            val st = c["status"]!!.jsonObject
            val auto = st["automation"]?.jsonObject
            val b = st["bolus"]?.jsonObject
            val status =
                PumpStatus(
                    t = t(st["t"]),
                    automation =
                        auto?.let { a ->
                            PumpAutomation(Automation.entries.first { it.id == a["state"].str() }, since = tn(a["since"]), t = t(st["t"]))
                        },
                    bolus =
                        b?.let { o ->
                            PumpBolus(
                                BolusPhase.entries.first { it.id == o["phase"].str() },
                                extMinutes = o["extMinutes"].long()?.toInt(),
                                end = tn(o["end"]),
                                ended = o["ended"].str()?.let { e -> BolusEnd.entries.first { it.id == e } },
                                t = t(o["t"]),
                            )
                        },
                )
            val slots = ArrayList<AutoSlot>()
            val iob = ArrayList<IobPoint>()
            c["pattern"]?.jsonObject?.let { p ->
                val from = t(p["from"])
                p["slots"].str()!!.forEachIndexed { i, ch ->
                    val s = from + 300L * i
                    if (ch == 'x') slots += AutoSlot(s, basal = 0.05, count = 1)
                    if (ch != ' ') iob += IobPoint(s, 1.0)
                }
            }
            val intervals =
                c["intervals"]?.jsonArray.orEmpty().map { e ->
                    val o = e.jsonObject
                    DeliveryInterval(
                        DeliveryKind.entries.first { it.id == o["kind"].str() },
                        t(o["start"]),
                        end = tn(o["end"]),
                        expectedEnd = tn(o["expectedEnd"]),
                        rate = o["rate"].double(),
                        percent = o["percent"].double(),
                        why = o["why"].str()?.let { w -> SuspendWhy.entries.first { it.id == w } },
                    )
                }
            val modes =
                c["modes"]?.jsonArray.orEmpty().mapIndexed { i, e ->
                    val o = e.jsonObject
                    PumpMode(
                        "m$i",
                        ModeKind.entries.first { it.id == o["kind"].str() },
                        percent = o["percent"].double(),
                        start = t(o["start"]),
                        expectedEnd = tn(o["expectedEnd"]),
                        end = tn(o["end"]),
                    )
                }
            return PumpHubCase(status, slots, intervals, modes, iob)
        }
    }
}
