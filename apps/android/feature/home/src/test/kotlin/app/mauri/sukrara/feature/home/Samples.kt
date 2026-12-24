// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.home

import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.testing.trended
import java.time.Duration
import java.time.Instant
import kotlin.math.sin

/** Synthetic glucose for tests and the screenshot gallery (never real data). */
object Samples {
    val NOW: Instant = Instant.parse("2026-01-15T12:00:00Z")

    /** A gentle wave over 12 h ending [ageMin] before [NOW] at [last] mg/dL. */
    fun readings(
        last: Int = 112,
        ageMin: Long = 1,
        source: SourceId = SourceId.Libre3,
    ): List<Reading> {
        val end = NOW.minus(Duration.ofMinutes(ageMin))
        return (0 until 12 * 60 step 5)
            .map { i ->
                val t = end.minus(Duration.ofMinutes((12 * 60 - 5 - i).toLong()))
                val wave = (sin(i / 90.0) * 45).toInt()
                Reading(t, (last + wave - (sin((12 * 60 - 5) / 90.0) * 45).toInt()).coerceIn(40, 400), -1.2, source)
            }.trended()
    }

    fun wearer(
        last: Int = 112,
        ageMin: Long = 1,
        sensor: SensorState = SensorState.Active(NOW.plus(Duration.ofDays(9))),
    ): GlucoseState {
        val recent = readings(last, ageMin)
        return GlucoseState(
            spec = SourceSpec.YourSensor,
            latest = recent.last(),
            recent = recent,
            sensor = sensor,
            source = SourceStatus.Live(recent.last().t),
            alerts =
                app.mauri.sukrara.core.model
                    .AlertUiState(),
            link = null,
            monitoringStartedAt = NOW.minus(Duration.ofDays(3)),
        )
    }

    /**
     * Noon on two days with years of the real clock between them: code that reads the phone's clock, not the moment it is
     * given, takes everything on the first for long past and everything on the second for far ahead, whatever day the tests run.
     */
    val FAR_DAYS: List<Instant> = listOf(Instant.parse("2001-02-03T12:00:00Z"), Instant.parse("2037-02-03T12:00:00Z"))

    /** [wearer] as it is at [now] instead of [NOW]. */
    fun wearerAt(
        now: Instant,
        sensor: SensorState,
        ageMin: Long = 1,
    ): GlucoseState {
        val shift = Duration.between(NOW, now)
        val recent = readings(ageMin = ageMin).map { it.copy(t = it.t.plus(shift)) }
        return wearer(sensor = sensor).copy(
            latest = recent.last(),
            recent = recent,
            source = SourceStatus.Live(recent.last().t),
            monitoringStartedAt = now.minus(Duration.ofDays(3)),
        )
    }

    /** The same glucose read from [spec], its readings that source's own. */
    fun GlucoseState.from(spec: SourceSpec): GlucoseState {
        val source = spec.kind.readings.first()
        return copy(spec = spec, latest = latest?.copy(source = source), recent = recent.map { it.copy(source = source) })
    }

    fun noSensorYet(role: SourceSpec = SourceSpec.YourSensor) =
        GlucoseState.Initial.copy(
            spec = role,
            link =
                if (role ==
                    SourceSpec.TheirSukrara
                ) {
                    app.mauri.sukrara.core.model
                        .LinkState("Ana", null)
                } else {
                    null
                },
        )

    fun treatment(
        id: String = "t1",
        kind: TreatmentKind = TreatmentKind.RapidInsulin,
        amount: Double = 4.0,
        minutesAgo: Long = 40,
    ) = Treatment(
        id,
        kind,
        amount,
        NOW.minus(Duration.ofMinutes(minutesAgo)),
        modifiedAt = NOW.minus(Duration.ofMinutes(minutesAgo)),
        origin = TreatmentOrigin.Phone,
    )
}
