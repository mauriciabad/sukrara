// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data.carelink

import app.mauri.sukrara.core.model.pump.AlarmKind
import app.mauri.sukrara.core.model.pump.Automation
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
import app.mauri.sukrara.core.model.pump.PumpAutomation
import app.mauri.sukrara.core.model.pump.PumpBattery
import app.mauri.sukrara.core.model.pump.PumpCaps
import app.mauri.sukrara.core.model.pump.PumpDeliveryNow
import app.mauri.sukrara.core.model.pump.PumpInsulin
import app.mauri.sukrara.core.model.pump.PumpIob
import app.mauri.sukrara.core.model.pump.PumpMode
import app.mauri.sukrara.core.model.pump.PumpPart
import app.mauri.sukrara.core.model.pump.PumpRank
import app.mauri.sukrara.core.model.pump.PumpSourceInfo
import app.mauri.sukrara.core.model.pump.PumpSpan
import app.mauri.sukrara.core.model.pump.PumpStatus
import app.mauri.sukrara.core.model.pump.PumpUpdate
import app.mauri.sukrara.core.model.pump.SuspendWhy
import kotlinx.serialization.Serializable

/** A mode or alarm the pump said in earlier answers: since when, and the words it came with. */
@Serializable
data class CareLinkSeen(
    val since: Long,
    val name: String? = null,
    val target: Double? = null,
    val expectedEnd: Long? = null,
    val by: String? = null,
)

/** What the next answer's mapping needs from the earlier ones (kept in the channel's state): what ran, the battery. */
@Serializable
data class CareLinkPumpMemory(
    /** Modes running, by [ModeKind] id. */
    val modes: Map<String, CareLinkSeen> = emptyMap(),
    /** Alarms said, by [AlarmKind] id. */
    val alarms: Map<String, CareLinkSeen> = emptyMap(),
    val battery: Double? = null,
)

/**
 * THE MiniMed source's pump data (contracts/sources/carelink/pump.json; the Mac's `CareLinkPump`): one CareLink answer
 * ([CareLinkParse.display]) → one [PumpUpdate] for the pump hub, the modes and alarms opened when first said and closed at
 * the first answer that no longer says them. A dose-only, pump-run 780G: automatic doses in 5-min pulses and auto
 * corrections told apart, its own active insulin, no live rate, no live bolus.
 */
object CareLinkPumpMap {
    /** The 780G's Temp Target (docs/53 §1.2). */
    const val TEMP_TARGET_MGDL = 150.0

    /** The pump battery rising this much at once: a new AA. */
    const val BATTERY_NEW_PCT = 20.0

    /** A suspend marker stamped further before the status isn't this answer's (it lists 24 h): its clock is wrong (#315). */
    const val SUSPEND_OLDEST_S = 2 * 86_400L

    private val LOW = setOf("SUSPENDED_BEFORE_LOW", "SUSPENDED_ON_LOW")
    private val PAUSE = setOf("DELIVERY_SUSPEND", "LOAD_RESERVOIR")
    private val ORDER = listOf(ModeKind.Stopped, ModeKind.Pause, ModeKind.Limited, ModeKind.Manual, ModeKind.Less)

    /** Who the MiniMed source is to the hub (CareLink polls every 5 min, its data ~1.5 min late). */
    val INFO =
        PumpSourceInfo(
            id = "minimed",
            model = "minimed_780g",
            algorithm = PumpAlgorithm.Pump,
            caps =
                PumpCaps(
                    liveRate = false,
                    separatesAutoBoluses = true,
                    sendsIob = true,
                    sendsMinus = false,
                    sendsMax = true,
                    liveBolus = false,
                ),
            rank = PumpRank.Online,
            everyS = CareLinkPoll.CADENCE_S,
            delayS = CareLinkPoll.MARGIN_S,
        )

