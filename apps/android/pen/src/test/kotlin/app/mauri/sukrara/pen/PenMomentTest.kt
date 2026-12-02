// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.pen

import android.app.Notification
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.model.KindFacts
import app.mauri.sukrara.core.model.KindOrder
import app.mauri.sukrara.core.model.PenReadAt
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.pen.engine.Ledger
import app.mauri.sukrara.pen.engine.PdDose
import app.mauri.sukrara.pen.engine.Pen
import app.mauri.sukrara.pen.engine.PenEngine
import app.mauri.sukrara.pen.engine.PenEntry
import app.mauri.sukrara.pen.engine.Question
import app.mauri.sukrara.pen.engine.Report
import app.mauri.sukrara.pen.engine.Seen
import app.mauri.sukrara.pen.engine.UndoRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.TimeZone

/**
 * The pen read's full-screen moment without its UI: which number is big (one injection, never a sum of injections),
 * what is a row, when it closes by itself, what Back saves, and the heads-up it closes into (#235: the moment owns the
 * screen openly and leaves fast; the heads-up keeps *Undo*).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PenMomentTest {
    private val now = 1_792_497_600L
    private val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    private fun text() = PenCardText(ctx)

    private val undo = UndoRecord("P1", emptyList(), emptyMap())

    private fun entry(
        id: String,
        a: Double,
        minAgo: Long = 0,
        pd: List<PdDose>? = null,
        pr: Double? = null,
        k: String = "rapid",
    ) = PenEntry(id, k, a, now - minAgo * 60, u = 1, pen = "P1", pd = pd, pr = pr)

    private fun done(
        report: Report,
        entries: List<PenEntry> = emptyList(),
        ledger: Ledger = Ledger(),
        undo: UndoRecord = this.undo,
        last: PenEntry? = null,
    ) = PenReadState(PenReadState.Stage.Done, "P1", report, undo, entries = entries, ledger = ledger, last = last)

    private fun moment(
        st: PenReadState,
        canUndo: Boolean = true,
    ) = PenMoment.of(st, text().card(st), text(), canUndo)

    private val dosesQuestion =
        Ledger(
            mapOf(
                "P1" to
                    Pen(
                        "P1",
                        since = 0,
                        first = 0,
                        doses =
                            mapOf(
                                "k1" to Seen(now - 41 * 60, 1.0, PenEngine.QUESTION, q = "q1", p = true),
                                "k2" to Seen(now - 40 * 60, 1.5, PenEngine.QUESTION, q = "q1"),
                            ),
                    ),
            ),
            listOf(Question("q1", "P1", PenEngine.DOSES, listOf("k1", "k2"), at = now)),
        )

    @Before fun utc() {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
    }

    @Test fun oneInjectionIsTheBigNumberWithItsPrimingApart() {
        val e = entry("a", 8.5, pd = listOf(PdDose(now - 120, 1.0, p = true), PdDose(now - 100, 0.5, p = true), PdDose(now, 8.5)), pr = 1.5)
        val m = moment(done(Report("P1", created = listOf("a")), listOf(e)))
        assertEquals(PenMoment.Stage.Dose, m.stage)
        assertEquals(8.5, m.big!!.a, 0.0)
        assertEquals(1, m.injections)
        assertTrue("a single injected dose has no doses block", m.doses.isEmpty())
        assertEquals(1.5, m.primed!!, 0.0)
        assertTrue(m.earlier.isEmpty())
        assertTrue(m.undo)
        assertFalse(m.asks)
    }

    /** The owner's rule: two injections are two numbers, the newest large, the other its own row; never 10u. */
    @Test fun twoInjectionsShowTheNewestLargeAndTheOtherAsARowNeverTheirSum() {
        val older = entry("a", 6.0, minAgo = 190)
        val newer = entry("b", 4.0, minAgo = 2)
        val m = moment(done(Report("P1", created = listOf("a", "b")), listOf(older, newer)))
        assertEquals(4.0, m.big!!.a, 0.0)
        assertEquals(2, m.injections)
        assertEquals(listOf("a"), m.earlier.map { it.id })
        assertTrue(m.doses.isEmpty())
    }

    @Test fun aBigReadListsEveryEarlierInjectionNewestFirstAndOffersReview() {
        val es = listOf(entry("a", 6.0, minAgo = 5 * 1440), entry("c", 4.0, minAgo = 3), entry("b", 5.0, minAgo = 2 * 1440))
        val m = moment(done(Report("P1", created = listOf("a", "b", "c"), bigSince = now - 5 * 86400), es))
        assertEquals(4.0, m.big!!.a, 0.0)
        assertEquals(listOf("b", "a"), m.earlier.map { it.id })
        assertEquals(listOf(PenAction.Review("P1")), m.answers)
        assertTrue("Review stays until pressed", m.asks)
    }

    /** A top-up inside one injection (within *One injection*): one number, its doses each with their time. */
    @Test fun aTopUpIsOneInjectionWithItsDosesAndTheNewOneMarked() {
        val first = PdDose(now - 12 * 60, 8.5)
        val topUp = PdDose(now - 5 * 60, 1.0)
        val before = entry("a", 8.5, minAgo = 12, pd = listOf(first))
        val grew = entry("a", 9.5, minAgo = 12, pd = listOf(first, topUp))
        val st =
            done(
                Report("P1", updated = listOf("a"), logged = 1.0),
                listOf(grew),
                undo =
                    UndoRecord(
                        "P1",
                        emptyList(),
                        mapOf("a" to before),
                    ),
            )
        val m = moment(st)
        assertEquals(9.5, m.big!!.a, 0.0)
        assertEquals(listOf(8.5, 1.0), m.doses.map { it.a })
        assertEquals(listOf(false, true), m.doses.map { it.new })
        assertTrue(m.earlier.isEmpty())
    }

    @Test fun aLoggedDoseThatAlsoAsksKeepsTheNumberAndTheQuestionAsRows() {
        val m = moment(done(Report("P1", created = listOf("a"), asked = listOf("q1")), listOf(entry("a", 8.5)), dosesQuestion))
        assertEquals(PenMoment.Stage.Dose, m.stage)
        assertTrue(m.isQuestion)
        assertEquals(listOf(PenMoment.Label.SmallPriming, PenMoment.Label.Injected), m.rows.map { it.label })
        assertTrue(m.answers.first() is PenAction.Suggest)
        assertTrue(m.asks)
    }

    @Test fun aQuestionAloneHasNoBigNumberItsDosesAreRows() {
        val m = moment(done(Report("P1", asked = listOf("q1")), ledger = dosesQuestion))
        assertEquals(PenMoment.Stage.Question, m.stage)
        assertNull(m.big)
        assertEquals(listOf(1.0, 1.5), m.rows.map { it.a })
        assertTrue("its line is the rows, not text", m.lines.isEmpty())
    }

    @Test fun aSameInjectionQuestionShowsThePensInjectionAndTheTypedOne() {
        val l =
            Ledger(
                mapOf("P1" to Pen("P1", since = 0, first = 0, doses = mapOf("k1" to Seen(now - 20 * 60, 8.5, "question", q = "q2")))),
                listOf(Question("q2", "P1", PenEngine.MATCH_Q, listOf("k1"), listOf("t1"), at = now)),
            )
        val typed = PenEntry("t1", "rapid", 8.0, now - 25 * 60, u = 1, o = "phone")
        val st = PenReadState(PenReadState.Stage.Done, "P1", Report("P1", asked = listOf("q2")), undo, ledger = l, log = listOf(typed))
        val m = moment(st)
        assertEquals(listOf(PenMoment.Label.FromPen, PenMoment.Label.Typed), m.rows.map { it.label })
        assertEquals(listOf(8.5, 8.0), m.rows.map { it.a })
    }

    @Test fun nothingNewShowsTheLastInjectionAsARow() {
        val last = entry("z", 4.5, minAgo = 182)
        val m = moment(done(Report("P1"), last = last))
        assertEquals(PenMoment.Stage.Message, m.stage)
        assertEquals(last, m.last)
        assertTrue(m.lines.isEmpty())
        assertFalse(m.asks)
    }

    @Test fun theFieldsAreTheOtherTwoKindsInTheKindsOrder() {
        val usual = KindOrder.USUAL
        assertEquals(listOf(TreatmentKind.LongInsulin, TreatmentKind.Carbs), PenMoment.fields("rapid", usual))
        assertEquals(listOf(TreatmentKind.RapidInsulin, TreatmentKind.Carbs), PenMoment.fields("long", usual))
        // after a rapid pen: long-acting first (THE order), carbs first while low
        val afterPen = KindOrder.of(KindFacts.NONE.copy(pen = PenReadAt(TreatmentKind.RapidInsulin, now)), now)
        assertEquals(listOf(TreatmentKind.LongInsulin, TreatmentKind.Carbs), PenMoment.fields("rapid", afterPen))
        val low = KindOrder.of(KindFacts(55, 70.0, emptySet()), now)
        assertEquals(listOf(TreatmentKind.Carbs, TreatmentKind.LongInsulin), PenMoment.fields("rapid", low))
    }

    @Test fun aPlainResultClosesByItselfUnlessTypingAskingOrTalkBack() {
        val logged = moment(done(Report("P1", created = listOf("a")), listOf(entry("a", 8.5))))
        assertEquals(PenMoment.CLOSE_MS, PenMoment.closeAfter(logged, typing = false, touchExploration = false))
        // typing (or a focused field) stops the countdown: nothing typed is ever closed away
        assertNull(PenMoment.closeAfter(logged, typing = true, touchExploration = false))
        // never under TalkBack
        assertNull(PenMoment.closeAfter(logged, typing = false, touchExploration = true))
        // Android's accessibility timeout makes it longer, never shorter
        assertEquals(20_000L, PenMoment.closeAfter(logged, false, false) { 20_000L })
        assertEquals(PenMoment.CLOSE_MS, PenMoment.closeAfter(logged, false, false) { 1_000L })
        // the undone read and a failure close the same way
        assertEquals(PenMoment.CLOSE_MS, PenMoment.closeAfter(moment(PenReadState(PenReadState.Stage.Failed)), false, false))
        // a question, *Turn on* / *No*, *Review* and the read itself never close by themselves
        val asks = moment(done(Report("P1", asked = listOf("q1")), ledger = dosesQuestion))
        assertNull(PenMoment.closeAfter(asks, false, false))
        assertNull(PenMoment.closeAfter(moment(PenReadState(PenReadState.Stage.Reading)), false, false))
        assertNull(PenMoment.closeAfter(moment(PenReadState(PenReadState.Stage.Ask, "P1")), false, false))
    }

    @Test fun backWithSomethingTypedSavesIt() {
        assertEquals(PenMoment.Leave.Save, PenMoment.leave(typed = true))
        assertEquals(PenMoment.Leave.Close, PenMoment.leave(typed = false))
    }

    @Test fun undoIsOnTheMomentOnlyWhileTheReadCanBeUndone() {
        val st = done(Report("P1", created = listOf("a")), listOf(entry("a", 8.5)))
        assertTrue(moment(st).undo)
        assertFalse(moment(st, canUndo = false).undo)
        // once undone it says so (no number), and nothing is offered to undo again
        val undone = moment(st.copy(undone = true), canUndo = false)
        assertEquals(PenMoment.Stage.Message, undone.stage)
        assertFalse(undone.undo)
    }

    private class Posted {
        val posted = mutableListOf<Notification>()
        var cancelled = 0
        val ports =
            PenNotificationPorts(
                checkChannel = "pen.check",
                group = "info",
                post = { n -> posted += n },
                cancel = { cancelled++ },
            )
    }

    /** A read's result has no notification; only a question waits in *Pen doses to check*, and goes once answered. */
    @Test fun onlyAWaitingQuestionHasANotification() {
        val p = Posted()
        val notices = PenNotices(ctx, p.ports)
        notices.sync(dosesQuestion, emptyList())
        val n = p.posted.single()
        assertEquals("pen.check", n.channelId)
        assertEquals("Priming or injected?", n.extras.getString(Notification.EXTRA_TITLE))
        assertTrue(n.flags and Notification.FLAG_ONGOING_EVENT != 0)
        notices.sync(Ledger(), emptyList())
        assertEquals(1, p.cancelled)
    }
}
