// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertReading
import app.mauri.sukrara.alerts.Firing
import app.mauri.sukrara.alerts.PumpAlertKind
import app.mauri.sukrara.alerts.Side
import app.mauri.sukrara.core.model.GlucoseRange
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.pump.AlarmKind
import app.mauri.sukrara.designsystem.alerts.AlertWords
import app.mauri.sukrara.designsystem.alerts.MuteText
import app.mauri.sukrara.graph.CardSurface
import app.mauri.sukrara.graph.Freshness
import app.mauri.sukrara.graph.GlucoseCard
import app.mauri.sukrara.graph.TrendMark
import app.mauri.sukrara.graph.stats.GlucosePoint
import app.mauri.sukrara.monitor.R
import java.util.Locale

/**
 * Why no data comes, when the app knows and it isn't an error (contracts/alerts/copy.json `why`); the alert still rings
 * on time, only its words say it.
 */
enum class NoDataWhy(
    internal val context: String,
) {
    /** LibreView is down for maintenance (docs/45). */
    Maintenance("alert_context_maintenance"),

    /** The followed person's readings are of a newer version: this app is the one to update (docs/48); *Update*. */
    UpdateThisApp("alert_context_update"),

    /** The followed person's Sukrara is the older one: they update (nothing to tap here). */
    UpdateWearer("alert_context_update_wearer"),

    /** The Dexcom app still shows the last reading's number (SPEC §1 "The same number"): steady, or out of range. */
    SameNumber("alert_context_same_number"),

    /** Another app on this phone has the sensor too (docs/44 "The way back"): the person chooses the app that keeps it. */
    TwoApps("alert_context_two_apps"),

    /** A follower: the followed person's phone isn't heard (#265, contracts/sources/status.json). */
    WearerPhone("alert_context_wearer_phone"),

    /** A follower: their phone is heard and its sensor (read by Sukrara there) brings nothing. */
    WearerSensor("alert_context_wearer_sensor"),

    /** A follower: their phone is heard and Juggluco on it brings nothing. */
    WearerPhoneApp("alert_context_wearer_phone_app"),

    /** A follower: their phone is heard and its Nightscout site brings nothing. */
    WearerNightscout("alert_context_wearer_nightscout"),

    /** A follower: their phone is heard and LibreLinkUp brings nothing. */
    WearerLibreLinkUp("alert_context_wearer_libre_link_up"),

    /** A follower: their phone is heard and the Dexcom app on it brings nothing. */
    WearerDexcomApp("alert_context_wearer_dexcom_app"),

    /** A follower: their phone is heard and Dexcom Share brings nothing. */
    WearerDexcomShare("alert_context_wearer_dexcom_share"),

    /** A follower: their phone is heard and MiniMed (its notification or CareLink) brings nothing. */
    WearerMiniMed("alert_context_wearer_mini_med"),
}

/**
 * An alert notification's words in the app's language (the mute lines are [MuteText]'s): every case of
 * contracts/alerts/copy.json, the same words the Mac writes (AlertCopyTest).
 */
