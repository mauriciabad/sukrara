// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.SourceRecord
import app.mauri.sukrara.core.data.DataModule
import app.mauri.sukrara.core.data.Retention
import app.mauri.sukrara.core.data.db.SukraraDatabase
import app.mauri.sukrara.core.model.DefaultDispatchers
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.SystemClock
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.storage.TreatmentDelivery
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.share.transport.RelayAccess
import java.io.File
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The process ends in the middle of *Stop following*: on damage that it is the first to meet, or with the PC. The next start does the rest. */
class LeavingGoesOnTest {
    @get:Rule val folder = TemporaryFolder()

    /** A new one with each start, as the disk was then: two of one process never share a file. */
    private lateinit var dir: File
    private val history get() = File(dir, "histories/1")
    private val then: Instant = Instant.ofEpochSecond(Instant.now().epochSecond / 60 * 60 - 600)

    private fun entry(id: String) = Treatment(id, TreatmentKind.Carbs, 20.0, then, modifiedAt = then, origin = TreatmentOrigin.Phone)

    private fun opened(block: suspend (DataModule, Histories) -> Unit) =
        runBlocking {
            val storage = DesktopStorage(dir) { error(it) }
            val data = DataModule(storage, "test", DefaultDispatchers, SystemClock, Retention(), DesktopSecretBox(File(dir, "keys"), KeyLock.None)) { true }

            fun index(name: String) = data.typedStore(name, HistoryIndex.serializer(), HistoryIndex(), HistoryIndex())
            val people = Histories(index("histories"), index("histories-backup"), storage, SystemClock)
            people.open()
            block(data, people)
            data.database.close()
            again()
        }

    @Before fun first() {
        dir = folder.newFolder()
    }

    private fun again() {
        dir = folder.newFolder().also { dir.copyRecursively(it, overwrite = true) }
    }

    /** What a process leaves that ended once nobody was followed any more: the link is gone, and nothing else is done. */
    private fun cut(
        keep: Boolean,
        mixed: Boolean = false,
    ) = opened { data, people ->
        data.readings.upsert(listOf(Reading(then, 100, null, SourceId.Relay)))
        data.treatments.replace(TreatmentRecord(entry("theirs"), creator = "aa", author = "aa", via = "wss://a", receivedAt = then))
        data.treatments.replace(TreatmentRecord(entry("unsent"), creator = "bb", author = "bb", delivery = TreatmentDelivery.Pending))
        data.treatments.replace(TreatmentRecord(entry("before")))
        data.typedStore("source", SourceRecord.serializer(), SourceRecord(), SourceRecord()).update { it.with(SourceSpec.TheirSukrara) }
        people.update { i ->
            i.with(i.current.copy(people = setOf("${SourceKind.Sukrara.id}:aa"), kind = SourceKind.Sukrara.id, at = then.epochSecond))
                .copy(follow = AskedFollow(history = i.now, done = true, mixed = mixed))
        }
        people.leaves(keep)
    }

    private fun LogicHere.log() =
        runBlocking { logic.data.treatments.changedSince(Instant.EPOCH) }.associate { it.treatment.id to listOf(it.creator, it.via, it.delivery.name) }

    private fun LogicHere.theirReadings() = runBlocking { logic.data.readings.range(Instant.EPOCH, Instant.now()) }.size

    private fun LogicHere.leaving() = runBlocking { logic.people.now() }.let { it.current.leaving to it.follow }

    private fun start(relays: RelayAccess = RelayAccess.Off, block: (LogicHere) -> Unit): Unit =
        FakeLibreLinkUp().use { llu -> FakeEasyView().use { ev -> LogicHere(dir, llu, ev, relays).use(block) } }.also { again() }

    private val kept =
        mapOf(
            "theirs" to listOf("aa", TreatmentRecord.FROM_LINK, "Local"),
            "unsent" to listOf(null, null, "Local"),
            "before" to listOf(null, null, "Local"),
        )

