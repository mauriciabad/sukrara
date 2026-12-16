// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.pump

/**
 * What a follower knows of the wearer's pump alarms now (contracts/alerts/SPEC.md §8): the newest pump event's alarms
 * open at its [t] (the source's last contact), old from [staleS] after it (`PumpFresh.staleAfterS`, the moment the card
 * strikes the pump). [pump] false = the wearer has no pump any more (`{"v":5,"type":"pump"}`). The newest event is the
 * whole truth of now: an alarm it doesn't list as open is over.
 */
data class PumpAlarmsNow(
    val t: Long,
    val staleS: Long,
    val open: List<PumpAlarm> = emptyList(),
    val pump: Boolean = true,
) {
    /** Fresh at [now]: not old yet (a time in the future counts as now). */
    fun fresh(now: Long): Boolean = pump && now - minOf(t, now) < staleS

    companion object {
        val NoPump = PumpAlarmsNow(0, 0, pump = false)
    }
}
