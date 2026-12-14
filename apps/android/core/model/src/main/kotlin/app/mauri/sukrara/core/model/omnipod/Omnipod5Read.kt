// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.omnipod

import app.mauri.sukrara.core.model.pump.AlarmKind

/** What one of Omnipod 5's posts is (contracts/sources/omnipod5/reader.json, #292). */
enum class Omnipod5State {
    /** The status line: the mode and, when it shows it, active insulin. */
    Status,

    /** The status line says no Pod is active. */
    NoPod,

    /** One of the app's alarm titles: a pump alarm ([Omnipod5Reading.kind]; `other` where the title doesn't say). */
    Alarm,

    /** A glucose alert (Sukrara rings its own): never a pump alarm. */
    Glucose,

    /** One of the app's action items, reminders or service posts: not a pump alarm. */
    Info,

    /** A title Sukrara doesn't know: a generic pump alarm when it alerts ([Omnipod5Reading.kind] `other`), never a guess. */
    NotRecognised,
}

/** One of Omnipod 5's posts as the listener reads it: Android's title, text and big text, the post's time (epoch s). */
data class Omnipod5Post(
    val ongoing: Boolean,
    val channel: String?,
    val postTime: Long,
    val title: String?,
    val text: String?,
    val bigText: String? = null,
)

/**
 * [Omnipod5Read.decide]'s answer. A status: the [mode] (`automated`, `limited`, `manual`; null = a word the app's
 * resources don't have) as shown ([modeWord]), active insulin ([iob], null = not shown or not a number), the Activity
 * feature said on ([activity]); [partly] = what of the status line wasn't read (`mode`, `iob`), null = all of it. An
 * alarm: its [kind] and [title].
 */
data class Omnipod5Reading(
    val state: Omnipod5State,
    val mode: String? = null,
    val modeWord: String? = null,
    val iob: Double? = null,
    val activity: Boolean = false,
    val kind: AlarmKind? = null,
    val title: String? = null,
    val partly: String? = null,
)

/**
 * Omnipod 5's words as the reader gets them (reader.json `vocabulary`), every language's texts through [Omnipod5Read.norm]:
 * the status line's formats ([status], placeholders kept: `%1$s (iob: %2$s u)`), the mode words → their mode,
 * the Activity line, the titles → an alarm kind id, `glucose` or `info`, and per alarm title the advisory bodies that
 * make it the advisory of the same name ([advisories]: a body with a placeholder matches any value there).
 */
data class Omnipod5Words(
    val status: Set<String> = emptySet(),
    val modes: Map<String, String> = emptyMap(),
    val activity: Set<String> = emptySet(),
    val titles: Map<String, String> = emptyMap(),
    val advisories: Map<String, Set<String>> = emptyMap(),
) {
    /** Enough to read the status line: its format and every mode word in at least one language. */
    val complete: Boolean
        get() = status.isNotEmpty() && Omnipod5Read.MODES.values.all { it in modes.values }
}

/**
 * THE Omnipod 5 reader (#292; reader.json's rule, docs/53 §3.4.1, docs/50 "In Sukrara" I4). Every word comes from the
 * installed app by resource name ([NAMES], [STATUS], [MODES], [ACTIVITY], [ADVISORIES]) in every language it carries:
 * nothing here is a table of Omnipod's texts, only which resource is what. Read from Omnipod 5 4.1.0's own resources;
 * not yet seen live.
 */
object Omnipod5Read {
    /** The status line's format: `%1$s (IOB: %2$s U)`, %1$s the mode word, %2$s active insulin. */
    const val STATUS = "status_bar_notification"

    /** The mode words in the status line → the mode. */
    val MODES: Map<String, String> =
        mapOf(
            "status_bar_automated_mode" to "automated",
            "status_bar_limited_mode" to "limited",
            "status_bar_manual_mode" to "manual",
            "status_bar_no_active_pod" to "no_pod",
        )

    /** *Activity is ON*: the Activity feature (less insulin) running, when the post's text says it. */
    const val ACTIVITY = "hypo_protect_is_active"

    const val GLUCOSE = "glucose"
    const val INFO = "info"