object AlertCopy {
    /**
     * The words this module asks [AlertWords] for by name, with their ids written here so resource shrinking keeps them
     * (a release build without them posted no alert: AlertWords.of, #181); `AlertCopyTest` checks every name asked is
     * here.
     */
    val Ids: Map<String, Int> =
        mapOf(
            "alert_headline_very_low" to R.string.alert_headline_very_low,
            "alert_headline_low" to R.string.alert_headline_low,
            "alert_headline_high" to R.string.alert_headline_high,
            "alert_headline_very_high" to R.string.alert_headline_very_high,
            "alert_headline_extremely_high" to R.string.alert_headline_extremely_high,
            "alert_headline_falling_fast" to R.string.alert_headline_falling_fast,
            "alert_headline_rising_fast" to R.string.alert_headline_rising_fast,
            "alert_headline_no_data" to R.string.alert_headline_no_data,
            "alert_headline_with_context" to R.string.alert_headline_with_context,
            "alert_context_eat_more" to R.string.alert_context_eat_more,
            "alert_context_eat_more_again" to R.string.alert_context_eat_more_again,
            "alert_context_after_insulin" to R.string.alert_context_after_insulin,
            "alert_context_after_more_insulin" to R.string.alert_context_after_more_insulin,
            "alert_context_no_response" to R.string.alert_context_no_response,
            "alert_context_maintenance" to R.string.alert_context_maintenance,
            "alert_context_update" to R.string.alert_context_update,
            "alert_context_update_wearer" to R.string.alert_context_update_wearer,
            "alert_context_two_apps" to R.string.alert_context_two_apps,
            "alert_context_same_number" to R.string.alert_context_same_number,
            "alert_headline_same_number" to R.string.alert_headline_same_number,
            "alert_text_same_number" to R.string.alert_text_same_number,
            "alert_text_same_number_theirs" to R.string.alert_text_same_number_theirs,
            "alert_text_unsure" to R.string.alert_text_unsure,
            "alert_text_unsure_theirs" to R.string.alert_text_unsure_theirs,
            "alert_text_still" to R.string.alert_text_still,
            "alert_text_still_theirs" to R.string.alert_text_still_theirs,
            "alert_context_wearer_phone" to R.string.alert_context_wearer_phone,
            "alert_context_wearer_sensor" to R.string.alert_context_wearer_sensor,
            "alert_context_wearer_phone_app" to R.string.alert_context_wearer_phone_app,
            "alert_context_wearer_nightscout" to R.string.alert_context_wearer_nightscout,
            "alert_context_wearer_libre_link_up" to R.string.alert_context_wearer_libre_link_up,
            "alert_context_wearer_dexcom_app" to R.string.alert_context_wearer_dexcom_app,
            "alert_context_wearer_dexcom_share" to R.string.alert_context_wearer_dexcom_share,
            "alert_context_wearer_mini_med" to R.string.alert_context_wearer_mini_med,
            "alert_text_no_data_maintenance" to R.string.alert_text_no_data_maintenance,
            "alert_text_value" to R.string.alert_text_value,
            "alert_text_value_at" to R.string.alert_text_value_at,
            "alert_text_glucose" to R.string.alert_text_glucose,
            "alert_text_lo" to R.string.alert_text_lo,
            "alert_text_hi" to R.string.alert_text_hi,
            "alert_text_falling" to R.string.alert_text_falling,
            "alert_text_rising" to R.string.alert_text_rising,
            "alert_text_no_reading" to R.string.alert_text_no_reading,
            "alert_text_no_data" to R.string.alert_text_no_data,
            "alert_text_no_data_last" to R.string.alert_text_no_data_last,
            "alert_kind_very_low" to R.string.alert_kind_very_low,
            "alert_kind_low" to R.string.alert_kind_low,
            "alert_kind_high" to R.string.alert_kind_high,
            "alert_kind_very_high" to R.string.alert_kind_very_high,
            "alert_kind_extremely_high" to R.string.alert_kind_extremely_high,
            "alert_kind_falling_fast" to R.string.alert_kind_falling_fast,
            "alert_kind_rising_fast" to R.string.alert_kind_rising_fast,
            "alert_kind_no_data" to R.string.alert_kind_no_data,
            "sensor_ended_there_title" to R.string.sensor_ended_there_title,
            "sensor_ended_there_text" to R.string.sensor_ended_there_text,
            "sensor_ended_unsure_title" to R.string.sensor_ended_unsure_title,
            "sensor_ended_unsure_text" to R.string.sensor_ended_unsure_text,
            "alert_headline_pump_stopped" to R.string.alert_headline_pump_stopped,
            "alert_headline_pump_blocked" to R.string.alert_headline_pump_blocked,
            "alert_headline_pump_empty" to R.string.alert_headline_pump_empty,
            "alert_headline_pump_insulin_low" to R.string.alert_headline_pump_insulin_low,
            "alert_headline_pump_battery_low" to R.string.alert_headline_pump_battery_low,
            "alert_headline_pump_automation" to R.string.alert_headline_pump_automation,
            "alert_headline_pump_bg" to R.string.alert_headline_pump_bg,
            "alert_pump_delivery_stopped" to R.string.alert_pump_delivery_stopped,
            "alert_pump_battery_empty" to R.string.alert_pump_battery_empty,
            "alert_pump_pod_expired" to R.string.alert_pump_pod_expired,
            "alert_pump_site_detached" to R.string.alert_pump_site_detached,
            "alert_pump_occlusion" to R.string.alert_pump_occlusion,
            "alert_pump_insulin_empty" to R.string.alert_pump_insulin_empty,
            "alert_pump_insulin_low" to R.string.alert_pump_insulin_low,
            "alert_pump_battery_low" to R.string.alert_pump_battery_low,
            "alert_pump_automation_exit" to R.string.alert_pump_automation_exit,
            "alert_pump_bg_required" to R.string.alert_pump_bg_required,
        )

