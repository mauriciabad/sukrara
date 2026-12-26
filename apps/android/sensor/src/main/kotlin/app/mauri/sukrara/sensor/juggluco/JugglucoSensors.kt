// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.sensor.juggluco

import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import kotlinx.serialization.Serializable
import java.time.Instant
import kotlin.math.abs
import kotlin.math.roundToInt

/** From [from] on (epoch s) the readings of the sensor [serial] count, until the next turn. */
@Serializable
data class JugglucoTurn(
    val serial: String,
    val from: Long,
)

/**
 * Whose readings counted and from when, oldest first (typed state file `juggluco-sensors`): it survives a restart
 * between two sensors, and keeps the other one's values out of every history read later.
 */
@Serializable
data class JugglucoTurns(
    val turns: List<JugglucoTurn> = emptyList(),
) {
    val serial: String? get() = turns.lastOrNull()?.serial

    /** Whether a reading of [sensor] at [t] counts. Before the first turn Juggluco gave one sensor at a time: all do. */
    fun counts(sensor: String, t: Long): Boolean {
        val turn = turns.lastOrNull { it.from <= t } ?: return true
        return turn.serial == sensor || turn.serial.startsWith(UNNAMED)
    }

    /** [sensor]'s turn from [from] on. */
    fun next(sensor: String, from: Long) = JugglucoTurns((turns.filter { it.from < from } + JugglucoTurn(sensor, from)).takeLast(KEPT))

    companion object {
        /** The turns kept: a change every some days, years of them. */
        const val KEPT = 100

        /** A sensor Juggluco's answers don't name: `#` and Juggluco's number for it. */
        const val UNNAMED = "#"
    }
}

/** The sensor whose readings Sukrara takes from Juggluco, and the other one Juggluco reads now (null = only one). */
data class JugglucoPair(
    val counts: String,
    val other: String?,
)

