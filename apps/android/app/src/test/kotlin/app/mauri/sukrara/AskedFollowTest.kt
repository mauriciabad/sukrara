// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import app.mauri.sukrara.core.model.Link
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.core.testing.InMemoryReadingsRepository
import app.mauri.sukrara.core.testing.InMemoryStateStore
import app.mauri.sukrara.core.testing.InMemoryTreatmentsRepository
import app.mauri.sukrara.feature.sharing.FollowAnswer
import app.mauri.sukrara.feature.sharing.Followed
import app.mauri.sukrara.feature.sharing.HistoryAnswer
import app.mauri.sukrara.feature.sharing.asked
import app.mauri.sukrara.protocol.event.Profile
import app.mauri.sukrara.protocol.follow.FollowStatus
import app.mauri.sukrara.share.follower.AskedBeside
import app.mauri.sukrara.share.follower.FollowState
import app.mauri.sukrara.share.follower.PairingCheck
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** #392: a follow asked for while a source reads changes it once, on *Follow*, and no answer does anything by itself. */
class AskedFollowTest {
    private val t0 = Instant.parse("2026-01-15T12:00:00Z")

    /** The phone has no room left: the source can't be written. */
    private var full = false
    private val file = InMemoryStateStore(SourceRecord())
    private val store =
        SourceStore(
            object : StateStore<SourceRecord> by file {
                override suspend fun update(transform: (SourceRecord) -> SourceRecord) {
                    if (full) throw java.io.IOException("disk full")
                    file.update(transform)
                }
            },
            InMemoryStateStore(SourceRecord()),
        )
    private val readings = InMemoryReadingsRepository()
    private val events = mutableListOf<String>()
    private val sources =
        AppSources(
            store,
            store.data.map { it.spec },
            readings,
            InMemoryTreatmentsRepository(),
            leaving = { step("before the history") },
            left = { step("after the history") },
            setFence = {
                step("fence")
                readings.fence = it
            },
        )
    private val follow = MutableStateFlow<FollowState>(FollowState.NotFollowing)
    private var listening = 0

    /** Android ends the app at this step (once). */
    private var cutAt: String? = null

    private fun step(name: String) {
        if (name != cutAt) return
        cutAt = null
        throw Cut()
    }

    private class Cut : Exception()

