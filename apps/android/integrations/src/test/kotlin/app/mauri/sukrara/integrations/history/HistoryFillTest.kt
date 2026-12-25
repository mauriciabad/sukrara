// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.history

import app.mauri.sukrara.core.data.history.FillMemory
import app.mauri.sukrara.core.data.history.FillPlan
import app.mauri.sukrara.core.data.history.FillStatus
import app.mauri.sukrara.core.data.history.HistoryFill
import app.mauri.sukrara.core.testing.Contracts
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** The automatic fill's rules (#299) against contracts/history/fill.json; the Mac's `HistoryFillTests` pass the same. */
class HistoryFillTest {
    private val contract = Json.parseToJsonElement(File(Contracts.root, "history/fill.json").readText()).jsonObject

    private fun JsonObject.str(k: String) = getValue(k).jsonPrimitive.content

    /** Epoch hour → 5-minute stretches held, from a case's `held` runs and `holes`. */
    private fun slots(c: JsonObject): Map<Long, Int> {
        val zone = ZoneId.of(c.str("zone"))
        val out = HashMap<Long, Int>()
        for (run in c.getValue("held").jsonArray) {
            val (from, to) = run.jsonArray.map { LocalDate.parse(it.jsonPrimitive.content) }
            val first = from.atStartOfDay(zone).toEpochSecond() / 3600
            val end = to.plusDays(1).atStartOfDay(zone).toEpochSecond() / 3600
            for (h in first until end) out[h] = 12
        }
        for (hole in c.getValue("holes").jsonArray) {
            val h = hole.jsonArray
            val start = LocalDateTime.parse(h[0].jsonPrimitive.content).atZone(zone).toEpochSecond() / 3600
            for (i in 0 until h[1].jsonPrimitive.int) {
                val left = h[2].jsonPrimitive.int
                if (left == 0) out.remove(start + i) else out[start + i] = left
            }
        }
        return out
    }

    private fun days(o: JsonObject): Map<Long, Int> =
        o
            .mapKeys {
                LocalDate.parse(it.key).toEpochDay()
            }.mapValues { it.value.jsonPrimitive.int }

    @Test
    fun `the contract's rules are these`() {
        val r = contract.getValue("rules").jsonObject
        assertEquals(
            HistoryFill.RETRY_OPEN,
            Duration.ofHours(
                r
                    .getValue("retryOpenHours")
                    .jsonPrimitive.int
                    .toLong(),
            ),
        )
        assertEquals(
            HistoryFill.LIVE,
            Duration.ofHours(
                r
                    .getValue("liveHours")
                    .jsonPrimitive.int
                    .toLong(),
            ),
        )
        assertEquals(HistoryFill.MIN_COVER, r.getValue("minCover").jsonPrimitive.double, 0.0)
        assertEquals(
            HistoryFill.SETTLE_AFTER,
            Duration.ofHours(
                r
                    .getValue("settleAfterHours")
                    .jsonPrimitive.int
                    .toLong(),
            ),
        )
        assertEquals(HistoryFill.BACK_OFF, r.getValue("backOffHours").jsonArray.map { Duration.ofHours(it.jsonPrimitive.int.toLong()) })
        assertEquals(
            HistoryFill.MIN_GAP,
            Duration.ofMinutes(
                r
                    .getValue("minGapMinutes")
                    .jsonPrimitive.int
                    .toLong(),
            ),
        )
    }

    @Test
    fun `which days are missing`() {
        for (e in contract.getValue("missing").jsonArray) {
            val c = e.jsonObject
            val got =
                HistoryFill.missing(
                    Instant.parse(c.str("now")),
                    ZoneId.of(c.str("zone")),
                    slots(c),
                    days(c.getValue("settled").jsonObject),
                    c.getValue("days").jsonPrimitive.int,
                    c["liveFrom"]?.let { Instant.parse(it.jsonPrimitive.content) },
                    (c["asked"] as? JsonObject)
                        ?.map { (k, v) -> LocalDate.parse(k).toEpochDay() to Instant.parse(v.jsonPrimitive.content).epochSecond }
                        ?.toMap()
                        .orEmpty(),
                )
            val x = c.getValue("expect").jsonObject
            val want =
                x["days"]?.jsonArray?.map { LocalDate.parse(it.jsonPrimitive.content) }
                    ?: x.getValue("range").jsonArray.map { LocalDate.parse(it.jsonPrimitive.content) }.let { (a, b) ->
                        generateSequence(a) { it.plusDays(1) }.takeWhile { it <= b }.toList()
                    }
            assertEquals(c.str("name"), want, got)
        }
    }

