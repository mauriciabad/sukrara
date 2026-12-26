// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import androidx.core.graphics.PathParser
import app.mauri.sukrara.core.model.CardStatus
import app.mauri.sukrara.core.model.pump.AlarmKind
import app.mauri.sukrara.core.model.pump.Automation
import app.mauri.sukrara.core.model.pump.OverrideKind
import app.mauri.sukrara.core.model.pump.PumpFlow

/**
 * The pill under the glucose value, from [CardStatus]: nothing in range; "Eat carbs" / "Take insulin" filled in the
 * colour of what to log; tonal with the "paused" bell and the time left while a treatment or this device's mute
 * covers it ("45m left", "Muted" without an end); the neutral "Muted · 1h 20m" with the "off" bell for Mute all.
 * The same pill says "Replace sensor" on a sensor past its end or ended ("Ended · Replace sensor" beside its last
 * value) and "Now" over a scrolled chart.
 */
object StatusBadge {
    /** [kind] = the treatment kind whose colour and marker the pill uses ("muted", "sensor", "now": neutral). */
    data class Look(
        val kind: String,
        val text: String,
        val short: String,
        val tonal: Boolean,
    )

    /** Kind of the Mute all pill (neutral colour, the "notifications off" bell). */
    const val MUTED = "muted"

    /** Whether the card draws an alert's or the pump's pill at [now] ([card] isn't null): not for a mute already over. */
    fun shows(
        s: CardStatus,
        p: PumpCard?,
        now: Long,
    ): Boolean = pumpKind(p, now) != null || runs(shown(s, p, now), now)

    /** Whether [s] has a pill at [now]: not for none, nor for a mute that has already ended. */
    private fun runs(
        s: CardStatus,
        now: Long,
    ): Boolean =
        when (s) {
            CardStatus.None -> false
            is CardStatus.Needed -> true
            is CardStatus.Taken -> s.until > now
            is CardStatus.Paused -> s.until > now
            is CardStatus.Muted -> s.until > now
        }

    /** The pill for [s] at [now]; null for none, and for a mute that has already ended (never "0m left"). */
    fun look(
        s: CardStatus,
        now: Long,
        w: CardWords,
    ): Look? = if (runs(s, now)) pill(s, now, w) else null

    private fun pill(
        s: CardStatus,
        now: Long,
        w: CardWords,
    ): Look? =
        when (s) {
            CardStatus.None -> {
                null
            }

            is CardStatus.Needed -> {
                if (s.lowSide) Look("carbs", w.eatCarbs, w.carbsShort, false) else Look("rapid", w.takeInsulin, w.insulinShort, false)
            }

            is CardStatus.Taken -> {
                left(s.treatment.id, s.until, now, w)
            }

            is CardStatus.Paused -> {
                val kind = if (s.lowSide) "carbs" else "rapid"
                if (s.until >= CardStatus.NEVER) Look(kind, w.muted, w.muted, true) else left(kind, s.until, now, w)
            }

            is CardStatus.Muted -> {
                if (s.until >= CardStatus.NEVER) {
                    Look(MUTED, w.muted, w.muted, true)
                } else {
                    Look(MUTED, w.mutedFor(leftMin(s.until, now)), w.muted, true)
                }
            }
        }

    /**
     * The action pill beside the value of a sensor past its end that still sends (the badge says since when, "−9m"), and
     * under "Sensor ended": where the new one is started
     * ([renew]: *Replace sensor* in Sukrara, *Replace in Libre app* with LibreLinkUp).
     */
    fun replaceSensor(
        w: CardWords,
        renew: SensorRenew = SensorRenew.HERE,
    ) = Look("sensor", w.replaceSensor(renew), w.replaceSensorShort, false)

    /**
     * The pill beside the last value of a sensor that has just ended (it said so itself): "Ended · Replace sensor".
     * An alert's pill wins over it (the action that matters now); it comes back once that one is gone.
     */
    fun sensorEnded(
        w: CardWords,
        renew: SensorRenew = SensorRenew.HERE,
    ) = Look("sensor", w.sensorEndedPill(renew), w.sensorEndedPillShort, false)

