// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.alerts

import kotlinx.serialization.Serializable

/** [WearerMirror]'s state, persisted with [AlertState] so a follower's mutes survive a restart. */
@Serializable
data class MirrorMemory(
    val snoozes: Map<Side, Snooze> = emptyMap(),
    val muteAllUntil: Long = 0,
    /** group → when and which kind this device last showed (Remind less spaces the wearer's repeats). */
    val lastShown: Map<AlertGroup, ShownAt> = emptyMap(),
    /** group → the wearer's firing whose notification is up here. */
    val shown: Map<AlertGroup, Firing> = emptyMap(),
    /** group → the wearer's newest firing, shown here or not. */
    val newest: Map<AlertGroup, Firing> = emptyMap(),
    /** groups whose newest firing the wearer cleared. */
    val newestCleared: Set<AlertGroup> = emptySet(),
    /** #39: groups whose escalation already showed here (it breaks through this device's quiet states once). */
    val escalated: Set<AlertGroup> = emptySet(),
)

@Serializable
data class ShownAt(val at: Long, val kind: AlertKind)

/**
 * A follower that mirrors the wearer's alerts (source "wearer", SPEC §2, §4): which of the wearer's `alert` events
 * show on this device, and this device's own actions on them — strictly local, the wearer never hears of them.
 * *Mute* drops the side's alerts while it lasts, *Mute all* every alert; *Remind less* shows a repeat only once
 * `relaxMin` has passed since the last one shown here (a more severe kind always shows). They end at their time or
 * once back by the margin on the readings this device gets ([reading]). The ways out show the wearer's newest firing
 * at once if the wearer still has it up. Every action is scoped to its **side**: low and high share the level group
 * (one notification), so a high's Mute never hides a showing low and a high's Unmute never re-shows a low.
 */
class WearerMirror(memory: MirrorMemory = MirrorMemory()) {
    private val snoozes = memory.snoozes.toMutableMap()
    var muteAllUntil: Long = memory.muteAllUntil
        private set
    private val lastShown = memory.lastShown.toMutableMap()
    private val shown = memory.shown.toMutableMap()
    private val newest = memory.newest.toMutableMap()
    private val newestCleared = memory.newestCleared.toMutableSet()
    private val escalated = memory.escalated.toMutableSet()

    fun snapshot() =
        MirrorMemory(
            snoozes.toMap(),
            muteAllUntil,
            lastShown.toMap(),
            shown.toMap(),
            newest.toMap(),
            newestCleared.toSet(),
            escalated.toSet(),
        )

    /**
     * The wearer fired [f], heard at [now] on this device's clock, the one its Mutes are kept on (the wearer's may differ,
     * #385): true = show it here. Its first escalation (#39, [Firing.escalated]: nobody answered the very
     * low on the wearer's phone) shows whatever this device's Mute, Remind less or Mute all say; the escalated repeats
     * after it follow them again.
     */
    fun fire(f: Firing, now: Long): Boolean {
        val side = f.kind.side
        val group = f.kind.group
        val breaks = f.escalated && group !in escalated
        if (newest[group]?.id == f.id && !breaks) return false // the same firing again (BLE and several relays)
        newest[group] = f
        newestCleared.remove(group)
        if (breaks) {
            escalated += group
            shown[group] = f
            lastShown[group] = ShownAt(now, f.kind)
            return true
        }
        val sn = snoozes[side]
        val muted = (sn != null && sn.until > now) || muteAllUntil > now
        val relaxed =
            sn != null && sn.relaxMin > 0 && lastShown[group]?.let { (t, lk) ->
                lk.side == side && f.kind.severity <= lk.severity && now - t < sn.relaxMin * 60L - ON_ITS_WAY_S
            } == true
        if (muted || relaxed) return false
        shown[group] = f
        lastShown[group] = ShownAt(now, f.kind)
        return true
    }

