// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.minimed

import app.mauri.sukrara.core.data.carelink.CareLinkPumpMap
import app.mauri.sukrara.core.model.pump.AlarmKind
import app.mauri.sukrara.core.model.pump.PumpAlarm
import app.mauri.sukrara.core.model.pump.PumpSource
import app.mauri.sukrara.core.model.pump.PumpSourceInfo
import app.mauri.sukrara.core.model.pump.PumpStatus
import app.mauri.sukrara.core.model.pump.PumpUpdate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge

/**
 * The MiniMed source's pump (docs/54 I2; the Mac's the same, CareLink alone): one per person, fed by CareLink's answers
 * ([CareLinkChannel.pumpUpdates], [CareLinkPumpMap]) and, on Android, the pump's alerts from MiniMed Mobile's
 * notifications ([alerts]: [MiniMedSource.pumpAlarms], #288) through [MiniMedPumpAlarms]. The app attaches it to the pump
 * hub while MiniMed is the source.
 */
class MiniMedPumpSource(
    careLink: Flow<PumpUpdate>,
    alerts: Flow<List<PumpAlarm>> = emptyFlow(),
) : PumpSource {
    constructor(channel: CareLinkChannel, alerts: Flow<List<PumpAlarm>> = emptyFlow()) : this(channel.pumpUpdates, alerts)

    override val info: PumpSourceInfo = CareLinkPumpMap.INFO

    override val updates: Flow<PumpUpdate> =
        flow {
            val m = MiniMedPumpAlarms()
            merge(careLink.map { m.careLink(it) }, alerts.map { m.alerts(it) }).collect { it?.let { u -> emit(u) } }
        }
}

/**
 * CareLink's updates and the notification's alarms as one source (#288; one collector, in order): CareLink's status
 * replaces the status as before, its `alarm` (the newest open) taken from both; the notification's alarms are rows
 * upserted by kind and time, and re-send CareLink's last status with the newest alarm. A generic alarm (a title the table
 * lacks, [AlarmKind.Other]) is the status's alarm only when no known one is open.
 */
class MiniMedPumpAlarms {
    private var status: PumpStatus? = null
    private var notified: List<PumpAlarm> = emptyList()

    fun careLink(u: PumpUpdate): PumpUpdate {
        u.status?.let { status = it }
        return u.copy(status = u.status?.let(::patched))
    }

    /** The notification's alarms now; null = nothing to send (none yet, and none before). */
    fun alerts(alarms: List<PumpAlarm>): PumpUpdate? {
        if (alarms.isEmpty() && notified.isEmpty()) return null
        notified = alarms
        return PumpUpdate(status = status?.let(::patched), alarms = alarms)
    }

    private fun patched(s: PumpStatus): PumpStatus {
        val open = listOfNotNull(s.alarm?.takeIf { it.cleared == null }) + notified.filter { it.cleared == null }
        val known = open.filter { it.kind != AlarmKind.Other }
        return s.copy(alarm = (known.ifEmpty { open }).maxWithOrNull(compareBy({ it.t }, { it.kind.id })))
    }
}
