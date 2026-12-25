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

/** #392: a follow asked for while a source reads changes it once, when it is allowed, and in no other case. */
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
                step("taken")
                events += "taken:$tell"
                follow.value = (follow.value as FollowState.Following).copy(beside = null)
            },
            resetMonitoring = {
                step("monitoring")
                events += "monitoring"
            },
            startMonitoring = { events += "start" },
            joined = { events += "joined" },
        )

    /** The request as it stands; [same] = said to be the person shown here when it was asked ([shown]). */
    private fun state(
        status: FollowStatus,
        person: Person = Person.Theirs,
        same: Boolean = false,
    ) = FollowState.Following(
        status,
        Profile("Ana", null),
        "0420",
        false,
        null,
        emptyMap(),
        beside = AskedBeside(person.id, shown, same),
    )

    private var shown = ""

    private suspend fun kept() = readings.range(Instant.EPOCH, t0.plusSeconds(3_600)).map { it.mgdl }

    private suspend fun TestScope.reading(spec: SourceSpec) {
        sources.set(spec)
        shown = sources.shown()
        readings.upsert(listOf(Reading(t0, 111, null, SourceId.LibreLinkUp)))
        backgroundScope.launch { asked().run() }
        runCurrent()
    }

    private val change = listOf("monitoring", "joined", "taken:true", "start")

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
            follow.value = state(FollowStatus.Active, Person.Yours, same = true)
            runCurrent()
            assertEquals(SourceSpec(Person.Yours, SourceKind.Sukrara), sources.stored.first())
            assertEquals(listOf(111), kept())
            assertEquals(t0, readings.fence)
        }

    @Test fun `someone else after someone else - the history goes only when it isn't the same one`() =
        runTest {
            reading(SourceSpec(Person.Theirs, SourceKind.LibreLinkUp))
            follow.value = state(FollowStatus.Active, same = true)
            runCurrent()
            assertEquals(listOf(111), kept())

            sources.set(SourceSpec(Person.Theirs, SourceKind.LibreLinkUp))
            shown = sources.shown()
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
                // an answer given in time may still come after the invite's end
                assertEquals("$end", if (end == FollowStatus.Expired) 1 else 0, listening)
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
            cutAt = "before the history"
            follow.value = state(FollowStatus.Active)
            sources.set(SourceSpec(Person.Yours, SourceKind.LibreLinkUp))
            readings.upsert(listOf(Reading(t0, 111, null, SourceId.LibreLinkUp)))
            assertTrue(runCatching { sources.follow(follow.value.let { (it as FollowState.Following).beside!! }) }.exceptionOrNull() is Cut)
            assertEquals(listOf(111), kept())
            backgroundScope.launch { asked().run() }
            runCurrent()
            assertTrue(kept().isEmpty())
            assertEquals(change, events)
        }

    /** The app may end at any step: the old source or the link runs, never none, and the next start ends the change the same way. */
    @Test fun `cut anywhere - one source is there, and the next start makes the same change`() =
        runTest {
            val llu = SourceSpec(Person.Yours, SourceKind.LibreLinkUp)
            for (same in listOf(false, true)) {
                val person = if (same) Person.Yours else Person.Theirs
                val steps = if (same) listOf("fence") else listOf("before the history", "fence", "after the history")
                for (cut in steps + "monitoring" + "taken") {
                    val at = "same=$same, cut at $cut"
                    sources.set(llu)
                    readings.deleteAll()
                    readings.upsert(listOf(Reading(t0, 111, null, SourceId.LibreLinkUp)))
                    readings.fence = null
                    shown = sources.shown()
                    follow.value = state(FollowStatus.Active, person, same)
                    cutAt = cut
                    val first = backgroundScope.launch { runCatching { asked().run() } }
                    runCurrent()
                    assertEquals(at, null, cutAt)
                    val there = sources.stored.first()
                    assertTrue("$at: $there", there == llu || there == SourceSpec(person, SourceKind.Sukrara))
                    first.cancel()
                    // the next start (AppGraph.ready, then the request)
                    events.clear()
                    sources.finish()
                    if (there != llu && !same) assertTrue("$at: the history went before anything reads", kept().isEmpty())
                    val again = backgroundScope.launch { asked().run() }
                    runCurrent()
                    assertEquals(at, SourceSpec(person, SourceKind.Sukrara), sources.stored.first())
                    assertEquals(at, if (same) listOf(111) else emptyList(), kept())
                    assertEquals(at, if (same) t0 else null, readings.fence)
                    assertEquals(at, 1, events.count { it == "taken:true" })
                    assertEquals(at, null, store.data.first().leaving)
                    again.cancel()
                    runCurrent()
                }
            }
        }

    /** Removed right after they allowed it, before the change was finished: still nothing of the person before under their name. */
    @Test fun `cut, then removed - the link is the source and the other history is gone`() =
        runTest {
            sources.set(SourceSpec(Person.Yours, SourceKind.LibreLinkUp))
            readings.upsert(listOf(Reading(t0, 111, null, SourceId.LibreLinkUp)))
            shown = sources.shown()
            cutAt = "before the history"
            runCatching { sources.follow(AskedBeside("theirs", shown, same = false)) }
            follow.value = state(FollowStatus.Revoked)
            backgroundScope.launch { asked().run() }
            runCurrent()
            assertEquals(listOf("taken:false"), events)
            assertTrue(kept().isEmpty())
        }

    @Test fun `the link made the source by the person waits beside nothing`() =
        runTest {
            follow.value = state(FollowStatus.Requested)
            reading(SourceSpec.TheirSukrara)
            assertEquals(listOf("taken:false"), events)
            assertEquals(listOf(111), kept())
        }

    /** #392: the link is the source and its follow is over; another person was asked: their answer changes whose glucose, nothing before. */
    @Test fun `the link already, asked for another person - the history stays until they allow it, and goes then`() =
        runTest {
            for (person in Person.entries) {
                val link = SourceSpec(person, SourceKind.Sukrara)
                follow.value = FollowState.NotFollowing
                events.clear()
                sources.set(link)
                readings.deleteAll()
                readings.upsert(listOf(Reading(t0, 111, null, SourceId.LibreLinkUp)))
                shown = sources.shown()
                val run = backgroundScope.launch { asked().run() }
                for (status in listOf(FollowStatus.Requested, FollowStatus.Expired, FollowStatus.Declined)) {
                    follow.value = state(status)
                    runCurrent()
                    assertEquals("$person $status: the service has the link connected", 0, listening)
                    assertEquals("$person $status", link, sources.stored.first())
                    assertEquals("$person $status", listOf(111), kept())
                    assertTrue("$person $status: $events", events.isEmpty())
                }
                follow.value = state(FollowStatus.Active)
                runCurrent()
                assertEquals(SourceSpec.TheirSukrara, sources.stored.first())
                assertTrue("$person: ${kept()}", kept().isEmpty())
                assertEquals(change, events)
                run.cancel()
                runCurrent()
            }
        }

    @Test fun `the same person, until the source reads another one - that history never stays as theirs`() =
        runTest {
            val changes: List<Pair<String, suspend () -> Unit>> =
                listOf(
                    // LibreLinkUp or a site reads another someone now: AppGraph.anotherPersonRead, AppSources.leavePerson
                    "another person of the account" to { sources.leavePerson(SourceKind.LibreLinkUp) },
                    "yours meanwhile" to {
                        sources.set(SourceSpec(Person.Yours, SourceKind.LibreLinkUp))
                        sources.set(SourceSpec(Person.Theirs, SourceKind.LibreLinkUp))
                    },
                )
            reading(SourceSpec(Person.Theirs, SourceKind.LibreLinkUp))
            for ((name, change) in changes) {
                sources.set(SourceSpec(Person.Theirs, SourceKind.LibreLinkUp))
                shown = sources.shown()
                follow.value = state(FollowStatus.Requested, same = true)
                runCurrent()
                change()
                readings.upsert(listOf(Reading(t0.plusSeconds(300), 222, null, SourceId.LibreLinkUp)))
                follow.value = state(FollowStatus.Active, same = true)
                runCurrent()
                assertEquals(SourceSpec.TheirSukrara, sources.stored.first())
                assertTrue("$name: ${kept()}", kept().isEmpty())
            }
        }

    @Test fun `expired - it goes on listening, allowed in time and heard late is allowed`() =
        runTest {
            reading(SourceSpec(Person.Yours, SourceKind.LibreLinkUp))
            follow.value = state(FollowStatus.Requested)
            runCurrent()
            follow.value = state(FollowStatus.Expired)
            runCurrent()
            assertEquals(1, listening)
            assertTrue(events.isEmpty())
            follow.value = state(FollowStatus.Active)
            runCurrent()
            assertEquals(change, events)
        }

    @Test fun `the change can't be stored - the source goes on with its alerts, and it is tried again`() =
        runTest {
            val llu = SourceSpec(Person.Yours, SourceKind.LibreLinkUp)
            sources.set(llu)
            shown = sources.shown()
            readings.upsert(listOf(Reading(t0, 111, null, SourceId.LibreLinkUp)))
            full = true
            follow.value = state(FollowStatus.Active)
            backgroundScope.launch { runCatching { asked().run() } }
            runCurrent()
            assertEquals(llu, sources.stored.first())
            assertEquals(listOf(111), kept())
            assertTrue("no alert of it was reset: $events", events.isEmpty())
            full = false
            backgroundScope.launch { asked().run() }
            runCurrent()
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
