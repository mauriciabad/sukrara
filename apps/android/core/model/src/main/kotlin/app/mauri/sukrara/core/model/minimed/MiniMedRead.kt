// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.minimed

import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.platform.Instant
import kotlin.math.floor

/**
 * What one post of MiniMed Mobile's ongoing status notification says (contracts/sources/minimed/notification.json).
 * [Value]: a glucose; [High] / [Low]: MiniMed's *Above 400* / *Below 40 (50)* phrases; [NoValue]: `---`; [Updating];
 * [Reconnecting]: the pump is out of range of the phone; [Message]: a sensor or pump message in place of the value;
 * [NotRecognised]: something Sukrara can't place (never a guess); [Ignored]: not the status notification.
 */
enum class MiniMedState {
    Value,
    High,
    Low,
    NoValue,
    Updating,
    Reconnecting,
    Message,
    NotRecognised,
    Ignored,
    ;

    /** A post that carries glucose (a value or a high / low phrase). */
    val glucose: Boolean get() = this == Value || this == High || this == Low
}

/** What MiniMed's message in place of the value is about (notification.json `vocabulary.messages`). */
enum class MiniMedMessageKind(
    val id: String,
) {
    WarmUp("warmUp"),
    NoSignal("noSignal"),
    Calibration("calibration"),
    Suspended("suspended"),
    ;

    companion object {
        fun of(id: String?): MiniMedMessageKind? = entries.firstOrNull { it.id == id }
    }
}

/** Which part of the notification decided: MiniMed's layout by view id, or (the layout gone) its title and text. */
enum class MiniMedVia { Layout, Text }

/**
 * One view of MiniMed's status layout as the extractor found it: [shown] = visible up to the layout's root; [text] for a
 * text view; [drawable] = the name of MiniMed's arrow picture it matched (null = none matched).
 */
data class MiniMedView(
    val shown: Boolean,
    val text: String? = null,
    val drawable: String? = null,
)

/**
 * One post as the extractor read it: [views] by MiniMed's view id ([MiniMedVocabulary.VIEWS], [MiniMedAlerts.VIEWS]; a
 * missing key = the layout has no such view), null = the notification has no custom layout. [texts] = every text the
 * post shows (each text view of its layout by MiniMed's id name, and its big text), only for the diagnostic line of a
 * post Sukrara doesn't recognise ([MiniMedDiagnostic]). [pictures] = the pictures it shows of the pump's state, by view id
 * ([MiniMedPicture.VIEWS]).
 */
data class MiniMedSnapshot(
    val ongoing: Boolean,
    val channel: String?,
    val postTime: Instant,
    val title: String?,
    val text: String?,
    val views: Map<String, MiniMedView>?,
    val texts: Map<String, String> = emptyMap(),
    val pictures: Map<String, MiniMedPicture> = emptyMap(),
)

/**
 * MiniMed's own words, from the installed app in every language it carries (the loader), each through [norm]: its unit
 * words, the high / low phrases (→ the limit in mg/dL), its arrow pictures (name → arrows, + up, − down), its sensor
 * messages (→ their kind) and its alert titles ([alerts], #288). Nothing here is a table of MiniMed's texts.
 */
data class MiniMedVocabulary(
    val mgdl: Set<String>,
    val mmol: Set<String>,
    val high: Map<String, Int>,
    val low: Map<String, Int>,
    val arrows: Map<String, Int>,
    val messages: Map<String, MiniMedMessageKind>,
    val alerts: MiniMedAlertWords = MiniMedAlertWords(),
) {
    companion object {
        /** The status layout's views the reader looks at (MiniMed's resource names). */
        val VIEWS =
            listOf(
                "sg",
                "sg_value",
                "sg_trend",
                "updating",
                "reconnecting_to_pump",
                "message",
                "message_icon",
                "message_active_insulin_value",
                "auto_mode_shield",
                "plgm_state",
            )

        /** The status notification's channel id starts with this (MiniMed's). */
        const val STATUS_CHANNEL = "STATUS_CHANNEL_ID"

        /** The arrow drawables' names: `sg_rate_{1_arrow,2_arrows,3_arrows}_{up,down}_{black,white}` → arrows. */
        val ARROWS: Map<String, Int> =
            buildMap {
                for (n in 1..3) {
                    for ((dir, sign) in listOf("up" to 1, "down" to -1)) {
                        for (tone in listOf("black", "white")) {
                            put("sg_rate_${n}_${if (n == 1) "arrow" else "arrows"}_${dir}_$tone", n * sign)
                        }
                    }
                }
            }

        private val SPACES = Regex("[ \\t\\n\\r\\u000B\\u000C]+")

        /** THE normalisation: … and ... as one '.', any whitespace run as one space, trimmed, lower case. */
        fun norm(s: CharSequence): String =
            s
                .toString()
                .replace("…", ".")
                .replace("...", ".")
                .replace(SPACES, " ")
                .trim()
                .lowercase()
    }
}