    /** *Keep it*, ended by the damage: the copy's rows come back as what stays of a link that was left. */
    @Test fun whatIsKeptOutOfTheDamagedHistory() {
        cut(keep = true)
        File(history, "damaged-${SukraraDatabase.FILE}").createNewFile()
        start { p ->
            assertEquals("done before anything is read", null to null, p.leaving())
            assertNull(p.last<Sources>().chosen)
            p.until("all of it") { p.log().size == 3 && p.theirReadings() == 1 }
            assertEquals(kept, p.log())
        }
    }

    /** *Keep it*, and the PC went off. */
    @Test fun whatIsKept() {
        cut(keep = true)
        start { p ->
            assertEquals(null to null, p.leaving())
            assertEquals(kept, p.log())
            assertEquals(1, p.theirReadings())
            assertNull(p.last<Sources>().chosen)
            assertNull("nobody is read: nothing rings", p.logic.hub.state.value.monitoringStartedAt)
        }
    }

    /** *Delete*, also out of the damaged history: nothing of theirs is there, now or later. */
    @Test fun nothingOfTheirsAfterDelete() {
        cut(keep = false)
        File(history, "damaged-${SukraraDatabase.FILE}").createNewFile()
        start { p ->
            assertEquals(null to null, p.leaving())
            Thread.sleep(3_000)
            assertEquals(0, p.theirReadings())
            assertTrue("${p.log()}", "theirs" !in p.log())
            assertEquals(emptyList<String>(), history.list().orEmpty().filter { ".corrupt-" in it })
        }
    }

    /** *Delete* of what can't be told from what was here before the follow: it stays, as with *Keep it*. */
    @Test fun whatIsMixedStays() {
        cut(keep = false, mixed = true)
        start { p ->
            assertEquals(null to null, p.leaving())
            assertEquals(kept, p.log())
            assertEquals(1, p.theirReadings())
        }
    }

    /**
     * The whole of it: a page of the log is damaged while Sukrara runs, and *Stop following* is the first to read it. (Here the process doesn't end,
     * as the test is in it: the leave fails there.) Before that, a leave that hadn't begun leaves everything as it was.
     */
    @Test fun foundDamagedOnTheWay() =
        LocalRelay().use { relay ->
            Wearer("Ana", relay).use { ana ->
                ana.reads(143)
                val relays = RelayAccess.Local(listOf(relay.url))
                start(relays) { p ->
                    assertNull(p.ask(60) { Invite(it, ana.invite()) })
                    assertNull(p.ask { Join(it, "A PC", history = p.history) })
                    ana.allow()
                    p.until("following", 60) { p.last<Link>().state == "following" }
                    p.until("Ana's glucose", 60) { p.theirReadings() > 0 }
                }
                val old = Instant.now().minusSeconds(200 * 86_400L)
                opened { data, people ->
                    repeat(MANY) { n ->
                        val at = old.plusSeconds(n * 60L)
                        val t = Treatment("theirs-$n", TreatmentKind.Carbs, 20.0, at, modifiedAt = at, origin = TreatmentOrigin.Phone)
                        data.treatments.replace(TreatmentRecord(t, creator = "aa", author = "aa", via = "wss://a", receivedAt = at))
                    }
                    people.leaves(true)
                }
                val pages = TablePages(File(history, SukraraDatabase.FILE), "treatments")
                val page = pages.leaves[pages.leaves.size / 2]
                val lost = pages.rows(page)
                start(relays) { p ->
                    p.until("still following", 60) { p.last<Link>().state == "following" }
                    p.until("the note is gone") { p.leaving().first == null }
                    assertNotNull(p.last<Sources>().chosen)
                    pages.write(page)
                    assertEquals("error", p.ask { LeaveThem(it, keep = true) })
                    p.until("nobody is followed") { p.last<Link>().state == "notFollowing" }
                    assertEquals(true, p.leaving().first)
                    assertTrue(File(history, "damaged-${SukraraDatabase.FILE}").exists())
                }
                start(relays) { p ->
                    assertEquals(null to null, p.leaving())
                    p.until("the log", 60) { p.log().size >= MANY - lost }
                    Thread.sleep(1_000)
                    assertEquals(MANY - lost, p.log().size)
                    assertEquals(setOf<List<String?>>(listOf("aa", TreatmentRecord.FROM_LINK, "Local")), p.log().values.toSet())
                }
            }
        }

    private companion object {
        const val MANY = 2_500
    }
}
