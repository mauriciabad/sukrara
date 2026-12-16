// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data.diag

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.Log
import app.mauri.sukrara.core.model.Survived
import app.mauri.sukrara.core.model.support.Redact
import java.io.File
import java.io.RandomAccessFile
import java.time.Instant

/**
 * The record of what stopped Sukrara, kept on this phone only (#315): nothing sends it and no page shows it yet (#312
 * builds on it). It answers "why did it crash" after the fact, also when the app can't open:
 *
 * - `crash-0.txt` … `crash-2.txt`: the last [CRASHES] crashes, one per file (the oldest is written over). A crash right
 *   after the same one adds to its `times:` instead, so a loop never pushes out what came before it.
 * - `survived.txt`: failures in the background that Sukrara outlived ([Survived]), the same way, newest last.
 * - `exits.txt`: Android's own reasons for the process's last ends ([ApplicationExitInfo]: a crash, not responding, out
 *   of memory, killed by the person), rewritten at each start, with the main thread's stack of a "not responding".
 *
 * Every file is plain UTF-8 text in **device-protected** storage (`/data/user_de/0/<package>/files/crash/`): readable
 * before the first unlock and from any process of the app with a [Context] and nothing else ([read]): no graph, database
 * or native library. The crash files are written once at the first start with their full size, so a crash can be written into
 * them when the phone's storage is full.
 *
 * What is in them: error types, stack frames, versions, the phone's model, free space and memory. Never a glucose
 * value, an amount, a name or a key: an error's message is kept only from the platform's storage and memory errors
 * ([messageOf]); every other message may quote what was stored.
 */
object CrashRecord {
    private const val TAG = "Sukrara.crash"
    private const val DIR = "crash"
    private const val CRASHES = 3
    private const val SIZE = 16 * 1024
    private const val SURVIVED = "survived.txt"
    private const val EXITS = "exits.txt"

    /** The last crash and the first start after it. */
    private const val BACK = "back.txt"

    /** A stack longer than this many lines is cut (the cause's own lines come first). */
    private const val LINES = 60
    private const val EXITS_KEPT = 8

    private val lock = Any()

    @Volatile private var installed: Installed? = null

    private class Installed(
        val dir: File,
        val app: String,
        val startedAt: Long,
    )

    /** Where the record is kept ([DIR] under the device-protected files). */
    fun dir(context: Context): File = File(context.createDeviceProtectedStorageContext().filesDir, DIR)