    /** *Sensor ended* on a phone that doesn't read your own glucose (SPEC §10, copy.json `sensor_ended`, not [sure]: `sensor_ended_unsure`). */
    fun sensorEndedTitle(
        w: AlertWords,
        sure: Boolean,
    ): String = w.get(if (sure) "sensor_ended_there_title" else "sensor_ended_unsure_title")

    fun sensorEndedBody(
        w: AlertWords,
        sure: Boolean,
    ): String = w.get(if (sure) "sensor_ended_there_text" else "sensor_ended_unsure_text")

    /** A follower's pump alarm (SPEC §8): the title is the kind, what happened (copy.json `pump_headline`). */
    fun pumpHeadline(
        kind: PumpAlertKind,
        w: AlertWords,
    ): String = w.get("alert_headline_${kind.wire}")

    /**
     * Its body: what the wearer does on the pump for [alarm], its cause when the kind groups several (copy.json
     * `pump_body`); empty for an alarm no kind follows.
     */
    fun pumpBody(
        alarm: AlarmKind,
        w: AlertWords,
    ): String = if (PumpAlertKind.of(alarm) == null) "" else w.get("alert_pump_${alarm.id}")

    /**
     * The title (SPEC §1 "Headline"): the kind, and for a level alert the answering treatments logged in the episode
     * (`· eat more`, `· still high after insulin`; highs never suggest more insulin).
     */
    fun headline(
        kind: AlertKind,
        treated: Int,
        w: AlertWords,
        /** #39: a follower's very low nobody answered on the wearer's phone ("Very low glucose · no response"). */
        escalated: Boolean = false,
        /** Why no data comes, when known (copy.json `why`): "No data · LibreView maintenance", "No data · update Sukrara". */
        why: NoDataWhy? = null,
    ): String {
        val base = w.get("alert_headline_${kind.wire}")
        if (escalated) return w.get("alert_headline_with_context").format(base, w.get("alert_context_no_response"))
        if (why != null && kind == AlertKind.NO_DATA) return w.get("alert_headline_with_context").format(base, w.get(why.context))
        val context =
            when {
                treated <= 0 || !kind.isLevel -> return base
                kind.side == Side.LOW -> if (treated == 1) "alert_context_eat_more" else "alert_context_eat_more_again"
                else -> if (treated == 1) "alert_context_after_insulin" else "alert_context_after_more_insulin"
            }
        return w.get("alert_headline_with_context").format(base, w.get(context))
    }

    /**
     * The title of no data's silent notice while the source shows the same number (SPEC §1). It says that the number can be old:
     * the glucose notification shows the title over its values, and no body.
     */
    fun sameNumber(w: AlertWords): String = w.get("alert_headline_same_number")

    /**
     * An alert notification's body (registered glyph surface `alert-notification`, contracts/graph/surfaces): the value
     * and arrow (`69 mg/dL ↘`), with the rate for falling / rising fast, or for no data when the last reading came and
     * its value. The value's look is the card's ([GlucoseCard.face]) for the reading at [now]: once it is late the
     * reading's time follows (`69 mg/dL ↘ · 14:05`), once old ([staleS], the newest reading's [GlucosePoint.staleS]:
     * 5 min for a 1-minute source) it is struck through ([AlertBody.strikeTo]) with the ring for its trend. Never a
     * made-up number: without a reading it says so (no "0 mg/dL"), and without a rate the fast alerts show only the
     * value. Numbers in the person's [unit] (`3,8 mmol/L`, `0,13 mmol/L/min`) with
     * [locale]'s decimal separator.
     */
    fun body(
        f: Firing,
        w: AlertWords,
        unit: GlucoseUnit,
        locale: Locale = Locale.getDefault(),
        now: Long = f.reading?.t ?: f.at,
        maintenanceEnds: String? = null,
        staleS: Long? = null,
        theirs: Boolean = false,
    ): String = bodyOf(f, w, unit, locale, now, maintenanceEnds, staleS, theirs).text

