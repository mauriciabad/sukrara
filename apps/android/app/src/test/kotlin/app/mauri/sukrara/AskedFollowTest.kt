// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.testing.InMemoryReadingsRepository
import app.mauri.sukrara.core.testing.InMemoryStateStore
import app.mauri.sukrara.core.testing.InMemoryTreatmentsRepository
import app.mauri.sukrara.protocol.event.Profile
import app.mauri.sukrara.protocol.follow.FollowStatus
import app.mauri.sukrara.share.follower.AskedBeside
import app.mauri.sukrara.share.follower.FollowState
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** #392: a follow asked for while a source reads changes it once, when it is allowed, and in no other case. */
class AskedFollowTest {
    private val t0 = Instant.parse("2026-01-15T12:00:00Z")
    private val store = SourceStore(InMemoryStateStore(SourceRecord()), InMemoryStateStore(SourceRecord()))
    private val readings = InMemoryReadingsRepository()
    private val events = mutableListOf<String>()
    private val sources =
        AppSources(store, store.data.map { it.spec }, readings, InMemoryTreatmentsRepository(), setFence = { readings.fence = it })
    private val follow = MutableStateFlow<FollowState>(FollowState.NotFollowing)
    private var listening = 0

    private fun asked() =
        AskedFollow(
            follow = follow,
            sources = sources,
            listen = {
                listening++
                try {
                    awaitCancellation()
                } finally {
                    listening--
                }
            },
            taken = { tell ->
                events += "taken:$tell"
                follow.value = (follow.value as FollowState.Following).copy(beside = null)
            },
            resetAlerts = { events += "alerts" },
            resetMonitoring = { events += "monitoring" },
            startMonitoring = { events += "start" },
            joined = { events += "joined" },
        )

    private fun state(
        status: FollowStatus,
        person: Person = Person.Theirs,
        another: Boolean = true,
    ) = FollowState.Following(status, Profile("Ana", null), "0420", false, null, emptyMap(), beside = AskedBeside(person.id, another))

    private suspend fun kept() = readings.range(Instant.EPOCH, t0.plusSeconds(3_600)).map { it.mgdl }

    private suspend fun TestScope.reading(spec: SourceSpec) {
        sources.set(spec)
        readings.upsert(listOf(Reading(t0, 111, null, SourceId.LibreLinkUp)))
        backgroundScope.launch { asked().run() }
        runCurrent()
    }

    private val change = listOf("alerts", "monitoring", "joined", "taken:true", "start")

    @Test fun `no answer - the source goes on and the answer is listened for`() =
        runTest {
            val llu = SourceSpec(Person.Yours, SourceKind.LibreLinkUp)
            reading(llu)
            follow.value = state(FollowStatus.New)
            runCurrent()
            follow.value = state(FollowStatus.Requested)
            runCurrent()
            assertEquals(1, listening)
            assertEquals(llu, sources.stored.first())
            assertEquals(listOf(111), kept())
            assertTrue(events.isEmpty())
        }

    @Test fun `allowed - it changes once, the other person's history with it`() =
        runTest {
            reading(SourceSpec(Person.Yours, SourceKind.LibreLinkUp))
            follow.value = state(FollowStatus.Requested)
            runCurrent()
            follow.value = state(FollowStatus.Active)
            runCurrent()
            assertEquals(0, listening)
            assertEquals(SourceSpec.TheirSukrara, sources.stored.first())
            assertTrue(kept().isEmpty())
            assertEquals(change, events)
            // what the link says from here on is no change
            follow.value = (follow.value as FollowState.Following).copy(lastHeardAt = t0)
            runCurrent()
            assertEquals(change, events)
        }

    @Test fun `allowed by your own other phone - the history stays, fenced`() =
        runTest {
            reading(SourceSpec(Person.Yours, SourceKind.LibreLinkUp))
            follow.value = state(FollowStatus.Active, Person.Yours, another = false)
            runCurrent()
            assertEquals(SourceSpec(Person.Yours, SourceKind.Sukrara), sources.stored.first())
            assertEquals(listOf(111), kept())
            assertEquals(t0, readings.fence)
        }

    @Test fun `someone else after someone else - the history goes only when it isn't the same one`() =
        runTest {
            reading(SourceSpec(Person.Theirs, SourceKind.LibreLinkUp))
            follow.value = state(FollowStatus.Active, another = false)
            runCurrent()
            assertEquals(listOf(111), kept())

            sources.set(SourceSpec(Person.Theirs, SourceKind.LibreLinkUp))
            follow.value = state(FollowStatus.Active)
            runCurrent()
            assertTrue(kept().isEmpty())
        }

    @Test fun `declined, used, expired or cancelled - nothing changed`() =
        runTest {
            val site = SourceSpec(Person.Yours, SourceKind.Nightscout)
            reading(site)
            for (end in listOf(FollowStatus.Declined, FollowStatus.InviteUsed, FollowStatus.Expired, FollowStatus.Revoked)) {
                follow.value = state(FollowStatus.Requested)
                runCurrent()
                follow.value = state(end)
                runCurrent()
                assertEquals("$end", 0, listening)
            }
            follow.value = state(FollowStatus.Requested)
            runCurrent()
            follow.value = FollowState.NotFollowing
            runCurrent()
            assertEquals(0, listening)
            assertEquals(site, sources.stored.first())
            assertEquals(listOf(111), kept())
            assertTrue(events.isEmpty())
        }

    @Test fun `a restart after the source was stored finishes the change before anything of theirs is read`() =
        runTest {
            // cut between the source's write and the history's delete: the request still says it isn't taken
            follow.value = state(FollowStatus.Active)
            reading(SourceSpec.TheirSukrara)
            assertTrue(kept().isEmpty())
            assertEquals(change, events)
        }

    @Test fun `the link made the source by the person waits beside nothing`() =
        runTest {
            follow.value = state(FollowStatus.Requested)
            reading(SourceSpec.TheirSukrara)
            assertEquals(listOf("taken:false"), events)
            assertEquals(listOf(111), kept())
        }
}
