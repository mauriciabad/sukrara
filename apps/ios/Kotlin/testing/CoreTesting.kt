// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("PackageDirectoryMismatch", "ktlint:standard:filename")

package app.mauri.sukrara.core.testing

import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.support.Redact
import platform.Foundation.NSProcessInfo
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

// Android's :core:testing as far as the tests that run here name it.

object Contracts {
    fun file(path: String): File = File("${NSProcessInfo.processInfo.environment["SUKRARA_CONTRACTS"]}/$path")
}

/** A clock tests move by hand. */
class FakeClock(
    var instant: Instant,
    override var zone: ZoneId = ZoneOffset.UTC,
) : Clock {
    override fun now(): Instant = instant
}

/** Nothing that a report would have to leave out is ever logged (#312). */
class SentLog {
    companion object {
        fun line(line: String) = check(Redact.scrub(line) == line) { "never in a report: $line" }
    }
}
