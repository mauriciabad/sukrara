// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.minimed

import app.mauri.sukrara.core.model.pump.AlarmKind

/**
 * What one of MiniMed Mobile's alerting posts is (contracts/sources/minimed/alerts.json, #288): [Alarm] = a pump alert
 * whose title is one of MiniMed's alert titles for an alarm kind; [Glucose] = a glucose alert or a low suspend's message
 * (Sukrara rings its own, never a pump alarm); [NotRecognised] = MiniMed's alert layout with a title Sukrara doesn't
 * know (a generic pump alarm, never a guess at its kind); [NotAlert] = not the alert layout (CareLink's, updates, logs).
 */
enum class MiniMedAlertState { Alarm, Glucose, NotRecognised, NotAlert }

/** [MiniMedAlerts.decide]'s answer: the [kind] for an alarm ([AlarmKind.Other] when not recognised) and its [title]. */
data class MiniMedAlert(
    val state: MiniMedAlertState,
    val kind: AlarmKind? = null,
    val title: String? = null,
)

/**
 * MiniMed's alert titles as the reader gets them (alerts.json `vocabulary`): every language's texts normalised ([titles]:
 * text → kind id; [formats]: the text before a value that ends the title, `Low SG %s` → `low sg`).
 */
data class MiniMedAlertWords(
    val titles: Map<String, String> = emptyMap(),
    val formats: Map<String, String> = emptyMap(),
)

/**
 * THE MiniMed alert reader (alerts.json's rule; docs/49 "Its other notifications"): a post that isn't ongoing, with
 * MiniMed's alert layout (`alarm_alert_notification_big`: its [HEADER] view, looked up by name in the installed app), is
 * a pump alert; its header's text, normalised, matched exactly against MiniMed's own titles ([NAMES], loaded from the
 * installed app in every language it carries). Nothing here is a table of MiniMed's texts: only which of its resources
 * is which alarm kind.
 */
object MiniMedAlerts {
    /** The alert layout's text views (MiniMed's resource names). */
    const val HEADER = "notification_header"

    val VIEWS =
        listOf(
            HEADER,
            "notification_detail",
            "notification_time",
            "notification_sg_value",
            "notification_sg_units",
        )

    /** A glucose alert or a low suspend's message: not a pump alarm (alerts.json `names` value "glucose"). */
    const val GLUCOSE = "glucose"

    /**
     * MiniMed's string resources whose text is an alert title → the alarm kind id ([AlarmKind]) or [GLUCOSE]; the
     * meanings from the 780G / 770G system user guides' alarm tables (alerts.json `names`).
     */
    val NAMES: Map<String, String> =
        mapOf(
            "BC_SID_INSULIN_FLOW_BLOCKED" to "occlusion",
            "BC_TITLE_RESERVOIR_ESTIMATE_AT_0U" to "insulin_empty",
            "BC_SID_NO_RESERVOIR_DETECTED" to "insulin_empty",
            "BC_SID_LOW_RESERVOIR_TEXT" to "insulin_low",
            "BC_SID_CRITICAL_PUMP_ERROR" to "delivery_stopped",
            "BC_SID_PUMP_ERROR" to "delivery_stopped",
            "BC_SID_PUMP_RESTARTED" to "delivery_stopped",
            "BC_SID_DELIVERY_LIMIT_EXCEEDED" to "delivery_stopped",
            "BC_SID_AUTO_SUSPEND" to "delivery_stopped",
            "BC_SID_POWER_ERROR_DETECTED" to "delivery_stopped",
            "BC_SID_MANAGE_SETTINGS_ERROR" to "delivery_stopped",
            "BC_SID_REWIND_REQUIRED" to "delivery_stopped",
            "BC_SID_INSERT_BATTERY" to "battery_empty",
            "BC_SID_REPLACE_BATTERY_NOW" to "battery_empty",
            "BC_SID_BATTERY_FAILED" to "battery_empty",
            "BC_SID_LOW_BATTERY_PUMP" to "battery_low",
            "BC_SID_REPLACE_BATTERY" to "battery_low",
            "BC_SID_SMART_GUARD_EXIT" to "automation_exit",
            "BC_SID_AUTO_MODE_EXIT" to "automation_exit",
            "BC_SID_ENTER_BG_NOW" to "bg_required",
            "BC_SID_CL_BG_REQUIRED" to "bg_required",
            "BC_SID_CALIBRATE_NOW" to "bg_required",
            "BC_SID_CAL_REQUIRED_FOR_AUTO_MODE" to "bg_required",
            "BC_SID_LOST_SENSOR_SIGNAL" to "sensor_signal",
            "BC_SID_SENSOR_SIGNAL_NOT_FOUND" to "sensor_signal",
            "BC_SID_POSSIBLE_SIGNAL_INTERFERENCE" to "sensor_signal",
            "BC_SID_ALERT_BEFORE_HIGH" to GLUCOSE,
            "BC_SID_ALERT_BEFORE_LOW" to GLUCOSE,
            "BC_TITLE_ALERT_ON_HIGH" to GLUCOSE,
            "BC_TITLE_ALERT_ON_LOW" to GLUCOSE,
            "BC_TITLE_LOW_SG" to GLUCOSE,
            "BC_SID_HIGH_SG" to GLUCOSE,
            "BC_SID_RISE_ALERT" to GLUCOSE,
            "BC_SID_SUSPEND_BEFORE_LOW" to GLUCOSE,
            "BC_SID_SUSPEND_ON_LOW" to GLUCOSE,
            "BC_SID_BASAL_DELIVERY_RESUMED" to GLUCOSE,
        )

