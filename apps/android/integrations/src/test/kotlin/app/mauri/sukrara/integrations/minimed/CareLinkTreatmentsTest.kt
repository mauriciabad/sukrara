// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.minimed

import app.mauri.sukrara.core.data.carelink.CareLinkTreatment
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.storage.ImportSource
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemoryTreatmentsRepository
import app.mauri.sukrara.core.testing.SentLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Instant

/** The pump's boluses and meals in the log (docs/51 D4): read-only, by CareLink's id, never doubled; the switch hides them. */
class CareLinkTreatmentsTest {
    /** Every line logged here could go in a report (#312). */
    @get:Rule
    val sentLog = SentLog()

    private val t0 = Instant.parse("2026-01-15T10:00:00Z").epochSecond
    private val bolus = CareLinkTreatment("b1", t0, CareLinkTreatment.Kind.Rapid, 2.1, programmed = 4.0)
    private val meal = CareLinkTreatment("m1", t0, CareLinkTreatment.Kind.Carbs, 55.0)

    @Test
    fun `entries are stored read-only once, a changed dose is a newer version, the switch hides and brings them back`() =
        runTest {
            val repo = InMemoryTreatmentsRepository()
            val clock = FakeClock()
            val on = MutableStateFlow<Boolean?>(true)
            val kept = MutableStateFlow(mapOf(bolus.id to bolus, meal.id to meal))
            val t = CareLinkTreatments(emptyFlow(), kept, on, repo, clock, log = { SentLog.line(it) })
            t.start(backgroundScope)
            runCurrent()
            val b = repo.get("b1")!!
            assertTrue(b.fromPump)
            assertEquals(TreatmentKind.RapidInsulin, b.treatment.kind)
            assertEquals(Instant.ofEpochSecond(t0), b.treatment.modifiedAt)
            assertEquals(TreatmentKind.Carbs, repo.get("m1")!!.treatment.kind)
            // a re-read changes nothing
            t.store(listOf(bolus, meal))
            assertEquals(Instant.ofEpochSecond(t0), repo.get("b1")!!.treatment.modifiedAt)
            // the dose changed (a bolus still running): a newer version
            t.store(listOf(bolus.copy(amount = 2.5)))
            assertEquals(2.5, repo.get("b1")!!.treatment.amount, 0.0)
            on.value = false
            runCurrent()
            assertTrue(repo.get("b1")!!.treatment.deleted)
            assertTrue(repo.get("m1")!!.treatment.deleted)
            clock.instant = clock.instant.plusSeconds(60)
            on.value = true
            runCurrent()
            assertEquals(false, repo.get("m1")!!.treatment.deleted)
        }

    @Test
    fun `an entry CareLink no longer lists is removed, an imported one stays (docs 51 Clocks)`() =
        runTest {
            val repo = InMemoryTreatmentsRepository()
            val clock = FakeClock(Instant.parse("2026-01-15T12:00:00Z"))
            val gone = MutableStateFlow<List<String>>(emptyList())
            val t =
                CareLinkTreatments(
                    emptyFlow(),
                    MutableStateFlow(emptyMap()),
                    MutableStateFlow(true),
                    repo,
                    clock,
                    gone = gone,
                    log = { SentLog.line(it) },
                )
            t.start(backgroundScope)
            t.store(listOf(bolus, meal))
            repo.upsertIfNewer(imported("imp", TreatmentKind.RapidInsulin, 2.0, Instant.ofEpochSecond(t0)))
            gone.value = listOf("b1", "imp", "nobody")
            runCurrent()
            assertTrue(repo.get("b1")!!.treatment.deleted)
            assertFalse(repo.get("m1")!!.treatment.deleted)
            assertFalse(repo.get("imp")!!.treatment.deleted)
        }

    private fun imported(
        id: String,
        kind: TreatmentKind,
        amount: Double,
        at: Instant,
    ) = TreatmentRecord(
        Treatment(id, kind, amount, at, "", at, false, TreatmentOrigin.Phone),
        via = TreatmentRecord.FROM_CARELINK,
        importedFrom = ImportSource.CareLink,
    )

    @Test
    fun `a live entry replaces its imported copy, and the switch never brings that copy back (docs 52 D8, D9)`() =
        runTest {
            val repo = InMemoryTreatmentsRepository()
            val clock = FakeClock(Instant.parse("2026-01-15T12:00:00Z"))
            // imported from CareLink's export at the programmed time; the live channel stamps the same bolus 3 min later
            repo.upsertIfNewer(imported("imp-bolus", TreatmentKind.RapidInsulin, 2.1, Instant.ofEpochSecond(t0 - 180)))
            // an imported meal the live channel never brings (older than its days)
            repo.upsertIfNewer(imported("imp-old-meal", TreatmentKind.Carbs, 30.0, Instant.ofEpochSecond(t0 - 86_400 * 20)))
            val on = MutableStateFlow<Boolean?>(true)
            val kept = MutableStateFlow(mapOf(bolus.id to bolus))
            val t = CareLinkTreatments(emptyFlow(), kept, on, repo, clock, log = { SentLog.line(it) })
            t.start(backgroundScope)
            runCurrent()
            val replaced = repo.get("imp-bolus")!!
            assertTrue(replaced.treatment.deleted)
            assertFalse(replaced.fromPump)
            assertEquals(false, repo.get("b1")!!.treatment.deleted)
            // off hides every pump entry, imported ones too
            on.value = false
            runCurrent()
            assertTrue(repo.get("imp-old-meal")!!.treatment.deleted)
            assertTrue(repo.get("b1")!!.treatment.deleted)
            // on again: the imported meal comes back, the replaced copy doesn't
            clock.instant = clock.instant.plusSeconds(60)
            on.value = true
            runCurrent()
            assertEquals(false, repo.get("imp-old-meal")!!.treatment.deleted)
            assertTrue(repo.get("imp-bolus")!!.treatment.deleted)
            assertEquals(false, repo.get("b1")!!.treatment.deleted)
        }