    /**
     * The wearer shows [f] again without sound (SPEC §4 `show`), heard at [now]: the firing to show here silently, or null (the same one
     * again, or this device's Mute / Mute all quiets the side). It isn't a ring, so Remind less doesn't space it.
     */
    fun show(f: Firing, now: Long): Firing? {
        val g = f.kind.group
        if (newest[g]?.id == f.id) return null
        newest[g] = f
        newestCleared.remove(g)
        val sn = snoozes[f.kind.side]
        if ((sn != null && sn.until > now) || muteAllUntil > now) return null
        shown[g] = f
        return f
    }

    /**
     * The wearer cleared firing [id] of [kind]'s group: the notification shown here that goes (the one shown, or —
     * when this device skipped a relaxed repeat — the earlier one still up), or null. A late clear of an older firing
     * changes nothing.
     */
    fun clear(kind: AlertKind, id: String): Firing? {
        val g = kind.group
        if (newest[g]?.id == id) {
            newestCleared += g
            escalated -= g
        }
        val cur = shown[g] ?: return null
        if (cur.id != id && newest[g]?.id != id) return null
        return shown.remove(g)
    }

    /**
     * #39: the wearer answered the escalated very low of [kind]'s group: the notification shown here, to show again plain
     * and without sound (null: none escalated here, or it isn't showing).
     */
    fun answered(kind: AlertKind): Firing? {
        val g = kind.group
        if (!escalated.remove(g)) return null
        newest[g]?.let { if (it.escalated) newest[g] = it.copy(escalated = false) }
        val cur = shown[g]?.takeIf { it.escalated } ?: return null
        return cur.copy(escalated = false).also { shown[g] = it }
    }

    /** A reading this device got at [now] (null = none recent): sides whose Mute / Remind less end by the margin. */
    fun reading(r: AlertReading?, s: AlertSettings, now: Long): List<Side> {
        val out = mutableListOf<Side>()
        for (side in snoozes.keys.toList()) {
            val sn = snoozes.getValue(side)
            if (sn.until in 1..now) putSnooze(side, sn.copy(until = 0))
            val cur = snoozes[side] ?: continue
            if (r == null || !Rules.fresh(r, now)) continue
            val back = Rules.backBy(side, r, s) ?: continue // can't tell (no rate): the count stays as it is
            if (!back) {
                snoozes[side] = cur.copy(backSince = 0)
                continue
            }
            val since = cur.backSince.takeIf { it > 0 } ?: now
            if (now - since >= s.actions.backMin * 60L) {
                snoozes.remove(side)
                out += side
            } else {
                snoozes[side] = cur.copy(backSince = since)
            }
        }
        return out
    }

    /** *Mute* [kind]'s side until [until]: the firing of that side that was showing (it goes), or null. */
    fun mute(kind: AlertKind, until: Long): Firing? {
        snoozes[kind.side] = (snoozes[kind.side] ?: Snooze()).copy(until = until, backSince = 0)
        return shown[kind.group]?.takeIf { it.kind.side == kind.side }?.let { shown.remove(kind.group) }
    }

    fun relax(kind: AlertKind, relaxMin: Int) {
        snoozes[kind.side] = (snoozes[kind.side] ?: Snooze()).copy(relaxMin = relaxMin, backSince = 0)
    }

    /** *Mute all* until [until]: the firings that were showing (they go). */
    fun muteAll(until: Long): List<Firing> {
        muteAllUntil = until
        return hideAll()
    }

    /** Alerts turned off on this device: the firings showing here go (the wearer's state is kept). */
    fun hideAll(): List<Firing> = shown.values.toList().also { shown.clear() }

    fun showing(group: AlertGroup): Boolean = group in shown

    /** The wearer's alerts that are up here. */
    val up: List<Firing> get() = shown.values.toList()

    /**
     * After a start at [now]: what was up here goes when its newest glucose, its own or the [last] reading, is too old to alert, and
     * is given back (#399). What came of it nobody knows here, as the wearer's word may have been missed, so it counts as over: no
     * way out of a Mute brings it back, and the wearer's phone rings again while it lasts.
     */
    fun dropOld(last: AlertReading?, now: Long): List<Firing> =
        up
            .filter { f -> listOf(last, f.reading, newest[f.kind.group]?.reading).none { Rules.fresh(it, now) } }
            .mapNotNull { f -> clear(f.kind, newest[f.kind.group]?.id ?: f.id) }

