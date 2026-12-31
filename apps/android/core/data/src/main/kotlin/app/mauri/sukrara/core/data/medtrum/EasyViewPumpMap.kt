// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data.medtrum

import app.mauri.sukrara.core.model.pump.AlarmKind
import app.mauri.sukrara.core.model.pump.DeliveryInterval
import app.mauri.sukrara.core.model.pump.DeliveryKind
import app.mauri.sukrara.core.model.pump.IobCounts
import app.mauri.sukrara.core.model.pump.IobPoint
import app.mauri.sukrara.core.model.pump.ModeBy
import app.mauri.sukrara.core.model.pump.ModeKind
import app.mauri.sukrara.core.model.pump.PartBy
import app.mauri.sukrara.core.model.pump.PartKind
import app.mauri.sukrara.core.model.pump.PumpAlarm
import app.mauri.sukrara.core.model.pump.PumpAlgorithm
import app.mauri.sukrara.core.model.pump.PumpCaps
import app.mauri.sukrara.core.model.pump.PumpDeliveryNow
import app.mauri.sukrara.core.model.pump.PumpInsulin
import app.mauri.sukrara.core.model.pump.PumpIob
import app.mauri.sukrara.core.model.pump.PumpMode
import app.mauri.sukrara.core.model.pump.PumpPart
import app.mauri.sukrara.core.model.pump.PumpRank
import app.mauri.sukrara.core.model.pump.PumpSourceInfo
import app.mauri.sukrara.core.model.pump.PumpStatus
import app.mauri.sukrara.core.model.pump.PumpUpdate
import app.mauri.sukrara.core.model.pump.SiteLook
import app.mauri.sukrara.core.model.pump.SuspendWhy
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlin.math.abs

/** A mode or alarm said in earlier answers: since when, and who (a mode) or the pump's code (an alarm). */
@Serializable
data class EvSeen(
    val since: Long,
    val by: String? = null,
    val code: String? = null,
)

/** What the next answer's mapping needs from the earlier ones (pump.json's memory; kept in the source's state file). */
@Serializable
data class EasyViewPumpMemory(
    /** Modes running, by [ModeKind] id. */
    val modes: Map<String, EvSeen> = emptyMap(),
    /** Alarms open, by [AlarmKind] id. */
    val alarms: Map<String, EvSeen> = emptyMap(),
    /** Since when the pump holds insulin back for a low, null = it doesn't. */
    val low: Long? = null,
    /** The patch's start as first said. */
    val patch: Long? = null,
)

/**
 * THE Medtrum source's pump data (contracts/sources/medtrum/pump.json; the Mac's `EasyViewPumpMap`): one EasyView
 * `pump_status` → one [PumpUpdate], the modes, alarms and the low suspend opened when first said and closed at the
 * first answer that no longer says them. What EasyView sends without a source explaining it (the basal rate under
 * automation, automation itself, boluses) is left out (README.md "Left out").
 */
object EasyViewPumpMap {
    /** The catalogue's set (contracts/pump/sets.json). */
    const val PATCH_TYPE = "medtrum-nano"
    const val PATCH_DAYS = 3

    /** A patch start within this of the kept one is the same patch (whole minutes and the answer's time jitter). */
    const val SAME_PATCH_S = 3600L

    private const val ACTIVATED = 6
    private val RUNNING = setOf(ACTIVATED, 32, 33)

    /** Status 6 alone explicitly reports activation. The countdown must agree within one polling interval. */
    fun activation(ps: JsonObject, update: PumpUpdate?, prior: EasyViewPumpMemory): Long? {
        if (num(ps, "status") != ACTIVATED.toDouble()) return null
        val t = update?.status?.t ?: return null
        return update.parts.singleOrNull { it.kind == PartKind.Site }?.start?.takeIf {
            it != prior.patch &&
                t - it in 0..EasyViewPoll.EVERY_S
        }
    }

    private val LOW = setOf(64, 65)
    private val PAUSE = setOf(1, 2, 3, 4, 5, 69)

    /** The pump stopped itself: the alarm each code raises. */
    private val STOPPED =
        mapOf(
            66 to AlarmKind.DeliveryStopped,
            67 to AlarmKind.DeliveryStopped,
            68 to AlarmKind.DeliveryStopped,
            96 to AlarmKind.Occlusion,
            97 to AlarmKind.PodExpired,
            98 to AlarmKind.InsulinEmpty,
            99 to AlarmKind.DeliveryStopped,
            100 to AlarmKind.DeliveryStopped,
            101 to AlarmKind.DeliveryStopped,
            102 to AlarmKind.BatteryEmpty,
            103 to AlarmKind.DeliveryStopped,
            128 to AlarmKind.DeliveryStopped,
        )

    /** A patch on the body: its remaining time counts. */
    private val PATCH_ON = RUNNING + LOW + setOf(66, 67, 68, 69) + (96..103)

    /** Who the Medtrum source is to the hub (pump.json `info`). */
    val INFO =
        PumpSourceInfo(
            id = "medtrum",
            model = "medtrum_nano",
            algorithm = PumpAlgorithm.Unknown,
            caps =
                PumpCaps(
                    liveRate = false,
                    // no source says which of its boluses are automatic (docs/54 Risks): *Automatic corrections* hidden
                    separatesAutoBoluses = false,
                    sendsIob = true,
                    sendsMinus = false,
                    sendsMax = false,
                    liveBolus = false,
                ),
            rank = PumpRank.Online,
            everyS = EasyViewPoll.EVERY_S,
            delayS = 120,
        )

