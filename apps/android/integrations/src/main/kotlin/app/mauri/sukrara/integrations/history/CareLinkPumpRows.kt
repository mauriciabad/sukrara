// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.history

import app.mauri.sukrara.core.model.pump.AlarmKind
import app.mauri.sukrara.core.model.pump.AutoDose
import app.mauri.sukrara.core.model.pump.BolusEnd
import app.mauri.sukrara.core.model.pump.DeliveryInterval
import app.mauri.sukrara.core.model.pump.DeliveryKind
import app.mauri.sukrara.core.model.pump.IobPoint
import app.mauri.sukrara.core.model.pump.ModeBy
import app.mauri.sukrara.core.model.pump.ModeKind
import app.mauri.sukrara.core.model.pump.PartBy
import app.mauri.sukrara.core.model.pump.PartKind
import app.mauri.sukrara.core.model.pump.PumpAlarm
import app.mauri.sukrara.core.model.pump.PumpAlgorithm
import app.mauri.sukrara.core.model.pump.PumpBolusDetail
import app.mauri.sukrara.core.model.pump.PumpCaps
import app.mauri.sukrara.core.model.pump.PumpMode
import app.mauri.sukrara.core.model.pump.PumpPart
import app.mauri.sukrara.core.model.pump.PumpRank
import app.mauri.sukrara.core.model.pump.PumpRecord
import app.mauri.sukrara.core.model.pump.PumpSourceInfo
import app.mauri.sukrara.core.model.pump.PumpUpdate
import app.mauri.sukrara.core.model.pump.SuspendWhy
import app.mauri.sukrara.core.model.storage.HistoryImport
import app.mauri.sukrara.core.model.storage.ImportSource

/**
 * The pump's own history in CareLink's export (docs/52 "The pump's history in a report", contracts/history/carelink-csv.json
 * `pump`), for the hub's imported history ([INFO]): what a report says the pump did, at the pump's times.
 *
 * - **Automatic insulin**, only where the report lists it dose by dose ([AUTO]); most list one total per day (the
 *   Aggregated section), which says nothing of when: never spread over the day.
 * - **Suspends** ([STOPS]) until the pump goes on, and the modes they are; **set and reservoir changes** (a cannula or
 *   tubing fill, a rewind); the pump's **alarms** ([ALARMS]), by the words MiniMed's apps use for them; **her boluses**'
 *   details (what was programmed, the slow part, stopped).
 * - **Active insulin** only where the bolus wizard's row has it. A 780G leaves that column empty, and Sukrara never works
 *   one out.
 * - Not the basal rates: the pump writes its programmed pattern there also while SmartGuard delivers something else.
 */
object CareLinkPumpRows {
    /** CareLink's report as a pump source: history only (`PumpHistory`), a dose-only 780G as its live channel is. */
    val INFO =
        PumpSourceInfo(
            id = "carelink",
            model = null,
            algorithm = PumpAlgorithm.Pump,
            caps =
                PumpCaps(
                    liveRate = false,
                    separatesAutoBoluses = true,
                    sendsIob = true,
                    sendsMinus = false,
                    sendsMax = false,
                    liveBolus = false,
                ),
            rank = PumpRank.Imported,
            everyS = 0,
            delayS = 0,
        )

    /** *Bolus Source* of one automatic dose → it is a correction (else the auto basal's). */
    val AUTO = mapOf("CLOSED_LOOP_AUTO_BASAL" to false, "CLOSED_LOOP_MICRO_BOLUS" to false, "CLOSED_LOOP_AUTO_BOLUS" to true)

    /** *Suspend* words that stop the insulin → why; every other word ends the stop ([RESUMED]) or is none. */
    private val STOPS =
        mapOf(
            "USER_SUSPEND" to SuspendWhy.Person,
            "NOTSEATED_SUSPEND" to SuspendWhy.Person,
            "NEW_RESERVOIR_AND_SET" to SuspendWhy.Person,
            "NEW_RESERVOIR" to SuspendWhy.Person,
            "LOWSG_SUSPEND" to SuspendWhy.Low,
            "ALARM_SUSPEND" to SuspendWhy.Fault,
        )

    private fun stop(word: String): SuspendWhy? = STOPS[word] ?: SuspendWhy.Low.takeIf { word.startsWith("LOW_SUSPEND") }

    private fun resumed(word: String) = word == "NORMAL_PUMPING" || word == "USER_RESTART_BASAL" || word.startsWith("AUTO_RESUME")