    /**
     * First thing in the process (`Application.attachBaseContext`, before any provider, the graph or a library): from
     * now on a crash is recorded, then Android's own handling goes on (its dialog, the restart), and a coroutine that
     * fails with nobody to catch it ends alone, noted, without taking the process down ([isCrash]); [outlived] is
     * told, with whether it was on the main thread: a screen it drew or read for must not stay up. Never throws.
     *
     * [ended]: what the app does once a crash is recorded; true = it ended the process itself, false (or failing) =
     * Android's own handling goes on.
     */
    @Suppress("TooGenericExceptionCaught")
    fun install(
        context: Context,
        app: String,
        outlived: (onMain: Boolean) -> Unit = {},
        ended: () -> Boolean = { false },
    ) {
        try {
            val dir = dir(context)
            installed = Installed(dir, app, SystemClock.elapsedRealtime())
            Survived.note = { what, e -> survived(what, e) }
            val android = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, e ->
                if (isCrash(Thread.currentThread().stackTrace)) {
                    crashed(thread, e)
                    if (!attempt(ended)) android?.uncaughtException(thread, e)
                } else {
                    val onMain = Looper.getMainLooper().isCurrentThread
                    Survived.report(if (onMain) "main thread" else "background", e)
                    outlived(onMain)
                }
            }
        } catch (e: Throwable) {
            Log.e(TAG, "no crash record: ${e.javaClass.simpleName}")
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun attempt(block: () -> Boolean): Boolean =
        try {
            block()
        } catch (_: Throwable) {
            false
        }

    /**
     * Whether the uncaught handler was called for a thread that is ending: Android's runtime calls it through
     * `Thread.dispatchUncaughtException`. The coroutines library calls it itself for a coroutine nobody catches: its
     * thread goes on, so the process can too.
     */
    internal fun isCrash(caller: Array<StackTraceElement>): Boolean =
        caller.any { it.className == "java.lang.Thread" && it.methodName == "dispatchUncaughtException" }

    /** Once started, off the main thread: makes the crash files, writes [BACK] and [EXITS]. */
    @Suppress("TooGenericExceptionCaught")
    fun started(context: Context) {
        try {
            val dir = dir(context)
            synchronized(lock) {
                dir.mkdirs()
                for (i in 0 until CRASHES) {
                    val f = file(dir, i)
                    if (f.length() < SIZE) {
                        f.writeText(
                            f
                                .takeIf { it.exists() }
                                ?.readText()
                                .orEmpty()
                                .padEnd(SIZE, ' '),
                        )
                    }
                }
            }
            val crash = lastCrash(context)
            if (crash != null && backSince(context, crash) == null) {
                val start = Instant.now().minusMillis(SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime())
                File(dir, BACK).writeText("$crash $start")
            }
            exits(context, dir)
        } catch (e: Throwable) {
            Log.w(TAG, "record not prepared: ${e.javaClass.simpleName}")
        }
    }

    /** Everything recorded, newest crash first, then what was survived and Android's reasons; "" = nothing. */
    fun read(context: Context): String = read(dir(context))

    internal fun read(dir: File): String =
        synchronized(lock) {
            val crashes =
                (0 until CRASHES).mapNotNull { i -> entry(file(dir, i)) }.sortedByDescending { atOf(it) }
            (crashes + listOfNotNull(entry(File(dir, SURVIVED)), entry(File(dir, EXITS)))).joinToString("\n\n")
        }

    /** When the newest recorded crash was; null = none. */
    fun lastCrash(context: Context): Instant? =
        dir(context).let { d -> (0 until CRASHES).mapNotNull { i -> entry(file(d, i))?.let(::atOf) }.maxOrNull() }

    /** When Sukrara first started after [crash] (the last one); null = it hasn't, or it isn't known. */
    fun backSince(
        context: Context,
        crash: Instant,
    ): Instant? =
        entry(File(dir(context), BACK))
            ?.split(' ')
            ?.takeIf { it.first() == crash.toString() }
            ?.let { runCatching { Instant.parse(it[1]) }.getOrNull() }

    /** What kind of crash the newest was: its error and where, the same for the same fault; null = none. */
    fun lastKind(context: Context): String? =
        dir(context).let { d ->
            (0 until CRASHES)
                .mapNotNull { i -> entry(file(d, i)) }
                .maxByOrNull(::atOf)
                ?.lines()
                ?.let { lines ->
                    val error = lines.indexOfFirst { it.startsWith("  at ") } - 1
                    lines.getOrNull(error)?.substringBefore(':')?.plus(lines.getOrNull(error + 1).orEmpty())
                }?.hashCode()
                ?.toString(16)
        }

    private fun file(
        dir: File,
        i: Int,
    ) = File(dir, "crash-$i.txt")

    private fun entry(f: File): String? = runCatching { f.readText().trim().ifEmpty { null } }.getOrNull()

    private fun atOf(entry: String): Instant =
        entry
            .lineSequence()
            .firstOrNull { it.startsWith("at: ") }
            ?.let { runCatching { Instant.parse(it.removePrefix("at: ")) }.getOrNull() } ?: Instant.EPOCH

    @Suppress("TooGenericExceptionCaught")
    private fun crashed(
        thread: Thread,
        e: Throwable,
    ) {
        val i = installed ?: return
        try {
            val up = SystemClock.elapsedRealtime() - i.startedAt
            write(
                i.dir,
                e,
                Instant.now(),
                "thread: ${thread.name.filter { it.isLetter() || it == '-' }}\nup: ${up / 1000} s\n${about(i.app)}",
            )
        } catch (_: Throwable) {
            // the crash itself goes on
        }
    }

    /** Writes crash [e] over the oldest file, or counts it on the newest when it is the same again. */
    internal fun write(
        dir: File,
        e: Throwable,
        at: Instant,
        about: String,
    ) = synchronized(lock) {
        dir.mkdirs()
        val stack = stackOf(e)
        val files = (0 until CRASHES).map { i -> file(dir, i).let { it to entry(it) } }
        val newest = files.maxBy { (_, text) -> text?.let(::atOf) ?: Instant.MIN }
        val again = newest.second?.takeIf { it.endsWith(stack) }
        val target = if (again != null) newest.first else files.minBy { (_, text) -> text?.let(::atOf) ?: Instant.MIN }.first
        val times = (again?.let { field(it, "times")?.toIntOrNull() ?: 1 } ?: 0) + 1
        val first = again?.let { field(it, "first") } ?: at.toString()
        val record = "crash\nat: $at\nfirst: $first\ntimes: $times\n$about\n$stack"
        // into the space the file already has: a full disk still takes it
        RandomAccessFile(target, "rw").use { f ->
            val bytes = record.encodeToByteArray().let { if (it.size > SIZE) it.copyOf(SIZE) else it }
            f.write(bytes + ByteArray(SIZE - bytes.size) { ' '.code.toByte() })
            f.fd.sync()
        }
    }

    private fun field(
        entry: String,
        name: String,
    ): String? = entry.lineSequence().firstOrNull { it.startsWith("$name: ") }?.removePrefix("$name: ")

    private val seen = LinkedHashMap<String, Int>()

    /** A failure survived: to logcat (its stack once), to [SURVIVED] once per process and kind with its count. */
    private fun survived(
        what: String,
        e: Throwable,
    ) {
        val i = installed ?: return Unit.also { Log.w(TAG, "$what failed", e) }
        synchronized(lock) {
            val stack = stackOf(e)
            val n = (seen[what + stack] ?: 0) + 1
            if (seen.size > SURVIVED_KINDS) return
            seen[what + stack] = n
            Log.w(TAG, "$what failed ($n)", e.takeIf { n == 1 })
            // the first, the tenth, the hundredth…: a store that fails for days doesn't write for days
            if (n.toString().trimEnd('0') != "1") return
            val f = File(i.dir, SURVIVED)
            i.dir.mkdirs()
            val before = entry(f).orEmpty()
            val next = "survived: $what\nat: ${Instant.now()}\ntimes: $n\n${about(i.app)}\n$stack"
            f.writeText((if (before.isEmpty()) next else "$before\n\n$next").takeLast(SIZE))
        }
    }

    private fun about(app: String): String {
        val r = Runtime.getRuntime()
        val free = installed?.dir?.let { d -> generateSequence(d) { it.parentFile }.firstOrNull { it.exists() }?.usableSpace }
        return "app: $app\nphone: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.SDK_INT}\n" +
            "storage free: ${free?.let { it / MB }} MB\n" +
            "memory: ${(r.totalMemory() - r.freeMemory()) / MB} of ${r.maxMemory() / MB} MB"
    }

    /** [e] and its causes: types, safe messages, frames. */
    internal fun stackOf(e: Throwable): String {
        val lines = ArrayList<String>()
        var x: Throwable? = e
        var depth = 0
        while (x != null && depth++ < CAUSES) {
            lines += (if (depth == 1) "" else "caused by: ") + x.javaClass.name + messageOf(x)?.let { ": $it" }.orEmpty()
            x.stackTrace.take(LINES / depth).mapTo(lines) { "  at ${it.className}.${it.methodName}:${it.lineNumber}" }
            x = x.cause?.takeIf { c -> c !== x }
        }
        return lines.joinToString("\n")
    }

    /**
     * [e]'s message when it can only be about the phone (SQLite's and the memory's: what failed, a code, bytes), scrubbed;
     * null for every other error: a parser's or our own may quote a reading, a name or a key.
     */
    internal fun messageOf(e: Throwable): String? {
        val platform = e is OutOfMemoryError || e.javaClass.name.startsWith("android.database.sqlite.")
        return e.message?.takeIf { platform }?.let { Redact.scrub(it.lineSequence().first()).take(MESSAGE) }
    }

    private fun exits(
        context: Context,
        dir: File,
    ) {
        val am = context.getSystemService(ActivityManager::class.java) ?: return
        val own = am.getHistoricalProcessExitReasons(context.packageName, 0, EXITS_KEPT).orEmpty()
        val text =
            own.joinToString("\n\n") { x ->
                "android: ${reason(
                    x.reason,
                )}\nat: ${Instant.ofEpochMilli(x.timestamp)}\nprocess: ${x.processName.substringAfter(':', "main")}\n" +
                    "importance: ${x.importance}\nstatus: ${x.status}\nmemory: ${x.pss / 1024} MB" +
                    // what Android adds (a start that took too long, …); a crash's own is in its record
                    x.description
                        ?.takeIf { x.reason != ApplicationExitInfo.REASON_CRASH }
                        ?.let {
                            "\nsaid: ${Redact.scrub(
                                it,
                            ).take(MESSAGE)}"
                        }.orEmpty() +
                    if (x.reason == ApplicationExitInfo.REASON_ANR) "\n" + mainThread(x) else ""
            }
        synchronized(lock) { File(dir, EXITS).writeText(text) }
    }

    /** What the main thread was doing when Android said "isn't responding". */
    private fun mainThread(x: ApplicationExitInfo): String =
        runCatching {
            x.traceInputStream?.bufferedReader()?.useLines { all ->
                all
                    .dropWhile { !it.startsWith("\"main\"") }
                    .takeWhile { it.isNotBlank() }
                    .filter { it.trimStart().startsWith("at ") || it.trimStart().startsWith("- ") || it.startsWith("\"main\"") }
                    .take(LINES)
                    .joinToString("\n")
            }
        }.getOrNull().orEmpty()

    private fun reason(r: Int): String =
        when (r) {
            ApplicationExitInfo.REASON_CRASH -> "crash"
            ApplicationExitInfo.REASON_CRASH_NATIVE -> "native crash"
            ApplicationExitInfo.REASON_ANR -> "not responding"
            ApplicationExitInfo.REASON_LOW_MEMORY -> "phone out of memory"
            ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "used too much"
            ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "didn't start"
            ApplicationExitInfo.REASON_USER_REQUESTED -> "stopped by the person"
            ApplicationExitInfo.REASON_PACKAGE_UPDATED -> "updated"
            ApplicationExitInfo.REASON_SIGNALED -> "killed"
            ApplicationExitInfo.REASON_EXIT_SELF -> "ended itself"
            ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "a permission changed"
            ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "another app ended"
            ApplicationExitInfo.REASON_FREEZER -> "frozen"
            else -> "other ($r)"
        }

    private const val MB = 1024 * 1024
    private const val MESSAGE = 200
    private const val CAUSES = 4
    private const val SURVIVED_KINDS = 40

    /** Tests: one process, many phones. */
    internal fun reset() {
        installed = null
        seen.clear()
        Survived.note = { _, _ -> }
    }
}
