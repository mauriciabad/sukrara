// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.treatments

import app.mauri.sukrara.core.model.SiteSet
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.SetConfig
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemoryTreatmentsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** A set change logged, corrected, deleted and brought back, in the log it is kept in (#315). */
class SetCareTest {
    private val clock = FakeClock(Instant.parse("2026-12-16T18:00:00Z"))
    private val repo = InMemoryTreatmentsRepository()
    private val writer = MutableStateFlow<TreatmentWriter?>(TreatmentWriter("wearer", throughOutbox = false))
    private val config = MutableStateFlow(SetConfig(chosen = listOf("extended", "own"), ownDays = 4))
    private val sync =
        object : TreatmentSync {
            override val writer = this@SetCareTest.writer

            override suspend fun publish(record: TreatmentRecord) = Unit
        }
    private var ids = 0

    private fun TestScope.care(canAdd: Boolean = true) =
        SetCare(
            TreatmentLog(repo, sync, clock) { "id${++ids}" },
            MutableStateFlow(PumpState()),
            config,
            flowOf(true),
            repo.since(Instant.EPOCH),
            backgroundScope,
        ) { canAdd }.also { runCurrent() }

    private suspend fun stored() = repo.between(Instant.EPOCH, clock.now().plusSeconds(86_400)).first()

    @Test fun aCorrectedTimeKeepsTheDaysItWasLoggedWith() =
        runTest {
            val care = care()
            val entry = checkNotNull(care.changed(type = "own"))
            assertEquals(SiteSet("own", 4), entry.site)
            config.value = config.value.copy(ownDays = 6)
            runCurrent()
            val at = clock.now().minusSeconds(86_400)
            care.edit(entry, at, "own")
            assertEquals(at to SiteSet("own", 4), stored().single().let { it.at to it.site })
        }

    @Test fun anotherSetTakesItsOwnDays() =
        runTest {
            val care = care()
            val entry = checkNotNull(care.changed(type = "own"))
            care.edit(entry, entry.at, "extended")
            assertEquals(SiteSet("extended", 7), stored().single().site)
        }

    @Test fun deletedAndEditedOnesComeBackAsTheyWere() =
        runTest {
            val care = care()
            val entry = checkNotNull(care.changed())
            assertTrue(care.undo(entry))
            assertEquals(0, stored().size)
            assertTrue(care.restore(entry))
            assertEquals(entry.at to entry.site, stored().single().let { it.at to it.site })
            care.edit(entry, entry.at.minusSeconds(3600), "extended")
            assertTrue(care.restore(entry))
            assertEquals(entry.at to entry.site, stored().single().let { it.at to it.site })
        }

    @Test fun aFollowerCorrectsOnlyItsOwn() =
        runTest {
            val care = care()
            val wearers = checkNotNull(care.changed())
            writer.value = TreatmentWriter("ana", throughOutbox = true)
            assertFalse(care.mayChange(wearers))
            assertNull(care.edit(wearers, wearers.at, "extended"))
            val own = checkNotNull(care.changed())
            assertTrue(care.mayChange(own))
        }
}