    /** [body], with where its strike-through ends. */
    fun bodyOf(
        f: Firing,
        w: AlertWords,
        unit: GlucoseUnit,
        locale: Locale = Locale.getDefault(),
        now: Long = f.reading?.t ?: f.at,
        /** LibreView's maintenance end as the card writes a time (copy.json `why: maintenance`), null = none known. */
        maintenanceEnds: String? = null,
        /** The age the value turns old at (the newest reading's [GlucosePoint.staleS], null = 5 min). */
        staleS: Long? = null,
        /** The followed person's: the Dexcom app is on their phone. */
        theirs: Boolean = false,
    ): AlertBody {
        val r = f.reading
        if (f.waiting && r != null) {
            // no data's silent notice: since when, the number and where
            val text = w.get(if (theirs) "alert_text_same_number_theirs" else "alert_text_same_number")
            return AlertBody(text.format(Freshness.timeText(r.t, now, locale), value(r, null, w, unit, locale)))
        }
        if (f.still && r != null) {
            // a low the source still shows after its 15 min: an old number, so what to do (first: a long text is cut), since when
            val text = w.get(if (theirs) "alert_text_still_theirs" else "alert_text_still")
            return AlertBody(text.format(value(r, null, w, unit, locale), Freshness.timeText(r.t, now, locale)))
        }
        if (f.unsure && r != null) {
            // a number of unknown age: no arrow, no time that would pass for its own, and what to do
            val text = w.get(if (theirs) "alert_text_unsure_theirs" else "alert_text_unsure")
            return AlertBody(text.format(value(r, null, w, unit, locale)))
        }
        if (f.kind == AlertKind.NO_DATA) {
            // a source that never delivered a reading: nothing to count from but its start, nothing to show
            if (r == null) return AlertBody(w.get("alert_text_no_data"))
            // when it came, not "for 20 min": a time never goes out of date on a notification left up
            val at = Freshness.timeText(r.t, now, locale)
            val last = value(r, null, w, unit, locale)
            if (maintenanceEnds != null) return AlertBody(w.get("alert_text_no_data_maintenance").format(maintenanceEnds, at, last))
            return AlertBody(w.get("alert_text_no_data_last").format(at, last))
        }
        if (r == null) return AlertBody(w.get("alert_text_no_reading"))
        val point = GlucosePoint(r.t, r.mgdl, r.rate, r.arrowBand, staleS)
        val look = GlucoseCard.face(point, now, null, CardSurface.ALERT_NOTIFICATION, unit, locale)
        val shown = value(r, look.text, w, unit, locale)
        val value = w.get("alert_text_value").format(shown, look.arrowText ?: TrendMark.RING)
        // a struck value's rate is as old as it is: the ring says so, no "falling 2.4" beside it
        val rate = r.rate?.takeIf { !look.strike }?.let { unit.rateText(kotlin.math.abs(it), locale) }
        val text =
            when {
                rate == null -> value
                f.kind == AlertKind.FALLING_FAST -> w.get("alert_text_falling").format(value, rate, unit.rateSymbol)
                f.kind == AlertKind.RISING_FAST -> w.get("alert_text_rising").format(value, rate, unit.rateSymbol)
                else -> value
            }
        val timed = if (look.fresh.showTime) w.get("alert_text_value_at").format(text, Freshness.timeText(r.t, now, locale)) else text
        return AlertBody(timed, strikeTo = if (look.strike) shown.length else 0)
    }

    /**
     * `69 mg/dL` ([number] = the look's, else the reading's own: no data's last value), or the sensor's LO / HI with what
     * it means, the bound in [unit] (never its stored 39 / 401).
     */
    private fun value(
        r: AlertReading,
        number: String?,
        w: AlertWords,
        unit: GlucoseUnit,
        locale: Locale,
    ): String {
        fun glucose(n: String) = w.get("alert_text_glucose").format(n, unit.symbol)
        return when {
            r.isLo -> w.get("alert_text_lo").format(glucose(unit.text(GlucoseRange.FLOOR, locale)))
            r.isHi -> w.get("alert_text_hi").format(glucose(unit.text(GlucoseRange.CEILING, locale)))
            else -> glucose(number ?: unit.text(r.mgdl, locale))
        }
    }
}

/** An alert notification's body: its [text] and how much of it, from the start, is struck through (the value). */
data class AlertBody(
    val text: String,
    val strikeTo: Int = 0,
)
