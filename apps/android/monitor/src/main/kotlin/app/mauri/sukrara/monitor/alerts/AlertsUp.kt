// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.Firing
import app.mauri.sukrara.core.model.AlertQuietSide

/** The alerts up on this phone now ([AlertRuntime.up]), the newest ring first, with what their words need. */
data class AlertsUp(
    val alerts: List<Alert> = emptyList(),
    val sensorEnded: Ended? = null,
    /** The sides that are quiet, as every surface has them. */
    val quiet: List<AlertQuietSide> = emptyList(),
    /** A reading of now between the low and the high alert's levels, whether those alerts are on or not. */
    val calm: Boolean = false,
) {
    /** Whether [kind] rings like an alarm as it is up now; null = it isn't up. */
    fun alarm(kind: AlertKind): Boolean? =
        alerts.firstOrNull { it.firing.kind == kind }?.let { it.settings.rule(kind).alarm || it.firing.escalated }

    data class Alert(
        val firing: Firing,
        val settings: AlertSettings,
        val who: String?,
        val relaxedMin: Int,
    )

    /** *Sensor ended* on a phone that follows (SPEC §10). */
    data class Ended(
        val who: String?,
        val sure: Boolean,
        val alarm: Boolean,
    )
}
