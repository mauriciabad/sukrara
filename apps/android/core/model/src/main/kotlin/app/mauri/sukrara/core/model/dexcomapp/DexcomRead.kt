// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.dexcomapp

import app.mauri.sukrara.core.model.GlucoseRange
import app.mauri.sukrara.core.model.GlucoseUnit
import java.util.Locale
import kotlin.math.floor

/** What one post of a Dexcom app says (contracts/sources/dexcom-app/notification.json). */
enum class DexcomState {
    /** A glucose as a number. */
    Value,

    /** *HIGH*: above what the app shows as a number. */
    High,

    /** *LOW*: below it. */
    Low,

    /** The glucose's place without a glucose. */
    NoValue,

    /** Something stands in the glucose's place that Sukrara can't be sure of: refused, never guessed. */
    NotRecognised,

    /** Not the notification with the glucose. */
    Ignored,
    ;

    /** It has a glucose. */
    val glucose: Boolean get() = this == Value || this == High || this == Low
}

/** What of a post was refused. */
enum class DexcomRefusal(
    val id: String,
) {
    Value("value"),
    Unit("unit"),
    Range("range"),
    LayoutsDisagree("layoutsDisagree"),
}

/** Something for the report; the reading still counts. */
enum class DexcomNote(
    val id: String,
) {
    Arrow("arrow"),
    UnknownStatus("unknownStatus"),
}

/** One view as the post shows it: visible up to the root ([shown]), its [text], or its picture by name ([OTHER], null = none). */
data class DexcomView(
    val shown: Boolean,
    val text: String? = null,
    val drawable: String? = null,
) {
    companion object {
        /** A picture that is none of the view's own. */
        const val OTHER = "other"
    }
}

/**
 * One post as the extractor read it: the views of its small and its big layout by the app's names (null = it has none).
 * [postTime] in epoch s. Whether it is ongoing, its channel and whether it has a title are for the diagnostic line alone: they
 * have changed between versions, so they decide nothing.
 */
data class DexcomPost(
    val postTime: Long,
    val collapsed: Map<String, DexcomView>?,
    val expanded: Map<String, DexcomView>?,
    val ongoing: Boolean = true,
    val channel: String? = null,
    val titled: Boolean = false,
    /** A fingerprint of the graph's picture, for the diagnostic log alone ([DexcomBursts]); null = none. */
    val graph: Int? = null,
)

/**
 * The app's own words, from the installed app in every language it has, each through [norm]. [clashes] = the words that
 * mean two things, [missing] = the names without a text in some language: with either the self-check fails.
 */
data class DexcomWords(
    val high: Set<String>,
    val low: Set<String>,
    val empty: Set<String>,
    val mgdl: Set<String>,
    val mmol: Set<String>,
    val reasons: Map<String, DexcomReason>,
    val clashes: Set<String> = emptySet(),
    val missing: Set<String> = emptySet(),
) {
    companion object {
        /** From [languages]: each language's texts by string name. */
        fun of(
            names: DexcomStrings,
            languages: List<Map<String, String>>,
        ): DexcomWords {
            fun words(of: List<String>) =
                languages
                    .flatMap { l -> of.mapNotNull { l[it] } }
                    .map(::norm)
                    .filter { it.isNotEmpty() }
                    .toSet()
            val reasons = names.reasons.mapValues { (_, of) -> words(of) }
            val meanings = listOf(words(names.high), words(names.low), words(names.empty)) + reasons.values
            val needed = names.high + names.low + names.empty + names.mgdl + names.mmol
            return DexcomWords(
                high = words(names.high),
                low = words(names.low),
                empty = words(names.empty),
                mgdl = words(names.mgdl),
                mmol = words(names.mmol),
                reasons = reasons.flatMap { (kind, said) -> said.map { it to kind } }.toMap(),
                clashes = twice(meanings) + twice(listOf(words(names.mgdl), words(names.mmol))),
                missing =
                    if (languages.isEmpty()) {
                        needed.toSet()
                    } else {
                        needed.filter { n -> languages.any { norm(it[n].orEmpty()).isEmpty() } }.toSet()
                    },
            )
        }

        private fun twice(sets: List<Set<String>>): Set<String> =
            sets
                .flatten()
                .groupingBy { it }
                .eachCount()
                .filterValues { it > 1 }
                .keys

        /**
         * THE normalisation (notification.json `norm`): format characters (Dexcom's word joiner, direction marks) and
         * variation selectors go, every kind of space is one space, runs of them are one, trimmed, lower case.
         */
        fun norm(s: String): String =
            s
                .filterNot { it.category == CharCategory.FORMAT || it in '\uFE00'..'\uFE0F' }
                .map { if (it.isWhitespace()) ' ' else it }
                .joinToString("")
                .replace(SPACES, " ")
                .trim()
                .lowercase(Locale.ROOT)

        private val SPACES = Regex(" +")
    }
}

/**
 * What [DexcomRead.decide] makes of one post: [mgdl] (HI / LO as every source stores them for High / Low), [unit] as shown,
 * [arrow] its trend's band, −3…3 (null = none), [reason] why there is no glucose, [why] it was refused, [note] for the report.
 */
