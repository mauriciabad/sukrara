// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.minimed

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import java.util.Locale
import kotlin.math.roundToInt

/**
 * MiniMed's own words and pictures, read from the installed MiniMed app in every language it carries: the view ids
 * of its status layout, its unit words, its "Above 400 mg/dL" / "Below 40 mg/dL" phrases and its arrow drawables.
 * Nothing here is a table of MiniMed's texts: a language or a wording the app adds is picked up from the app itself.
 */
class MiniMedVocabulary private constructor(
    val pkg: String,
    val versionCode: Long,
    val res: Resources,
    val ids: Map<String, Int>,
    val mgdlUnits: Set<String>,
    val mmolUnits: Set<String>,
    val high: Map<String, Int>,
    val low: Map<String, Int>,
    val arrows: Map<String, BooleanArray>,
    val translated: List<String>,
) {
    fun id(name: String) = ids[name] ?: 0

    companion object {
        val VIEWS = listOf(
            "sg", "sg_value", "sg_trend", "updating", "reconnecting_to_pump", "message", "message_icon",
            "message_active_insulin_value", "auto_mode_shield", "plgm_state",
        )

        // phrase resource → the limit it stands for, in mg/dL (MiniMed shows 40–400 mg/dL, 2.2–22.2 mmol/L)
        private val HIGH = mapOf("BC_STATUS_ABOVE_400_MG_DL" to 400, "BC_STATUS_ABOVE_22_2_MMOL_L" to 400)
        private val LOW = mapOf(
            "BC_STATUS_BELOW_40_MG_DL" to 40, "BC_STATUS_BELOW_50_MG_DL" to 50,
            "BC_STATUS_BELOW_2_2_MMOL_L" to 40, "BC_STATUS_BELOW_2_8_MMOL_L" to 50,
        )

        fun load(ctx: Context, pkg: String): MiniMedVocabulary {
            val pctx = ctx.createPackageContext(pkg, 0)
            val res = pctx.resources
            fun rid(name: String, type: String) = res.getIdentifier(name, type, pkg)
            val ids = VIEWS.associateWith { rid(it, "id") }
            val mg = HashSet<String>()
            val mmol = HashSet<String>()
            val high = HashMap<String, Int>()
            val low = HashMap<String, Int>()
            val translated = ArrayList<String>()
            val updatingDefault = rid("BC_STATUS_UPDATING", "string").takeIf { it != 0 }?.let { res.getString(it) }
            for (tag in listOf("") + pctx.assets.locales.filter { it.isNotEmpty() }) {
                val conf = Configuration(res.configuration)
                conf.setLocale(if (tag.isEmpty()) Locale.ROOT else Locale.forLanguageTag(tag))
                val lr = pctx.createConfigurationContext(conf).resources
                fun str(name: String) = rid(name, "string").takeIf { it != 0 }?.let { lr.getString(it) }
                val mgU = str("BC_UNITS_MG_PER_DL") ?: continue
                val mmolU = str("BC_UNITS_MMOL_PER_L") ?: continue
                mg += norm(mgU)
                mmol += norm(mmolU)
                if (tag.isNotEmpty() && str("BC_STATUS_UPDATING") != updatingDefault) translated += tag
                fun phrases(map: Map<String, Int>, into: HashMap<String, Int>) {
                    for ((name, limit) in map) {
                        val unit = if (name.contains("MMOL")) mmolU else mgU
                        str(name)?.let { into[norm(it)] = limit }
                        str(name + "_NU")?.let { into[norm(it)] = limit }
                        str(name + "_NO_LINE_BREAK")?.let { into[norm(String.format(it, unit))] = limit }
                    }
                }
                phrases(HIGH, high)
                phrases(LOW, low)
            }
            val arrows = HashMap<String, BooleanArray>()
            for (n in 1..3) for (dir in listOf("up", "down")) for (tone in listOf("black", "white")) {
                val name = "sg_rate_${n}_${if (n == 1) "arrow" else "arrows"}_${dir}_$tone"
                val id = rid(name, "drawable")
                if (id != 0) arrows[name] = mask(res.getDrawable(id, null))
            }
            @Suppress("DEPRECATION")
            val version = ctx.packageManager.getPackageInfo(pkg, 0).longVersionCode
            return MiniMedVocabulary(pkg, version, res, ids, mg, mmol, high, low, arrows, translated)
        }

        fun norm(s: CharSequence) = s.toString().replace('…', '.').replace("...", ".")
            .replace(Regex("\\s+"), " ").trim().lowercase(Locale.ROOT)

        const val M = 48
        fun mask(d: Drawable): BooleanArray {
            val bmp = Bitmap.createBitmap(M, M, Bitmap.Config.ARGB_8888)
            val copy = d.constantState?.newDrawable()?.mutate() ?: d
            copy.setBounds(0, 0, M, M)
            copy.draw(Canvas(bmp))
            val px = IntArray(M * M)
            bmp.getPixels(px, 0, M, 0, 0, M, M)
            return BooleanArray(M * M) { Color.alpha(px[it]) > 127 }
        }
    }
}

