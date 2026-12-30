// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertNull
import java.io.File
import java.io.RandomAccessFile
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingDeque
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** When a test gives up waiting (s). It says nothing of how fast the logic is: GitHub's machines are at times several times slower than at others. */
const val PATIENCE_S = 180L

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
    private val queue = LinkedBlockingDeque<Got>()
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
        why: String = "error",
    ) = send(RangSo(ring.q!!, ring.id, how, why = if (how == Heard.NOBODY) why else null))

    /** The next message that is [which], [s] s at most; those before it are gone. */
    fun await(
        what: String,
        s: Long = PATIENCE_S,
        which: (ToWindow) -> Boolean,
    ): Got = awaitOrNull(s, which) ?: error(missing(what, s))

    private fun missing(
        what: String,
        s: Long,
    ) = "no $what in $s s; last: ${got.map { it.m }.filter { it !is Beat }.takeLast(6)}; its log: ${log()}"

    /** The end of what it wrote down: no value, name or key is in it. */
    fun log() = File(dir, "files/diag").walk().filter { it.isFile }.sortedBy { it.lastModified() }.flatMap { it.readLines() }.toList().takeLast(40)

    /** The value that shows is [mgdl] now or in [s] s; it may have come before an answer, which [ask] reads past. */
    fun shows(
        mgdl: Int,
        s: Long = PATIENCE_S,
    ) {
        val end = System.nanoTime() + s * 1_000_000_000

        fun now() = got.mapNotNull { it.m as? Glucose }.lastOrNull()?.reading?.mgdl
        while (now() != mgdl) {
            check(System.nanoTime() < end) { "${now()} shows, not $mgdl, after $s s; its log: ${log()}" }
            Thread.sleep(50)
        }
    }

    fun awaitOrNull(
        s: Long,
        which: (ToWindow) -> Boolean,
    ): Got? = next(s) { which(it.m) }

    private fun next(
        s: Long,
        which: (Got) -> Boolean,
    ): Got? {
        val end = System.nanoTime() + s * 1_000_000_000
        while (true) {
            val left = end - System.nanoTime()
            val g = (if (left > 0) queue.poll(left, TimeUnit.NANOSECONDS) else null) ?: return null
            if (which(g)) return g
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
        s: Long = PATIENCE_S,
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

    fun ready(s: Long = PATIENCE_S) = await("ready", s) { it == Ready }

    /**
     * A question, and its answer: null = ok, else why not. What comes while it waits stays for the next [await]: a sign-in is answered
     * once their history is the one here, and their low may have rung by then. A ring from before it stays too: read past, one could be
     * missed that never came, and one too many wouldn't be seen.
     */
    fun ask(
        s: Long = PATIENCE_S,
        question: (Int) -> Question,
    ): String? {
        val asked = ++q
        val stays = ArrayList<Got>()
        queue.drainTo(stays)
        stays.removeAll { (it.m as? Ring)?.q == null }
        send(question(asked))
        val answer = next(s) { g -> (g.m is Ok && g.m.q == asked || g.m is Failed && g.m.q == asked).also { if (!it) stays += g } } ?: error(missing("answer", s))
        stays.asReversed().forEach(queue::addFirst)
        return (answer.m as? Failed)?.why
    }

    /** An entry of carbs by hand, now; its id. */
    fun logs(grams: Int): String {
        val id = UUID.randomUUID().toString()
        val entry =
            buildJsonObject {
                put("id", id)
                put("k", "carbs")
                put("a", grams)
                put("t", Instant.now().epochSecond)
                put("n", "")
                put("u", Instant.now().toEpochMilli())
                put("del", false)
                put("o", "mac")
            }
        assertNull(ask { LogTreatment(it, entry, history) })
        return id
    }

    /** The ids of the entries the window has. */
    fun logged() = got.mapNotNull { it.m as? Treatments }.last().entries.map { it.getValue("id").jsonPrimitive.content }

    /** The window has the entries [ids] and no others, now or within [s] s. */
    fun awaitLogged(
        ids: List<String>,
        s: Long = 60,
    ) {
        val end = System.nanoTime() + s * 1_000_000_000
        while (logged() != ids) {
            check(System.nanoTime() < end) { "${logged()} are here, not $ids, after $s s; ${files()}; its log: ${log()}" }
            Thread.sleep(50)
        }
    }

    /** What stands in the history's folder. */
    fun files() = File(dir, "histories/1").list()?.sorted()

    /** A time without a line, and between which two it was. */
    data class Silence(val ms: Long, val from: String, val to: String) {
        override fun toString() = "$ms ms between $from and $to"
    }

    /**
     * The longest one until [until], from the start on. The window calls 15 s awake without a line a hang (LogicGuard's `BeatWithin`) and
     * ends the logic: [WITHOUT_A_LINE_MS] leaves it a third.
     */
    fun longestSilence(until: Got): Silence {
        fun Got.name() = (m as? Beat)?.let { "beat ${it.starting ?: "of the rules"}" } ?: m.javaClass.simpleName
        val lines = listOf(began to "the start") + got.filter { it.at <= until.at }.map { it.at to it.name() }
        return lines.zipWithNext { a, b -> Silence((b.first - a.first) / 1_000_000, a.second, b.second) }.maxBy { it.ms }
    }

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
        const val WITHOUT_A_LINE_MS = 10_000L

        /** The next start over [dir] opens history [id] with no source chosen: what stands in it, whoever was read last. */
        fun opensNext(
            dir: File,
            id: String,
        ) {
            edit(dir, "histories") { JsonObject(it + ("now" to JsonPrimitive(id))) }
            edit(dir, "source") { JsonObject(emptyMap()) }
        }

        /** Both copies of the file [name] over [dir] open in another program, as a virus scanner has them: Windows won't let them be replaced. */
        fun hold(
            dir: File,
            name: String,
        ) = listOf(name, "$name-backup").map { RandomAccessFile(File(dir, "files/state/$it.json"), "r") }

        /** Both copies of the file [name] over [dir], as [change] makes them: what a process that ended somewhere leaves. */
        fun edit(
            dir: File,
            name: String,
            change: (JsonObject) -> JsonObject,
        ) = listOf(name, "$name-backup").map { File(dir, "files/state/$it.json") }.forEach {
            it.writeText("${change(Json.parseToJsonElement(it.readText()).jsonObject)}")
        }
    }
}
