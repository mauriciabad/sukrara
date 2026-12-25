// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.auto.root

import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.app.Instrumentation
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.os.Handler
import android.provider.Settings
import android.util.Log
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicBoolean

/** What the parts need of LSPosed; the tests have their own. A failing [block] never reaches Android Auto. */
interface Hooks {
    /** [block] gets the object, the arguments and the result, and returns the result to use. */
    fun after(
        method: Method,
        block: (Any?, List<Any?>, Any?) -> Any?,
    )

    /** [block] returns the arguments to use. */
    fun before(
        method: Method,
        block: (Any?, List<Any?>) -> List<Any?>,
    )
}

/**
 * The module inside Android Auto (libxposed API 102, META-INF/xposed; scope: Android Auto only). It uses no name of
 * Android Auto's own classes:
 *  - the cover: Android's public `MediaController` ([Cover]);
 *  - one card for the music instead of two: Android's public list of players ([OneCard]);
 *  - the taskbar and the floating card: no hook at all, only Android's list of this process's windows and the names of
 *    the car's displays ([Session]);
 *  - the car widgets' flags: one class, which [Finder] finds on the phone by a text in it ([Flags]).
 *
 * With the main switch off it hooks nothing. In an emergency, from adb: `setprop debug.sukrara.car_off 1` (until the phone
 * restarts), read before anything is hooked. `settings put global sukrara_car_off 1` lasts, but it is read a moment
 * later, with the first Context, when the widgets' switches are hooked already: then they only stop answering. Both
 * work from Android Auto's next start.
 */
