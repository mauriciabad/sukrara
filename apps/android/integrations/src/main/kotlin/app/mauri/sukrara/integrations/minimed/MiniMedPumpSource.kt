// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.minimed

import app.mauri.sukrara.core.data.carelink.CareLinkPumpMap
import app.mauri.sukrara.core.model.pump.AlarmKind
import app.mauri.sukrara.core.model.pump.IobPoint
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
import kotlin.math.abs

/**
 * The MiniMed source's pump (docs/54 I2; the Mac's the same, CareLink alone): one per person, fed by CareLink's answers
 * ([CareLinkChannel.pumpUpdates], [CareLinkPumpMap]) and, on Android, the pump's alerts ([alerts]:
 * [MiniMedSource.pumpAlarms], #288) and its active insulin ([iob]: [MiniMedSource.pumpIob], #315) from MiniMed Mobile's
 * notifications through [MiniMedPumpAlarms]. The app attaches it to the pump
 * hub while MiniMed is the source.
 */
class MiniMedPumpSource(
    careLink: Flow<PumpUpdate>,
    alerts: Flow<List<PumpAlarm>> = emptyFlow(),
    iob: Flow<IobPoint> = emptyFlow(),
) : PumpSource {
    constructor(
        channel: CareLinkChannel,
        alerts: Flow<List<PumpAlarm>> = emptyFlow(),
        iob: Flow<IobPoint> = emptyFlow(),
    ) : this(channel.pumpUpdates, alerts, iob)

    override val info: PumpSourceInfo = CareLinkPumpMap.INFO

    override val updates: Flow<PumpUpdate> =
        flow {
            val m = MiniMedPumpAlarms()
            merge(careLink.map { m.careLink(it) }, alerts.map { m.alerts(it) }, iob.map { m.iob(it) })
                .collect { it?.let { u -> emit(u) } }
        }
}

/**
 * CareLink's updates and the notification's alarms as one source (#288; one collector, in order): CareLink's status
 * replaces the status as before, its `alarm` (the newest open) taken from both; the notification's alarms are rows
 * upserted by kind and time, and re-send CareLink's last status with the newest alarm. A generic alarm (a title the table
 * lacks, [AlarmKind.Other]) is the status's alarm only when no known one is open.
 *
 * The notification's active insulin is a point of the series alone ([iob]): the hub's newest active insulin is the newer
 * of the status's and the series', each with its own time, so a fresh number never makes CareLink's older rate, pause or
 * mode look fresh. One measurement is one point: CareLink's copy of a number the notification gave is left out.
 */
class MiniMedPumpAlarms {
    private var status: PumpStatus? = null
    private var notified: List<PumpAlarm> = emptyList()
    private val points = ArrayDeque<IobPoint>()

    fun careLink(u: PumpUpdate): PumpUpdate {
        u.status?.let { status = it }
        return u.copy(status = u.status?.let(::patched), iob = u.iob.filter { p -> points.none { same(it, p) } })
    }

    /** A post's active insulin: a new point when it changed, or once a 5-min cycle; null = the same one shown again. */
    fun iob(p: IobPoint): PumpUpdate? {
        val last = points.lastOrNull()
        if (last != null && (p.t <= last.t || (p.units == last.units && p.t - last.t < STEADY_S))) return null
        points += p
        if (points.size > KEEP) points.removeFirst()
        return PumpUpdate(iob = listOf(p))
    }

    /** The same measurement from both ways: the notification a minute after the pump, CareLink at the pump's own time. */
    private fun same(
        a: IobPoint,
        b: IobPoint,
    ) = abs(a.t - b.t) <= SAME_S && abs(a.units - b.units) < SAME_U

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

    private companion object {
        const val STEADY_S = 240L
        const val SAME_S = 150L
        const val SAME_U = 0.05
        const val KEEP = 12
    }
}