    /**
     * The sensor's pill for [face] (contracts/graph/sensor `pill`): past its end, ended with its last value or without one, or none.
     * [verb] = its one short word is the action (*Replace*), not *Sensor*: the notification's row, where nothing else says what to do.
     */
    fun sensor(
        face: GlucoseLook,
        w: CardWords,
        verb: Boolean = false,
    ): Look? =
        when {
            face.state == GlucoseLook.State.ENDED || face.pastEnd -> {
                replaceSensor(w, face.renew).let { if (verb) it.copy(short = w.replaceSensorVerb) else it }
            }

            face.ended -> {
                sensorEnded(w, face.renew)
            }

            else -> {
                null
            }
        }

    /** The pill over a scrolled chart. */
    fun backToNow(w: CardWords) = Look("now", w.backToNow, w.backToNow, false)

    /** The pump's action pills' kinds: red (insulin isn't going in) with the octagon or ❙❙, grey with the drop or the half-shield. */
    const val PUMP_STOP = "pump-stop"
    const val PUMP_OVER = "pump-over"
    const val PUMP_BG = "pump-bg"
    const val PUMP_LIMITED = "pump-limited"

    /** Whether [kind] is one of the pump's red pills (insulin isn't going in). */
    fun red(kind: String) = kind == PUMP_STOP || kind == PUMP_OVER

    /**
     * The pump's action pill for [p] at [now] (docs/50 "Pills: only for actions"; contracts/graph/status.json `pump`
     * cases), null = none: *Insulin flow blocked* (an occlusion) or *Delivery stopped* when the pump stopped itself;
     * *Insulin stopped* when a pause ran past its end; *Enter BG* when a fingerstick restores automation; *Automation
     * limited* only when she can restore it (the phone lost the pump, automation exited). Never on old data: a pump
     * state is never shown without its age (the shape strikes it).
     */
    fun pump(
        p: PumpCard?,
        now: Long,
        w: CardWords,
    ): Look? {
        val kind = pumpKind(p, now) ?: return null
        return when (kind) {
            PUMP_STOP -> {
                val blocked = p?.alarm == AlarmKind.Occlusion
                Look(
                    kind,
                    if (blocked) w.pillFlowBlocked else w.pillDeliveryStopped,
                    if (blocked) w.pillBlockedShort else w.pillStoppedShort,
                    false,
                )
            }

            PUMP_OVER -> {
                Look(kind, w.pillInsulinStopped, w.pillStoppedShort, false)
            }

            PUMP_BG -> {
                Look(kind, w.pillEnterBg, w.pillEnterBgShort, false)
            }

            else -> {
                Look(kind, w.pillLimited, w.pillLimitedShort, false)
            }
        }
    }

    /** The alarms that say what she can do about automation being limited: bring the pump near, turn it back on. */
    private val RESTORES = setOf(AlarmKind.PumpLinkLost, AlarmKind.AutomationExit)

    /** Which of the pump's action pills [p] asks for at [now] ([pump]); null = none. */
    private fun pumpKind(
        p: PumpCard?,
        now: Long,
    ): String? =
        when {
            p == null || !PumpSlots.live(p, now) -> null
            p.flow == PumpFlow.Stopped -> PUMP_STOP
            p.flow == PumpFlow.PauseOver -> PUMP_OVER
            p.alarm == AlarmKind.BgRequired -> PUMP_BG
            OverrideKind.Limited in p.overrides && p.alarm in RESTORES -> PUMP_LIMITED
            else -> null
        }

