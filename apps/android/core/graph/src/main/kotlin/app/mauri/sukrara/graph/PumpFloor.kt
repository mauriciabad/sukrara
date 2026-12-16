// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import app.mauri.sukrara.core.model.pump.AutoSlot
import app.mauri.sukrara.core.model.pump.Automation
import app.mauri.sukrara.core.model.pump.BolusPhase
import app.mauri.sukrara.core.model.pump.DeliveryInterval
import app.mauri.sukrara.core.model.pump.DeliveryKind
import app.mauri.sukrara.core.model.pump.IobPoint
import app.mauri.sukrara.core.model.pump.ModeKind
import app.mauri.sukrara.core.model.pump.PumpBolus
import app.mauri.sukrara.core.model.pump.PumpBolusDetail
import app.mauri.sukrara.core.model.pump.PumpFeed
import app.mauri.sukrara.core.model.pump.PumpMode
import app.mauri.sukrara.core.model.pump.PumpRate
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.PumpStatus
import app.mauri.sukrara.core.model.pump.SuspendWhy
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * A stretch of the floor line (docs/50 "The chart"): only what isn't normal, each with its icon. [STOPPED] is also a
 * pause that ran past its set end; [FLOWING] is drawn only when *Insulin flowing* is on (off by default).
 */
enum class FloorKind(
    val id: String,
) {
    FLOWING("flowing"),
    HOLDING("holding"),
    PAUSED("paused"),
    STOPPED("stopped"),
    LIMITED("limited"),
    MANUAL("manual"),
    MORE("more"),
    LESS("less"),
    SLEEP("sleep"),
}

/**
 * One segment of the floor line, [start]…[end] epoch s. [icon] = the state first shows here (not a mode resuming after
 * a pause inside it): its icon goes at its start. [percent] = a manual temp basal's share of the scheduled basal.
 */
data class FloorSegment(
    val kind: FloorKind,
    val start: Long,
    val end: Long,
    val icon: Boolean,
    val percent: Int? = null,
)

/** An extended bolus's slow part: from its ▼ to the slow part's end (its set end while it runs, else where it ended). */
data class ExtendedSpan(
    val start: Long,
    val end: Long,
    val running: Boolean,
)

/**
 * One state's own time, [start]…[end] epoch s: states overlap (a pause inside sport); the mode bands pick one by rank
 * ([PumpBands.resolve]). The Mac's `StateSpan`.
 */
data class StateSpan(
    val kind: FloorKind,
    val start: Long,
    val end: Long,
)

/**
 * What the chart draws of the pump (docs/54 G3, G4, G5): the pump's own active insulin as stored (a gap stays a gap),
 * the floor line's segments, the extended boluses' stretches, every state's own spans (the mode bands), its entries on
 * the treatment row (an unconfirmed bolus, an announced meal) and the alarms with an icon there, decided once from the
 * hub's state ([PumpFloor.chart]).
 */
data class PumpChart(
    val iob: List<IobPoint> = emptyList(),
    val floor: List<FloorSegment> = emptyList(),
    val extended: List<ExtendedSpan> = emptyList(),
    val states: List<StateSpan> = emptyList(),
    val entries: List<PumpEntry> = emptyList(),
    val alarms: List<ChartAlarm> = emptyList(),
)

/**
 * THE floor line (contracts/graph/pump/floor.json; the Mac's PumpFloor the same): the hub's intervals, modes, automatic
 * doses and status → segments, and their layout on a plot.
 */
object PumpFloor {
    /** The pump holds basal back only from this long on (three whole empty 5-min slots: [PumpRate.HOLD_S]). */
    const val HOLD_S = PumpRate.HOLD_S

    fun chart(
        state: PumpState,
        now: Long,
    ): PumpChart {
        val st = state.status ?: return PumpChart(state.iob, alarms = PumpMarks.alarms(state.alarms, null))
        val decided = decide(st, state.slots, state.intervals, state.modes, state.iob, now)
        return PumpChart(
            iob = state.iob,
            floor = decided.first,
            extended = extended(st.bolus, now, state.boluses),
            states = decided.second,
            entries = PumpMarks.entries(st, state.boluses),
            alarms = PumpMarks.alarms(state.alarms, st.alarm),
        )
    }

