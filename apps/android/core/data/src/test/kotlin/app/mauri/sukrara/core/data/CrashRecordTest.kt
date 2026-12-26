// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data

import android.content.Context
import android.database.sqlite.SQLiteDiskIOException
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.data.diag.CrashRecord
import app.mauri.sukrara.core.model.Survived
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant
import kotlin.concurrent.thread

@RunWith(RobolectricTestRunner::class)
class CrashRecordTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val before = Thread.getDefaultUncaughtExceptionHandler()

    @After
    fun uninstall() {
        Thread.setDefaultUncaughtExceptionHandler(before)
        CrashRecord.reset()
    }

    /** Installed over a stand-in for Android's handler: what it would have killed the process for. */
    private fun install(): MutableList<Throwable> {
        val killed = mutableListOf<Throwable>()
        Thread.setDefaultUncaughtExceptionHandler { _, e -> killed += e }
        CrashRecord.install(context, "0.24.0 (24000) release")
        CrashRecord.started(context)
        return killed
    }

    @Test
    fun `a thread that dies is recorded and still Android's crash`() {
        val killed = install()
        assertNull(CrashRecord.lastCrash(context))
        thread { throw IllegalStateException("glucose 182 of Anna") }.join()
        assertEquals(1, killed.size)
        val record = CrashRecord.read(context)
        assertTrue(record, "java.lang.IllegalStateException" in record)
        assertTrue(record, "app: 0.24.0 (24000) release" in record)
        assertTrue(record, "CrashRecordTest" in record)
        // "182" alone may be a line's number or a moment
        assertFalse("an error's own words may be anything", "glucose" in record || "182 of" in record || "Anna" in record)
        assertNotNull(CrashRecord.lastCrash(context))
    }

    /** Home says since when it works again: not since the phone was last restarted, hours later. */
    @Test
    fun `the first start after a crash is remembered, whatever starts come later`() {
        install()
        thread { error("x") }.join()
        val crash = checkNotNull(CrashRecord.lastCrash(context))
        assertNull(CrashRecord.backSince(context, crash))
        CrashRecord.started(context)
        val since = checkNotNull(CrashRecord.backSince(context, crash))
        Thread.sleep(5)
        CrashRecord.started(context)
        assertEquals(since, CrashRecord.backSince(context, crash))
    }

    @Test
    fun `a coroutine nobody catches ends alone and is noted`() {
        val killed = install()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        runBlocking {
            listOf(scope.launch { throw SQLiteDiskIOException("disk I/O error (code 4874)") }, scope.launch { }).joinAll()
        }
        assertEquals(emptyList<Throwable>(), killed)
        val record = CrashRecord.read(context)
        assertTrue(record, "survived: background" in record)
        assertTrue("what storage says is kept", "disk I/O error (code 4874)" in record)
        assertNull(CrashRecord.lastCrash(context))
        // the coroutines' test library keeps it for the next runTest in this process, whichever test that is: taken away here
        runCatching { runTest { } }
    }

    @Test
    fun `a loop counts on one record and leaves the earlier crash`() {
        val dir = CrashRecord.dir(context)
        val at = Instant.parse("2026-12-15T21:00:00Z")
        val loop = IllegalArgumentException()
        CrashRecord.write(dir, ClassCastException(), at, "app: x")
        repeat(20) { CrashRecord.write(dir, loop, at.plusSeconds(60L + it), "app: x") }
        val record = CrashRecord.read(dir)
        assertTrue(record, "times: 20" in record)
        assertTrue(record, "first: 2026-12-15T21:01:00Z" in record)
        assertTrue(record, "ClassCastException" in record)
        assertTrue("newest first", record.indexOf("IllegalArgument") < record.indexOf("ClassCast"))
    }

    @Test
    fun `a survived failure that repeats is written a few times, not for days`() {
        install()
        val e = SQLiteDiskIOException("disk I/O error")
        repeat(250) { Survived.report("history", e) }
        val record = CrashRecord.read(context)
        assertTrue(record, "times: 100" in record)
        assertFalse(record, "times: 101" in record)
    }
}
