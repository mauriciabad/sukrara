// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.pen

import android.app.Notification
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.pen.engine.Ledger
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
 * #235: which pen results arrive as the heads-up notification (never blocking the app behind) and which keep the card
 * (they ask something), and what the notification says and offers.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PenShowTest {
    private val now = 1_792_497_600L
    private val ctx get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    private fun text() = PenCardText(ctx)

    private val undo = UndoRecord("P1", emptyList(), emptyMap())

    private fun logged(a: Double = 8.5) = PenEntry("a", "rapid", a, now, u = 1, pen = "P1")

    private fun done(
        report: Report,
        entries: List<PenEntry> = emptyList(),
        ledger: Ledger = Ledger(),
    ) = PenReadState(PenReadState.Stage.Done, "P1", report, undo, entries = entries, ledger = ledger)

    private fun show(
        st: PenReadState,
        blocked: Boolean = false,
    ) = PenShow.of(st, text().card(st), blocked)

    @Before fun utc() {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
    }

    @Test fun aLoggedReadIsANotification() {
        assertEquals(PenShow.Notification, show(done(Report("P1", created = listOf("a")), listOf(logged()))))
    }

    @Test fun nothingNewAFailureAndAnUnusablePenAreNotifications() {
        assertEquals(PenShow.Notification, show(done(Report("P1"))))
        assertEquals(PenShow.Notification, show(PenReadState(PenReadState.Stage.Failed)))
        assertEquals(PenShow.Notification, show(PenReadState(PenReadState.Stage.Untested, "P1", notUsable = true)))
    }

    @Test fun aNewPenWithoutAQuestionIsANotification() {
        val l = Ledger(mapOf("P1" to Pen("P1", since = now, first = now)))
        assertEquals(PenShow.Notification, show(done(Report("P1", first = true), ledger = l)))
    }

    @Test fun whatAsksSomethingKeepsTheCard() {
        // Ask: *Turn on* / *No*
        assertEquals(PenShow.Card, show(PenReadState(PenReadState.Stage.Ask, "P1")))
        // an untested pen: *Check it*
        assertEquals(PenShow.Card, show(PenReadState(PenReadState.Stage.Untested, "P1")))
        // a big read: *Review*
        val big = done(Report("P1", created = listOf("a"), bigSince = now - 5 * 86400), listOf(logged()))
        assertEquals(PenShow.Card, show(big))
        // a question: *Log 1.5u* / *All priming*, also next to a logged injection
        val seen = mapOf("k1" to Seen(now - 60, 1.5, PenEngine.REVIEW, q = "q1"))
        val l =
            Ledger(
                mapOf("P1" to Pen("P1", since = 0, first = 0, doses = seen)),
                listOf(Question("q1", "P1", PenEngine.DOSES, listOf("k1"), at = now)),
            )
        assertEquals(PenShow.Card, show(done(Report("P1", asked = listOf("q1")), ledger = l)))
        assertEquals(PenShow.Card, show(done(Report("P1", created = listOf("a"), asked = listOf("q1")), listOf(logged()), l)))
    }

    @Test fun theReadItselfShowsOnTheCard() {
        assertEquals(PenShow.Card, show(PenReadState(PenReadState.Stage.Reading)))
    }

    @Test fun blockedNotificationsFallBackToTheCard() {
        assertEquals(PenShow.Card, show(done(Report("P1", created = listOf("a")), listOf(logged())), blocked = true))
        assertEquals(PenShow.Card, show(PenReadState(PenReadState.Stage.Failed), blocked = true))
    }

    private class Posted {
        val posted = mutableListOf<Notification>()
        var cancelled = 0
        val ports =
            PenNotificationPorts(
                readsChannel = "pen.reads",
                checkChannel = "pen.check",
                group = "info",
                post = { _, n -> posted += n },
                cancel = { cancelled++ },
            )
    }

    @Test fun theNotificationSaysTheResultOffersUndoAndAddTreatmentAndPeeksEveryRead() {
        val p = Posted()
        PenNotices(ctx, p.ports).read(done(Report("P1", created = listOf("a")), listOf(logged())), canUndo = true)
        val n = p.posted.single()
        assertEquals("pen.reads", n.channelId)
        assertEquals("8.5u logged", n.extras.getString(Notification.EXTRA_TITLE))
        // TalkBack hears units, not "8.5u"
        assertTrue(n.tickerText.toString(), n.tickerText.toString().startsWith("8.5 units logged"))
        assertEquals(listOf("Undo", "Add treatment"), n.actions.map { it.title.toString() })
        assertEquals(0, n.flags and Notification.FLAG_ONLY_ALERT_ONCE)
        assertEquals(Notification.VISIBILITY_PRIVATE, n.visibility)
        assertEquals("Pen read", n.publicVersion.extras.getString(Notification.EXTRA_TITLE))
    }

    @Test fun aReadThatCantBeUndoneAnyMoreHasNoUndo() {
        val p = Posted()
        PenNotices(ctx, p.ports).read(done(Report("P1", created = listOf("a")), listOf(logged())), canUndo = false)
        assertEquals(
            listOf("Add treatment"),
            p.posted
                .single()
                .actions
                .map { it.title.toString() },
        )
    }

    @Test fun aFailureOrNothingNewOnlySaysSo() {
        val p = Posted()
        val notices = PenNotices(ctx, p.ports)
        notices.read(PenReadState(PenReadState.Stage.Failed), canUndo = false)
        notices.read(done(Report("P1")), canUndo = false)
        assertEquals("Couldn't read the pen", p.posted[0].extras.getString(Notification.EXTRA_TITLE))
        assertEquals(Notification.CATEGORY_ERROR, p.posted[0].category)
        assertNull(p.posted[0].actions)
        assertNull(p.posted[1].actions)
    }

    @Test fun anUndoneReadSaysSoInPlace() {
        val p = Posted()
        PenNotices(ctx, p.ports).undone()
        val n = p.posted.single()
        assertEquals("Undone", n.extras.getString(Notification.EXTRA_TITLE))
        assertFalse(n.flags and Notification.FLAG_ONLY_ALERT_ONCE == 0)
    }
}
