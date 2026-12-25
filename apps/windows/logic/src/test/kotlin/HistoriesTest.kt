// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.SourceRecord
import app.mauri.sukrara.SourceStore
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.SystemClock
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.core.testing.InMemoryStateStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Whose history is opened as another is read ([Histories.next]). */
class HistoriesTest {
    @get:Rule val folder = TemporaryFolder()

    private val ana = Whom(SourceKind.LibreLinkUp, "ana", "Ana")
    private val bea = Whom(SourceKind.LibreLinkUp, "bea", "Bea")
    private val site = Whom(SourceKind.Nightscout, "https://a.example")

    private inner class World {
        val storage = DesktopStorage(folder.newFolder()) { error(it) }
        val histories = Histories(InMemoryStateStore(HistoryIndex()), InMemoryStateStore(HistoryIndex()), storage, SystemClock)

        suspend fun reads(w: Whom?, kind: SourceKind = w!!.kind): String {
            (histories.next(kind, w) as? Settle.Open)?.let { histories.open(it.to) }
            assertEquals(histories.now().now, storage.history)
            File(storage.database("x").parent).mkdirs()
            return histories.now().now
        }

        suspend fun says(kind: SourceKind, same: Boolean?) = histories.update { it.copy(said = SaidOf(kind.id, same)) }
    }

    private fun world(block: suspend World.() -> Unit) = runBlocking { World().run { histories.open(); block() } }

    @Test fun eachPersonTheirOwn() =
        world {
            assertEquals("1", reads(null, SourceKind.LibreLinkUp)) // signed in as nobody yet
            assertEquals("1", reads(ana))
            assertEquals("2", reads(bea))
            assertEquals("3", reads(site))
            assertEquals("1", reads(ana))
            assertEquals("2", reads(bea))
            assertEquals(listOf("Ana", "Bea"), histories.now().all.sortedBy { it.id }.take(2).map { it.name })
        }

    @Test fun theSamePersonThroughAnother() =
        world {
            reads(ana)
            says(SourceKind.Nightscout, true)
            assertEquals("1", reads(null, SourceKind.Nightscout)) // the site isn't known yet
            assertEquals("1", reads(site))
            assertEquals(null, histories.now().said)
            assertEquals("1", reads(ana))
            // somebody else after all: parted
            says(SourceKind.Nightscout, false)
            assertEquals("2", reads(site))
            assertEquals(setOf(ana.key), histories.now().all.first { it.id == "1" }.people)
            assertEquals("1", reads(ana))
        }

    @Test fun nobodyAsked() =
        world {
            reads(ana)
            says(SourceKind.Nightscout, null)
            assertEquals("2", reads(null, SourceKind.Nightscout))
            assertEquals("2", reads(site))
            says(SourceKind.LibreLinkUp, null)
            assertEquals("1", reads(ana))
            // signed out: what is here stays
            assertEquals("1", reads(null, SourceKind.LibreLinkUp))
        }

    /** Said to be the person whose history is here, although they had one of their own: theirs stays, of nobody read now. */
    @Test fun saidToBeTheOneHere() =
        world {
            reads(ana)
            reads(bea)
            says(SourceKind.LibreLinkUp, true)
            assertEquals("2", reads(ana))
            assertEquals("2", reads(ana))
            assertEquals(emptySet<String>(), histories.now().all.first { it.id == "1" }.people)
        }

    /** What was said of a pump is about a person's id: another person never has it, and who comes back has it again. */
    @Test fun eachPersonTheirId() {
        fun HistoryIndex.next(whom: Whom, same: Boolean? = null, record: String = "void") = shows(whom, same, record)
        val a = HistoryIndex().next(ana)
        val b = a.next(bea)
        assertNotEquals(a.person, b.person)
        assertEquals(a.person, a.next(ana, record = a.person).person)
        // "someone else" is said of who was here before
        for (same in listOf(null, false)) assertEquals(a.person, b.next(ana, same).person)
        // the same person, said while the record had their id: one id for both
        val s = a.next(site, same = true, record = a.person)
        assertEquals(a.person, s.person)
        assertEquals(a.person, s.next(ana).person)
        // said, but a follow made it void
        assertNotEquals(a.person, a.next(site, same = true).person)
        // not the same after all: whose of the two what was said is about nobody knows, so neither has the id they shared
        val parted = s.next(site, same = false)
        val after = parted.next(ana)
        assertEquals(3, setOf(a.person, parted.person, after.person).size)
        assertEquals(parted.person, after.next(site).person)
        assertEquals(after.person, after.next(site).next(ana).person)
        // who wasn't one of them keeps theirs
        assertEquals(b.person, b.next(ana).next(site, same = true, record = a.person).next(site, same = false).next(bea).person)
    }

