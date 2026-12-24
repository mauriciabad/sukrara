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
import java.util.concurrent.LinkedBlockingQueue
import kotlin.concurrent.thread
import kotlin.system.exitProcess

/**
 * One JSON object a line, both ways: `{"m":"state",…}`. Written by a thread of its own, so a window that stops reading never
 * holds up the rules; one that doesn't read [MOST] messages is as good as dead: this process ends, and is started again.
 */
class Pipe(input: InputStream, private val output: OutputStream, private val stuck: () -> Unit = { exitProcess(STUCK) }) {
    private val lines = input.bufferedReader()
    private val waiting = LinkedBlockingQueue<ByteArray>(MOST)

    init {
        thread(isDaemon = true, name = "pipe") {
            // the other side gone: reading ends too, and with it the process
            runCatching {
                while (true) {
                    output.write(waiting.take())
                    if (waiting.isEmpty()) output.flush()
                }
            }
        }
    }

    fun send(message: String, vararg fields: Pair<String, Any?>) = send(message, fields.toMap())

    fun send(message: String, fields: Map<String, Any?>) {
        val line = buildJsonObject {
            put("m", JsonPrimitive(message))
            fields.forEach { (k, v) -> put(k, v.json()) }
        }.toString().toByteArray()
        if (!waiting.offer(line + '\n'.code.toByte())) stuck()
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

    private companion object {
        const val MOST = 1_000
        const val STUCK = 76
    }
}

fun JsonObject.text(k: String) = get(k)?.jsonPrimitive?.contentOrNull

fun JsonObject.need(k: String) = requireNotNull(text(k)) { "$k is missing" }