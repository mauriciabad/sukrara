// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import app.mauri.sukrara.core.graph.R
import app.mauri.sukrara.core.model.AmountText
import app.mauri.sukrara.core.model.CardStatus
import app.mauri.sukrara.core.model.Durations
import app.mauri.sukrara.core.model.GlucoseRange
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.pump.OverrideKind
import app.mauri.sukrara.core.model.pump.PumpAmount
import app.mauri.sukrara.core.model.pump.PumpFlow
import app.mauri.sukrara.graph.stats.Bands
import app.mauri.sukrara.graph.stats.GlucoseStats
import app.mauri.sukrara.graph.stats.TirRange
import kotlin.math.roundToInt

/**
 * THE sentence TalkBack says for the glucose card (#25), on every surface that shows the card or its value: the home
 * panel, the widgets, the notification card and the Quick Settings tile all take it from here. Most important first:
 * the value with its unit (once), "old reading" when struck, the trend, the range in words (never by colour alone;
 * [RangeState]'s words), the age; the alert or mute the pill shows; the slots; the sensor's time left where the card
 * shows it; the chart summary. No symbols that would be read as punctuation (arrows, "·", "<"). Built from the same
 * decisions the card draws ([GlucoseCard.face], [StatusBadge.look], [SensorBadge.look], [GlucoseCard.slotItems]);
 * contracts/graph/spoken holds the exact English and Spanish sentences, the Mac's A11y.swift says the same.
 */
object A11y {
    /**
     * The glucose sentence: "112 milligrams per decilitre, falling, in range, 2 min ago", or the reason there is no
     * value; then the alert or mute the status pill says, when a value is shown and the place has [badge] on. The value
     * and the LO / HI bounds in the person's [unit] ("6,2 milimoles por litro").
     */
    fun value(
        model: CardModel,
        bands: Bands,
        surface: CardSurface,
        unit: GlucoseUnit,
        badge: Boolean = true,
        age: Boolean = true,
    ): String {
        val w = model.words
        val now = model.nowS
        val r = model.latest
        val sensor = SensorBadge.look(model.sensor, now, r?.t, w)
        val face = GlucoseCard.face(r, now, sensor, surface, unit, w.locale)
        val glucose =
            when (face.state) {
                GlucoseLook.State.WARMING_UP, GlucoseLook.State.ENDED -> {
                    sensorState(checkNotNull(sensor), now, w)
                }

                GlucoseLook.State.NONE -> {
                    w.string(R.string.a11y_no_readings)
                }

                GlucoseLook.State.NO_READINGS -> {
                    noReadingSince(model, Freshness.timeText(checkNotNull(r).t, now))
                }

                GlucoseLook.State.VALUE -> {
                    val p = checkNotNull(r)
                    val said = w.string(if (unit == GlucoseUnit.MMOL) R.string.a11y_unit_mmol else R.string.a11y_unit_mgdl)
                    val bound = GlucoseRange.isLo(p.sgv) || GlucoseRange.isHi(p.sgv)

                    fun number(mgdl: Int) = w.string(R.string.a11y_value, unit.text(mgdl, w.locale), said)
                    listOfNotNull(
                        when {
                            GlucoseRange.isLo(p.sgv) -> w.string(R.string.a11y_below, number(GlucoseRange.FLOOR))
                            GlucoseRange.isHi(p.sgv) -> w.string(R.string.a11y_above, number(GlucoseRange.CEILING))
                            else -> number(p.sgv)
                        },
                        w.string(R.string.a11y_value_old).takeIf { face.strike },
                        w.trend(p.band.takeIf { face.trend == TrendMark.ARROW }).takeUnless { face.strike },
                        range(p.sgv, bands, w).takeUnless { bound },
                        ago(now - p.t, w).takeIf { age },
                    ).joinToString(", ")
                }
            }
        // the pill the card draws: an alert's, or the pump's action pill in its own words (StatusBadge.card)
        val pill = StatusBadge.card(model.status, model.pump, now, w)
        val alert =
            when {
                pill == null -> null
                pill.kind.startsWith("pump-") -> pill.text
                else -> status(model.status, now, w)
            }.takeIf { badge && face.state == GlucoseLook.State.VALUE }
        // a sensor past its end (#343) or just ended: that and its pill's words after the value
        val over =
            when {
                !age || sensor == null -> null
                face.pastEnd -> sentences(w, listOf(pastEnd(now - sensor.end, w), w.replaceSensor(face.renew)))
                face.ended -> w.sensorEndedSpoken(face.renew)
                else -> null
            }
        return sentences(w, listOfNotNull(glucose, alert, over))
    }

