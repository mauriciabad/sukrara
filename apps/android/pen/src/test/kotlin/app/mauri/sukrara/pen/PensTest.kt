// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.pen

import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.pen.engine.Ledger
import app.mauri.sukrara.pen.engine.PenEngine
import app.mauri.sukrara.pen.engine.PenRules
import app.mauri.sukrara.pen.opennov.PenDose
import app.mauri.sukrara.pen.opennov.PenRead
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** The runtime around the engine: storage round trip, Ask, untested pens, the role gate, undo validity, stale answers. */
class PensTest {
    private val clock = FakeClock(Instant.parse("2026-10-20T13:30:00Z"))
    private val start = clock.instant.epochSecond

    /**
     * The database as it behaves: one commit = the ledger and its entries, last writer wins on `modifiedAt`, creator
     * kept; the pen sees insulin and pen entries only.
     */
    private class Log : PenLog {
        val records = linkedMapOf<String, TreatmentRecord>()
        var ledger: String? = null
        var writer = true

        /** The next commit: 1 = refused, nothing stored; 2 = stored, then an error all the same. */
        var fails = 0

        /** Each commit's entry ids, in order (one commit per pen change). */
        val commits = mutableListOf<List<String>>()

        override suspend fun ledger() = ledger

        override suspend fun all() =
            records.values.filter {
                it.penJson != null || it.treatment.kind == TreatmentKind.RapidInsulin || it.treatment.kind == TreatmentKind.LongInsulin
            }

        override fun canWrite() = writer

        override suspend fun commit(
            ledger: String,
            records: List<TreatmentRecord>,
        ) {
            val how = fails.also { fails = 0 }
            if (how == 1) throw IllegalStateException("refused")
            commits += records.map { it.treatment.id }
            this.ledger = ledger
            records.forEach(::store)
            if (how == 2) throw IllegalStateException("after it was stored")
        }

        fun store(record: TreatmentRecord) {
            val old = records[record.treatment.id]
            if (old != null && old.treatment.modifiedAt >= record.treatment.modifiedAt) return
            records[record.treatment.id] = record.copy(creator = old?.creator ?: "wearer", author = "wearer")
        }

        fun live() = records.values.filter { !it.treatment.deleted }
    }

    private val log = Log()
    private var reading = PenReading.On
    private var wearer = true
    private var noticesFail = false

    private val pens =
        Pens(
            log = log,
            clock = clock,
            rules = { PenRules() },
            available = { wearer },
            reading = { reading },
            setReading = { reading = it },
            changed = { if (noticesFail) throw IllegalStateException("no notifications") },
        )

    /** A pen whose clock started 400 days ago; doses at [minutes] before now with [units]. */
    private fun read(vararg doses: Pair<Int, Double>): PenRead {
        val penNow = 400 * 86400L
        return PenRead(
            serial = "AB1234567",
            model = "NovoPen",
            scanTime = clock.instant.epochSecond,
            penRelNow = penNow + (clock.instant.epochSecond - start),
            doses =
                doses.map { (min, u) ->
                    val t = start - min * 60L
                    PenDose(relTime = penNow - (start - t), time = t, units = u, flags = 0x08000000)
                },
        )
    }

    @Test fun aRescanKeepsOneEntryAndAGrowingSessionUpdatesIt() =
        runTest {
            // the first scan logs nothing older than itself: read once, then inject
            pens.onRead(read(600 to 4.5))
            clock.instant = clock.instant.plusSeconds(600)
            val first = pens.onRead(read(600 to 4.5, -8 to 1.0, -9 to 8.5))!!
            assertEquals(1, first.report!!.created.size)
            val entry = log.live().single()
            assertEquals(8.5, entry.treatment.amount, 0.0)
            assertTrue(entry.penJson!!.contains("\"pr\":1.0"))
            // the same doses again: nothing changes (the engine's own `u` came back from storage unchanged)
            clock.instant = clock.instant.plusSeconds(60)
            val again = pens.onRead(read(600 to 4.5, -8 to 1.0, -9 to 8.5))!!
            assertTrue(again.report!!.created.isEmpty() && again.report!!.updated.isEmpty())
            // a top-up in the same session updates the same entry, never a second one
            clock.instant = clock.instant.plusSeconds(60)
            pens.onRead(read(600 to 4.5, -8 to 1.0, -9 to 8.5, -11 to 1.0))
            assertEquals(
                9.5,
                log
                    .live()
                    .single()
                    .treatment.amount,
                0.0,
            )
        }

