// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.core.data.files.FileStore
import com.sun.nio.file.ExtendedOpenOption
import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Windows refuses to replace a file that another program has open, a virus scanner for a moment. What the person did then isn't lost,
 * also when they close Sukrara at once. (Elsewhere an open file can be replaced: there these pass by themselves.)
 */
class HeldFilesTest {
    @get:Rule val folder = TemporaryFolder()

    private val dir by lazy { folder.newFolder() }

    private fun hold() = LogicProcess.hold(dir, "source")

    private fun LogicProcess.chosen() = got.mapNotNull { it.m as? Sources }.last().chosen

    @Test fun whatWasChosenWhileTheFileWasHeldIsThereAfterAStart() =
        FakeLibreLinkUp().use { llu ->
            LogicProcess(dir, "--llu", llu.url).use { p ->
                p.ready()
                assertNull(p.ask { Choose(it, "yours", "libreLinkUp", history = p.history) })
                val held = hold()
                assertNull(p.ask { Choose(it, "yours", "dexcomShare", history = p.history) })
                assertEquals(Chosen("yours", "dexcomShare"), p.chosen())
                // closed at once, and the other program lets go only meanwhile
                thread { Thread.sleep(300); held.forEach { it.close() } }
                assertNull(p.ask { Quit(it) })
                assertEquals(0, p.ended(10))
            }
            LogicProcess(dir, "--llu", llu.url).use { p ->
                p.ready()
                assertEquals(Chosen("yours", "dexcomShare"), p.chosen())
            }
        }

    /** It is said once it lasts, and no longer than it does. Still so as Sukrara closes, the next start says what is true: the old choice. */
    @Test fun aFileThatStaysHeldIsSaidAndNothingIsPretended() =
        FakeLibreLinkUp().use { llu ->
            assumeTrue(System.getProperty("os.name").startsWith("Windows"))
            LogicProcess(dir, "--llu", llu.url).use { p ->
                p.ready()
                assertEquals(listOf(Saves()), p.got.mapNotNull { it.m as? Saves })
                assertNull(p.ask { Choose(it, "yours", "libreLinkUp", history = p.history) })
                var held = hold()
                assertNull(p.ask { Choose(it, "yours", "dexcomShare", history = p.history) })
                p.await("that it isn't saved") { it == Saves("failing") }
                held.forEach { it.close() }
                p.await("that it is") { it == Saves() }
                held = hold()
                assertNull(p.ask { Choose(it, "yours", "libreLinkUp", history = p.history) })
                assertNull(p.ask { Quit(it) })
                assertEquals(0, p.ended(10))
                held.forEach { it.close() }
            }
            LogicProcess(dir, "--llu", llu.url).use { p ->
                p.ready()
                assertEquals(Chosen("yours", "dexcomShare"), p.chosen())
            }
        }

    /**
     * A damaged history that another program has open as its rows are to come back, a virus scanner that looks at the renamed file: it can't be
     * opened, which says nothing of its rows. Taken for "nothing can be read", it would be done with, and the person's graph empty for good.
     */
    @Test fun aDamagedHistoryComesBackOnceItIsLetGo() =
        FakeLibreLinkUp().use { llu ->
            assumeTrue(System.getProperty("os.name").startsWith("Windows"))
            val history = File(dir, "histories/1")
            val entry =
                LogicProcess(dir, "--llu", llu.url).use { p ->
                    p.ready()
                    assertNull(p.ask { Choose(it, "yours", "libreLinkUp", history = p.history) })
                    p.logs(15).also {
                        assertNull(p.ask { Quit(it) })
                        assertEquals(0, p.ended(10))
                    }
                }
            // a query ran into the damage: set aside at the start
            File(history, "damaged-sukrara.db").createNewFile()
            val letGo = CountDownLatch(1)
            val held = CountDownLatch(1)
            val alone = setOf(StandardOpenOption.READ, ExtendedOpenOption.NOSHARE_READ, ExtendedOpenOption.NOSHARE_WRITE, ExtendedOpenOption.NOSHARE_DELETE)
            val scanner =
                thread {
                    while (held.count > 0) {
                        val copy = history.listFiles().orEmpty().firstOrNull { it.name.endsWith("-owed") }
                        if (copy != null) {
                            runCatching {
                                FileChannel.open(copy.toPath(), alone).use {
                                    held.countDown()
                                    letGo.await()
                                }
                            }
                        }
                        Thread.sleep(5)
                    }
                }
            // held on, over a new start too, as a backup of the disk may: it is tried again each time, and never noted as done
            repeat(2) { start ->
                LogicProcess(dir, "--llu", llu.url).use { p ->
                    p.ready()
                    Thread.sleep(6_000)
                    assertEquals("held", 0, held.count)
                    assertEquals("start $start: told", listOf(Damaged("readings")), p.got.mapNotNull { it.m as? Damaged })
                    assertEquals(emptyList<String>(), p.logged())
                    assertEquals("start $start: ${p.files()}", 0, p.files().orEmpty().count { it.endsWith("-done") })
                    if (start == 1) {
                        letGo.countDown()
                        scanner.join()
                        p.awaitLogged(listOf(entry))
                    }
                }
            }
        }

    /** A token of CareLink's that is lost signs the person out: its file is waited for. */
    @Test fun aSecretWaitsForItsFile() {
        val file = File(dir, "secret.bin").apply { writeText("before") }
        val held = RandomAccessFile(file, "r")
        thread { Thread.sleep(300); held.close() }
        FileStore.writeAtomically(file, "after".toByteArray())
        assertEquals("after", file.readText())
        assertEquals(listOf("secret.bin"), dir.list()?.toList())
    }

    /** Killed two seconds later, without a goodbye: it was written by then. */
    @Test fun aFileHeldForAMomentIsWrittenWithinASecondOrSo() =
        FakeLibreLinkUp().use { llu ->
            LogicProcess(dir, "--llu", llu.url).use { p ->
                p.ready()
                assertNull(p.ask { Choose(it, "yours", "libreLinkUp", history = p.history) })
                val held = hold()
                assertNull(p.ask { Choose(it, "yours", "dexcomShare", history = p.history) })
                held.forEach { it.close() }
                Thread.sleep(2_000)
            }
            LogicProcess(dir, "--llu", llu.url).use { p ->
                p.ready()
                assertEquals(Chosen("yours", "dexcomShare"), p.chosen())
            }
        }
}
