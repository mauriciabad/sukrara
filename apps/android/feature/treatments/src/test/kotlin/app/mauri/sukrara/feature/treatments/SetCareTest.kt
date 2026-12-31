// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.treatments

import app.mauri.sukrara.core.model.SiteSet
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.pump.MySet
import app.mauri.sukrara.core.model.pump.PartBy
import app.mauri.sukrara.core.model.pump.PartKind
import app.mauri.sukrara.core.model.pump.PumpParams
import app.mauri.sukrara.core.model.pump.PumpPart
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.SetChoice
import app.mauri.sukrara.core.model.pump.SetConfig
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemoryTreatmentsRepository
import app.mauri.sukrara.graph.PumpCard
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
import java.time.ZoneOffset

/** A set change logged, corrected, deleted and brought back, in the log it is kept in (#315). */
class SetCareTest {
    private val clock = FakeClock(Instant.parse("2026-12-16T18:00:00Z"))
    private val repo = InMemoryTreatmentsRepository()
    private val writer = MutableStateFlow<TreatmentWriter?>(TreatmentWriter("wearer", throughOutbox = false))
    private val extended = MySet("minimed-extended", 7)
    private val blue = MySet("own-1a2b3c4d", 4, "The blue one", "grip")
    private val params = MutableStateFlow(PumpParams(zone = ZoneOffset.UTC, sets = SetConfig(listOf(extended, blue))))
    private val pump = MutableStateFlow(PumpState())
    private val sync =
        object : TreatmentSync {
            override val writer = this@SetCareTest.writer

            override suspend fun publish(record: TreatmentRecord) = Unit
        }
    private var ids = 0

    private fun TestScope.care(canAdd: Boolean = true) =
        SetCare(
            TreatmentLog(repo, sync, clock) { "id${++ids}" },
            pump,
            params,
            flowOf(true),
            repo.since(Instant.EPOCH),
            backgroundScope,
            clock,
        ) { canAdd }.also { runCurrent() }

    private fun mine(vararg sets: MySet) {
        params.value = params.value.copy(sets = SetConfig(sets.toList()))
    }

    private suspend fun stored() = repo.between(Instant.EPOCH, clock.now().plusSeconds(86_400)).first()

    @Test fun detectionKeepsThePumpTimeAndHerDaysAndRespectsChangesIncludingTombstones() =
        runTest {
            val care = care()
            val set = extended.copy(days = 5)
            val at = clock.now().minusSeconds(25 * 3600)
            assertTrue(care.detected(at.epochSecond, set))
            val saved = stored().single()
            assertEquals(at, saved.at)
            assertEquals(SiteSet(extended.id, 5), saved.site)
            assertEquals(TreatmentKind.SiteChange, saved.kind)
            assertTrue(care.mayChange(saved))
            assertTrue(care.undo(saved))
            assertFalse(care.detected(at.epochSecond, set))
            assertFalse(care.detected(at.epochSecond + 60, set))
            assertTrue(stored().isEmpty())
            assertTrue(care.detected(clock.now().epochSecond, set))
            assertFalse(care.detected(clock.now().epochSecond + 1, set))
        }

    @Test fun detectionNeverAddsToAFollowedLogOrBesideAManualChange() =
        runTest {
            val care = care()
            val at = clock.now().epochSecond
            writer.value = TreatmentWriter("friend", throughOutbox = true)
            assertFalse(care.detected(at, extended))
            writer.value = TreatmentWriter("wearer", throughOutbox = false)
            care.changed()
            assertFalse(care.detected(at - 600, extended))
            assertEquals(1, stored().size)
        }

    @Test fun aCorrectedTimeKeepsTheDaysItWasLoggedWith() =
        runTest {
            val care = care()
            val entry = checkNotNull(care.changed(type = blue.id))
            assertEquals(SiteSet(blue.id, 4), entry.site)
            mine(extended, blue.copy(days = 6))
            runCurrent()
            val at = clock.now().minusSeconds(86_400)
            care.edit(entry, at, blue.id)
            assertEquals(at to SiteSet(blue.id, 4), stored().single().let { it.at to it.site })
        }

    @Test fun anotherSetTakesItsOwnDays() =
        runTest {
            val care = care()
            val entry = checkNotNull(care.changed(type = blue.id))
            care.edit(entry, entry.at, extended.id)
            assertEquals(SiteSet(extended.id, 7), stored().single().site)
        }

