// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.pen

import android.nfc.NfcAdapter
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.pen.engine.PenRules
import app.mauri.sukrara.pen.opennov.FakePen
import app.mauri.sukrara.pen.opennov.NotAPenException
import app.mauri.sukrara.pen.opennov.PenDose
import app.mauri.sukrara.pen.opennov.PenRead
import app.mauri.sukrara.pen.opennov.Transcripts
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.time.Instant

/** A tag held to the phone, from its first command to what is shown and what the diagnostic log says (#234). */
class PenTagReadTest {
    private val clock = FakeClock(Instant.parse("2026-10-20T13:30:00Z"))
    private var ledger: String? = null
    private var full = false
    private var reading = PenReading.On
    private val pens =
        Pens(
            log =
                object : PenLog {
                    override suspend fun ledger() = ledger

                    override suspend fun all() = emptyList<app.mauri.sukrara.core.model.storage.TreatmentRecord>()

                    override fun canWrite() = true

                    override suspend fun commit(
                        ledger: String,
                        records: List<app.mauri.sukrara.core.model.storage.TreatmentRecord>,
                    ) {
                        if (full) throw IOException("no space left")
                        this@PenTagReadTest.ledger = ledger
                    }
                },
            clock = clock,
            rules = { PenRules() },
            available = { true },
            reading = { reading },
            setReading = { reading = it },
        )
    private val lines = mutableListOf<String>()
    private var ms = 0L
    private val told = mutableListOf<PenReadState>()
    private val read = PenTagRead(pens, { told += it }, { lines += it }, { ms }, notSaved = {})
    private val felt = mutableListOf<PenHaptics.Moment>()
    private var shown = 0

    private fun pen(
        serial: String = "AB1234567",
        vararg doses: Double = doubleArrayOf(4.5),
    ): PenRead {
        val now = clock.instant.epochSecond
        return PenRead(
            serial,
            "NovoPen",
            now,
            1_000_000,
            doses.mapIndexed { i, u -> PenDose(1_000L + i, now - 86_400 + i, u, 0x08000000) },
        )
    }

    /** A whole read: it answers, sends its doses, and takes two seconds. */
    private fun whole(p: PenRead) =
        PenTagRead.Exchange { onSelected, progress, stopBefore ->
            ms += 40
            onSelected()
            stopBefore(p.serial)
            progress(1f)
            ms += 2_000
            p
        }

    private suspend fun tap(
        exchange: PenTagRead.Exchange,
        way: PenWay = PenWay.Open,
        check: String? = null,
    ) = read.read(way, exchange, check, { felt += it }) { shown++ }

    @Test fun aPenIsReadShownAndSaidWithoutItsSerialOrDoses() =
        runTest {
            val r = tap(whole(pen())) as TagRead.Shown
            assertEquals(PenReadState.Stage.Done, r.state.stage)
            assertEquals(1, shown)
            assertEquals(listOf(PenHaptics.Moment.Tap, PenHaptics.Moment.Segment), felt)
            assertEquals(PenHaptics.Moment.Success, r.feel)
            assertEquals(listOf(r.state), told)
            assertEquals("pen tap, Sukrara open, read, answered after 40 ms, 2040 ms in all", lines.single())
        }

    @Test fun theSamePenStillThereNeverReplacesItsResult() =
        runTest {
            tap(whole(pen()))
            val result = pens.read.value
            ms += 500
            // the result's window took the reader over and found it again
            assertEquals(TagRead.Nothing, tap(whole(pen()), PenWay.Moment))
            // or found it while it was being lifted
            val lifted = PenTagRead.Exchange { onSelected, _, _ -> onSelected().let { throw IOException("Tag was lost.") } }
            felt.clear()
            assertEquals(TagRead.Nothing, tap(lifted, PenWay.Moment))
            assertEquals("a touch, never a failure after a good read", listOf(PenHaptics.Moment.Tap), felt)
            assertEquals(result, pens.read.value)
            assertEquals(1, shown)
            // a while later it is a new tap: nothing new
            ms += PenTagRead.SAME_MS + 2_100
            assertEquals(PenHaptics.Moment.Nothing, (tap(whole(pen())) as TagRead.Shown).feel)
        }

