// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.InputStream
import java.io.OutputStream

/** One JSON object a line, both ways: `{"m":"state",…}`. */
class Pipe(input: InputStream, private val output: OutputStream) {
    private val lines = input.bufferedReader()

    fun send(message: String, vararg fields: Pair<String, Any?>) = send(message, fields.toMap())

    fun send(message: String, fields: Map<String, Any?>) {
        val line = buildJsonObject {
            put("m", JsonPrimitive(message))
            fields.forEach { (k, v) -> put(k, v.json()) }
        }.toString().toByteArray()
        synchronized(output) {
            output.write(line)
            output.write('\n'.code)
            output.flush()
        }
    }

    /** The next message, null = the other side is gone. */
    fun next(): JsonObject? = lines.readLine()?.let { Json.parseToJsonElement(it).jsonObject }

    private fun Any?.json(): JsonElement =
        when (this) {
            null -> JsonNull
            is JsonElement -> this
            is Number -> JsonPrimitive(this)
            is Boolean -> JsonPrimitive(this)
            is Map<*, *> -> JsonObject(entries.associate { it.key.toString() to it.value.json() })
            is Iterable<*> -> kotlinx.serialization.json.JsonArray(map { it.json() })
            else -> JsonPrimitive(toString())
        }
}

fun JsonObject.text(k: String) = get(k)?.jsonPrimitive?.contentOrNull

fun JsonObject.need(k: String) = requireNotNull(text(k)) { "$k is missing" }