    /**
     * The app's titles → an alarm kind ([AlarmKind] id; `other` where the title doesn't say what stops), [GLUCOSE] or
     * [INFO]; the meanings from the Omnipod 5 user guides' alarm pages (EN-US pp. 185–197, 390–394).
     */
    val NAMES: Map<String, String> =
        mapOf(
            "occlusion_alarm" to "occlusion",
            "pod_alarm" to "delivery_stopped",
            "pod_expired" to "pod_expired",
            "pod_shut_off" to "delivery_stopped",
            "nav_menu_resume_insulin" to "delivery_stopped",
            "low_reservoir" to "insulin_low",
            "low_pod_insulin_reminder_title" to "insulin_low",
            "exit_cl_title_1" to "automation_exit",
            "missed_egvs_title" to "sensor_signal",
            "cgm_missing_values" to "sensor_signal",
            "pdm_alarm" to "other",
            "data_corruption_alarm" to "other",
            "system_alarm" to "other",
            "below_threshold_title" to GLUCOSE,
            "check_bg_header" to GLUCOSE,
            "high_glucose" to GLUCOSE,
            "low_glucose" to GLUCOSE,
            "app_use_blocked_title" to INFO,
            "device_has_been_modified_title" to INFO,
            "device_not_compatible_title" to INFO,
            "do_not_disturb_needed_title" to INFO,
            "exact_alarms_needed_title" to INFO,
            "network_connection_required_title" to INFO,
            "network_connection_required_for_app_updates_title" to INFO,
            "new_update_available" to INFO,
            "update_software_title" to INFO,
            "not_enough_storage_title" to INFO,
            "os_compatibility_not_tested_header" to INFO,
            "timezone_change_attention" to INFO,
            "os_update_available" to INFO,
            "stop_battery_optimization_title" to INFO,
            "turn_bluetooth_on_title" to INFO,
            "turn_notifications_on_title" to INFO,
            "update_time_zone_title" to INFO,
            "no_pod_title" to INFO,
            "pod_expiration_title" to INFO,
            "pod_expiration_hrs_reminder_title" to INFO,
            "missed_bolus_title" to INFO,
            "bolus_bg_check_title" to INFO,
            "custom_bg_check_title" to INFO,
            "pod_bg_check_title" to INFO,
            "sensor_ending_title" to INFO,
            "cgm_communication_not_available_title" to INFO,
            "notification_initialization_string" to INFO,
            "notification_policy_access_string" to INFO,
            "system_message_notification_restorer_string" to INFO,
        )

    /**
     * Titles that are a hazard and an advisory alarm under one name (guide pp. 189, 191 vs 194, 195): the advisory's
     * body → the advisory (`other`: insulin still goes in), any other body → the title's kind, no body → `other`.
     */
    val ADVISORIES: Map<String, List<String>> =
        mapOf(
            "pod_expired" to listOf("pod_expired_text"),
            "pod_shut_off" to listOf("auto_off_text_lockscreen"),
        )

    /** Every resource name the reader loads. */
    val ALL: List<String> = (listOf(STATUS, ACTIVITY) + MODES.keys + NAMES.keys + ADVISORIES.values.flatten()).distinct()

    private val PLACEHOLDER = Regex("%(?:([0-9]+)\\$)?[sd]")
    private val SPACES = Regex("\\s+")
    private val NUMBER = Regex("^\\p{Nd}+(?:[.,\u066B]\\p{Nd}+)?$")
    private val DASHES = Regex("^[-\\u2010\\u2011\\u2013\\u2014]+$")

    /** The texts' spaces, as the app may write them: a no-break space as a space, any run as one, … as '.', trimmed. */
    fun squash(s: CharSequence): String =
        s
            .toString()
            .replace('\u00A0', ' ')
            .replace('\u202F', ' ')
            .replace("…", ".")
            .replace("...", ".")
            .replace(SPACES, " ")
            .trim()

    /** THE normalisation: [squash], lower case. */
    fun norm(s: CharSequence): String = squash(s).lowercase(java.util.Locale.ROOT)

    /**
     * Every language's texts by name (each map: name → text) → the reader's words. A title or mode word two meanings
     * share is dropped from both (never a guess); a title with a placeholder is left out.
     */
    fun words(languages: Iterable<Map<String, String>>): Omnipod5Words {
        val status = LinkedHashSet<String>()
        val modes = HashMap<String, String>()
        val activity = LinkedHashSet<String>()
        val titles = HashMap<String, String>()
        val advisories = HashMap<String, MutableSet<String>>()
        val clash = HashSet<String>()
        val modeClash = HashSet<String>()
        for (w in languages) {
            w[STATUS]?.let { f -> if (PLACEHOLDER.findAll(f).count() == 2) status += squash(f) }
            w[ACTIVITY]?.let { activity += norm(it) }
            for ((name, mode) in MODES) {
                val t = w[name]?.let(::norm)?.takeIf { it.isNotEmpty() } ?: continue
                if ((modes[t] ?: mode) != mode) modeClash += t
                modes[t] = mode
            }
            for ((name, kind) in NAMES) {
                val text = w[name] ?: continue
                if (PLACEHOLDER.containsMatchIn(text)) continue
                val t = norm(text).takeIf { it.isNotEmpty() } ?: continue
                if ((titles[t] ?: kind) != kind) clash += t
                titles[t] = kind
                ADVISORIES[name]?.forEach { body -> w[body]?.let { advisories.getOrPut(t, ::LinkedHashSet) += norm(it) } }
            }
        }
        clash.forEach {
            titles -= it
            advisories -= it
        }
        modeClash.forEach { modes -= it }
        return Omnipod5Words(status, modes, activity, titles, advisories)
    }