    /** *Unmute* [kind]'s side: the wearer's newest firing to show again at once, or null. */
    fun unmute(kind: AlertKind, now: Long): Firing? {
        val sn = snoozes[kind.side] ?: return null
        if (sn.until <= now) return null
        putSnooze(kind.side, sn.copy(until = 0))
        return if (muteAllUntil > now) null else again(kind.side, now)
    }

    /** *Remind as usual*: like [unmute], a skipped repeat still up shows at once. */
    fun unrelax(kind: AlertKind, now: Long): Firing? {
        val sn = snoozes[kind.side] ?: return null
        if (sn.relaxMin == 0) return null
        putSnooze(kind.side, sn.copy(relaxMin = 0))
        return if (sn.until > now || muteAllUntil > now) null else again(kind.side, now)
    }

    /** *Unmute* (Mute all): the wearer's newest firings still up and not muted otherwise, to show at once. */
    fun unmuteAll(now: Long): List<Firing> {
        if (muteAllUntil <= now) return emptyList()
        muteAllUntil = 0
        return newest.values.toList().mapNotNull { f -> if ((snoozes[f.kind.side]?.until ?: 0) > now) null else again(f.kind.side, now) }
    }

    /** Mute all's time is over at [now] (the timer): like [unmuteAll]; nothing while it lasts or when off. */
    fun expire(now: Long): List<Firing> {
        if (muteAllUntil == 0L || muteAllUntil > now) return emptyList()
        muteAllUntil = now + 1
        return unmuteAll(now)
    }

    /** The next time a mute of this device ends (for the runtime's timer), or null. */
    fun nextCheckAt(now: Long): Long? =
        (snoozes.values.map { it.until } + muteAllUntil)
            .filter { it > now && it != Rules.NEVER }
            .minOrNull()

    fun snoozes(now: Long): Map<Side, Snooze> =
        snoozes
            .filterValues { it.until > now || it.relaxMin > 0 }
            .mapValues { (_, sn) -> sn.copy(until = sn.until.takeIf { it > now } ?: 0) }

    fun relaxed(kind: AlertKind): Boolean = (snoozes[kind.side]?.relaxMin ?: 0) > 0

    /**
     * The clock was set back by [delta] seconds: every time kept here moves with it, so mutes keep their length and an alert
     * shown again has its reading as old as it is (#385).
     */
    fun shiftBack(delta: Long) {
        snoozes.replaceAll { _, sn -> sn.copy(until = sn.until.shiftedBack(delta), backSince = sn.backSince.shiftedBack(delta)) }
        muteAllUntil = muteAllUntil.shiftedBack(delta)
        lastShown.replaceAll { _, sa -> sa.copy(at = sa.at - delta) }
        shown.replaceAll { _, f -> f.shiftedBack(delta) }
        newest.replaceAll { _, f -> f.shiftedBack(delta) }
    }

    private fun putSnooze(side: Side, sn: Snooze) {
        if (sn.isEmpty) snoozes.remove(side) else snoozes[side] = sn
    }

    /** The wearer's newest firing of [side]'s group, if it is of [side], still up and not showing here: it shows now. */
    private fun again(side: Side, now: Long): Firing? {
        val g = side.mainKind.group
        val f = newest[g]?.takeIf { it.kind.side == side } ?: return null
        if (g in newestCleared || shown[g]?.id == f.id) return null
        shown[g] = f
        lastShown[g] = ShownAt(now, f.kind)
        return f
    }

    private companion object {
        /**
         * Remind less counts from one alert's arrival here to the next one's, and the first may have been longer on its way: the
         * repeat that is due isn't left for the one after it. The wearer's repeats are whole minutes apart (#385).
         */
        const val ON_ITS_WAY_S = 60L
    }
}
