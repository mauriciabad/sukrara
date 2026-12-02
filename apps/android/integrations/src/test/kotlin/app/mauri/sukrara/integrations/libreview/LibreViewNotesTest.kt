// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.libreview

import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

/**
 * #228: an insulin or carbs entry's note reaches LibreView as its own note record at the entry's time (as the Libre app
 * sends a dose's note): numbered by the note and its time (an amount edit keeps it), retracted with the entry, when
 * the note changes or goes, and never touched by a change of kind.
 */
class LibreViewNotesTest {
    private val nowS = 1_792_083_600L
    private val at = nowS - 3600
    private var ledger = emptyMap<String, LvSent>()

    private fun rec(
        kind: TreatmentKind = TreatmentKind.RapidInsulin,
        note: String = "pizza",
        amount: Double = 4.0,
        version: Long,
        deleted: Boolean = false,
        t: Long = at,
    ) = TreatmentRecord(
        Treatment(
            "d",
            kind,
            amount,
            Instant.ofEpochSecond(t),
            note,
            Instant.ofEpochMilli(version),
            deleted,
            TreatmentOrigin.Phone,
        ),
    )

    /** One upload: the body's note records (kept / retracted) and the ledger after LibreView took it. */
    private fun upload(r: TreatmentRecord): Pair<List<Long>, List<Long>> {
        val es = LibreViewQueue.entries(listOf(r), ledger, from = 0, nowS = nowS)
        val body = LibreViewPayload.payload(es, "dev", "tok", nowS, ZoneId.of("UTC"))
        val generic = body.substringAfter("\"genericEntries\":[").substringBefore("],\"insulinEntries\"")
        val notes = Regex("\\{\"type\":\"com.abbottdiabetescare.informatics.customnote\".*?\"recordNumber\":(\\d+)").findAll(generic)
        val (gone, live) = notes.partition { "\"action\":\"deleted\"" in it.value }
        ledger = LibreViewQueue.sent(ledger, es, nowS)
        return live.map { it.groupValues[1].toLong() } to gone.map { it.groupValues[1].toLong() }
    }

    private fun rn(
        n: String,
        t: Long = at,
    ) = LibreViewPayload.noteRecordNumber("d", t, n)

    @Test fun aDosesNoteGoesUpAsItsOwnNoteRecordAtItsTime() {
        val es = LibreViewQueue.entries(listOf(rec(version = 1000)), ledger, from = 0, nowS = nowS)
        val body = LibreViewPayload.payload(es, "dev", "tok", nowS, ZoneId.of("UTC"))
        assertTrue(body, "\"text\":\"pizza\"" in body)
        assertTrue(body, "\"recordNumber\":${rn("pizza")},\"timestamp\":\"2026-10-15T16:00:00+00:00\"" in body)
        // the insulin row goes too, and carries no text
        assertTrue("\"recordNumber\":${LibreViewPayload.recordNumber("d", "rapid", 1000)}," in body)
        assertEquals(listOf(rn("pizza")) to emptyList<Long>(), upload(rec(version = 1000)))
        assertEquals(rn("pizza"), ledger.getValue("d").nr)
    }

    @Test fun theNoteRecordIsStableAcrossAnAmountEditAndFollowsANoteEdit() {
        upload(rec(version = 1000))
        // the amount changed: the insulin row is replaced, the note record stays as it is
        assertEquals(emptyList<Long>() to emptyList<Long>(), upload(rec(amount = 5.0, version = 2000)))
        assertEquals(rn("pizza"), ledger.getValue("d").nr)
        // the note changed: the old note record is retracted, the new one added
        assertEquals(listOf(rn("pizza and salad")) to listOf(rn("pizza")), upload(rec(note = "pizza and salad", version = 3000)))
        // the time moved: a new note record at the new time
        assertEquals(
            listOf(rn("pizza and salad", at - 600)) to listOf(rn("pizza and salad")),
            upload(rec(note = "pizza and salad", version = 4000, t = at - 600)),
        )
    }

    @Test fun aRemovedNoteOrADeletedEntryRetractsItsNoteRecord() {
        upload(rec(version = 1000))
        assertEquals(emptyList<Long>() to listOf(rn("pizza")), upload(rec(note = "", version = 2000)))
        assertEquals(0L, ledger.getValue("d").nr)
        upload(rec(note = "back", version = 3000))
        assertEquals(emptyList<Long>() to listOf(rn("back")), upload(rec(note = "back", version = 4000, deleted = true)))
        assertEquals(LvSent(0L, at, "rapid", "libre3", 0L), ledger.getValue("d"))
    }

    @Test fun aKindChangeLeavesTheNoteRecordAlone() {
        upload(rec(version = 1000))
        assertEquals(emptyList<Long>() to emptyList<Long>(), upload(rec(kind = TreatmentKind.LongInsulin, version = 2000)))
        assertEquals(rn("pizza"), ledger.getValue("d").nr)
        // deleted after the kind change: the note goes with it
        assertEquals(emptyList<Long>() to listOf(rn("pizza")), upload(rec(kind = TreatmentKind.Carbs, version = 3000, deleted = true)))
    }

    @Test fun aNoteEntryIsStillOneNoteRecordOfItsOwnAndCarbsCarryTheirNoteToo() {
        val note = LibreViewQueue.entries(listOf(rec(kind = TreatmentKind.Note, amount = 0.0, version = 1000)), ledger, 0, nowS)
        val body = LibreViewPayload.payload(note, "dev", "tok", nowS, ZoneId.of("UTC"))
        assertEquals(1, Regex("customnote\",\"extendedProperties").findAll(body).count())
        assertFalse("\"recordNumber\":${rn("pizza")}," in body)
        assertEquals(listOf(rn("pizza")) to emptyList<Long>(), upload(rec(kind = TreatmentKind.Carbs, amount = 60.0, version = 1000)))
    }
}