    /**
     * A new reading as a screen reader announces it (a polite live region beside the card): the glucose sentence of
     * [model]'s latest reading as it came in, "112 milligrams per decilitre, falling, in range": no age and no alert, so
     * the words stay the same until the next reading. Null without a reading.
     */
    fun reading(
        model: CardModel,
        style: CardStyle,
        surface: CardSurface,
    ): String? {
        val r = model.latest ?: return null
        return value(model.copy(nowS = r.t), style.bands.sane(), surface, style.unit, badge = false, age = false)
    }

    /** The chart summary: "Last 12 hours: 82% in range, 3% below, 15% above" (or "no data"). */
    fun chart(
        model: CardModel,
        style: GraphStyle,
    ): String {
        val hours = (style.windowS / 3600).toInt()
        val from = model.nowS - style.windowS
        val tir = GlucoseStats.timeInRange(model.readings, from, model.nowS, style.bands.sane())
        if (tir.empty) return model.words.string(R.string.a11y_chart_empty, hours)
        val (lo, inr, hi) = GlucoseGraph.pct3(tir.below, tir.inRange, tir.above)
        return model.words.string(R.string.a11y_chart, hours, inr, lo, hi)
    }

    /**
     * The whole card [style] on [surface]: the glucose sentence (a card without a value says how old its chart is, as
     * its pill does), the slots, the sensor's time left where the card shows it (in the chart's hour row or as the
     * countdown ring over the main slot), then the chart summary.
     */
    fun card(
        model: CardModel,
        style: CardStyle,
        surface: CardSurface,
    ): String {
        val w = model.words
        val now = model.nowS
        val bands = style.bands.sane()
        val sensor = SensorBadge.look(model.sensor, now, model.latest?.t, w)
        val first = if (style.value) value(model, bands, surface, style.unit, style.badge) else age(model, surface)
        val slots = if (style.value) GlucoseCard.slotItems(model, style, Slots.MAX) else emptyList()
        val spoken = slots.mapNotNull { slot(it, now, w) }
        val life =
            // past its end the value's sentence says it already
            sensor?.takeIf { s ->
                if (s.pastEnd && style.value) return@takeIf false
                val fr = Freshness.of(model.latest, now)
                GlucoseCard.sensorSpot(style, s, fr) == SensorSpot.GRAPH ||
                    (
                        s.warmup == null && !s.ended && slots.isNotEmpty() &&
                            SensorLife.countdownFraction(s.end, now, style.countdownHours) != null
                    )
            }
        // the pump's parts where the chart's hour row shows their stack: one sentence per badge, after the sensor's
        val badges =
            style.graph
                ?.takeIf { it.axisLabels }
                ?.let { g -> model.pump?.let { p -> PumpBadges.items(p.parts, w, g).map { it.spoken } } }
                .orEmpty()
        val parts =
            listOfNotNull(first) + spoken +
                listOfNotNull(life?.let { if (it.pastEnd) pastEnd(now - it.end, w) else sensorLeft(it.end - now, w) }) +
                badges
        // the chart's pump words after its summary; its active insulin only when no shape said it already
        val shape = slots.any { it is SlotItem.Pump }
        val pump =
            style.graph?.let { g ->
                model.pump?.let { PumpArea.spoken(it, now, w, g.windowS, active = !shape && g.pumpArea, line = g.pumpLine) }
            }
        return sentences(w, parts + listOfNotNull(style.graph?.let { chart(model, it) }, pump))
    }