    /**
     * Whether [p]'s pump corrects highs by itself at [now], or could and nobody knows (contracts/alerts/SPEC.md §2
     * "Automatic doses"; docs/50 "Pills: only for actions"): its automation is *automatic* and insulin flows or the
     * algorithm holds it; or its source doesn't say its automation, or says one Sukrara doesn't know (#339); or its data, or
     * only its automation's, is older than the source's freshness, whatever it said last (a dose on top of the pump's own
     * would be a double one, #315). Fresh data that says limited (Safe Basal), manual, off, a pause or a stop: it doesn't, so
     * *Take insulin* shows. No card ([p] null): the hub answers for a pump nothing is heard of
     * (`GlucoseHubImpl.setPumpUnheard`).
     */
    private fun automatic(
        p: PumpCard?,
        now: Long,
    ): Boolean =
        when {
            p == null -> {
                false
            }

            !PumpSlots.live(p, now) -> {
                true
            }

            p.flow != PumpFlow.Flowing && p.flow != PumpFlow.Holding -> {
                false
            }

            now - (p.automationT ?: p.t) >= p.stale -> {
                true
            }

            else -> {
                when (p.automation) {
                    Automation.Limited, Automation.Manual, Automation.Off -> false
                    Automation.Automatic, Automation.Unknown, null -> true
                }
            }
        }

    /**
     * THE alert status whose pill the card draws: [s], or [CardStatus.None] while it draws the pump's pill or none. By what
     * she must do first: *Eat carbs*, then the pump's red pills (insulin isn't going in), then *Take insulin* (never while
     * the pump corrects by itself, or may: [automatic]), then the pump's grey ones, then a mute's countdown. Every place that
     * says or does the pill without drawing it (home's button, the notification's title, the watch) asks this, never the raw
     * status: a second dose on top of the pump's own must not be suggested anywhere.
     */
    fun shown(
        s: CardStatus,
        p: PumpCard?,
        now: Long,
    ): CardStatus {
        val needed = s as? CardStatus.Needed
        if (needed?.lowSide == false && automatic(p, now)) return CardStatus.None
        val pump = pumpKind(p, now) ?: return s
        val alertFirst = needed != null && (needed.lowSide || !red(pump))
        return if (alertFirst) s else CardStatus.None
    }

    /** The card's one pill: the alert's ([look] of [shown]), else the pump's ([pump]); null = none. */
    fun card(
        s: CardStatus,
        p: PumpCard?,
        now: Long,
        w: CardWords,
    ): Look? = look(shown(s, p, now), now, w) ?: pump(p, now, w)

    /** Minutes left of a mute ending at [until]: partial minutes round up ("1m" to the end). */
    private fun leftMin(
        until: Long,
        now: Long,
    ) = ((until - now).coerceAtLeast(0) + 59) / 60

    private fun left(
        kind: String,
        until: Long,
        now: Long,
        w: CardWords,
    ) = Look(kind, w.timeLeft(leftMin(until, now)), w.shortDuration(until - now, up = true), true)

    /** Material Symbols "notifications_paused" and "notifications_off" (Apache 2.0). */
    private val bellPaused: Path by lazy {
        PathParser.createPathFromPathData(
            "M370-320h220v-72H480l110-136v-72H370v72h110L370-392v72ZM160-200v-80h80v-280q0-83 50-147.5T420-792v-28q0-25 " +
                "17.5-42.5T480-880q25 0 42.5 17.5T540-820v28q80 20 130 84.5T720-560v280h80v80H160Zm320-300Zm0 420q-33 0-56.5-" +
                "23.5T400-160h160q0 33-23.5 56.5T480-80ZM320-280h320v-280q0-66-47-113t-113-47q-66 0-113 47t-47 113v280Z",
        )
    }
    private val bellOff: Path by lazy {
        PathParser.createPathFromPathData(
            "M160-200v-80h80v-280q0-33 8.5-65t25.5-61l60 60q-7 16-10.5 32.5T320-560v280h248L56-792l56-56 736 736-56 56-146-" +
                "144H160Zm560-154-80-80v-126q0-66-47-113t-113-47q-26 0-50 8t-44 24l-58-58q20-16 43-28t49-18v-28q0-25 17.5-" +
                "42.5T480-880q25 0 42.5 17.5T540-820v28q80 20 130 84.5T720-560v206Zm-276-50Zm36 324q-33 0-56.5-23.5T400-160h160" +
                "q0 33-23.5 56.5T480-80Zm33-481Z",
        )
    }

    private fun bell(
        cv: Canvas,
        x: Float,
        y: Float,
        size: Float,
        color: Int,
        off: Boolean,
    ) {
        Glyphs.drawCentred(cv, if (off) bellOff else bellPaused, RectF(x, y, x + size, y + size), size, color)
    }

