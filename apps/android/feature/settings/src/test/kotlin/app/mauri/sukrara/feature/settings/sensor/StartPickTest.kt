// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.sensor

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** The start sheet's checks: no day before the first that can still run, never a start whose sensor has ended. */
class StartPickTest {
    private val zone = ZoneId.of("Europe/Madrid")
    private val now = Instant.parse("2026-11-18T08:30:00Z") // 09:30 in Madrid

    @Test fun `the first day is the one whose sensor could still be running`() {
        assertEquals(LocalDate.of(2026, 11, 3), StartPick.earliest(now, zone, 15 * 1440))
    }

    @Test fun `a start that has already ended is refused, with its end`() {
        // 3 Nov 09:00 + 15 days = 18 Nov 09:00, half an hour ago
        val c = StartPick.check(Instant.parse("2026-11-03T08:00:00Z"), now, 15 * 1440)
        assertEquals(StartPick.Check.Ended(Instant.parse("2026-11-18T08:00:00Z")), c)
    }

    @Test fun `a running start says its end`() {
        val c = StartPick.check(Instant.parse("2026-11-17T20:15:00Z"), now, 10 * 1440)
        assertEquals(StartPick.Check.Ok(Instant.parse("2026-11-17T20:15:00Z"), Instant.parse("2026-11-27T20:15:00Z")), c)
    }
}
