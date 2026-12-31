// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.history

import app.mauri.sukrara.core.data.carelink.CareLinkClocks
import app.mauri.sukrara.core.data.carelink.ReportWindow
import app.mauri.sukrara.core.model.pump.PumpSets
import java.time.LocalDate
import kotlin.math.abs

/** Read only the days of this change, spanning midnight on the pump's own clock. Never import the report. */
internal suspend fun CareLinkOnline.filledSet(at: Long, now: Long, clocks: CareLinkClocks): Long? {
    if (clocks.doubtUntilS >= at || clocks.late != null || clocks.pins.isEmpty()) return null
    val offset = clocks.anchors.lastOrNull()?.offsetS ?: return null

    fun date(t: Long) = LocalDate.ofEpochDay(Math.floorDiv(t - offset, 86_400L))
    val range = ReportWindow(date(at - PumpSets.WITH_REFILL_S), date(now))
    totals = true // No need to ask for automatic insulin dose by dose.
    val content = window(begin(), range)
    val report = (CareLinkCsv.parse(content) as? CareLinkCsv.Result.Ok)?.parsed ?: return null
    val pump = report.devices.singleOrNull()?.takeIf { it.serial.isNotBlank() } ?: return null
    // At least three matching live stamps. A guessed zone or a stale report can never move a reminder.
    val placed = CareLinkCsv.pinned(pump, clocks.pins) ?: return null
    if (placed != -offset) return null
    return pump.pump.filledSets
        .map { it - placed }
        .singleOrNull { it <= now && abs(it - at) <= PumpSets.WITH_REFILL_S }
}