    @Test fun aReadRefusedOrStoredWithAnErrorIsLoggedOnceWhenItIsReadAgain() =
        runTest {
            pens.onRead(read(600 to 4.5))
            clock.instant = clock.instant.plusSeconds(600)
            for (how in 1..2) {
                val before = log.live().size
                val doses = arrayOf(600 to 4.5, -8 to 8.5, -30 to 6.0).take(how + 1).toTypedArray()
                log.fails = how
                assertTrue(runCatching { pens.onRead(read(*doses)) }.isFailure)
                assertEquals(before + how - 1, log.live().size)
                pens.onRead(read(*doses))
                assertEquals("logged once", before + 1, log.live().size)
                clock.instant = clock.instant.plusSeconds(1500)
            }
            assertEquals(listOf(8.5, 6.0), log.live().map { it.treatment.amount })
        }

    @Test fun aRefusedChangeLeavesTheUndoOfTheReadOnTheScreen() =
        runTest {
            pens.onRead(read(600 to 4.5))
            clock.instant = clock.instant.plusSeconds(600)
            val shown = pens.onRead(read(600 to 4.5, -8 to 8.5))!!
            log.fails = 1
            clock.instant = clock.instant.plusSeconds(60)
            assertTrue(runCatching { pens.onRead(read(600 to 4.5, -8 to 8.5)) }.isFailure)
            assertTrue(pens.canUndo(shown.undo))
        }

    /** Said as failed, a stored dose would be typed again by hand. */
    @Test fun aStoredReadIsShownAlsoWhenItsNotificationsFail() =
        runTest {
            pens.onRead(read(600 to 4.5))
            clock.instant = clock.instant.plusSeconds(600)
            noticesFail = true
            assertEquals(1, pens.onRead(read(600 to 4.5, -8 to 8.5))!!.entries.size)
        }

    @Test fun askHoldsTheReadAndLogsNothingUntilTurnOn() =
        runTest {
            reading = PenReading.Ask
            pens.onRead(read(600 to 4.5))
            assertEquals(PenReadState.Stage.Ask, pens.read.value!!.stage)
            assertTrue(log.records.isEmpty())
            pens.turnOn()
            assertEquals(PenReading.On, reading)
            assertEquals(PenReadState.Stage.Done, pens.read.value!!.stage)
            assertTrue(
                pens.ledger.value.pens
                    .containsKey("AB1234567"),
            )
        }

    @Test fun aTurnOnThatCouldNotBeSavedCanBeTriedAgain() =
        runTest {
            reading = PenReading.Ask
            pens.onRead(read(600 to 4.5))
            log.fails = 1
            assertTrue(runCatching { pens.turnOn() }.isFailure)
            assertEquals("its card stays", PenReadState.Stage.Ask, pens.read.value!!.stage)
            assertTrue(pens.turnOn())
            assertEquals(PenReadState.Stage.Done, pens.read.value!!.stage)
            assertTrue(log.ledger!!.contains("AB1234567"))
            // a phone that can't log it never says that it did
            reading = PenReading.Ask
            pens.onRead(read(600 to 4.5))
            log.writer = false
            assertFalse(pens.turnOn())
        }

    @Test fun declineTurnsReadingOffAndDropsTheRead() =
        runTest {
            reading = PenReading.Ask
            pens.onRead(read(600 to 4.5))
            pens.decline()
            assertEquals(PenReading.Off, reading)
            assertNull(pens.onRead(read(600 to 4.5)))
            assertTrue(
                pens.ledger.value.pens
                    .isEmpty(),
            )
        }

    @Test fun anUntestedPenLogsNothing() =
        runTest {
            // whole units only: not an Echo Plus
            val r = read(-5 to 6.0).copy(model = "NovoPen")
            assertEquals(PenReadState.Stage.Untested, pens.onRead(r)!!.stage)
            assertTrue(log.records.isEmpty())
            // only noted (no doses), its read held for the display check
            val placeholder =
                pens.ledger.value.pens
                    .getValue("AB1234567")
            assertTrue(placeholder.doses.isEmpty())
            assertNull(placeholder.check)
            assertEquals(r, pens.heldForCheck("AB1234567"))
            // nothing can be logged from it by hand either before the check
            assertFalse(pens.logDoses("AB1234567", mapOf("x" to false)))
        }

