// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data.settings

import app.mauri.sukrara.core.model.ChipBeside
import app.mauri.sukrara.core.model.NotificationStyle
import app.mauri.sukrara.core.model.storage.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Settings › Status bar › *Hide the chip* (#345, #281): while another app shows a Live Update, for every app but the ones
 * the person turned off. Off until they turn it on: it takes the glucose out of the status bar and needs Android's
 * notification access.
 */
object ChipHide {
    val On = SchemaSettings.bool("statusbar.chipHide", default = false)

    /** The packages the chip stays for, comma-separated. */
    private val Stays = SchemaSettings.text("statusbar.chipStays", default = "")

    fun stays(settings: SettingsRepository): Flow<Set<String>> = settings.flow(Stays).map(::packages).distinctUntilChanged()

    /** Whether the chip hides for [pkg]. */
    suspend fun set(
        settings: SettingsRepository,
        pkg: String,
        hides: Boolean,
    ) = settings.update(Stays) { stored ->
        val now = packages(stored)
        (if (hides) now - pkg else now + pkg).sorted().joinToString(",")
    }

    /** Sukrara has to know the other Live Updates: the option is on and the chip is what shows the glucose. */
    fun wanted(settings: SettingsRepository): Flow<Boolean> =
        combine(settings.flow(On), NotificationStyleSettings.flow(settings)) { on, style ->
            on && style == NotificationStyle.Chip
        }.distinctUntilChanged()

    /** What the chip does while the apps [showing] have a Live Update. */
    fun flow(
        settings: SettingsRepository,
        showing: Flow<Set<String>>,
    ): Flow<ChipBeside> = combine(wanted(settings), stays(settings), showing, ::decide).distinctUntilChanged()

    fun decide(
        wanted: Boolean,
        stays: Set<String>,
        showing: Set<String>,
    ): ChipBeside =
        when {
            !wanted || showing.isEmpty() -> ChipBeside.ALONE
            stays.containsAll(showing) -> ChipBeside.SHARES
            else -> ChipBeside.HIDES
        }

    private fun packages(stored: String): Set<String> = stored.split(',').filterTo(sortedSetOf()) { it.isNotEmpty() }
}
