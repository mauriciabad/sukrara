// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data.carelink

import app.mauri.sukrara.core.data.carelink.CareLinkParse.SAME_ENTRY_S
import app.mauri.sukrara.core.data.carelink.CareLinkParse.SINCE_SLACK_S
import java.util.TreeMap
import java.util.TreeSet
import kotlin.math.abs
import kotlin.math.floor

/**
 * When everything a CareLink answer lists happened (docs/51 "Clocks", contracts/sources/carelink: display.json,
 * clock.json, days.json; the Mac's `CareLinkStamps`). The pump stamps it all with its own clock, set by hand, and says no
 * zone. Nothing here depends on knowing that clock exactly: what was placed stays, what is new follows it by what the
 * stamps say. No reading or dose is ever left out because its time isn't sure, but readings an answer lists on two
 * clocks in no order.
 */
internal object CareLinkStamps {
    /** An entry may look this far past the upload that brought it (the clock's slack), never more. */
    const val TOP_S = 120L

    /** A pump on the right time of its zone is whole quarter hours from UTC. */
    const val ZONE_STEP_S = 900L

    /** Drift and delay: a clock this close to a quarter hour, or to the last answer's, is that one. */
    const val CLOCK_SLACK_S = 90L

    /** An answer older than this says nothing of the clock now. */
    private const val OLD_S = 3600L

    /** Two uploads at least this far apart that both say the pump is behind: its clock was set back. */
    const val LATE_AGAIN_S = 120L
    private const val DAY_S = 86_400L

    /** The sensor's reading every 5 minutes. */
    private const val STEP_S = 300L

    /** Two readings of an answer are further apart than this (closer ones could be one: [ReadingRank.SLOT]). */
    const val SLOT_S = 150L

    /** More stamps closer than that: two clocks' stamps mixed in one list, in no order that tells them apart. */
    private const val SHORT_MAX = 3

    /** The newest reading is at most this old in an upload (5 minutes, and about 80 s to get there). */
    private const val FRESH_S = 400L

    /** A stamp CareLink rewrote before the anchor shows the new clock: this far off its twin at most. */
    const val TWIN_MAX_S = 3 * 3600L

    /** The multiple of [step] nearest to [x], half up. */
    private fun nearest(
        x: Double,
        step: Long,
    ): Long = floor(x / step + 0.5).toLong() * step

    /** A clock's offset as it is used: a whole quarter hour when within [CLOCK_SLACK_S] of one, else whole minutes. */
    fun snap(x: Double): Long {
        val step = nearest(x, ZONE_STEP_S)
        return if (abs(x - step) <= CLOCK_SLACK_S) step else nearest(x, 60)
    }

    /** An answer's times (s): the last upload on the server's clock and on the phone's, and the pump's own. */
    class Upload(
        val serverS: Double,
        val conduitS: Long,
        /** `lastSG`'s stamp, the pump's newest reading; null = the blank answer (nothing new). */
        val lastT: Long?,
        /** The pump's own clock at its last status: `medicalDeviceTime` (ms of its local time read as UTC), else `activeInsulin.datetime`. */
        val pumpS: Double?,
        /** The server time that status came in (`lastMedicalDeviceDataUpdateServerTime`), null = the upload's. */
        val heardS: Double?,
        /** That status is the last answer's again: the pump is away from the phone, which uploads on. */
        val stands: Boolean = false,
    ) {
        /** When it was said what the pump's clock is now: by a reading, or (no sensor) a status's own server time; null = it wasn't. */
        val toldS: Long?
            get() =
                when {
                    lastT != null -> serverS.toLong()
                    pumpS != null && heardS != null -> minOf(heardS, serverS).toLong()
                    else -> null
                }
    }

    /** The pump's clock in an answer: what turns its stamps into UTC, another it may be on, and what to keep of it. */
    class ClockNow(
        val offset: Long,
        val other: Long? = null,
        val late: CareLinkLate? = null,
    )

