// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.history

import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.storage.ImportSource
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.core.testing.Contracts
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemoryHistoryImport
import app.mauri.sukrara.core.testing.InMemoryReadingsRepository
import app.mauri.sukrara.core.testing.InMemoryTreatmentsRepository
import app.mauri.sukrara.core.testing.SentLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/**
 * CareLink's export through Import history (docs/52 H1): THE import path, several files as one import, the pump
 * switch (D9), never twice with the live CareLink channel's entries (D8), a bad file refusing them all. The synthetic
 * exports of contracts/history.
 */
class CareLinkImportTest {
    /** Every line logged here could go in a report (#312). */
    @get:Rule
    val sentLog = SentLog()

    private val clock = FakeClock(Instant.parse("2026-12-12T12:00:00Z"), ZoneId.of("Europe/Madrid"))
    private val readings = InMemoryReadingsRepository()
    private val treatments = InMemoryTreatmentsRepository()
    private val store = InMemoryHistoryImport(readings, treatments)

    private val cases =
        Json
            .parseToJsonElement(File(Contracts.root, "history/carelink-csv.json").readText())
            .jsonObject["cases"]!!
            .jsonArray
            .map { it.jsonObject }

    private fun case(prefix: String) = cases.first { it["name"]!!.jsonPrimitive.content.startsWith(prefix) }

    private fun csv(prefix: String) = case(prefix)["csv"]!!.jsonPrimitive.content

    private val measured get() = csv("the measured layout")
    private val us get() = csv("a US export")

    private fun importer(pump: Boolean = true) =
        HistoryImporter(store, { null }, clock, Dispatchers.Unconfined, pumpEntries = { pump }, pause = {}, log = { SentLog.line(it) })

    private suspend fun all() = readings.range(clock.now() - Duration.ofDays(91), clock.now())

    @Test
    fun `a CareLink file comes in as imported readings and read-only pump entries, once`() =
        runBlocking {
            val importer = importer()
            importer.importFile(measured)
            val done = importer.state.value as ImportState.Done
            assertEquals(ImportSource.CareLink, done.source)
            assertEquals(12, done.tally.readings)
            assertEquals(3, done.tally.entries)
            // 6 pump rows nothing is kept from and 2 sensor rows that are no reading
            assertEquals(8, done.tally.pumpEvents)
            // the pause and the reservoir change are the pump's history
            assertEquals(PumpTally(parts = 1, modes = 1), done.tally.pump)
            assertEquals(0, done.tally.skipped)
            assertTrue(all().all { it.source == ImportSource.CareLink.readings })
            val entries = treatments.all
            assertTrue(entries.all { it.fromPump && it.importedFrom == ImportSource.CareLink })
            assertEquals(setOf(TreatmentKind.RapidInsulin, TreatmentKind.Carbs), entries.map { it.treatment.kind }.toSet())
            importer.dismiss()
            importer.importFile(measured)
            val again = importer.state.value as ImportState.Done
            assertEquals(0, again.tally.added)
            assertEquals(15, again.tally.alreadyHere)
        }

    @Test
    fun `several files are one import`() =
        runBlocking {
            val importer = importer()
            importer.importTexts(listOf(measured, us))
            val done = importer.state.value as ImportState.Done
            assertEquals(ImportSource.CareLink, done.source)
            assertEquals(12 + 6, done.tally.readings)
            assertEquals(3 + 4, done.tally.entries)
        }

    @Test
    fun `boluses and meals from the pump off leaves them out, counted`() =
        runBlocking {
            val importer = importer(pump = false)
            importer.importFile(measured)
            val done = importer.state.value as ImportState.Done
            assertEquals(0, done.tally.entries)
            assertEquals(3, done.tally.pumpOff)
            assertEquals(12, done.tally.readings)
            assertTrue(treatments.all.isEmpty())
        }

    @Test
    fun `a bolus the live channel brought is not imported again, minutes apart or not`() =
        runBlocking {
            // the live channel's copy of the measured file's bolus (programmed 10:20:05 UTC), stamped when it ended
            val at = Instant.parse("2026-12-11T10:21:00Z")
            treatments.upsertIfNewer(
                TreatmentRecord(
                    Treatment("live-bolus", TreatmentKind.RapidInsulin, 4.5, at, "", at, false, TreatmentOrigin.Phone),
                    via = TreatmentRecord.FROM_CARELINK,
                ),
            )
            val importer = importer()
            importer.importFile(measured)
            val done = importer.state.value as ImportState.Done
            assertEquals(2, done.tally.entries)
            assertEquals(1, treatments.all.count { it.treatment.kind == TreatmentKind.RapidInsulin && it.treatment.amount == 4.5 })
        }

    @Test
    fun `a pump the readings can't line up takes the live channel's clock, its meal once and not an hour apart`() =
        runBlocking {
            // the pump on UTC+1, the phone on UTC+2: the phone's zone would place the meal an hour before its live copy
            val clock = FakeClock(Instant.parse("2026-12-13T00:00:00Z"), ZoneId.of("Asia/Nicosia"))
            val at = Instant.parse("2026-12-12T14:06:00Z")
            for ((id, kind, amount) in listOf(
                Triple("live-bolus", TreatmentKind.RapidInsulin, 6.5),
                Triple("live-meal", TreatmentKind.Carbs, 55.0),
            )) {
                treatments.upsertIfNewer(
                    TreatmentRecord(
                        Treatment(id, kind, amount, at, "", at, false, TreatmentOrigin.Phone),
                        via = TreatmentRecord.FROM_CARELINK,
                    ),
                )
            }
            val live = listOf(CareLinkCsv.LiveClock(3600, Instant.parse("2026-12-12T20:01:20Z").epochSecond))
            val importer =
                HistoryImporter(
                    store,
                    { null },
                    clock,
                    Dispatchers.Unconfined,
                    pause = {},
                    liveClocks = { live },
                    log = { SentLog.line(it) },
                )
            importer.importFile(csv("the live channel's pump clock"))
            assertEquals(listOf("live-bolus", "live-meal"), treatments.all.map { it.treatment.id }.sorted())
        }

    @Test
    fun `one file that isn't a glucose file refuses them all, nothing added`() =
        runBlocking {
            val importer = importer()
            importer.importTexts(listOf(measured, "Index;Name;Value\r\n1;a;2\r\n"))
            val failed = importer.state.value as ImportState.Failed
            assertEquals(ImportFailure.NotGlucoseData, failed.why)
            assertTrue(all().isEmpty())
            assertTrue(treatments.all.isEmpty())
        }

    @Test
    fun `the clock is lined up with the readings already stored`() =
        runBlocking {
            // the pump's clock 7 minutes ahead of the phone's zone: the readings CareLink brought live say so, and the
            // file's copies of them are the same measurements
            val c = case("anchored by the readings")
            val stored =
                c["stored"]!!.jsonArray.map {
                    val r = it.jsonArray
                    Reading(Instant.ofEpochSecond(r[0].jsonPrimitive.long), r[1].jsonPrimitive.int, null, SourceId.CareLink)
                }
            readings.upsert(stored)
            val importer = importer()
            importer.importFile(c["csv"]!!.jsonPrimitive.content)
            val done = importer.state.value as ImportState.Done
            assertEquals(24 - stored.size, done.tally.readings)
            assertEquals(stored.size, done.tally.alreadyHere)
        }
}