    /** A relay was read just now. */
    private var online = true
    private val asked =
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
            upToDate = { online },
            // `FollowerEngine.take`
            take = { cut, change ->
                val f = follow.value as? FollowState.Following
                if (f?.beside == null || (!cut && f.status != FollowStatus.Active)) {
                    null
                } else {
                    val done = change(f.beside!!)
                    step("taken")
                    if (done) follow.value = (follow.value as FollowState.Following).copy(beside = null)
                    done
                }
            },
            resetMonitoring = {
                step("monitoring")
                events += "monitoring"
            },
            startMonitoring = { events += "start" },
            joined = { events += "joined" },
        )

    private fun state(
        status: FollowStatus,
        person: Person = Person.Theirs,
    ) = FollowState.Following(
        status,
        Profile("Ana", null),
        "0420",
        false,
        null,
        emptyMap(),
        beside = AskedBeside(person.id, request),
    )

    private var request = "request"

    private suspend fun kept() = readings.range(Instant.EPOCH, t0.plusSeconds(3_600)).map { it.mgdl }

    private suspend fun TestScope.reading(spec: SourceSpec) {
        sources.set(spec)
        readings.deleteAll()
        readings.upsert(listOf(Reading(t0, 111, null, SourceId.LibreLinkUp)))
        backgroundScope.launch { asked.run() }
        runCurrent()
    }

    private suspend fun follow(
        history: HistoryAnswer,
        person: Person = Person.Theirs,
        of: String? = null,
    ) = asked.follow(FollowAnswer(person, history, of ?: sources.shown()))

    private val change = listOf("monitoring", "joined", "start")
    private val llu = SourceSpec(Person.Yours, SourceKind.LibreLinkUp)

    @Test fun `no answer changes anything - the source and its history go on, and it is listened for while it can still change`() =
        runTest {
            for (spec in listOf(llu, SourceSpec(Person.Theirs, SourceKind.Nightscout), SourceSpec.YourSensor)) {
                reading(spec)
                for (status in FollowStatus.entries) {
                    follow.value = state(status)
                    runCurrent()
                    val listens = status !in setOf(FollowStatus.Declined, FollowStatus.InviteUsed, FollowStatus.Revoked)
                    assertEquals("$spec $status", if (listens) 1 else 0, minOf(listening, 1))
                    assertEquals("$spec $status", spec, sources.stored.first())
                    assertEquals("$spec $status", listOf(111), kept())
                }
                follow.value = FollowState.NotFollowing
                runCurrent()
                assertEquals(0, listening)
                assertTrue("$spec: $events", events.isEmpty())
            }
        }

    @Test fun `Follow, and the history goes - it changes once`() =
        runTest {
            reading(llu)
            follow.value = state(FollowStatus.Active)
            runCurrent()
            assertEquals(Followed.Done, follow(HistoryAnswer.Delete))
            runCurrent()
            assertEquals(0, listening)
            assertEquals(SourceSpec.TheirSukrara, sources.stored.first())
            assertTrue(kept().isEmpty())
            assertEquals(change, events)
            assertEquals("no request is left to take", Followed.NotAllowed, follow(HistoryAnswer.Delete))
            assertEquals(change, events)
        }

    @Test fun `Follow, the same person - the history stays, fenced`() =
        runTest {
            for (person in Person.entries) {
                reading(SourceSpec(person, SourceKind.LibreLinkUp))
                follow.value = state(FollowStatus.Active, person)
                assertEquals(Followed.Done, follow(HistoryAnswer.Same, person))
                assertEquals(SourceSpec(person, SourceKind.Sukrara), sources.stored.first())
                assertEquals(listOf(111), kept())
                assertEquals(t0, readings.fence)
            }
        }

    /** Finding 1: the answer was about somebody else than who shows by the time it is carried out. */
    @Test fun `an answer about another person, or none where a history came since, changes nothing`() =
        runTest {
            reading(SourceSpec(Person.Theirs, SourceKind.LibreLinkUp))
            follow.value = state(FollowStatus.Active)
            val child = sources.shown()
            sources.set(SourceSpec.YourSensor)
            readings.upsert(listOf(Reading(t0, 222, null, SourceId.Libre3)))
            for (history in listOf(HistoryAnswer.Same, HistoryAnswer.Delete)) {
                assertEquals(Followed.AskAgain, follow(history, of = child))
            }
            assertEquals(Followed.AskAgain, follow(HistoryAnswer.None))
            assertEquals(SourceSpec.YourSensor, sources.stored.first())
            assertEquals(listOf(222), kept())
            assertTrue("$events", events.isEmpty())
        }

    @Test fun `taken back before the tap, or nobody in reach - nothing changes`() =
        runTest {
            reading(llu)
            follow.value = state(FollowStatus.Revoked)
            assertEquals(Followed.NotAllowed, follow(HistoryAnswer.Delete))
            follow.value = state(FollowStatus.Active)
            online = false
            assertEquals(Followed.Offline, follow(HistoryAnswer.Delete))
            assertEquals(llu, sources.stored.first())
            assertEquals(listOf(111), kept())
            assertTrue("$events", events.isEmpty())
        }

    /** The app may end at any step: the old source or the link runs, never none, and the next start ends the change the same way. */
    @Test fun `cut anywhere - one source is there, and a change that was made is finished at the next start`() =
        runTest {
            for (same in listOf(false, true)) {
                val person = if (same) Person.Yours else Person.Theirs
                val steps = if (same) listOf("fence") else listOf("before the history", "fence", "after the history")
                for (cut in steps + "monitoring" + "taken") {
                    val at = "same=$same, cut at $cut"
                    follow.value = FollowState.NotFollowing
                    sources.set(llu)
                    readings.deleteAll()
                    readings.upsert(listOf(Reading(t0, 111, null, SourceId.LibreLinkUp)))
                    readings.fence = null
                    request = at
                    follow.value = state(FollowStatus.Active, person)
                    cutAt = cut
                    val answer = if (same) HistoryAnswer.Same else HistoryAnswer.Delete
                    assertTrue(at, runCatching { follow(answer, person) }.exceptionOrNull() is Cut)
                    val there = sources.stored.first()
                    assertTrue("$at: $there", there == llu || there == SourceSpec(person, SourceKind.Sukrara))
                    // the next start (AppGraph.ready, then the request)
                    events.clear()
                    sources.finish()
                    if (there != llu && !same) assertTrue("$at: the history went before anything reads", kept().isEmpty())
                    val again = backgroundScope.launch { asked.run() }
                    runCurrent()
                    if (there == llu) {
                        assertEquals("$at: still offered", FollowStatus.Active, (follow.value as FollowState.Following).status)
                        assertEquals(at, listOf(111), kept())
                        assertEquals(at, Followed.Done, follow(answer, person))
                    }
                    assertEquals(at, SourceSpec(person, SourceKind.Sukrara), sources.stored.first())
                    assertEquals(at, if (same) listOf(111) else emptyList(), kept())
                    assertEquals(at, if (same) t0 else null, readings.fence)
                    assertEquals(at, change, events)
                    assertEquals(at, null, store.data.first().leaving)
                    assertEquals(at, null, (follow.value as FollowState.Following).beside)
                    again.cancel()
                    runCurrent()
                }
            }
        }

    /** Removed right after *Follow*, before the change was finished: still nothing of the person before under their name. */
    @Test fun `cut, then removed - the link is the source and the other history is gone`() =
        runTest {
            sources.set(llu)
            readings.upsert(listOf(Reading(t0, 111, null, SourceId.LibreLinkUp)))
            follow.value = state(FollowStatus.Active)
            cutAt = "before the history"
            runCatching { follow(HistoryAnswer.Delete) }
            follow.value = state(FollowStatus.Revoked)
            backgroundScope.launch { asked.run() }
            runCurrent()
            assertEquals(null, (follow.value as FollowState.Following).beside)
            assertTrue(kept().isEmpty())
        }

    /** #392: the link is the source and its follow is over; another person was asked. */
    @Test fun `the link already, asked for another person - the history stays until Follow`() =
        runTest {
            for (person in Person.entries) {
                val link = SourceSpec(person, SourceKind.Sukrara)
                request = "request to follow after $person"
                reading(link)
                for (status in FollowStatus.entries) {
                    follow.value = state(status)
                    runCurrent()
                    assertEquals("$person $status: the service has the link connected", 0, listening)
                    assertEquals("$person $status", link, sources.stored.first())
                    assertEquals("$person $status", listOf(111), kept())
                    assertTrue("$person $status: $events", events.isEmpty())
                }
                follow.value = state(FollowStatus.Active)
                assertEquals(Followed.Done, follow(HistoryAnswer.Delete))
                assertEquals(SourceSpec.TheirSukrara, sources.stored.first())
                assertTrue("$person: ${kept()}", kept().isEmpty())
                assertEquals(change, events)
                events.clear()
                follow.value = FollowState.NotFollowing
                runCurrent()
            }
        }

    @Test fun `the change can't be stored - the source goes on with its alerts, and the offer stays`() =
        runTest {
            reading(llu)
            follow.value = state(FollowStatus.Active)
            full = true
            assertTrue(runCatching { follow(HistoryAnswer.Delete) }.isFailure)
            assertEquals(llu, sources.stored.first())
            assertEquals(listOf(111), kept())
            assertTrue("no alert of it was reset: $events", events.isEmpty())
            full = false
            assertEquals(Followed.Done, follow(HistoryAnswer.Delete))
            assertEquals(change, events)
        }

    @Test fun `their code came nearby - it is this person who is waited for`() {
        val compare = state(FollowStatus.Requested).copy(pairing = PairingCheck("123456", confirmed = false))
        assertNotEquals(Link.Answer.None, compare.asked!!.answer)
        // no code yet, or compared already: the other person's turn
        assertEquals(Link.Answer.None, compare.copy(pairing = PairingCheck(null, false)).asked!!.answer)
        assertEquals(Link.Answer.None, compare.copy(pairing = PairingCheck("123456", true)).asked!!.answer)
    }
}
