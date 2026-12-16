// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.protocol

import app.mauri.sukrara.protocol.event.InvalidPayload
import app.mauri.sukrara.protocol.event.TreatmentCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test

/** *Set changed* entries (contracts/treatments SPEC §1 "Set changed entries", treatment format 2): `st` and `sd`. */
class TreatmentSiteTest {
    private val site =
        """{"v":3,"id":"6f1c2b9a-0d3e-4c5f-8a7b-0123456789ab","k":"site","a":0,"t":1792075020,"n":"left arm","u":1792075200000,""" +
            """"del":false,"o":"phone","st":"minimed-extended","sd":7}"""

    @Test fun `a site entry keeps its type and length through decode and encode`() {
        val p = TreatmentCodec.decode(site)
        assertEquals("site", p.kind)
        assertEquals("minimed-extended", p.siteType)
        assertEquals(7, p.siteDays)
        assertEquals(site, TreatmentCodec.encode(p))
    }

    @Test fun `type and length are optional`() {
        val p = TreatmentCodec.decode(site.replace(""","st":"minimed-extended","sd":7""", ""))
        assertNull(p.siteType)
        assertNull(p.siteDays)
    }

    @Test fun `only a site entry carries them`() {
        val p = TreatmentCodec.decode(site.replace("\"k\":\"site\"", "\"k\":\"note\""))
        assertNull(p.siteType)
        assertNull(p.siteDays)
    }

    @Test fun `a length out of 1-30 days or not whole is refused, so is a long type`() {
        for (bad in listOf(
            site.replace("\"sd\":7", "\"sd\":0"),
            site.replace("\"sd\":7", "\"sd\":31"),
            site.replace("\"sd\":7", "\"sd\":2.5"),
        )) {
            try {
                TreatmentCodec.decode(bad)
                fail(bad)
            } catch (_: InvalidPayload) {
            }
        }
        try {
            TreatmentCodec.decode(site.replace("minimed-extended", "x".repeat(33)))
            fail("long st")
        } catch (_: InvalidPayload) {
        }
    }

    @Test fun `version 1 is another version`() {
        try {
            TreatmentCodec.decode(site.replace("\"v\":3", "\"v\":2"))
            fail("v2 accepted")
        } catch (_: Exception) {
        }
    }
}
