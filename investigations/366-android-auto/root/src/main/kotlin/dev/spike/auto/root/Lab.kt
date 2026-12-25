// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.auto.root

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.util.Log
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import org.json.JSONArray
import java.io.File
import kotlin.concurrent.thread

/** The app's side: the settings (and LSPosed's copy of them), the readings, what the module reports. */
class LabApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Lab.init(this)
    }
}

object Lab {
    private lateinit var app: Context
    lateinit var settings: SharedPreferences
        private set
    private lateinit var kept: SharedPreferences

    /** LSPosed's service: there within a moment of the app starting, if this app is an active module. */
    @Volatile var service: XposedService? = null
        private set

    /** The phone's screen, while it is open. */
    var onChange: () -> Unit = {}

    fun init(context: Context) {
        app = context.applicationContext
        settings = app.getSharedPreferences(Setup.PREFS, Context.MODE_PRIVATE)
        kept = app.getSharedPreferences("kept", Context.MODE_PRIVATE)
        XposedServiceHelper.registerListener(
            object : XposedServiceHelper.OnServiceListener {
                override fun onServiceBind(s: XposedService) {
                    service = s
                    share()
                    onChange()
                }

                override fun onServiceDied(s: XposedService) {
                    service = null
                    onChange()
                }
            },
        )
        find()
    }

    fun set(edit: SharedPreferences.Editor.() -> Unit) {
        settings.edit().apply(edit).apply()
        share()
        onChange()
    }

    /** The main switch. On, Android Auto's crashes are counted from now ([Brake]). */
    fun turn(on: Boolean) {
        if (on) kept.edit().remove("why").apply()
        set {
            putBoolean(Setup.ON, on)
            if (on) putLong(Setup.SINCE, System.currentTimeMillis())
        }
    }

    /** Where the values come from: Sukrara, or one made-up series for an hour. Choosing one ends the other: they never mix. */
    fun real(on: Boolean) {
        if (!on) forget()
        set {
            putBoolean(Setup.REAL, on)
            putLong(Setup.DEMO_UNTIL, 0L)
        }
    }

    fun demo(kind: DemoKind) {
        forget()
        set {
            putBoolean(Setup.REAL, false)
            putString(Setup.DEMO, kind.name)
            putLong(Setup.DEMO_UNTIL, System.currentTimeMillis() + Setup.DEMO_MS)
        }
    }

    /**
     * LSPosed's copy: the only thing the module reads, also when this app isn't running. Right after the app starts
     * LSPosed isn't there yet, and Android Auto would still start with the old switches: the log says when it has them.
     */
    private fun share() {
        val to = service
        if (to == null) {
            Log.i(TAG, "LSPosed isn't here yet: the settings wait")
            return
        }
        runCatching {
            val e = to.getRemotePreferences(Setup.PREFS).edit()
            for ((k, v) in settings.all) {
                when (v) {
                    is Boolean -> e.putBoolean(k, v)
                    is String -> e.putString(k, v)
                    is Float -> e.putFloat(k, v)
                    is Int -> e.putInt(k, v)
                    is Long -> e.putLong(k, v)
                }
            }
            // apply() wouldn't say whether it arrived
            check(e.commit()) { "LSPosed didn't take them" }
            Log.i(TAG, "LSPosed has the settings: ${if (Setup(settings).on) "on" else "off"}")
        }.onFailure { Log.w(TAG, "sharing the settings with LSPosed failed", it) }
    }

    // --- Android Auto's class for the widgets' switches ------------------------------------------------------------

    /** What the search said, for the phone's screen. */
    var found: String
        get() = kept.getString("found", null) ?: "not looked yet"
        private set(v) = kept.edit().putString("found", v).apply()

    private var looking = false

    /** Once per Android Auto version; a few seconds, away from the screen. */
    fun find(again: Boolean = false) {
        val apk =
            runCatching { app.packageManager.getApplicationInfo(GEARHEAD, 0).sourceDir }.getOrNull() ?: return run { found = "Android Auto isn't here" }
        val build = buildOf(apk)
        if (looking || !again && settings.getString(Setup.FLAG_BUILD, null) == build) return
        looking = true
        thread(name = "finder") {
            val result = runCatching { Finder.find(File(apk)) }.getOrElse { Finder.Found(emptyList(), "failed: $it") }
            Log.i(TAG, "finder: ${result.note}")
            found = result.note
            set {
                putString(Setup.FLAG_CLASSES, result.classes.joinToString(";"))
                putString(Setup.FLAG_BUILD, build)
            }
            looking = false
        }
    }

    // --- readings from Sukrara -------------------------------------------------------------------------------------

    fun readings(): Snap {
        val points =
            runCatching {
                val a = JSONArray(kept.getString("points", "[]"))
                (0 until a.length()).map { i -> a.getJSONArray(i).let { Point(it.getLong(0), it.getInt(1)) } }
            }.getOrDefault(emptyList())
        val rate = kept.getFloat("rate", Float.NaN)
        return Snap(points, if (rate.isNaN()) null else Trend.of(rate.toDouble()), demo = false)
    }