    /** The countdown lasts as long as the pen is left alone: without the window's close it came back for ever. */
    @Test fun aPenLeftOnThePhoneIsNotReadAgainWhenItsResultCloses() =
        runTest {
            tap(whole(pen()))
            val result = pens.read.value
            ms += 500
            tap(whole(pen()), PenWay.Moment)
            repeat(3) {
                // the countdown and the close, then the page behind finds the pen
                ms += PenMoment.CLOSE_MS + 320
                read.resultLeft()
                ms += 600
                assertEquals(TagRead.Nothing, tap(whole(pen())))
            }
            assertEquals("its Undo stays", result, pens.read.value)
            assertEquals(1, shown)
            assertEquals(1, told.size)
            assertEquals("pen tap, Sukrara open, the pen just read, nothing new, answered after 40 ms, 2040 ms in all", lines.last())
        }

    @Test fun anInjectionGivenWhileTheResultShowsIsLoggedAtTheNextTap() =
        runTest {
            tap(whole(pen()))
            ms += 5_000
            clock.instant = clock.instant.plusSeconds(60)
            val r = tap(whole(pen(doses = doubleArrayOf(4.5, 6.0))), PenWay.Moment) as TagRead.Shown
            assertEquals(2, shown)
            assertEquals(PenReadState.Stage.Done, r.state.stage)
            assertEquals(r.state, pens.read.value)
            // the pen's clock started again: its doses can't be compared, so it is said
            ms += 1_000
            val reset = pen(doses = doubleArrayOf()).copy(penRelNow = 5)
            assertTrue(tap(whole(reset), PenWay.Moment) is TagRead.Shown)
        }

    @Test fun aReadThatCouldNotBeSavedIsTriedAgainAtOnce() =
        runTest {
            full = true
            repeat(2) {
                ms += 500
                val r = tap(whole(pen())) as TagRead.Shown
                assertEquals(PenReadState.Stage.Failed, r.state.stage)
                assertEquals(PenHaptics.Moment.Failure, r.feel)
                assertEquals(it + 1, shown)
                assertEquals("pen tap, Sukrara open, read, but it couldn't be saved, answered after 40 ms, 2040 ms in all", lines[it])
            }
            full = false
            ms += 500
            assertEquals(PenReadState.Stage.Done, (tap(whole(pen())) as TagRead.Shown).state.stage)
            assertEquals(3, shown)
        }

    @Test fun theOtherPenOfAMealIsReadRightAfterTheFirst() =
        runTest {
            tap(whole(pen()))
            ms += 1_000
            val r = tap(whole(pen("CD7654321")), PenWay.Moment) as TagRead.Shown
            assertEquals("CD7654321", r.state.serial)
            assertEquals(2, shown)
        }

    @Test fun theOtherPenBreakingOffEarlyIsFeltAndLeavesTheResult() =
        runTest {
            tap(whole(pen()))
            val result = pens.read.value
            felt.clear()
            ms += 3_000
            assertEquals(
                TagRead.Nothing,
                tap({ onSelected, _, _ -> onSelected().let { throw IOException("Tag was lost.") } }, PenWay.Moment),
            )
            assertEquals(listOf(PenHaptics.Moment.Failure), felt)
            assertEquals(result, pens.read.value)
            assertTrue(lines.last().contains("broke off"))
        }

    /** The first tap's question answered *Turn on*, but the save failed: the pen held again shows it, and its *Turn on* works. */
    @Test fun aReadThatStillAsksIsReadAgainAtOnce() =
        runTest {
            reading = PenReading.Ask
            repeat(2) {
                ms += 500
                val r = tap(whole(pen())) as TagRead.Shown
                assertEquals(PenReadState.Stage.Ask, r.state.stage)
                assertEquals(it + 1, shown)
            }
        }

    @Test fun aLostTagIsSilentButInTheLog() =
        runTest {
            val lost =
                PenTagRead.Exchange { _, _, _ ->
                    ms += 12
                    throw LostTagException(LostTagException.Step.Connecting, IOException("Tag was lost."))
                }
            assertEquals(TagRead.Lost, tap(lost, PenWay.Android, "its NDEF check failed"))
            assertNull(pens.read.value)
            assertEquals(0, shown)
            assertTrue(felt.isEmpty())
            assertEquals(
                "pen tap, through Android, its NDEF check failed, lost before it answered (connecting, IOException), 12 ms in all",
                lines.single(),
            )
        }

