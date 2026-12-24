// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.testing

import app.mauri.sukrara.core.model.support.Redact
import org.junit.rules.ExternalResource
import java.util.Collections

/**
 * The diagnostic log of a test, held to what a report promises (#312): *never included: glucose values, insulin
 * amounts, names, serial numbers or passwords*. Every class that logs gets `log = SentLog::line` in its tests, so the
 * lines of every scenario they play are checked, and the rule (`@get:Rule val sentLog = SentLog()`) fails the test that
 * wrote one that can't be sent: [Redact] would have to take something out of it, or it has one of the fixtures' names.
 */
class SentLog : ExternalResource() {
    override fun before() = wrong.clear()

    override fun after() {
        val found = wrong.toList()
        wrong.clear()
        if (found.isNotEmpty()) throw AssertionError("never in a report:\n" + found.joinToString("\n"))
    }

    companion object {
        private val wrong = Collections.synchronizedList(mutableListOf<String>())

        /** Everybody and every address in the fixtures (contracts/ and the tests' own). */
        private val people =
            Regex("(?i)\\b(n[uú]ria|anna|ana|marta|pau|dad|mum|mom|maurici|alex|test patient|example\\.(org|com))\\b")

        fun line(line: String) {
            val sent = Redact.scrub(line)
            if (sent != line) wrong += "$line\n    sent as: $sent"
            people.find(line)?.let { wrong += "$line\n    names ${it.value}" }
        }
    }
}
