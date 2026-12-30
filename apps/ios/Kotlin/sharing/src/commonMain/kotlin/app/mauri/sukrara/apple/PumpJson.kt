// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.apple

import app.mauri.sukrara.core.model.pump.PumpSourceInfo
import app.mauri.sukrara.core.model.pump.PumpUpdate
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/** A pump's history as Swift's `PumpUpdate` and `PumpSourceInfo` read it: the same names on both sides (contracts/pump). */
internal object PumpJson {
    fun of(i: PumpSourceInfo): String =
        row(
            "id" to i.id, "model" to i.model, "algorithm" to i.algorithm.id, "rank" to i.rank.id, "everyS" to i.everyS, "delayS" to i.delayS,
            "bolusWindowMin" to i.bolusWindowMin, "system" to i.system,
            "caps" to
                row(
                    "liveRate" to i.caps.liveRate, "separatesAutoBoluses" to i.caps.separatesAutoBoluses, "sendsIob" to i.caps.sendsIob,
                    "sendsMinus" to i.caps.sendsMinus, "sendsMax" to i.caps.sendsMax, "liveBolus" to i.caps.liveBolus,
                ),
        ).toString()

    /** Without a status: an import knows none, and what the pump does now is its source's. */
    fun of(u: PumpUpdate): String =
        row(
            "iob" to u.iob.map { row("t" to it.t, "units" to it.units) },
            "doses" to u.doses.map { row("t" to it.t, "units" to it.units, "bolus" to it.bolus) },
            "intervals" to
                u.intervals.map {
                    row(
                        "kind" to it.kind.id, "start" to it.start, "end" to it.end, "expectedEnd" to it.expectedEnd, "rate" to it.rate,
                        "percent" to it.percent, "units" to it.units, "why" to it.why?.id,
                    )
                },
            "modes" to
                u.modes.map {
                    row(
                        "id" to it.id, "kind" to it.kind.id, "name" to it.name, "target" to it.target, "percent" to it.percent, "start" to it.start,
                        "expectedEnd" to it.expectedEnd, "end" to it.end, "by" to it.by.id,
                    )
                },
            "parts" to
                u.parts.map {
                    row(
                        "kind" to it.kind.id, "look" to it.look?.id, "type" to it.type, "lifeDays" to it.lifeDays, "start" to it.start, "by" to it.by.id,
                    )
                },
            "alarms" to u.alarms.map { row("kind" to it.kind.id, "code" to it.code, "t" to it.t, "cleared" to it.cleared) },
            "maxBasal" to u.maxBasal,
            "covers" to u.covers?.let { row("from" to it.from, "to" to it.to) },
            "boluses" to
                u.boluses.map {
                    row(
                        "record" to it.record, "t" to it.t, "treatment" to it.treatment, "delivered" to it.delivered, "programmed" to it.programmed,
                        "extUnits" to it.extUnits, "extMinutes" to it.extMinutes, "ended" to it.ended?.id, "unconfirmed" to it.unconfirmed,
                    )
                },
        ).toString()

    /** What is null isn't written. */
    private fun row(vararg of: Pair<String, Any?>): JsonObject = buildJsonObject { for ((name, value) in of) if (value != null) put(name, json(value)) }

    private fun json(value: Any) =
        when (value) {
            is JsonObject -> value
            is List<*> -> JsonArray(value.map { it as? JsonObject ?: JsonNull })
            is String -> JsonPrimitive(value)
            is Boolean -> JsonPrimitive(value)
            is Number -> JsonPrimitive(value)
            else -> error("no such value")
        }
}
