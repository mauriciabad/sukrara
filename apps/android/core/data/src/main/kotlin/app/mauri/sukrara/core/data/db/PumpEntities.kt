// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/*
 * The pump stores' rows (contracts/pump/README.md "The stores"; docs/53 §4.3). Times are epoch seconds, as the pump
 * model's; enums are stored by their model.json id. Each row belongs to one source.
 */

/**
 * `pump_status`: one row per source: who it is ([PumpSourceInfo][app.mauri.sukrara.core.model.pump.PumpSourceInfo]),
 * whether it replays at start ([attached]), its maximum basal and its latest status, a time per part (null [t] = no
 * status yet).
 */
@Entity(tableName = "pump_status")
data class PumpStatusEntity(
    @PrimaryKey val source: String,
    val model: String?,
    val algorithm: String,
    @ColumnInfo(name = "live_rate") val liveRate: Boolean,
    @ColumnInfo(name = "separates_auto_boluses") val separatesAutoBoluses: Boolean,
    @ColumnInfo(name = "sends_iob") val sendsIob: Boolean,
    @ColumnInfo(name = "sends_minus") val sendsMinus: Boolean,
    @ColumnInfo(name = "sends_max") val sendsMax: Boolean,
    @ColumnInfo(name = "live_bolus") val liveBolus: Boolean,
    val rank: String,
    @ColumnInfo(name = "every_s") val everyS: Long,
    @ColumnInfo(name = "delay_s") val delayS: Long,
    @ColumnInfo(name = "bolus_window_min") val bolusWindowMin: Int?,
    val attached: Boolean,
    @ColumnInfo(name = "max_basal") val maxBasal: Double?,
    val t: Long?,
    @ColumnInfo(name = "status_model") val statusModel: String?,
    @ColumnInfo(name = "status_algorithm") val statusAlgorithm: String?,
    @ColumnInfo(name = "automation_state") val automationState: String?,
    @ColumnInfo(name = "automation_name") val automationName: String?,
    @ColumnInfo(name = "automation_since") val automationSince: Long?,
    @ColumnInfo(name = "automation_t") val automationT: Long?,
    @ColumnInfo(name = "delivery_kind") val deliveryKind: String?,
    @ColumnInfo(name = "delivery_why") val deliveryWhy: String?,
    @ColumnInfo(name = "delivery_rate") val deliveryRate: Double?,
    @ColumnInfo(name = "delivery_until") val deliveryUntil: Long?,
    @ColumnInfo(name = "delivery_t") val deliveryT: Long?,
    @ColumnInfo(name = "iob_units") val iobUnits: Double?,
    @ColumnInfo(name = "iob_counts") val iobCounts: String?,
    @ColumnInfo(name = "iob_t") val iobT: Long?,
    @ColumnInfo(name = "insulin_units") val insulinUnits: Double?,
    @ColumnInfo(name = "insulin_at_least") val insulinAtLeast: Double?,
    @ColumnInfo(name = "insulin_t") val insulinT: Long?,
    @ColumnInfo(name = "battery_pct") val batteryPct: Double?,
    @ColumnInfo(name = "battery_charging") val batteryCharging: Boolean?,
    @ColumnInfo(name = "battery_t") val batteryT: Long?,
    @ColumnInfo(name = "controller_pct") val controllerPct: Double?,
    @ColumnInfo(name = "controller_charging") val controllerCharging: Boolean?,
    @ColumnInfo(name = "controller_t") val controllerT: Long?,
    @ColumnInfo(name = "bolus_phase") val bolusPhase: String?,
    @ColumnInfo(name = "bolus_delivered") val bolusDelivered: Double?,
    @ColumnInfo(name = "bolus_programmed") val bolusProgrammed: Double?,
    @ColumnInfo(name = "bolus_ext_units") val bolusExtUnits: Double?,
    @ColumnInfo(name = "bolus_ext_minutes") val bolusExtMinutes: Int?,
    @ColumnInfo(name = "bolus_estimated") val bolusEstimated: Boolean?,
    @ColumnInfo(name = "bolus_end") val bolusEnd: Long?,
    @ColumnInfo(name = "bolus_ended") val bolusEnded: String?,
    @ColumnInfo(name = "bolus_t") val bolusT: Long?,
    @ColumnInfo(name = "bolus_meal") val bolusMeal: String?,
    val uncertain: Boolean?,
    @ColumnInfo(name = "alarm_kind") val alarmKind: String?,
    @ColumnInfo(name = "alarm_code") val alarmCode: String?,
    @ColumnInfo(name = "alarm_t") val alarmT: Long?,
    @ColumnInfo(name = "alarm_cleared") val alarmCleared: Long?,
    /** Her usual and typical peak as another Sukrara sent them (a follower's `sukrara` source), null = worked out here. */
    @ColumnInfo(name = "status_usual") val statusUsual: Double?,
    @ColumnInfo(name = "status_peak") val statusPeak: Double?,
)

