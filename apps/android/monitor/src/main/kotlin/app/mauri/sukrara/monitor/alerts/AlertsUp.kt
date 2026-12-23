// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.Firing
import app.mauri.sukrara.core.model.AlarmsNow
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

    /** Each as its notification says it ([AlertNotifier.alarmUp]); one whose words fail is told by its plain name. */
    fun told(
        notifier: AlertNotifier,
        now: Long,
    ): AlarmsNow = AlarmsNow(alerts.map { notifier.alarmUp(it, now) } + listOfNotNull(sensorEnded?.let(notifier::alarmUp)), quiet, calm)
}