    /**
     * The extended boluses' slow parts: the status's (running, or finished with its slow part) and the older ones its
     * stored bolus details say (from the bolus's time over its minutes; one at the status's bolus time is the status's).
     */
    fun extended(
        b: PumpBolus?,
        now: Long,
        boluses: List<PumpBolusDetail> = emptyList(),
    ): List<ExtendedSpan> {
        val own = status(b, now)
        val stored =
            boluses.mapNotNull { d ->
                val min = d.extMinutes?.takeIf { it > 0 && (d.extUnits ?: 0.0) > 0 } ?: return@mapNotNull null
                if (b != null && d.t == b.t) return@mapNotNull null
                val end = d.t + min * 60L
                ExtendedSpan(d.t, end, running = d.ended == null && end > now)
            }
        return (stored + own).sortedBy { it.start }
    }

    private fun status(
        b: PumpBolus?,
        now: Long,
    ): List<ExtendedSpan> {
        val min = b?.extMinutes ?: return emptyList()
        val end = b.end ?: return emptyList()
        if (min <= 0) return emptyList()
        val start = end - min * 60L
        return when (b.phase) {
            BolusPhase.Extended -> listOf(ExtendedSpan(start, end, running = end > now))
            BolusPhase.Finished -> listOf(ExtendedSpan(start, max(start, min(end, b.t)), running = false))
            else -> emptyList()
        }
    }

    /** What decides one piece of time: its kind, the start of the state behind it, a manual temp's percent. */
    private data class Piece(
        val kind: FloorKind?,
        val origin: Long,
        val percent: Int?,
        val inferred: Boolean = false,
    )

    /**
     * The floor line's segments, oldest first, from the first data to [now]. In order: stopped (a stop, a fault), a
     * pause past its set end (red too), paused, automation limited, manual (with a temp's %), more insulin, less
     * insulin, sleep, the pump holding basal back (its own suspend before a low or by the controller, or no automatic
     * insulin while it runs automatically; only from [HOLD_S]), insulin flowing where data is known; nothing where
     * nothing is known.
     */
    fun segments(
        status: PumpStatus,
        slots: List<AutoSlot>,
        intervals: List<DeliveryInterval>,
        modes: List<PumpMode>,
        iob: List<IobPoint>,
        now: Long,
    ): List<FloorSegment> = decide(status, slots, intervals, modes, iob, now).first

