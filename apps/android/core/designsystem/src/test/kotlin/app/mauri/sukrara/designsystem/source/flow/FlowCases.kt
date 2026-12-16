// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.source.flow

import app.mauri.sukrara.core.model.flow.FlowName
import app.mauri.sukrara.core.model.flow.FlowNow
import app.mauri.sukrara.core.model.flow.FlowPicture
import app.mauri.sukrara.core.model.flow.FlowPlace
import app.mauri.sukrara.core.model.flow.FlowSaid
import app.mauri.sukrara.core.model.flow.FlowSay
import app.mauri.sukrara.core.model.flow.FlowStop
import app.mauri.sukrara.core.model.flow.FlowVia
import app.mauri.sukrara.core.model.flow.FlowWay
import app.mauri.sukrara.core.model.flow.FlowWord
import app.mauri.sukrara.core.testing.Contracts
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** The maps of contracts/sources/flow.json as the contract says them (`:core:model` FlowContractTest holds FlowMap to them). */
internal object FlowCases {
    val doc = Json.parseToJsonElement(Contracts.file("sources/flow.json").readText()).jsonObject

    val all: Map<String, FlowPicture> =
        doc.getValue("cases").jsonArray.map { it.jsonObject }.associate { c ->
            fun lines(key: String) = c.getValue(key).jsonArray.map { it.jsonPrimitive.content }
            c.getValue("name").jsonPrimitive.content to
                FlowPicture(
                    lines("stops").map(::stop),
                    lines("ways").map { w ->
                        val (from, _, to, via, now) = w.split(' ')
                        FlowWay(FlowPlace.of(from), FlowPlace.of(to), FlowVia.entries.first { it.id == via }, FlowNow.of(now))
                    },
                    c.getValue("says").jsonArray.map { s ->
                        val parts = s.jsonArray.map { it.jsonPrimitive.content }
                        FlowSaid(FlowSay.of(parts.first()), parts.drop(1).map(::name))
                    },
                )
        }

    operator fun get(name: String): FlowPicture = all.getValue(name)

    private fun name(s: String) =
        FlowName(
            FlowWord.of(s.substringBefore('(')),
            s.substringAfter('(', "").removeSuffix(")").ifEmpty { null },
        )

    private fun stop(s: String): FlowStop {
        val parts = s.substringAfter(':').split(' ')
        return FlowStop(
            FlowPlace.of(s.substringBefore(':')),
            name(parts.first()),
            grey = "grey" in parts,
            note = parts.firstOrNull { it.startsWith("note=") }?.let { FlowWord.of(it.removePrefix("note=")) },
            offer =
                parts
                    .firstOrNull { it.startsWith("offer=") }
                    ?.removePrefix("offer=")
                    ?.split(',')
                    ?.map(FlowPlace::of)
                    .orEmpty(),
        )
    }
}
