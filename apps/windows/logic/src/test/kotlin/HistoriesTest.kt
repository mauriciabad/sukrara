// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SystemClock
import app.mauri.sukrara.core.testing.InMemoryStateStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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
            says(SourceKind.Nightscout, false)
            assertEquals("4", reads(site))
            assertEquals(emptySet<String>(), people("1") + people("2") + people("3"))
        }

    @Test fun deleted() =
        world {
            reads(ana)
            reads(bea)
            assertTrue(!histories.delete("2") && !histories.delete("7"))
            assertTrue(histories.delete("1"))
            assertEquals(listOf("2"), storage.histories())
            assertEquals("3", reads(ana))
        }
}