/**
 * What [MiniMedRead.decide] makes of one post: [mgdl] for [MiniMedState.Value] (the limit for High / Low), [unit] the
 * unit MiniMed shows, [arrows] (−3…3), [iob] active insulin (null while MiniMed shows none), [smartGuard] (the shield
 * shown; null on the text path), [message] in MiniMed's own words and its [messageKind].
 */
data class MiniMedPost(
    val state: MiniMedState,
    val mgdl: Int? = null,
    val unit: GlucoseUnit? = null,
    val arrows: Int? = null,
    val iob: Double? = null,
    val smartGuard: Boolean? = null,
    val message: String? = null,
    val messageKind: MiniMedMessageKind? = null,
    val via: MiniMedVia? = null,
)

/**
 * THE MiniMed notification reader (notification.json's rule, docs/49 "A reader for every language, unit and update"):
 * MiniMed's layout by view id first (language-free), its own words for units and high / low, its arrow pictures by
 * shape; the title and text only when the layout lacks `sg_value`. Anything it can't place is
 * [MiniMedState.NotRecognised]: a value out of MiniMed's range, an unknown unit or arrow, a title that disagrees.
 */
object MiniMedRead {
    private val NUMBER = Regex("([0-9]{1,3}(?:[.,][0-9]{1,3})?)")
    private val VALUE = Regex("^([0-9]{1,3}(?:[.,][0-9]{1,2})?) ?(.*)$")
    private val TITLE = Regex("^[ \\t]*([↑↓⇈⇊]*)[ \\t]*([0-9]{1,3}(?:[.,][0-9]{1,2})?)[ \\t]*(.*?)[ \\t]*$")
    private val TITLE_ARROWS = mapOf('↑' to 1, '↓' to -1, '⇈' to 2, '⇊' to -2)
    private val DIGIT = Regex("[0-9]")

    /** MiniMed's display range: 40–400 mg/dL, 2.2–22.2 mmol/L. */
    private const val MGDL_MIN = 40.0
    private const val MGDL_MAX = 400.0
    private const val MMOL_MIN = 2.2
    private const val MMOL_MAX = 22.2

    /** Under this a number without a unit word is mmol/L. */
    private const val MMOL_BELOW = 35.0

    fun decide(
        snap: MiniMedSnapshot,
        v: MiniMedVocabulary,
    ): MiniMedPost {
        if (!snap.ongoing) return MiniMedPost(MiniMedState.Ignored)
        val views = snap.views
        if (views != null && views["sg_value"] != null) return layout(snap, views, v)
        if ((snap.channel ?: "").startsWith(MiniMedVocabulary.STATUS_CHANNEL)) return text(snap, v)
        return MiniMedPost(MiniMedState.Ignored)
    }