    private val PLACEHOLDER = Regex("%(?:1\\$)?s")

    /** A format's value after its text: a number and at most one word (its unit). */
    private val VALUE_SUFFIX = Regex("^(.*?) [0-9]+(?:[.,][0-9]+)?(?: [^ ]+)?$")

    /** [MiniMedVocabulary.norm], with a no-break space as a space (MiniMed writes `0 U` with one). */
    fun norm(s: CharSequence): String = MiniMedVocabulary.norm(s.toString().replace('\u00A0', ' '))

    /**
     * Every language's texts of [NAMES] (each map: name → text) → the reader's words. A title that ends in its value's
     * placeholder is a format; a placeholder anywhere else is left out; a text two kinds share is dropped (never a guess).
     */
    fun words(languages: Iterable<Map<String, String>>): MiniMedAlertWords {
        val titles = HashMap<String, String>()
        val formats = HashMap<String, String>()
        val clash = HashSet<String>()
        for (words in languages) {
            for ((name, text) in words) {
                val kind = NAMES[name] ?: continue
                val found = PLACEHOLDER.findAll(text).toList()
                val (into, key) =
                    when {
                        found.isEmpty() -> {
                            titles to norm(text)
                        }

                        found.size == 1 && text.substring(found[0].range.last + 1).isBlank() -> {
                            formats to
                                norm(text.substring(0, found[0].range.first))
                        }

                        else -> {
                            continue
                        }
                    }
                if ((into[key] ?: kind) != kind) clash += key
                into[key] = kind
            }
        }
        for (c in clash) {
            titles.remove(c)
            formats.remove(c)
        }
        return MiniMedAlertWords(titles, formats)
    }

    fun decide(
        snap: MiniMedSnapshot,
        w: MiniMedAlertWords,
    ): MiniMedAlert {
        if (snap.ongoing) return MiniMedAlert(MiniMedAlertState.NotAlert)
        val header = snap.views?.get(HEADER) ?: return MiniMedAlert(MiniMedAlertState.NotAlert)
        val title = header.text?.takeIf { it.isNotBlank() }
        val kind =
            title?.let { t ->
                val n = norm(t)
                w.titles[n] ?: VALUE_SUFFIX.matchEntire(n)?.let { w.formats[it.groupValues[1]] }
            }
        return when {
            kind == GLUCOSE -> MiniMedAlert(MiniMedAlertState.Glucose, title = title)
            kind != null -> MiniMedAlert(MiniMedAlertState.Alarm, AlarmKind.of(kind) ?: AlarmKind.Other, title)
            else -> MiniMedAlert(MiniMedAlertState.NotRecognised, AlarmKind.Other, title)
        }
    }
}