    /**
     * A card without a value says how old its chart is, as the picture does ([Freshness.AgeMark]): "last reading 9:50"
     * at every age, "old reading" too from 5 min, "no reading since 9:50" from 20 min (and once the chart is gone), "no
     * readings yet" without any; a sensor that ended or is warming up says so, as the value's place does.
     */
    private fun age(
        model: CardModel,
        surface: CardSurface,
    ): String? {
        val w = model.words
        val now = model.nowS
        val r = model.latest
        val sensor = SensorBadge.look(model.sensor, now, r?.t, w)
        // the age only: no number is said, so the unit doesn't matter
        val face = GlucoseCard.face(r, now, sensor, surface, GlucoseUnit.MGDL)
        if (face.state == GlucoseLook.State.WARMING_UP ||
            face.state == GlucoseLook.State.ENDED ||
            face.ended
        ) {
            return sensorState(checkNotNull(sensor), now, w)
        }
        r ?: return w.string(R.string.a11y_no_readings)
        val time = Freshness.timeText(r.t, now)
        return when (Freshness.of(r, now).ageMark) {
            Freshness.AgeMark.NONE -> null
            Freshness.AgeMark.TIME -> w.string(R.string.a11y_last_reading, time)
            Freshness.AgeMark.DIMMED -> w.string(R.string.a11y_last_reading, time) + ", " + w.string(R.string.a11y_value_old)
            Freshness.AgeMark.NO_READINGS, Freshness.AgeMark.FACE -> noReadingSince(model, time)
        }
    }

    /**
     * *Glucose: no reading since 22:04* (or *the same number since 22:04* while the source shows it still), and LibreView's
     * maintenance with its end when the source waits for it.
     */
    private fun noReadingSince(
        model: CardModel,
        time: String,
    ): String {
        val w = model.words
        val none = if (model.sameNumber) R.string.a11y_same_number_since else R.string.a11y_no_reading_since
        val pause = model.pause ?: return w.string(none, time)
        return pause.untilS?.let { w.string(R.string.a11y_no_reading_maintenance_until, time, ClockText.time(it)) }
            ?: w.string(R.string.a11y_no_reading_maintenance, time)
    }

    /**
     * What the status pill says, in full words: the action an alert asks for, or the mute and its time left. Nothing
     * when the card draws no pill ([StatusBadge.look]: none, or a mute that has ended).
     */
    fun status(
        s: CardStatus,
        now: Long,
        w: CardWords,
    ): String? {
        StatusBadge.look(s, now, w) ?: return null
        return when (s) {
            CardStatus.None -> {
                null
            }

            is CardStatus.Needed -> {
                if (s.lowSide) w.eatCarbs else w.takeInsulin
            }

            is CardStatus.Taken -> {
                if (s.treatment == TreatmentKind.Carbs) {
                    left(R.plurals.a11y_low_muted_after_carbs, s.until, now, w)
                } else {
                    left(R.plurals.a11y_high_muted_after_insulin, s.until, now, w)
                }
            }

            is CardStatus.Paused -> {
                when {
                    s.until >= CardStatus.NEVER && s.lowSide -> w.string(R.string.a11y_low_muted_forever)
                    s.until >= CardStatus.NEVER -> w.string(R.string.a11y_high_muted_forever)
                    s.lowSide -> left(R.plurals.a11y_low_muted_left, s.until, now, w)
                    else -> left(R.plurals.a11y_high_muted_left, s.until, now, w)
                }
            }

            is CardStatus.Muted -> {
                if (s.until >= CardStatus.NEVER) {
                    w.string(R.string.a11y_muted_forever)
                } else {
                    left(R.plurals.a11y_muted_left, s.until, now, w)
                }
            }
        }
    }

