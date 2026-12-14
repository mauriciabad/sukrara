// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.pump.PumpParams
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.SetChoice
import app.mauri.sukrara.core.model.pump.SetConfig
import app.mauri.sukrara.core.model.storage.SettingsRepository
import app.mauri.sukrara.core.model.storage.TreatmentsRepository
import app.mauri.sukrara.feature.home.pump.PumpDeps
import app.mauri.sukrara.feature.treatments.SetCare
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.GraphSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Instant

/** The Pump page's reads and writes: the pump hub, the last month's entries, the card's pump settings, [SetCare]. */
class PumpPageDeps(
    override val clock: Clock,
    override val pump: Flow<PumpState>,
    treatments: TreatmentsRepository,
    config: Flow<GraphConfig>,
    private val sets: SetCare,
    private val settings: SettingsRepository,
) : PumpDeps {
    override val treatments: Flow<List<Treatment>> = treatments.since(clock.now().minusSeconds(SetCare.RECENT_S))

    override val params: Flow<PumpParams> = config.map { it.pumpParams() }

    override val choice: Flow<SetChoice?> = sets.choice

    override suspend fun changed(
        at: Instant?,
        type: String?,
    ): Treatment? = sets.changed(at, type)

    override suspend fun retype(
        entry: Treatment,
        type: String,
    ): Treatment? = sets.retype(entry, type)

    override suspend fun undo(entry: Treatment): Boolean = sets.undo(entry)

    override suspend fun setConfig(config: SetConfig) {
        settings.set(GraphSettings.Pump.Sets, config.chosen.joinToString(","))
        settings.set(GraphSettings.Pump.SetOwnDays, config.ownDays.toDouble())
        settings.set(GraphSettings.Pump.SetRule, config.rule.id)
        settings.set(GraphSettings.Pump.SetDefault, config.default)
    }
}