    private fun layout(
        snap: MiniMedSnapshot,
        views: Map<String, MiniMedView>,
        v: MiniMedVocabulary,
    ): MiniMedPost {
        fun shown(name: String) = views[name]?.shown == true
        val iob = views["message_active_insulin_value"]?.text?.let(::number)
        val base = MiniMedPost(MiniMedState.NotRecognised, iob = iob, smartGuard = shown("auto_mode_shield"), via = MiniMedVia.Layout)
        if (shown("reconnecting_to_pump")) return base.copy(state = MiniMedState.Reconnecting)
        if (shown("updating")) return base.copy(state = MiniMedState.Updating)
        if (!shown("sg")) {
            val msg = views["message"]?.text
            return if (shown("message") && !msg.isNullOrBlank()) {
                base.copy(state = MiniMedState.Message, message = msg, messageKind = v.messages[MiniMedVocabulary.norm(msg)])
            } else {
                base
            }
        }
        val raw = MiniMedVocabulary.norm(views.getValue("sg_value").text ?: "")
        v.high[raw]?.let { return base.copy(state = MiniMedState.High, mgdl = it) }
        v.low[raw]?.let { return base.copy(state = MiniMedState.Low, mgdl = it) }
        val m =
            VALUE.matchEntire(raw)
                ?: return if (!DIGIT.containsMatchIn(raw) && raw.contains("--")) base.copy(state = MiniMedState.NoValue) else base
        val shownNumber = m.groupValues[1]
        val unit = unitOf(m.groupValues[2], shownNumber, v) ?: return base
        val mgdl = toMgdl(shownNumber.replace(',', '.').toDouble(), unit) ?: return base
        var arrows = 0
        if (shown("sg_trend")) arrows = v.arrows[views.getValue("sg_trend").drawable] ?: return base
        val t = NUMBER.find(snap.title ?: "")
        if (t != null && t.groupValues[1].replace(',', '.') != shownNumber.replace(',', '.')) return base
        return base.copy(state = MiniMedState.Value, mgdl = mgdl, unit = unit, arrows = arrows)
    }

    private fun text(
        snap: MiniMedSnapshot,
        v: MiniMedVocabulary,
    ): MiniMedPost {
        val iob =
            NUMBER
                .findAll(snap.text ?: "")
                .lastOrNull()
                ?.groupValues
                ?.get(1)
                ?.replace(',', '.')
                ?.toDouble()
        val base = MiniMedPost(MiniMedState.NotRecognised, iob = iob, via = MiniMedVia.Text)
        val title = snap.title ?: return base
        val nt = MiniMedVocabulary.norm(title)
        v.high[nt]?.let { return base.copy(state = MiniMedState.High, mgdl = it) }
        v.low[nt]?.let { return base.copy(state = MiniMedState.Low, mgdl = it) }
        val m = TITLE.matchEntire(title) ?: return base
        val unit = unitOf(m.groupValues[3], m.groupValues[2], v) ?: return base
        val mgdl = toMgdl(m.groupValues[2].replace(',', '.').toDouble(), unit) ?: return base
        val arrows = m.groupValues[1].sumOf { TITLE_ARROWS[it] ?: 0 }
        return base.copy(state = MiniMedState.Value, mgdl = mgdl, unit = unit, arrows = arrows)
    }

    /** The unit from MiniMed's unit words; with none shown, a decimal or a number under 35 is mmol/L. */
    private fun unitOf(
        word: String,
        shown: String,
        v: MiniMedVocabulary,
    ): GlucoseUnit? {
        val w = MiniMedVocabulary.norm(word)
        return when {
            w in v.mgdl -> GlucoseUnit.MGDL
            w in v.mmol -> GlucoseUnit.MMOL
            w.isEmpty() -> if ('.' in shown || ',' in shown || shown.toDouble() < MMOL_BELOW) GlucoseUnit.MMOL else GlucoseUnit.MGDL
            else -> null
        }
    }

    private fun toMgdl(
        value: Double,
        unit: GlucoseUnit,
    ): Int? =
        if (unit == GlucoseUnit.MGDL) {
            value.takeIf { it in MGDL_MIN..MGDL_MAX && it == floor(it) }?.toInt()
        } else {
            value.takeIf { it in MMOL_MIN..MMOL_MAX }?.let { floor(it * GlucoseUnit.MGDL_PER_MMOL + 0.5).toInt() }
        }

    private fun number(s: String): Double? =
        NUMBER
            .find(s)
            ?.groupValues
            ?.get(1)
            ?.replace(',', '.')
            ?.toDoubleOrNull()
}
