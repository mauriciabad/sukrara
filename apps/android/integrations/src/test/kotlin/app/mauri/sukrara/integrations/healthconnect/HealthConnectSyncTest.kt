// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.healthconnect

import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemoryReadingsRepository
import app.mauri.sukrara.core.testing.InMemorySettingsRepository
import app.mauri.sukrara.core.testing.InMemoryStateStore
import app.mauri.sukrara.core.testing.SentLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.IOException
import java.time.Duration
import java.time.Instant

/** What goes into Health Connect, that nothing goes twice, and that every failure becomes a state. */
class HealthConnectSyncTest {
    /** Every line logged here could go in a report (#312). */
    @get:Rule
    val sentLog = SentLog()

    private val now = Instant.parse("2026-10-28T12:00:30Z")
    private val clock = FakeClock(now)
    private val readings = InMemoryReadingsRepository()
    private val stored = InMemoryStateStore(HcState())

    /** The phone has no room left: the state can't be saved. */
    private var full = false
    private val store =
        object : StateStore<HcState> by stored {
            override suspend fun update(transform: (HcState) -> HcState) {
                if (full) throw IOException("disk full")
                stored.update(transform)
            }
        }
    private val role = MutableStateFlow<SourceSpec?>(SourceSpec.YourSensor)
    private val health = FakeHealth()
    private val settings = InMemorySettingsRepository()
    private val sync = sync()

    private fun sync() =
        HealthConnectSync(settings, store, readings, role, health, clock, Dispatchers.Unconfined) { SentLog.line(it) }

    private fun r(
        minAgo: Long,
        mgdl: Int = 100,
        source: SourceId = SourceId.Libre3,
    ) = Reading(now - Duration.ofMinutes(minAgo), mgdl, null, source)

    @Test fun `only this phone's own sensor, never LO HI or the future, one per minute`() {
        val list =
            listOf(
                r(5),
                r(4, source = SourceId.Relay),
                r(3, source = SourceId.Nearby),
                r(2, mgdl = 39),
                r(1, mgdl = 401),
                r(6, source = SourceId.Juggluco),
                Reading(now - Duration.ofSeconds(10), 130, null, SourceId.Libre3),
                r(-5),
            )
        val q = HealthConnectSync.qualifying(list, now)
        assertEquals(listOf(now - Duration.ofMinutes(6), now - Duration.ofMinutes(5), now - Duration.ofSeconds(10)), q.map { it.t })
        // 12:00:30 and 12:00:20 share a minute: the newest one stands for it
        assertEquals(130, q.last().mgdl)
        assertEquals("sukrara-glucose-${(now - Duration.ofMinutes(5)).epochSecond / 60}", q[1].clientId)
        assertEquals("Abbott" to "FreeStyle Libre 3", q[1].manufacturer to q[1].model)
        assertEquals(null to "Juggluco", HealthConnectSync.device(SourceId.Juggluco))
        assertTrue(HealthConnectSync.device(SourceId.DexcomG7).second!!.contains("untested"))
    }

    @Test fun `the history goes in once, then only new minutes and backfilled gaps`() =
        runBlocking {
            readings.upsert((10L downTo 1L).filter { it != 5L }.map { r(it) })
            sync.setOn(true)
            sync.pass()
            assertEquals(9, health.written.size)
            sync.pass()
            assertEquals(9, health.written.size)
            // a reconnect fills minute 5 and a new reading arrives
            readings.upsert(listOf(r(5), r(0)))
            sync.pass()
            assertEquals(11, health.written.size)
            assertEquals(
                setOf(r(5).t, r(0).t),
                health.written
                    .takeLast(2)
                    .map { it.t }
                    .toSet(),
            )
            val st = store.data.first()
            assertEquals(1, st.written.size)
            assertTrue(sync.status.first() is HcStatus.Written)
        }

    /** #402: a pass waits a moment for a backfill to settle, and the person may change in it. */
    @Test fun `a pass that waited writes nothing once another person's glucose shows`() =
        runBlocking {
            readings.upsert(listOf(r(5, source = SourceId.Juggluco)))
            sync.setOn(true)
            for (other in listOf(SourceSpec(Person.Theirs, SourceKind.PhoneApp), null)) {
                role.value = other
                sync.pass()
                assertEquals(0, health.written.size)
            }
            role.value = SourceSpec.YourSensor
            sync.pass()
            assertEquals(1, health.written.size)
        }

    @Test fun `a reading corrected under its time goes in again as a newer version of its record`() =
        runBlocking {
            readings.upsert(listOf(r(5), r(1, mgdl = 72)))
            sync.setOn(true)
            sync.pass()
            readings.upsert(listOf(r(1, mgdl = 52)))
            sync.pass()
            sync.pass()
            assertEquals(listOf(100, 72, 52), health.written.map { it.mgdl })
            assertEquals(health.written[1].clientId, health.written[2].clientId)
            assertEquals(52, health.shows(r(1)))
            // #324: a second correction is newer than the first, or Health Connect keeps the first
            readings.upsert(listOf(r(1, mgdl = 61)))
            sync.pass()
            assertEquals(61, health.shows(r(1)))
        }

