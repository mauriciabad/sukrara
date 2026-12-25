// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceProblem
import app.mauri.sukrara.core.model.SourceSpec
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

    /** A stop of Sukrara may cost an alert as long as no data counts, with readings as before the first one; signed out it can't. */
    @Test fun awaitsAsLongAsNoDataCounts() {
        fun awaits(s: GlucoseState) = (States.glucoseOf(s, null, false) as Glucose).awaits
        val watched = GlucoseState.Initial.copy(spec = SourceSpec.TheirSukrara, monitoringStartedAt = now)
        val reading = Reading(now, 107, null, SourceId.Relay)
        assertEquals(listOf(true, true), listOf(watched, watched.copy(latest = reading, recent = listOf(reading))).map(::awaits))
        assertEquals(listOf(false, false), listOf(watched.copy(monitoringStartedAt = null), GlucoseState.Initial).map(::awaits))
    }
}
