// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/** #268: when Sukrara may offer to read the sensor itself, and when home's move tip is due. */
class MoveRulesTest {
    private val zone = ZoneId.of("Europe/Madrid")

    /** 15:00 in Madrid (winter: UTC+1). */
    private val afternoon = Instant.parse("2026-12-02T14:00:00Z")

    /** A LibreLinkUp reading every minute over [days] before [now], with [gapMinutes] missing at the start. */
    private fun everyMinute(
        now: Instant,
        days: Long = 3,
        gapMinutes: Long = 0,
    ): List<Instant> = (0 until days * 1440 - gapMinutes).map { now.minus(Duration.ofMinutes(it)) }

    @Test fun `only the Libre 3 app's upload, a tested family, your glucose and no loop app`() {
        assertTrue(MoveRules.libre3App(40068))
        // LibreLink, unknown (not said yet), the new Libre app's sensors (never taken over)
        assertFalse(MoveRules.libre3App(40066))
        assertFalse(MoveRules.libre3App(0))
        assertFalse(MoveRules.libre3App(null))
        assertTrue(MoveRules.mayOffer(yours = true, testedFamily = true, loopApp = false, libre3App = true))
        assertFalse(MoveRules.mayOffer(yours = true, testedFamily = true, loopApp = false, libre3App = false))
        assertFalse(MoveRules.mayOffer(yours = true, testedFamily = true, loopApp = true, libre3App = true))
        assertFalse(MoveRules.mayOffer(yours = false, testedFamily = true, loopApp = false, libre3App = true))
    }

    @Test fun `LibreLinkUp picked, reading directly is recommended for a Libre 3 from the Libre 3 app, never beside a loop app`() {
        fun rec(
            loop: Boolean = false,
            family: Boolean? = null,
            l3: Boolean? = null,
            here: Boolean = false,
        ) = MoveRules.recommendDirect(loop, family, l3, here)
        // the account's sensor known: the Libre 3 app's Libre 3 only
        assertTrue(rec(family = true, l3 = true))
        assertFalse(rec(family = false, l3 = true, here = true))
        assertFalse(rec(family = true, l3 = false, here = true))
        // not known yet: the Libre 3 app on this phone is the evidence
        assertTrue(rec(here = true))
        assertTrue(rec(family = true, here = true))
        assertFalse(rec())
        assertFalse(rec(family = true))
        // a loop or pump app holds the CGM: never
        assertFalse(rec(loop = true, family = true, l3 = true, here = true))
    }

    @Test fun `three days at 95 percent of minutes are the evidence`() {
        assertTrue(MoveRules.covered(everyMinute(afternoon), afternoon))
        // 5 % missing (216 of 4,320 minutes) still counts; more doesn't
        assertTrue(MoveRules.covered(everyMinute(afternoon, gapMinutes = 216), afternoon))
        assertFalse(MoveRules.covered(everyMinute(afternoon, gapMinutes = 217), afternoon))
        // two days only: not yet
        assertFalse(MoveRules.covered(everyMinute(afternoon, days = 2), afternoon))
        // two readings in one minute count once
        val doubled = everyMinute(afternoon, days = 2).flatMap { listOf(it, it.plusSeconds(20)) }
        assertFalse(MoveRules.covered(doubled, afternoon))
    }

    @Test fun `the tip waits for daytime, no alert and no maintenance`() {
        fun due(
            now: Instant = afternoon,
            alerting: Boolean = false,
            maintenance: Boolean = false,
            offered: Boolean = true,
            covered: Boolean = true,
        ) = MoveRules.tipDue(offered, covered, now, zone, alerting, maintenance)
        assertTrue(due())
        assertFalse(due(offered = false))
        assertFalse(due(covered = false))
        assertFalse(due(alerting = true))
        assertFalse(due(maintenance = true))
        // 07:59 and 21:00 in Madrid: night
        assertFalse(due(now = Instant.parse("2026-12-02T06:59:00Z")))
        assertTrue(due(now = Instant.parse("2026-12-02T07:00:00Z")))
        assertTrue(due(now = Instant.parse("2026-12-02T19:59:00Z")))
        assertFalse(due(now = Instant.parse("2026-12-02T20:00:00Z")))
    }
}
