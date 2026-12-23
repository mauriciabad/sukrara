// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.minimed

import app.mauri.sukrara.core.model.GlucoseRange

/**
 * MiniMed Mobile's posts → readings (contracts/sources/minimed/slots.json, docs/51 D2 / D3). The notification has no
 * reading time: a post comes 55–76 s after the sensor's reading and may repeat the previous value. So a burst of posts
 * settles to its last ([SETTLE_S]); a value change teaches the pump's 5-min grid ([phase], a circular median of the last
 * [LEARN] offsets, known after [LEARN_MIN]; CareLink's phase, when known, wins); until then the last reading's time is
 * the grid. Each reading sits on the grid slot whose window holds the post: a steady value is still a reading, one per
 * slot (the first post in the window; active-insulin re-posts after it are ignored). The first post, or one outside
 * every window, is a reading at the post − [DELAY_S] only when the value changed. Another value less than half a slot from
 * the last reading is that slot's: after a reconnect MiniMed posts the value from before first (docs/49 "Timing"); it
 * takes its time, and the value it replaces goes to the slot before when that has none. HIGH / LOW are HI / LO without a rate; the pump's arrows are the
 * reading's sensor rate ([RATES], D3).
 *
 * Fed in post order ([offer]); a post is decided once the next one is more than [SETTLE_S] later, or by [flush] after
 * that long. [state] / [restore] carry it over a process restart (the typed state `minimed-source`).
 */
class MiniMedSlots(
    state: State = State(),
) {
    /** One decided post: its time (epoch s), state, mg/dL (the limit for High / Low) and arrows. */
    data class Post(
        val t: Long,
        val state: MiniMedState,
        val mgdl: Int?,
        val arrows: Int?,
    )

    /** One reading: its time (epoch s), mg/dL (HI / LO as stored) and the pump's rate (null for HI / LO). */
    data class Slot(
        val t: Long,
        val mgdl: Int,
        val rate: Double?,
    )

    /** What the slots remember between posts. */
    data class State(
        val offsets: List<Int> = emptyList(),
        val phase: Int? = null,
        val careLinkPhase: Int? = null,
        val lastT: Long? = null,
        val lastMgdl: Int? = null,
        val pending: Post? = null,
        /** The reading before [lastT] (null = not known): its slot is taken. */
        val beforeT: Long? = null,
    )

    private var s = state

    /** What to keep for a restart. */
    val state: State get() = s

    /** The grid's phase (seconds into the 5-min slot, on the phone's clock), null until known. */
    val phase: Int? get() = s.careLinkPhase ?: s.phase

    /**
     * CareLink's grid mapped to the phone's clock (docs/51 M3: the CareLink channel sets it); it then never moves here.
     * Null = not known (learnt from the posts).
     */
    fun careLinkPhase(phase: Int?) {
        s = s.copy(careLinkPhase = phase?.let { Math.floorMod(it, SLOT_S) })
    }

    /**
     * The phone's clock was set back (#355): the grid and the last reading are of the clock from before. The next post is a
     * first one again, a reading whatever its value.
     */
    fun restart() {
        s = State()
    }

    /** One post (in post order): the readings of the post this one settles, if any. */
    fun offer(post: Post): List<Slot> {
        val pending = s.pending
        if (pending != null && post.t - pending.t <= SETTLE_S) {
            s = s.copy(pending = post)
            return emptyList()
        }
        val out = pending?.let(::decide).orEmpty()
        s = s.copy(pending = post)
        return out
    }

    /** At [now] (epoch s): the pending post once nothing came for [SETTLE_S]. */
    fun flush(now: Long = Long.MAX_VALUE): List<Slot> {
        val pending = s.pending ?: return emptyList()
        if (now - pending.t <= SETTLE_S) return emptyList()
        s = s.copy(pending = null)
        return decide(pending)
    }

    private fun decide(p: Post): List<Slot> {
        if (!p.state.glucose) return emptyList()
        val value =
            when (p.state) {
                MiniMedState.High -> GlucoseRange.HI
                MiniMedState.Low -> GlucoseRange.LO
                else -> p.mgdl ?: return emptyList()
            }
        val rate = if (p.state == MiniMedState.Value) RATES[p.arrows ?: 0] else null
        val lastMgdl = s.lastMgdl
        val changed = lastMgdl == null || value != lastMgdl
        if (changed && lastMgdl != null && s.careLinkPhase == null) {
            val off = Math.floorMod(p.t - DELAY_S, SLOT_S.toLong()).toInt()
            var offsets = s.offsets
            val known = s.phase
            if (known != null && kotlin.math.abs(circ(off - known)) > RESET_OFF_S) offsets = emptyList()
            offsets = (offsets + off).takeLast(LEARN)
            s = s.copy(offsets = offsets, phase = if (offsets.size >= LEARN_MIN) phaseOf(offsets) else null)
        }
        // the learnt (or CareLink's) grid, else the one the last reading gives: a steady value is a reading from the first
        val grid = phase ?: s.lastT?.let { Math.floorMod(it, SLOT_S.toLong()).toInt() }
        val g =
            grid?.let {
                val k = -Math.floorDiv(-(p.t - WINDOW_HI - it), SLOT_S.toLong())
                val cand = it + k * SLOT_S
                cand.takeIf { c -> p.t - c in WINDOW_LO..WINDOW_HI }
            }
        if (!changed && (g == null || g == s.lastT)) return emptyList()
        val t = g ?: (p.t - DELAY_S)
        val last = s.lastT
        if (last == null || lastMgdl == null || kotlin.math.abs(t - last) >= SLOT_S / 2) {
            s = s.copy(lastT = t, lastMgdl = value, beforeT = last)
            return listOf(Slot(t, value, rate))
        }
        // two values in one slot: the post before still said the reading before this one
        val was = last - SLOT_S
        val empty = s.beforeT?.let { it < was - SLOT_S / 2 } == true
        s = s.copy(lastT = last, lastMgdl = value, beforeT = if (empty) was else s.beforeT)
        return listOfNotNull(Slot(was, lastMgdl, null).takeIf { empty }, Slot(last, value, rate))
    }

    companion object {
        const val DELAY_S = 65L
        const val SETTLE_S = 5L
        const val SLOT_S = 300
        const val WINDOW_LO = 40L
        const val WINDOW_HI = 150L
        const val LEARN = 6
        const val LEARN_MIN = 3
        const val RESET_OFF_S = 30

        /** The pump's arrows → mg/dL/min (D3: Medtronic's 1–2 / 2–3 / >3 bands as Sukrara's ±1 / 2 / 3). */
        val RATES: Map<Int, Double> = mapOf(0 to 0.0, 1 to 1.5, -1 to -1.5, 2 to 2.5, -2 to -2.5, 3 to 3.5, -3 to -3.5)

        /** [d] folded into (−slot/2, slot/2]. */
        private fun circ(d: Int): Int {
            val m = Math.floorMod(d, SLOT_S)
            return if (m > SLOT_S / 2) m - SLOT_S else m
        }

        private fun phaseOf(offsets: List<Int>): Int {
            val ref = offsets.first()
            val ds = offsets.map { circ(it - ref) }.sorted()
            return Math.floorMod(ref + ds[(ds.size - 1) / 2], SLOT_S)
        }
    }
}
