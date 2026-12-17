// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data.settings

import app.mauri.sukrara.core.model.NotificationStyle
import app.mauri.sukrara.core.model.SystemAccessState
import app.mauri.sukrara.core.model.UseRoot
import app.mauri.sukrara.core.model.storage.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * *Use root* (`root.use`, Settings › Advanced › Root): the one switch over everything that runs with root. What runs asks
 * [allowed] (through [lockWidget], [lockHide] and [NotificationStyleSettings.flow]); the pages ask [on].
 */
object RootSettings {
    val Use = SchemaSettings.text("root.use", UseRoot.Auto.key, UseRoot.entries.map { it.key }.toSet())

    /** Not turned off: what needs root may run (without root nothing does, whatever this says). */
    fun allowed(settings: SettingsRepository): Flow<Boolean> =
        settings.flow(Use).map { UseRoot.of(it) != UseRoot.Off }.distinctUntilChanged()

    /** The switch as the pages show it ([UseRoot.isOn]). */
    fun on(
        settings: SettingsRepository,
        access: Flow<SystemAccessState>,
    ): Flow<Boolean> =
        combine(settings.flow(Use), settings.flow(SurfaceSettings.StatusShow), access) { use, show, a ->
            UseRoot.of(use).isOn(a, text = NotificationStyle.of(show) == NotificationStyle.Text)
        }.distinctUntilChanged()

    /** The lock screen widget may show: its own switch, and this one not off. */
    fun lockWidget(settings: SettingsRepository): Flow<Boolean> =
        combine(settings.flow(SurfaceSettings.LockWidget), allowed(settings)) { widget, root -> widget && root }.distinctUntilChanged()

    /** The glucose notification steps aside under the widget ([SurfaceSettings.lockHide]), while the widget may show. */
    fun lockHide(settings: SettingsRepository): Flow<Boolean> =
        combine(SurfaceSettings.lockHide(settings), allowed(settings)) { hide, root -> hide && root }.distinctUntilChanged()

    /** Root was given to Sukrara: on from now, unless the person turned it off. */
    suspend fun given(settings: SettingsRepository) {
        if (UseRoot.of(settings.flow(Use).first()) == UseRoot.Auto) set(settings, true)
    }

    suspend fun set(
        settings: SettingsRepository,
        on: Boolean,
    ) = settings.set(Use, (if (on) UseRoot.On else UseRoot.Off).key)
}
