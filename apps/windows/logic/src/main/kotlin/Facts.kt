// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.pump.DeliveryInterval
import app.mauri.sukrara.core.model.pump.PumpAlarm
import app.mauri.sukrara.core.model.pump.PumpBattery
import app.mauri.sukrara.core.model.pump.PumpBolus
import app.mauri.sukrara.core.model.pump.PumpSourceInfo
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.PumpStatus
import app.mauri.sukrara.integrations.nightscout.site.NsSensor
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** A sensor's dates as its source says them (epoch s). [kind]: its family (contracts/sources/status.json `sensors`), null = not said. */
data class SensorDates(
    val id: String?,
    val start: Long,
    val end: Long,
    val warmUntil: Long,
    val manual: Boolean = false,
    val kind: String? = null,
) {
    constructor(s: NsSensor, kind: SourceId? = null) :
        this(s.id, s.start.epochSecond, s.end.epochSecond, s.warmupEnd.epochSecond, s.manual, kind?.id)
}

private fun fields(vararg all: Pair<String, Any?>) =
    JsonObject(
        all.associate { (name, v) ->
            name to
                when (v) {
                    null -> JsonNull
                    is JsonElement -> v
                    is Number -> JsonPrimitive(v)
                    is Boolean -> JsonPrimitive(v)
                    is String -> JsonPrimitive(v)
                    else -> error("no value of a message: ${v.javaClass}")
                }
        },
    )

/** The hub's state in the fields contracts/pump names (docs/67 `pump`, logic.json's example): every one is written. [unheard]: [Pump.unheard]. */
fun pumpOf(
    s: PumpState,
    unheard: Boolean = false,
): ToWindow =
    Pump(
        source = s.source?.let(::sourceOf),
        status = s.status?.let(::statusOf),
        iob = s.iob.map { fields("t" to it.t, "units" to it.units) },
        doses = s.doses.map { fields("t" to it.t, "units" to it.units, "bolus" to it.bolus) },
        slots = s.slots.map { fields("start" to it.start, "basal" to it.basal, "bolus" to it.bolus, "count" to it.count) },
        intervals = s.intervals.map(::intervalOf),
        modes =
            s.modes.map {
                fields(
                    "id" to it.id, "kind" to it.kind.id, "start" to it.start, "name" to it.name, "target" to it.target, "percent" to it.percent,
                    "expectedEnd" to it.expectedEnd, "end" to it.end, "by" to it.by.id,
                )
            },
        parts =
            s.parts.map {
                fields("kind" to it.kind.id, "start" to it.start, "look" to it.look?.id, "type" to it.type, "lifeDays" to it.lifeDays, "by" to it.by.id)
            },
        alarms = s.alarms.map(::alarmOf),
        maxBasal = s.maxBasal,
        attached = s.attached,
        boluses =
            s.boluses.map {
                fields(
                    "record" to it.record, "t" to it.t, "treatment" to it.treatment, "delivered" to it.delivered, "programmed" to it.programmed,
                    "extUnits" to it.extUnits, "extMinutes" to it.extMinutes, "ended" to it.ended?.id, "unconfirmed" to it.unconfirmed,
                )
            },
        unheard = unheard,
    )

private fun sourceOf(i: PumpSourceInfo) =
    fields(
        "id" to i.id,
        "model" to i.model,
        "algorithm" to i.algorithm.id,
        "caps" to
            i.caps.let {
                fields(
                    "liveRate" to it.liveRate, "separatesAutoBoluses" to it.separatesAutoBoluses, "sendsIob" to it.sendsIob,
                    "sendsMinus" to it.sendsMinus, "sendsMax" to it.sendsMax, "liveBolus" to it.liveBolus,
                )
            },
        "rank" to i.rank.id,
        "everyS" to i.everyS,
        "delayS" to i.delayS,
        "bolusWindowMin" to i.bolusWindowMin,
        "system" to i.system,
    )

private fun statusOf(s: PumpStatus) =
    fields(
        "t" to s.t,
        "model" to s.model,
        "algorithm" to s.algorithm.id,
        "automation" to s.automation?.let { fields("state" to it.state.id, "t" to it.t, "name" to it.name, "since" to it.since) },
        "delivery" to s.delivery?.let { fields("kind" to it.kind.id, "t" to it.t, "why" to it.why?.id, "rate" to it.rate, "until" to it.until) },
        "iob" to s.iob?.let { fields("units" to it.units, "counts" to it.counts.id, "t" to it.t) },
        "insulin" to s.insulin?.let { fields("units" to it.units, "t" to it.t, "atLeast" to it.atLeast) },
        "battery" to s.battery?.let(::batteryOf),
        "controller" to s.controller?.let(::batteryOf),
        "bolus" to s.bolus?.let(::bolusOf),
        "uncertain" to s.uncertain,
        "alarm" to s.alarm?.let(::alarmOf),
        "usual" to s.usual,
        "peak" to s.peak,
    )

private fun batteryOf(b: PumpBattery) = fields("pct" to b.pct, "t" to b.t, "charging" to b.charging)

private fun bolusOf(b: PumpBolus) =
    fields(
        "phase" to b.phase.id, "t" to b.t, "delivered" to b.delivered, "programmed" to b.programmed, "extUnits" to b.extUnits,
        "extMinutes" to b.extMinutes, "estimated" to b.estimated, "end" to b.end, "ended" to b.ended?.id, "meal" to b.meal?.id, "percent" to b.percent,
    )

private fun alarmOf(a: PumpAlarm) = fields("kind" to a.kind.id, "t" to a.t, "code" to a.code, "cleared" to a.cleared)

private fun intervalOf(i: DeliveryInterval) =
    fields(
        "kind" to i.kind.id, "start" to i.start, "end" to i.end, "expectedEnd" to i.expectedEnd, "rate" to i.rate, "percent" to i.percent,
        "units" to i.units, "why" to i.why?.id,
    )