    /** A pump pill's icon in [box]: the octagon, ❙❙, the drop, the half-shield. */
    private fun pumpIcon(
        cv: Canvas,
        kind: String,
        box: RectF,
        color: Int,
    ) {
        val k = box.width() * 0.08f
        when (kind) {
            PUMP_STOP -> PumpSlots.glyph(cv, true, box, color)
            PUMP_BG -> PumpSlots.glyph(cv, false, box, color)
            PUMP_OVER -> PumpSlots.icon(cv, OverrideKind.Paused, RectF(box.left + k, box.top + k, box.right - k, box.bottom - k), color)
            else -> PumpSlots.icon(cv, OverrideKind.Limited, box, color)
        }
    }

    private class Paints(
        val bg: Int,
        val fg: Int,
        val text: Paint,
    )

    /** The pill's colours on [ground] ([PillContrast]: null = the palette's own surface). */
    internal fun colors(
        look: Look,
        dark: Boolean,
        ground: Int?,
    ): PillContrast.Colors {
        val c =
            when {
                red(look.kind) -> GraphPalette.of(dark).low
                else -> TreatmentMarks.color(TreatmentMarks.palette(dark), look.kind)
            }
        val bg = if (look.tonal) TreatmentMarks.tonalTint(c, dark) else c
        val fg = if (look.tonal) TreatmentMarks.tonalInk(look.kind, dark) else TreatmentMarks.onColor(dark)
        return PillContrast.of(bg, fg, ground ?: GraphPalette.of(dark).bg, boundary = !look.tonal)
    }

    private fun paints(
        look: Look,
        h: Float,
        dark: Boolean,
        ground: Int? = null,
    ): Paints {
        val (bg, fg) = colors(look, dark, ground)
        val text =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = fg
                textSize = h * 0.56f
                typeface = Typeface.create(Typeface.DEFAULT, 600, false)
            }
        return Paints(bg, fg, text)
    }

    /** Width of the pill [h] px tall with its full ([short] = short) words. */
    internal fun width(
        look: Look,
        h: Float,
        dark: Boolean,
        short: Boolean = false,
    ): Float = h * 0.4f + h * 0.62f + h * 0.25f + paints(look, h, dark).text.measureText(if (short) look.short else look.text) + h * 0.45f

    /**
     * Draw the pill [h] px tall at ([x], [y]), at most [maxW] wide: full words, short words, or only the icon in a
     * circle. Returns the width used, 0 if not even the circle fits. [ground] = what it sits on ([CardStyle.ground];
     * null = the palette's surface): [PillContrast] keeps it legible there.
     */
    internal fun draw(
        cv: Canvas,
        x: Float,
        y: Float,
        h: Float,
        maxW: Float,
        look: Look,
        dark: Boolean,
        ground: Int? = null,
    ): Float {
        val p = paints(look, h, dark, ground)
        val words =
            when {
                width(look, h, dark) <= maxW -> look.text
                width(look, h, dark, short = true) <= maxW -> look.short
                h <= maxW -> null
                else -> return 0f
            }
        val icon = h * 0.62f
        val w = if (words == null) h else h * 0.4f + icon + h * 0.25f + p.text.measureText(words) + h * 0.45f
        cv.drawRoundRect(RectF(x, y, x + w, y + h), h / 2, h / 2, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = p.bg })
        val ix = if (words == null) x + (h - icon) / 2 else x + h * 0.4f
        if (look.tonal) {
            bell(cv, ix, y + (h - icon) / 2, icon, p.fg, off = look.kind == MUTED)
        } else if (look.kind.startsWith("pump-")) {
            pumpIcon(cv, look.kind, RectF(ix, y + (h - icon) / 2, ix + icon, y + (h + icon) / 2), p.fg)
        } else {
            TreatmentMarks.marker(cv, look.kind, ix + icon / 2, y + h / 2, icon * 0.42f, p.fg)
        }
        if (words != null) {
            val fm = p.text.fontMetrics
            cv.drawText(words, ix + icon + h * 0.25f, y + h / 2 - (fm.ascent + fm.descent) / 2, p.text)
        }
        return w
    }
}
