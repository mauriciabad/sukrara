// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** The logic as it ships (the folder `logic`), started as Sukrara.exe starts it (`LogicCommand.Installed`), and this side of its pipe. */
class LogicProcess(
    private val dir: File,
    vararg more: String,
    /** How each ring is said to have come out; null = no answer. */
    @Volatile var hears: (Ring) -> Heard? = { Heard.SUKRARA },
    version: Int = VERSION,
    /** Windows' folder for temporary files, for it. */
    temporary: File? = null,
    kit: File = KIT,
    /** The window's Bluetooth; null = nobody hears what is asked of it. */
    private val radio: MadeUpRadio? = null,
) : AutoCloseable {
    class Got(
        val at: Long,
        val m: ToWindow,
    )

    val process: Process
    val began: Long
    private val queue = LinkedBlockingQueue<Got>()
    private val input
        get() = process.outputStream
    private var q = 0

    /** Every message, as it came. */
    val got: MutableList<Got> = CopyOnWriteArrayList()

    init {
        process =
            ProcessBuilder(File(kit, "bin/java").path, "-jar", File("lib/logic.jar").path, *more)
                .directory(kit)
                .apply { temporary?.let { t -> listOf("TMP", "TEMP").forEach { environment()[it] = t.path } } }
                .redirectError(ProcessBuilder.Redirect.INHERIT)
                .start()
        began = System.nanoTime()
        radio?.say = ::send
        thread(isDaemon = true) {
            runCatching {
                process.inputStream.bufferedReader().forEachLine { line ->
                    val g = Got(System.nanoTime(), messageOf(line))
                    got += g
                    queue += g
                    radio?.hear(g.m)
                    (g.m as? Ring)?.takeIf { it.q != null }?.let { ring -> hears(ring)?.let { heard(ring, it) } }
                }
            }.onFailure { println("reading ended: $it") }
        }
        send(Start(version, dir.path, "en", "UTC", JsonObject(emptyMap()), online = true))
    }

    fun send(m: ToLogic) = line(Wire.encodeToString(ToLogic.serializer(), m))

    @Synchronized
    fun line(text: String) {
        input.write((text + "\n").encodeToByteArray())
        input.flush()
    }

    fun heard(
        ring: Ring,
        how: Heard = Heard.SUKRARA,
    ) = send(RangSo(ring.q!!, ring.id, how, why = if (how == Heard.NOBODY) "no_device" else null))

    /** The next message that is [which], [s] s at most; those before it are gone. */
    fun await(
        what: String,
        s: Long = 30,
        which: (ToWindow) -> Boolean,
    ): Got = awaitOrNull(s, which) ?: error("no $what in $s s; last: ${got.map { it.m }.filter { it !is Beat }.takeLast(6)}; its log: ${log()}")

    /** The end of what it wrote down: no value, name or key is in it. */
    private fun log() = File(dir, "files/diag").walk().filter { it.isFile }.sortedBy { it.lastModified() }.flatMap { it.readLines() }.toList().takeLast(40)

    /** The value that shows is [mgdl] now or in [s] s; it may have come before an answer, which [ask] reads past. */
    fun shows(
        mgdl: Int,
        s: Long = 60,
    ) {
        val end = System.nanoTime() + s * 1_000_000_000

        fun now() = got.mapNotNull { it.m as? Glucose }.lastOrNull()?.reading?.mgdl
        while (now() != mgdl) {
            check(System.nanoTime() < end) { "${now()} shows, not $mgdl, after $s s; its log: ${log()}" }
            Thread.sleep(50)
        }
    }

    /** [mgdl] shows, and no other value is among the readings of the history that is here: the value goes first, their line a moment later. */
    fun showsOnly(mgdl: Int) {
        shows(mgdl)
        val end = System.nanoTime() + 20_000_000_000

        fun here() =
            got.mapNotNull { it.m as? Readings }.let { all -> all.filter { it.history == all.last().history }.flatMap { it.list } }.map { it[1].jsonPrimitive.int }.toSet()
        while (here().isEmpty() && System.nanoTime() < end) Thread.sleep(50)
        check(here() == setOf(mgdl)) { "not $mgdl alone: ${here()}" }
    }

    fun awaitOrNull(
        s: Long,
        which: (ToWindow) -> Boolean,
    ): Got? {
        val end = System.nanoTime() + s * 1_000_000_000
        while (true) {
            val left = end - System.nanoTime()
            val g = (if (left > 0) queue.poll(left, TimeUnit.NANOSECONDS) else null) ?: return null
            if (which(g.m)) return g
        }
    }

    /** Whether No data rings if nothing comes, as Windows is told, and whether a stop of Sukrara may cost an alert, now or in 30 s. */
    fun noDataCounts(counts: Boolean) {
        val end = System.nanoTime() + 30_000_000_000

        fun now() = (got.mapNotNull { it.m as? Plan }.last().noData != null) to got.mapNotNull { it.m as? Glucose }.last().awaits
        while (now() != (counts to counts)) {
            check(System.nanoTime() < end) { "No data rings, a stop may cost an alert: ${now()}, not $counts" }
            Thread.sleep(100)
        }
    }

    /** The source has answered, or hasn't yet, now or in [s] s. */
    fun answered(
        so: Boolean,
        s: Long = 40,
    ) {
        val end = System.nanoTime() + s * 1_000_000_000

        fun now() = got.mapNotNull { it.m as? Glucose }.last().answered
        while ((now() != null) != so) {
            check(System.nanoTime() < end) { "answered: ${now()}, after $s s" }
            Thread.sleep(50)
        }
    }

    /** The number of the last readings, as the window sends it with an answer about them. */
    val history: Int? get() = got.mapNotNull { (it.m as? Readings)?.history }.lastOrNull()

    fun ready(s: Long = 60) = await("ready", s) { it == Ready }

    /** A question, and its answer: null = ok, else why not. */
    fun ask(
        s: Long = 30,
        question: (Int) -> Question,
    ): String? {
        val asked = ++q
        send(question(asked))
        return (await("answer", s) { it is Ok && it.q == asked || it is Failed && it.q == asked }.m as? Failed)?.why
    }

    /** The longest time without a line until [until], from the start on (ms). */
    fun longestSilence(until: Got): Long =
        got.filter { it.at <= until.at }.let { g -> (listOf(began) + g.map { it.at }).zipWithNext { a, b -> b - a }.max() / 1_000_000 }

    fun ms(g: Got) = (g.at - began) / 1_000_000

    /** What it takes of the machine's memory and has taken of its processor, in words. */
    fun memory(): String = "${resident()}; ${process.info().totalCpuDuration().map { it.toMillis() }.orElse(-1)} ms of processor in ${(System.nanoTime() - began) / 1_000_000_000} s"

    private fun resident(): String {
        val pid = process.pid()
        if (File("/proc/$pid/status").exists()) {
            return File("/proc/$pid/status").readLines().filter { it.startsWith("VmRSS") || it.startsWith("RssAnon") }.joinToString { it.replace(Regex("\\s+"), " ") }
        }
        val ask = "\$p = Get-Process -Id $pid; '{0:N0} MB working set, {1:N0} MB private' -f (\$p.WorkingSet64/1MB), (\$p.PrivateMemorySize64/1MB)"
        return ProcessBuilder("powershell", "-NoProfile", "-Command", ask).redirectErrorStream(true).start().inputStream.bufferedReader().readText().trim()
    }

    fun ended(s: Long): Int? = if (process.waitFor(s, TimeUnit.SECONDS)) process.exitValue() else null

    override fun close() {
        process.destroyForcibly().waitFor()
        radio?.close()
    }

    companion object {
        val KIT = File(System.getProperty("sukrara.kit"))

        /** The next start over [dir] opens history [id] with no source chosen: what stands in it, whoever was read last. */
        fun opensNext(
            dir: File,
            id: String,
        ) {
            val state = File(dir, "files/state")
            val now = Regex("\"now\":\"[0-9]+\"")
            for (name in listOf("histories", "histories-backup")) {
                val index = File(state, "$name.json").readText()
                check(now.containsMatchIn(index)) { index }
                File(state, "$name.json").writeText(index.replace(now, "\"now\":\"$id\""))
            }
            for (name in listOf("source", "source-backup")) File(state, "$name.json").delete()
        }
    }
}
