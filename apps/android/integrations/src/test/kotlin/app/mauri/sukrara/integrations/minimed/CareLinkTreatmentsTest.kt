// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.minimed

import app.mauri.sukrara.core.data.carelink.CareLinkTreatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemoryTreatmentsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** The pump's boluses and meals in the log (docs/51 D4): read-only, by CareLink's id, never doubled; the switch hides them. */
class CareLinkTreatmentsTest {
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
            val t = CareLinkTreatments(emptyFlow(), kept, on, repo, clock)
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
}