/** `iob`: the pump's active insulin at every arrival. */
@Entity(tableName = "iob", primaryKeys = ["source", "t"])
data class PumpIobEntity(
    val source: String,
    val t: Long,
    val units: Double,
)

/** `auto_dose`: one automatic dose (auto basal pulse or automatic bolus), by time and kind. */
@Entity(tableName = "auto_dose", primaryKeys = ["source", "t", "bolus"])
data class AutoDoseEntity(
    val source: String,
    val t: Long,
    val bolus: Boolean,
    val units: Double,
)

/** `delivery`: a basal interval, by its start. */
@Entity(tableName = "delivery", primaryKeys = ["source", "start"])
data class DeliveryEntity(
    val source: String,
    val start: Long,
    val kind: String,
    @ColumnInfo(name = "end_at") val endAt: Long?,
    @ColumnInfo(name = "expected_end") val expectedEnd: Long?,
    val rate: Double?,
    val percent: Double?,
    val units: Double?,
    val why: String?,
)

/** `mode`: what ran, by the source's id for it. */
@Entity(tableName = "mode", primaryKeys = ["source", "id"], indices = [Index("source", "start")])
data class PumpModeEntity(
    val source: String,
    val id: String,
    val kind: String,
    val name: String?,
    val target: Double?,
    val percent: Double?,
    val start: Long,
    @ColumnInfo(name = "expected_end") val expectedEnd: Long?,
    @ColumnInfo(name = "end_at") val endAt: Long?,
    val by: String,
)

/** `pump_part`: one part's session (site, insulin, battery, controller), by kind and start. */
@Entity(tableName = "pump_part", primaryKeys = ["source", "kind", "start"])
data class PumpPartEntity(
    val source: String,
    val kind: String,
    val start: Long,
    val look: String?,
    val type: String?,
    @ColumnInfo(name = "life_days") val lifeDays: Int?,
    val by: String,
)

/** `pump_alarm`: an alarm, by kind and time; the pump's own code beside it. */
@Entity(tableName = "pump_alarm", primaryKeys = ["source", "kind", "t"])
data class PumpAlarmEntity(
    val source: String,
    val kind: String,
    val t: Long,
    val code: String?,
    val cleared: Long?,
)

/**
 * `pump_bolus`: a bolus's pump details (`PumpBolusDetail`) by source and hashed record: beside its treatment (the main
 * database's), or alone for a bolus the pump can't say she gave ([treatment] null).
 */
@Entity(tableName = "pump_bolus", primaryKeys = ["source", "record"])
data class PumpBolusEntity(
    val source: String,
    val record: String,
    val t: Long,
    val treatment: String?,
    val delivered: Double?,
    val programmed: Double?,
    @ColumnInfo(name = "ext_units") val extUnits: Double?,
    @ColumnInfo(name = "ext_minutes") val extMinutes: Int?,
    val ended: String?,
    val unconfirmed: Boolean,
)