    /** *Alert* → the alarm: MiniMed's English words for it (contracts/sources/minimed/alerts.json), in capitals. */
    private val ALARMS =
        mapOf(
            "INSULIN FLOW BLOCKED" to AlarmKind.Occlusion,
            "RESERVOIR ESTIMATE AT 0 U" to AlarmKind.InsulinEmpty,
            "NO RESERVOIR DETECTED" to AlarmKind.InsulinEmpty,
            "LOW RESERVOIR" to AlarmKind.InsulinLow,
            "CRITICAL PUMP ERROR" to AlarmKind.DeliveryStopped,
            "PUMP ERROR" to AlarmKind.DeliveryStopped,
            "PUMP RESTARTED" to AlarmKind.DeliveryStopped,
            "DELIVERY LIMIT EXCEEDED" to AlarmKind.DeliveryStopped,
            "AUTO SUSPEND" to AlarmKind.DeliveryStopped,
            "POWER ERROR DETECTED" to AlarmKind.DeliveryStopped,
            "INSERT BATTERY" to AlarmKind.BatteryEmpty,
            "REPLACE BATTERY NOW" to AlarmKind.BatteryEmpty,
            "BATTERY FAILED" to AlarmKind.BatteryEmpty,
            "LOW BATTERY PUMP" to AlarmKind.BatteryLow,
            "REPLACE BATTERY" to AlarmKind.BatteryLow,
            "SMARTGUARD EXIT" to AlarmKind.AutomationExit,
            "AUTO MODE EXIT" to AlarmKind.AutomationExit,
            "BG REQUIRED" to AlarmKind.BgRequired,
            "ENTER BG NOW" to AlarmKind.BgRequired,
            "LOST SENSOR SIGNAL" to AlarmKind.SensorSignal,
            "SENSOR SIGNAL NOT FOUND" to AlarmKind.SensorSignal,
        )

    /** A stop without its end this long after isn't one the report knows the end of. */
    private const val MAX_STOP_S = 24 * 3600L

    /** Rows this close are one set or reservoir change (rewind, tubing, cannula). */
    private const val CHANGE_S = 3600L

    /** An alarm cleared this long after it is another one's clearing. */
    private const val MAX_ALARM_S = 24 * 3600L

    /** A Pump row that is no bolus: its cells, "" = empty; [at] on the device's newest clock, [raw] as written. */
    class Row(
        val at: Long,
        val raw: Long,
        val suspend: String,
        val rewind: String,
        val prime: String,
        val primeUnits: Double?,
        val reservoir: Double?,
        val alert: String,
        val cleared: String,
        val activeInsulin: Double?,
    )

    /** One of her boluses, as the rows of its number say it. */
    class Bolus(
        val key: String,
        val at: Long,
        val delivered: Double,
        val programmed: Double,
        val extUnits: Double?,
        val extMinutes: Int?,
        val cancelled: Boolean,
    )

    /** What a device's pump rows say, on its newest clock. */
    class Events(
        val doses: List<AutoDose> = emptyList(),
        val stops: List<DeliveryInterval> = emptyList(),
        val modes: List<PumpMode> = emptyList(),
        val parts: List<PumpPart> = emptyList(),
        val alarms: List<PumpAlarm> = emptyList(),
        val iob: List<IobPoint> = emptyList(),
        val boluses: List<Bolus> = emptyList(),
        /** Positive tubing then cannula fills on this device. Pump-local completion times, never doses. */
        val filledSets: List<Long> = emptyList(),
    ) {
        /** The update at the device's [offsetS] (pump-local − UTC, s). */
        fun update(offsetS: Long): PumpUpdate {
            fun Long.utc() = this - offsetS
            return PumpUpdate(
                iob = iob.map { it.copy(t = it.t.utc()) },
                doses = doses.map { it.copy(t = it.t.utc()) },
                intervals = stops.map { it.copy(start = it.start.utc(), end = it.end?.utc()) },
                modes = modes.map { it.copy(start = it.start.utc(), end = it.end?.utc()) },
                parts = parts.map { it.copy(start = it.start.utc()) },
                alarms = alarms.map { it.copy(t = it.t.utc(), cleared = it.cleared?.utc()) },
                boluses =
                    boluses.map {
                        PumpBolusDetail(
                            record = PumpRecord.id(INFO.id, it.key),
                            t = it.at.utc(),
                            treatment = HistoryImport.treatmentId(ImportSource.CareLink, it.key),
                            delivered = it.delivered,
                            programmed = it.programmed,
                            extUnits = it.extUnits,
                            extMinutes = it.extMinutes,
                            ended = if (it.cancelled) BolusEnd.Cancelled else BolusEnd.Completed,
                        )
                    },
            )
        }
    }

