// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.LinkedBlockingQueue
import kotlin.concurrent.thread
import kotlin.system.exitProcess

/**
 * One message a line, both ways. Written by a thread of its own, so a window that stops reading never holds up the rules; one that
 * doesn't read [MOST] messages is as good as dead: this process ends, and is started again.
 */
class Pipe(
    input: InputStream,
    private val output: OutputStream,
    private val stuck: () -> Unit = { exitProcess(STUCK) },
) {
    private val lines = input.bufferedReader()
    private val waiting = LinkedBlockingQueue<ByteArray>(MOST)

    init {
        thread(isDaemon = true, name = "pipe") {
            // the other side gone, or nothing can be written any more: with nobody to tell, the process ends
            runCatching {
                while (true) {
                    output.write(waiting.take())
                    if (waiting.isEmpty()) output.flush()
                }
            }
            stuck()
        }
    }

    fun send(message: ToWindow) {
        val line = lineOf(message).encodeToByteArray() + '\n'.code.toByte()
        if (!waiting.offer(line)) stuck()
    }

    /** Waits, [ms] at most, until everything sent is out: before this process ends. */
    fun flush(ms: Long) {
        val end = System.nanoTime() + ms * 1_000_000
        while (waiting.isNotEmpty() && System.nanoTime() < end) Thread.sleep(5)
        Thread.sleep(20)
    }

    /** The next message, null = the other side is gone. One that isn't understood (half a line, another version) is refused. */
    fun next(): ToLogic? {
        while (true) {
            val line = lines.readLine() ?: return null
            runCatching { Wire.decodeFromString(ToLogic.serializer(), line) }.onSuccess { return it }
            refuse(line)
        }
    }

    /** Never the line in the log: it may hold a password. */
    private fun refuse(line: String) {
        val o = runCatching { Wire.parseToJsonElement(line) as? JsonObject }.getOrNull()
        System.err.println("a message not understood: ${(o?.get("m") as? JsonPrimitive)?.content?.take(20)}")
        (o?.get("q") as? JsonPrimitive)?.intOrNull?.let { send(Failed(it, "unknown")) }
    }

    private companion object {
        const val MOST = 1_000
        const val STUCK = 76
    }
}