data class DexcomReading(
    val state: DexcomState,
    val mgdl: Int? = null,
    val unit: GlucoseUnit? = null,
    val arrow: Int? = null,
    val reason: DexcomReason? = null,
    val why: DexcomRefusal? = null,
    val note: DexcomNote? = null,
)

/**
 * THE reader of a Dexcom app's notification (notification.json's rules, docs/56). A person acts on this number, so what isn't
 * certain is refused and the last reading just gets older: the number only from the glucose's own view and the unit only
 * from the unit's, both showing, in the form that unit has; the two layouts say the same; a known reason beside a number
 * wins, because the app may leave the last number up. An arrow Sukrara doesn't know takes away the trend, not the glucose.
 */
object DexcomRead {
    private val MGDL = 40.0..400.0
    private val MMOL = 2.2..22.2

    /** The decimal marks: the point, the comma and the Arabic one. */
    private val MARKS = setOf('.'.code, ','.code, 0x066B)

    fun decide(
        post: DexcomPost,
        layout: DexcomLayout,
        words: DexcomWords,
    ): DexcomReading {
        val reads = listOfNotNull(post.collapsed, post.expanded).filter { layout.value in it }.map { one(it, layout, words) }
        val a = reads.firstOrNull() ?: return DexcomReading(DexcomState.Ignored)
        val b = reads.getOrNull(1) ?: return a
        if (a.state != b.state || a.mgdl != b.mgdl || a.unit != b.unit) {
            // the small one has no room for the reason: the big one says it
            return reads.firstOrNull { it.state == DexcomState.NoValue && it.reason != null }
                ?: DexcomReading(DexcomState.NotRecognised, why = DexcomRefusal.LayoutsDisagree)
        }
        if (a.arrow != b.arrow) {
            if (a.arrow != null && b.arrow != null) return a.copy(arrow = null, note = DexcomNote.Arrow)
            return if (a.arrow != null) a else b
        }
        return if (a.reason != null || b.reason == null) a else b
    }

    /** One layout that has the glucose's view. */
    private fun one(
        views: Map<String, DexcomView>,
        layout: DexcomLayout,
        words: DexcomWords,
    ): DexcomReading {
        fun said(name: String) = DexcomWords.norm(views[name]?.takeIf { it.shown }?.text.orEmpty())
        var reason: DexcomReason? = null
        var note: DexcomNote? = null
        for (text in layout.status.map(::said).filter { it.isNotEmpty() }) {
            reason = words.reasons[text]
            note = if (reason == null) DexcomNote.UnknownStatus else null
        }
        if (reason != null) return DexcomReading(DexcomState.NoValue, reason = reason)
        val text = said(layout.value)
        if (text.isEmpty() || text in words.empty) return DexcomReading(DexcomState.NoValue, note = note)
        if (text in words.high) return DexcomReading(DexcomState.High, GlucoseRange.HI, note = note)
        if (text in words.low) return DexcomReading(DexcomState.Low, GlucoseRange.LO, note = note)
        val (n, decimals) = number(text) ?: return refused(DexcomRefusal.Value)
        val unit =
            when (said(layout.unit)) {
                in words.mgdl -> GlucoseUnit.MGDL
                in words.mmol -> GlucoseUnit.MMOL
                else -> return refused(DexcomRefusal.Unit)
            }
        val mgdl = mgdl(n, decimals, unit) ?: return refused(DexcomRefusal.Range)
        // exactly one picture showing, one of that view's own; else the reading has no trend
        val pictures = layout.arrows.mapNotNull { (view, own) -> views[view]?.takeIf { it.shown }?.drawable?.let { own[it] to it } }
        val arrow = pictures.singleOrNull()?.first
        if (pictures.isNotEmpty() && arrow == null) note = DexcomNote.Arrow
        return DexcomReading(DexcomState.Value, mgdl, unit, arrow, note = note)
    }

    private fun refused(why: DexcomRefusal) = DexcomReading(DexcomState.NotRecognised, why = why)

    /** A plain number in any script's digits with one decimal mark at most, and its decimals; null = anything else. */
    private fun number(s: String): Pair<Double, Int>? {
        val out = StringBuilder()
        var mark = -1
        // by code point: some scripts' digits are two chars
        for (c in s.codePoints().toArray()) {
            when {
                Character.isDigit(c) -> {
                    out.append(Character.digit(c, 10))
                }

                c in MARKS && out.isNotEmpty() && mark < 0 -> {
                    mark = out.length
                    out.append('.')
                }

                else -> {
                    return null
                }
            }
        }
        if (out.isEmpty() || out.endsWith(".")) return null
        return out.toString().toDouble() to if (mark < 0) 0 else out.length - mark - 1
    }

    /** mg/dL from what is shown, only in the form that unit has: whole mg/dL, mmol/L with one decimal. */
    private fun mgdl(
        value: Double,
        decimals: Int,
        unit: GlucoseUnit,
    ): Int? =
        when (unit) {
            GlucoseUnit.MGDL -> value.takeIf { decimals == 0 && it in MGDL }?.toInt()
            GlucoseUnit.MMOL -> value.takeIf { decimals == 1 && it in MMOL }?.let { floor(it * GlucoseUnit.MGDL_PER_MMOL + 0.5).toInt() }
        }
}