class CarModule :
    XposedModule(),
    Hooks {
    private var process = ""
    private var prefs: SharedPreferences? = null

    @Volatile private var setup = Setup(null)
    private var cover: Cover? = null
    private var one: OneCard? = null
    private var flags: Flags? = null
    private var session: Session? = null
    private val started = AtomicBoolean(false)

    /** LSPosed keeps only a weak reference to it. */
    private val changed = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> safe("settings") { reload() } }

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        process = param.processName
    }

    override fun onPackageReady(param: PackageReadyParam) {
        try {
            start(param)
        } catch (t: Throwable) {
            // half started: what is hooked already does nothing from here on
            stop()
            say("start failed: $t")
        }
    }

    private fun start(param: PackageReadyParam) {
        if (param.packageName != GEARHEAD || !param.isFirstPackage) return
        if (killed()) return say("off: debug.sukrara.car_off")
        prefs = getRemotePreferences(Setup.PREFS)
        setup = Setup(prefs)
        if (!setup.on) return say("$process: off")
        prefs?.registerOnSharedPreferenceChangeListener(changed)
        say("$process: on (${parts()})")

        if (setup.widgets) flags = Flags(this, setup, ::say)
        runCatching { flags?.install(param.classLoader, buildOf(param.applicationInfo.sourceDir)) }.onFailure {
            flags?.off()
            say("widgets: the switches failed: $it")
        }
        val switches = flags?.installed == true
        // the car's screen is drawn in this process only
        val car = process.endsWith(":projection")
        if (car) cover = Cover(::say)
        safe("cover") { cover?.install(this) }
        // chosen before the start: with another choice or none, the list of players is left alone
        if (setup.one != null) {
            safe("one card") {
                cover?.let { c ->
                    val o = OneCard(::say, c::refresh)
                    o.install(this)
                    one = o
                    c.one = o
                }
            }
        }
        if (!car && !switches) return
        if (switches) {
            // the switches answer from the first moment on, in every process: so the brake is asked before Android Auto's
            // own start, and not in the car's process only
            after(ContextWrapper::class.java.getDeclaredMethod("attachBaseContext", Context::class.java)) { self, args, r ->
                r.also { if (self is Application) mayRun(args[0] as Context) }
            }
        }
        val onApp = { app: Application -> if (started.compareAndSet(false, true)) begin(app) }
        after(Application::class.java.getDeclaredMethod("onCreate")) { app, _, r -> r.also { onApp(app as Application) } }
        // the same moment, should Android Auto's own Application not call its parent
        after(Instrumentation::class.java.getDeclaredMethod("callApplicationOnCreate", Application::class.java)) { _, args, r ->
            r.also { onApp(args[0] as Application) }
        }
    }

    private fun begin(app: Application) =
        safe("begin") {
            val go =
                try {
                    mayRun(app)
                } catch (t: Throwable) {
                    say("off: asking the brake failed: $t")
                    stop()
                    false
                }
            // Android Auto's other processes only read the switches: nothing to tell from there
            val cover = cover
            if (!go || cover == null) return@safe
            val main = Handler(app.mainLooper)
            one?.choose(setup.one)
            if (one != null) hello(app, main)
            if (flags?.installed == true) hello(app, main)
            main.post {
                safe("session") { session = Session(app, main, cover, { setup }, { hello(app, main) }, ::say).also { it.watch() } }
            }
        }

    /** The answer for this process, once there is one. */
    private var allowed: Boolean? = null

    /** False: ours stays out of this process, because somebody said so over adb or because of [Brake]. */
    private fun mayRun(context: Context): Boolean {
        allowed?.let { return it }
        val why =
            if (Settings.Global.getInt(context.contentResolver, "sukrara_car_off", 0) == 1) {
                "sukrara_car_off"
            } else {
                Brake.why(exits(context), setup.since, System.currentTimeMillis())?.also { crashes ->
                    // the app turns the main switch off. Without the app, the next start finds the same crashes here
                    safe("telling the app") { Wire.send(context, LAB, Wire.BRAKED) { putExtra("why", crashes) } }
                }
            }
        if (why != null) {
            stop()
            say("off: $why")
        }
        return (why == null).also { allowed = it }
    }

    /** Ours does nothing any more until this process ends. */
    private fun stop() {
        one?.off()
        cover?.off()
        flags?.off()
    }

    /** How Android Auto's processes ended lately: Android keeps the list, and an app may read its own. */
    private fun exits(context: Context): List<Exit> =
        context
            .getSystemService(ActivityManager::class.java)
            .getHistoricalProcessExitReasons(null, 0, 0)
            // where Android can't tell, a kill for lack of memory looks like any other
            .filter { it.reason != ApplicationExitInfo.REASON_SIGNALED || ActivityManager.isLowMemoryKillReportSupported() }
            .map { Exit(it.timestamp, it.reason, it.status, it.description.orEmpty()) }

    /** Asks the app for the readings, and tells it what was found from now on. */
    private fun hello(
        app: Application,
        main: Handler,
    ) = safe("hello") {
        Wire.send(app, LAB, Wire.HELLO)
        if (report != null) return@safe
        val send = Runnable { safe("report") { Wire.send(app, LAB, Wire.REPORT) { putExtra("text", said.toString()) } } }
        report = {
            main.removeCallbacks(send)
            main.postDelayed(send, 500)
        }
        report?.invoke()
    }

    private fun reload() {
        setup = Setup(prefs)
        say("$process: settings changed (${parts()})")
        one?.choose(setup.one)
        session?.settingsChanged()
    }

    private fun parts() =
        listOfNotNull(
            "one card: ${setup.one?.name?.lowercase()}".takeIf { setup.one != null },
            "cover".takeIf { setup.cover },
            "taskbar".takeIf { setup.bar },
            "card".takeIf { setup.card },
            "widgets".takeIf { setup.widgets },
        ).joinToString().ifEmpty { "nothing on" }

    private fun killed() =
        runCatching {
            Class
                .forName("android.os.SystemProperties")
                .getMethod("getBoolean", String::class.java, Boolean::class.javaPrimitiveType)
                .invoke(null, "debug.sukrara.car_off", false) as Boolean
        }.getOrDefault(false)

    override fun after(
        method: Method,
        block: (Any?, List<Any?>, Any?) -> Any?,
    ) {
        hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept { chain ->
            // Android Auto's own exception goes on as it is
            val result = chain.proceed()
            try {
                block(chain.thisObject, chain.args, result)
            } catch (t: Throwable) {
                say("${method.name} failed: $t")
                result
            }
        }
    }

    override fun before(
        method: Method,
        block: (Any?, List<Any?>) -> List<Any?>,
    ) {
        hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept { chain ->
            val args =
                try {
                    block(chain.thisObject, chain.args)
                } catch (t: Throwable) {
                    say("${method.name} failed: $t")
                    chain.args
                }
            chain.proceed(args.toTypedArray())
        }
    }

    private val said = Said()

    /** Sends the lines to the app's screen; none before the first [hello]. */
    @Volatile private var report: (() -> Unit)? = null

    private fun say(line: String) {
        if (!said.add(line)) return
        Log.i(TAG, line)
        runCatching { log(Log.INFO, TAG, line) }
        report?.invoke()
    }

    private inline fun safe(
        what: String,
        block: () -> Unit,
    ) {
        try {
            block()
        } catch (t: Throwable) {
            say("$what failed: $t")
        }
    }
}