    /** A drawn slot in words ([metric], [last]); null for a ring without data (the card draws none). */
    private fun slot(
        item: SlotItem,
        now: Long,
        w: CardWords,
    ): String? =
        when (item) {
            is SlotItem.Metric -> {
                if (item.m.empty) {
                    null
                } else {
                    val text =
                        if (item.spec.kind ==
                            SlotKind.TIR
                        ) {
                            TirRing.text(item.m.tir, item.spec)
                        } else {
                            MetricGauge.text(item.spec.kind, item.m, item.unit, w.locale).first
                        }
                    metric(item.spec.kind, item.spec.range, item.spec.windowS, text, w)
                }
            }

            is SlotItem.Last -> {
                last(item.info, now, w)
            }

            is SlotItem.Pump -> {
                pumpShape(item.face, item.card, now, w)
            }

            is SlotItem.State -> {
                pumpState(item.slot, w)
            }
        }

    /**
     * The active-insulin shape (contracts/graph/spoken/slots.json `shape`; docs/50 "The active-insulin shape"): what it
     * shows, in the order it is read: the active insulin ("Active insulin 2.4 units"; a minus as the source sends it),
     * then what goes in now ("0.8 units per hour", 0 while held, paused or stopped), or, on the shape alone, the state it
     * wears (its icon or the stop: "insulin paused", "more insulin"); old data "old pump data, 22 min ago"; lost data
     * "No pump data". The outside ring of the shape alone as a sentence of its own: a bolus by its count-up, an extended
     * bolus by its time left.
     */
    internal fun pumpShape(
        face: PumpFace,
        p: PumpCard,
        now: Long,
        w: CardWords,
    ): String {
        if (face.body == PumpFace.Body.MISSING) return w.string(R.string.a11y_pump_no_data)

        fun units(n: String) = w.plural(R.plurals.a11y_units, if (n == "1") 1 else 2, n)

        // "−0.3" as the source sends it: a screen reader says "minus" for the plain sign
        fun amount(v: Double) = PumpAmount.of(v, w.locale).replace('\u2212', '-')
        val head = w.string(R.string.a11y_pump_active, units(amount(p.iob ?: 0.0)))
        val state =
            when {
                face.strike -> {
                    w.string(R.string.a11y_pump_old) + ", " + ago(now - p.numberT, w)
                }

                face.body == PumpFace.Body.STOPPED -> {
                    w.string(R.string.a11y_floor_stopped)
                }

                face.icon != null -> {
                    w.string(
                        when (face.icon) {
                            OverrideKind.Paused -> R.string.a11y_floor_paused
                            OverrideKind.Limited -> R.string.a11y_floor_limited
                            OverrideKind.Manual -> R.string.a11y_floor_manual
                            OverrideKind.More -> R.string.a11y_floor_more
                            OverrideKind.Less -> R.string.a11y_floor_less
                            else -> R.string.a11y_floor_sleep
                        },
                    )
                }

                face.underKind == PumpFace.Under.RATE -> {
                    val rate = if (p.flow == PumpFlow.Flowing) p.rate ?: 0.0 else 0.0
                    w.string(R.string.a11y_pump_rate, units(amount(rate)))
                }

                else -> {
                    null
                }
            }
        val ring =
            when (face.ringKind) {
                OverrideKind.Bolus -> {
                    p.bolus?.let { b ->
                        if (b.percent != null) return@let w.string(R.string.a11y_pump_bolus_share, w.pumpPercent(b.percent.roundToInt()))
                        w.string(
                            R.string.a11y_pump_bolus,
                            w.decimal("%.1f".format(java.util.Locale.ROOT, b.delivered)),
                            units(PumpAmount.of(b.programmed, w.locale)),
                        )
                    }
                }

                OverrideKind.Extended -> {
                    p.extended?.let { e ->
                        val min = (maxOf(0L, e.end - now) + 59) / 60
                        w.plural(
                            R.plurals.a11y_pump_left,
                            Durations.textQuantity(min),
                            w.string(R.string.a11y_pump_extended),
                            Durations.text(min, w.durations),
                        )
                    }
                }

                else -> {
                    null
                }
            }
        return listOfNotNull(sentence(w, listOfNotNull(head, state).joinToString(", ")), ring?.let { sentence(w, it) }).joinToString(". ")
    }