    /** Two changes at once, on a disk that takes its time: neither undoes the other, in the index and in the source's record. */
    @Test fun oneChangeAtATime() =
        runBlocking {
            class Slow<T>(private val to: StateStore<T>) : StateStore<T> by to {
                override suspend fun update(transform: (T) -> T) {
                    delay(2)
                    to.update(transform)
                }
            }
            val index = Histories(Slow(InMemoryStateStore(HistoryIndex())), Slow(InMemoryStateStore(HistoryIndex())), DesktopStorage(folder.newFolder()) { error(it) }, SystemClock)
            val record = OneWriter(SourceStore(Slow(InMemoryStateStore(SourceRecord())), Slow(InMemoryStateStore(SourceRecord()))))
            // the record's first copy counts once it has an answer
            record.update { it.with(SourceSpec.TheirSukrara) }
            index.open()
            (1..30).map { i ->
                launch(Dispatchers.Default) {
                    index.update { it.copy(shown = it.shown + ("$i" to "$i")) }
                    record.update { it.copy(sensorLook = it.sensorLook + ("$i" to "$i")) }
                }
            }.joinAll()
            assertEquals(30, index.now().shown.size)
            assertEquals(30, record.data.first().sensorLook.size)
        }

    /** Somebody else's from now on, said while another source is read: what was said of a pump beside the person before isn't about them. */
    @Test fun someoneElseHasNoOnesPump() =
        world {
            reads(site)
            histories.update { it.shows(site, null, "void") }
            val anas = histories.now().person
            histories.update { it.told(site, same = null, reads = false).shows(site, null, anas) }
            assertEquals("nobody said that they are another", anas, histories.now().person)
            histories.update { it.told(site, same = false, reads = false).shows(site, null, anas) }
            assertNotEquals(anas, histories.now().person)
        }

    /** What was said of who a site is of: before it is read, as it moves, and once it turns out to be somebody else's. */
    @Test fun toldOfASite() =
        world {
            val moved = Whom(SourceKind.Nightscout, "https://b.example")
            reads(ana)
            histories.update { it.told(site, same = true, reads = false) }
            assertEquals(site.id, histories.now().readThrough(SourceKind.Nightscout))
            assertEquals("1", reads(site))
            histories.update { it.told(moved, same = true, reads = true) }
            assertEquals("1", reads(moved))
            histories.update { it.told(site, same = false, reads = true) }
            assertEquals("2", reads(site))
            assertEquals(null, histories.now().readThrough(SourceKind.LibreLinkUp))
            // nobody asked: each goes where they were
            histories.update { it.told(moved, same = null, reads = true) }
            assertEquals("1", reads(moved))
            assertEquals(moved.id, histories.now().readThrough(SourceKind.Nightscout, site.id))
        }

    /** The only one that was ever read here is somebody else's: the history before has nobody then, and nobody is read into it again. */
    @Test fun theSameOneOfSomeoneElse() =
        world {
            suspend fun people(id: String) = histories.now().all.first { it.id == id }.people
            assertEquals("1", reads(site))
            histories.update { it.told(site, same = false, reads = true) }
            // cut short there: nobody is read until the next sign-in
            assertEquals("1", reads(null, SourceKind.Nightscout))
            assertEquals("2", reads(site))
            assertEquals(emptySet<String>(), people("1"))
            assertEquals(setOf(site.key), people("2"))
            // nobody asked: they stay where they are
            assertEquals("2", reads(site))
            // said while another source is the one chosen, and this one is read later
            histories.update { it.told(site, same = false, reads = false) }
            says(SourceKind.Nightscout, null)
            assertEquals("3", reads(site))
            // said as the source is chosen
            histories.update { it.copy(said = SaidOf(SourceKind.Nightscout.id, false, of = site.key)) }
            assertEquals("4", reads(site))
            assertEquals(emptySet<String>(), people("1") + people("2") + people("3"))
        }

    /** Two accounts said to be one person's, and one of them turns out to be somebody else's: it never goes on in the history of the other. */
    @Test fun oneOfTwoIsSomeoneElses() =
        world {
            val (one, two) = listOf("one/one", "two/two").map { Whom(SourceKind.MiniMed, it) }
            assertEquals("1", reads(one))
            histories.update { it.told(two, same = true, reads = true) }
            assertEquals("1", reads(two))
            assertEquals("1", reads(one))
            histories.update { it.changed().copy(said = SaidOf(SourceKind.MiniMed.id, false, of = two.key)) }
            assertEquals("2", reads(two))
            assertEquals(setOf(one.key) to setOf(two.key), histories.now().all.let { all -> all.first { it.id == "1" }.people to all.first { it.id == "2" }.people })
            assertEquals("1", reads(one))
        }

    /** Said of the next one, in a process that ended before they were read: the one before is still read, and it says nothing of them. */
    @Test fun saidOfOneNobodyReads() =
        world {
            val moved = Whom(SourceKind.Nightscout, "https://b.example")
            assertEquals("1", reads(site))
            for (same in listOf(false, true)) {
                histories.update { it.told(moved, same, reads = true) }
                assertEquals("1", reads(site))
                assertEquals(null, histories.now().said)
                assertEquals(setOf(site.key), histories.now().current.people)
            }
            // nor of who comes later, unasked
            assertEquals("2", reads(moved))
        }

    @Test fun deleted() =
        world {
            reads(ana)
            reads(bea)
            histories.update { it.shows(ana, null, "").shows(bea, null, "") }
            assertTrue(!histories.delete("2") && !histories.delete("7"))
            assertTrue(histories.delete("1"))
            assertEquals(setOf(bea.key), histories.now().shown.keys)
            assertEquals(listOf("2"), storage.histories())
            assertEquals("3", reads(ana))
        }
}