    /**
     * What turns the pump's stamps into UTC now. The pump's own clock at its last status against the server time that
     * status came in: a delay only makes the pump look behind, so it is at most that. A status that [Upload.stands]
     * says nothing new. The last answer's clock stays while it is within [CLOCK_SLACK_S] of it. Further ahead: the
     * pump's clock was set forward, for sure. Further behind: it was set back, or this status came late; with a reading
     * it counts at once when no status is that late (a quarter hour), when the last answer is too old to go by
     * ([OLD_S]), or when the newest reading ([Upload.lastT], pinned at [lastPin]) has no place after the last one
     * ([newestPin]) on the old clock; else when the next upload says the same.
     */
    fun clockNow(
        u: Upload,
        clocks: CareLinkClocks,
        newestPin: Long?,
        lastPin: Long?,
    ): ClockNow {
        val phone = snap(u.serverS - u.conduitS)
        val last = clocks.anchors.lastOrNull()?.offsetS
        val server = u.serverS
        val heard = u.heardS
        val lastT = u.lastT
        var pump = u.pumpS
        if (last != null && u.stands) return ClockNow(last, late = clocks.late)
        // blank, and no status of its own time: nothing new
        if (u.toldS == null) return if (last != null) ClockNow(last, late = clocks.late) else ClockNow(phone)
        // not the clock its readings are on
        if (lastT != null && pump != null && pump - lastT !in -TOP_S.toDouble()..DAY_S.toDouble()) pump = null
        if (lastT != null && pump == null) {
            // only the phone's zone to go by; a newest reading in the future tells it is another one's
            val fits = listOfNotNull(last, phone).firstOrNull { server - lastT - it in -CLOCK_SLACK_S.toDouble()..SINCE_SLACK_S.toDouble() }
            return ClockNow(fits ?: if (lastT + phone <= server) phone else snap(server - lastT))
        }
        val said = (heard ?: server) - pump!!
        val most = if (lastT == null) said else minOf(said, server - lastT)
        if (last == null) return ClockNow(snap(most))
        if (abs(most - last) <= CLOCK_SLACK_S) return ClockNow(last)
        if (most < last) return ClockNow(snap(most))
        val upload = server.toLong()
        val sure = most - last >= ZONE_STEP_S - CLOCK_SLACK_S || upload - clocks.anchors.last().lastS > OLD_S
        if (lastT != null && sure) return ClockNow(snap(most))
        if (lastT != null && newestPin != null && lastPin != newestPin && lastT + last <= newestPin + SLOT_S) return ClockNow(snap(most))
        val late = clocks.late
        if (late != null && upload - late.uploadS < LATE_AGAIN_S) return ClockNow(last, snap(most), late)
        if (late != null && abs(most - late.offsetS) <= CLOCK_SLACK_S) return ClockNow(snap(minOf(most, late.offsetS.toDouble())))
        return ClockNow(last, snap(most), CareLinkLate(floor(most).toLong(), upload))
    }

    /** One entry of `sgs` while it is placed: its stamp, its mg/dL (null = no reading there), its time ([was]: pinned). */
    class Row(
        val t0: Long,
        val mgdl: Int?,
    ) {
        val key = mgdl?.let { "SG|$t0|$it" }
        var t: Long? = null
        var was = false
    }

