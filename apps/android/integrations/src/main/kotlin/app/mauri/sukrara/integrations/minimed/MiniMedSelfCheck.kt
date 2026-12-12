// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.minimed

import android.content.Context
import android.view.View
import android.widget.FrameLayout
import android.widget.RemoteViews
import app.mauri.sukrara.core.model.minimed.MiniMedCheck
import app.mauri.sukrara.core.model.minimed.MiniMedPost
import app.mauri.sukrara.core.model.minimed.MiniMedRead
import app.mauri.sukrara.core.model.minimed.MiniMedSnapshot
import app.mauri.sukrara.core.model.minimed.MiniMedState
import app.mauri.sukrara.core.model.minimed.MiniMedVocabulary
import java.text.DecimalFormatSymbols
import java.time.Instant
import java.util.Locale

/** How the check of one MiniMed version ended: its [check], the cases that [passed] of [total], the names of those that failed. */
data class MiniMedCheckResult(
    val check: MiniMedCheck,
    val passed: Int,
    val total: Int,
    val failed: List<String> = emptyList(),
)

/**
 * The on-phone check before Sukrara trusts a MiniMed Mobile version (docs/49 SelfTest, docs/51): MiniMed's real status
 * layout filled with MiniMed's own strings the way the app fills it, in every language it is translated to × both units ×
 * every arrow, plus high / low in their three forms, no value, updating, reconnecting, a sensor message, the inputs the
 * reader must refuse and the text-only path, each read back through the extractor and THE reader. Needs only MiniMed's
 * installed resources: MiniMed never runs. No status layout or unit words by name (MiniMed stripped its resource names):
 * only the text path is checked, and a pass is [MiniMedCheck.Reduced].
 */
