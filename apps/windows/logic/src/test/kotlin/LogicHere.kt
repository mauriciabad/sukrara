// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.share.transport.RelayAccess
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.CopyOnWriteArrayList

/** The logic in this process, wired and begun as [main] does it: for what a test must see behind the pipe (which pump the hub shows). */
class LogicHere(
    dir: File,
    llu: FakeLibreLinkUp,
    easyView: FakeEasyView,
    relays: RelayAccess = RelayAccess.Off,
) : AutoCloseable {
    /** Every message, as the window would get it. */
    val said: MutableList<ToWindow> = CopyOnWriteArrayList()
    private val lines =
        object : OutputStream() {
            override fun write(b: Int): Unit = error("a line at a time")

            override fun write(b: ByteArray) {
                said += messageOf(b.decodeToString())
            }
        }
    private val pipe = Pipe(InputStream.nullInputStream(), lines) { }
    val logic =
        Logic(
            Setup(
                dir = dir,
                lock = if ("windows" in System.getProperty("os.name").lowercase()) KeyLock.Dpapi else KeyLock.None,
                relays = relays,
                lluServer = "http" to llu.url.substringAfter("://"),
                careLinkServer = "http" to "127.0.0.1:9",
                easyViewServer = "http" to easyView.url.substringAfter("://"),
                nightscoutServer = "http://127.0.0.1:9",
                dexcomServer = "http://127.0.0.1:9",
                home = TestServers(emptyArray()).home,
                restart = { error(it) },
            ),
            pipe::send,
        )
    private val states: States
    private val answers: Answers
    private var q = 0

    init {
        logic.given.put(JsonObject(emptyMap()))
        logic.network.set(true)
        states = runBlocking { withTimeout(60_000) { begin(logic, pipe) } }
        answers = Answers(logic, pipe::send) { states.now() }
    }

    inline fun <reified T> last() = said.filterIsInstance<T>().last()

    val history: Int get() = last<Readings>().history

    /** Asks and doesn't wait: the number of the question. */
    fun send(question: (Int) -> Question): Int {
        val asked = ++q
        runBlocking { answers.answer(question(asked)) }
        return asked
    }

    /** The answer to the question [asked]: null = ok, else why not. */
    fun answer(
        asked: Int,
        s: Long = PATIENCE_S,
    ): String? {
        until("an answer", s) { said.any { it is Ok && it.q == asked || it is Failed && it.q == asked } }
        return said.filterIsInstance<Failed>().firstOrNull { it.q == asked }?.why
    }

    fun ask(
        s: Long = PATIENCE_S,
        question: (Int) -> Question,
    ): String? = answer(send(question), s)

    fun until(
        what: String,
        s: Long = PATIENCE_S,
        so: () -> Boolean,
    ) {
        val end = System.nanoTime() + s * 1_000_000_000
        while (!so()) {
            check(System.nanoTime() < end) { "not $what in $s s; last: ${said.filter { it !is Readings }.takeLast(4)}" }
            Thread.sleep(20)
        }
    }

    /** As a process that ends ([main]'s end): what Windows refused a moment ago is written, and what is on the disk is there for the next one. */
    override fun close() {
        runBlocking { withTimeoutOrNull(1_500) { logic.data.saveWhatWaits() } }
        logic.scope.cancel()
        Thread.sleep(300)
        logic.data.database.close()
        logic.data.pumpDatabase.close()
    }
}