    /** Answer [d] → its update (null: a blank answer, or no pump in it) and the memory for the next one. */
    fun update(
        d: CareLinkDisplay,
        memory: CareLinkPumpMemory,
    ): Pair<PumpUpdate?, CareLinkPumpMemory> {
        val p = d.pump
        if (d.blank || p == null) return null to memory
        val t = p.t
        val banners = p.banners.associate { it.type to it.minutes }
        val shield = p.shield
        val low = banners.keys.any { it in LOW }
        val stop = "NO_DELIVERY" in banners
        val pause = banners.keys.any { it in PAUSE } || (p.suspended == true && !low && !stop)
        val delivery =
            when {
                stop -> DeliveryKind.Suspended to SuspendWhy.Fault
                low -> DeliveryKind.Suspended to SuspendWhy.Low
                pause -> DeliveryKind.Suspended to SuspendWhy.Person
                shield == "AUTO_BASAL" || shield == "SAFE_BASAL" -> DeliveryKind.Automated to null
                shield == "FEATURE_OFF" -> (if ("TEMP_BASAL" in banners) DeliveryKind.Temp else DeliveryKind.Scheduled) to null
                else -> null
            }
        val want = LinkedHashMap<ModeKind, CareLinkSeen>()
        if (shield == "SAFE_BASAL") want[ModeKind.Limited] = CareLinkSeen(t, "Safe Basal", by = ModeBy.Automation.id)
        if (shield == "FEATURE_OFF") want[ModeKind.Manual] = CareLinkSeen(t, by = ModeBy.Person.id)
        if ("TEMP_TARGET" in banners) {
            val left = banners["TEMP_TARGET"]
            want[ModeKind.Less] = CareLinkSeen(t, "Temp Target", TEMP_TARGET_MGDL, left?.let { t + it * 60L }, ModeBy.Person.id)
        }
        if (pause) want[ModeKind.Pause] = CareLinkSeen(t, by = ModeBy.Person.id)
        if (stop) want[ModeKind.Stopped] = CareLinkSeen(t, by = ModeBy.Pump.id)
        val memModes = memory.modes.toMutableMap()
        val modes = ArrayList<PumpMode>()
        for (kind in ORDER) {
            val had = memModes[kind.id]
            val now = want[kind]
            if (now != null) {
                val seen = now.copy(since = had?.since ?: t)
                memModes[kind.id] = seen
                modes += mode(kind, seen, null)
            } else if (had != null) {
                memModes -= kind.id
                modes += mode(kind, had, t)
            }
        }
        val memAlarms = memory.alarms.toMutableMap()
        val alarms = ArrayList<PumpAlarm>()
        val open = ArrayList<PumpAlarm>()
        for ((kind, on) in listOf(AlarmKind.BgRequired to ("BG_REQUIRED" in banners), AlarmKind.DeliveryStopped to stop)) {
            val had = memAlarms[kind.id]
            if (on) {
                val since = had?.since ?: t
                memAlarms[kind.id] = CareLinkSeen(since)
                PumpAlarm(kind, t = since).also {
                    alarms += it
                    open += it
                }
            } else if (had != null) {
                memAlarms -= kind.id
                alarms += PumpAlarm(kind, t = had.since, cleared = t)
            }
        }
        val b = p.pumpBattery
        val parts =
            if (b != null && memory.battery != null && b - memory.battery >= BATTERY_NEW_PCT) {
                listOf(PumpPart(PartKind.Battery, start = t, by = PartBy.Pump))
            } else {
                emptyList()
            }
        val intervals = ArrayList<DeliveryInterval>()
        var run: Long? = null
        for ((st, on) in d.suspends) {
            if (st < t - SUSPEND_OLDEST_S) continue
            if (on && run == null) {
                run = st
            } else if (!on && run != null) {
                intervals += DeliveryInterval(DeliveryKind.Suspended, run, st, why = SuspendWhy.Low)
                run = null
            }
        }
        run?.let { intervals += DeliveryInterval(DeliveryKind.Suspended, it, null, why = SuspendWhy.Low) }
        val automation =
            shield?.let {
                when (it) {
                    "AUTO_BASAL" -> PumpAutomation(Automation.Automatic, "SmartGuard", t = t)
                    "SAFE_BASAL" -> PumpAutomation(Automation.Limited, "Safe Basal", t = t)
                    "FEATURE_OFF" -> PumpAutomation(Automation.Manual, t = t)
                    else -> PumpAutomation(Automation.Unknown, t = t)
                }
            }
        val iob = p.iob?.let { PumpIob(it, IobCounts.Bolus, p.iobT ?: t) }
        val status =
            PumpStatus(
                t = t,
                model = INFO.model,
                algorithm = PumpAlgorithm.Pump,
                automation = automation,
                delivery = delivery?.let { PumpDeliveryNow(it.first, it.second, t = t) },
                iob = iob,
                insulin = p.reservoir?.let { PumpInsulin(it, t = t) },
                battery = b?.let { PumpBattery(it, t = t) },
                controller = p.phoneBattery?.let { PumpBattery(it, t = t) },
                alarm = open.maxWithOrNull(compareBy({ it.t }, { it.kind.id })),
            )
        val u =
            PumpUpdate(
                status = status,
                iob = listOfNotNull(iob?.let { IobPoint(it.t, it.units) }),
                doses = d.doses,
                intervals = intervals,
                modes = modes,
                parts = parts,
                alarms = alarms,
                maxBasal = d.maxBasal,
                covers = d.pumpCovers?.let { PumpSpan(it.first, it.last) },
                boluses = d.boluses,
            )
        return u to CareLinkPumpMemory(memModes, memAlarms, b ?: memory.battery)
    }

    private fun mode(
        kind: ModeKind,
        s: CareLinkSeen,
        end: Long?,
    ) = PumpMode(
        id = "minimed-${kind.id}-${s.since}",
        kind = kind,
        name = s.name,
        target = s.target,
        start = s.since,
        expectedEnd = s.expectedEnd,
        end = end,
        by = ModeBy.of(s.by) ?: ModeBy.Person,
    )
}
