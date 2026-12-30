// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.core.data.CorruptFile
import app.mauri.sukrara.core.data.CorruptionLog
import app.mauri.sukrara.core.data.QuarantineRoot
import app.mauri.sukrara.core.data.StoreKind
import java.io.File
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** What the window is told of files set aside ([Damages]), whenever it begins to listen. */
class DamagesTest {
    @get:Rule val folder = TemporaryFolder()

    private val scope = CoroutineScope(Dispatchers.Unconfined)

    @After fun over() = scope.cancel()

    private fun told(log: CorruptionLog): List<ToWindow> = CopyOnWriteArrayList<ToWindow>().also { all -> scope.launch { Damages(log) { all += it }.tell() } }

    private fun copy() = File(folder.root, "sukrara.db.corrupt-1798247310734-owed").apply { writeText("x") }

    /** A small history is back before anybody listens: it is told all the same, once. */
    @Test fun itsRowsWereBackBeforeAnybodyListened() {
        val log = CorruptionLog()
        val copy = copy()
        log.report(CorruptFile(StoreKind.Database, "sukrara.db", copy, Instant.now(), "sqlite corruption"))
        log.broughtBack(copy, 3)
        val told = told(log)
        assertEquals(listOf(Damaged("readings")), told)
        log.broughtBack(copy, 4)
        assertEquals(1, told.size)
        assertTrue("it keeps its name until the next start", copy.exists())
    }

    /** Set aside in an earlier run: told again at each start until its rows are back, and no more after it. */
    @Test fun anEarlierRunsIsToldUntilItIsBack() {
        val copy = copy()
        val root = listOf(QuarantineRoot(folder.root, StoreKind.Database))
        assertEquals(listOf(Damaged("readings")), told(CorruptionLog().apply { rescan(root) }))
        assertTrue(copy.exists())
        assertEquals(
            emptyList<ToWindow>(),
            told(
                CorruptionLog().apply {
                    rescan(root)
                    broughtBack(copy, 3)
                },
            ),
        )
        assertTrue("seen: it is told no more", !copy.exists())
    }
}