    /** Reads [rows] (one device's): its events but the boluses, and how many of the rows they came from. */
    fun read(rows: List<Row>): Pair<Events, Int> {
        val sorted = rows.sortedBy { it.at }
        var kept = 0
        val stops = ArrayList<DeliveryInterval>()
        val modes = ArrayList<PumpMode>()
        var open: Pair<Row, SuspendWhy>? = null

        fun end(
            at: Long,
            rows: Int,
        ) {
            val (from, why) = open ?: return
            open = null
            if (at <= from.at || at - from.at > MAX_STOP_S) return
            kept += rows
            stops += DeliveryInterval(DeliveryKind.Suspended, from.at, at, why = why)
            val id = "carelink-${from.raw}"
            when (why) {
                SuspendWhy.Person -> {
                    modes += PumpMode(id, ModeKind.Pause, start = from.at, end = at, by = ModeBy.Person)
                }

                SuspendWhy.Fault -> {
                    modes += PumpMode(id, ModeKind.Stopped, start = from.at, end = at, by = ModeBy.Pump)
                }

                else -> {}
            }
        }
        for (r in sorted) {
            val why = stop(r.suspend)
            if (why != null) {
                // a new reservoir while it is paused goes on being the same pause
                if (open == null) {
                    open = r to why
                } else if (open?.second != why) {
                    end(r.at, rows = 1)
                    open = r to why
                } else {
                    kept++
                }
            } else if (resumed(r.suspend)) {
                end(r.at, rows = 2)
            }
        }

        val parts = ArrayList<PumpPart>()
        val filled = ArrayList<Long>()
        var tubing: Long? = null
        var loading: Long? = null

        fun part(
            kind: PartKind,
            at: Long,
        ) {
            if (parts.none { it.kind == kind && at - it.start < CHANGE_S }) parts += PumpPart(kind, start = at, by = PartBy.Pump)
        }
        for (r in sorted) {
            // The loading menu can be cancelled. A rewind or a new load separates two procedures.
            if (r.rewind.isNotEmpty() || r.suspend.startsWith("NEW_RESERVOIR")) {
                tubing = null
                loading = r.at.takeIf { r.suspend == "NEW_RESERVOIR_AND_SET" }
            }
            val positive = r.primeUnits?.let { it.isFinite() && it > 0 } == true
            if (r.prime.equals("Tubing Fill", ignoreCase = true)) tubing = r.at.takeIf { positive }
            val cannula = r.prime.startsWith("Cannula", ignoreCase = true)
            val site = cannula && positive
            if (cannula) {
                val tube = tubing
                if (site && r.prime.equals("Cannula Fill", ignoreCase = true) &&
                    tube != null && r.at - tube in 1 until CHANGE_S
                ) {
                    filled += r.at
                }
                tubing = null
            }
            val insulin =
                r.rewind.isNotEmpty() || r.suspend.startsWith("NEW_RESERVOIR") || r.prime.startsWith("Tubing", ignoreCase = true) ||
                    (r.reservoir ?: 0.0) > 0
            if (site) {
                // Keep the history's start of the procedure when a fill confirms it.
                val start = loading?.takeIf { r.at - it < CHANGE_S } ?: r.at
                part(PartKind.Site, start)
                loading = null
            }
            if (insulin) part(PartKind.Insulin, r.at)
            if ((site || insulin) && r.suspend.isEmpty()) kept++
        }

        val alarms = ArrayList<PumpAlarm>()
        for ((i, r) in sorted.withIndex()) {
            // "LOST SENSOR SIGNAL: vibration"
            val kind = ALARMS[name(r.alert)] ?: continue
            val clear = sorted.drop(i).firstOrNull { name(it.cleared) == name(r.alert) && it.at - r.at <= MAX_ALARM_S }
            alarms += PumpAlarm(kind, t = r.at, cleared = clear?.at ?: r.at)
            kept += if (clear == null) 1 else 2
        }
        val iob = sorted.mapNotNull { r -> r.activeInsulin?.takeIf { it >= 0 }?.let { IobPoint(r.at, it) } }
        return Events(stops = stops, modes = modes, parts = parts, alarms = alarms, iob = iob, filledSets = filled) to kept
    }

    private fun name(alert: String) = alert.substringBefore(':').trim().uppercase()
}