    /**
     * A pump state's slot (contracts/graph/spoken/slots.json `state`): the state, its value or word, then its time left
     * ("Less insulin, 150, 1 h 30 min left") or since ("Insulin paused for 15 min"); a bolus by its count-up ("Bolus
     * going in, 3.0 of 6.5 units"); an extended bolus with what is still to come.
     */
    internal fun pumpState(
        s: PumpSlot,
        w: CardWords,
    ): String {
        fun units(n: String) = w.plural(R.plurals.a11y_units, if (n == "1") 1 else 2, n)
        val title =
            when (s.kind) {
                OverrideKind.Stopped -> {
                    w.string(R.string.a11y_pump_stopped)
                }

                OverrideKind.PauseOver -> {
                    w.string(R.string.a11y_pump_pause_over)
                }

                OverrideKind.Paused -> {
                    w.string(R.string.a11y_pump_paused)
                }

                OverrideKind.Bolus -> {
                    val said =
                        if (s.dose == null) {
                            w.string(R.string.a11y_pump_bolus_share, s.detail ?: s.main)
                        } else {
                            w.string(R.string.a11y_pump_bolus, s.detail ?: s.main, units(s.dose))
                        }
                    return sentence(w, said)
                }

                OverrideKind.Extended -> {
                    w.string(R.string.a11y_pump_extended)
                }

                OverrideKind.Limited -> {
                    w.string(R.string.a11y_pump_limited)
                }

                OverrideKind.Manual -> {
                    w.string(R.string.a11y_pump_manual)
                }

                OverrideKind.More -> {
                    w.string(R.string.a11y_pump_more)
                }

                OverrideKind.Less -> {
                    w.string(R.string.a11y_pump_less)
                }

                OverrideKind.Sleep -> {
                    w.string(R.string.a11y_pump_sleep)
                }

                OverrideKind.Treatment -> {
                    return ""
                }
            }
        val detail =
            when {
                s.kind == OverrideKind.Extended -> s.detail?.let { w.string(R.string.a11y_pump_to_come, units(it)) }
                s.detail == null || s.detail.equals(title, ignoreCase = true) -> null
                else -> s.detail
            }
        val head = listOfNotNull(title, detail).joinToString(", ")
        val left = s.leftS
        val since = s.sinceS
        val text =
            when {
                left != null -> {
                    val min = (left + 59) / 60
                    w.plural(R.plurals.a11y_pump_left, Durations.textQuantity(min), head, Durations.text(min, w.durations))
                }

                since != null && since >= 60 -> {
                    w.string(R.string.a11y_pump_for, head, Durations.text(since / 60, w.durations))
                }

                else -> {
                    head
                }
            }
        return sentence(w, text)
    }

    /**
     * A report slot by the number it draws ([text]: "86", "6.7"): "86% in range over 1 day", "GMI 6.7% over 14
     * days", "Average 141 over 1 day" (the unit is said once, by the value), "Variability 37% over 1 day".
     */
    internal fun metric(
        kind: SlotKind,
        range: TirRange,
        windowS: Long,
        text: String,
        w: CardWords,
    ): String {
        val number = w.decimal(text)
        val period = period(windowS, w)
        return sentence(
            w,
            when (kind) {
                // active insulin has its own sentence ([pumpShape])
                SlotKind.IOB -> {
                    w.string(R.string.live_active_insulin)
                }

                SlotKind.TIR -> {
                    w.string(
                        if (range ==
                            TirRange.TIGHT
                        ) {
                            R.string.a11y_slot_very_good
                        } else {
                            R.string.a11y_slot_in_range
                        },
                        number,
                        period,
                    )
                }

                SlotKind.GMI -> {
                    w.string(R.string.a11y_slot_gmi, number, period)
                }

                SlotKind.AVERAGE -> {
                    w.string(R.string.a11y_slot_average, number, period)
                }

                SlotKind.CV -> {
                    w.string(R.string.a11y_slot_cv, number, period)
                }
            },
        )
    }

    /** The last-treatment slot: "10 min ago, rapid insulin 3 units", then the carbs drawn inside it. */
    internal fun last(
        info: LastTreatment.Info,
        now: Long,
        w: CardWords,
    ): String =
        listOfNotNull(info, info.carbs).joinToString(". ") { sentence(w, treatment(it.tr.k, it.tr.amount, now - it.tr.t, w)) }

