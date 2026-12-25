// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.history

import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.storage.HistoryImport
import app.mauri.sukrara.core.model.storage.ImportEntry
import app.mauri.sukrara.core.model.storage.ImportSource
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.core.testing.Contracts
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.time.Instant
import java.time.ZoneId

/** contracts/history/glucose-files.json, as the Apple apps' `GlucoseFilesTests`: what a file holds, and what of it is new. */
class GlucoseFilesTest {
    private val contract = Json.parseToJsonElement(File(Contracts.root, "history/glucose-files.json").readText()).jsonObject

    private fun cases(name: String) = contract[name]!!.jsonArray.map { it.jsonObject }

    private fun JsonObject.text(key: String) = this[key]!!.jsonPrimitive.content

    private fun entry(o: JsonObject): Treatment {
        val at = Instant.ofEpochSecond(o["t"]!!.jsonPrimitive.long)
        val kind =
            when (o.text("k")) {
                "rapid" -> TreatmentKind.RapidInsulin
                "long" -> TreatmentKind.LongInsulin
                "carbs" -> TreatmentKind.Carbs
                else -> TreatmentKind.Note
            }
        val origin =
            when (o["o"]?.jsonPrimitive?.content) {
                "mac" -> TreatmentOrigin.Mac
                "follower" -> TreatmentOrigin.Follower
                else -> TreatmentOrigin.Phone
            }
        val deleted = o["del"]?.jsonPrimitive?.boolean == true
        return Treatment(o.text("id"), kind, o["a"]!!.jsonPrimitive.double, at, o.text("n"), at, deleted, origin)
    }

    @Test
    fun `every file is read as the contract says`() {
        for (c in cases("files")) {
            val name = c.text("name")
            val expect = c["expect"]!!.jsonObject
            val text = c["lines"]!!.jsonArray.joinToString("") { it.jsonPrimitive.content + "\r\n" }
            val got = HistoryCsv.parse(text, ZoneId.of(c.text("zone")), Instant.ofEpochSecond(c["now"]!!.jsonPrimitive.long))
            val refused = expect["refused"]?.jsonPrimitive?.content
            if (refused != null) {
                val why = if (refused == "notGlucoseData") FileProblem.NotGlucoseData else FileProblem.UnknownDates(expect.text("example"))
                assertEquals(name, HistoryCsv.Result.Refused(why), got)
                continue
            }
            val h = (got as HistoryCsv.Result.Ok).history
            assertEquals(name, ImportSource.of(expect.text("source")), h.source)
            assertEquals(name, expect["skipped"]!!.jsonPrimitive.int, h.skipped)
            assertEquals(
                name,
                expect["readings"]!!.jsonArray.map { r ->
                    val (t, mgdl) = r.jsonArray
                    Triple(
                        t.jsonPrimitive.long,
                        mgdl.jsonPrimitive.int,
                        r.jsonArray
                            .getOrNull(2)
                            ?.jsonPrimitive
                            ?.double,
                    )
                },
                // Android leaves them in the file's order until they are stored
                h.readings.map { Triple(it.t.epochSecond, it.mgdl, it.sensorRate) }.sortedBy { it.first },
            )
            assertEquals(name, expect["entries"]!!.jsonArray.map { entry(it.jsonObject) }, h.treatments.map { it.treatment })
        }
    }

    @Test
    fun `a day written in another zone moves onto the sensor's`() =
        runBlocking {
            fun at(
                c: JsonObject,
                key: String,
                source: String,
                moved: Long = 0,
            ) = c[key]!!.jsonArray.map { r ->
                val (t, mgdl) = r.jsonArray
                Reading(Instant.ofEpochSecond(t.jsonPrimitive.long + moved), mgdl.jsonPrimitive.int, null, SourceId(source))
            }
            for (c in cases("trips")) {
                val name = c.text("name")
                val moved = c["moved"]!!.jsonPrimitive.long
                val clock = FileClock { from, to -> at(c, "stored", "libre3").filter { it.t >= from && it.t < to } }
                assertEquals(name, at(c, "read", "import-libreview", moved), clock.place(at(c, "read", "import-libreview")))
                val at = Instant.ofEpochSecond(c["dose"]!!.jsonPrimitive.long)
                val dose = Treatment("a", TreatmentKind.RapidInsulin, 2.0, at, "", at, false, TreatmentOrigin.Phone)
                val entry = ImportEntry(TreatmentRecord(dose, importedFrom = ImportSource.LibreView), device = "a")
                assertEquals(
                    name,
                    at.plusSeconds(moved),
                    clock
                        .entries(listOf(entry))
                        .single()
                        .treatment.at,
                )
            }
        }

    @Test
    fun `which readings fill a gap`() {
        fun at(
            c: JsonObject,
            key: String,
            source: String,
        ) = c[key]!!.jsonArray.map {
            Reading(Instant.ofEpochSecond(it.jsonPrimitive.long), 100, null, SourceId(source))
        }
        for (c in cases("filling")) {
            val kept = HistoryImport.readings(at(c, "stored", "libre3"), at(c, "incoming", "import-libreview")).add
            assertEquals(c.text("name"), at(c, "kept", "import-libreview"), kept)
        }
    }

    @Test
    fun `which entries are new`() {
        for (c in cases("adding")) {
            val stored = c["stored"]!!.jsonArray.map { TreatmentRecord(entry(it.jsonObject)) }
            val incoming =
                c["incoming"]!!.jsonArray.map {
                    ImportEntry(
                        TreatmentRecord(entry(it.jsonObject), importedFrom = ImportSource.LibreView),
                        device = it.jsonObject.text("d"),
                    )
                }
            val added = HistoryImport.treatments(stored, incoming).add.map { it.treatment.id }
            assertEquals(c.text("name"), c["added"]!!.jsonArray.map { it.jsonPrimitive.content }, added)
        }
    }
}