    /**
     * Every reading's time; returns the doubtful span's end. [rows] in the answer's order, [newest] = `lastSG`'s row. A
     * stamp seen before ([sg], the readings' pins) keeps its time; a stamp CareLink wrote again on the pump's new clock
     * (one of the first [near] of [offsets]) is its reading; new ones follow the last placed one by what their stamps
     * say, so nothing depends on how exactly this answer's clock is known. Where the clock changed between them, the step
     * that makes the sensor's 5 minutes out of it takes the change. Never two within [SLOT_S] of each other, never the
     * newest left out. [steady]: the pump's clock is the last answer's.
     */
    fun placeReadings(
        rows: List<Row>,
        newest: Row?,
        sg: Map<String, Long>,
        offsets: List<Long>,
        near: Int,
        steady: Boolean,
        upload: Long,
        doubt: Long,
    ): Long {
        val now = offsets[0]
        var cut = doubt
        val newestPin = sg.values.maxOrNull()
        val here = rows.mapNotNullTo(HashSet()) { it.key }
        val taken = TreeSet<Long>()

        fun take(
            r: Row,
            t: Long,
            was: Boolean,
        ) {
            r.t = t
            r.was = was
            taken += t
        }

        /** `lastSG` is the newest: an older reading's stamp and value again (an hour set back) isn't it. */
        fun may(
            r: Row,
            t: Long,
        ) = t !in taken && !(r === newest && newestPin != null && t < newestPin - SLOT_S)

        fun free(t: Long) = taken.subSet(t - SLOT_S, true, t + SLOT_S, true).isEmpty()
        for (r in rows) sg[r.key]?.takeIf { may(r, it) }?.let { take(r, it, true) }
        val gone =
            sg.filterKeys { it !in here }.map { (k, t) ->
                val f = k.split("|")
                Triple(f[1].toLong(), f[2].toInt(), t)
            }
        if (gone.isNotEmpty()) {
            for (r in rows) {
                if (r.t != null || r.mgdl == null) continue
                val again =
                    gone
                        .filter { it.second == r.mgdl && it.third !in taken }
                        .flatMap { g -> offsets.take(near).map { abs(r.t0 + it - g.third) to g.third } }
                        .filter { it.first <= CLOCK_SLACK_S }
                        .minWithOrNull(compareBy({ it.first }, { it.second }))
                if (again != null && may(r, again.second)) {
                    take(r, again.second, true)
                } else if (again == null && steady) {
                    // the same stamp with another value: CareLink corrected it
                    gone
                        .firstOrNull { it.first == r.t0 && it.third !in taken }
                        ?.takeIf {
                            may(
                                r,
                                it.third,
                            )
                        }?.let { take(r, it.third, false) }
                }
            }
        }
        val left = rows.indexOfLast { it.t != null }
        var tail = rows.drop(left + 1)
        var top = upload
        if (newest != null) {
            // what the list has after the newest is on an earlier clock
            top = newest.t0 + now
            tail = tail.take(tail.indexOfFirst { it === newest } + 1)
        }
        // where there was no reading, nothing to place
        if (left >= 0) tail = tail.filter { it.mgdl != null }
        if (tail.isNotEmpty()) cut = placeTail(tail, rows.getOrNull(left), newest, now, upload, cut, taken, ::take, ::free)
        // what else is new among readings placed before: in the hole between its neighbours, else on the clock now
        for (i in rows.indices) {
            val r = rows[i]
            if (r.t != null || r.mgdl == null || r === newest) continue
            val before = (i - 1 downTo 0).firstOrNull { rows[it].t != null }?.let { rows[it] }
            val after = (i + 1 until rows.size).firstOrNull { rows[it].t != null }?.let { rows[it] }
            val t =
                (listOfNotNull(before, after).map { it.t!! - it.t0 } + offsets)
                    .map { r.t0 + it }
                    .firstOrNull { it <= top && free(it) }
            if (t != null && t > cut) take(r, t, false)
        }
        if (newest != null) {
            if (newest.t == null) newest.t = newest.t0 + now
            val t = newest.t!!
            val most = maxOf(taken.lastOther(t) ?: Long.MIN_VALUE, sg.values.filter { it != t }.maxOrNull() ?: Long.MIN_VALUE)
            if (!newest.was && t != newestPin && most != Long.MIN_VALUE && t <= most + SLOT_S) newest.t = most + SLOT_S + 1
        }
        return cut
    }

    private fun TreeSet<Long>.lastOther(t: Long): Long? =
        if (isEmpty()) {
            null
        } else if (last() != t) {
            last()
        } else {
            lower(t)
        }