/** What Juggluco's answers told of its sensors in this run, and whose readings count ([TwoSensors]). Not thread-safe. */
internal class JugglucoSensors(
    /** The phone's clock (epoch s). */
    private val now: () -> Long,
    /** A clock that never jumps (s). */
    private val elapsed: () -> Long,
) {
    companion object {
        /** Another start than this (s) is another sensor (the counter's minute, and a reading's way to the phone). */
        private const val SAME_START_S = 240L

        /** A sensor's first reading comes about this long after its start (s): the usual warm-up. */
        private const val FIRST_READING_S = 3600L

        /** Readings remembered per sensor: a day of minutes. */
        private const val KEPT = 1500

        /**
         * Juggluco's own list of every value of every sensor (`/x/stream`, tab-separated, `exports.cpp` `currentheader`): the
         * only answer with both sensors' values side by side. Null when it isn't that list, or not in mg/dL.
         */
        fun parseStream(body: String): List<JugglucoEntry>? {
            val lines = body.lineSequence().iterator()
            val head = if (lines.hasNext()) lines.next().trim().split('\t') else return null
            val (name, time, minute, value) = listOf("Sensorid", "UnixTime", "Min", "mg/dL").map(head::indexOf)
            if (minOf(name, time, minute, value) < 0) return null
            val rate = head.indexOf("Rate")
            val out = ArrayList<JugglucoEntry>()
            for (line in lines) {
                val c = line.split('\t')
                val t = c.getOrNull(time)?.toLongOrNull() ?: continue
                val mgdl = c.getOrNull(value)?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: continue
                val life = c.getOrNull(minute)?.toIntOrNull() ?: continue
                val serial = c[name].ifBlank { continue }
                val r = c.getOrNull(rate)?.toDoubleOrNull()?.takeIf { it.isFinite() }
                out += JugglucoEntry(Reading(Instant.ofEpochSecond(t), mgdl.roundToInt(), r, SourceId.Juggluco), serial, life)
            }
            return out
        }
    }

    private class Seen(
        var startS: Long,
        /** The start on the phone's clock (epoch s). */
        var startEpoch: Long,
        var life: Int,
        /** Its newest reading's time as the phone's clock had it (epoch s). */
        var newest: Long = Long.MIN_VALUE,
        val times: ArrayDeque<Long> = ArrayDeque(),
    )

    private val seen = HashMap<String, Seen>()

    /** Juggluco's number of a sensor (its live events have only that) → its name. */
    private val names = HashMap<Int, String>()

    var turns = JugglucoTurns()

    /** The sensor whose readings count, null = none known yet. */
    val counts: String? get() = turns.serial

    /** When the sensor that counts started, by its minute counter (epoch s); null = not seen yet. */
    val startEpoch: Long? get() = seen[counts]?.takeIf { it.life >= 0 }?.startEpoch

    fun pair(): JugglucoPair? {
        val c = counts?.takeUnless { it.startsWith(JugglucoTurns.UNNAMED) } ?: return null
        val at = elapsed()
        val other =
            seen
                .filter { (n, s) ->
                    n != c && at - s.times.last() <= TwoSensors.CHANGE_AFTER_S
                }.maxByOrNull { it.value.times.last() }
        return JugglucoPair(c, other?.key)
    }

    /**
     * Takes [entries] in: the ones not seen before (newer by their sensor's own counter), oldest first. After the phone's clock is
     * set back, old values are still ahead of it: only the counter tells them. A transmitter's next session counts from 0
     * again: its values are new by their time, and only a [live] one says so.
     */
    fun learn(entries: List<JugglucoEntry>, live: Boolean = false): List<JugglucoEntry> {
        val wall = now()
        val at = elapsed()
        return entries.sortedBy { it.reading.t }.filter { e ->
            val t = e.reading.t.epochSecond
            val when0 = at - (wall - t).coerceAtLeast(0)
            val s = seen.getOrPut(e.serial) { Seen(0, 0, -1) }
            if (e.lifeCount in 0..s.life && !(live && t > s.newest)) return@filter false
            s.newest = t
            if (e.lifeCount >= 0) {
                s.life = e.lifeCount
                s.startS = when0 - e.lifeCount * 60L
                s.startEpoch = t - e.lifeCount * 60L
            } else if (s.times.isEmpty()) {
                s.startS = when0
                s.startEpoch = t
            }
            // on the clock that never jumps, never back
            s.times += maxOf(when0, s.times.lastOrNull() ?: when0)
            if (s.times.size > KEPT) s.times.removeFirst()
            true
        }
    }

    /**
     * Juggluco didn't give its list of both now: the sensor that counts is taken as heard, so nothing changes for want of an
     * answer. The other's turn comes when it stays silent from here on.
     */
    fun heard() {
        val c = counts ?: return
        val at = elapsed()
        seen.getOrPut(c) { Seen(at, now(), -1) }.times += at
    }

    /** Juggluco's numbers, at a new connection: they may be another Juggluco's now. */
    fun forgetNumbers() = names.clear()

    /** Juggluco's number [sensorId] is the sensor [serial]; what was known of the number alone is the sensor's. */
    fun name(sensorId: Int, serial: String) {
        names[sensorId] = serial
        val unnamed = JugglucoTurns.UNNAMED + sensorId
        seen.remove(unnamed)?.let { seen.putIfAbsent(serial, it) }
        turns = JugglucoTurns(turns.turns.map { if (it.serial == unnamed) it.copy(serial = serial) else it })
    }

    /**
     * Whose live value it is: a number already known, or the sensor with the same start by its minute counter; null = ask
     * Juggluco.
     */
    fun nameOf(live: JugglucoLive): String? {
        names[live.sensorId]?.let { return it }
        if (live.lifeCount < 0) return null
        val start = live.reading.t.epochSecond - live.lifeCount * 60L
        val same =
            seen.filter { (n, s) ->
                !n.startsWith(JugglucoTurns.UNNAMED) && s.life >= 0 && abs(s.startEpoch - start) <= SAME_START_S
            }
        return same.keys.singleOrNull()?.also { names[live.sensorId] = it }
    }

    /** The sensor whose turn it is by [TwoSensors] when it isn't the one that counts; null = nothing changes. */
    fun due(): String? =
        TwoSensors.next(counts, seen.mapValues { (_, s) -> SensorSeen(s.startS, s.times) }, elapsed()).takeIf { it != counts }

    /** [sensor]'s turn begins: [byHand] at once, else a step after the last one's end that no trend goes over. */
    fun change(sensor: String, byHand: Boolean = false) {
        val last = seen[counts]?.times?.lastOrNull()?.let { now() - (elapsed() - it) }
        val from =
            when {
                // the first one known, or nothing known of the last one: its own first reading
                last == null -> seen[sensor]?.times?.firstOrNull()?.let { now() - (elapsed() - it) } ?: now()

                byHand -> last + 1

                else -> last + TwoSensors.HAND_OVER_S
            }
        turns = turns.next(sensor, from)
    }

    /** The first sensor's turn began with its first reading, long before what was seen of it: an hour after its start. */
    fun sinceItsStart() {
        val only = turns.turns.singleOrNull() ?: return
        val first = (startEpoch ?: return) + FIRST_READING_S
        if (first < only.from) turns = JugglucoTurns(listOf(only.copy(from = first)))
    }

    /** None of [serials] was ever read: another Juggluco (another person's, or set up anew), so nothing remembered holds. */
    fun another(serials: Set<String>): Boolean =
        serials.isNotEmpty() && turns.turns.isNotEmpty() && turns.turns.none { it.serial in serials }
}