    /**
     * The floor line's segments ([segments]) and every state's own spans (contracts/graph/pump/bands.json "states"): a
     * piece of time lists each state running in it, in the floor's order; the floor takes the first, the bands every
     * one (holding only where the floor shows it: 15 min and more, nothing else running).
     */
    internal fun decide(
        status: PumpStatus,
        slots: List<AutoSlot>,
        intervals: List<DeliveryInterval>,
        modes: List<PumpMode>,
        iob: List<IobPoint>,
        now: Long,
    ): Pair<List<FloorSegment>, List<StateSpan>> {
        val none = emptyList<FloorSegment>() to emptyList<StateSpan>()
        val oldest =
            listOfNotNull(
                iob.minOfOrNull { it.t },
                slots.minOfOrNull { it.start },
                intervals.minOfOrNull { it.start },
                modes.minOfOrNull { it.start },
            ).minOrNull() ?: return none
        if (oldest >= now) return none
        // at most what the hub keeps: a state that began long ago and never ended (a source's wrong clock, an end that
        // never came) would otherwise cost a piece per 5 minutes since then, at every start, until the memory ran out (#315)
        val first = max(oldest, now - PumpFeed.KEEP_S)
        val last = max(first, min(now, status.t))
        val auto = status.automation
        val cuts = sortedSetOf(first, now, last)
        var s = PumpRate.slotOf(first) + PumpRate.SLOT_S
        while (s < now) {
            cuts += s
            s += PumpRate.SLOT_S
        }

        fun cut(t: Long?) {
            if (t != null && t > first && t < now) cuts += t
        }
        modes.forEach {
            cut(it.start)
            cut(it.end)
            cut(it.expectedEnd)
        }
        intervals.forEach {
            cut(it.start)
            cut(it.end)
            cut(it.expectedEnd)
        }
        cut(auto?.since)
        val bySlot = slots.associateBy { it.start }
        val iobSlots = iob.mapTo(HashSet()) { PumpRate.slotOf(it.t) }
        val ivs = intervals.sortedBy { it.start }
        var next = 0
        val active = ArrayList<DeliveryInterval>()
        var seenInsulin = false
        val pieces = ArrayList<Pair<Pair<Long, Long>, Piece>>()
        val spans = HashMap<FloorKind, MutableList<StateSpan>>()
        val times = cuts.toList()
        for (i in 0 until times.size - 1) {
            val a = times[i]
            val b = times[i + 1]
            if (b <= a) continue
            // the middle, doubled to stay whole
            val m2 = a + b
            while (next < ivs.size && 2 * ivs[next].start <= m2) active += ivs[next++]
            active.removeAll { 2 * (it.end ?: now) <= m2 }
            val runningModes = modes.filter { 2 * it.start <= m2 && 2 * modeEnd(it, now) > m2 }
            val slot = PumpRate.slotOf(m2 / 2)
            val insulin = (bySlot[slot]?.units ?: 0.0) > 0 || active.any { it.kind != DeliveryKind.Suspended && (it.rate ?: 0.0) > 0 }
            val known =
                2 * last > m2 && (slot in iobSlots || slot in bySlot || active.any { it.rate != null || it.kind == DeliveryKind.Suspended })
            val all = classify(m2, runningModes, active, auto, insulin, known, seenInsulin)
            if (insulin && known) seenInsulin = true
            pieces += (a to b) to all[0]
            for (k in all.mapNotNullTo(HashSet()) { it.kind }) {
                if (k == FloorKind.HOLDING || k == FloorKind.FLOWING) continue
                val list = spans.getOrPut(k) { ArrayList() }
                val l = list.lastOrNull()
                if (l != null && l.end == a) list[list.size - 1] = l.copy(end = b) else list += StateSpan(k, a, b)
            }
        }
        // merge, then the holding rule: a hold shorter than HOLD_S is insulin flowing
        var segs = merge(pieces)
        val runs = holdRuns(segs)
        segs =
            segs.mapIndexed { i, (span, p) ->
                if (p.kind == FloorKind.HOLDING && runs[i] < HOLD_S) span to p.copy(kind = FloorKind.FLOWING) else span to p
            }
        segs = merge(segs)
        // each state wears its icon once, where it first shows: not where it resumes after a pause inside it, nor on a
        // new percent of the same manual stretch; a state that began hidden under another shows it where it appears
        val out = ArrayList<FloorSegment>()
        val shown = HashSet<Pair<FloorKind, Long>>()
        for ((i, e) in segs.withIndex()) {
            val (span, p) = e
            val kind = p.kind ?: continue
            val prev = segs.getOrNull(i - 1)
            val resumes = prev != null && prev.first.second == span.first && prev.second.kind == kind
            val icon = kind != FloorKind.FLOWING && !resumes && shown.add(kind to p.origin)
            out += FloorSegment(kind, span.first, span.second, icon, p.percent)
        }
        val holds = out.filter { it.kind == FloorKind.HOLDING }.map { StateSpan(FloorKind.HOLDING, it.start, it.end) }
        val states = PumpBands.RANK.flatMap { k -> if (k == FloorKind.HOLDING) holds else spans[k].orEmpty() }
        return out to states
    }

    /** A mode runs until its end; a non-pause mode also stops at its set end; a running one until [now]. */
    private fun modeEnd(
        m: PumpMode,
        now: Long,
    ): Long = m.end ?: (if (m.kind != ModeKind.Pause) m.expectedEnd else null) ?: now