    /** #324: the correction stays to be written when Health Connect refuses it, also while backing off and after a restart. */
    @Test fun `a correction that fails is written later`() =
        runBlocking {
            readings.upsert(listOf(r(5), r(2, mgdl = 90), r(1, mgdl = 72)))
            sync.setOn(true)
            sync.pass()
            readings.upsert(listOf(r(1, mgdl = 52)))
            health.fail = HealthWriteException(HealthConnectSync.ERROR_RATE_LIMIT)
            sync.pass()
            assertEquals(72, health.shows(r(1)))
            // another one, corrected while nothing may be written
            readings.upsert(listOf(r(2, mgdl = 80)))
            sync.pass()
            health.fail = null
            clock.advance(Duration.ofMinutes(16))
            // the app was closed meanwhile: only what is stored is known
            sync().pass()
            assertEquals(listOf(100, 80, 52), listOf(r(5), r(2), r(1)).map { health.shows(it) })
            assertEquals("the rest isn't written again", 5, health.written.size)
        }

    /** #324: the clock was an hour ahead and is set right, the app starts again, the switch goes off and on: still higher. */
    @Test fun `a correction after the clock went back is still a newer version`() =
        runBlocking {
            readings.upsert(listOf(r(90, mgdl = 72)))
            sync.setOn(true)
            sync.pass()
            clock.advance(Duration.ofHours(-1))
            val again = sync()
            again.pass()
            readings.upsert(listOf(r(90, mgdl = 52)))
            again.pass()
            assertEquals(52, health.shows(r(90)))
            readings.upsert(listOf(r(90, mgdl = 61)))
            sync.setOn(false)
            sync.setOn(true)
            sync().pass()
            assertEquals(61, health.shows(r(90)))
        }

    /** #324: Health Connect refuses for two days: the correction still goes in, and then only the last day is looked at. */
    @Test fun `a correction refused for days is still written`() =
        runBlocking {
            readings.upsert(listOf(r(1, mgdl = 72)))
            sync.setOn(true)
            sync.pass()
            readings.upsert(listOf(r(1, mgdl = 52)))
            health.fail = HealthWriteException(HealthConnectSync.ERROR_RATE_LIMIT)
            sync.pass()
            clock.advance(Duration.ofDays(2))
            sync.pass()
            health.fail = null
            clock.advance(Duration.ofHours(5))
            sync().pass()
            assertEquals(52, health.shows(r(1)))
            assertTrue(store.data.first().backfillDone)
        }

    /** #324: the phone has no room to note it either: written as soon as it has. */
    @Test fun `a correction outlives a full phone`() =
        runBlocking {
            readings.upsert(listOf(r(1, mgdl = 72)))
            sync.setOn(true)
            sync.pass()
            readings.upsert(listOf(r(1, mgdl = 52)))
            full = true
            sync.pass()
            full = false
            sync.pass()
            assertEquals(52, health.shows(r(1)))
        }

    @Test fun `a history copy cut short by a rate limit is finished later, not forgotten`() =
        runBlocking {
            // three weeks back: more than the one-day recheck window, more than one batch
            readings.upsert((1L..1_200L).map { r(it * 25) })
            sync.setOn(true)
            health.failAfter = 1
            sync.pass()
            assertEquals(HealthConnectSync.BATCH, health.written.size)
            health.failAfter = null
            clock.advance(Duration.ofMinutes(16))
            sync.pass()
            assertEquals(
                1_200,
                health.written
                    .map { it.clientId }
                    .toSet()
                    .size,
            )
            assertTrue(store.data.first().backfillDone)
        }

    @Test fun `a rate limit backs off and shows, then clears`() =
        runBlocking {
            readings.upsert(listOf(r(1)))
            sync.setOn(true)
            health.fail = HealthWriteException(HealthConnectSync.ERROR_RATE_LIMIT)
            sync.pass()
            val failed = sync.status.first()
            assertTrue(failed is HcStatus.Failed && failed.code == HealthConnectSync.ERROR_RATE_LIMIT)
            health.fail = null
            clock.advance(Duration.ofMinutes(10))
            sync.pass()
            assertEquals(0, health.written.size)
            clock.advance(Duration.ofMinutes(6))
            sync.pass()
            assertEquals(1, health.written.size)
            assertTrue(sync.status.first() is HcStatus.Written)
        }

