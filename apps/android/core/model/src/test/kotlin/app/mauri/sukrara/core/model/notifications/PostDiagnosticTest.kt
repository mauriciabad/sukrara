// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.notifications

import org.junit.Assert.assertEquals
import org.junit.Test

/** What a reader may leave in the log of another app's post (#288, #312): never a number, each line once. */
class PostDiagnosticTest {
    @Test
    fun `numbers are masked in any script's digits, on one line`() {
        assertEquals("SG # · #,#", PostDiagnostic.mask("SG \u0666\u0665 · \u06f7,\u06f4"))
        assertEquals("\"# mg/dL ⏎ 'now'\"", PostDiagnostic.quoted("137 mg/dL\n\"now\""))
        assertEquals("null", PostDiagnostic.quoted(null))
        assertEquals(PostDiagnostic.MAX_TEXT + 2, PostDiagnostic.quoted("a".repeat(500)).length)
    }

    @Test
    fun `a line is written once, and again only when many others came between`() {
        val written = ArrayList<String>()
        val lines = DiagnosticLines { written += it }
        repeat(3) { lines.add("a") }
        assertEquals(listOf("a"), written)
        repeat(63) { lines.add("b$it") }
        lines.add("a")
        assertEquals("64 are remembered", 64, written.size)
        lines.add("c")
        lines.add("a")
        assertEquals(listOf("c", "a"), written.takeLast(2))
    }
}