    @Test fun theDisplayCheckAppliesExactlyTheReadItShowed() =
        runTest {
            val r = read(600 to 6.0).copy(model = "NovoPen")
            pens.onRead(r)
            // a different read time (a newer tap replaced it, or a stale page) approves nothing
            assertFalse(pens.checkPassed("AB1234567", r.scanTime - 1))
            assertNull(
                pens.ledger.value.pens
                    .getValue("AB1234567")
                    .check,
            )
            pens.update("AB1234567") { it.copy(kind = "long", name = "Night", look = "novopen-6-blue") }
            assertTrue(pens.checkPassed("AB1234567", r.scanTime))
            val p =
                pens.ledger.value.pens
                    .getValue("AB1234567")
            assertEquals(Pens.CHECK_OK, p.check)
            assertEquals("long", p.kind)
            assertEquals("Night", p.name)
            assertEquals("novopen-6-blue", p.look)
            // the real first scan: earlier doses left out, nothing logged
            assertEquals(1, p.older)
            assertTrue(log.records.isEmpty())
            assertNull(pens.heldForCheck("AB1234567"))
            // from now on it logs like a tested pen
            clock.instant = clock.instant.plusSeconds(600)
            pens.onRead(read(600 to 6.0, -9 to 7.0).copy(model = "NovoPen"))
            assertEquals(
                7.0,
                log
                    .live()
                    .single()
                    .treatment.amount,
                0.0,
            )
        }

    @Test fun aStaleHeldReadIsNotApprovedAndAnUncheckedPenIsReadWhole() =
        runTest {
            val r = read(-5 to 6.0).copy(model = "NovoPen")
            pens.onRead(r)
            // an unchecked pen's later read is never cut short (none of its doses were imported)
            assertNull(pens.stopBefore("AB1234567"))
            clock.instant = clock.instant.plusSeconds(Pens.CHECK_FRESH_S + 1)
            assertFalse(pens.checkPassed("AB1234567", r.scanTime))
            assertNull(
                pens.ledger.value.pens
                    .getValue("AB1234567")
                    .check,
            )
        }

    @Test fun withoutAHeldReadTheCheckWaitsForATap() =
        runTest {
            val r = read(-5 to 6.0).copy(model = "NovoPen")
            pens.onRead(r)
            pens.checkAgain("AB1234567")
            assertFalse(pens.checkPassed("AB1234567", r.scanTime))
            assertNull(
                pens.ledger.value.pens
                    .getValue("AB1234567")
                    .check,
            )
        }

    @Test fun aFailedCheckLogsNothingUntilCheckedAgain() =
        runTest {
            val r = read(-5 to 6.0).copy(model = "NovoPen")
            pens.onRead(r)
            pens.checkFailed("AB1234567")
            val again = pens.onRead(r)!!
            assertEquals(PenReadState.Stage.Untested, again.stage)
            assertTrue(again.notUsable)
            assertNull(pens.heldForCheck("AB1234567"))
            assertTrue(log.records.isEmpty())
            pens.checkAgain("AB1234567")
            assertFalse(pens.onRead(r)!!.notUsable)
        }

    @Test fun aCorrectionCanBeUndoneOnlyWhileNothingChangedIt() =
        runTest {
            pens.onRead(read(600 to 4.5))
            clock.instant = clock.instant.plusSeconds(600)
            pens.onRead(read(600 to 4.5, -8 to 1.0, -9 to 8.5))
            val e = PenRecords.entry(log.live().single())
            assertEquals(listOf(true, false), e.pd!!.map { it.p })
            // the 1u was injected too
            clock.instant = clock.instant.plusSeconds(10)
            val was = pens.correct(e.id, e.pd!!, listOf(false, false))!!
            assertEquals(e, was)
            assertEquals(
                9.5,
                log
                    .live()
                    .single()
                    .treatment.amount,
                0.0,
            )
            val roles =
                pens.ledger.value.pens
                    .getValue("AB1234567")
                    .doses.values
                    .filter { it.e == e.id }
            assertTrue(roles.all { it.role == PenEngine.INJECTED })
            // a stale sheet (the doses it showed changed) changes nothing
            assertNull(pens.correct(e.id, e.pd!!, listOf(true, true)))
            clock.instant = clock.instant.plusSeconds(10)
            assertTrue(pens.restoreLast(e.id))
            assertEquals(
                8.5,
                log
                    .live()
                    .single()
                    .treatment.amount,
                0.0,
            )
            assertFalse(pens.restoreLast(e.id))
            // the entry changed since the correction (another phone edited it): its undo is refused
            clock.instant = clock.instant.plusSeconds(10)
            val e2 = PenRecords.entry(log.live().single())
            pens.correct(e2.id, e2.pd!!, listOf(false, false))
            val stored = log.live().single()
            log.store(
                stored.copy(treatment = stored.treatment.copy(note = "edited", modifiedAt = stored.treatment.modifiedAt.plusSeconds(5))),
            )
            assertFalse(pens.restoreLast(e2.id))
        }

