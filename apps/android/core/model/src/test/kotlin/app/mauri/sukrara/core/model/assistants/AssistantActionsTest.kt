// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.assistants

import app.mauri.sukrara.core.testing.Contracts
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** contracts/assistants/actions.json holds together: every assistant's own list is made from it. */
class AssistantActionsTest {
    private fun file(name: String) = Json.parseToJsonElement(Contracts.file(name).readText()).jsonObject

    private fun JsonObject.list(key: String) = get(key)?.jsonArray.orEmpty().map { it.jsonObject }

    private fun JsonObject.text(key: String) = getValue(key).jsonPrimitive.content

    private val doc = file("assistants/actions.json")
    private val actions = doc.list("actions")

    @Test
    fun `every text is there in English and Spanish`() {
        val texts =
            actions.flatMap { a ->
                listOf("title", "model", "answers").map(a::getValue) +
                    a.list("parameters").flatMap { p -> listOf(p.getValue("title")) + p.list("values").map { it.getValue("title") } }
            }
        assertTrue(texts.all { it.jsonObject.keys == setOf("en", "es") })
        assertTrue(doc.list("errors").all { it.keys == setOf("id", "en", "es") })
    }

    @Test
    fun `what only reads needs the switch for asking, what writes the one for changing`() {
        assertEquals(actions.size, actions.map { it.text("id") }.toSet().size)
        for (a in actions) assertEquals(a.text("id"), if (a.text("does") == "read") "ask" else "change", a.text("switch"))
    }

    @Test
    fun `an action fails only for a reason that has its words, and none of them says a number`() {
        val errors = doc.list("errors").associateBy { it.text("id") }
        assertEquals(errors.keys, actions.flatMap { a -> a.getValue("errors").jsonArray.map { it.jsonPrimitive.content } }.toSet())
        assertTrue(errors.values.none { e -> (e.text("en") + e.text("es")).any(Char::isDigit) })
    }

    @Test
    fun `the amounts have the treatment form's limits`() {
        val limits = file("treatments/treatment-form.json").getValue("limits").jsonObject
        val log = actions.first { it.text("id") == "log" }.list("parameters").associateBy { it.text("name") }
        for ((name, limit) in mapOf("rapid" to "units", "long" to "units", "carbs" to "grams")) {
            assertEquals(
                limits.getValue(limit).jsonPrimitive.double,
                log
                    .getValue(name)
                    .getValue("max")
                    .jsonPrimitive.double,
                0.0,
            )
        }
    }

    @Test
    fun `a mute always ends, and is never for every alert`() {
        val mute = actions.first { it.text("id") == "mute" }.list("parameters").associateBy { it.text("name") }
        assertEquals(listOf("low", "high"), mute.getValue("side").list("values").map { it.text("id") })
        assertTrue(
            mute
                .getValue("minutes")
                .getValue("min")
                .jsonPrimitive.double >= 1,
        )
        assertEquals("true", mute.getValue("minutes").text("required"))
    }
}
