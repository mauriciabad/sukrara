// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.core.data.DataModule
import app.mauri.sukrara.core.data.Retention
import app.mauri.sukrara.core.data.db.SukraraDatabase
import app.mauri.sukrara.core.model.DefaultDispatchers
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SystemClock
import java.io.File
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Somebody stops following, and wants nothing of theirs here, while a damaged history of theirs is still to come back. */
class LeftWhileDamagedTest {
    @get:Rule val folder = TemporaryFolder()

    private fun data() =
        DataModule(
            DesktopStorage(folder.root) { error(it) },
            "test",
            DefaultDispatchers,
            SystemClock,
            Retention(),
            DesktopSecretBox(File(folder.root, "keys"), KeyLock.None),
        ) { true }

    @Test fun nothingOfTheirsComesBackOutOfTheCopy() =
        runBlocking {
            val history = File(folder.root, "histories/1")
            data().run {
                readings.upsert(listOf(Reading(Instant.ofEpochSecond(Instant.now().epochSecond / 60 * 60 - 600), 100, null, SourceId.Relay)))
                assertTrue(holdsReceived())
                database.close()
            }
            // a query ran into the damage: set aside as it is opened, and its rows come back half a second later
            File(history, "damaged-${SukraraDatabase.FILE}").createNewFile()
            data().run {
                holdsReceived()
                deleteReceived()
                Thread.sleep(3_000)
                assertFalse("theirs came back", holdsReceived())
                assertEquals(emptyList<String>(), history.list().orEmpty().filter { ".corrupt-" in it || ".seen-" in it })
                database.close()
            }
        }
}