    @Test fun everyDosePrimingRemovesTheEntry() =
        runTest {
            pens.onRead(read(600 to 4.5))
            clock.instant = clock.instant.plusSeconds(600)
            pens.onRead(read(600 to 4.5, -8 to 1.0, -9 to 8.5))
            val e = PenRecords.entry(log.live().single())
            clock.instant = clock.instant.plusSeconds(10)
            pens.correct(e.id, e.pd!!, listOf(true, true))
            assertTrue(log.live().isEmpty())
            clock.instant = clock.instant.plusSeconds(10)
            assertTrue(pens.restoreLast(e.id))
            assertEquals(
                8.5,
                log
                    .live()
                    .single()
                    .treatment.amount,
                0.0,
            )
        }

    @Test fun anEarlierDoseIsLoggedByHandOnceOnly() =
        runTest {
            pens.onRead(read(120 to 6.5))
            val (sessions, _) = pens.history("AB1234567")
            val before = sessions.single { it.status == app.mauri.sukrara.pen.engine.Session.BEFORE }
            val doses = before.keys.associateWith { it in before.primed }
            assertTrue(pens.logDoses("AB1234567", doses))
            assertEquals(
                6.5,
                log
                    .live()
                    .single()
                    .treatment.amount,
                0.0,
            )
            assertFalse(pens.logDoses("AB1234567", doses))
            assertEquals(1, log.live().size)
        }

    @Test fun aFollowerOrAPhoneThatCantWriteLogsNothing() =
        runTest {
            wearer = false
            assertNull(pens.onRead(read(600 to 4.5)))
            wearer = true
            log.writer = false
            assertNull(pens.onRead(read(600 to 4.5)))
            assertTrue(
                pens.ledger.value.pens
                    .isEmpty(),
            )
        }

    @Test fun undoWorksOnlyUntilTheNextChange() =
        runTest {
            pens.onRead(read(600 to 4.5))
            clock.instant = clock.instant.plusSeconds(600)
            val st = pens.onRead(read(600 to 4.5, -9 to 8.5))!!
            val undo = st.undo!!
            clock.instant = clock.instant.plusSeconds(60)
            pens.onRead(read(600 to 4.5, -9 to 8.5, -11 to 1.0))
            assertFalse(pens.undo(undo))
            assertEquals(
                9.5,
                log
                    .live()
                    .single()
                    .treatment.amount,
                0.0,
            )
            // the newest read's undo still works
            val latest = pens.read.value!!.undo
            assertTrue(pens.undo(latest!!))
            assertTrue(pens.read.value!!.undone)
        }

    /** The entry deleted in the treatment list, or changed on the Mac, since the read: *Undo* never writes over that. */
    private fun undoAfter(change: (Treatment) -> Treatment) =
        runTest {
            pens.onRead(read(600 to 4.5))
            clock.instant = clock.instant.plusSeconds(600)
            val undo = pens.onRead(read(600 to 4.5, -9 to 8.5))!!.undo!!
            val stored = log.live().single()
            val changed = change(stored.treatment).copy(modifiedAt = stored.treatment.modifiedAt.plusSeconds(5))
            log.store(stored.copy(treatment = changed))
            clock.instant = clock.instant.plusSeconds(60)
            assertFalse(pens.undo(undo))
            assertFalse(pens.undoLast())
            assertEquals(
                changed,
                log.records.values
                    .single()
                    .treatment,
            )
        }

    @Test fun undoLeavesAnEntryDeletedSince() = undoAfter { it.copy(deleted = true) }

    @Test fun undoLeavesAnEntryEditedSince() = undoAfter { it.copy(amount = 7.0) }

