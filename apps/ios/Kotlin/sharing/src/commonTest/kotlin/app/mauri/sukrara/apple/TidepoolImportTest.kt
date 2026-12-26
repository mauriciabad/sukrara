// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.apple

import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** All of a made-up Tidepool account into the iPhone's folder: what is new once, and nothing that is here is touched, sent or asked to go. */
class TidepoolImportTest {
    private val phone = MadeUpIPhone()
    private val place = MadeUpTidepool()
    private val sending = TidepoolSending(place, phone.files, phone.secrets, phone, MadeUpTidepool.BASE, "1.0", { }, { }, phone)
    private val now = phone.time

    /** What is here, and the folder of one import. */
    private class Shelf(val readings: List<HereReading> = emptyList(), val entries: List<HereEntry> = emptyList()) : ImportPlace {
        val new = mutableListOf<HereReading>()
        val newEntries = mutableListOf<HereEntry>()
        val pumps = mutableListOf<Pair<String, String>>()
        var room = Int.MAX_VALUE

        override fun readings(from: Long, to: Long, answer: (List<HereReading>) -> Unit) = answer((readings + new).filter { it.at in from until to })

        override fun entries(answer: (List<HereEntry>) -> Unit) = answer(entries)

        override fun keep(readings: List<NewReading>, answer: (Boolean) -> Unit) {
            if (new.size + readings.size > room) return answer(false)
            new += readings.map { HereReading(it.at, it.mgdl, "import-tidepool") }
            answer(true)
        }

        override fun keep(entries: List<NewEntry>, answer: (Boolean) -> Unit) {
            newEntries += entries.map { HereEntry(it.entry, it.isPumps, "tidepool") }
            answer(true)
        }

        override fun keep(pump: String, update: String, answer: (Boolean) -> Unit) {
            pumps += pump to update
            answer(true)
        }

        fun said() = newEntries.map { SwiftLog.record(it.entry)!!.treatment }.sortedBy { it.at }.map { "${it.kind.name} ${it.amount} ${it.note}".trim() }
    }

    private fun json(text: String) = Json.parseToJsonElement(text).jsonObject

    private fun at(minutesAgo: Int) = Instant.ofEpochSecond(now - 60L * minutesAgo).toString()

    private fun cbg(minutesAgo: Int, mmol: Double) = json("""{"type":"cbg","time":"${at(minutesAgo)}","value":$mmol,"units":"mmol/L","id":"g$minutesAgo"}""")

    /** Two hours of now, and two of forty days ago with a day of insulin, a meal, a note and the pump's own. */
    private val account: List<JsonObject> =
        (0..120 step 5).map { cbg(it, 6.0) } +
            (0..120 step 5).map { cbg(OLD + it, 10.0) } +
            json("""{"type":"bolus","subType":"normal","normal":2.0,"time":"${at(60)}","id":"b1","deviceId":"pump"}""") +
            json("""{"type":"bolus","subType":"normal","normal":4.5,"time":"${at(OLD + 60)}","id":"b2","deviceId":"pump"}""") +
            json("""{"type":"bolus","subType":"automated","normal":0.3,"time":"${at(OLD + 40)}","id":"b3","deviceId":"pump"}""") +
            json("""{"type":"food","nutrition":{"carbohydrate":{"net":30,"units":"grams"}},"time":"${at(OLD + 62)}","id":"f1","deviceId":"pump"}""") +
            json("""{"type":"basal","deliveryType":"automated","duration":300000,"rate":0.8,"time":"${at(OLD + 30)}","id":"a1","deviceId":"pump"}""") +
            json("""{"id":"m1","messagetext":"a long walk","timestamp":"${at(OLD + 10)}"}""")

    private fun import(shelf: Shelf, begun: (HistoryImports) -> Unit = {}): ImportNow =
        runBlocking {
            withTimeout(60_000) {
                val end = CompletableDeferred<ImportNow>()
                val import =
                    HistoryImports(shelf, place, "1.0", { now * 1000 }, { "Europe/Madrid" }, 0, { }) { if (it.stage != ImportStage.Reading) end.complete(it) }
                begun(import)
                import.tidepool(sending)
                end.await()
            }
        }