/** One reading of MiniMed's status notification. [mgdl] only for VALUE (and the limit for HIGH / LOW). */
data class Parsed(
    val state: State,
    val mgdl: Int? = null,
    val unit: String? = null,
    val trend: Int? = null,
    val iob: Double? = null,
    val smartGuard: Boolean? = null,
    val message: String? = null,
    val via: String = "layout",
    val problem: String? = null,
) {
    enum class State { VALUE, HIGH, LOW, NO_VALUE, UPDATING, RECONNECTING, MESSAGE, NOT_RECOGNISED }
}

/**
 * Reads the status notification. Layers, most trusted first: MiniMed's layout by view id (language-free), MiniMed's
 * own phrases and unit words, its arrow drawables by shape; the title and text only when the layout isn't there.
 * Anything it can't place is NOT_RECOGNISED, never a guess: a value out of MiniMed's range, an unknown unit, a title
 * that disagrees with the layout.
 */
object MiniMedParser {
    private val NUMBER = Regex("""(\d{1,3}(?:[.,]\d{1,3})?)""")
    private val VALUE = Regex("""^(\d{1,3}(?:[.,]\d{1,2})?)\s*(.*)$""")
    private val TITLE = Regex("""^\s*([↑↓⇈⇊]*)\s*(\d{1,3}(?:[.,]\d{1,2})?)\s*(.*?)\s*$""")
    private val RATE = Regex("""sg_rate_(\d)_arrows?_(up|down)_""")

    fun parse(root: View?, title: String?, text: String?, v: MiniMedVocabulary): Parsed {
        val valueView = root?.let { r -> v.id("sg_value").takeIf { it != 0 }?.let { r.findViewById<TextView>(it) } }
        return if (root != null && valueView != null) layout(root, title, v) else fromText(title, text, v)
    }