    /** [placeReadings]' new readings [tail], listed after the last placed one ([left]; null = none placed yet). */
    private fun placeTail(
        tail: List<Row>,
        left: Row?,
        newest: Row?,
        now: Long,
        upload: Long,
        doubt: Long,
        taken: MutableSet<Long>,
        take: (Row, Long, Boolean) -> Unit,
        free: (Long) -> Boolean,
    ): Long {
        var cut = doubt
        val line = listOfNotNull(left) + tail
        val steps = LongArray(line.size - 1) { line[it + 1].t0 - line[it].t0 }
        val short = steps.indices.filter { steps[it] < SLOT_S }
        if (short.size > SHORT_MAX) {
            // two clocks' stamps mixed: what shares a slot can't be told; the rest is on the clock now
            val at = tail.filter { it.mgdl != null }.map { it.t0 + now }
            for (r in tail) {
                val t = r.t0 + now
                if (r.mgdl == null || r === newest) continue
                if (at.count { abs(t - it) < SLOT_S } > 1) {
                    cut = maxOf(cut, t)
                } else if (t > cut && t <= upload + TOP_S && free(t)) {
                    take(r, t, false)
                }
            }
            return cut
        }
        // set back: the next reading came 5 minutes later all the same
        for (i in short) steps[i] = STEP_S
        val end = tail.last().t0 + now
        var t: Long
        if (left != null) {
            t = left.t!!
            val change = end - t - steps.sum()
            if (change != 0L) {
                fun far(i: Int) = (steps[i] + change).let { abs(it - maxOf(STEP_S, nearest(it.toDouble(), STEP_S))) / 30 }
                // the 5-minute step first, then the longest gap (set back in it) or the shortest rest, the latest
                val i =
                    steps.indices.minWith(
                        compareBy({ steps[it] + change <= SLOT_S }, ::far, { if (change > 0) -steps[it] else steps[it] }, { -it }),
                    )
                // no step shows it and the newest is old on the clock now, not on theirs: set after all of them
                val old = upload - end > FRESH_S && upload - (end - change) in 0..FRESH_S
                if (!old || (steps[i] + change > SLOT_S && far(i) <= 3)) steps[i] += change
            }
        } else {
            // no earlier answer: more than CareLink's 24 hours of them = the clock was set forward at the gap it left
            val over = upload - DAY_S - SINCE_SLACK_S - (end - steps.sum())
            if (over > 0 && steps.isNotEmpty()) {
                fun far(i: Int) = abs(steps[i] - STEP_S - over - SINCE_SLACK_S)
                val i = steps.indices.minWith(compareBy(::far, { -it }))
                if (far(i) <= SINCE_SLACK_S) steps[i] = STEP_S
            }
            t = end - steps.sum()
            take(tail[0], t, false)
        }
        for ((i, s) in steps.withIndex()) {
            val r = line[i + 1]
            t = maxOf(t + s, t + SLOT_S + 1)
            if (r.mgdl == null || r === newest || t > cut) {
                r.t = t
                if (r.mgdl != null) taken += t
            }
        }
        return cut
    }

    /** One pump entry of an answer: its pin's key, its stamp, its type and its amount × 1000. */
    class Mark(
        val key: String,
        val t0: Long,
        val type: String,
        val value: Long,
    )