    @Test fun aCardIsSilentAndAPenThatBreaksOffSaysSo() =
        runTest {
            assertEquals(TagRead.Nothing, tap({ _, _, _ -> throw NotAPenException() }))
            assertEquals("pen tap, Sukrara open, not a pen, 0 ms in all", lines.single())
            assertNull(pens.read.value)
            val r = tap({ onSelected, _, _ -> onSelected().let { throw IOException("write failed") } }) as TagRead.Shown
            assertEquals(PenReadState.Stage.Failed, r.state.stage)
            assertEquals(PenHaptics.Moment.Failure, r.feel)
            // still held there, it is read again at once: a failure is no read to leave alone
            assertEquals(PenReadState.Stage.Done, (tap(whole(pen())) as TagRead.Shown).state.stage)
        }

    @Test fun aKnownPenShowsWithItsPictureWhileItIsRead() =
        runTest {
            pens.onRead(pen())
            pens.update("AB1234567") { it.copy(look = "novopen-echo-plus-red") }
            val during = mutableListOf<PenReadState?>()
            tap({ onSelected, _, stopBefore ->
                onSelected()
                during += pens.read.value
                stopBefore("AB1234567")
                during += pens.read.value
                pen()
            })
            assertEquals(listOf("other", "novopen-echo-plus-red"), during.map { it!!.look.id })
            assertEquals(listOf(null, "AB1234567"), during.map { it!!.serial })
        }

    private val answers =
        listOf(
            Transcripts.C_REPORT,
            "",
            Transcripts.D_INFO,
            Transcripts.S_INFO,
            Transcripts.T_XFER_OK,
            Transcripts.SEG_DATA_3,
            Transcripts.RLRQ,
        )

    private fun lostStep(
        connect: () -> Unit,
        pen: FakePen,
    ): LostTagException.Step? =
        try {
            PenTag.exchange(connect, pen::transceive, log = {})
            null
        } catch (e: LostTagException) {
            e.step
        }

    /** The reader takes a lost tag during the selection for "not a pen" (it swallows the exception): told apart here. */
    @Test fun aTagLostBeforeItAnsweredIsNeverNotAPen() {
        assertEquals(LostTagException.Step.Connecting, lostStep({ throw IOException("Tag was lost.") }, FakePen(answers)))
        // `Tag … is out of date`: Android's tag is another one by now
        assertEquals(LostTagException.Step.Connecting, lostStep({ throw SecurityException("out of date") }, FakePen(answers)))
        for (n in 0..3) assertEquals("after $n commands", LostTagException.Step.Asking, lostStep({}, FakePen(answers, failAfter = n)))
        assertNull(lostStep({}, FakePen(answers)))
        try {
            PenTag.exchange({}, { byteArrayOf(0x6A, 0x82.toByte()) }, log = {})
            fail()
        } catch (e: IOException) {
            assertTrue("a bank card answers that it has no such app", e is NotAPenException)
        }
    }

    @Test fun outcomes() {
        val lost = LostTagException(LostTagException.Step.Asking, IOException())
        assertEquals(PenTag.Outcome.Pen, PenTag.outcome(true, null))
        assertEquals(PenTag.Outcome.Lost, PenTag.outcome(false, lost))
        assertEquals(PenTag.Outcome.NotPen, PenTag.outcome(false, NotAPenException()))
        assertEquals(PenTag.Outcome.Failed, PenTag.outcome(true, IOException()))
    }

    /** Paying with the phone stays on for whoever reads no pens; a tapped sensor keeps its way in only where it is on. */
    @Test fun whatSukraraLooksFor() {
        assertNull(PenSearch.flags(pens = false, sensors = false))
        assertNull(PenSearch.flags(pens = false, sensors = true))
        val pens = PenSearch.flags(pens = true, sensors = false)!!
        assertEquals(0, pens and NfcAdapter.FLAG_READER_NFC_V)
        for (flags in listOf(pens, PenSearch.flags(pens = true, sensors = true)!!)) {
            assertTrue(flags and NfcAdapter.FLAG_READER_NFC_A != 0)
            assertTrue(flags and NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK != 0)
        }
        assertTrue(PenSearch.flags(pens = true, sensors = true)!! and NfcAdapter.FLAG_READER_NFC_V != 0)
    }
}
