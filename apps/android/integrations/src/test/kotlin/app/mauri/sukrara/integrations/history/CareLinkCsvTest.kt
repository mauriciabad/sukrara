// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.history

import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.storage.ImportSource
import app.mauri.sukrara.core.testing.Contracts
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.Instant
import java.time.ZoneId

/**
 * CareLink's Data export (CSV) over contracts/history/carelink-csv.json (synthetic exports in the measured layout, the
 * scenario's own times as the oracle): each pump's anchor, the readings, the manual boluses and the wizard's carbs, and
 * what is counted instead of kept.
 */
class CareLinkCsvTest {
    private val contract = Json.parseToJsonElement(File(Contracts.root, "history/carelink-csv.json").readText()).jsonObject
    private val cases = contract["cases"]!!.jsonArray.map { it.jsonObject }

    private fun JsonObject.str(k: String) = this[k]!!.jsonPrimitive.content

    @Test
    fun `every case reads, anchors and places as the scenario says`() {
        check(cases.size >= 10)
        for (c in cases) {
            val name = c.str("name")
            val expect = c["expect"]!!.jsonObject
            val parsed = (CareLinkCsv.parse(c.str("csv")) as? CareLinkCsv.Result.Ok)?.parsed ?: error("$name: refused")
            val stored =
                c["stored"]!!.jsonArray.map {
                    val r = it.jsonArray
                    Reading(Instant.ofEpochSecond(r[0].jsonPrimitive.long), r[1].jsonPrimitive.int, null, SourceId.CareLink)
                }
            val zone = ZoneId.of(c.str("zone"))
            val live =
                c["live"]!!.jsonArray.map {
                    val l = it.jsonArray
                    CareLinkCsv.LiveClock(l[0].jsonPrimitive.long, l[1].jsonPrimitive.long)
                }
            val offsets = parsed.devices.associate { it.serial to CareLinkCsv.anchor(it, stored, zone, live).offsetS }
            val expectOffsets = expect["offsets"]!!.jsonObject.mapValues { it.value.jsonPrimitive.long }
            assertEquals("$name: offsets", expectOffsets, offsets)
            val history = CareLinkCsv.place(parsed, offsets)
            assertEquals(ImportSource.CareLink, history.source)
            assertEquals(
                "$name: readings",
                expect["readings"]!!.jsonArray.map { it.jsonArray.let { r -> r[0].jsonPrimitive.long to r[1].jsonPrimitive.int } },
                history.readings.map { it.t.epochSecond to it.mgdl }.sortedWith(compareBy({ it.first }, { it.second })),
            )
            assertEquals(
                "$name: entries",
                expect["entries"]!!.jsonArray.map {
                    it.jsonArray.let { e ->
                        Triple(e[0].jsonPrimitive.content, e[1].jsonPrimitive.content.toDouble(), e[2].jsonPrimitive.long)
                    }
                },
                history.treatments
                    .map { Triple(it.treatment.kind.name, it.treatment.amount, it.treatment.at.epochSecond) }
                    .sortedWith(compareBy({ it.third }, { it.first })),
            )
            assertEquals("$name: pump events", expect["pumpEvents"]!!.jsonPrimitive.int, parsed.pumpEvents)
            assertEquals("$name: skipped", expect["skipped"]!!.jsonPrimitive.int, parsed.skipped)
            assertTrue(history.readings.all { it.source == ImportSource.CareLink.readings && it.rate == null })
            // imported pump entries: read-only (From your pump) and never uploaded
            assertTrue(history.treatments.all { it.fromPump && it.imported })
            assertEquals(
                history.treatments.size,
                history.treatments
                    .map { it.treatment.id }
                    .toSet()
                    .size,
            )
        }
    }

    @Test
    fun `the allow-list of manual sources is the contract's`() {
        assertEquals(contract["manualSources"]!!.jsonArray.map { it.jsonPrimitive.content }.toSet(), CareLinkCsv.MANUAL)
    }

    @Test
    fun `other files are never read as CareLink's`() {
        for (c in contract["notCareLink"]!!.jsonArray.map { it.jsonObject }) {
            assertFalse(
                c.str("name"),
                CareLinkCsv.isCareLink(c.str("csv")),
            )
        }
        assertTrue(cases.all { CareLinkCsv.isCareLink(it.str("csv")) })
    }

    @Test
    fun `the same file read again gives the same ids`() {
        val csv = cases.first().str("csv")

        fun ids() =
            CareLinkCsv
                .place((CareLinkCsv.parse(csv) as CareLinkCsv.Result.Ok).parsed, mapOf("NG0000000X" to 3600L))
                .treatments
                .map { it.treatment.id }
        assertEquals(ids(), ids())
        assertTrue(ids().isNotEmpty())
    }

    @Test
    fun `an unreadable time refuses the file and names it`() {
        val csv = cases.first().str("csv").replaceFirst(Regex("2026/12/11;\\d\\d:\\d\\d:\\d\\d"), "11.12.26;10:00")
        val r = CareLinkCsv.parse(csv)
        assertTrue(r is CareLinkCsv.Result.Refused && r.why is FileProblem.UnknownDates)
    }

    @Test
    fun `only the manual doses come in, never an automatic one`() {
        val c = cases.first { it.str("name").startsWith("doses") }
        val history = CareLinkCsv.place((CareLinkCsv.parse(c.str("csv")) as CareLinkCsv.Result.Ok).parsed, mapOf("NG0000004X" to 3600L))
        assertEquals(
            listOf(2.1, 3.5, 1.2),
            history.treatments
                .filter {
                    it.treatment.kind == TreatmentKind.RapidInsulin
                }.map { it.treatment.amount },
        )
    }
}
