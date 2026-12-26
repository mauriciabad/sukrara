// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import app.mauri.sukrara.core.data.db.PumpDatabase
import app.mauri.sukrara.core.data.db.SukraraDatabase
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * An update whose history is stored another way, and *Go back* from it: each version keeps its own file, so none shows an empty history
 * where it had one, and nothing is lost in either direction.
 */
class OtherVersionTest {
    @get:Rule val folder = TemporaryFolder()

    private val dir by lazy { folder.newFolder() }

    private fun history(name: String) = File(dir, "histories/1/$name")

    /** The database [name] as the version of Sukrara whose number is [version] leaves it. */
    private fun of(
        version: Int,
        name: String = SukraraDatabase.FILE,
    ) = BundledSQLiteDriver().open(history(name).path).use { it.execSQL("PRAGMA user_version = $version") }

    /** One start, what it said of its files, and what [block] does in it. */
    private fun <R> run(
        llu: FakeLibreLinkUp,
        block: LogicProcess.(List<Damaged>) -> R,
    ): R =
        LogicProcess(dir, "--llu", llu.url).use { p ->
            p.ready()
            assertNull(p.ask { Choose(it, "yours", "libreLinkUp", history = p.history) })
            p.block(p.got.mapNotNull { it.m as? Damaged }).also {
                assertNull(p.ask { Quit(it) })
                assertEquals(0, p.ended(10))
            }
        }

    @Test fun eachVersionKeepsItsOwnHistory() =
        FakeLibreLinkUp().use { llu ->
            val before = run(llu) { logs(15) }
            assertEquals(listOf(before), run(llu) { said -> logged().also { assertEquals(emptyList<Damaged>(), said) } })
            // as this version would find it if it were the update: the history is an older one's
            of(99)
            val since =
                run(llu) { said ->
                    assertEquals(listOf(Damaged("readings", "anew")), said)
                    assertEquals(emptyList<String>(), logged())
                    logs(20)
                }
            assertTrue(history("${SukraraDatabase.FILE}.seen-v99").exists())
            // told once
            assertEquals(listOf(since), run(llu) { said -> logged().also { assertEquals(emptyList<Damaged>(), said) } })
            // and gone back to: the newer one's history is here, and beside it the one this version left
            assertTrue(history("${SukraraDatabase.FILE}.seen-v99").renameTo(history("${SukraraDatabase.FILE}.seen-v${SukraraDatabase.VERSION}")))
            BundledSQLiteDriver().open(history("${SukraraDatabase.FILE}.seen-v${SukraraDatabase.VERSION}").path).use { it.execSQL("PRAGMA user_version = ${SukraraDatabase.VERSION}") }
            of(100)
            run(llu) { said ->
                assertEquals(listOf(Damaged("readings", "back")), said)
                assertEquals(listOf(before), logged())
            }
            // the newer version's own waits for it
            assertTrue(history("${SukraraDatabase.FILE}.seen-v100").exists())
            assertEquals(false, history("${SukraraDatabase.FILE}.seen-v${SukraraDatabase.VERSION}").exists())
        }

    /** A number no Sukrara has is damage in those four bytes, which SQLite's own look doesn't see: it is no other version's, and their history comes back. */
    @Test fun aVersionThatIsNoneIsDamage() =
        FakeLibreLinkUp().use { llu ->
            val before = run(llu) { logs(15) }
            of(0x5a5a5a5a)
            run(llu) { said ->
                assertEquals(listOf(Damaged("readings")), said)
                awaitLogged(listOf(before))
            }
            assertEquals(emptyList<String>(), dir.walk().map { it.name }.filter { ".seen-v" in it }.toList())
        }

    /** The pump's has a version of its own. */
    @Test fun thePumpsHistoryToo() =
        FakeLibreLinkUp().use { llu ->
            run(llu) { }
            of(PumpDatabase.VERSION + 1, PumpDatabase.FILE)
            run(llu) { said -> assertEquals(listOf(Damaged("pump", "anew")), said) }
            assertTrue(history("${PumpDatabase.FILE}.seen-v${PumpDatabase.VERSION + 1}").exists())
        }
}
