// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.follower

import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.core.data.settings.SettingsFrom
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import java.time.Instant

/**
 * A follower's *Settings from* (null [state] = this phone isn't a follower: nothing is offered). [choose] stores the
 * choice; [copyWearer] writes the wearer's mirrored values into this phone's own (false: none received yet);
 * [resetToDefault] writes the defaults into them. The alert runtime and every card follow at once. [alertsInUse] = the
 * alert settings the alert runtime runs (the mirrored rows per the choice over this phone's own), null while this
 * phone's own are used (Custom, or not a follower).
 */
interface SettingsFromPort {
    val state: Flow<SettingsFromState?>

    val alertsInUse: Flow<AlertSettings?> get() = flowOf(null)

    suspend fun choose(from: SettingsFrom)

    suspend fun copyWearer(): Boolean

    suspend fun resetToDefault()

    object None : SettingsFromPort {
        override val state: Flow<SettingsFromState?> = flowOf(null)

        override suspend fun choose(from: SettingsFrom) = Unit

        override suspend fun copyWearer() = false

        override suspend fun resetToDefault() = Unit
    }
}

/** The choice, the wearer's name (null = unknown) and when they last changed their settings (null = none received). */
data class SettingsFromState(
    val from: SettingsFrom,
    val wearerName: String?,
    val wearerChangedAt: Instant?,
)
