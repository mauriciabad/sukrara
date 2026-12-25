// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.storage

import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.testing.InMemoryReadingsRepository
import app.mauri.sukrara.core.testing.InMemoryTreatmentsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

/** The stores as whoever sends them elsewhere reads them (#402): empty while another person's history is still in them. */
class OutgoingTest {
    private val t0 = Instant.parse("2026-01-15T12:00:00Z")
    private val open = MutableStateFlow(true)
    private val stored = InMemoryReadingsRepository()
    private val log = InMemoryTreatmentsRepository()
    private val readings = stored.outgoing(open)
    private val treatments = log.outgoing(open)
    private val all = t0.plusSeconds(60)

    private suspend fun store() {
        stored.upsert(listOf(Reading(t0, 100, null, SourceId.LibreLinkUp)))
        log.replace(TreatmentRecord(Treatment("a", TreatmentKind.Carbs, 20.0, t0, modifiedAt = t0, origin = TreatmentOrigin.Phone)))
    }

    private suspend fun counts() =
        listOf(
            readings.window(Instant.EPOCH).first().size,
            readings.range(Instant.EPOCH, all).size,
            readings.span().count,
            readings.spanOf(setOf(SourceId.LibreLinkUp)).count,
            treatments.since(Instant.EPOCH).first().size,
            treatments.between(Instant.EPOCH, all).first().size,
            treatments.changedSince(Instant.EPOCH).size,
            treatments.recent(Instant.EPOCH, 5).size,
            treatments.records(Instant.EPOCH, all).size,
            treatments.span().count,
        )

    @Test
    fun `nothing is read while it is closed, and all of it again after`() =
        runTest {
            store()
            assertEquals(List(10) { 1 }, counts())
            open.value = false
            assertEquals(List(10) { 0 }, counts())
            assertNull(readings.latest().first())
            assertNull(treatments.get("a"))
            open.value = true
            assertEquals(List(10) { 1 }, counts())
        }

    @Test
    fun `who follows them hears nothing while it is closed`() =
        runTest {
            store()
            val seen = mutableListOf<Int>()
            backgroundScope.launch { readings.window(Instant.EPOCH).collect { seen += it.size } }
            runCurrent()
            open.value = false
            runCurrent()
            stored.upsert(listOf(Reading(t0.plusSeconds(30), 101, null, SourceId.LibreLinkUp)))
            runCurrent()
            stored.deleteAll()
            open.value = true
            runCurrent()
            assertEquals(listOf(1, 0, 0), seen)
        }

    @Test
    fun `it is asked after the read`() =
        runTest {
            store()
            val closing =
                object : TreatmentsRepository by log {
                    // the change is made while this is read
                    override suspend fun changedSince(since: Instant) = log.changedSince(since).also { open.value = false }
                }
            assertEquals(emptyList<TreatmentRecord>(), closing.outgoing(open).changedSince(Instant.EPOCH))
        }
}
