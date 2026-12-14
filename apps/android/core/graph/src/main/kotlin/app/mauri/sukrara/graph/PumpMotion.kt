// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import android.view.animation.PathInterpolator
import app.mauri.sukrara.core.model.pump.OverrideKind

/**
 * A pump card's motion on the app panel (docs/54 G7; paint only, never layout, like the value's [CardMotion]): the
 * active insulin [iob] and the rate [rate] counting from their last values (the number, the fill's tone and the point
 * follow them; null = the card's own), and the slots' [track] with the frame's time [clockMs]: a slot coming in grows
 * and fades in, one going shrinks and fades out where it was, the ones that stay slide to their new place, and a state
 * that gains or loses its end turns between ring and square. Reduced motion: none of it (the panel passes no motion).
 */
class PumpMotion(
    val iob: Double?,
    val rate: Double?,
    val track: SlotTrack,
    val clockMs: Long,
)

/**
 * The slots the panel drew last, so the next picture can move from them (owned by the panel, one per card; written by
 * the renderer as it draws). A change of the slots starts one transition of [DURATION_MS] at the frame it is first
 * drawn; [running] says whether the panel must keep drawing frames.
 */
class SlotTrack {
    /** One slot as drawn: its item, its centre and whether it is a ring (a state that ends) or a square. */
    internal class Placed(
        val item: SlotItem,
        val x: Float,
        val ring: Boolean?,
    )

    /** One slot to draw this frame: where, how large (×), how visible, and a state's squareness (0 ring … 1 square). */
    internal class Frame(
        val item: SlotItem,
        val x: Float,
        val scale: Float,
        val alpha: Float,
        val square: Float?,
        /** Its index in the slots now (null = leaving). */
        val index: Int?,
    )

    private var shown: Map<String, Placed> = emptyMap()
    private var from: Map<String, Placed> = emptyMap()
    private var startMs = -DURATION_MS
    private var lastMs = 0L

    /** Whether a transition is still under way at the last frame drawn. */
    val running: Boolean get() = lastMs - startMs < DURATION_MS

    /**
     * Whether the panel must keep drawing frames at [clockMs]: [running], but never past twice the transition's length,
     * so a picture that stopped drawing the slots mid-move (the pump gone, reduced motion turned on) can't keep the
     * frames going for ever.
     */
    fun runningAt(clockMs: Long): Boolean = running && clockMs - startMs < 2 * DURATION_MS

    /** This frame's slots for [items] at their centres [cx], at [clockMs]. */
    internal fun frame(
        items: List<SlotItem>,
        cx: List<Float>,
        clockMs: Long,
    ): List<Frame> {
        val now = LinkedHashMap<String, Placed>()
        items.forEachIndexed { i, it -> now[key(it)] = Placed(it, cx[i], ring(it)) }
        val changed = now.keys != shown.keys || now.any { (k, p) -> shown[k]?.let { it.ring != p.ring || it.x != p.x } == true }
        if (changed) {
            // from wherever they are now: a change during a transition starts from its last frame; the first picture
            // is drawn still
            val first = shown.isEmpty()
            from = if (first) now else current(clockMs)
            shown = now
            startMs = if (first) clockMs - DURATION_MS else clockMs
        }
        lastMs = clockMs
        val e = EASE.getInterpolation(((clockMs - startMs).toFloat() / DURATION_MS).coerceIn(0f, 1f))
        val out = ArrayList<Frame>()
        // the ones leaving first, under the others
        for ((k, p) in from) {
            if (k in now || e >= 1f) continue
            out += Frame(p.item, p.x, 1f - LEAVE_SHRINK * e, 1f - e, p.ring?.let { if (it) 0f else 1f }, null)
        }
        now.values.forEachIndexed { i, p ->
            val was = from[key(p.item)]
            val x = if (was == null) p.x else was.x + (p.x - was.x) * e
            val square =
                p.ring?.let { r ->
                    val target = if (r) 0f else 1f
                    val start = was?.ring?.let { if (it) 0f else 1f } ?: target
                    start + (target - start) * e
                }
            out +=
                if (was == null) Frame(p.item, x, ENTER_FROM + (1f - ENTER_FROM) * e, e, square, i) else Frame(p.item, x, 1f, 1f, square, i)
        }
        return out
    }

    /** Where the slots are drawn at [clockMs] (a new transition starts from there). */
    private fun current(clockMs: Long): Map<String, Placed> {
        val e = EASE.getInterpolation(((clockMs - startMs).toFloat() / DURATION_MS).coerceIn(0f, 1f))
        if (e >= 1f) return shown
        return shown.mapValues { (k, p) ->
            from[k]?.let {
                Placed(
                    p.item,
                    it.x + (p.x - it.x) * e,
                    if (e <
                        0.5f
                    ) {
                        it.ring
                    } else {
                        p.ring
                    },
                )
            } ?: p
        }
    }

    companion object {
        /** Material's medium-long duration with its emphasized decelerate curve: an element entering or moving. */
        const val DURATION_MS = 450L
        private val EASE = PathInterpolator(0.05f, 0.7f, 0.1f, 1f)
        private const val ENTER_FROM = 0.6f
        private const val LEAVE_SHRINK = 0.4f

        /**
         * A slot's identity across pictures: the shape, a pump state (a pause and the same pause past its end are one
         * slot, so it turns from ring to square), a ring by its metric, the last treatment.
         */
        internal fun key(item: SlotItem): String =
            when (item) {
                is SlotItem.Pump -> "pump"
                is SlotItem.State -> "state:" + if (item.slot.kind == OverrideKind.PauseOver) OverrideKind.Paused.id else item.slot.kind.id
                is SlotItem.Metric -> "metric:${item.spec.kind}:${item.spec.windowS}:${item.spec.range}"
                is SlotItem.Last -> "last"
            }

        private fun ring(item: SlotItem): Boolean? = (item as? SlotItem.State)?.slot?.ring
    }
}
