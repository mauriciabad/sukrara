// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.core.graphics.PathParser
import app.mauri.sukrara.core.graph.R
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.pump.AlarmKind
import app.mauri.sukrara.core.model.pump.BolusEnd
import app.mauri.sukrara.core.model.pump.BolusPhase
import app.mauri.sukrara.core.model.pump.MealSize
import app.mauri.sukrara.core.model.pump.PumpAlarm
import app.mauri.sukrara.core.model.pump.PumpBolusDetail
import app.mauri.sukrara.core.model.pump.PumpStatus
import java.time.Instant
import kotlin.math.abs
import kotlin.math.max

/**
 * A treatment-row entry's own look (docs/50 "Treatments"; the Mac's `MarkLook` the same ids): a bolus the pump hasn't
 * confirmed (the 3-2-1 ball pile, "1.5u?") and a meal announced by size (the level: a plate ring filled a third, two
 * thirds or full, its word as the label). It takes [kind]'s colour, settings and label order.
 */
enum class MarkLook(
    val id: String,
) {
    UNCONFIRMED("unconfirmed"),
    MEAL_LESS("meal-less"),
    MEAL_USUAL("meal-usual"),
    MEAL_MORE("meal-more"),
    ;

    /** The treatment kind it stands beside: insulin for the pile, carbs for a meal. */
    val kind: String get() = if (this == UNCONFIRMED) "rapid" else "carbs"

    companion object {
        fun of(id: String?): MarkLook? = entries.firstOrNull { it.id == id }

        fun meal(s: MealSize) =
            when (s) {
                MealSize.Less -> MEAL_LESS
                MealSize.Usual -> MEAL_USUAL
                MealSize.More -> MEAL_MORE
            }
    }
}

/**
 * What the pump puts on the treatment row that isn't a treatment: never counted, never in the last-treatment slot,
 * never quiets an alert (no alert rule reads the pump), no mute line. [units]: the pile's amount (null = unknown).
 */
data class PumpEntry(
    val id: String,
    val t: Long,
    val look: MarkLook,
    val units: Double? = null,
)

/** A pump alarm's icon on the treatment row: only what the curve can't show (docs/50 "The chart"). */
enum class AlarmIcon(
    val id: String,
    /** Which merges into which: the most serious wins. */
    val rank: Int,
) {
    /** Insulin stopped going in (red octagon). */
    STOPPED("stopped", 2),

    /** The sensor's signal lost (radio waves struck through). */
    SIGNAL("signal", 1),

    /** The automation asks for something: a fingerstick, it left (shield struck through). */
    AUTOMATION("automation", 0),
    ;

    companion object {
        /**
         * The icon of an alarm kind; null = none (lows, highs and care are the curve and the badges; a lost link fills
         * back or shows as automation limited).
         */
        fun of(k: AlarmKind): AlarmIcon? =
            when (k) {
                AlarmKind.DeliveryStopped, AlarmKind.Occlusion, AlarmKind.InsulinEmpty, AlarmKind.BatteryEmpty,
                AlarmKind.SiteDetached, AlarmKind.PodExpired,
                -> STOPPED

                AlarmKind.SensorSignal -> SIGNAL

                AlarmKind.BgRequired, AlarmKind.AutomationExit -> AUTOMATION

                AlarmKind.InsulinLow, AlarmKind.BatteryLow, AlarmKind.PumpLinkLost, AlarmKind.Other -> null
            }
    }
}

/** An alarm on the chart: when it was raised, and its icon. */
data class ChartAlarm(
    val t: Long,
    val icon: AlarmIcon,
)

/**
 * THE pump's marks on the treatment row (contracts/graph/pump/marks.json; the Mac's `PumpMarks` the same): its entries
 * beside the treatments, carbs riding on a bolus, and the alarm icons.
 */
object PumpMarks {
    /** Carbs this close to a bolus draw no marker of their own: the ▼ stands for both (their label stays). */
    const val RIDE_S = 180L

    /** An alarm icon's size (dp), and the room it keeps from a marker. */
    const val ICON_DP = 9f

