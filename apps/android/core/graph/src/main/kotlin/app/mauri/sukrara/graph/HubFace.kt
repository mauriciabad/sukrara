// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.SensorPhase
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
): GlucoseLook = state.latest?.toPoint().let { face(it, nowS, state.sensor.faceSensor(it?.t, nowS), surface, unit) }

/**
 * The sensor as the face reads it, the newest reading at [latestT]: only one past its end, an ended and a warming-up one
 * change what stands in the value's place or beside it. The end by the card's own rule ([SensorLife.phase]).
 */
fun SensorState.faceSensor(
    latestT: Long?,
    nowS: Long,
): SensorBadge.Look? =
    when (this) {
        SensorState.Ended -> {
            SensorBadge.Look(label = "", life = 0f, ended = true)
        }

        is SensorState.Active, is SensorState.PastEnd -> {
            when (cardInfo()?.let { SensorLife.phase(it, latestT, nowS) }) {
                SensorPhase.PAST_END -> SensorBadge.Look(label = "", life = 0f, ended = false, pastEnd = true)
                SensorPhase.ENDED -> SensorBadge.Look(label = "", life = 0f, ended = true)
                else -> null
            }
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