class MiniMedSelfCheck(
    private val context: Context,
) {
    private class Case(
        val name: String,
        val rv: RemoteViews?,
        val title: String?,
        val text: String?,
        val expect: String,
    )

    /** Runs the check on [v] (MiniMed's looper), telling [progress] each case done of the total. */
    fun run(
        v: LoadedVocabulary,
        progress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): MiniMedCheckResult {
        val pctx = context.createPackageContext(v.pkg, 0)
        val res = pctx.resources

        fun rid(
            n: String,
            type: String,
        ) = res.getIdentifier(n, type, v.pkg)
        val layout = rid(MiniMedVocabularyLoader.LAYOUT, "layout")
        // the status layout gone by name: MiniMed stripped its resource names, only the text path is left
        val reduced = layout == 0
        if (v.words.mgdl.isEmpty() || v.words.mmol.isEmpty()) return MiniMedCheckResult(MiniMedCheck.Failed, 0, 1, listOf("unit words"))
        val cases = ArrayList<Case>()
        val arrows =
            listOf(0 to null) +
                (1..3).flatMap { n ->
                    listOf("up" to n, "down" to -n).map { (dir, t) ->
                        t to "sg_rate_${n}_${if (n == 1) "arrow" else "arrows"}_${dir}_white"
                    }
                }
        for (tag in listOf("") + v.translated) {
            val locale = if (tag.isEmpty()) Locale.ENGLISH else Locale.forLanguageTag(tag)
            val lr = MiniMedVocabularyLoader.localised(pctx, res, tag)

            fun s(n: String): String? = rid(n, "string").takeIf { it != 0 }?.let { runCatching { lr.getString(it) }.getOrNull() }
            val sep = DecimalFormatSymbols.getInstance(locale).decimalSeparator
            val mg = s("BC_UNITS_MG_PER_DL") ?: continue
            val mmol = s("BC_UNITS_MMOL_PER_L") ?: continue
            val iobText = s("BC_VALUE_IN_UNITS")?.let { f -> runCatching { String.format(f, "1${sep}250") }.getOrNull() } ?: "1${sep}250 U"
            val fmt = s("BC_LABEL_SG_VALUE_AND_UNITS") ?: "%1\$s %2\$s"
            val l = tag.ifEmpty { "default" }

            fun valueText(
                n: String,
                unit: String,
            ) = runCatching { String.format(fmt, n, unit) }.getOrDefault("$n $unit")

            fun status(
                value: String?,
                trend: String? = null,
                updating: Boolean = false,
                reconnecting: Boolean = false,
                message: String? = null,
            ): RemoteViews? {
                if (reduced) return null
                val rv = RemoteViews(v.pkg, layout)

                fun vis(
                    n: String,
                    on: Boolean,
                ) = v.id(n).takeIf { it != 0 }?.let { rv.setViewVisibility(it, if (on) View.VISIBLE else View.GONE) }
                vis("updating", updating)
                vis("reconnecting_to_pump", reconnecting)
                v.id("sg").takeIf { it != 0 }?.let { rv.setViewVisibility(it, if (value != null) View.VISIBLE else View.INVISIBLE) }
                vis("message", message != null)
                message?.let { m -> v.id("message").takeIf { it != 0 }?.let { rv.setTextViewText(it, m) } }
                value?.let { m -> v.id("sg_value").takeIf { it != 0 }?.let { rv.setTextViewText(it, m) } }
                if (trend != null) {
                    v.id("sg_trend").takeIf { it != 0 }?.let { rv.setImageViewResource(it, rid(trend, "drawable")) }
                }
                vis("sg_trend", trend != null)
                vis("auto_mode_shield", true)
                v.id("message_active_insulin_value").takeIf { it != 0 }?.let { rv.setTextViewText(it, iobText) }
                return rv
            }

            fun title(
                arrow: Int,
                number: String,
                unit: String,
            ) = (
                if (arrow > 0) {
                    "↑".repeat(arrow)
                } else if (arrow < 0) {
                    "↓".repeat(-arrow)
                } else {
                    ""
                }
            ) + " $number $unit"
            if (!reduced) {
                for ((t, d) in arrows) {
                    if (d != null && d !in v.masks) continue
                    cases += Case("$l mg/dL trend $t", status(valueText("137", mg), d), title(t, "137", mg), null, "VALUE 137 t=$t")
                    val n = "7${sep}6"
                    cases += Case("$l mmol/L trend $t", status(valueText(n, mmol), d), title(t, n, mmol), null, "VALUE 137 t=$t")
                }
                for ((name, limit, unit) in PHRASES.map { (n, lim) -> Triple(n, lim, if (n.contains("MMOL")) mmol else mg) }) {
                    val state = if (name.contains("ABOVE")) "HIGH" else "LOW"
                    s(name)?.let { cases += Case("$l $name", status(it), it, null, "$state $limit") }
                    s(name + "_NU")?.let { cases += Case("$l ${name}_NU", status(it), null, null, "$state $limit") }
                    s(name + "_NO_LINE_BREAK")?.let { f ->
                        runCatching { String.format(f, unit) }.getOrNull()?.let {
                            cases += Case("$l ${name}_NO_LINE_BREAK", status(it), null, null, "$state $limit")
                        }
                    }
                }
                s("BC_LABEL_SG_EMPTY_VALUE_WITH_UNITS")?.let { f ->
                    runCatching { String.format(f, mg) }.getOrNull()?.let { cases += Case("$l no value", status(it), it, null, "NO_VALUE") }
                }
                s("BC_STATUS_UPDATING")?.let { cases += Case("$l updating", status(null, updating = true), it, null, "UPDATING") }
                s("BC_STATUS_RECONNECTING_TO_PUMP")?.let {
                    cases += Case("$l reconnecting", status(null, reconnecting = true), it, null, "RECONNECTING")
                }
                s("BC_STATUS_NO_SENSOR_SIGNAL")?.let { cases += Case("$l message", status(null, message = it), it, null, "MESSAGE $it") }
                // must refuse
                cases += Case("$l 999 mg/dL", status(valueText("999", mg)), null, null, REFUSED)
                cases += Case("$l 30 mmol/L", status(valueText("30", mmol)), null, null, REFUSED)
                cases += Case("$l unknown unit", status("137 xyz"), null, null, REFUSED)
                cases += Case("$l words", status("Lorem ipsum"), null, null, REFUSED)
                cases += Case("$l title disagrees", status(valueText("137", mg)), " 150 $mg", null, REFUSED)
                cases += Case("$l 137.5 mg/dL", status(valueText("137${sep}5", mg)), null, null, REFUSED)
            }
            // the text path: the layout gone (MiniMed changed it)
            val ai = s("BC_LABEL_ACTIVE_INSULIN") ?: ""
            cases += Case("$l text ↑", null, "↑ 168 $mg", "$ai $iobText", "VALUE 168 t=1")
            cases += Case("$l text steady", null, " 137 $mg", "$ai $iobText", "VALUE 137 t=0")
            cases += Case("$l text mmol", null, " 7${sep}6 $mmol", "$ai $iobText", "VALUE 137 t=0")
            s("BC_STATUS_ABOVE_400_MG_DL")?.let { cases += Case("$l text high", null, it, null, "HIGH 400") }
            cases += Case("$l text words", null, "MiniMed™ Mobile", null, REFUSED)
        }
        var pass = 0
        val failed = ArrayList<String>()
        for ((i, c) in cases.withIndex()) {
            val got =
                try {
                    val root = c.rv?.apply(context, FrameLayout(context))
                    val snap =
                        MiniMedSnapshot(
                            ongoing = true,
                            channel = MiniMedVocabulary.STATUS_CHANNEL,
                            postTime = Instant.EPOCH,
                            title = c.title,
                            text = c.text,
                            views = root?.let { MiniMedExtractor.views(it, v) },
                        )
                    describe(MiniMedRead.decide(snap, v.words))
                } catch (e: Exception) {
                    "CRASH ${e.javaClass.simpleName}"
                }
            if (got == c.expect) pass++ else failed += c.name
            progress(i + 1, cases.size)
        }
        val check =
            when {
                failed.isNotEmpty() || cases.isEmpty() -> MiniMedCheck.Failed
                reduced -> MiniMedCheck.Reduced
                else -> MiniMedCheck.Passed
            }
        return MiniMedCheckResult(check, pass, cases.size, failed)
    }

    private fun describe(p: MiniMedPost): String =
        when (p.state) {
            MiniMedState.Value -> "VALUE ${p.mgdl} t=${p.arrows}"
            MiniMedState.High -> "HIGH ${p.mgdl}"
            MiniMedState.Low -> "LOW ${p.mgdl}"
            MiniMedState.Message -> "MESSAGE ${p.message}"
            MiniMedState.NotRecognised -> REFUSED
            MiniMedState.NoValue -> "NO_VALUE"
            MiniMedState.Updating -> "UPDATING"
            MiniMedState.Reconnecting -> "RECONNECTING"
            MiniMedState.Ignored -> "IGNORED"
        }

    private companion object {
        const val REFUSED = "NOT_RECOGNISED"

        val PHRASES =
            listOf(
                "BC_STATUS_ABOVE_400_MG_DL" to 400,
                "BC_STATUS_ABOVE_22_2_MMOL_L" to 400,
                "BC_STATUS_BELOW_40_MG_DL" to 40,
                "BC_STATUS_BELOW_50_MG_DL" to 50,
                "BC_STATUS_BELOW_2_2_MMOL_L" to 40,
                "BC_STATUS_BELOW_2_8_MMOL_L" to 50,
            )
    }
}
