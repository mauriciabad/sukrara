// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.auto.root

import android.app.Application
import android.app.Instrumentation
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
 *  - the taskbar and the floating card: no hook at all, only Android's list of this process's windows and the names of
 *    the car's displays ([Session]);
 *  - the car widgets' flags: one class, which [Finder] finds on the phone by a text in it ([Flags]).
 *
 * With the main switch off it hooks nothing. Off for good, from adb, before Android Auto starts:
 * `setprop debug.sukrara.car_off 1` or `settings put global sukrara_car_off 1`.
 */
class CarModule :
    XposedModule(),
    Hooks {
    private var process = ""
    private var prefs: SharedPreferences? = null

    @Volatile private var setup = Setup(null)
    private var session: Session? = null
    private val started = AtomicBoolean(false)

    /** LSPosed keeps only a weak reference to it. */
    private val changed = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> safe("settings") { reload() } }

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        process = param.processName
    }

    override fun onPackageReady(param: PackageReadyParam) =
        safe("start") {
            if (param.packageName != GEARHEAD || !param.isFirstPackage) return@safe
            if (killed()) return@safe say("off: debug.sukrara.car_off")
            prefs = getRemotePreferences(Setup.PREFS)
            setup = Setup(prefs)
            if (!setup.on) return@safe say("$process: off")
            prefs?.registerOnSharedPreferenceChangeListener(changed)
            say("$process: on (${parts()})")

            val flags = if (setup.widgets) Flags(this, setup, ::say) else null
            safe("flags") { flags?.install(param.classLoader, buildOf(param.applicationInfo.sourceDir)) }
            // the car's screen is drawn in this process only
            val car = process.endsWith(":projection")
            val cover = if (car) Cover(::say) else null
            safe("cover") { cover?.install(this) }
            if (!car && flags?.installed != true) return@safe
            val onApp = { app: Application -> if (started.compareAndSet(false, true)) begin(app, cover, flags) }
            after(Application::class.java.getDeclaredMethod("onCreate")) { app, _, r -> r.also { onApp(app as Application) } }
            // the same moment, should Android Auto's own Application not call its parent
            after(Instrumentation::class.java.getDeclaredMethod("callApplicationOnCreate", Application::class.java)) { _, args, r ->
                r.also { onApp(args[0] as Application) }
            }
        }

    private fun begin(
        app: Application,
        cover: Cover?,
        flags: Flags?,
    ) = safe("begin") {
        if (Settings.Global.getInt(app.contentResolver, "sukrara_car_off", 0) == 1) {
            cover?.off()
            flags?.off()
            return@safe say("off: sukrara_car_off")
        }
        // Android Auto's other processes only read the switches: nothing to tell from there
        if (cover == null) return@safe
        val main = Handler(app.mainLooper)
        if (flags?.installed == true) hello(app, main)
        main.post {
            safe("session") { session = Session(app, main, cover, { setup }, { hello(app, main) }, ::say).also { it.watch() } }
        }
    }

    /**
     * Asks the app for the readings, and tells it what was found from now on. The first one in a process counts as a
     * start of Android Auto with ours in it: after three without a minute's life the app turns the main switch off.
     */
    private fun hello(
        app: Application,
        main: Handler,
    ) = safe("hello") {
        val first = report == null
        Wire.send(app, LAB, Wire.HELLO) { putExtra("first", first) }
        if (!first) return@safe
        main.postDelayed({ safe("alive") { Wire.send(app, LAB, Wire.ALIVE) } }, 60_000)
        val send = Runnable { safe("report") { Wire.send(app, LAB, Wire.REPORT) { putExtra("text", synchronized(said) { said.joinToString("\n") }) } } }
        report = {
            main.removeCallbacks(send)
            main.postDelayed(send, 500)
        }
        report?.invoke()
    }

    private fun reload() {
        setup = Setup(prefs)
        say("$process: settings changed (${parts()})")
        session?.settingsChanged()
    }

    private fun parts() =
        listOfNotNull(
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

    /** Each different line once: a failure in every frame must not fill the log. */
    private val said = LinkedHashSet<String>()

    /** Sends the lines to the app's screen; none before the first [hello]. */
    @Volatile private var report: (() -> Unit)? = null

    private fun say(line: String) {
        val new = synchronized(said) { said.size < 200 && said.add(line) }
        if (!new) return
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
