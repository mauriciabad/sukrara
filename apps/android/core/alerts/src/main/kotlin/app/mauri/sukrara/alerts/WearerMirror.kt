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
    /** group → the time of the glucose known here when the wearer's newest firing came ([WearerMirror.lasts]). */
    val since: Map<AlertGroup, Long> = emptyMap(),
    /** groups whose newest firing this device held back: it shows once nothing holds it, if it isn't over. */
    val owed: Set<AlertGroup> = emptySet(),
    /** group → the alert that a start took off the screen, as nobody knew whether it lasts: it is up again once somebody does. */
    val hidden: Map<AlertGroup, Firing> = emptyMap(),
)

@Serializable
data class ShownAt(val at: Long, val kind: AlertKind)

/**
 * A follower that mirrors the wearer's alerts (source "wearer", SPEC §2, §4): which of the wearer's `alert` events
 * show on this device, and this device's own actions on them — strictly local, the wearer never hears of them.
 * *Mute* drops the side's alerts while it lasts, *Mute all* every alert; *Remind less* shows a repeat only once
 * `relaxMin` has passed since the last one shown here (a more severe kind always shows). They end at their time or
 * once back by the margin on the readings this device gets ([reading]). The ways out let the wearer's newest firing
 * ring if it isn't over: they only say that it is owed, and [look] alone decides, for every way out alike. Every action is scoped
 * to its **side**: low and high share the level group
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
    private val since = memory.since.toMutableMap()
    private val owed = memory.owed.toMutableSet()
    private val hidden = memory.hidden.toMutableMap()

    fun snapshot() =
        MirrorMemory(
            snoozes.toMap(),
            muteAllUntil,
            lastShown.toMap(),
            shown.toMap(),
            newest.toMap(),
            newestCleared.toSet(),
            escalated.toSet(),
            since.toMap(),
            owed.toSet(),
            hidden.toMap(),
        )

    /**
     * The wearer fired [f], heard at [now] on this device's clock, the one its Mutes are kept on (the wearer's may differ,
     * #385): true = show it here. Its first escalation (#39, [Firing.escalated]: nobody answered the very
     * low on the wearer's phone) shows whatever this device's Mute, Remind less or Mute all say; the escalated repeats
     * after it follow them again. [last]: the newest reading here. With this device's alerts turned off ([on] false) it is only noted.
     */
    fun fire(
        f: Firing,
        now: Long,
        last: AlertReading? = null,
        on: Boolean = true,
    ): Boolean {
        val side = f.kind.side
        val group = f.kind.group
        val breaks = on && f.escalated && group !in escalated
        if (newest[group]?.id == f.id && !breaks) { // the same firing again (BLE and several relays)
            // with alerts off here: nobody has answered it on the wearer's phone meanwhile
            if (!on && f.escalated && group !in newestCleared) note(f, now, last)
            return false
        }
        note(f, now, last)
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
        if (!on || muted || relaxed) return false
        shown[group] = f
        lastShown[group] = ShownAt(now, f.kind)
        return true
    }

    /**
     * The wearer shows [f] again without sound (SPEC §4 `show`), heard at [now]: the firing to show here silently, or null (the same one
     * again, or this device's Mute / Mute all quiets the side, or its alerts are off). It isn't a ring, so Remind less doesn't space it.
     */
    fun show(
        f: Firing,
        now: Long,
        last: AlertReading? = null,
        on: Boolean = true,
    ): Firing? {
        val g = f.kind.group
        if (newest[g]?.id == f.id) return null
        note(f, now, last)
        val sn = snoozes[f.kind.side]
        if (!on || (sn != null && sn.until > now) || muteAllUntil > now) return null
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
        for (kept in listOf(newest, hidden)) kept[g]?.let { if (it.escalated) kept[g] = it.copy(escalated = false) }
        if (!escalated.remove(g)) return null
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
        if (hidden[kind.group]?.kind?.side == kind.side) hidden -= kind.group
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

    /** Every one of the wearer's alerts that shows here goes (the wearer's state is kept). */
    private fun hideAll(): List<Firing> = shown.values.toList().also { shown.clear() }

    fun showing(group: AlertGroup): Boolean = group in shown

    /** The wearer's alerts that are up here. */
    val up: List<Firing> get() = shown.values.toList()

    /**
     * After a start at [now]: what was up here goes when its newest glucose, its own or the [last] reading, is too old to alert, and
     * is given back (#399). Whether it is over nobody knows here, as the wearer's word may have been missed: with the first glucose that
     * says that it lasts it is there again, without sound ([look]).
     */
    fun dropOld(last: AlertReading?, now: Long): List<Firing> =
        up
            .filter { f -> listOf(last, f.reading, newest[f.kind.group]?.reading).none { Rules.fresh(it, now) } }
            .mapNotNull { f ->
                escalated -= f.kind.group
                shown.remove(f.kind.group)?.also { hidden[f.kind.group] = it }
            }

    /** *Unmute* [kind]'s side: the wearer's newest firing is owed ([look]). */
    fun unmute(kind: AlertKind, now: Long) {
        val sn = snoozes[kind.side] ?: return
        if (sn.until <= now) return
        putSnooze(kind.side, sn.copy(until = 0))
        owe(kind.side)
    }

    /** *Remind as usual*: like [unmute], for a repeat that was skipped. */
    fun unrelax(kind: AlertKind) {
        val sn = snoozes[kind.side] ?: return
        if (sn.relaxMin == 0) return
        putSnooze(kind.side, sn.copy(relaxMin = 0))
        owe(kind.side)
    }

    /** *Unmute* (Mute all): what it held back is owed ([look]). */
    fun unmuteAll() {
        muteAllUntil = 0
    }

    /** What [look] did: [gone] leaves the screen, [rings] rings now, [shows] is there again without sound. */
    class Looked(val gone: List<Firing>, val rings: List<Firing> = emptyList(), val shows: List<Firing> = emptyList())

    /**
     * The one place that ends the wearer's alerts without the wearer's word, and that rings what this device held back (SPEC §4 "How
     * long theirs lasts here", #395). It comes after everything that this device hears or does, and when a Mute all ends. [last]: the
     * newest reading here, [s]: the rules in force, [d]: the log, which the wearer shares.
     *
     * - One that is over by the glucose ([lasts]) goes, shown or not: its end may have been missed. So does a low once the wearer's
     *   phone says high.
     * - With alerts off or in a *Mute all* nothing of the wearer's rings, and all of it is owed.
     * - Then what is owed rings, if it lasts, as the glucose is now. While nobody knows it waits for a glucose that says so, and while a
     *   treatment quiets it for the wearer's phone's next ring. What the side's own Mute still holds back is left to that ring too, as
     *   at the end of that Mute.
     * - What a start took away ([dropOld]) is there again, without sound, as it has rung.
     */
    fun look(last: AlertReading?, s: AlertSettings, d: Doses, now: Long): Looked {
        val gone = ended(last, s, now).toMutableList()
        if (!s.on) gone += hideAll()
        if (!s.on || muteAllUntil > now) {
            owed += newest.keys
            hidden.clear()
            return Looked(gone)
        }
        muteAllUntil = 0
        val rings = mutableListOf<Firing>()
        for (g in owed.toList()) {
            val f = newest[g]
            if (f == null || g in newestCleared || shown[g]?.id == f.id || muted(f.kind.side, now)) {
                owed -= g
            } else if (comesBack(f, last, s, d, now)) {
                owed -= g
                rings +=
                    asNow(f, last, s, now).also {
                        newest[g] = it
                        shown[g] = it
                        lastShown[g] = ShownAt(now, it.kind)
                        if (it.escalated) escalated += g
                    }
            }
        }
        val shows = mutableListOf<Firing>()
        for ((g, f) in hidden.toMap()) {
            val n = newest[g]
            if (n == null || g in newestCleared || g in shown || n.kind.side != f.kind.side) {
                hidden -= g
            } else if (comesBack(n, last, s, d, now)) {
                hidden -= g
                shows += f.copy(reading = news(n, last, now) ?: f.reading).also { shown[g] = it }
                if (f.escalated) escalated += g
            }
        }
        return Looked(gone, rings, shows)
    }

    private fun muted(side: Side, now: Long): Boolean = (snoozes[side]?.until ?: 0) > now

    /**
     * The wearer's alerts that are over by the glucose: they count as cleared, and those shown here are given back (they go). So is one
     * whose group says the other side now: its end was missed, and that one may be muted here.
     */
    private fun ended(last: AlertReading?, s: AlertSettings, now: Long): List<Firing> {
        val over =
            newest.values
                .toList()
                .filter { it.kind.group !in newestCleared && lasts(it, last, s, now) == false }
                .mapNotNull { clear(it.kind, it.id) }
        val replaced = up.filter { f -> newest[f.kind.group]?.let { it.kind.side != f.kind.side } == true }
        return over + replaced.onEach { shown.remove(it.kind.group) }
    }

    /** The wearer's newest firing [f] shows here again now that nothing here holds it: it lasts, and no treatment quiets it. */
    private fun comesBack(f: Firing, last: AlertReading?, s: AlertSettings, d: Doses, now: Long): Boolean =
        lasts(f, last, s, now) == true && !Rules.treated(asNow(f, last, s, now).kind, s, d, from(f, now), now)

    /**
     * Whether the wearer's firing [f] lasts, by the glucose alone; null = nobody knows here. Only a reading that came after the alert
     * and is newer than its glucose can end it: by their times alone one from before would, once the wearer's clock was changed. While
     * there is none it lasts as long as its glucose is fresh.
     */
    private fun lasts(f: Firing, last: AlertReading?, s: AlertSettings, now: Long): Boolean? {
        val r = news(f, last, now) ?: return true.takeIf { now - from(f, now) <= Rules.FRESH_S }
        return Rules.lasts(f, r, s)
    }

    /** The [last] reading, if it says something new of the wearer's newest firing [f]. */
    private fun news(f: Firing, last: AlertReading?, now: Long): AlertReading? =
        last?.takeIf { it.t > from(f, now) && Rules.fresh(it, now) }

    /** The time of the glucose known here when the wearer's newest firing [f] came. */
    private fun from(f: Firing, now: Long): Long = since[f.kind.group] ?: glucoseTime(f, now)

    /**
     * [f] as it rings now that it was held back: with the reading of now, and as the level that is now, since the wearer's word that it
     * got worse or better may have been missed. A very low never rings as a low because its first alert didn't get here.
     */
    private fun asNow(f: Firing, last: AlertReading?, s: AlertSettings, now: Long): Firing {
        val r = news(f, last, now) ?: return f
        val kind = Rules.levelOf(r, s, now)?.takeIf { f.kind.isLevel && it.side == f.kind.side && it != f.kind }
        if (kind == null) return f.copy(reading = r)
        return f.copy(kind = kind, reading = r, threshold = s.rule(kind).threshold, escalated = f.escalated && kind == AlertKind.VERY_LOW)
    }

    /** The wearer's newest firing is [f], heard at [now] with [last] the newest reading here. */
    private fun note(f: Firing, now: Long, last: AlertReading?) {
        val g = f.kind.group
        newest[g] = f
        newestCleared.remove(g)
        since[g] = maxOf(glucoseTime(f, now), minOf(last?.t ?: 0, now))
    }

    /** When [f]'s glucose was read, no later than [now]: the wearer's clock may be ahead. */
    private fun glucoseTime(f: Firing, now: Long): Long = minOf(f.reading?.t ?: f.at, now)

    /** The wearer's newest firing is to show here if it is of [side] ([look]). */
    private fun owe(side: Side) {
        val g = side.mainKind.group
        if (newest[g]?.kind?.side == side) owed += g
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
        since.replaceAll { _, t -> t.shiftedBack(delta) }
        hidden.replaceAll { _, f -> f.shiftedBack(delta) }
    }

    private fun putSnooze(side: Side, sn: Snooze) {
        if (sn.isEmpty) snoozes.remove(side) else snoozes[side] = sn
    }

    private companion object {
        /**
         * Remind less counts from one alert's arrival here to the next one's, and the first may have been longer on its way: the
         * repeat that is due isn't left for the one after it. The wearer's repeats are whole minutes apart (#385).
         */
        const val ON_ITS_WAY_S = 60L
    }
}