/**
 * One end of a process of Android Auto: when, one of [ApplicationExitInfo]'s reasons, the number it gave to `exit` (or the
 * signal's), and what Android noted about it.
 */
class Exit(
    val at: Long,
    val reason: Int,
    val status: Int = 0,
    val note: String = "",
)

/**
 * Three crashes or hangs of Android Auto within two hours, in whichever of its processes, and ours stays out of it. It
 * reads Android's own list of how those processes ended. So it also knows of a crash long after the start and of one in
 * a process that draws nothing, it works without the lab's app, and closing Android Auto on purpose (`am force-stop`, an
 * update) doesn't count. Turning the main switch on starts the count again.
 */
object Brake {
    const val MANY = 3
    const val WITHIN_MS = 2 * 3_600_000L

    private val bad =
        setOf(
            ApplicationExitInfo.REASON_CRASH,
            ApplicationExitInfo.REASON_CRASH_NATIVE,
            ApplicationExitInfo.REASON_ANR,
            ApplicationExitInfo.REASON_INITIALIZATION_FAILURE,
            // Android Auto watches itself, and may end a process of its own that hangs
            ApplicationExitInfo.REASON_SIGNALED,
        )

    /**
     * A process that ends itself with `exit` is a crash if it says so (any status but 0), or if Android had heard of a crash
     * before. Android 17 writes `EXIT_SELF` and the status over whatever reason it had filed, a crash too, but leaves its
     * note, "crash" (AppExitInfoTracker.updateExistingExitInfoRecordLocked, AppErrors.crashApplicationInner). With status 0
     * and no such note it is a normal end. So a crash that Android Auto hides, ending with 0, isn't counted.
     */
    private fun crashed(e: Exit) =
        e.reason in bad || (e.reason == ApplicationExitInfo.REASON_EXIT_SELF && (e.status != 0 || "crash" in e.note))

    /** Null: go on. */
    fun why(
        exits: List<Exit>,
        since: Long,
        now: Long,
    ): String? {
        val count = exits.count { crashed(it) && it.at >= since && now - it.at in 0..WITHIN_MS }
        return if (count < MANY) null else "Android Auto crashed or hung $count times in two hours"
    }
}

/**
 * What was said, each different line once: a failure in every frame must not fill the log. Failures have room of their
 * own, so that no number of other lines can silence them.
 */
class Said {
    private val lines = LinkedHashSet<String>()
    private val failures = LinkedHashSet<String>()

    /** False: it was said before, or there are too many. */
    @Synchronized
    fun add(line: String): Boolean {
        if ("failed" !in line) return lines.size < MOST && lines.add(line)
        // the same failure of another object: only its address differs
        return failures.size < MOST && failures.add(line.replace(ADDRESS, ""))
    }

    @Synchronized
    override fun toString() = (failures + lines).joinToString("\n")

    companion object {
        const val MOST = 200
        private val ADDRESS = Regex("@[0-9a-f]{4,}")
    }
}
