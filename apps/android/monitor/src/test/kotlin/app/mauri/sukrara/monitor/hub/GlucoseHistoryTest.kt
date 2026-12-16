// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.hub

import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ReadingHistory
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.storage.ReadingsRepository
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemoryReadingsRepository
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.Duration
import java.time.Instant

class GlucoseHistoryTest {
    private val clock = FakeClock()

    private fun reading(t: Instant) = Reading(t, 120, null, SourceId.Libre3)

    /** A reading every 5 min for [days] days up to now. */
    private fun month(days: Long): List<Reading> {
        val now = clock.now()
        return (0 until days * 288).map { i -> reading(now - Duration.ofMinutes(5 * i)) }.reversed()
    }

    @Test fun joinsTheStoredDaysWithTheLiveWindowOnceEach() =
        runTest {
            val store = InMemoryReadingsRepository()
            val all = month(35)
            store.upsert(all)
            val live = all.filter { it.t >= clock.now() - GlucoseHubImpl.WINDOW }
            val history = GlucoseHistory(clock, store, MutableStateFlow(live))
            val days = history.days.first()
            // 31 days back, nothing older, nothing twice, oldest first
            assertTrue(days.first().t >= clock.now() - GlucoseHistory.DAYS)
            assertEquals(days.map { it.t }.distinct(), days.map { it.t })
            assertEquals(days.sortedBy { it.t }, days)
            assertEquals(all.count { it.t >= clock.now() - GlucoseHistory.DAYS }, days.size)
            assertEquals(live.last(), days.last())
        }

    @Test fun storedPartEndsInsideTheLiveWindow() =
        runTest {
            val store = InMemoryReadingsRepository()
            store.upsert(month(3))
            val stored = GlucoseHistory(clock, store, MutableStateFlow(emptyList())).stored.first()
            assertTrue(stored.last().t < clock.now() - GlucoseHistory.SPLIT)
            assertTrue(GlucoseHistory.SPLIT + GlucoseHistory.RELOAD < GlucoseHubImpl.WINDOW)
        }

    @Test fun joinCutsTheStoredPartWhereTheLiveWindowStarts() {
        val now = clock.now()
        val stored = listOf(reading(now - Duration.ofHours(30)), reading(now - Duration.ofHours(23)))
        val live = listOf(reading(now - Duration.ofHours(24)), reading(now - Duration.ofHours(23)), reading(now))
        assertEquals(listOf(stored.first()) + live, ReadingHistory.join(stored, live))
        assertEquals(live, ReadingHistory.join(emptyList(), live))
        assertEquals(stored, ReadingHistory.join(stored, emptyList()))
    }

    /** A phone asleep for hours (uptime stalls, the clock doesn't): the next live update re-reads the stored part. */
    @Test fun reloadsByWallClockOnALiveUpdate() =
        runTest {
            val store = InMemoryReadingsRepository()
            store.upsert(month(3))
            val live = MutableStateFlow(listOf(reading(clock.now())))
            val history = GlucoseHistory(clock, store, live)
            val seen = mutableListOf<List<Reading>>()
            val job = backgroundScope.launch { history.stored.collect { seen += it } }
            testScheduler.runCurrent()
            clock.instant = clock.instant + Duration.ofHours(5)
            store.upsert(listOf(reading(clock.now() - Duration.ofHours(23))))
            live.value = listOf(reading(clock.now()))
            testScheduler.runCurrent()
            assertEquals(2, seen.size)
            assertTrue(seen.last().last().t < clock.now() - GlucoseHistory.SPLIT)
            assertTrue(seen.last().last().t > seen.first().last().t)
            job.cancel()
        }

