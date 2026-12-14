// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.minimed

import app.mauri.sukrara.core.data.carelink.CareLinkPumpMap
import app.mauri.sukrara.core.model.pump.PumpSource
import app.mauri.sukrara.core.model.pump.PumpSourceInfo
import app.mauri.sukrara.core.model.pump.PumpUpdate
import kotlinx.coroutines.flow.Flow

/**
 * The MiniMed source's pump (docs/54 I2; the Mac's the same): one per person, fed by CareLink's answers
 * ([CareLinkChannel.pumpUpdates], [CareLinkPumpMap]). The app attaches it to the pump hub while MiniMed is the source.
 */
class MiniMedPumpSource(
    channel: CareLinkChannel,
) : PumpSource {
    override val info: PumpSourceInfo = CareLinkPumpMap.INFO
    override val updates: Flow<PumpUpdate> = channel.pumpUpdates
}