    @Test fun `revoked permission or a crash in Health Connect never escapes`() =
        runBlocking {
            readings.upsert(listOf(r(1)))
            sync.setOn(true)
            health.fail = SecurityException("revoked")
            sync.pass()
            assertEquals(HcStatus.NeedsPermission, sync.status.first())
            health.fail = IllegalStateException("boom")
            sync.recheck()
            sync.pass()
            assertTrue(sync.status.first() is HcStatus.Failed)
            health.granted = false
            sync.recheck()
            assertEquals(HcStatus.NeedsPermission, sync.status.first())
        }

    /** #324: a new reading Health Connect refuses for longer than the last day it looks at goes in. */
    @Test fun `a new reading refused for days goes in`() =
        runBlocking {
            readings.upsert(listOf(r(3 * 24 * 60)))
            sync.setOn(true)
            sync.pass()
            assertEquals(1, health.written.size)

            val refused = r(2 * 24 * 60, mgdl = 61)
            readings.upsert(listOf(refused))
            health.fail = IllegalStateException("boom")
            // a pass while it was new: what it looks at then is the last day only
            store.update { it.copy(backfillDone = true) }
            readings.upsert(listOf(r(1, mgdl = 72)))
            sync.pass()
            assertEquals(false, store.data.first().backfillDone)
            health.fail = null
            store.update { it.copy(retryAtMs = 0) }
            sync.pass()
            assertEquals(61, health.shows(refused))
            assertEquals(72, health.shows(r(1)))
            assertEquals(true, store.data.first().backfillDone)
        }

    /**
     * #324: the permission is taken away in Health Connect, where no pass sees it, and given back there more than a day later,
     * the app started in between or not: what came meanwhile goes in.
     */
    @Test fun `readings from days without the permission go in once it is back`() =
        runBlocking {
            for (restarted in listOf(false, true)) {
                readings.upsert(listOf(r(3 * 24 * 60)))
                var app = sync()
                app.setOn(true)
                app.pass()
                assertEquals(true, store.data.first().backfillDone)
                var running = CoroutineScope(Dispatchers.Default)
                if (!restarted) app.start(running)

                health.granted = false
                if (restarted) app.start(running) else app.recheck()
                withTimeout(5_000) { stored.data.first { !it.backfillDone } }
                val meanwhile = r(if (restarted) 47L * 60 else 48L * 60, mgdl = 61)
                readings.upsert(listOf(meanwhile, r(1, mgdl = 72)))
                if (restarted) {
                    running.cancel()
                    running = CoroutineScope(Dispatchers.Default)
                    app = sync()
                }

                health.granted = true
                if (restarted) app.start(running) else app.recheck()
                withTimeout(10_000) { stored.data.first { it.backfillDone } }
                running.cancel()
                assertEquals("restarted=$restarted", 61, health.shows(meanwhile))
            }
        }

    @Test fun `a follower's phone writes nothing and says so`() =
        runBlocking {
            role.value = SourceSpec.TheirSukrara
            assertEquals(HcStatus.Follower, sync.status.first())
            health.available = false
            role.value = SourceSpec.YourSensor
            assertEquals(HcStatus.Unavailable, sync.status.first())
        }

    @Test fun `minute runs merge and forget what is older than the backfill`() {
        val runs = MinuteRuns.add(emptyList(), listOf(1, 2, 3, 7, 8), keepFrom = 0)
        assertEquals(listOf(listOf(1L, 3L), listOf(7L, 8L)), runs)
        assertEquals(listOf(listOf(1L, 8L)), MinuteRuns.add(runs, listOf(4, 5, 6), keepFrom = 0))
        assertEquals(listOf(listOf(2L, 3L), listOf(7L, 8L)), MinuteRuns.add(runs, emptyList(), keepFrom = 2))
        assertTrue(MinuteRuns.contains(runs, 2))
        assertTrue(!MinuteRuns.contains(runs, 5))
        assertEquals(listOf(listOf(1L, 1L), listOf(3L, 3L), listOf(8L, 8L)), MinuteRuns.without(runs, listOf(2, 7, 20)))
    }

    private class FakeHealth : HealthStore {
        var available = true
        var granted = true
        var fail: Exception? = null

        /** Fails with a rate limit after this many inserts. */
        var failAfter: Int? = null
        private var inserts = 0
        val written = ArrayList<HcGlucose>()

        /** What it holds: a record it has changes only with a higher version (developer.android.com, "Sync data"). */
        private val held = HashMap<String, HcGlucose>()

        fun shows(r: Reading): Int? = held[HealthConnectSync.clientId(r.t)]?.mgdl

        override fun available() = available

        override fun granted() = granted

        override suspend fun insert(records: List<HcGlucose>) {
            fail?.let { throw it }
            failAfter?.let { if (inserts >= it) throw HealthWriteException(HealthConnectSync.ERROR_RATE_LIMIT) }
            inserts++
            written += records
            for (g in records) if (g.version > (held[g.clientId]?.version ?: -1)) held[g.clientId] = g
        }
    }
}