    /** Every state running at [m2] (doubled), in the floor's order: its first is the floor line's piece. */
    private fun classify(
        m2: Long,
        modes: List<PumpMode>,
        ivs: List<DeliveryInterval>,
        auto: app.mauri.sukrara.core.model.pump.PumpAutomation?,
        insulin: Boolean,
        known: Boolean,
        seenInsulin: Boolean,
    ): List<Piece> {
        fun mode(k: ModeKind) = modes.firstOrNull { it.kind == k }

        fun suspended(vararg why: SuspendWhy?) = ivs.firstOrNull { it.kind == DeliveryKind.Suspended && it.why in why }
        val out = ArrayList<Piece>()
        mode(ModeKind.Stopped)?.let { out += Piece(FloorKind.STOPPED, it.start, null) }
        suspended(SuspendWhy.Fault)?.let { out += Piece(FloorKind.STOPPED, it.start, null) }
        val pause = mode(ModeKind.Pause)
        val byHer = suspended(SuspendWhy.Person, null)
        val pauseOver = pause?.expectedEnd?.takeIf { 2 * it <= m2 }
        val byHerOver = byHer?.expectedEnd?.takeIf { 2 * it <= m2 }
        pauseOver?.let { out += Piece(FloorKind.STOPPED, it, null) }
        byHerOver?.let { out += Piece(FloorKind.STOPPED, it, null) }
        if (pause != null && pauseOver == null) out += Piece(FloorKind.PAUSED, pause.start, null)
        if (byHer != null && byHerOver == null) out += Piece(FloorKind.PAUSED, byHer.start, null)
        val since = auto?.since
        val stateNow = since != null && 2 * since <= m2
        mode(ModeKind.Limited)?.let { out += Piece(FloorKind.LIMITED, it.start, null) }
        if (stateNow && auto?.state == Automation.Limited) out += Piece(FloorKind.LIMITED, since!!, null)
        val temp = ivs.firstOrNull { it.kind == DeliveryKind.Temp && it.percent != null }
        mode(ModeKind.Manual)?.let { out += Piece(FloorKind.MANUAL, it.start, (it.percent ?: temp?.percent)?.roundToInt()) }
        if (stateNow && (auto?.state == Automation.Manual || auto?.state == Automation.Off)) {
            out += Piece(FloorKind.MANUAL, since!!, temp?.percent?.roundToInt())
        }
        mode(ModeKind.More)?.let { out += Piece(FloorKind.MORE, it.start, null) }
        mode(ModeKind.Less)?.let { out += Piece(FloorKind.LESS, it.start, null) }
        mode(ModeKind.Sleep)?.let { out += Piece(FloorKind.SLEEP, it.start, null) }
        suspended(SuspendWhy.Low, SuspendWhy.Controller)?.let { out += Piece(FloorKind.HOLDING, it.start, null) }
        // automatic at this time: the state now since it began, else (before it) assumed automatic
        val automatic =
            when {
                auto == null -> false
                auto.state == Automation.Automatic -> true
                else -> since != null && 2 * since > m2
            }
        if (known && !insulin && automatic && seenInsulin) out += Piece(FloorKind.HOLDING, 0, null, inferred = true)
        out += Piece(if (known) FloorKind.FLOWING else null, 0, null)
        return out
    }

    private fun merge(pieces: List<Pair<Pair<Long, Long>, Piece>>): List<Pair<Pair<Long, Long>, Piece>> {
        val out = ArrayList<Pair<Pair<Long, Long>, Piece>>()
        for ((span, p) in pieces) {
            val l = out.lastOrNull()
            if (l != null && l.first.second == span.first && l.second.kind == p.kind && l.second.percent == p.percent &&
                (l.second.origin == p.origin || p.kind == FloorKind.HOLDING || p.kind == FloorKind.FLOWING || p.kind == null)
            ) {
                out[out.size - 1] = (l.first.first to span.second) to l.second
            } else {
                // a hold the pump didn't state starts where the run starts
                out += span to if (p.inferred) p.copy(origin = span.first) else p
            }
        }
        return out
    }

