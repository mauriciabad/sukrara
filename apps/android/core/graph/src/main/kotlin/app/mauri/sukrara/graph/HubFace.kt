// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.graph.stats.toPoint

/**
 * [GlucoseCard.face] for a hub [state]: its newest reading and the sensor states the face decides on (ended; warming
 * up with its ready time, when known, where the number goes). The badge's label and life ring aren't used by the face. Kept out
 * of GlucoseCard.kt: that file runs inside System UI (HookCodeTest), and the app-side glyph surfaces only need this.
 */
fun GlucoseCard.face(
    state: GlucoseState,
    nowS: Long,
    surface: CardSurface,
    unit: GlucoseUnit,
): GlucoseLook = face(state.latest?.toPoint(), nowS, state.sensor.faceSensor(nowS), surface, unit)

/** The sensor as the face reads it: only an ended and a warming-up one change what stands in the value's place. */
fun SensorState.faceSensor(nowS: Long): SensorBadge.Look? =
    when (this) {
        SensorState.Ended -> {
            SensorBadge.Look(label = "", life = 0f, ended = true)
        }

        is SensorState.WarmingUp -> {
            SensorBadge.Look(
                label = "",
                life = 0f,
                ended = false,
                warmup = readyAt?.let { Freshness.timeText(it.epochSecond, nowS) }.orEmpty(),
                readyAt = readyAt?.epochSecond,
            )
        }

        else -> {
            null
        }
    }
