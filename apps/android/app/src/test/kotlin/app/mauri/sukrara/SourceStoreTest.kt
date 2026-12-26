// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.pump.PumpPerson
import app.mauri.sukrara.core.testing.InMemoryStateStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A damaged source file (read as "no answer" after quarantine) never stops monitoring: the other copy answers. */
class SourceStoreTest {
    private val primary = InMemoryStateStore(SourceRecord())
    private val backup = InMemoryStateStore(SourceRecord())
    private val store = SourceStore(primary, backup)
    private val yours = SourceRecord.of(SourceSpec.YourSensor)
    private val theirs = SourceRecord.of(SourceSpec.TheirSukrara)

    @Test fun writesBothCopies() =
        runTest {
            store.update { yours }
            assertEquals(SourceSpec.YourSensor, primary.data.first().spec)
            assertEquals(SourceSpec.YourSensor, backup.data.first().spec)
        }

    @Test fun storesTheContractIds() {
        assertEquals(SourceRecord("yours", "sensor"), yours)
        assertEquals(SourceRecord("theirs", "sukrara"), theirs)
        assertEquals(SourceSpec(Person.Theirs, SourceKind.PhoneApp), SourceRecord("theirs", "phoneApp").spec)
    }

    @Test fun anUnknownIdOrAPairNoSourceOffersIsNoAnswer() {
        assertEquals(SourceSpec(Person.Yours, SourceKind.DexcomShare), SourceRecord("yours", "dexcomShare").spec)
        // the Dexcom app's notification is your own phone's
        assertNull(SourceRecord("theirs", "dexcomApp").spec)
        assertNull(SourceRecord("yours", "eversense").spec)
        assertNull(SourceRecord("theirs", "sensor").spec)
        assertNull(SourceRecord("someone", "sensor").spec)
    }

    @Test fun damagedPrimaryKeepsTheSourceAndHealsIt() =
        runTest {
            store.update { yours }
            primary.update { SourceRecord() } // what TypedStore gives after quarantining a damaged source.json
            assertEquals(SourceSpec.YourSensor, store.data.first().spec)
            store.heal()
            assertEquals(SourceSpec.YourSensor, primary.data.first().spec)
        }

    @Test fun damagedBackupIsRewrittenFromThePrimary() =
        runTest {
            store.update { theirs }
            backup.update { SourceRecord() }
            assertEquals(SourceSpec.TheirSukrara, store.data.first().spec)
            store.heal()
            assertEquals(SourceSpec.TheirSukrara, backup.data.first().spec)
        }

    @Test fun aClearCutBetweenTheTwoWritesKeepsMonitoring() =
        runTest {
            store.update { yours }
            primary.update { SourceRecord() } // the clear reached source.json, not the backup
            store.heal()
            assertEquals(SourceSpec.YourSensor, store.data.first().spec)
        }

    @Test fun clearingTheSourceClearsBothCopies() =
        runTest {
            store.update { yours }
            store.update { SourceRecord() }
            store.heal()
            assertNull(store.data.first().spec)
        }

    private val mt = "medtrum:0000000a"

    private fun SourceRecord.shows() = PumpPerson.shows(mt, pumpGlucose(spec!!, null))

    /** What was said of a pump holds from one source of the same person to another, and for nobody else, also after a restart. */
    @Test
    fun `an answer about a pump is void with another person`() {
        val ana = SourceRecord.of(SourceSpec(Person.Theirs, SourceKind.LibreLinkUp)).answerPump(mt, same = true)
        assertTrue(ana.shows())
        assertTrue(Json.decodeFromString<SourceRecord>(Json.encodeToString(ana)).shows())
        // the same person, through a site (*Same person*)
        val site = SourceSpec(Person.Theirs, SourceKind.Nightscout)
        assertTrue(ana.with(site, samePerson = true).shows())
        // the same source picked again
        assertTrue(ana.with(SourceSpec(Person.Theirs, SourceKind.LibreLinkUp)).shows())
        val mine = ana.with(SourceSpec(Person.Yours, SourceKind.LibreLinkUp))
        val others =
            mapOf(
                "yours" to mine,
                "yours and back" to mine.with(SourceSpec(Person.Theirs, SourceKind.LibreLinkUp)),
                "another someone else" to ana.forAnotherPerson(SourceKind.LibreLinkUp),
                "a follow" to ana.with(SourceSpec.TheirSukrara),
                "no source in between" to ana.with(null).with(SourceSpec(Person.Theirs, SourceKind.LibreLinkUp)),
                "another source, nobody asked (nothing was stored yet)" to ana.with(site),
                "another person of the account, nobody asked" to ana.maybeAnother(SourceKind.LibreLinkUp),
                "*Same person* said of a follow" to ana.with(SourceSpec.TheirSukrara, samePerson = true),
                "a source after none" to ana.copy(kind = null).with(SourceSpec(Person.Theirs, SourceKind.LibreLinkUp)),
            )
        for ((what, r) in others) assertFalse(what, r.shows())
        // your own account is yours whichever it is, and a source not in use says nothing
        val yours = SourceRecord.of(SourceSpec(Person.Yours, SourceKind.LibreLinkUp)).answerPump(mt, same = true)
        assertTrue(yours.maybeAnother(SourceKind.LibreLinkUp).shows())
        assertTrue(yours.with(SourceSpec(Person.Yours, SourceKind.Nightscout)).shows())
        assertTrue(ana.maybeAnother(SourceKind.Nightscout).shows())
        val followed = SourceRecord.of(SourceSpec.TheirSukrara).answerPump(mt, same = true)
        assertTrue(followed.shows())
        assertFalse("left their Sukrara", followed.with(SourceSpec(Person.Theirs, SourceKind.Nightscout)).shows())
        assertFalse("another wearer joined", followed.anotherShown().shows())
    }

    /** The running source and the record can come a moment apart: neither order shows one person's pump with the other's glucose. */
    @Test
    fun `an answer never goes with a source of another person`() {
        val ana =
            SourceRecord
                .of(
                    SourceSpec(Person.Theirs, SourceKind.LibreLinkUp),
                ).answerPump(mt, same = true)
                .answerPump("omnipod5", true)
        val mine = SourceSpec(Person.Yours, SourceKind.LibreLinkUp)
        for (pump in listOf(mt, "omnipod5")) {
            assertFalse(PumpPerson.shows(pump, ana.pumpGlucose(mine, null)))
            assertFalse(PumpPerson.shows(pump, ana.with(mine).pumpGlucose(ana.spec!!, null)))
        }
        // nobody's glucose: nothing to say it of
        assertEquals(SourceRecord(), SourceRecord().answerPump(mt, same = true))
        // its app installed again: what was said is void and asked again; one nobody spoke of stays the phone's person's
        val hers = SourceRecord.of(SourceSpec.TheirSukrara).answerPump("omnipod5", same = true)
        val again = hers.askPumpAgain("omnipod5").pumpGlucose(SourceSpec.TheirSukrara, null)
        assertFalse(PumpPerson.shows("omnipod5", again))
        assertTrue(PumpPerson.asks("omnipod5", again))
        val unasked = SourceRecord.of(SourceSpec.YourSensor)
        assertEquals(unasked, unasked.askPumpAgain("omnipod5"))
    }
}
