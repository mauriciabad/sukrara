// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.AlertSettingsCodec
import app.mauri.sukrara.alerts.KindRule
import app.mauri.sukrara.core.testing.Contracts
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every case of contracts/alerts/first-night.json (#405), over the stored JSON and the settings a follower's alerts run with. */
class FirstNightTest {
    private val cases =
        Json
            .parseToJsonElement(Contracts.file("alerts/first-night.json").readText())
            .jsonObject
            .getValue("cases")
            .jsonArray

    private fun stored(json: JsonElement?): AlertSettings =
        json?.let { checkNotNull(AlertSettingsCodec.decode(it.toString())) } ?: AlertSettings()

    private fun KindRule.with(change: JsonObject): KindRule =
        change.entries.fold(this) { r, (field, v) ->
            val value = v.jsonPrimitive
            when (field) {
                "on" -> r.copy(on = value.boolean)
                "alarm" -> r.copy(alarm = value.boolean)
                "repeatMin" -> r.copy(repeatMin = value.int)
                "mgdl", "rate", "min" -> r.copy(threshold = value.content.toDouble())
                else -> error("unknown field $field")
            }
        }

    private fun changed(rules: JsonElement): Map<AlertKind, JsonObject> =
        rules.jsonObject.entries.associate { (k, v) -> checkNotNull(AlertKind.fromWire(k)) to v.jsonObject }

    private fun assertRules(name: String, expected: JsonElement, rule: (AlertKind) -> KindRule) {
        for ((kind, fields) in changed(expected)) assertEquals("$name: $kind", rule(kind).with(fields), rule(kind))
    }

    @Test
    fun everyCaseOfTheContract() {
        for (case in cases.map { it.jsonObject }) {
            val name = case.getValue("name").jsonPrimitive.content
            var own = stored(case["stored"])
            var theirs = case["theirs"]?.let(::stored)
            for (step in (case.getValue("steps") as JsonArray).map { it.jsonObject.entries.single() }) {
                own =
                    when (step.key) {
                        "start" -> own.settleNight(inTheirs = theirs?.night?.on == true)
                        "turn" -> own.turnNight(step.value.jsonPrimitive.content == "on")
                        "day" -> changed(step.value).entries.fold(own) { s, (k, c) -> s.withRule(k, s.rule(k).with(c)) }
                        "night" -> changed(step.value).entries.fold(own) { s, (k, c) -> s.withNightRule(k) { it.with(c) } }
                        "hours" -> own.copy(night = own.night.copy(fromMin = step.value.at("from"), toMin = step.value.at("to")))
                        "theirs" -> own.also { theirs = stored(step.value) }
                        else -> error("$name: unknown step ${step.key}")
                    }
                own = checkNotNull(AlertSettingsCodec.decode(AlertSettingsCodec.encode(own)))
            }
            assertEquals("$name: set", case.getValue("set").jsonPrimitive.boolean, own.night.isSet)
            case["hours"]?.let { assertEquals(name, it.at("from") to it.at("to"), own.night.fromMin to own.night.toMin) }
            case["night"]?.let { assertRules(name, it, own.nightOrDay::rule) }
            case["inUse"]?.let { assertRules(name, it, AlertMirror.effective(own, theirs).nightOrDay::rule) }
            case["says"]?.jsonObject?.forEach { (kind, line) ->
                val says =
                    AlertMirror
                        .effective(own, theirs)
                        .atNight(checkNotNull(AlertKind.fromWire(kind)), setHere = own.night.isSet)
                        ?.name
                        ?.lowercase() ?: "none"
                assertEquals("$name: says of $kind", line.jsonPrimitive.content, says)
            }
        }
        assertTrue("${cases.size} cases", cases.size >= 30)
    }

    private fun JsonElement.at(key: String): Int = jsonObject.getValue(key).jsonPrimitive.int
}