    /** Import history added older readings: the stored part is read again at once, not at the next hourly reload. */
    @Test fun reloadsAtOnceWhenAnImportAddedReadings() =
        runTest {
            val store = InMemoryReadingsRepository()
            val changes = MutableSharedFlow<Unit>()
            val history = GlucoseHistory(clock, store, MutableStateFlow(emptyList()), changes)
            val seen = mutableListOf<List<Reading>>()
            val job = backgroundScope.launch { history.stored.collect { seen += it } }
            testScheduler.runCurrent()
            assertEquals(listOf(emptyList<Reading>()), seen)
            store.upsert(month(10).filter { it.t < clock.now() - Duration.ofDays(2) })
            changes.emit(Unit)
            testScheduler.runCurrent()
            assertEquals(2, seen.size)
            assertTrue(seen.last().isNotEmpty())
            job.cancel()
        }

    /**
     * Monitoring before the first unlock after a restart (#315): the history is locked then, so the first read finds
     * nothing. It is read again as soon as it opens, not at the next hourly reload (home said the history was gone).
     */
    @Test fun readsTheStoredDaysAsSoonAsTheHistoryOpens() =
        runTest {
            val room = InMemoryReadingsRepository()
            room.upsert(month(40))
            val open = MutableStateFlow(false)
            val locked =
                object : ReadingsRepository by room {
                    override suspend fun range(
                        from: Instant,
                        to: Instant,
                    ) = if (open.value) room.range(from, to) else emptyList()
                }
            val history = GlucoseHistory(clock, locked, MutableStateFlow(listOf(reading(clock.now()))), open = open)
            val seen = mutableListOf<GlucoseHistory.Stored>()
            val job = backgroundScope.launch { history.reads.collect { seen += it } }
            testScheduler.runCurrent()
            assertTrue(seen.last().readings.isEmpty())
            open.value = true
            testScheduler.runCurrent()
            assertEquals(2, seen.size)
            assertTrue(seen.last().readings.isNotEmpty())
            assertTrue(seen.last().older.isNotEmpty())
            job.cancel()
        }

    /** A read that fails (a busy or damaged database) keeps the days already shown and is tried again at the next update. */
    @Test fun aFailedReadKeepsTheDaysAndTriesAgain() =
        runTest {
            val room = InMemoryReadingsRepository()
            room.upsert(month(40))
            var fails = false
            val store =
                object : ReadingsRepository by room {
                    override suspend fun range(
                        from: Instant,
                        to: Instant,
                    ) = if (fails) throw IOException("disk") else room.range(from, to)
                }
            val live = MutableStateFlow(listOf(reading(clock.now())))
            val changes = MutableSharedFlow<Unit>()
            val history = GlucoseHistory(clock, store, live, changes)
            val seen = mutableListOf<GlucoseHistory.Stored>()
            val job = backgroundScope.launch { history.reads.collect { seen += it } }
            testScheduler.runCurrent()
            fails = true
            changes.emit(Unit)
            testScheduler.runCurrent()
            assertTrue(seen.last().readings.isNotEmpty())
            assertTrue(seen.last().older.isNotEmpty())
            fails = false
            room.upsert(listOf(reading(clock.now() - Duration.ofDays(2) + Duration.ofMinutes(1))))
            live.value = listOf(reading(clock.now()), reading(clock.now() + Duration.ofMinutes(1)))
            testScheduler.runCurrent()
            assertEquals(2, seen.size)
            job.cancel()
        }

    /** A change of whose glucose deletes the history: the earlier person's days never stay for the next hourly reload. */
    @Test fun dropsTheDaysAtOnceWhenTheReadingsAreDeleted() =
        runTest {
            val store = InMemoryReadingsRepository()
            store.upsert(month(40))
            val live = MutableStateFlow(listOf(reading(clock.now())))
            val history = GlucoseHistory(clock, store, live)
            val seen = mutableListOf<GlucoseHistory.Stored>()
            val job = backgroundScope.launch { history.reads.collect { seen += it } }
            testScheduler.runCurrent()
            assertTrue(seen.last().readings.isNotEmpty())
            store.deleteAll()
            live.value = emptyList()
            testScheduler.runCurrent()
            assertTrue(seen.last().readings.isEmpty() && seen.last().older.isEmpty())
            job.cancel()
        }
}
