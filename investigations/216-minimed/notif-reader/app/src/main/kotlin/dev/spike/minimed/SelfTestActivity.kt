// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.minimed

import android.app.Activity
import android.content.res.Configuration
import android.os.Bundle
import android.os.HandlerThread
import android.util.Log
import android.view.View
import android.widget.FrameLayout
import android.widget.RemoteViews
import java.io.File
import java.text.DecimalFormatSymbols
import java.util.Locale

/**
 * Feeds [MiniMedParser] MiniMed's real status layout, filled the way the app fills it, in every language the installed
 * app is translated to: both units, every arrow, high / low / no value, updating, reconnecting, a status message; then
 * inputs it must refuse (out of range, unknown unit, a title that disagrees, an unknown layout) and the text-only path.
 * Needs only MiniMed's resources: MiniMed itself is never started.
 *   adb shell am start -n dev.spike.minimed/.SelfTestActivity      → logcat MMTEST, files/selftest.txt
 * `--es package <pkg>` runs it on another app's resources instead (tools/minimed-fake: app.mauri.sukrara.fake.minimed).
 */
class SelfTestActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.hasExtra("devopts")) {
            // How an app sees Developer options / USB debugging (docs/51: the field test found Sukrara reading "off")
            for (key in listOf(android.provider.Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, android.provider.Settings.Global.ADB_ENABLED)) {
                val v = try {
                    android.provider.Settings.Global.getInt(contentResolver, key, -1).toString()
                } catch (e: Exception) {
                    "threw $e"
                }
                Log.i("MMTEST", "devopts $key = $v")
            }
            finish()
            return
        }
        val pkg = intent.getStringExtra("package") ?: PKG
        val t = HandlerThread("selftest").apply { start() }
        android.os.Handler(t.looper).post {
            val out = try {
                run(pkg)
            } catch (e: Exception) {
                "CRASH $e\n" + e.stackTraceToString()
            }
            File(filesDir, "selftest.txt").writeText(out)
            out.lines().forEach { Log.i("MMTEST", it) }
            runOnUiThread { finish() }
            t.quitSafely()
        }
    }

    private class Case(val name: String, val rv: RemoteViews?, val title: String?, val text: String?, val expect: String)

    private fun run(pkg: String): String {
        val v = MiniMedVocabulary.load(this, pkg)
        val pctx = createPackageContext(pkg, 0)
        val res = pctx.resources
        fun rid(n: String, type: String) = res.getIdentifier(n, type, pkg)
        val layout = rid("system_status_notification", "layout")
        val cases = ArrayList<Case>()
        val log = StringBuilder()
        log.append("$pkg ${v.versionCode}; views ${v.ids.filterValues { it == 0 }.keys.ifEmpty { "all found" }}; ")
        log.append("translated: ${v.translated}; units ${v.mgdlUnits} ${v.mmolUnits}; ")
        log.append("high ${v.high.size} low ${v.low.size} phrases; arrows ${v.arrows.size}\n")

        val arrows = listOf(0 to null) + (1..3).flatMap { n ->
            listOf("up" to n, "down" to -n).map { (dir, t) ->
                t to "sg_rate_${n}_${if (n == 1) "arrow" else "arrows"}_${dir}_white"
            }
        }

        for (tag in listOf("") + v.translated) {
            val locale = if (tag.isEmpty()) Locale.ENGLISH else Locale.forLanguageTag(tag)
            val conf = Configuration(res.configuration).apply { setLocale(locale) }
            val lr = pctx.createConfigurationContext(conf).resources
            fun s(n: String) = lr.getString(rid(n, "string"))
            val sep = DecimalFormatSymbols.getInstance(locale).decimalSeparator
            val mg = s("BC_UNITS_MG_PER_DL")
            val mmol = s("BC_UNITS_MMOL_PER_L")
            val iobText = lr.getString(rid("BC_VALUE_IN_UNITS", "string"), "1${sep}250")
            val L = tag.ifEmpty { "default" }

            fun status(value: String?, trendDrawable: String? = null, updating: Boolean = false,
                       reconnecting: Boolean = false, message: String? = null): RemoteViews {
                val rv = RemoteViews(pkg, layout)
                fun vis(n: String, on: Boolean) = rv.setViewVisibility(rid(n, "id"), if (on) View.VISIBLE else View.GONE)
                vis("updating", updating)
                vis("reconnecting_to_pump", reconnecting)
                rv.setViewVisibility(rid("sg", "id"), if (value != null) View.VISIBLE else View.INVISIBLE)
                vis("message", message != null)
                message?.let { rv.setTextViewText(rid("message", "id"), it) }
                value?.let { rv.setTextViewText(rid("sg_value", "id"), it) }
                if (trendDrawable != null) rv.setImageViewResource(rid("sg_trend", "id"), rid(trendDrawable, "drawable"))
                vis("sg_trend", trendDrawable != null)
                vis("auto_mode_shield", true)
                rv.setTextViewText(rid("message_active_insulin_value", "id"), iobText)
                return rv
            }
            fun title(arrow: Int, number: String, unit: String) =
                (if (arrow > 0) "↑".repeat(arrow) else if (arrow < 0) "↓".repeat(-arrow) else "") + " $number $unit"
            val fmt = s("BC_LABEL_SG_VALUE_AND_UNITS")

            for ((t, d) in arrows) {
                cases += Case("$L mg/dL trend $t", status(String.format(fmt, "137", mg), d), title(t, "137", mg), null,
                    "VALUE 137 mg/dL t=$t iob=1.25")
                val n = "7${sep}6"
                cases += Case("$L mmol/L trend $t", status(String.format(fmt, n, mmol), d), title(t, n, mmol), null,
                    "VALUE 137 mmol/L t=$t iob=1.25")
            }
            for ((name, limit, unit) in listOf(
                Triple("BC_STATUS_ABOVE_400_MG_DL", 400, mg), Triple("BC_STATUS_ABOVE_22_2_MMOL_L", 400, mmol),
                Triple("BC_STATUS_BELOW_40_MG_DL", 40, mg), Triple("BC_STATUS_BELOW_50_MG_DL", 50, mg),
                Triple("BC_STATUS_BELOW_2_2_MMOL_L", 40, mmol), Triple("BC_STATUS_BELOW_2_8_MMOL_L", 50, mmol),
            )) {
                val state = if (name.contains("ABOVE")) "HIGH" else "LOW"
                cases += Case("$L $name", status(s(name)), s(name), null, "$state $limit")
                cases += Case("$L ${name}_NU", status(s(name + "_NU")), null, null, "$state $limit")
                cases += Case("$L ${name}_NO_LINE_BREAK", status(String.format(s(name + "_NO_LINE_BREAK"), unit)),
                    null, null, "$state $limit")
            }
            val empty = String.format(s("BC_LABEL_SG_EMPTY_VALUE_WITH_UNITS"), mg)
            cases += Case("$L no value", status(empty), empty, null, "NO_VALUE")
            cases += Case("$L updating", status(null, updating = true), s("BC_STATUS_UPDATING"), null, "UPDATING")
            cases += Case("$L reconnecting", status(null, reconnecting = true), s("BC_STATUS_RECONNECTING_TO_PUMP"),
                null, "RECONNECTING")
            val msg = s("BC_STATUS_NO_SENSOR_SIGNAL")
            cases += Case("$L message", status(null, message = msg), msg, null, "MESSAGE $msg")
            // must refuse
            cases += Case("$L 999 mg/dL", status(String.format(fmt, "999", mg)), null, null, "NOT_RECOGNISED")
            cases += Case("$L 30 mmol/L", status(String.format(fmt, "30", mmol)), null, null, "NOT_RECOGNISED")
            cases += Case("$L unknown unit", status("137 xyz"), null, null, "NOT_RECOGNISED")
            cases += Case("$L words", status("Lorem ipsum"), null, null, "NOT_RECOGNISED")
            cases += Case("$L title disagrees", status(String.format(fmt, "137", mg)), " 150 $mg", null,
                "NOT_RECOGNISED")
            cases += Case("$L 137.5 mg/dL", status(String.format(fmt, "137${sep}5", mg)), null, null,
                "NOT_RECOGNISED")
            // text only: the layout gone (MiniMed changed it)
            val ai = s("BC_LABEL_ACTIVE_INSULIN")
            cases += Case("$L text ↑", null, "↑ 168 $mg", "$ai $iobText", "VALUE 168 mg/dL t=1 iob=1.25")
            cases += Case("$L text steady", null, " 137 $mg", "$ai $iobText", "VALUE 137 mg/dL t=0 iob=1.25")
            cases += Case("$L text mmol", null, " 7${sep}6 $mmol", "$ai $iobText", "VALUE 137 mmol/L t=0 iob=1.25")
            cases += Case("$L text high", null, s("BC_STATUS_ABOVE_400_MG_DL"), null, "HIGH 400")
            cases += Case("$L text words", null, "MiniMed™ Mobile", null, "NOT_RECOGNISED")
        }
        // another MiniMed layout in place of the status one: its ids are missing, so the text path decides
        // (the fake has no alarm layout: its status layout with sg_value renamed stands in)
        val otherLayout = rid("alarm_alert_notification_big", "layout").takeIf { it != 0 }
            ?: rid("system_status_notification_renamed", "layout")
        if (otherLayout != 0) {
            cases += Case("other layout + title", RemoteViews(pkg, otherLayout), " 137 mg/dL", null,
                "VALUE 137 mg/dL t=0 iob=null")
        }

        var pass = 0
        for (c in cases) {
            val got = try {
                val root = c.rv?.apply(this, FrameLayout(this))
                describe(c.expect, MiniMedParser.parse(root, c.title, c.text, v))
            } catch (e: Exception) {
                "CRASH $e"
            }
            if (got == c.expect) pass++ else log.append("FAIL ${c.name}: expected [${c.expect}] got [$got]\n")
        }
        log.append("$pass / ${cases.size} passed\n")
        return log.toString()
    }

    /** The result in the expectation's shape (only the fields the expectation names). */
    private fun describe(expect: String, p: Parsed): String = when (p.state) {
        Parsed.State.VALUE -> "VALUE ${p.mgdl} ${p.unit} t=${p.trend} iob=${p.iob}"
        Parsed.State.HIGH, Parsed.State.LOW -> "${p.state} ${p.mgdl}"
        Parsed.State.MESSAGE -> "MESSAGE ${p.message}"
        Parsed.State.NOT_RECOGNISED -> if (expect == "NOT_RECOGNISED") "NOT_RECOGNISED" else "NOT_RECOGNISED (${p.problem}, ${p.via})"
        else -> p.state.name
    }

    companion object {
        const val PKG = "com.medtronic.diabetes.minimedmobile.eu"
    }
}
