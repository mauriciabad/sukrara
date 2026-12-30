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
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.storage.TreatmentDelivery
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import java.io.File
import java.io.RandomAccessFile
import java.time.Instant
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Somebody stops following while a damaged history of who was followed is still to come back. */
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

    private val history get() = File(folder.root, "histories/1")
    private val then: Instant = Instant.ofEpochSecond(Instant.now().epochSecond / 60 * 60 - 600)

    private fun copies() = history.list().orEmpty().filter { ".corrupt-" in it || ".seen-" in it }.sorted()

    private fun entry(id: String) = Treatment(id, TreatmentKind.Carbs, 20.0, then, modifiedAt = then, origin = TreatmentOrigin.Phone)

    /** A history with a reading of theirs, an entry of theirs, one of here that never reached them, and one from before the follow. */
    private suspend fun DataModule.followed() {
        readings.upsert(listOf(Reading(then, 100, null, SourceId.Relay)))
        treatments.replace(TreatmentRecord(entry("theirs"), creator = "aa", author = "aa", via = "wss://a", receivedAt = then))
        treatments.replace(TreatmentRecord(entry("unsent"), creator = "bb", author = "bb", delivery = TreatmentDelivery.Pending))
        treatments.replace(TreatmentRecord(entry("before")))
    }

    private suspend fun DataModule.log() =
        treatments.changedSince(Instant.EPOCH).associate { it.treatment.id to listOf(it.creator, it.via, it.delivery.name) }

    private suspend fun until(so: suspend () -> Boolean) {
        val end = System.nanoTime() + 30_000_000_000
        while (!so() && System.nanoTime() < end) delay(50)
    }

    /** *Keep it*: theirs comes back too, as what stays of a link that was left: read-only. What never reached them is this person's own. */
    @Test fun whatIsKeptComesBackAsKept() =
        runBlocking {
            data().run {
                followed()
                database.close()
            }
            File(history, "damaged-${SukraraDatabase.FILE}").createNewFile()
            data().run {
                holdsReceived()
                linkLeft { }
                until { log().size == 3 && holdsReceived() }
                assertTrue("their reading", holdsReceived())
                assertEquals(
                    mapOf(
                        "theirs" to listOf("aa", TreatmentRecord.FROM_LINK, "Local"),
                        "unsent" to listOf(null, null, "Local"),
                        "before" to listOf(null, null, "Local"),
                    ),
                    log(),
                )
                until { copies().any { it.endsWith("-done") } }
                assertTrue("${copies()}", copies().any { it.endsWith("-owed-done") && File(history, it).readText().startsWith("+") })
                database.close()
            }
        }

    /** A copy that an earlier version gave up on ("0", because the file was held): only readings of a link in it, and all of them come back. */
    @Test fun aCopyGivenUpOnIsGoneThroughOnceMore() =
        runBlocking {
            data().run {
                readings.upsert((0L until 300L).map { Reading(then.minusSeconds(it * 60), 100, null, SourceId.Relay) })
                database.close()
            }
            val copy = File(history, "${SukraraDatabase.FILE}.corrupt-1798247310734-owed")
            assertTrue(File(history, SukraraDatabase.FILE).renameTo(copy))
            for (side in listOf("-wal", "-shm")) File(history, SukraraDatabase.FILE + side).let { if (it.exists()) assertTrue(it.renameTo(File(copy.path + side))) }
            val done = File(copy.path + "-done").apply { writeText("0") }
            data().run {
                ready()
                until { done.readText() != "0" }
                assertEquals("+300", done.readText())
                assertEquals(300, rawCount())
                database.close()
            }
        }

    private suspend fun DataModule.rawCount() = hubReadings().range(then.minusSeconds(86_400), then.plusSeconds(60)).size

    /** Windows doesn't delete a file that another program has open: it stays, noted as done, and nothing of theirs comes back at a later start. */
    @Test fun aCopyThatCannotBeDeletedNeverComesBack() =
        runBlocking {
            assumeTrue(System.getProperty("os.name").startsWith("Windows"))
            data().run {
                followed()
                database.close()
            }
            File(history, "damaged-${SukraraDatabase.FILE}").createNewFile()
            data().run {
                holdsReceived()
                val copy = File(history, copies().first { it.endsWith("-owed") })
                RandomAccessFile(copy, "r").use {
                    deleteReceived()
                    assertTrue("it could be deleted", copy.exists())
                    assertEquals("+0", File(copy.path + "-done").readText())
                }
                database.close()
            }
            data().run {
                ready()
                delay(3_000)
                assertFalse("theirs came back", holdsReceived())
                database.close()
            }
        }

    /** *Delete*: nothing of theirs, and no copy. */
    @Test fun nothingOfTheirsComesBackOutOfTheCopy() =
        runBlocking {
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
                assertEquals(emptyList<String>(), copies())
                database.close()
            }
        }
}
