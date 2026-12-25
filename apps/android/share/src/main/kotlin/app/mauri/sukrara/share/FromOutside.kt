// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.share

import app.mauri.sukrara.core.model.Survived
import java.lang.StackOverflowError

/**
 * Reads one message somebody else sent: one that can't be read, whatever that does to [read], is dropped (null) and
 * noted under [what] (the error's kind and place, never a word of the message), and what comes after it is read as
 * always. Around the reading alone: what Sukrara does with a message that was read is outside, where a fault of its own
 * still shows.
 *
 * Also an [OutOfMemoryError]: what was asked for is this message's alone (at most 1 Mi characters, a few dozen MB while
 * it is read) and goes with it. Whoever else is short of memory gets an error of their own.
 */
@Suppress("TooGenericExceptionCaught")
internal fun <T> fromOutside(what: String, read: () -> T?): T? =
    try {
        read()
    } catch (e: Throwable) {
        // any other error isn't the message's doing
        if (e !is RuntimeException && e !is StackOverflowError && e !is OutOfMemoryError) throw e
        Survived.report(what, e)
        null
    }
