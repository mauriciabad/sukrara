// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.pen

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.nfc.NfcAdapter
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.test.core.app.ActivityScenario
import app.mauri.sukrara.pen.opennov.PenDose
import app.mauri.sukrara.pen.opennov.PenRead
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** A pen read on a page of Sukrara that is turned, or left, before the read ends: its result is shown all the same (#234). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = PenTestApp::class)
class PenPageReadTest {
    /** What `MainActivity` does. */
    class Page : ComponentActivity() {
        val pen by lazy { PenPageRead(this, (application as PensHost).pens) }

        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.RESUMED) { pen.showResults() } }
        }

        override fun onPause() {
            pen.paused()
            super.onPause()
        }
    }

    private val app = RuntimeEnvironment.getApplication() as PenTestApp
    private val answer = CountDownLatch(1)

    @Before
    fun setUp() {
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app as Application, Page::class.java))
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_NFC, true)
        runBlocking { app.settings.set(PensModule.Reading, PenReading.On.value) }
        app.pen =
            PenTagRead.Exchange { onSelected, _, _ ->
                onSelected()
                answer.await(5, TimeUnit.SECONDS)
                PenRead("AB1234567", "NovoPen", 1_792_503_000, 1_000_000, listOf(PenDose(1_000, 1_792_416_600, 4.5, 0x08000000)))
            }
    }

    private fun idle() = shadowOf(app.mainLooper).idle()

    private fun until(done: () -> Boolean) {
        val end = System.nanoTime() + 5_000_000_000L
        while (System.nanoTime() < end && !done()) {
            Thread.sleep(10)
            idle()
        }
        assertTrue(done())
    }

    private fun readEnds() {
        answer.countDown()
        until {
            app.pens.pens.read.value
                ?.stage == PenReadState.Stage.Done
        }
        Thread.sleep(50)
        idle()
    }

    /** The read's window opened now; null = none. */
    private fun opened() = shadowOf(app).nextStartedActivity

    private fun assertShown() {
        val i = opened()
        assertEquals(PenReadActivity::class.java.name, i?.component?.className)
        assertTrue(i!!.getBooleanExtra(PenReadActivity.LAST, false))
        assertNull("once", opened())
    }

    private fun onPage(block: (ActivityScenario<Page>) -> Unit) =
        ActivityScenario.launch(Page::class.java).use { page ->
            idle()
            while (opened() != null) Unit
            page.onActivity { it.pen.read(penTag()) }
            var covered = false
            until {
                page.onActivity { covered = it.pen.reading }
                covered
            }
            block(page)
        }

    @Test
    fun `its result opens in its window`() =
        onPage {
            readEnds()
            assertShown()
        }

    @Test
    fun `the phone turned meanwhile`() =
        onPage { page ->
            page.recreate()
            assertNull(opened())
            readEnds()
            assertShown()
        }

    @Test
    fun `Sukrara left meanwhile, its result waits for the next time it is on the screen`() =
        onPage { page ->
            page.moveToState(Lifecycle.State.CREATED)
            readEnds()
            assertNull(opened())
            shadowOf(app.mainLooper).idleFor(Duration.ofMinutes(5))
            page.moveToState(Lifecycle.State.RESUMED)
            idle()
            assertShown()
            page.moveToState(Lifecycle.State.CREATED)
            page.moveToState(Lifecycle.State.RESUMED)
            idle()
            assertNull(opened())
        }

    /** The NFC app sends it, and Android keeps other apps' broadcasts from a receiver that isn't exported. */
    @Test
    fun `NFC switched on with Sukrara open is noticed`() {
        val nfc = shadowOf(NfcAdapter.getDefaultAdapter(app))
        nfc.setEnabled(false)
        val seen = mutableListOf<Boolean>()
        val scope = CoroutineScope(Dispatchers.Main.immediate)
        scope.launch { app.pens.readable.collect { seen += it } }
        idle()
        assertEquals(listOf(false), seen)
        val receiver = shadowOf(app).registeredReceivers.single { it.intentFilter.hasAction(NfcAdapter.ACTION_ADAPTER_STATE_CHANGED) }
        assertTrue(receiver.flags and Context.RECEIVER_EXPORTED != 0)
        nfc.setEnabled(true)
        app.sendBroadcast(Intent(NfcAdapter.ACTION_ADAPTER_STATE_CHANGED))
        idle()
        assertEquals(listOf(false, true), seen)
        scope.cancel()
    }

    @Test
    fun `much later, or undone or followed by another read, it never looks just read`() {
        val st = PenReadState(PenReadState.Stage.Done, "AB1234567")
        val shown = TagRead.Shown(st, PenHaptics.Moment.Success)
        var ms = 0L
        val unseen = PenUnseen { ms }
        unseen.came(shown)
        ms = PenUnseen.KEPT_MS + 1
        assertFalse(unseen.take(shown, st))
        unseen.came(shown)
        assertFalse(unseen.take(shown, st.copy(undone = true)))
        unseen.came(shown)
        assertTrue(unseen.take(shown, st))
        assertFalse("shown once", unseen.take(shown, st))
    }
}
