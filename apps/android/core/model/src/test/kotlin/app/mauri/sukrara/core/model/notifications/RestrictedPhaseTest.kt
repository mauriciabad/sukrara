// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.notifications

import org.junit.Assert.assertEquals
import org.junit.Test

/** The steps past restricted settings move on from where the person came back from (docs/51 "Restricted settings"). */
class RestrictedPhaseTest {
    @Test
    fun `back from the access page without it, Android refused`() {
        assertEquals(RestrictedPhase.Refused, RestrictedPhase.Start.back(fromAppInfo = false, access = false))
        assertEquals(RestrictedPhase.Refused, RestrictedPhase.Refused.back(fromAppInfo = false, access = false))
    }

    @Test
    fun `back from App info, allowed, the access page next`() {
        assertEquals(RestrictedPhase.Allowed, RestrictedPhase.Refused.back(fromAppInfo = true, access = false))
    }

    @Test
    fun `still refused after App info, that step again`() {
        assertEquals(RestrictedPhase.Refused, RestrictedPhase.Allowed.back(fromAppInfo = false, access = false))
    }

    @Test
    fun `access on, the phase stays (every step ticks from the access)`() {
        for (p in RestrictedPhase.entries) {
            assertEquals(p, p.back(fromAppInfo = false, access = true))
            assertEquals(p, p.back(fromAppInfo = true, access = true))
        }
    }
}
