// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceProblem
import app.mauri.sukrara.core.model.SourceStatus
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

/** Why there is no value, and since when (docs/67 `why`). */
class WhyTest {
    private val now = Instant.ofEpochSecond(1_798_135_200)

    /** After a start with nothing new read a source gives the time of its last try, which moves on with each. */
    @Test fun sinceIsTheLastReading() {
        val read = now.minusSeconds(1_800)
        val reading = Reading(read, 107, null, SourceId.Libre3)
        val s = GlucoseState.Initial.copy(latest = reading, recent = listOf(reading), source = SourceStatus.Interrupted(now, SourceProblem.Offline))
        assertEquals(read.epochSecond, (States.whyOf(s, now) as Why).since)
        assertEquals("offline", (States.whyOf(s, now) as Why).problem)
        assertEquals(null, (States.whyOf(s.copy(latest = null, recent = emptyList()), now) as Why).since)
    }
}