    @Test
    fun `the channel's state lost - the same bolus under a new id replaces the stored one (issue 315)`() =
        runTest {
            val repo = InMemoryTreatmentsRepository()
            val kept = MutableStateFlow(mapOf(bolus.id to bolus))
            val t =
                CareLinkTreatments(
                    emptyFlow(),
                    kept,
                    MutableStateFlow(
                        true,
                    ),
                    repo,
                    FakeClock(Instant.parse("2026-01-15T12:00:00Z")),
                    log = {
                        SentLog.line(it)
                    },
                )
            t.store(listOf(bolus))
            // read again with nothing remembered, its clock placed a minute off: another id
            val again = bolus.copy(id = "b2", t = t0 + 60)
            kept.value = mapOf(again.id to again)
            t.store(listOf(again))
            assertEquals(listOf("b2"), repo.all.filter { !it.treatment.deleted }.map { it.treatment.id })
            // the one that went never comes back, whatever lists it
            t.store(listOf(bolus))
            assertTrue(repo.get("b1")!!.treatment.deleted)
        }

    @Test
    fun `one live bolus takes one imported copy, an equal one minutes later stays (issue 315)`() =
        runTest {
            val repo = InMemoryTreatmentsRepository()
            repo.upsertIfNewer(imported("imp-1", TreatmentKind.RapidInsulin, 2.1, Instant.ofEpochSecond(t0)))
            repo.upsertIfNewer(imported("imp-2", TreatmentKind.RapidInsulin, 2.1, Instant.ofEpochSecond(t0 + 240)))
            val t =
                CareLinkTreatments(
                    emptyFlow(),
                    MutableStateFlow(emptyMap()),
                    MutableStateFlow(true),
                    repo,
                    FakeClock(),
                    log = { SentLog.line(it) },
                )
            t.store(listOf(bolus))
            assertTrue(repo.get("imp-1")!!.treatment.deleted)
            assertFalse(repo.get("imp-2")!!.treatment.deleted)
        }

    @Test
    fun `an answer removes an imported copy on another clock, and only that (issue 315)`() =
        runTest {
            val repo = InMemoryTreatmentsRepository()
            val t =
                CareLinkTreatments(
                    emptyFlow(),
                    MutableStateFlow(emptyMap()),
                    MutableStateFlow(true),
                    repo,
                    FakeClock(),
                    log = { SentLog.line(it) },
                )
            val hour = 3600L

            suspend fun import(
                id: String,
                amount: Double,
                at: Long,
            ) = repo.upsertIfNewer(imported(id, TreatmentKind.RapidInsulin, amount, Instant.ofEpochSecond(at)))
            t.store(listOf(bolus))
            import("hour-late", 2.1, t0 + hour)
            // an amount the answer lists nowhere, one it lists as a dose it can't tell, one before what it covers
            import("odd", 3.0, t0 + hour)
            import("unsure", 2.1, t0 + 3 * hour)
            import("before", 2.1, t0 - 30 * hour)
            val unsure = CareLinkTreatment("x", t0 + 3 * hour + 30, CareLinkTreatment.Kind.Rapid, 2.1)
            // the channel's own from before its state was lost, two hours off
            t.store(listOf(bolus.copy(id = "lost", t = t0 - 2 * hour)))
            t.mirror(CareLinkAnswer(t0 - 12 * hour..t0 + 10 * hour, listOf(bolus), listOf(unsure)))
            assertEquals(
                setOf("b1", "odd", "unsure", "before"),
                repo.all
                    .filter { !it.treatment.deleted }
                    .map { it.treatment.id }
                    .toSet(),
            )
            assertFalse(repo.get("hour-late")!!.fromPump)
        }

    @Test
    fun `an imported entry of another amount or far away stays`() =
        runTest {
            val repo = InMemoryTreatmentsRepository()
            repo.upsertIfNewer(imported("other-dose", TreatmentKind.RapidInsulin, 3.0, Instant.ofEpochSecond(t0)))
            repo.upsertIfNewer(imported("far", TreatmentKind.RapidInsulin, 2.1, Instant.ofEpochSecond(t0 + 600)))
            val t =
                CareLinkTreatments(
                    emptyFlow(),
                    MutableStateFlow(emptyMap()),
                    MutableStateFlow(true),
                    repo,
                    FakeClock(),
                    log = { SentLog.line(it) },
                )
            t.store(listOf(bolus))
            assertEquals(false, repo.get("other-dose")!!.treatment.deleted)
            assertEquals(false, repo.get("far")!!.treatment.deleted)
        }
}