    @Test fun deletedAndEditedOnesComeBackAsTheyWere() =
        runTest {
            val care = care()
            val entry = checkNotNull(care.changed())
            assertTrue(care.undo(entry))
            assertEquals(0, stored().size)
            assertTrue(care.restore(entry))
            assertEquals(entry.at to entry.site, stored().single().let { it.at to it.site })
            care.edit(entry, entry.at.minusSeconds(3600), extended.id)
            assertTrue(care.restore(entry))
            assertEquals(entry.at to entry.site, stored().single().let { it.at to it.site })
        }

    @Test fun aFollowerCorrectsOnlyItsOwn() =
        runTest {
            val care = care()
            val wearers = checkNotNull(care.changed())
            writer.value = TreatmentWriter("ana", throughOutbox = true)
            assertFalse(care.mayChange(wearers))
            assertNull(care.edit(wearers, wearers.at, extended.id))
            val own = checkNotNull(care.changed())
            assertTrue(care.mayChange(own))
        }

    /** *Days it lasts* changed while she wears it: the change says so, so the followers count to the same day. */
    @Test fun theDaysOfTheOneSheWearsAreItsEntrys() =
        runTest {
            val care = care()
            val entry = checkNotNull(care.changed(type = blue.id))
            assertTrue(care.lasts(blue.id, 6))
            assertEquals(SiteSet(blue.id, 6), stored().single().site)
            assertEquals(entry.at, stored().single().at)
            // another set's days say nothing about it, and an older change keeps its own
            assertFalse(care.lasts(extended.id, 5))
            care.changed(at = entry.at.plusSeconds(60).also { clock.instant = it }, type = extended.id)
            assertFalse(care.lasts(blue.id, 2))
            assertEquals(setOf(SiteSet(blue.id, 6), SiteSet(extended.id, 7)), stored().map { it.site }.toSet())
        }

    /** Logged before she added a set, or by a follower who knew none: it takes the set once there is one. */
    @Test fun aChangeThatSaysNoSetTakesHersOnceThereIsOne() =
        runTest {
            mine()
            val care = care()
            checkNotNull(care.changed())
            assertEquals(SiteSet(null, null), stored().single().site)
            mine(extended)
            runCurrent()
            assertEquals(SiteSet(extended.id, 7), stored().single().site)
        }

    @Test fun aFollowersPhoneNeverCompletesIt() =
        runTest {
            mine()
            writer.value = TreatmentWriter("ana", throughOutbox = true)
            val care = care()
            checkNotNull(care.changed())
            mine(extended)
            runCurrent()
            assertEquals(SiteSet(null, null), stored().single().site)
        }

    /** Without a list of hers (a follower, or just updated) the sets are the ones the log says, with their days. */
    @Test fun withoutAListTheLogSaysWhichSets() =
        runTest {
            mine()
            repo.upsertIfNewer(TreatmentRecord(old("set3", 3), creator = "wearer", author = "wearer"))
            val care = care()
            assertEquals(SetChoice(listOf(MySet("set3", 3)), "set3"), care.choice.value)
            assertEquals(SiteSet("set3", 3), care.changed()?.site)
        }

    private fun old(
        type: String,
        days: Int,
    ) = clock.now().minusSeconds(86_400).let {
        Treatment("old", TreatmentKind.SiteChange, 0.0, it, modifiedAt = it, origin = TreatmentOrigin.Phone, site = SiteSet(type, days))
    }

    /** Taken off her list while only the pump said she put it in: the change is logged, and its due day stays. */
    @Test fun aSetRemovedWhileWornKeepsItsDays() =
        runTest {
            mine(blue)
            val start = clock.now().minusSeconds(86_400).epochSecond
            pump.value = PumpState(parts = listOf(PumpPart(PartKind.Site, start = start, by = PartBy.Pump)))
            val care = care()
            care.leaves(blue.id)
            assertEquals(start to SiteSet(blue.id, 4), stored().single().let { it.at.epochSecond to it.site })
            mine(extended)
            runCurrent()
            val worn = PumpCard.site(pump.value, clock.now().epochSecond, params.value, PumpCard.siteEntries(stored()))
            assertEquals(blue.id to 4, worn?.type to worn?.lifeDays)
            // said already: once is enough
            care.leaves(blue.id)
            assertEquals(1, stored().size)
        }
}