    /** [format] (squashed) as a pattern over a squashed text, each placeholder a group; the groups' argument numbers. */
    private fun pattern(format: String): Pair<Regex, List<Int>> {
        val sb = StringBuilder("^")
        val order = ArrayList<Int>()
        var at = 0
        for (m in PLACEHOLDER.findAll(format)) {
            sb.append(Regex.escape(format.substring(at, m.range.first)))
            sb.append("(.+?)")
            order += m.groupValues[1].toIntOrNull() ?: (order.size + 1)
            at = m.range.last + 1
        }
        sb.append(Regex.escape(format.substring(at))).append('$')
        return Regex(sb.toString()) to order
    }

    /** A body [b] (normalised) is [format] (normalised) with any value in its placeholders. */
    private fun bodyMatches(
        format: String,
        b: String,
    ): Boolean = if (PLACEHOLDER.containsMatchIn(format)) pattern(format).first.matches(b) else format == b

    /** [s] as a number (any script's digits; '.', ',' or Arabic's '٫' as the decimal point), null when it isn't one. */
    fun number(s: String): Double? {
        val t = s.trim()
        if (!NUMBER.matches(t)) return null
        val ascii =
            t
                .map { c ->
                    if (c == '.' || c == ',' ||
                        c == '\u066B'
                    ) {
                        '.'
                    } else {
                        Character.forDigit(Character.digit(c, 10), 10)
                    }
                }.joinToString("")
        return ascii.toDoubleOrNull()?.takeIf { it.isFinite() && it in 0.0..MAX_IOB }
    }

    /** Active insulin above this isn't a value the status line shows. */
    const val MAX_IOB = 100.0

    fun decide(
        p: Omnipod5Post,
        w: Omnipod5Words,
    ): Omnipod5Reading {
        val title = p.title?.let(::squash)?.takeIf { it.isNotEmpty() } ?: return notRecognised(p, null)
        val n = norm(title)
        val body = norm(p.text ?: p.bigText ?: "")
        val activity = body.isNotEmpty() && body in w.activity
        for (f in w.status) {
            val (re, order) = pattern(f)
            val m = re.matchEntire(title) ?: continue
            val modeText = m.groupValues[order.indexOf(1) + 1].trim()
            val iobText = m.groupValues[order.indexOf(2) + 1].trim()
            return status(w.modes[norm(modeText)], modeText, iobText, activity)
        }
        w.modes[n]?.let { return status(it, title, null, activity) }
        val kind = w.titles[n] ?: return notRecognised(p, title)
        return when (kind) {
            GLUCOSE -> {
                Omnipod5Reading(Omnipod5State.Glucose, title = title)
            }

            INFO -> {
                Omnipod5Reading(Omnipod5State.Info, title = title)
            }

            else -> {
                val bodies = w.advisories[n]
                val k =
                    when {
                        bodies == null -> kind
                        body.isEmpty() || bodies.any { bodyMatches(it, body) } -> "other"
                        else -> kind
                    }
                Omnipod5Reading(Omnipod5State.Alarm, kind = AlarmKind.of(k) ?: AlarmKind.Other, title = title)
            }
        }
    }

    private fun status(
        mode: String?,
        modeWord: String,
        iobText: String?,
        activity: Boolean,
    ): Omnipod5Reading {
        val iob = iobText?.let(::number)
        val partly =
            listOfNotNull(
                "mode".takeIf { mode == null },
                "iob".takeIf { iobText != null && iob == null && !DASHES.matches(iobText) },
            ).joinToString(",").ifEmpty { null }
        val state = if (mode == "no_pod") Omnipod5State.NoPod else Omnipod5State.Status
        return Omnipod5Reading(
            state,
            mode.takeIf { it != "no_pod" },
            modeWord,
            iob,
            activity && state == Omnipod5State.Status,
            partly = partly,
        )
    }

    /** A title the app's words don't have: a generic alarm when the post alerts (not ongoing), else nothing to show. */
    private fun notRecognised(
        p: Omnipod5Post,
        title: String?,
    ) = Omnipod5Reading(Omnipod5State.NotRecognised, kind = if (p.ongoing) null else AlarmKind.Other, title = title)
}

/**
 * The diagnostic log's line for a post of Omnipod 5 the reader doesn't read whole (#292): why, the app's version, the
 * channel id, the ongoing flag, the title, text and big text, every run of digits masked as `#` (never a value). Local:
 * it leaves the phone only when the person sends the report. The first real post confirms or corrects reader.json.
 */
object Omnipod5Diagnostic {
    private val DIGITS = Regex("\\p{Nd}+")
    private val BREAKS = Regex("[\\r\\n]+")

    const val MAX_TEXT = 160

    fun mask(s: String): String = DIGITS.replace(s, "#")

    private fun q(s: String?): String =
        if (s ==
            null
        ) {
            "null"
        } else {
            "\"" + mask(BREAKS.replace(s, " ⏎ ")).take(MAX_TEXT).replace("\"", "'") + "\""
        }

    fun line(
        why: String,
        version: String,
        p: Omnipod5Post,
    ): String =
        "omnipod5 post not read whole ($why): version $version, ongoing ${p.ongoing}, channel ${p.channel ?: "null"}, " +
            "title ${q(p.title)}, text ${q(p.text)}, bigText ${q(p.bigText)}"
}