    /**
     * Every pump entry's time, and whether it is sure. [marks] in the answer's order (each type's by time). A stamp seen
     * before ([pins]) keeps its time. A new one is on the clock of the readings around it ([rows]), else the clock now,
     * else an earlier answer's, the first that puts it after the last answer ([since]) and not past the upload; between
     * two, in the order it is listed. A stamp CareLink wrote again (its first one gone from the answer) keeps its entry's
     * time. One that nothing explains happened before the upload all the same: there, never nowhere.
     */
    fun placeMarks(
        marks: List<Mark>,
        rows: List<Row>,
        pins: Map<String, Long>,
        offsets: List<Long>,
        near: Int,
        since: Long?,
        upload: Long,
    ): List<Pair<Long, Boolean>> {
        val here = marks.mapTo(HashSet()) { it.key }
        // what is placed already, by type and amount
        val like = HashMap<Pair<String, Long>, ArrayList<Pair<String, Long>>>()
        for ((k, t) in pins) {
            val f = k.split("|")
            if (f[0] == "SG" || f.size < 3) continue
            like.getOrPut(f[0] to (f[2].toLongOrNull() ?: continue)) { ArrayList(1) } += k to t
        }
        val points = TreeMap<Long, ArrayList<Long>>()
        for (r in rows) r.t?.let { points.getOrPut(r.t0) { ArrayList(1) } += it - r.t0 }
        val top = upload + TOP_S
        val taken = HashSet<Long>()
        val after = HashMap<String, Long>()

        /** The clocks of the readings within 5 minutes of a stamp (two after the pump was set back), nearest to now first. */
        fun around(t0: Long): List<Long> {
            val by = ArrayList<Long>(2)
            points
                .subMap(t0 - STEP_S, true, t0 + STEP_S, true)
                .flatMap { (x, os) -> os.map { x to it } }
                .sortedWith(compareBy({ abs(it.first - t0) }, { -it.first }, { it.second }))
                .forEach { (_, o) -> if (by.all { abs(o - it) > CLOCK_SLACK_S }) by += o }
            return by.sortedBy { abs(it - offsets[0]) }
        }

        fun place(m: Mark): Pair<Long, Boolean> {
            val same = like[m.type to m.value].orEmpty()
            pins[m.key]?.let { pin ->
                if (same.size == 1 || abs(m.t0 + offsets[0] - pin) <= SAME_ENTRY_S) return pin to true
                // its stamp is another entry's of that amount now, when that is where the readings around put it
                val by = around(m.t0)
                val fits = same.map { it.second }.filter { x -> by.any { abs(m.t0 + it - x) <= SAME_ENTRY_S } }
                return (if (pin in fits || fits.isEmpty()) pin else fits.min()) to true
            }
            val by = around(m.t0)
            var tries = by + offsets.filter { o -> by.all { abs(o - it) > CLOCK_SLACK_S } }
            var twins =
                (by + offsets.take(near)).flatMap { o -> same.map { (k, x) -> Triple(abs(m.t0 + o - x), x, k) } }.filter { (d, x, k) ->
                    d <= SAME_ENTRY_S || (d <= CLOCK_SLACK_S && k !in here && x !in taken)
                }
            val t = m.t0 + tries[0]
            if (twins.isEmpty() && since != null && t < since) {
                // a stamp CareLink rewrote on a clock this answer doesn't show yet: whole quarter hours off its first place
                twins =
                    same.map { (k, x) -> Triple(abs(t - x), x, k) }.filter { (d, x, k) ->
                        k !in here && x !in taken && d <= TWIN_MAX_S && abs(d - nearest(d.toDouble(), ZONE_STEP_S)) <= SAME_ENTRY_S
                    }
            }
            twins.minWithOrNull(compareBy({ it.first }, { it.second }))?.let {
                taken += it.second
                return it.second to true
            }
            if (since == null) tries = by.ifEmpty { tries.take(1) }
            var ok = tries.map { m.t0 + it }.filter { it <= top && (since == null || it >= since) }
            var sure = ok.isNotEmpty() && by.count { m.t0 + it in ok } <= 1
            if (ok.isEmpty()) {
                // older than the last answer: CareLink lists it late, or an earlier version left it out
                ok = tries.map { m.t0 + it }.filter { it <= top }
                sure = by.count { m.t0 + it in ok } == 1
            }
            val last = after[m.type]
            val placed =
                ok.firstOrNull { last == null || it <= last + SAME_ENTRY_S } ?: ok.firstOrNull()
                    ?: minOf(upload, (last ?: Long.MAX_VALUE) - 1)
            return placed to sure
        }
        val out = arrayOfNulls<Pair<Long, Boolean>>(marks.size)
        for (i in marks.indices.reversed()) out[i] = place(marks[i]).also { after[marks[i].type] = it.first }
        return out.map { it!! }
    }
}
