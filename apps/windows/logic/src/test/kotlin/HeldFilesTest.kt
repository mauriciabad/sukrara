// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.core.data.files.FileStore
import com.sun.nio.file.ExtendedOpenOption
import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.FileChannel
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    /** Logs something, and leaves the history to be set aside at the next start, as after a query that ran into a damage; the entry's id. */
    private fun damaged(llu: FakeLibreLinkUp): String =
        LogicProcess(dir, "--llu", llu.url).use { p ->
            p.ready()
            assertNull(p.ask { Choose(it, "yours", "libreLinkUp", history = p.history) })
            p.logs(15).also {
                assertNull(p.ask { Quit(it) })
                assertEquals(0, p.ended(10))
                File(dir, "histories/1/damaged-sukrara.db").createNewFile()
            }
        }

    /** Another program that has the copy as soon as there is one, by [take], until [letGo]. */
    private class Another(
        private val history: File,
        private val take: (Path) -> AutoCloseable,
    ) {
        private val has = CountDownLatch(1)
        private val done = CountDownLatch(1)
        private val program =
            thread {
                while (has.count > 0) {
                    val copy = history.listFiles().orEmpty().firstOrNull { it.name.endsWith("-owed") }
                    if (copy != null) {
                        runCatching {
                            take(copy.toPath()).use {
                                has.countDown()
                                done.await()
                            }
                        }
                    }
                    Thread.sleep(5)
                }
            }

        fun has() = has.count == 0L

        fun letGo() {
            done.countDown()
            program.join()
        }
    }

    /**
     * A damaged history that another program has open as its rows are to come back, a virus scanner that looks at the renamed file: it can't be
     * opened, which says nothing of its rows. Taken for "nothing can be read", it would be done with, and the person's graph empty for good.
     * Held on, over a new start too, as a backup of the disk may: it is tried again each time, and never noted as done.
     */
    @Test fun aDamagedHistoryComesBackOnceItIsLetGo() =
        FakeLibreLinkUp().use { llu ->
            assumeTrue(System.getProperty("os.name").startsWith("Windows"))
            val entry = damaged(llu)
            val alone = setOf(StandardOpenOption.READ, ExtendedOpenOption.NOSHARE_READ, ExtendedOpenOption.NOSHARE_WRITE, ExtendedOpenOption.NOSHARE_DELETE)
            val another = Another(File(dir, "histories/1")) { FileChannel.open(it, alone) }
            repeat(2) { start ->
                LogicProcess(dir, "--llu", llu.url).use { p ->
                    p.ready()
                    Thread.sleep(6_000)
                    assertTrue("never held", another.has())
                    waits(p, "start $start")
                    if (start == 1) {
                        another.letGo()
                        p.awaitLogged(listOf(entry))
                    }
                }
            }
        }

    /** The same with a part of it locked, here all of it: Windows tells that as a disk that can't be read there. */
    @Test fun aDamagedHistoryComesBackOnceItIsUnlocked() =
        FakeLibreLinkUp().use { llu ->
            assumeTrue(System.getProperty("os.name").startsWith("Windows"))
            val entry = damaged(llu)
            val another =
                Another(File(dir, "histories/1")) {
                    FileChannel.open(it, StandardOpenOption.READ, StandardOpenOption.WRITE).apply { lock(0, size(), false) }
                }
            LogicProcess(dir, "--llu", llu.url).use { p ->
                p.ready()
                Thread.sleep(3_000)
                assertTrue("never locked", another.has())
                waits(p, "locked")
                another.letGo()
                p.awaitLogged(listOf(entry))
            }
        }

    /** The person is told, nothing of theirs is back yet, and it isn't noted as done. */
    private fun waits(
        p: LogicProcess,
        what: String,
    ) {
        assertEquals(what, listOf(Damaged("readings")), p.got.mapNotNull { it.m as? Damaged })
        assertEquals(what, emptyList<String>(), p.logged())
        assertEquals("$what: ${p.files()}", 0, p.files().orEmpty().count { it.endsWith("-done") })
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
