// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.apple

import app.mauri.sukrara.pen.opennov.FakePen
import app.mauri.sukrara.pen.opennov.Hex
import app.mauri.sukrara.pen.opennov.Transcripts
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What Swift gets of a pen: the recorded exchange of Android's tests, 3u injected 66 s ago and 2u long before. */
class PenBookTest {
    private val now = 1_800_000_000L

    private val exchange =
        listOf(
            Transcripts.C_REPORT,
            "",
            Transcripts.D_INFO,
            Transcripts.S_INFO,
            Transcripts.T_XFER_OK,
            Transcripts.SEG_DATA_3,
            Transcripts.RLRQ,
        )

    private class Wire(
        private val pen: FakePen,
    ) : PenWire {
        var isPen = false
        var share = 0.0

        override fun send(command: String): String? =
            try {
                Hex.of(pen.transceive(Hex.bytes(command)))
            } catch (_: IOException) {
                null
            }

        override fun answered() {
            isPen = true
        }

        override fun came(share: Double) {
            this.share = share
        }
    }

    private val limits = PenLimits(2.0, 10, 30, 30, 45, 1.0, 25, 24)

    private fun book(kept: String? = null, entries: String = "[]", at: Long = now) =
        PenBook(kept, entries, limits, object : PenClock { override fun ms() = at * 1000 }) {}

    private fun PenBook.read(failAfter: Int = Int.MAX_VALUE) = read(Wire(FakePen(exchange, failAfter)))

    private fun of(json: String) = PenBook.JSON.decodeFromString<PenReadNow>(json)

    private fun changes(book: PenBook) = PenBook.JSON.decodeFromString<PenChanges>(assertNotNull(book.changes))

    /** The pen, checked and added; its record as it is stored. */
    private fun added(): PenChanges {
        val book = book()
        book.read()
        book.matches("EGDO2U", now)
        return changes(book)
    }

    @Test
    fun aModelNobodyHasTriedIsComparedWithItsDisplayFirst() {
        val wire = Wire(FakePen(exchange))
        val book = book()
        val read = of(book.read(wire))
        assertEquals("read", read.end)
        assertTrue(wire.isPen && wire.share == 1.0)
        assertTrue(read.needsCheck)
        assertEquals(3.0, read.pen?.shows?.units)
        assertEquals(now - 66, read.pen?.shows?.t)
        assertTrue(read.injections.isEmpty())
        // not the read that was shown
        assertTrue(of(book.matches("EGDO2U", now - 1)).needsCheck)

        val matched = of(book.matches("EGDO2U", now))
        assertFalse(matched.needsCheck)
        assertTrue(matched.isFirst && !matched.isKnown)
        assertEquals(2, matched.older)
        assertEquals(3.0, matched.offer?.units)
        assertTrue(changes(book).entries.isEmpty())
    }

    @Test
    fun theLastInjectionIsLoggedOnlyWhenItIsAskedFor() {
        val book = book()
        book.read()
        book.matches("EGDO2U", now)
        assertTrue(book.takeOffer())
        assertFalse(book.takeOffer())
        val injection = of(book.again()).injections.single()
        assertEquals(3.0, injection.units)
        assertEquals(now - 66, injection.t)
        val stored = changes(book)
        assertEquals("EGDO2U", stored.entries.single().pen)

        // read again: nothing new, and the last one is said
        val again = book(stored.ledger, PenBook.JSON.encodeToString(stored.entries), now + 60)
        val read = of(again.read())
        assertTrue(read.injections.isEmpty() && !read.isFirst)
        assertEquals(3.0, read.last?.units)
    }

    @Test
    fun aTypedDoseIsReplacedAndKeepsItsNote() {
        val typed = """[{"id":"typed","k":"rapid","a":3.0,"t":${now - 300},"n":"dinner","u":5,"o":"phone"}]"""
        val book = book(entries = typed)
        book.read()
        assertEquals("typed", of(book.matches("EGDO2U", now)).offer?.replaced?.id)
        book.takeOffer()
        val changes = changes(book)
        val entry = changes.entries.single()
        assertEquals(listOf("typed", "dinner", "EGDO2U"), listOf(entry.id, entry.n, entry.pen))
        assertEquals(3.0, of(book.again()).injections.single().replaced?.units)
    }