    /**
     * The pump's entries: its bolus details the pump can't say went in ([PumpBolusDetail.unconfirmed]: CareLink's
     * `UNDETERMINED`), each with its own id, and the status's bolus when the pump doesn't know whether it went in; the
     * meal she announced with the status's bolus. Never treatments: drawn only.
     */
    fun entries(
        st: PumpStatus,
        boluses: List<PumpBolusDetail> = emptyList(),
    ): List<PumpEntry> {
        val out = ArrayList<PumpEntry>()
        for (d in boluses) {
            if (d.unconfirmed) {
                out +=
                    PumpEntry(d.treatment ?: "pump-bolus-${d.record}", d.t, MarkLook.UNCONFIRMED, d.programmed ?: d.delivered)
            }
        }
        val b = st.bolus ?: return out
        if ((b.phase == BolusPhase.Uncertain || b.ended == BolusEnd.Uncertain) && out.none { it.t == b.t }) {
            out += PumpEntry("pump-bolus-${b.t}", b.t, MarkLook.UNCONFIRMED, b.programmed ?: b.delivered)
        }
        b.meal?.let { out += PumpEntry("pump-meal-${b.t}", b.t, MarkLook.meal(it)) }
        return out
    }

    /** Every alarm with an icon, oldest first (the status's newest too, once). */
    fun alarms(
        alarms: List<PumpAlarm>,
        status: PumpAlarm?,
    ): List<ChartAlarm> {
        val all = if (status != null && alarms.none { it.kind == status.kind && it.t == status.t }) alarms + status else alarms
        return all
            .mapNotNull { a -> AlarmIcon.of(a.kind)?.let { ChartAlarm(a.t, it) } }
            .sortedWith(compareBy<ChartAlarm> { it.t }.thenByDescending { it.icon.rank })
    }

    /**
     * The treatments with the pump's entries among them (an entry replaces a treatment with its id), and each entry's
     * look by id. An entry is a treatment only for the row's layout: it is never stored, synced or given to an alert.
     */
    fun marks(
        treatments: List<Treatment>,
        entries: List<PumpEntry>,
    ): Pair<List<Treatment>, Map<String, MarkLook>> {
        if (entries.isEmpty()) return treatments to emptyMap()
        val ids = entries.map { it.id }.toSet()
        val added =
            entries.map {
                Treatment(
                    id = it.id,
                    kind = if (it.look.kind == "rapid") TreatmentKind.RapidInsulin else TreatmentKind.Carbs,
                    amount = it.units ?: 0.0,
                    at = Instant.ofEpochSecond(it.t),
                    modifiedAt = Instant.ofEpochSecond(it.t),
                    origin = TreatmentOrigin.Phone,
                )
            }
        return treatments.filter { it.id !in ids } + added to entries.associate { it.id to it.look }
    }

    /** Whether carbs [m] ride on a bolus (insulin, a pile too) among [list]: no marker of their own. */
    fun rides(
        m: Treatment,
        list: List<Treatment>,
        looks: Map<String, MarkLook>,
    ): Boolean {
        if (m.k != "carbs" || looks.containsKey(m.id)) return false
        return list.any { it.k == "rapid" && !it.deleted && abs(it.t - m.t) <= RIDE_S }
    }

    /** One placed icon: its centre's x (px) and its icon. */
    data class Placed(
        val x: Float,
        val icon: AlarmIcon,
    )

    /**
     * Where the icons go on a plot [left]..[right] ([x] places a time): each centred on its time, kept inside the plot;
     * one closer than an icon (+ 1 dp) to the one before merges into it (the most serious wins); each moved right, clear
     * of the row's markers at [avoid].
     */
    fun place(
        alarms: List<ChartAlarm>,
        x: (Long) -> Float,
        left: Float,
        right: Float,
        avoid: List<Float>,
        d: Float,
    ): List<Placed> {
        val s = ICON_DP * d
        val out = ArrayList<Placed>()
        for (a in alarms) {
            var px = x(a.t).coerceAtLeast(left + s / 2).coerceAtMost(right - s / 2)
            val g = out.lastOrNull()
            if (g != null && px - g.x < s + 1 * d) {
                if (a.icon.rank > g.icon.rank) out[out.size - 1] = g.copy(icon = a.icon)
                continue
            }
            repeat(6) {
                val m = avoid.firstOrNull { abs(it - px) < s * 1.05f - 0.01f * d } ?: return@repeat
                px = m + s * 1.05f
            }
            out += Placed(px.coerceAtMost(right - s / 2), a.icon)
        }
        return out
    }

