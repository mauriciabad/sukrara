// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.notifications

import org.junit.Assert.assertEquals
import org.junit.Test

/** What is loaded from another app is kept while it is the same install of the same version. */
class PerVersionTest {
    private var loads = 0
    private val kept = PerVersion<String>()

    private fun get(
        pkg: String,
        versionCode: Long,
    ) = kept.get(pkg, versionCode) { "$pkg $versionCode, load ${++loads}" }

    @Test
    fun `loaded once for a version, again for another one or another package`() {
        assertEquals("a 1, load 1", get("a", 1))
        assertEquals("a 1, load 1", get("a", 1))
        assertEquals("a 2, load 2", get("a", 2))
        assertEquals("b 2, load 3", get("b", 2))
    }

    /** A split of the app's own language, a debug build put over itself: replaced, the version code is the same. */
    @Test
    fun `installed again at the same version, loaded again`() {
        get("a", 1)
        kept.forget()
        assertEquals("a 1, load 2", get("a", 1))
    }

    @Test
    fun `a load that fails isn't kept`() {
        runCatching { kept.get("a", 1) { error("not here") } }
        assertEquals("a 1, load 1", get("a", 1))
    }
}
