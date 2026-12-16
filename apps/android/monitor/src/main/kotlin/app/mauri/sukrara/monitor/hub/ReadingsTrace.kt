// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.hub

import java.time.Duration
import java.time.Instant

/**
 * What the diagnostic log says of the readings: that they came, never what they said. One line an hour while all is
 * well, and one when they come again after [GAP] without any: enough to see when they stopped.
 */
internal class ReadingsTrace {
    private var last: Instant? = null
    private var hour: Long? = null
    private var count = 0

    /** A reading arrived [now]: the lines to log, oldest first. */
    fun arrived(now: Instant): List<String> {
        val before = last
        last = now
        val lines = ArrayList<String>(2)
        val h = now.epochSecond / 3600
        if (hour != null && hour != h) {
            lines += "$count readings in the hour before"
            count = 0
        }
        hour = h
        count++
        when {
            before == null -> lines += "the first reading of this start"
            Duration.between(before, now) >= GAP -> lines += "readings again after ${Duration.between(before, now).seconds} s"
        }
        return lines
    }

    private companion object {
        /** Two readings of a source that gives one every 5 minutes are missing. */
        val GAP: Duration = Duration.ofMinutes(11)
    }
}
