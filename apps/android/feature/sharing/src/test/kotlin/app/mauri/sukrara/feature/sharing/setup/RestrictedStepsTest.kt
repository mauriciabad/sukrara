// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.sharing.setup

import app.mauri.sukrara.core.model.minimed.AccessRestriction
import app.mauri.sukrara.core.model.minimed.RestrictedPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * When the checklist shows the steps past restricted settings and which one is to do (docs/51 "Restricted settings",
 * #216): a file install at once, another installer only after a return without access, a store's never.
 */
class RestrictedStepsTest {
    private fun of(
        r: AccessRestriction,
        phase: RestrictedPhase = RestrictedPhase.Start,
        access: Boolean = false,
        shown: Boolean = false,
    ) = RestrictedSteps.of(r, phase, access, shown)

    @Test
    fun `a store's install keeps the one access line`() {
        for (p in RestrictedPhase.entries) assertNull(of(AccessRestriction.None, p))
    }

    @Test
    fun `a file install shows the steps at once, the refusal first`() {
        val s = of(AccessRestriction.Restricted)!!
        assertEquals(RestrictedSteps(tried = false, allowed = false, access = false), s)
        assertEquals(Triple(true, false, false), Triple(s.tryAllow, s.appInfo, s.allow))
    }

    @Test
    fun `refused, App info is the step to do`() {
        val s = of(AccessRestriction.Restricted, RestrictedPhase.Refused)!!
        assertEquals(Triple(false, true, false), Triple(s.tryAllow, s.appInfo, s.allow))
    }

    @Test
    fun `allowed, the access is the step to do`() {
        val s = of(AccessRestriction.Restricted, RestrictedPhase.Allowed)!!
        assertEquals(RestrictedSteps(tried = true, allowed = true, access = false), s)
        assertEquals(Triple(false, false, true), Triple(s.tryAllow, s.appInfo, s.allow))
    }

    @Test
    fun `another installer, the steps only after a return without access, the refusal done`() {
        assertNull(of(AccessRestriction.Unsure))
        assertEquals(RestrictedSteps(tried = true, allowed = false, access = false), of(AccessRestriction.Unsure, RestrictedPhase.Refused))
    }

    @Test
    fun `access already on, the one line, on while the steps show, every step ticks`() {
        assertNull(of(AccessRestriction.Restricted, access = true))
        assertEquals(
            RestrictedSteps(tried = true, allowed = true, access = true),
            of(AccessRestriction.Restricted, access = true, shown = true),
        )
    }
}