    /** What the offer says it replaces is what it does, whichever insulin the new pen is said to have. */
    @Test
    fun theOfferReplacesOnlyWhatIsOfThePensInsulin() {
        fun typed(id: String, kind: String) = """{"id":"$id","k":"$kind","a":3.0,"t":${now - 300},"u":5,"o":"phone"}"""
        val book = book(entries = "[${typed("meal", "rapid")},${typed("night", "long")}]")
        book.read()
        assertEquals("meal", of(book.matches("EGDO2U", now)).offer?.replaced?.id)
        assertTrue(book.setKind("EGDO2U", "long"))
        val read = of(book.again())
        assertEquals(listOf("long", "long", "night"), listOf(read.pen?.kind, read.offer?.kind, read.offer?.replaced?.id))
        assertTrue(book.takeOffer())
        assertEquals("night", changes(book).entries.single().id)
    }

    @Test
    fun whatBrokeOffLeavesNothing() {
        val whole = FakePen(exchange)
        val book = book()
        book.read(Wire(whole))
        for (after in listOf(0, 2)) {
            val lost = book()
            assertEquals("lost", of(lost.read(after)).end)
            assertNull(lost.changes)
        }
        for (after in listOf(6, whole.commands / 2, whole.commands - 8)) {
            val broken = book()
            assertEquals("brokeOff", of(broken.read(after)).end)
            assertNull(broken.changes)
        }
    }

    @Test
    fun aCardIsNoPen() {
        val card =
            object : PenWire {
                override fun send(command: String) = "6A82"

                override fun answered() = error("it is no pen")

                override fun came(share: Double) = Unit
            }
        assertEquals("notAPen", of(book().read(card)).end)
    }

    @Test
    fun aPenIsNamedCorrectedAndForgotten() {
        val pen = added()
        val book = book(pen.ledger)
        assertTrue(book.rename("EGDO2U", " Dinner "))
        assertTrue(book.setKind("EGDO2U", "long"))
        assertTrue(book.setLook("EGDO2U", "novopen-6-blue"))
        assertFalse(book.setLook("EGDO2U", "a pencil"))
        assertFalse(book.rename("another", "x"))
        val now = PenBook.JSON.decodeFromString<PensNow>(book.now()).pens.single()
        assertEquals(listOf("Dinner", "long", "novopen-6-blue", "ok"), listOf(now.name, now.kind, now.look, now.check))

        // one of its sessions by hand, then its dose is priming after all: it leaves the log
        val session = PenBook.JSON.decodeFromString<List<PenSessionNow>>(book.sessions("EGDO2U")).first()
        assertEquals("Before", session.status)
        assertTrue(book.logDoses("EGDO2U", session.doses.map { it.key }, emptyList(), null))
        val entry = changes(book).entries.single()
        assertEquals("long", entry.k)
        assertContains(assertNotNull(book.entry(entry.id)), "\"version\":${entry.u}")
        assertFalse(book.correct(entry.id, entry.u - 1, listOf("0")))
        assertTrue(book.correct(entry.id, entry.u, listOf("0")))
        assertTrue(changes(book).entries.single().del)

        assertTrue(book.forget("EGDO2U"))
        assertTrue(PenBook.JSON.decodeFromString<PensNow>(book.now()).pens.isEmpty())
    }

    @Test
    fun whatIsNearIsNamedOldestFirstAndOnlyOfThatInsulin() {
        fun e(id: String, k: String, t: Long, pen: String?) =
            """{"id":"$id","k":"$k","a":4.0,"t":$t,"u":1,"o":"phone"${pen?.let { ""","pen":"$it"""" }.orEmpty()}}"""
        val log =
            listOf(e("late", "rapid", now + 60, "P"), e("early", "rapid", now - 60, "P"), e("long", "long", now, "P"), e("typed", "rapid", now, null))
        val near = PenBook.near(log.joinToString(",", "[", "]"), "rapid", now, limits)
        assertEquals(listOf("early", "late"), PenBook.JSON.decodeFromString<List<PenTypedNow>>(near).map { it.id })
    }
}
