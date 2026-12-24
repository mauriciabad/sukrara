// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.pump

import app.mauri.sukrara.core.platform.LocalDate
import app.mauri.sukrara.core.platform.ZoneId
import app.mauri.sukrara.core.platform.instantOfEpochSecond
import app.mauri.sukrara.core.platform.roundHalfUp
import kotlin.math.abs
import kotlin.math.max

/** How a pump bolus reads in its row ([PumpList.bolus]). */
enum class BolusLook { Plain, Short, Extended, Unconfirmed }

/**
 * A pump bolus as its row says it: [units] given (unconfirmed: the programmed dose), [of] what was programmed when it
 * stopped short or is still going in, and an extended bolus's part [now] and the slow part [ext] over [minutes].
 */
data class BolusText(
    val look: BolusLook,
    val units: Double,
    val of: Double? = null,
    val now: Double? = null,
    val ext: Double? = null,
    val minutes: Int? = null,
)

/** The pump's unconfirmed bolus in the list (the ball pile, "1.5u?"): never a treatment. */
data class PumpPile(
    val record: String,
    val t: Long,
    val units: Double,
)

/** One stretch of automatic boluses in the list ("Automatic: 9 doses, 2.4u, 14:20–15:05"), its doses oldest first. */
data class PumpRun(
    val from: Long,
    val to: Long,
    val doses: List<AutoDose>,
) {
    val count: Int get() = doses.size
    val units: Double get() = (doses.sumOf { it.units } * 1000).roundHalfUp() / 1000.0
}

/** What the pump adds to her entries in a list: [piles] and [runs], each oldest first. */
data class PumpListRows(
    val piles: List<PumpPile> = emptyList(),
    val runs: List<PumpRun> = emptyList(),
)

/**
 * The treatment list for pump users (docs/50 "Treatments", contracts/pump/README.md "The treatment list",
 * cases/list.json; the Mac's PumpList the same): how a pump bolus reads, the unconfirmed piles and the automatic runs
 * a list shows beside her entries, the pump bolus near a dose she logs, and her boluses for the reservoir's daily use.
 */
object PumpList {
    /** A dose she logs this close to a pump bolus may be the same insulin: Add treatment asks first. */
    const val NEAR_S = 1800L

    /** A longer gap between two automatic boluses starts a new run. */
    const val RUN_GAP_S = 3600L

    private const val EPS = 0.0005

    /** How [d] reads in its row. */
    fun bolus(d: PumpBolusDetail): BolusText {
        val given = d.delivered ?: d.programmed ?: 0.0
        if (d.unconfirmed) return BolusText(BolusLook.Unconfirmed, d.programmed ?: given)
        val programmed = d.programmed
        val short = programmed != null && programmed - given > EPS
        val ext = d.extUnits?.takeIf { it > 0 }
        val minutes = d.extMinutes?.takeIf { it > 0 }
        if (ext != null && minutes != null) {
            val total = programmed ?: given
            val now = max(0.0, ((total - ext) * 1000).roundHalfUp() / 1000.0)
            // an extended bolus still running is no stop: only one that ended short says *of*
            val of = programmed.takeIf { short && d.ended != null && d.ended != BolusEnd.Completed }
            return BolusText(BolusLook.Extended, given, of, now, ext, minutes)
        }
        return if (short) BolusText(BolusLook.Short, given, programmed) else BolusText(BolusLook.Plain, given)
    }

    /**
     * What the list adds between [from] and [to] (epoch s) beside [entries] (the listed treatments' times by id): the
     * pump's unconfirmed boluses as piles and its automatic boluses as runs. A run ends after a gap over [RUN_GAP_S],
     * at any listed row between two doses, and at local midnight in [zone].
     */
    fun rows(
        entries: Map<String, Long>,
        boluses: List<PumpBolusDetail>,
        doses: List<AutoDose>,
        zone: ZoneId,
        from: Long,
        to: Long,
    ): PumpListRows {
        val piles =
            boluses
                .filter { it.treatment == null && it.unconfirmed && it.t in from..to }
                .sortedWith(compareBy({ it.t }, { it.record }))
                .map { PumpPile(it.record, it.t, bolus(it).units) }
        val marks = (entries.values + piles.map { it.t }).sorted()
        val auto = doses.filter { it.bolus && it.t in from..to }.sortedBy { it.t }
        val runs = mutableListOf<PumpRun>()
        var current = mutableListOf<AutoDose>()
        for (d in auto) {
            val prev = current.lastOrNull()
            val split =
                prev != null &&
                    (
                        d.t - prev.t > RUN_GAP_S ||
                            marks.any { it >= prev.t && it < d.t } ||
                            day(prev.t, zone) != day(d.t, zone)
                    )
            if (split) {
                runs += PumpRun(current.first().t, current.last().t, current)
                current = mutableListOf()
            }
            current += d
        }
        if (current.isNotEmpty()) runs += PumpRun(current.first().t, current.last().t, current)
        return PumpListRows(piles, runs)
    }

    /** The pump bolus within [NEAR_S] of [t] (the nearest; a tie: the later) as (time, units), else null. */
    fun near(
        boluses: List<PumpBolusDetail>,
        t: Long,
    ): Pair<Long, Double>? =
        boluses
            .filter { abs(it.t - t) <= NEAR_S && (it.treatment != null || it.unconfirmed) }
            .minWithOrNull(compareBy<PumpBolusDetail>({ abs(it.t - t) }, { -it.t }))
            ?.let { it.t to bolus(it).units }

    /**
     * Her boluses for the reservoir's daily use: with bolus details from the pump its boluses only (what she injected
     * never came from the reservoir; an unconfirmed one as programmed, the safe side), else the [rapid] she logged.
     */
    fun given(
        rapid: List<Pair<Long, Double>>,
        boluses: List<PumpBolusDetail>,
    ): List<Pair<Long, Double>> {
        val pump = boluses.filter { it.treatment != null || it.unconfirmed }
        if (pump.isEmpty()) return rapid
        return pump.sortedBy { it.t }.map { it.t to bolus(it).units }
    }

    private fun day(
        t: Long,
        zone: ZoneId,
    ): LocalDate = instantOfEpochSecond(t).atZone(zone).toLocalDate()
}