    fun add(
        p: Point,
        rate: Float,
    ) {
        val now = System.currentTimeMillis()
        // one from the future was taken before the clock was put back: it must not hold off those that come now
        val had = readings().points.filter { it.t <= now + Snap.FUTURE_MS }
        if (p.mgdl !in 20..600 || p.t > now + Snap.FUTURE_MS || now - p.t > Snap.KEEP_MS || had.lastOrNull().let { it != null && p.t <= it.t }) return
        val points = (had + p).filter { now - it.t <= Snap.KEEP_MS }
        kept
            .edit()
            .putString("points", JSONArray(points.map { JSONArray(listOf(it.t, it.mgdl)) }).toString())
            .putFloat("rate", rate)
            .apply()
        send()
        onChange()
    }

    /** Real readings don't outlive the switch. */
    private fun forget() = kept.edit().remove("points").remove("rate").apply()

    /** To Android Auto, if the module listens there; otherwise nobody gets it. */
    fun send() {
        if (Setup(settings).real) runCatching { Wire.send(app, GEARHEAD, Wire.READINGS) { Readings.write(this, readings()) } }
    }

    // --- what the module says --------------------------------------------------------------------------------------

    val report get() = kept.getString("report", null) ?: "nothing yet"

    /** Why the module turned itself off, until somebody turns it on again. */
    val why get() = kept.getString("why", null)

    fun report(text: String) {
        kept.edit().putString("report", text).apply()
        onChange()
    }

    /** The module stopped itself inside Android Auto ([Brake]): the main switch off, so that it stays so. */
    fun braked(reason: String) {
        if (!Setup(settings).on) return
        Log.w(TAG, "off: $reason")
        kept.edit().putString("why", "Turned itself off: $reason.").apply()
        turn(false)
    }
}

/**
 * Real readings from the installed Sukrara (docs/22-ecosystem-outputs.md: `glucodata.Minute`), once this app is allowed
 * in it. That broadcast doesn't name its sender, so the manifest asks the sender for a permission that only Sukrara can
 * hold (its own, for apps with its signature): Android itself drops everybody else's before it gets here.
 */
class SukraraReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        if (intent.action != "glucodata.Minute" || !Setup(Lab.settings).real) return
        Lab.add(
            Point(intent.getLongExtra("glucodata.Minute.Time", 0), intent.getIntExtra("glucodata.Minute.mgdl", 0)),
            intent.getFloatExtra("glucodata.Minute.Rate", Float.NaN),
        )
    }
}

class CarReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        if (sentFromPackage != GEARHEAD) return
        when (intent.action) {
            Wire.HELLO -> Lab.send()
            Wire.BRAKED -> Lab.braked(intent.getStringExtra("why").orEmpty())
            Wire.REPORT -> Lab.report(intent.getStringExtra("text").orEmpty())
            Wire.MOVED ->
                Lab.set {
                    putFloat(Setup.CARD_X, intent.getFloatExtra("x", .5f).coerceIn(0f, 1f))
                    putFloat(Setup.CARD_Y, intent.getFloatExtra("y", .1f).coerceIn(0f, 1f))
                }
        }
    }
}

/** `am broadcast -n dev.spike.auto.root/.CommandReceiver --ez bar true --es demo low`: any of [Setup]'s keys. */
class CommandReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val extras = intent.extras ?: return
        if (extras.getBoolean("find")) Lab.find(again = true)
        if (extras.containsKey(Setup.REAL)) Lab.real(extras.getBoolean(Setup.REAL))
        DemoKind.of(extras.getString(Setup.DEMO))?.let(Lab::demo)
        Lab.set {
            for (k in listOf(Setup.COVER, Setup.BAR, Setup.CARD, Setup.WIDGETS, Setup.WIDGETS_MORE, Setup.BAR_OTHER, Setup.CARD_WINDOW)) {
                if (extras.containsKey(k)) putBoolean(k, extras.getBoolean(k))
            }
            // player, copy, or anything else for none
            extras.getString(Setup.ONE)?.let { putString(Setup.ONE, it) }
            extras.getString(Setup.CARD_DISPLAY)?.let { putString(Setup.CARD_DISPLAY, it) }
            for (k in listOf(Setup.CARD_X, Setup.CARD_Y)) if (extras.containsKey(k)) putFloat(k, extras.getFloat(k))
            if (extras.containsKey(Setup.CARD_DP)) putInt(Setup.CARD_DP, extras.getInt(Setup.CARD_DP))
        }
        // last: whoever turns it on finds the rest already chosen
        if (extras.containsKey(Setup.ON)) Lab.turn(extras.getBoolean(Setup.ON))
        Log.i(TAG, "set: ${Lab.settings.all.filterKeys { it != Setup.FLAG_CLASSES }}; LSPosed ${if (Lab.service == null) "not there" else "there"}; finder: ${Lab.found}")
    }
}