    private fun signIn() =
        runBlocking {
            place.kept = account
            sending.history("own", true, "sensor", "libre3")
            assertEquals(UploadAnswer.Done, asked { sending.signIn("alex@example.org", "secret", it) })
        }

    private fun here(id: String, kind: TreatmentKind, amount: Double, minutesAgo: Int) =
        Instant.ofEpochSecond(now - 60L * minutesAgo).let { t ->
            HereEntry(SwiftLog.entry(TreatmentRecord(Treatment(id, kind, amount, t, "", t, false, TreatmentOrigin.Phone))), isPumps = false, from = null)
        }

    @Test
    fun whatIsNewComesOnceAndNothingHereIsTouched() {
        signIn()
        // the sensor's of the last hour, its own values, and the dose that was typed here too
        val own = (0..60).map { HereReading((now - 60L * it) * 1000, 140, "libre3") }
        val typed = here(MadeUpIPhone.id(1), TreatmentKind.RapidInsulin, 2.0, 61)
        val shelf = Shelf(own, listOf(typed))
        val end = import(shelf)
        assertEquals(ImportStage.Done, end.stage)
        // 108 is 6 mmol/L; of the last hour the sensor's stay, and an import never brings the last minutes
        val recent = shelf.new.filter { it.mgdl == 108 }.map { (now - it.at / 1000) / 60 }
        assertTrue(recent.isNotEmpty() && recent.all { it > 60 }, "$recent")
        assertEquals(25, shelf.new.count { it.mgdl == 180 })
        assertEquals(listOf("Carbs 30.0", "RapidInsulin 4.5", "Note 0.0 a long walk"), shelf.said())
        // the automatic dose is the pump's, never a bolus of theirs
        assertTrue(shelf.pumps.any { "0.3" in it.second } && shelf.pumps.all { "Imported" in it.first || "imported" in it.first })
        assertTrue(end.alreadyHere > 0)

        // all of it again, with the first one here: nothing
        val again = Shelf(own + shelf.new, listOf(typed) + shelf.newEntries)
        assertEquals(ImportStage.Done, import(again).stage)
        assertEquals(0, again.new.size)
        assertEquals(emptyList(), again.said())
        // the account is only read
        assertTrue(place.sent.isEmpty() && place.records.isEmpty() && place.notes.isEmpty())
    }

    /** *Stop* on the way back: what came until then stays in the folder and is said as stopped; no more is asked for. */
    @Test
    fun stoppedMidwayItKeepsWhatCame() {
        signIn()
        val shelf = Shelf()
        var import: HistoryImports? = null
        var asked = 0
        place.onHistory = { if (++asked == 2) import!!.stop() }
        assertEquals(ImportStage.Stopped, import(shelf) { import = it }.stage)
        assertTrue(asked in 2..3, "$asked")
        assertTrue(shelf.new.any { it.mgdl == 108 })
        assertFalse(shelf.new.any { it.mgdl == 180 })
    }

    @Test
    fun itBreaksOffAsWhatItIs() {
        signIn()
        // no room on this iPhone
        assertEquals(ImportTrouble.NoRoom, import(Shelf().apply { room = 0 }).trouble)
        // Tidepool ended the session on the way: what came until then is there to be asked about
        var asked = 0
        place.onHistory = { if (++asked == 1) place.ends() }
        val shelf = Shelf()
        val end = import(shelf)
        assertEquals(ImportStage.Failed to ImportTrouble.SignedOut, end.stage to end.trouble)
        assertTrue(shelf.new.any { it.mgdl == 108 })
        // nobody is signed in
        val none = Shelf()
        runBlocking { asked { sending.signOut(it) } }
        assertEquals(ImportTrouble.SignedOut, import(none).trouble)
        assertEquals(0, none.new.size)
    }

    private companion object {
        /** Minutes ago. */
        const val OLD = 40 * 1440
    }
}