    @Test
    fun `when it may start by itself`() {
        val now = Instant.parse("2026-12-13T12:00:00Z")
        for (e in contract.getValue("due").jsonArray) {
            val c = e.jsonObject
            val m = c.getValue("memory").jsonObject
            val ago = m.getValue("triedAgoMinutes").jsonPrimitive.intOrNull
            val memory =
                FillMemory(
                    "wearer_a",
                    off = m.getValue("off").jsonPrimitive.boolean,
                    failures = m.getValue("failures").jsonPrimitive.int,
                    triedAt = ago?.let { (now - Duration.ofMinutes(it.toLong())).epochSecond } ?: 0,
                )
            assertEquals(c.str("name"), c.getValue("expect").jsonPrimitive.boolean, HistoryFill.due(memory, now))
        }
    }

    @Test
    fun `what a fill reads next`() {
        val now = Instant.parse("2026-12-13T12:00:00Z")
        for (e in contract.getValue("plan").jsonArray) {
            val c = e.jsonObject
            val m = c.getValue("memory").jsonObject
            val ago = m.getValue("triedAgoMinutes").jsonPrimitive.intOrNull
            var memory =
                FillMemory(
                    "https://ns.example.org",
                    off = m.getValue("off").jsonPrimitive.boolean,
                    failures = m.getValue("failures").jsonPrimitive.int,
                    triedAt = ago?.let { (now - Duration.ofMinutes(it.toLong())).epochSecond } ?: 0,
                    whole = m.getValue("whole").jsonPrimitive.boolean,
                    wholeTo =
                        m
                            .getValue("wholeTo")
                            .jsonPrimitive.contentOrNull
                            ?.let { Instant.parse(it).epochSecond } ?: 0,
                )
            if (c["ask"]?.jsonPrimitive?.boolean == true) memory = HistoryFill.ask(memory, now)
            val x = c.getValue("expect").jsonObject
            val want =
                when (x.str("read")) {
                    "none" -> FillPlan.None
                    "missing" -> FillPlan.Missing
                    else -> FillPlan.Whole(Instant.parse(x.str("until")))
                }
            assertEquals(c.str("name"), want, HistoryFill.plan(memory, c.getValue("own").jsonPrimitive.boolean, now))
        }
    }

    @Test
    fun `a read-back of everything keeps where it got to, the second holding it read again`() {
        val m = HistoryFill.reached(FillMemory("s"), Instant.ofEpochMilli(1_700_000_000_123))
        assertEquals(1_700_000_001L, m.wholeTo)
        assertEquals(1_700_000_000L, HistoryFill.reached(FillMemory("s"), Instant.ofEpochMilli(1_700_000_000_000)).wholeTo)
        val done = HistoryFill.wholeDone(m.copy(failures = 2))
        assertEquals(FillMemory("s", whole = true), done)
        // its failures are forgotten once it got further, never by a start where it was
        val failed = m.copy(failures = 2)
        val at = Instant.ofEpochSecond(m.wholeTo)
        assertEquals(2, HistoryFill.reached(failed, at).failures)
        assertEquals(0, HistoryFill.reached(failed, at.minusSeconds(60)).failures)
        assertEquals(2, HistoryFill.reached(failed.copy(wholeTo = 0), at).failures)
    }

    @Test
    fun `which days an ask settles`() {
        for (e in contract.getValue("settle").jsonArray) {
            val c = e.jsonObject
            val got =
                HistoryFill.settle(
                    FillMemory("wearer_a", days(c.getValue("before").jsonObject)),
                    c.getValue("asked").jsonArray.map { LocalDate.parse(it.jsonPrimitive.content) },
                    Instant.parse(c.str("now")),
                    ZoneId.of(c.str("zone")),
                    slots(c),
                    c.getValue("days").jsonPrimitive.int,
                )
            assertEquals(c.str("name"), days(c.getValue("expect").jsonObject), got.settled)
        }
    }

    @Test
    fun `what the person sees, and when home's tip may show`() {
        for (e in contract.getValue("status").jsonArray) {
            val c = e.jsonObject
            val s =
                FillStatus.of(
                    c.getValue("online").jsonPrimitive.boolean,
                    c.getValue("running").jsonPrimitive.boolean,
                    FillMemory(
                        "wearer_a",
                        off = c.getValue("off").jsonPrimitive.boolean,
                        failures = c.getValue("failures").jsonPrimitive.int,
                    ),
                )
            assertEquals(c.str("name"), c.str("expect"), s.name.lowercase())
            assertEquals(c.str("name"), c.getValue("needsHand").jsonPrimitive.boolean, s.needsHand)
        }
    }

    @Test
    fun `another login or site starts over`() {
        val m = FillMemory("wearer_a", mapOf(1L to 2), off = true, failures = 2, triedAt = 5)
        assertEquals(m, HistoryFill.memoryFor(m, "wearer_a"))
        assertEquals(FillMemory("wearer_b"), HistoryFill.memoryFor(m, "wearer_b"))
    }
}
