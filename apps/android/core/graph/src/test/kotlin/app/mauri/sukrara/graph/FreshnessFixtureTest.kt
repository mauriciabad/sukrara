// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ReadingCadence
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.pump.OverrideKind
import app.mauri.sukrara.core.model.pump.PumpFresh
import app.mauri.sukrara.graph.Fixtures.bool
import app.mauri.sukrara.graph.Fixtures.double
import app.mauri.sukrara.graph.Fixtures.long
import app.mauri.sukrara.graph.Fixtures.str
import app.mauri.sukrara.graph.stats.GlucosePoint
import app.mauri.sukrara.graph.stats.toPoint
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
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
import java.time.Instant

/**
 * contracts/graph/freshness: the one look every surface takes (Mac: GraphTests). The per-surface pass (every glyph
 * surface's adapter) is added with the renderer's `GlucoseCard.face`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FreshnessFixtureTest {
    private val file = Fixtures.read("freshness/freshness.json")

    /** The pump's own freshness on a pump card (docs/54 G7): its steps and the shape's face at each age. */
    @Test fun pump() {
        val pump = file["pump"]!!.jsonObject
        val stale = PumpFresh.staleAfterS(pump["every_s"].long()!!, pump["delay_s"].long()!!)
        assertEquals(pump["stale_s"].long(), stale)
        assertEquals(pump["lost_s"].long(), PumpFresh.lostAfterS(stale))
        val t0 = 1_800_000_000L

        fun card(t: Long) =
            PumpCard(
                t = t,
                iob = 2.4,
                rate = 0.8,
                usual = 0.6,
                states = listOf(PumpCard.State(OverrideKind.Less, since = t - 600, end = t + pump["state_end"].long()!!)),
                stale = stale,
                lost = PumpFresh.lostAfterS(stale),
            )
        val steps = pump["steps"]!!.jsonObject
        steps["from"]!!.jsonArray.map { it.long()!! }.zip(steps["next"]!!.jsonArray.map { it.long() }).forEach { (from, next) ->
            assertEquals("the pump card's next change $from s after its data", next, PumpCard.nextChangeAt(card(t0), t0 + from)?.minus(t0))
        }
        val w = Scenes.words()
        val fails =
            pump["cases"]!!.jsonArray.map { it.jsonObject }.mapNotNull { c ->
                val p = card(t0 - c["age"].long()!!)
                val slots = PumpSlots.of(p, t0, GlucoseUnit.MGDL, w)
                val face = PumpFace.of(p, PumpShapeKind.DROP, t0, 1.2, slots.map { it.kind }.toSet(), w)!!
                val got = listOf(face.body.id, face.strike.toString(), face.underKind.id, slots.isNotEmpty().toString())
                val x = c["expect"]!!.jsonObject
                val want = listOf(x["body"].str(), x["strike"].bool().toString(), x["under"].str(), x["states"].bool().toString())
                c["name"].str().takeIf { got != want }?.let { "$it: got $got, want $want" }
            }
        assertTrue(fails.joinToString("\n"), fails.isEmpty())
    }

    @Test fun steps() {
        val steps = file["steps"]!!.jsonObject
        val from = steps["from"]!!.jsonArray.map { it.long()!! }
        val next = steps["next"]!!.jsonArray.map { it.long() }
        from.zip(next).forEach { (age, expected) ->
            assertEquals("next change after a reading $age s old", expected, Freshness.nextChangeAt(0, age))
        }
    }

    /** The reading's time: the clock time, the day with it from 12 h (or another day), the date after 6 days. */
    @Test fun times() {
        val times = file["times"]!!.jsonObject
        val now = times["now"].long()!!
        val utc = java.time.ZoneOffset.UTC
        val fails =
            times["cases"]!!.jsonArray.mapNotNull { e ->
                val c = e.jsonObject
                val at = c["now"].long() ?: now
                val got = Freshness.timeKind(at - c["age"].long()!!, at, utc).key
                c["name"].str().takeIf { got != c["expect"].str() }?.let { "$it: got $got" }
            }
        assertTrue(fails.joinToString("\n"), fails.isEmpty())
        // and the words: 07:14 this morning is "Fri 07:14" from 19:14 on, as yesterday's 23:00 is "Thu 23:00"
        ClockText.hour24Source = { true }
        try {
            val morning = now - (12 * 3600 + 46 * 60)
            assertEquals("07:14", Freshness.timeText(morning, morning + 12 * 3600, java.util.Locale.UK, utc))
            assertEquals("Fri 07:14", Freshness.timeText(morning, now, java.util.Locale.UK, utc))
            assertEquals("Thu 23:00", Freshness.timeText(now - 21 * 3600, now, java.util.Locale.UK, utc))
        } finally {
            ClockText.hour24Source = null
        }
    }

    @Test fun cases() {
        val now = 1_800_000_000L
        val cases = file["cases"] as JsonArray
        assertTrue(cases.isNotEmpty())
        val fails =
            cases.mapNotNull { e ->
                val c = e.jsonObject
                val age = c["age"].long()
                val staleS = c["stale_s"].long() ?: Freshness.STALE_S
                val look =
                    Freshness.look(
                        sgv = c["sgv"].long()?.toInt(),
                        t = age?.let { now - it },
                        rate = c["rate"].double(),
                        nowS = now,
                        ended = c["ended"].bool() ?: false,
                        pastEnd = c["past_end"].bool() ?: false,
                        staleS = staleS,
                    )
                val x = c["expect"] as JsonObject
                val got =
                    mapOf(
                        "state" to look.state.name.lowercase(),
                        "text" to look.text,
                        "strike" to look.strike.toString(),
                        "trend" to look.trend?.let { if (it == TrendMark.ARROW) "arrow" else "none" },
                        "time" to look.fresh.showTime.toString(),
                        "graph" to look.fresh.showGraph.toString(),
                        "graph_only" to Freshness.of(age, staleS).ageMark.key,
                        "ended" to look.ended.toString(),
                        "past_end" to look.pastEnd.toString(),
                    )
                val want =
                    mapOf(
                        "state" to x["state"].str(),
                        "text" to x["text"].str(),
                        "strike" to x["strike"].bool().toString(),
                        "trend" to x["trend"].str(),
                        "time" to x["time"].bool().toString(),
                        "graph" to x["graph"].bool().toString(),
                        "graph_only" to x["graph_only"].str(),
                        "ended" to (x["ended"].bool() ?: false).toString(),
                        "past_end" to (x["past_end"].bool() ?: false).toString(),
                    )
                if (got == want) null else "${c["name"].str()}: got $got, want $want"
            }
        assertTrue(fails.joinToString("\n"), fails.isEmpty())
    }

    /** When a reading turns old (#216): its source's cadence, seen in the readings, and its delay; never before 5 min. */
    @Test fun stale() {
        val stale = file["stale"]!!.jsonObject
        assertEquals(stale["floor_s"].long(), Freshness.STALE_S)
        assertEquals(stale["margin_s"].long(), Freshness.STALE_MARGIN_S)
        assertEquals(stale["every_min_s"].long(), ReadingCadence.MIN_S)
        assertEquals(stale["every_max_s"].long(), ReadingCadence.MAX_S)
        assertEquals(stale["every_n"].long()?.toInt(), ReadingCadence.N)
        val fails = mutableListOf<String>()
        for (e in stale["every"]!!.jsonArray) {
            val c = e.jsonObject
            val times = c["times"]!!.jsonArray.map { it.long()!! }
            val start = c["start"].long()
            val got = ReadingCadence.every(times, start)
            if (got != c["expect"].long()) fails += "every ${c["name"].str()}: got $got"
            // annotated readings, shuffled, give their newest the same: a MiniMed's declare 5 min, a Libre 3's nothing
            val id = if (start == null) SourceId.Libre3 else SourceId.MiniMed
            assertEquals(start, SourceKind.startEveryOf(id))
            val readings = times.shuffled(java.util.Random(7)).map { Reading(Instant.ofEpochSecond(it), 120, null, id) }
            val newest = ReadingCadence.annotate(readings).last().every
            if (newest != got) fails += "annotate ${c["name"].str()}: got $newest"
        }
        for (e in stale["after"]!!.jsonArray) {
            val c = e.jsonObject
            val got = Freshness.staleAfterS(c["every"].long(), c["delay"].long()!!)
            if (got != c["expect"].long()) fails += "after ${c["name"].str()}: got $got"
            // what the watch is told (its payload's `g.old`): the first second in which the card strikes it
            val p = GlucosePoint(1000, 120, null, staleS = got)
            val old = Freshness.oldAt(p)
            if (Freshness.of(p, old - 1).strike || !Freshness.of(p, old).strike) fails += "old at ${c["name"].str()}: ${old - p.t} s"
        }
        val steps = stale["steps"]!!.jsonObject
        val staleS = steps["stale_s"].long()!!
        steps["from"]!!.jsonArray.map { it.long()!! }.zip(steps["next"]!!.jsonArray.map { it.long() }).forEach { (age, want) ->
            val got = Freshness.nextChangeAt(GlucosePoint(0, 120, null, staleS = staleS), age)
            if (got != want) fails += "step after $age s (old from $staleS): got $got"
        }
        assertTrue(fails.joinToString("\n"), fails.isEmpty())
    }

    /** Every reading id's delay is its channel's, else its source's (contracts/sources/sources.json `delay_s`). */
    @Test fun delays() {
        val dir = System.getProperty("sukrara.contracts") ?: error("sukrara.contracts not set: run through Gradle")
        val sources = Json.parseToJsonElement(java.io.File(dir, "sources/sources.json").readText()).jsonObject
        val want = HashMap<String, Long>()
        for (src in sources["sources"]!!.jsonArray.map { it.jsonObject }) {
            if ("android" !in src["platforms"]!!.jsonArray.map { it.str() }) continue
            src["readings"]!!.jsonArray.forEach { r -> src["delay_s"].long()?.let { want[r.str()!!] = it } }
            src["channels"]?.jsonArray?.forEach { ch ->
                ch.jsonObject["readings"]!!.jsonArray.forEach { r -> want[r.str()!!] = ch.jsonObject["delay_s"].long()!! }
            }
        }
        assertTrue(want.isNotEmpty())
        want.forEach { (id, d) -> assertEquals(id, d, SourceKind.delayOf(SourceId(id))) }
        // the declared cadence until the readings show it (`start_every_s`, a channel's or a source's; none = null)
        val start = HashMap<String, Long?>()
        for (src in sources["sources"]!!.jsonArray.map { it.jsonObject }) {
            if ("android" !in src["platforms"]!!.jsonArray.map { it.str() }) continue
            src["readings"]!!.jsonArray.forEach { r -> start[r.str()!!] = src["start_every_s"].long() }
            src["channels"]?.jsonArray?.forEach { ch ->
                ch.jsonObject["readings"]!!.jsonArray.forEach { r -> start[r.str()!!] = ch.jsonObject["start_every_s"].long() }
            }
        }
        start.forEach { (id, s) -> assertEquals(id, s, SourceKind.startEveryOf(SourceId(id))) }
        assertEquals(300L, SourceKind.startEveryOf(SourceId.MiniMed))
        // a reading with its cadence and source: a MiniMed notification's is old after 425 s, a Libre 3's after 5 min
        val minimed = Reading(Instant.ofEpochSecond(0), 120, null, SourceId.MiniMed, every = 300).toPoint()
        assertEquals(425L, minimed.staleS)
        assertEquals(300L, Reading(Instant.ofEpochSecond(0), 120, null, SourceId.Libre3, every = 60).toPoint().staleS)
    }

    /** The car's cover, which nobody may be able to replace, asks once for the second in which its value is struck. */
    @Test fun aValueIsOldFromTheSecondInWhichItIsStruck() {
        val t = 1_800_000_000L

        fun oldAt(
            source: SourceId,
            every: Long,
            ageS: Long,
        ) = GlucoseState.Initial
            .copy(latest = Reading(Instant.ofEpochSecond(t), 120, null, source, every = every))
            .valueOldAt(t + ageS)
        for (age in listOf(0L, 90L, 91L, 300L)) assertEquals("$age s old", t + 301, oldAt(SourceId.Libre3, 60, age))
        assertEquals("a pump's readings have their own step", t + 426, oldAt(SourceId.MiniMed, 300, 0))
        assertEquals(t + 426, oldAt(SourceId.MiniMed, 300, 425))
        assertNull("struck already", oldAt(SourceId.Libre3, 60, 301))
        assertNull(oldAt(SourceId.Libre3, 60, 86_400))
        assertNull("no reading", GlucoseState.Initial.valueOldAt(t))
    }

    /** A new sensor's warm-up comes before any value, even with a reading (not in the shared fixture yet). */
    @Test fun warmupWinsOverValue() {
        val look = Freshness.look(sgv = 120, t = 0, rate = 1.0, nowS = 30, warmup = "42m")
        assertEquals(GlucoseLook.State.WARMING_UP, look.state)
        assertEquals(null, look.text)
        assertEquals("42m", look.warmup)
    }
}