    private fun num(
        o: JsonObject,
        k: String,
    ): Double? = (o[k] as? JsonPrimitive)?.takeIf { !it.isString && it.booleanOrNull == null }?.doubleOrNull

    /** [ps] → its update (null: no updateTime) and the memory for the next one. */
    fun update(
        ps: JsonObject,
        memory: EasyViewPumpMemory,
    ): Pair<PumpUpdate?, EasyViewPumpMemory> {
        val t = num(ps, "updateTime")?.toLong() ?: return null to memory
        val code = num(ps, "status")?.toInt()
        val delivery =
            when (code) {
                in RUNNING -> DeliveryKind.Unknown to null
                in LOW -> DeliveryKind.Suspended to SuspendWhy.Low
                in PAUSE -> DeliveryKind.Suspended to SuspendWhy.Person
                in STOPPED -> DeliveryKind.Suspended to SuspendWhy.Fault
                else -> null
            }
        val want =
            when (code) {
                in PAUSE -> mapOf(ModeKind.Pause to ModeBy.Person)
                in STOPPED -> mapOf(ModeKind.Stopped to ModeBy.Pump)
                else -> emptyMap()
            }
        val memModes = memory.modes.toMutableMap()
        val modes = ArrayList<PumpMode>()
        for (kind in listOf(ModeKind.Stopped, ModeKind.Pause)) {
            val had = memModes[kind.id]
            val by = want[kind]
            if (by != null) {
                val since = had?.since ?: t
                memModes[kind.id] = EvSeen(since, by.id)
                modes += mode(kind, since, null, by)
            } else if (had != null) {
                memModes -= kind.id
                modes += mode(kind, had.since, t, ModeBy.of(had.by) ?: ModeBy.Person)
            }
        }
        val wantAlarm = code?.let { c -> STOPPED[c]?.let { mapOf(it.id to c.toString()) } }.orEmpty()
        val memAlarms = memory.alarms.toMutableMap()
        val alarms = ArrayList<PumpAlarm>()
        val open = ArrayList<PumpAlarm>()
        for (id in (wantAlarm.keys + memAlarms.keys).toSortedSet()) {
            val kind = AlarmKind.of(id) ?: continue
            val had = memAlarms[id]
            val c = wantAlarm[id]
            if (c != null) {
                val since = if (had != null && had.code == c) had.since else t
                memAlarms[id] = EvSeen(since, code = c)
                PumpAlarm(kind, c, since).also {
                    alarms += it
                    open += it
                }
            } else if (had != null) {
                memAlarms -= id
                alarms += PumpAlarm(kind, had.code, had.since, cleared = t)
            }
        }
        var low = memory.low
        val intervals = ArrayList<DeliveryInterval>()
        if (code in LOW) {
            val since = low ?: t
            low = since
            intervals += DeliveryInterval(DeliveryKind.Suspended, since, why = SuspendWhy.Low)
        } else if (low != null) {
            intervals += DeliveryInterval(DeliveryKind.Suspended, low, t, why = SuspendWhy.Low)
            low = null
        }
        var patch = memory.patch
        val parts = ArrayList<PumpPart>()
        val left = num(ps, "remainingTime")
        if (code in PATCH_ON && left != null && left > 0) {
            var start = t + left.toLong() * 60 - PATCH_DAYS * 86_400L
            val kept = patch
            if (kept != null && abs(start - kept) <= SAME_PATCH_S) start = kept
            patch = start
            parts += PumpPart(PartKind.Site, SiteLook.Pod, PATCH_TYPE, PATCH_DAYS, start, PartBy.Pump)
        }
        val iob = num(ps, "iob")?.let { PumpIob(it, IobCounts.Bolus, t) }
        val status =
            PumpStatus(
                t = t,
                model = INFO.model,
                algorithm = INFO.algorithm,
                delivery = delivery?.let { PumpDeliveryNow(it.first, it.second, t = t) },
                iob = iob,
                insulin = num(ps, "remainingDose")?.let { PumpInsulin(it, t = t) },
                alarm = open.maxWithOrNull(compareBy({ it.t }, { it.kind.id })),
            )
        val u =
            PumpUpdate(
                status = status,
                iob = listOfNotNull(iob?.let { IobPoint(t, it.units) }),
                intervals = intervals,
                modes = modes,
                parts = parts,
                alarms = alarms,
            )
        return u to EasyViewPumpMemory(memModes, memAlarms, low, patch)
    }

    private fun mode(
        kind: ModeKind,
        since: Long,
        end: Long?,
        by: ModeBy,
    ) = PumpMode(id = "medtrum-${kind.id}-$since", kind = kind, start = since, end = end, by = by)
}

/** When the Medtrum source asks again (contracts/sources/medtrum/poll.json). */
object EasyViewPoll {
    const val EVERY_S = 120L
    val BACKOFF_S = listOf(120L, 300L, 600L, 900L)
    const val RATE_LIMITED_MIN_S = 600L
    const val NOT_SHARED_S = 900L

    /** Seconds until the next call after [outcome] (`notShared`: an answer with nobody's pump), null = only when she acts. */
    fun wait(
        outcome: String,
        failures: Int,
        retryAfterS: Long?,
    ): Long? =
        when (outcome) {
            "ok" -> EVERY_S
            "notShared" -> NOT_SHARED_S
            "rateLimited" -> maxOf(RATE_LIMITED_MIN_S, retryAfterS ?: 0L)
            "refused" -> null
            else -> BACKOFF_S[(maxOf(failures, 1) - 1).coerceAtMost(BACKOFF_S.size - 1)]
        }
}