    /**
     * Material Symbols Rounded, filled (Apache 2.0; viewBox 0 -960 960 960; the Mac's `PumpMarks` the same): `report`
     * (the octagon), `sensors_off`, `remove_moderator`.
     */
    private val PATHS =
        mapOf(
            AlarmIcon.STOPPED to
                "M480-280q17 0 28.5-11.5T520-320q0-17-11.5-28.5T480-360q-17 0-28.5 11.5T440-320q0 17 11.5 28.5T480-280Zm0-160q17 0 28.5-11.5T520-480v-160q0-17-11.5-28.5T480-680q-17 0-28.5 11.5T440-640v160q0 17 11.5 28.5T480-440ZM363-120q-16 0-30.5-6T307-143L143-307q-11-11-17-25.5t-6-30.5v-234q0-16 6-30.5t17-25.5l164-164q11-11 25.5-17t30.5-6h234q16 0 30.5 6t25.5 17l164 164q11 11 17 25.5t6 30.5v234q0 16-6 30.5T817-307L653-143q-11 11-25.5 17t-30.5 6H363Z",
            AlarmIcon.SIGNAL to
                "M763-84 325-521q-2 10-3.5 20t-1.5 21q0 23 6 43.5t17 38.5q9 14 8.5 31T339-338q-12 12-29 11.5T284-341q-21-29-32.5-65T240-480q0-28 6-54t17-49l-59-59q-21 36-32.5 76.5T160-480q0 56 17 105.5t49 89.5q11 14 11 30.5T225-226q-12 12-29 11.5T168-229q-42-52-65-115.5T80-480q0-62 17.5-117T146-700l-63-63q-12-12-12-28.5T83-820q12-12 28.5-12t28.5 12l680 680q12 12 12 28t-12 28q-12 12-28.5 12T763-84Zm27-214q-14-8-18.5-24t2.5-31q13-29 19.5-61t6.5-66q0-56-17-105.5T734-675q-11-14-11.5-30.5T734-734q12-12 29.5-11.5T792-731q42 51 65 115t23 136q0 45-9.5 87.5T843-312q-7 14-23 18t-30-4Zm-125-93q-17-4-25.5-17.5T635-439q2-10 3.5-20t1.5-21q0-23-6-43.5T617-562q-9-14-8-31t13-29q12-12 28-11.5t26 14.5q21 29 32.5 64.5T720-480q0 15-1.5 30t-5.5 29q-4 16-17.5 25t-30.5 5Z",
            AlarmIcon.AUTOMATION to
                "M800-705v189q0 33-5 65.5T780-386q-4 12-13 20t-20 10q-11 2-22.5-.5T703-369L316-758q-6-6-9-13t-3-15q0-12 6.5-22.5T330-824l122-45q14-5 28-5t28 5l240 90q23 9 37.5 29t14.5 45ZM662-186q-33 35-72.5 59T505-88q-6 2-12 3t-13 1q-4 0-25-4-135-45-215-166.5T160-516v-172l-76-76q-11-11-11-28t11-28q11-11 28-11t28 11l680 680q11 11 11 28t-11 28q-11 11-28 11t-28-11L662-186Z",
        )

    private val parsed: Map<AlarmIcon, Path> by lazy {
        PATHS.mapValues { (_, d) -> PathParser.createPathFromPathData(d).apply { fillType = Path.FillType.EVEN_ODD } }
    }

    /**
     * The icons placed by [place], centred on [cy]: each cuts a disc out of what's under it (a marker, the grid), then
     * draws its ink 0.9 of the icon tall: the stop in the low red, the others in the soft ink.
     */
    fun draw(
        cv: Canvas,
        placed: List<Placed>,
        cy: Float,
        pal: GraphPalette,
        d: Float,
    ) {
        val s = ICON_DP * d
        val cut = Paint(Paint.ANTI_ALIAS_FLAG).apply { blendMode = BlendMode.DST_OUT }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        for (p in placed) {
            cv.drawCircle(p.x, cy, s * 0.62f, cut)
            val path = parsed[p.icon] ?: continue
            val ink = RectF()
            path.computeBounds(ink, true)
            val k = s * 0.9f / max(max(ink.width(), ink.height()), 1f)
            cv.save()
            cv.translate(p.x - ink.centerX() * k, cy - ink.centerY() * k)
            cv.scale(k, k)
            fill.color = if (p.icon == AlarmIcon.STOPPED) pal.low else pal.inkSoft
            cv.drawPath(path, fill)
            cv.restore()
        }
    }

    /** A meal's size as drawn under its icon ("less", "usual", "more"). */
    fun mealWord(
        look: MarkLook,
        w: CardWords,
    ): String? =
        when (look) {
            MarkLook.MEAL_LESS -> w.string(R.string.meal_less)
            MarkLook.MEAL_USUAL -> w.string(R.string.meal_usual)
            MarkLook.MEAL_MORE -> w.string(R.string.meal_more)
            MarkLook.UNCONFIRMED -> null
        }
}
