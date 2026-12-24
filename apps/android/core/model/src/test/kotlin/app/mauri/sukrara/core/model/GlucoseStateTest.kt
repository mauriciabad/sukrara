// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.util.TimeZone

class GlucoseStateTest {
    @Test
    fun `the initial state shows no value and has not started monitoring`() {
        val s = GlucoseState.Initial
        assertNull(s.latest)
        assertNull(s.spec)
        assertTrue(s.recent.isEmpty())
        assertEquals(SensorState.None, s.sensor)
        assertEquals(SourceStatus.NotStarted, s.source)
    }

    @Test
    fun `the source's last reading is its own, whatever the history keeps from another one`() {
        fun reading(minute: Long, source: SourceId) = Reading(Instant.EPOCH.plusSeconds(minute * 60), 120, null, source)
        val own = reading(5, SourceId.DexcomShare)
        val after = reading(10, SourceId.Libre3)

        fun last(kind: SourceKind, vararg recent: Reading) =
            GlucoseState.Initial
                .copy(spec = SourceSpec(Person.Yours, kind), latest = recent.last(), recent = recent.toList())
                .lastOfSource
        assertEquals(own, last(SourceKind.DexcomShare, own, after))
        assertNull(last(SourceKind.DexcomShare, after))
        for (kind in SourceKind.entries) {
            for (id in SourceId.Imported) assertNull("$kind $id", last(kind, reading(10, id)))
            for (id in kind.readings) {
                assertEquals("$kind $id", id, last(kind, reading(1, id))?.source)
                for (other in SourceKind.entries - kind) assertNull("$other $id", last(other, reading(1, id)))
            }
            // a debug build's synthetic sensor: nobody's in particular
            assertEquals("$kind", "synthetic", last(kind, reading(1, SourceId("synthetic")))?.source?.id)
        }
        assertNull(GlucoseState.Initial.lastOfSource)
    }

    @Test
    fun `the system clock follows a time zone change while running`() {
        val saved = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Europe/Madrid"))
            assertEquals(ZoneId.of("Europe/Madrid"), SystemClock.zone)
            TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
            assertEquals(ZoneId.of("America/New_York"), SystemClock.zone)
        } finally {
            TimeZone.setDefault(saved)
        }
    }
}