    private fun layout(root: View, title: String?, v: MiniMedVocabulary): Parsed {
        fun view(name: String): View? = v.id(name).takeIf { it != 0 }?.let { root.findViewById(it) }
        fun shown(name: String): Boolean {
            var x: View? = view(name) ?: return false
            while (x != null) {
                if (x.visibility != View.VISIBLE) return false
                if (x === root) return true
                x = x.parent as? View
            }
            return true
        }
        val iob = (view("message_active_insulin_value") as? TextView)?.text?.let { number(it.toString()) }
        val sg = shown("auto_mode_shield")
        val base = Parsed(Parsed.State.NOT_RECOGNISED, iob = iob, smartGuard = sg)
        if (shown("reconnecting_to_pump")) return base.copy(state = Parsed.State.RECONNECTING)
        if (shown("updating")) return base.copy(state = Parsed.State.UPDATING)
        if (!shown("sg")) {
            val msg = (view("message") as? TextView)?.text?.toString()
            return if (shown("message") && !msg.isNullOrBlank()) {
                base.copy(state = Parsed.State.MESSAGE, message = msg)
            } else {
                base.copy(problem = "no value and no message")
            }
        }
        val raw = MiniMedVocabulary.norm((view("sg_value") as TextView).text ?: "")
        v.high[raw]?.let { return base.copy(state = Parsed.State.HIGH, mgdl = it) }
        v.low[raw]?.let { return base.copy(state = Parsed.State.LOW, mgdl = it) }
        val m = VALUE.matchEntire(raw)
            ?: return if (!raw.any { it.isDigit() } && raw.contains("--")) {
                base.copy(state = Parsed.State.NO_VALUE)
            } else {
                base.copy(problem = "value text")
            }
        val shownNumber = m.groupValues[1]
        val value = shownNumber.replace(',', '.').toDouble()
        val unit = unit(m.groupValues[2], value, shownNumber, v) ?: return base.copy(problem = "unit")
        val mgdl = toMgdl(value, unit) ?: return base.copy(problem = "out of range")
        val trend = if (shown("sg_trend")) {
            val d = (view("sg_trend") as? ImageView)?.drawable ?: return base.copy(problem = "arrow without picture")
            arrow(d, v) ?: return base.copy(problem = "unknown arrow")
        } else {
            0
        }
        title?.let { t ->
            val tm = NUMBER.find(t)?.value
            if (tm != null && tm.replace(',', '.') != shownNumber.replace(',', '.')) {
                return base.copy(problem = "title and layout disagree")
            }
        }
        return base.copy(state = Parsed.State.VALUE, mgdl = mgdl, unit = unit, trend = trend)
    }

    private fun fromText(title: String?, text: String?, v: MiniMedVocabulary): Parsed {
        val iob = text?.let { t -> NUMBER.findAll(t).lastOrNull()?.value?.let { number(it) } }
        val base = Parsed(Parsed.State.NOT_RECOGNISED, iob = iob, via = "text")
        val t = title ?: return base.copy(problem = "no title")
        val nt = MiniMedVocabulary.norm(t)
        v.high[nt]?.let { return base.copy(state = Parsed.State.HIGH, mgdl = it) }
        v.low[nt]?.let { return base.copy(state = Parsed.State.LOW, mgdl = it) }
        val m = TITLE.matchEntire(t) ?: return base.copy(problem = "title")
        val value = m.groupValues[2].replace(',', '.').toDouble()
        val unit = unit(m.groupValues[3], value, m.groupValues[2], v) ?: return base.copy(problem = "unit")
        val mgdl = toMgdl(value, unit) ?: return base.copy(problem = "out of range")
        val arrows = m.groupValues[1]
        val trend = arrows.sumOf {
            when (it) {
                '↑' -> 1
                '↓' -> -1
                '⇈' -> 2
                '⇊' -> -2
                else -> 0
            }.toInt()
        }
        return base.copy(state = Parsed.State.VALUE, mgdl = mgdl, unit = unit, trend = trend)
    }

    /** The unit word from MiniMed's own strings; with none shown, the number's form decides (a decimal is mmol/L). */
    private fun unit(word: String, value: Double, shown: String, v: MiniMedVocabulary): String? {
        val w = MiniMedVocabulary.norm(word)
        return when {
            w in v.mgdlUnits -> "mg/dL"
            w in v.mmolUnits -> "mmol/L"
            w.isEmpty() -> if (shown.contains('.') || shown.contains(',') || value < 35) "mmol/L" else "mg/dL"
            else -> null
        }
    }

    private fun toMgdl(value: Double, unit: String): Int? = when (unit) {
        "mg/dL" -> value.takeIf { it in 40.0..400.0 && it == Math.floor(it) }?.toInt()
        else -> value.takeIf { it in 2.2..22.2 }?.let { (it * 18.0182).roundToInt() }
    }

    private fun arrow(d: Drawable, v: MiniMedVocabulary): Int? {
        val bits = MiniMedVocabulary.mask(d)
        val name = v.arrows.entries.firstOrNull { (_, m) -> m.indices.count { m[it] != bits[it] } == 0 }?.key
            ?: return null
        val r = RATE.find(name) ?: return null
        val n = r.groupValues[1].toInt()
        return if (r.groupValues[2] == "up") n else -n
    }

    private fun number(s: String): Double? = NUMBER.find(s)?.value?.replace(',', '.')?.toDoubleOrNull()
}
