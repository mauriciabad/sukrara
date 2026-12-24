// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.pump

import app.mauri.sukrara.core.platform.roundHalfUp

/**
 * A temp basal record in Nightscout's `Temp Basal` shape: [percent] is Nightscout's change from the scheduled basal
 * (−30 = 70 %), [suspend] a record that says it is a suspend (Loop's).
 */
data class TempRecord(
    val t: Long,
    val durationMin: Double,
    val absolute: Double? = null,
    val percent: Double? = null,
    val suspend: Boolean = false,
)

/** Temp basal records → delivery intervals, the reading traps (contracts/pump/README.md "Reading traps"; cases/delivery.json). */
object PumpDelivery {
    /** [scheduled]: the profile's basal (u/h, null = unknown). Records in any order; the newest may still run at [now]. */
    fun fromTemps(
        records: List<TempRecord>,
        scheduled: Double?,
        now: Long,
    ): List<DeliveryInterval> {
        val sorted = records.sortedBy { it.t }
        val out = mutableListOf<DeliveryInterval>()
        for ((i, r) in sorted.withIndex()) {
            val next = sorted.getOrNull(i + 1)?.t
            if (r.durationMin <= 0) {
                // a cancel: back to scheduled, not 0 u/h
                out += DeliveryInterval(DeliveryKind.Scheduled, r.t, next, rate = scheduled)
                continue
            }
            val expectedEnd = r.t + (r.durationMin * 60).roundHalfUp()
            val end =
                when {
                    next != null && next <= expectedEnd -> next
                    expectedEnd <= now -> expectedEnd
                    else -> null
                }
            val rate = r.absolute ?: r.percent?.let { p -> scheduled?.let { it * (100 + p) / 100 } }
            out +=
                if (r.suspend) {
                    DeliveryInterval(DeliveryKind.Suspended, r.t, end, expectedEnd, 0.0, why = SuspendWhy.Person)
                } else {
                    DeliveryInterval(DeliveryKind.Temp, r.t, end, expectedEnd, rate, r.percent?.let { 100 + it })
                }
            if (end == expectedEnd && (next == null || next > expectedEnd)) {
                out += DeliveryInterval(DeliveryKind.Scheduled, expectedEnd, next, rate = scheduled)
            }
        }
        return out
    }
}
