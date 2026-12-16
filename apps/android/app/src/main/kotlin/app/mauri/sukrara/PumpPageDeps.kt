// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.pump.PumpParams
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.storage.TreatmentsRepository
import app.mauri.sukrara.feature.home.pump.PumpDeps
import app.mauri.sukrara.feature.treatments.SetCare
import app.mauri.sukrara.graph.GraphConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/** What the Pump page shows: the pump hub, the last month's entries, the card's pump settings. */
class PumpPageDeps(
    override val clock: Clock,
    override val pump: Flow<PumpState>,
    treatments: TreatmentsRepository,
    config: Flow<GraphConfig>,
    override val clockOff: Flow<Long?> = flowOf(null),
) : PumpDeps {
    override val treatments: Flow<List<Treatment>> = treatments.since(clock.now().minusSeconds(SetCare.RECENT_S))

    override val params: Flow<PumpParams> = config.map { it.pumpParams() }
}
