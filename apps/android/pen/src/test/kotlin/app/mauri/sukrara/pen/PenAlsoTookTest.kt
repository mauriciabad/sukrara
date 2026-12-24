// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.pen

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.nfc.NfcAdapter
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performImeAction
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.KindFacts
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemoryTreatmentsRepository
import app.mauri.sukrara.feature.treatments.AlertHints
import app.mauri.sukrara.feature.treatments.LocalTreatmentSync
import app.mauri.sukrara.feature.treatments.QuietRules
import app.mauri.sukrara.feature.treatments.TreatmentsHost
import app.mauri.sukrara.feature.treatments.TreatmentsModule
import app.mauri.sukrara.pen.opennov.PenDose
import app.mauri.sukrara.pen.opennov.PenRead
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import java.time.Instant

/** A wearer's phone that keeps what its pens and *Add treatment* write. */
class PenKeepsApp :
    PenTestApp(),
    TreatmentsHost {
    val stored = InMemoryTreatmentsRepository()

    /** false: this phone can't log now, so an *Undo* is refused. */
    var writes = true

    /** What is written waits for this. */
    var slow: CompletableDeferred<Unit>? = null

    override val log =
        object : PenLog {
            private var kept: String? = null

            override suspend fun ledger() = kept

            override suspend fun all() = stored.changedSince(Instant.EPOCH).filter { it.treatment.kind != TreatmentKind.Carbs }

            override fun canWrite() = writes

            override suspend fun commit(
                ledger: String,
                records: List<TreatmentRecord>,
            ) {
                slow?.await()
                kept = ledger
                records.forEach { stored.upsertIfNewer(it) }
            }
        }

    override val treatments by lazy {
        TreatmentsModule(
            stored,
            LocalTreatmentSync(),
            FakeClock(Instant.parse("2026-10-20T13:30:00Z")),
            MutableStateFlow(GlucoseState.Initial.copy(spec = SourceSpec.YourSensor)),
            settings,
            CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
            object : AlertHints {
                override fun kindFacts() = KindFacts.NONE

                override val quiet = flowOf(QuietRules.NONE)
            },
        )
    }
}