    /**
     * One treatment, its age first as the slot draws it (#206), then its kind and amount ("just now, carbs 45 grams",
     * "10 min ago, note"); [last] makes it a sentence.
     */
    internal fun treatment(
        k: String,
        amount: Double,
        ageS: Long,
        w: CardWords,
    ): String {
        val number = if (k == "carbs") AmountText.grams(amount) else AmountText.of(amount, w.locale)
        val quantity = if (amount == 1.0) 1 else 2
        val age = ago(ageS, w)
        return when (k) {
            "rapid" -> w.string(R.string.a11y_last_rapid, w.plural(R.plurals.a11y_units, quantity, number), age)
            "long" -> w.string(R.string.a11y_last_long, w.plural(R.plurals.a11y_units, quantity, number), age)
            "carbs" -> w.string(R.string.a11y_last_carbs, w.plural(R.plurals.a11y_grams, quantity, number), age)
            else -> w.string(R.string.a11y_last_note, age)
        }
    }

    /** "Sensor ends in 13 days" (whole days from 24 h, as the badge), "… in 5 h", "… in 45 min". */
    private fun sensorLeft(
        s: Long,
        w: CardWords,
    ): String = w.string(R.string.a11y_sensor_ends, span(s.coerceAtLeast(0) / 60, w))

    /** "Sensor 9 min past its end", [s] seconds after it (at least 1 min: its badge says "0m" then). */
    private fun pastEnd(
        s: Long,
        w: CardWords,
    ): String = w.string(R.string.a11y_sensor_past_end, span((s / 60).coerceAtLeast(1), w))

    /** "13 days" (whole days from 24 h), "5 h 20 min", "45 min". */
    private fun span(
        min: Long,
        w: CardWords,
    ): String = if (min >= 1440) w.plural(R.plurals.a11y_days, (min / 1440).toInt(), min / 1440) else Durations.text(min, w.durations)

    /** The sensor's own states where the value goes: warming up (its time left) or ended. */
    private fun sensorState(
        look: SensorBadge.Look,
        now: Long,
        w: CardWords,
    ): String =
        when {
            look.ended -> w.sensorEndedSpoken(look.renew)
            look.waiting(now) -> w.string(R.string.a11y_almost_ready)
            else -> look.readyAt?.let { left(R.plurals.a11y_warming_up, it, now, w) } ?: w.string(R.string.a11y_warming_up_only)
        }

    private fun range(
        sgv: Int,
        b: Bands,
        w: CardWords,
    ): String = RangeState.of(sgv, b)?.let { w.range(it).lowercase(w.locale) } ?: w.string(R.string.a11y_in_range)

    private fun ago(
        s: Long,
        w: CardWords,
    ): String = if (s < 60) w.string(R.string.a11y_just_now) else w.string(R.string.a11y_ago, Durations.text(s / 60, w.durations))

    /**
     * The sentence [id] with the time left until [until], partial minutes rounded up ("1 min" until it is over); its
     * plural agrees with that time ("queda 1 h" / "quedan 1 h 30 min").
     */
    private fun left(
        id: Int,
        until: Long,
        now: Long,
        w: CardWords,
    ): String {
        val min = ((until - now).coerceAtLeast(0) + 59) / 60
        return w.plural(id, Durations.textQuantity(min), Durations.text(min, w.durations))
    }

    /** A slot's window: "1 day", "7 days", "12 hours". */
    private fun period(
        windowS: Long,
        w: CardWords,
    ): String =
        if (windowS % 86_400 == 0L) {
            w.plural(R.plurals.a11y_days, (windowS / 86_400).toInt(), windowS / 86_400)
        } else {
            w.plural(R.plurals.a11y_hours, (windowS / 3_600).toInt(), windowS / 3_600)
        }

    private fun sentence(
        w: CardWords,
        s: String,
    ) = s.replaceFirstChar { it.titlecase(w.locale) }

    private fun sentences(
        w: CardWords,
        parts: List<String>,
    ) = parts.joinToString(". ") { sentence(w, it) }
}