    /** For each segment, the length of the run of holding segments it is in. */
    private fun holdRuns(segs: List<Pair<Pair<Long, Long>, Piece>>): LongArray {
        val out = LongArray(segs.size)
        var i = 0
        while (i < segs.size) {
            if (segs[i].second.kind != FloorKind.HOLDING) {
                i++
                continue
            }
            var j = i
            while (j + 1 < segs.size && segs[j + 1].second.kind == FloorKind.HOLDING && segs[j + 1].first.first == segs[j].first.second) j++
            for (k in i..j) out[k] = segs[j].first.second - segs[i].first.first
            i = j + 1
        }
        return out
    }

    // MARK: layout

    /** The icon's slot (dp): its box is this square, sitting on the line. */
    const val ICON_DP = 10f

    /** The line's thickness (dp). */
    const val THICK_DP = 2.5f

    /** A drawn segment: [a]…[b] px, its icon's left edge (null = none). */
    data class Drawn(
        val kind: FloorKind,
        val a: Float,
        val b: Float,
        val percent: Int?,
        val iconX: Float?,
    )

    /** A drawn extended stretch: [a]…[b] px; [running] = a chevron at [b], else a tick. */
    data class Stretch(
        val a: Float,
        val b: Float,
        val running: Boolean,
    )

    /**
     * The segments of the window [from]…[end] on a plot [left]…[right] px ([d] px per dp): clipped to the plot, a pause
     * or stop at least 2.5 dp wide, each icon at its start or pushed right past the one before (never past its own
     * end); a segment cut by the window's start shows its icon there. [flow] = insulin flowing drawn.
     */
    fun layout(
        segs: List<FloorSegment>,
        from: Long,
        end: Long,
        left: Float,
        right: Float,
        d: Float,
        flow: Boolean,
    ): List<Drawn> {
        val span = max(1L, end - from).toFloat()

        fun x(t: Long) = left + (t - from) / span * (right - left)
        val gh = ICON_DP * d
        var lastEnd = Float.NEGATIVE_INFINITY
        val out = ArrayList<Drawn>()
        for (s in segs) {
            if (s.end <= from || s.start >= end) continue
            if (s.kind == FloorKind.FLOWING && !flow) continue
            if (x(s.end) <= left + 0.5f * d) continue
            var a = max(left, x(s.start))
            var b = min(right, x(s.end))
            if ((s.kind == FloorKind.PAUSED || s.kind == FloorKind.STOPPED) && b - a < 2.5f * d) {
                val m = (a + b) / 2
                a = max(left, m - 1.25f * d)
                b = min(right, m + 1.25f * d)
            }
            var iconX: Float? = null
            if (s.kind != FloorKind.FLOWING && (s.icon || s.start < from)) {
                var gx = a - gh * 0.1f
                if (gx < lastEnd + 1 * d) gx = lastEnd + 1 * d
                if (gx < b) {
                    iconX = gx
                    lastEnd = gx + gh
                }
            }
            out += Drawn(s.kind, a, b, s.percent, iconX)
        }
        return out
    }

    /** The extended stretches of the window: from the ▼ to the plot's edge while it runs past the window, else its end. */
    fun stretches(
        spans: List<ExtendedSpan>,
        from: Long,
        end: Long,
        left: Float,
        right: Float,
        d: Float,
    ): List<Stretch> {
        val span = max(1L, end - from).toFloat()

        fun x(t: Long) = left + (t - from) / span * (right - left)
        return spans.mapNotNull { e ->
            if (e.end <= from || e.start >= end) return@mapNotNull null
            val running = e.running && e.end > end
            val a = max(left, x(e.start))
            val b = if (running) right else min(right, x(e.end))
            if (b - a <= 1 * d) null else Stretch(a, b, running)
        }
    }
}