/** *Also took* on a pen's read: what becomes of carbs typed there, by the way the person leaves (#235, #234). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = PenKeepsApp::class)
class PenAlsoTookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val app = RuntimeEnvironment.getApplication() as PenKeepsApp

    /** Some frames; never the 8 s of the countdown, which waiting until nothing moves would run through. */
    private fun draw() =
        repeat(5) {
            shadowOf(app.mainLooper).idle()
            compose.mainClock.advanceTimeByFrame()
        }

    /** The read runs on another thread: until it is over, and drawn. */
    private fun read() {
        val until = System.nanoTime() + 5_000_000_000L
        do {
            Thread.sleep(10)
            shadowOf(app.mainLooper).idle()
        } while (System.nanoTime() < until && app.pens.windowRead != null)
        Thread.sleep(50)
        draw()
    }

    /** The pen an hour ago, with a dose of the day before: the first read logs nothing older than itself. */
    private val first = PenRead("AB1234567", "NovoPen", 1_792_499_400, 1_000_000, listOf(PenDose(913_600, 1_792_413_000, 4.5, 0x08000000)))

    /** Now, 6u injected two minutes ago. */
    private val injected =
        first.copy(
            scanTime = 1_792_503_000,
            penRelNow = 1_003_600,
            doses = first.doses + PenDose(1_003_480, 1_792_502_880, 6.0, 0x08000000),
        )

    /** The moment of a dose just logged, with 45 g of carbs typed on it. */
    private fun typed(): ActivityController<PenReadActivity> {
        compose.mainClock.autoAdvance = false
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_NFC, true)
        shadowOf(NfcAdapter.getDefaultAdapter(app)).setEnabled(true)
        runBlocking { app.settings.set(PensModule.Reading, PenReading.On.value) }
        val tap = { Intent(app as Context, PenReadActivity::class.java).putExtra(NfcAdapter.EXTRA_TAG, penTag()) }
        answers(first)
        val c = Robolectric.buildActivity(PenReadActivity::class.java, tap()).setup()
        read()
        answers(injected)
        c.newIntent(tap())
        read()
        assertEquals(listOf(6.0), logged(TreatmentKind.RapidInsulin))
        c
            .get()
            .also
            .state(TreatmentKind.Carbs)
            .setTextAndPlaceCursorAtEnd("45")
        draw()
        assertTrue("${c.get().fields}", TreatmentKind.Carbs in c.get().fields)
        return c
    }

    private fun answers(read: PenRead) {
        app.pen =
            PenTagRead.Exchange { onSelected, _, _ ->
                onSelected()
                read
            }
    }

    /** The amounts of [kind] in the log, by their time. */
    private fun logged(kind: TreatmentKind): List<Double?> =
        runBlocking { app.stored.changedSince(Instant.EPOCH) }
            .map { it.treatment }
            .filter { it.kind == kind && !it.deleted }
            .sortedBy { it.at }
            .map { it.amount }

    /** *Undo*, after which what was typed is still offered. */
    private fun undo(a: PenReadActivity) {
        assertTrue(runBlocking { app.pens.pens.undoLast() })
        draw()
        assertEquals("the moment stays", false, a.leaving)
        assertEquals("45", a.also.text(TreatmentKind.Carbs))
        assertTrue("${a.fields}", TreatmentKind.Carbs in a.fields)
    }

    @Test fun `left with the dose logged, what was typed is saved`() {
        typed().get().leave(animated = false)
        draw()
        assertEquals(listOf(45.0), logged(TreatmentKind.Carbs))
    }

    /** The owner, 24 December: seen on an emulator, where 45 g that nobody ate then quieted the lows. */
    @Test fun `left after Undo, nothing typed is saved`() {
        val a = typed().get()
        undo(a)
        a.leave(animated = false)
        draw()
        assertEquals(emptyList<Double>(), logged(TreatmentKind.Carbs))
    }

    /** The undo is written in the background, after the pens' lock and a look at the log: a hand can be faster. */
    @Test fun `left right after the tap on Undo, nothing typed is saved`() {
        val a = typed().get()
        val written = CompletableDeferred<Unit>().also { app.slow = it }
        a.act(PenAction.Undo, app.pens.pens.read.value!!)
        assertEquals(
            "not written yet",
            false,
            app.pens.pens.read.value!!
                .undone,
        )
        a.leave(animated = false)
        written.complete(Unit)
        draw()
        assertEquals("the dose is taken back all the same", emptyList<Double>(), logged(TreatmentKind.RapidInsulin))
        assertEquals(emptyList<Double>(), logged(TreatmentKind.Carbs))
    }

    @Test fun `the keyboard's Done right after the tap on Undo saves nothing, and Save does`() {
        val a = typed().get()
        val written = CompletableDeferred<Unit>().also { app.slow = it }
        a.act(PenAction.Undo, app.pens.pens.read.value!!)
        compose.onNodeWithTag("pen-also-carbs").performImeAction()
        draw()
        assertEquals("the moment stays", false, a.leaving)
        a.leave(animated = false, bySave = true)
        written.complete(Unit)
        draw()
        assertEquals(listOf(45.0), logged(TreatmentKind.Carbs))
    }

    @Test fun `an Undo that was refused takes nothing along`() {
        val a = typed().get()
        app.writes = false
        a.act(PenAction.Undo, app.pens.pens.read.value!!)
        draw()
        app.writes = true
        a.leave(animated = false)
        draw()
        assertEquals(listOf(6.0), logged(TreatmentKind.RapidInsulin))
        assertEquals(listOf(45.0), logged(TreatmentKind.Carbs))
    }

    @Test fun `home after Undo saves nothing either, and the next pen has nothing of it`() {
        val c = typed()
        undo(c.get())
        answers(first.copy(serial = "CD7654321"))
        c.newIntent(Intent(app as Context, PenReadActivity::class.java).putExtra(NfcAdapter.EXTRA_TAG, penTag()))
        read()
        assertEquals("", c.get().also.text(TreatmentKind.Carbs))
        c.pause().stop()
        draw()
        assertEquals(emptyList<Double>(), logged(TreatmentKind.Carbs))
    }

    @Test fun `Save after Undo saves it`() {
        val a = typed().get()
        undo(a)
        a.leave(animated = true, bySave = true)
        draw()
        assertEquals(listOf(45.0), logged(TreatmentKind.Carbs))
    }
}
