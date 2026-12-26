// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.apple

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Android's `RedactTest` runs on a JVM; here the same rules go through the Apple build's own regular expressions. */
class ReportTest {
    private val report = ReportForSwift()

    private fun scrub(line: String) = report.scrub(listOf(line)).single()

    @Test fun nothingPrivateIsLeft() {
        report.know(listOf("Ana Puig", "Al"))
        val key = "nsec1" + "q".repeat(58)
        mapOf(
            "value 112 mg/dL" to "112",
            "bolus 4.5 u" to "4.5",
            "Ana Puig follows" to "Ana",
            "https://ana.example.com/api?token=abc123" to "ana.example",
            "token=abcdef" to "abcdef",
            "mail ana@example.com" to "ana@",
            "serial 0M00ABC12D" to "0M00ABC12D",
            key to key,
            "peripheral 1B4E28BA-2FA1-11D2-883F-0016D3CCA427" to "1B4E28BA",
            "asks my-site.fly.dev" to "my-site",
        ).forEach { (line, secret) -> assertFalse(secret in scrub(line), "$line -> ${scrub(line)}") }
    }

    @Test fun whatHelpsStays() {
        report.know(emptyList())
        listOf(
            "2026-12-26 04:31:07 link: connected, 3 readings",
            "CBErrorDomain code 7, try 2",
            "looked in the background: nothing new after 12 s",
        ).forEach { assertEquals(it, scrub(it)) }
    }

    @Test fun thePartsArePutTogether() {
        assertEquals("It broke\n\n—\nWhere: App\niPhone: iPhone18,1", report.body(" It broke ", listOf("Where: App", "iPhone: iPhone18,1")))
        val file = report.file(listOf("Last Crash", "Recent Activity"), listOf("", "a line"))
        assertTrue("Last Crash" !in file && "== Recent Activity ==\na line" in file)
        assertEquals("signal: 5", report.crash("app: 1.0\nphone: iPhone18,1\nsignal: 5", about = false))
    }
}
