// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import app.mauri.sukrara.core.model.LifeSettings
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The source file's side of the sensor life (docs/44 decision 10): one wear length per source, remembered across
 * sensors and source changes; the manual start belongs to the source and person it was set for.
 */
class SourceRecordLifeTest {
    private val nightscout = SourceSpec(Person.Yours, SourceKind.Nightscout)
    private val llu = SourceSpec(Person.Yours, SourceKind.LibreLinkUp)
    private val set = SourceRecord.of(nightscout).copy(manualStart = 1_792_000_000)

    @Test fun `switching sources clears the manual start, the same answer again keeps it`() {
        assertEquals(1_792_000_000L, set.with(nightscout).manualStart)
        assertEquals(0L, set.with(llu).manualStart)
        // and back: the old start doesn't come back (it would say Sensor ended and keep no data quiet)
        assertEquals(0L, set.with(llu).with(nightscout).manualStart)
    }

    @Test fun `the person changing clears the manual start`() {
        assertEquals(0L, set.with(SourceSpec(Person.Theirs, SourceKind.Nightscout)).manualStart)
    }

    @Test fun `each source keeps its own wear length through source changes`() {
        val r = SourceRecord.of(llu).withWear(SourceKind.LibreLinkUp, 20160).withWear(SourceKind.Nightscout, 14400)
        val back = r.with(nightscout).with(llu)
        assertEquals(20160, back.lifeOf(SourceKind.LibreLinkUp, llu).wearMin)
        assertEquals(14400, back.lifeOf(SourceKind.Nightscout, nightscout).wearMin)
        // a source that says its length has none
        assertEquals(r, r.withWear(SourceKind.Sensor, 20160))
    }

    @Test fun `a stored length that isn't valid reads as the source's own default or nearest`() {
        // LibreLinkUp: 14 or 15 days only, else 15
        assertEquals(
            21600,
            SourceRecord
                .of(llu)
                .withWear(SourceKind.LibreLinkUp, 14400)
                .lifeOf(SourceKind.LibreLinkUp, llu)
                .wearMin,
        )
        assertEquals(21600, SourceRecord.of(llu).lifeOf(SourceKind.LibreLinkUp, llu).wearMin)
        // the others: whole days from 1 to 365 (an Eversense)
        assertEquals(
            525_600,
            SourceRecord
                .of(nightscout)
                .withWear(SourceKind.Nightscout, 999_999)
                .lifeOf(SourceKind.Nightscout, nightscout)
                .wearMin,
        )
    }

    @Test fun `the sensor the person says they wear sets its length, per source, until whose glucose changes`() {
        val r = SourceRecord.of(nightscout).withSensor(SourceKind.Nightscout, "dexcom-g7")
        assertEquals("dexcom-g7", r.sensorLook[SourceKind.Nightscout.id])
        assertEquals(14400, r.lifeOf(SourceKind.Nightscout, nightscout).wearMin)
        // the length can still be another, and the sensor stays
        assertEquals("dexcom-g7", r.withWear(SourceKind.Nightscout, 20160).sensorLook[SourceKind.Nightscout.id])
        // another source has its own
        val two = r.with(llu).withSensor(SourceKind.LibreLinkUp, "libre-2")
        assertEquals(20160, two.lifeOf(SourceKind.LibreLinkUp, llu).wearMin)
        assertEquals(14400, two.with(nightscout).lifeOf(SourceKind.Nightscout, nightscout).wearMin)
        // a year under the skin
        assertEquals(525_600, r.withSensor(SourceKind.Nightscout, "eversense-365").lifeOf(SourceKind.Nightscout, nightscout).wearMin)
        // not said again: the length stays
        val unsaid = r.withSensor(SourceKind.Nightscout, null)
        assertEquals(emptyMap<String, String>(), unsaid.sensorLook)
        assertEquals(14400, unsaid.lifeOf(SourceKind.Nightscout, nightscout).wearMin)
        // the other person's sensor is forgotten, but the source that reads them already keeps its own
        assertEquals(emptyMap<String, String>(), two.forAnotherPerson().sensorLook)
        assertEquals(setOf(SourceKind.LibreLinkUp.id), two.forAnotherPerson(SourceKind.LibreLinkUp).sensorLook.keys)
    }

    @Test fun `the manual start is only the running source's`() {
        assertEquals(LifeSettings(Person.Yours, 21600, 1_792_000_000), set.lifeOf(SourceKind.Nightscout, nightscout))
        assertEquals(0L, set.lifeOf(SourceKind.LibreLinkUp, llu).manualStartS)
    }
}
