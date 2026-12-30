// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import android.content.res.Resources
import app.mauri.sukrara.core.graph.R
import app.mauri.sukrara.core.model.DurationWords
import app.mauri.sukrara.core.model.Durations
import app.mauri.sukrara.core.model.pump.OverrideKind
import java.text.DecimalFormatSymbols
import java.util.Locale

/**
 * Every word the card draws, read once from the graph's strings (en + es) so the renderer itself needs no Context:
 * widgets, the notification and Compose pass the same [CardWords] for the phone's language.
 */
class CardWords private constructor(
    private val r: Resources,
) {
    val eatCarbs: String = r.getString(R.string.badge_eat_carbs)
    val carbsShort: String = r.getString(R.string.badge_carbs_short)
    val takeInsulin: String = r.getString(R.string.badge_take_insulin)
    val insulinShort: String = r.getString(R.string.badge_insulin_short)
    val muted: String = r.getString(R.string.badge_muted_short)
    val replaceSensor: String = r.getString(R.string.badge_replace_sensor)
    val replaceSensorShort: String = r.getString(R.string.badge_replace_sensor_short)

    /** The pill's short words where the card is a notification's one row: what to do, the pill's icon says with what. */
    val replaceSensorVerb: String = r.getString(R.string.badge_replace_sensor_verb)
    val sensorEndedPill: String = r.getString(R.string.badge_sensor_ended)
    val sensorEndedPillShort: String = r.getString(R.string.badge_sensor_ended_short)
    val backToNow: String = r.getString(R.string.chart_back_to_now)
    val slotAverage: String = r.getString(R.string.slot_average_short)
    val slotGmi: String = r.getString(R.string.slot_gmi_short)
    val slotCv: String = r.getString(R.string.slot_cv_short)
    val lastRapid: String = r.getString(R.string.slot_last_rapid)
    val tirInRange: String = r.getString(R.string.slot_tir_in_range)
    val tirVeryGood: String = r.getString(R.string.slot_tir_very_good)
    val noReadingsYet: String = r.getString(R.string.card_no_readings_yet)
    val noReadingSince: String = r.getString(R.string.card_no_reading_since)
    val sensorEnded: String = r.getString(R.string.card_sensor_ended)
    val warmingUp: String = r.getString(R.string.card_warming_up)
    val almostReady: String = r.getString(R.string.card_almost_ready)
    val waitingReading: String = r.getString(R.string.card_waiting_reading)
    val maintenance: String = r.getString(R.string.card_maintenance)

    internal fun autoLast(time: String): String = r.getString(R.string.auto_last, time)

    internal fun autoReading(
        value: String,
        unit: String,
        arrow: String,
        time: String,
    ): String = r.getString(R.string.auto_reading, value, unit, arrow, time)

    /** The active-insulin shape alone and stopped ([PumpFace]). */
    val pumpStopped: String = r.getString(R.string.pump_stopped)

    /** The shape with no pump data. */
    val pumpNoData: String = r.getString(R.string.pump_no_data)

    /** A bolus going in on the shape: "of 6.5u". */
    fun pumpOf(amount: String): String = r.getString(R.string.pump_bolus_of, amount)

    /** Old pump data: "22m ago", [ageS] seconds. */
    fun pumpAgo(ageS: Long): String = r.getString(R.string.pump_ago, shortDuration(ageS))

    /** A pump state's word under its time in a header slot ([PumpSlots]). */
    val pumpPaused: String = r.getString(R.string.pump_slot_paused)
    val pumpLimited: String = r.getString(R.string.pump_slot_limited)
    val pumpManual: String = r.getString(R.string.pump_slot_manual)
    val pumpExtended: String = r.getString(R.string.pump_slot_extended)

    private val modeWords =
        mapOf(
            "boost" to R.string.pump_mode_boost,
            "premeal" to R.string.pump_mode_pre_meal,
            "temptarget" to R.string.pump_mode_temp_target,
            "activity" to R.string.pump_mode_activity,
            "exercise" to R.string.pump_mode_exercise,
            "easeoff" to R.string.pump_mode_ease_off,
            "sleep" to R.string.pump_mode_sleep,
        )

    /**
     * A mode's word: the [name] her system sends, in this language when it is one of the systems' known words ("Temp
     * Target" → "Obj. temporal"), her own names as they are; without one what the kind does (More insulin, Less insulin, Sleep).
     */
    fun pumpMode(
        name: String?,
        kind: OverrideKind,
    ): String {
        val key = name?.lowercase(Locale.ROOT)?.filter { it.isLetter() }
        modeWords[key]?.let { return r.getString(it) }
        if (!name.isNullOrBlank()) return name
        return r.getString(
            when (kind) {
                OverrideKind.More -> R.string.pump_mode_more
                OverrideKind.Sleep -> R.string.pump_mode_sleep
                else -> R.string.pump_mode_less
            },
        )
    }

    /** The pump's action pills ([StatusBadge.pump]) and their short words. */
    val pillDeliveryStopped: String = r.getString(R.string.pump_pill_delivery_stopped)
    val pillFlowBlocked: String = r.getString(R.string.pump_pill_flow_blocked)
    val pillInsulinStopped: String = r.getString(R.string.pump_pill_insulin_stopped)
    val pillStoppedShort: String = r.getString(R.string.pump_pill_stopped_short)
    val pillBlockedShort: String = r.getString(R.string.pump_pill_blocked_short)
    val pillEnterBg: String = r.getString(R.string.pump_pill_enter_bg)
    val pillEnterBgShort: String = r.getString(R.string.pump_pill_enter_bg_short)
    val pillLimited: String = r.getString(R.string.pump_pill_limited)
    val pillLimitedShort: String = r.getString(R.string.pump_pill_limited_short)

    /** *until 23:00*: the end of LibreView's maintenance under *LibreView maintenance* ([clock] = `ClockText`). */
    fun until(clock: String): String = r.getString(R.string.card_maintenance_until, clock)

    /** The card's words for a [pause]: *LibreView maintenance* and, when its end is known, *until 23:00*. */
    fun pauseLines(pause: CardPause): List<String> = listOfNotNull(maintenance, pause.untilS?.let { until(ClockText.time(it)) })

    val durationNow: String = r.getString(R.string.duration_now)

    /** The one duration formatter's words ([Durations]). */
    val durations =
        DurationWords(
            minutes = r.getString(R.string.duration_minutes),
            hours = r.getString(R.string.duration_hours),
            hoursMinutes = r.getString(R.string.duration_hours_minutes),
            days = r.getString(R.string.duration_days),
            textMinutes = r.getString(R.string.duration_text_minutes),
            textHours = r.getString(R.string.duration_text_hours),
            textHoursMinutes = r.getString(R.string.duration_text_hours_minutes),
        )

    /** "45m left" / "quedan 45 min": the badge's time left for a mute ending in [min] minutes. */
    fun timeLeft(min: Long): String =
        r.getQuantityString(R.plurals.badge_time_left, Durations.compactQuantity(min), Durations.compact(min, durations))

    /** The range word the card draws under an out-of-range value ("Low", "Very high"). */
    fun range(state: RangeState): String = r.getString(state.words)

    /** The app a new sensor is started in ([SensorRenew]), null for Sukrara itself and the pump (its own words). */
    fun renewApp(renew: SensorRenew): String? =
        when (renew) {
            SensorRenew.HERE, SensorRenew.PUMP -> null
            SensorRenew.LIBRE_APP -> r.getString(R.string.card_app_libre)
            SensorRenew.DEXCOM_APP -> r.getString(R.string.card_app_dexcom)
            SensorRenew.JUGGLUCO -> r.getString(R.string.card_app_juggluco)
            SensorRenew.ITS_APP -> r.getString(R.string.card_app_its)
        }

    /** The ended sensor's action pill: *Replace sensor*, or where (*Replace in Libre app*, *Replace on your pump*). */
    fun replaceSensor(renew: SensorRenew): String =
        if (renew == SensorRenew.PUMP) {
            r.getString(R.string.badge_replace_on_pump)
        } else {
            renewApp(renew)?.let { r.getString(R.string.badge_replace_in, it) } ?: replaceSensor
        }

    /** The pill beside a value past the sensor's end: *Ended · Replace sensor*, or where. */
    fun sensorEndedPill(renew: SensorRenew): String =
        if (renew == SensorRenew.PUMP) {
            r.getString(R.string.badge_sensor_ended_on_pump)
        } else {
            renewApp(renew)?.let { r.getString(R.string.badge_sensor_ended_in, it) } ?: sensorEndedPill
        }

    /** What a screen reader says of an ended sensor: *Sensor ended. Replace sensor*, or where. */
    fun sensorEndedSpoken(renew: SensorRenew): String =
        if (renew == SensorRenew.PUMP) {
            r.getString(R.string.a11y_sensor_ended_on_pump)
        } else {
            renewApp(renew)?.let { r.getString(R.string.a11y_sensor_ended_in, it) } ?: r.getString(R.string.a11y_sensor_ended)
        }

    /** "Muted · 1h 20m". */
    fun mutedFor(min: Long): String = r.getString(R.string.badge_muted_for, Durations.compact(min, durations))

    fun readyAt(time: String): String = r.getString(R.string.card_ready_at, time)

    /** A slot's window: "1d", "12h". */
    fun period(windowS: Long): String =
        if (windowS % 86_400 == 0L) {
            r.getString(R.string.period_days, (windowS / 86_400).toInt())
        } else {
            r.getString(R.string.period_hours, (windowS / 3_600).toInt())
        }

    /** The card's short duration: "now" under a minute, else [Durations.compact]; [up] rounds partial minutes up. */
    fun shortDuration(
        s: Long,
        up: Boolean = false,
    ): String {
        val m = if (up) (s.coerceAtLeast(0) + 59) / 60 else s.coerceAtLeast(0) / 60
        return if (m < 1) durationNow else Durations.compact(m, durations)
    }

    /**
     * The trend as a label where a third of the card is all the room (the Live Update's value, [Slots.fits]): sentence
     * case, every language's words written to fit (*Very fast fall*, *Bajada brusca*; *Bajada rápida* is the Spanish
     * rate alert's own headline); null [band] = unknown. [trend] is the sentence word TalkBack says.
     */
    fun trendLabel(band: Int?): String =
        r.getString(
            when (band) {
                null -> R.string.trend_label_unknown
                3 -> R.string.trend_label_rising_very_fast
                2 -> R.string.trend_label_rising_fast
                1 -> R.string.trend_label_rising
                0 -> R.string.trend_label_steady
                -1 -> R.string.trend_label_falling
                -2 -> R.string.trend_label_falling_fast
                else -> R.string.trend_label_falling_very_fast
            },
        )

    /** The trend in words for its text [band] (null = unknown): one word per arrow (contracts/trend `bands.json`). */
    fun trend(band: Int?): String =
        r.getString(
            when (band) {
                null -> R.string.trend_unknown
                3 -> R.string.trend_rising_very_fast
                2 -> R.string.trend_rising_fast
                1 -> R.string.trend_rising
                0 -> R.string.trend_steady
                -1 -> R.string.trend_falling
                -2 -> R.string.trend_falling_fast
                else -> R.string.trend_falling_very_fast
            },
        )

    internal fun string(
        id: Int,
        vararg args: Any,
    ): String = r.getString(id, *args)

    internal fun plural(
        id: Int,
        quantity: Int,
        vararg args: Any,
    ): String = r.getQuantityString(id, quantity, *args)

    /** The language these words are in (a spoken sentence's capital letter, the range word in lower case). */
    val locale: Locale = r.configuration.locales[0]

    private val decimalSeparator = DecimalFormatSymbols.getInstance(locale).decimalSeparator

    /** A number the card drew ("6.7", "6,7") with this language's decimal separator, so it is read as one number. */
    internal fun decimal(number: String): String = number.replace('.', decimalSeparator).replace(',', decimalSeparator)

    companion object {
        /** The words for [resources]' language (a widget / notification / Compose context's). */
        fun of(resources: Resources) = CardWords(resources)
    }
}