    @Test fun aHandTypedEntryIsReplacedNotDuplicated() =
        runTest {
            pens.onRead(read(600 to 4.5))
            val typed =
                Treatment(
                    "typed",
                    TreatmentKind.RapidInsulin,
                    8.0,
                    Instant.ofEpochSecond(start + 300),
                    "lunch",
                    clock.instant,
                    origin = TreatmentOrigin.Phone,
                )
            log.records["typed"] = TreatmentRecord(typed, creator = "wearer")
            clock.instant = clock.instant.plusSeconds(600)
            pens.onRead(read(600 to 4.5, -6 to 1.0, -7 to 8.5))
            val live = log.live().single()
            assertEquals("typed", live.treatment.id)
            assertEquals(8.5, live.treatment.amount, 0.0)
            assertEquals("lunch", live.treatment.note)
            assertEquals("wearer", live.creator)
        }

    @Test fun aChangedQuestionIsNotAnsweredFromAStaleAction() =
        runTest {
            pens.onRead(read(600 to 4.5))
            // a lone small dose 39 min ago (after the first scan): a question
            clock.instant = clock.instant.plusSeconds(600)
            clock.instant = clock.instant.plusSeconds(1800)
            pens.onRead(read(600 to 4.5, -1 to 1.5))
            val q =
                pens.ledger.value
                    .open()
                    .single { it.type == PenEngine.DOSES }
            assertFalse(pens.allPriming(q.id, keys = listOf("made-up")))
            assertTrue(
                pens.ledger.value
                    .open()
                    .any { it.id == q.id },
            )
            assertTrue(pens.acceptSuggestion(q.id, q.keys))
            assertTrue(
                pens.ledger.value
                    .open()
                    .none { it.id == q.id },
            )
        }

    /** A big read: the pen read once, then 5 days later with a dose 10 min after that read and one 30 min ago. */
    private suspend fun bigRead(): PenReadState {
        pens.onRead(read(600 to 4.5))
        clock.instant = clock.instant.plusSeconds(5 * 86400L)
        val ago30 = -(5 * 1440 - 30)
        return pens.onRead(read(600 to 4.5, -10 to 6.0, ago30 to 5.0))!!
    }

    @Test fun aBigReadLogsAndIsKeptForReviewUntilUndoThisRead() =
        runTest {
            val st = bigRead()
            assertEquals(start + 600, st.report!!.bigSince)
            assertEquals(2, log.live().size)
            val big =
                pens.ledger.value.pens
                    .getValue("AB1234567")
                    .big!!
            assertEquals(2, big.entries.size)
            // kept in pens.json: *Review* and *Undo this read* survive a restart
            val json = kotlinx.serialization.json.Json
            val l = pens.ledger.value
            assertEquals(l, json.decodeFromString(Ledger.serializer(), json.encodeToString(Ledger.serializer(), l)))
            // a later everyday read (a new injection) neither stops the undo nor is taken back by it
            clock.instant = clock.instant.plusSeconds(60)
            val ago30 = -(5 * 1440 - 30)
            val now = -(5 * 1440 + 1)
            pens.onRead(read(600 to 4.5, -10 to 6.0, ago30 to 5.0, now to 3.0))
            assertEquals(3, log.live().size)
            assertEquals(BigUndo.Done, pens.undoBig("AB1234567"))
            assertEquals(listOf(3.0), log.live().map { it.treatment.amount })
            assertNull(
                pens.ledger.value.pens
                    .getValue("AB1234567")
                    .big,
            )
            assertEquals(BigUndo.Gone, pens.undoBig("AB1234567"))
        }

    @Test fun undoThisReadIsRefusedOnceAnEntryOfTheReadChanged() =
        runTest {
            bigRead()
            // one of its entries deleted since (home's delete, the other device): the read isn't undone as a whole
            val e = log.live().first()
            log.store(e.copy(treatment = e.treatment.copy(deleted = true, modifiedAt = e.treatment.modifiedAt.plusSeconds(5))))
            assertEquals(BigUndo.Changed, pens.undoBig("AB1234567"))
            assertEquals(1, log.live().size)
            assertTrue(
                pens.ledger.value.pens
                    .getValue("AB1234567")
                    .big != null,
            )
        }

    @Test fun undoingABigReadFromItsCardLeavesNothingToReview() =
        runTest {
            val st = bigRead()
            assertTrue(pens.undo(st.undo!!))
            assertTrue(log.live().isEmpty())
            assertEquals(BigUndo.Gone, pens.undoBig("AB1234567"))
        }

