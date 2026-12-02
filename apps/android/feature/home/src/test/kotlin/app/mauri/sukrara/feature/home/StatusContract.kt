// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.home

import app.mauri.sukrara.core.testing.Contracts
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** contracts/sources/status.json `reasons` (#265): which no-data reason a follower shows for each case. */
object StatusContract {
    data class ReasonCase(
        val name: String,
        val connected: Boolean,
        val heard: Boolean,
        val src: String?,
        val st: String?,
        val until: String?,
        val reason: String,
    )

    fun reasons(): List<ReasonCase> =
        Json
            .parseToJsonElement(Contracts.file("sources/status.json").readText())
            .jsonObject
            .getValue("reasons")
            .jsonArray
            .map { it.jsonObject }
            .map { o ->
                fun text(key: String) = (o[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
                ReasonCase(
                    name = text("name")!!,
                    connected = o.getValue("connected").jsonPrimitive.boolean,
                    heard = o["heard"]?.jsonPrimitive?.boolean ?: true,
                    src = text("src"),
                    st = text("st"),
                    until = text("until"),
                    reason = text("reason")!!,
                )
            }
}
