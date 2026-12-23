// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.pen

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemorySettingsRepository
import app.mauri.sukrara.pen.opennov.PenDose
import app.mauri.sukrara.pen.opennov.PenRead
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** The app around the read's window: a wearer's phone with NFC, nothing read yet. */
class PenTestApp :
    Application(),
    PensHost {
    val settings = InMemorySettingsRepository()
    val lines = mutableListOf<String>()

    /** The pen that answers; null = the tag is gone. */
    @Volatile
    var pen: PenTagRead.Exchange? = null

    override val pens by lazy {
        PensModule(
            context = this,
            log =
                object : PenLog {
                    override suspend fun ledger(): String? = null

                    override suspend fun all() = emptyList<TreatmentRecord>()

                    override fun canWrite() = true

                    override suspend fun commit(
                        ledger: String,
                        records: List<TreatmentRecord>,
                    ) = Unit
                },
            settings = settings,
            clock = FakeClock(Instant.parse("2026-10-20T13:30:00Z")),
            roleSource = flowOf(SourceSpec.YourSensor),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
            ports = PenNotificationPorts("reads", "check", "group", post = { _, _ -> }, cancel = {}),
            diag = { synchronized(lines) { lines += it } },
            exchange = { tag -> pen ?: PenTagRead.Exchange { a, b, c -> PenTag.read(tag, a, b, c) } },
        )
    }
}

/** A made-up tag as a pen's shows itself. */
internal fun penTag(): Tag =
    ReflectionHelpers.callStaticMethod(
        Tag::class.java,
        "createMockTag",
        ClassParameter.from(ByteArray::class.java, byteArrayOf(1, 2, 3, 4)),
        // NfcA, IsoDep
        ClassParameter.from(IntArray::class.java, intArrayOf(1, 3)),
        ClassParameter.from(Array<Bundle>::class.java, arrayOf(Bundle(), Bundle())),
        ClassParameter.from(Long::class.javaPrimitiveType!!, 0L),
    )

/**
 * A tap that Android brought with its tag already gone (a made-up tag answers nothing, which is just that): the
 * window waits for the pen without showing anything, only for whoever reads pens (#234).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = PenTestApp::class)
class PenSecondTryTest {
    private val app = RuntimeEnvironment.getApplication() as PenTestApp

    private fun tapped(reading: PenReading): PenReadActivity = tap(reading).get()

    private fun tap(reading: PenReading): ActivityController<PenReadActivity> {
        val c = open(reading)
        until { synchronized(app.lines) { app.lines.isNotEmpty() } }
        assertTrue("${app.lines}", app.lines.first().contains("through Android, its NDEF check failed, lost before it answered"))
        return c
    }

    private fun open(reading: PenReading): ActivityController<PenReadActivity> {
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_NFC, true)
        shadowOf(NfcAdapter.getDefaultAdapter(app)).setEnabled(true)
        runBlocking { app.settings.set(PensModule.Reading, reading.value) }
        val i = Intent(app as Context, PenReadActivity::class.java).putExtra(NfcAdapter.EXTRA_TAG, penTag())
        return Robolectric.buildActivity(PenReadActivity::class.java, i).setup()
    }

    /** The read runs on another thread: until [done]. */
    private fun until(done: () -> Boolean) {
        val until = System.nanoTime() + 5_000_000_000L
        while (System.nanoTime() < until && !done()) {
            Thread.sleep(10)
            shadowOf(app.mainLooper).idle()
        }
        Thread.sleep(50)
        shadowOf(app.mainLooper).idle()
    }

    private fun read(serial: String = "AB1234567") =
        PenRead(serial, "NovoPen", 1_792_503_000, 1_000_000, listOf(PenDose(1_000, 1_792_416_600, 4.5, 0x08000000)))

    private fun looks(a: PenReadActivity) = shadowOf(NfcAdapter.getDefaultAdapter(a)).isInReaderMode

    @Test
    fun `it waits for the pen, then leaves`() {
        val a = tapped(PenReading.On)
        assertFalse(a.isFinishing)
        assertTrue("it looks for the pen itself", looks(a))
        shadowOf(app.mainLooper).idleFor(Duration.ofMillis(3_100))
        assertTrue(a.isFinishing)
        assertTrue("${app.lines}", app.lines.last().contains("no pen came back"))
    }

    @Test
    fun `a touch ends the wait at once`() {
        val a = tapped(PenReading.On)
        val t = SystemClock.uptimeMillis()
        a.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 10f, 10f, 0))
        assertTrue(a.isFinishing)
    }

    /** A bank card pulled away fast, and the phone turned: an old dose came up as if it had just been read. */
    @Test
    fun `recreated while it waits, it never shows the read of before`() {
        runBlocking { app.settings.set(PensModule.Reading, PenReading.On.value) }
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_NFC, true)
        runBlocking { app.pens.pens.onRead(read()) }
        assertEquals(
            PenReadState.Stage.Done,
            app.pens.pens.read.value
                ?.stage,
        )
        val c = tap(PenReading.On)
        assertFalse(c.get().isFinishing)
        c.recreate()
        shadowOf(app.mainLooper).idle()
        assertTrue(c.get().isFinishing)
    }

    @Test
    fun `recreated while the pen is read, it shows what comes of it`() {
        val answer = CountDownLatch(1)
        app.pen =
            PenTagRead.Exchange { onSelected, _, _ ->
                answer.await(5, TimeUnit.SECONDS)
                onSelected()
                read()
            }
        val c = open(PenReading.On)
        c.recreate()
        shadowOf(app.mainLooper).idle()
        assertFalse(c.get().isFinishing)
        answer.countDown()
        until { app.pens.windowRead == null }
        assertFalse(c.get().isFinishing)
        assertEquals(
            PenReadState.Stage.Done,
            app.pens.pens.read.value
                ?.stage,
        )
        // turned once more, the result stays
        c.recreate()
        shadowOf(app.mainLooper).idle()
        assertFalse(c.get().isFinishing)
    }

    @Test
    fun `while reading is still Ask nothing waits and the phone keeps paying`() {
        val a = tapped(PenReading.Ask)
        assertTrue(a.isFinishing)
        assertFalse(looks(a))
    }
}