    @Test fun anEverydayReadKeepsNoReview() =
        runTest {
            pens.onRead(read(600 to 4.5))
            clock.instant = clock.instant.plusSeconds(3600)
            val st = pens.onRead(read(600 to 4.5, -30 to 6.0))!!
            assertNull(st.report!!.bigSince)
            assertNull(
                pens.ledger.value.pens
                    .getValue("AB1234567")
                    .big,
            )
        }

    @Test fun oneReadIsOneCommitOfTheLedgerAndAllItsEntries() =
        runTest {
            bigRead()
            // the big read wrote two entries, its pen's model and its Review record: all in the last commit
            assertEquals(2, log.commits.last().size)
            val stored =
                kotlinx.serialization.json.Json
                    .decodeFromString(Ledger.serializer(), log.ledger!!)
            val pen = stored.pens.getValue("AB1234567")
            assertEquals(log.commits.last().toSet(), pen.big!!.entries.toSet())
            assertTrue(pen.model.isNotEmpty())
            assertEquals(pens.ledger.value, stored)
            // its undo is one commit too (entries back, its Review gone)
            val before = log.commits.size
            assertEquals(BigUndo.Done, pens.undoBig("AB1234567"))
            assertEquals(before + 1, log.commits.size)
        }

    @Test fun theLedgerComesBackAfterARestartAndADamagedOneStartsEmpty() =
        runTest {
            pens.onRead(read(600 to 4.5))
            clock.instant = clock.instant.plusSeconds(600)
            pens.onRead(read(600 to 4.5, -8 to 1.0, -9 to 8.5))
            val again = Pens(log = log, clock = clock, rules = { PenRules() }, available = { true }, reading = { reading }, setReading = {})
            assertEquals(pens.ledger.value, again.load())
            // the same doses read by the restarted runtime: nothing new
            clock.instant = clock.instant.plusSeconds(60)
            val st = again.onRead(read(600 to 4.5, -8 to 1.0, -9 to 8.5))!!
            assertTrue(st.report!!.created.isEmpty() && st.report!!.updated.isEmpty())
            // a damaged ledger reads as empty; the pen's entries in the log keep it from logging them twice
            log.ledger = "{not json"
            val damaged =
                Pens(log = log, clock = clock, rules = { PenRules() }, available = { true }, reading = { reading }, setReading = {})
            assertTrue(damaged.load().pens.isEmpty())
            val back = damaged.onRead(read(600 to 4.5, -8 to 1.0, -9 to 8.5))!!
            assertTrue(back.report!!.returning)
            assertEquals(1, log.live().size)
        }

    @Test fun carbsAndNotesNeverReachThePen() =
        runTest {
            log.store(
                TreatmentRecord(
                    Treatment("c1", TreatmentKind.Carbs, 40.0, clock.instant, modifiedAt = clock.instant, origin = TreatmentOrigin.Phone),
                ),
            )
            assertTrue(log.all().isEmpty())
        }

    @Test fun anUploadHoldsAPenEntryUntilItsLastDoseIsOneSessionOld() {
        val w =
            app.mauri.sukrara.pen.engine.PenEntry(
                "id",
                "rapid",
                9.5,
                start,
                u = 5,
                pen = "AB1",
                pd =
                    listOf(
                        app.mauri.sukrara.pen.engine
                            .PdDose(start, 8.5),
                        app.mauri.sukrara.pen.engine
                            .PdDose(start + 240, 1.0),
                    ),
            )
        assertEquals(start + 240, PenRecords.lastDose(PenRecords.record(w, null)))
        assertNull(PenRecords.lastDose(PenRecords.record(w.copy(pen = null, pd = null), null)))
    }

    @Test fun recordsRoundTripThePenKeys() {
        val w =
            app.mauri.sukrara.pen.engine.PenEntry(
                "id",
                "rapid",
                8.5,
                start,
                u = 5,
                pr = 1.0,
                pen = "AB1",
                pd =
                    listOf(
                        app.mauri.sukrara.pen.engine
                            .PdDose(start, 1.0, true),
                        app.mauri.sukrara.pen.engine
                            .PdDose(start + 60, 8.5),
                    ),
            )
        val back = PenRecords.entry(PenRecords.record(w, null))
        assertEquals(w, back)
        // an undo back to a hand-typed version clears the keys
        assertNull(PenRecords.record(w.copy(pen = null, pr = null, pd = null), PenRecords.record(w, null)).penJson)
    }
}
