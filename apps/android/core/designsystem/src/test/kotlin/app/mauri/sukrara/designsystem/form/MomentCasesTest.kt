// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.form

import androidx.compose.runtime.saveable.SaverScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * The dialog's cases of a picked day and time (#315), on the form's own state. `form/moment-days.json` is a copy of the
 * `days` list of contracts/treatments/treatment-form.json on the branch quick-look-315: it goes, and this reads the
 * contract, once that branch is on next.
 */
class MomentCasesTest {
    @Test
    fun thePickedDayAndTime() {
        val text = checkNotNull(javaClass.getResource("/form/moment-days.json")).readText()
        val cases =
            Json
                .parseToJsonElement(text)
                .jsonObject
                .getValue("days")
                .jsonArray
        assertEquals(24, cases.size)
        for (c in cases) {
            fun of(key: String) = c.jsonObject[key]?.jsonPrimitive?.contentOrNull
            val zone = ZoneId.of(of("zone"))
            val now = Instant.parse(of("now"))
            val day = LocalDate.parse(of("day"))
            val minute = LocalTime.parse(of("pick")).toSecondOfDay() / 60
            val state = MomentState(of("own")?.let { Moment.of(Instant.parse(it), zone) } ?: Moment.Now)
            // picked as the form does it: the day, another time, the time; and kept through a rotation
            state.moment = state.moment.on(day, now, zone).at((minute + 61) % Moment.MINUTES)
            state.moment = (state.moment as Moment.At).at(minute)
            val expected = of("at")?.let(Instant::parse)
            assertEquals(of("name"), expected, state.instant(now, zone))
            val saved = with(MomentState.Saver) { SaverScope { true }.save(state) }
            assertEquals(of("name"), expected, MomentState.Saver.restore(saved!!)!!.instant(now, zone))
        }
    }
}
