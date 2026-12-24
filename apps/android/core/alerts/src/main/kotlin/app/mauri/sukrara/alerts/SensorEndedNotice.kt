// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.alerts

import app.mauri.sukrara.core.model.SensorPhase
import app.mauri.sukrara.core.model.SensorTiming
import kotlinx.serialization.Serializable
import kotlin.math.abs

/**
 * What the source says now of its sensor's end (epoch s), as [SensorTiming.phase] reads it: [start] (0 = not said: every
 * reading is this sensor's), [end] (0 = not known any more, [Rules.NEVER] = none known), [endedAt] = when the source said that it ended (null = it
 * doesn't say; [Rules.NEVER] = it has ended, whatever came before) and [sourceStart] = when the source started, while no
 * reading has come since (null = long ago). [id]: the source's identity of the sensor (null = none).
 * [saidAt]: when the source last answered without knowing another sensor (null = it can't be reached, [Rules.NEVER] = it
 * says so now). [dated]: its dates are the sensor's own; false = someone typed the start in (a Nightscout site's). [shownUntil]: until
 * when the source's app still shows the last reading's number ([AlertEngine.shownUntil]; null = it doesn't): that only puts the notice off.
 */
data class SensorEndNow(
    val end: Long,
    val endedAt: Long? = null,
    val sourceStart: Long? = null,
    val start: Long = 0,
    val id: String? = null,
    val saidAt: Long? = Rules.NEVER,
    val dated: Boolean = true,
    val shownUntil: Long? = null,
) {
    /**
     * The source itself stands behind the end, its [latest] reading being the last: it answered after the readings had stopped.
     */
    fun said(latest: Long?): Boolean =
        saidAt != null &&
            saidAt > maxOf(if (endedAt == null) end else 0L, (latest ?: 0L) + SensorTiming.STOPPED_AFTER_S)

    /** Its end can be told as *Sensor ended* after the [latest] reading: else only that no readings come. */
    fun sure(latest: Long?): Boolean = dated && said(latest)

    /** Since when nothing was heard of it: its [latest] reading, or the source's start (one ahead of the clock says nothing). */
    fun heard(
        latest: Long?,
        now: Long,
    ): Long? = listOfNotNull(latest, sourceStart?.takeIf { it <= now }).maxOrNull()

    fun phase(
        latest: Long?,
        now: Long,
    ): SensorPhase = SensorTiming.phase(start, start, end, latest, now, endedAt, sourceStart?.takeIf { it <= now }, shownUntil)
}

/** What the notice does: ring, show without sound (a restart, readings that were back only for a moment, surer words), or go. */
enum class SensorEndedEffect { RING, SHOW, CLEAR }

/**
 * As saved, also once it went: the sensor it is about ([id], [end] epoch s), whether it is [up], whether this stop rang
 * (false = *Mute all* holds it, or it is [shown] without sound until no data is on again), when it last did or was so shown
 * ([rangAt]), whether the person swiped it away, and whether it says for sure that the sensor ended ([sure]). The first reading back after its first ring ([backAt]) and after its last one ([againAt]),
 * null = none; whether those readings have proved another sensor ([disproved]), and whether a ring was taken back at once and
 * so doesn't count ([takenBack], once). The newest reading known while it is up ([latest]), and when one last came that was newer
 * and yet old ([lateAt]).
 */
@Serializable
data class SavedSensorEnded(
    val end: Long,
    val id: String? = null,
    val rang: Boolean = false,
    val seen: Boolean = false,
    val up: Boolean = true,
    val sure: Boolean = true,
    val rangAt: Long? = null,
    val backAt: Long? = null,
    val againAt: Long? = null,
    val disproved: Boolean = false,
    val takenBack: Boolean = false,
    val shown: Boolean = false,
    val latest: Long? = null,
    val lateAt: Long? = null,
) {
    /** The person can see it. */
    val visible: Boolean get() = up && (rang || shown)
}

/**
 * THE rules of *Sensor ended* on a device that doesn't read the wearer's own sensor (SPEC §10; the Mac's SensorEndedNotice
 * the same): a follower's phone and every Mac. No data is quiet from the sensor's end on, so this one notice says that the
 * readings stopped. The phone that reads your own glucose has its own (`SensorEndNotifier`) and never runs this.
 *
 * Where the source doesn't stand behind the end (this phone is the one cut off, a new sensor may be on) the readings have
 * stopped all the same and nothing else says it here, so it rings with other words ([sure]). A Mac's no data rings then.
 *
 * An end that another sensor has disproved ([disproves]) is over: no data counts as always, and nothing is said here.
 */
class SensorEndedNotice(
    saved: SavedSensorEnded? = null,
) {
    /** What to save: the notice up, or the last one, so that the same stop never rings twice. null = none yet. */
    var state: SavedSensorEnded? = saved
        private set

    /** Its words: *Sensor ended*, or only that no readings come. */
    val sure: Boolean get() = state?.sure ?: true

    private val up: SavedSensorEnded? get() = state?.takeIf { it.up }

    /**
     * THE words for [sensor]'s end after the [latest] reading, wherever this device says it: the notice's own while it is up,
     * and by the same rule while it isn't (off, its readings just stopping).
     */
    fun sureOf(
        sensor: SensorEndNow?,
        latest: Long?,
    ): Boolean = up?.sure ?: sensor?.sure(latest) ?: true

    /**
     * The rules at [now]: the source's [sensor] (null = it says nothing of it now, which changes nothing), its newest
     * reading's time ([latest]), whether the notice and the alerts are on, and this device's Mute all ([muteAllUntil], 0 =
     * off). [read]: a reading of that sensor came here while it was new, so its end is news however late this device learns it.
     * [quietUntil]: no data is off until then, by the night rule or by the day's alone ([AlertSettings.noDataOffUntil], 0 = it
     * isn't): it shows without sound, and rings then.
     */
    fun evaluate(
        sensor: SensorEndNow?,
        latest: Long?,
        on: Boolean,
        muteAllUntil: Long,
        now: Long,
        read: Boolean = false,
        quietUntil: Long = 0,
    ): SensorEndedEffect? {
        if (!on) return end()
        val phase = sensor?.phase(latest, now)
        val fresh = latest?.takeIf { now - it <= SensorTiming.STOPPED_AFTER_S }
        // running or warming up: another sensor (or the same one, its end moved)
        if (sensor != null && (phase == SensorPhase.ACTIVE || phase == SensorPhase.WARMING)) {
            val gone = if (fresh != null) back(fresh, now) else end()
            if (sensor.id == null || sensor.id != state?.id) state = null
            return gone
        }
        // a reading of now: it still sends, whatever the source says of it. The hub's reading comes before its sensor, and a
        // wearer's phone with 0.26.0 says *ended* at the planned end
        if (fresh != null) return back(fresh, now)
        if (sensor == null) return null
        // noted when it comes, also while a start still gives the readings their time
        late(sensor, latest, now)
        if (phase != SensorPhase.ENDED) return null
        val heard = heard(sensor, latest, now)
        if (heard != null && now - heard <= SensorTiming.STOPPED_AFTER_S) return null
        if (disproves(sensor, latest)) return end()
        val muted = muteAllUntil > now
        val quiet = !muted && quietUntil > now
        val sure = sensor.sure(latest)
        val was = state?.takeIf { it.isOf(sensor, latest) }
        // readings were back for long enough since the last ring: this is another stop, to be told as the first one
        val again = was != null && was.rang && was.stoppedAgain(latest)
        if (was == null || !was.up) {
            val ended = listOfNotNull(sensor.end.takeIf { it in 1..now }, latest).maxOrNull()
            if (ended == null || (was == null && !read && now - ended > RECENT_S)) return null
            val told = was?.rang == true && !again
            val rings = !told && !muted && !quiet
            val shows = !told && quiet
            state =
                SavedSensorEnded(
                    end = sensor.end.takeIf { it > 0 } ?: was?.end ?: ended,
                    id = sensor.id ?: was?.id,
                    rang = told || rings,
                    sure = sure,
                    rangAt = if (rings || shows) now else was?.rangAt,
                    // the hour goes on over a stop and its ring
                    backAt = was?.backAt,
                    againAt = was?.againAt.takeIf { !rings && !shows },
                    takenBack = was?.takenBack == true,
                    shown = shows,
                    latest = latest,
                )
            return if (told || shows) SensorEndedEffect.SHOW else SensorEndedEffect.RING.takeIf { rings }
        }
        if (again && muted) {
            state = was.copy(rang = false, seen = false)
            return SensorEndedEffect.CLEAR
        }
        val untold = !was.rang || again
        val rings = untold && !muted && !quiet
        // held until no data is on again, without a sound: another stop, or Mute all ended meanwhile
        val shows = quiet && (again || !was.visible)
        val surer = sure && !was.sure
        state = was.copy(rang = rings || (was.rang && !shows), shown = shows || (was.shown && !rings), sure = sure || was.sure)
        if (rings || shows) state = state?.copy(rangAt = now, againAt = null, seen = false)
        return when {
            rings -> SensorEndedEffect.RING
            shows || (surer && was.visible && !was.seen) -> SensorEndedEffect.SHOW
            else -> null
        }
    }

    /**
     * Another sensor is on, although nobody has said so: the end [sensor] tells of quiets no data no more (SPEC §1). Its
     * readings still came an hour after the first one that followed the ring, or its [latest] one is more than a day past the end.
     */
    fun disproves(
        sensor: SensorEndNow?,
        latest: Long?,
    ): Boolean =
        sensor != null &&
            (outlived(sensor.end, latest) || state?.takeIf { it.isOf(sensor, latest) }?.disproved == true)

    /**
     * The person swiped or clicked it away: it stays away until the readings come back and stop again. One shown without sound
     * has told them, so it doesn't ring later.
     */
    fun seen() {
        state = up?.let { it.copy(seen = true, rang = it.visible, shown = false) } ?: state
    }

    /** The device's clock was set back by [delta] (s): its own times move with it, never the sensor's end. */
    fun shiftBack(delta: Long) {
        state =
            state?.let {
                it.copy(
                    rangAt = it.rangAt?.minus(delta),
                    backAt = it.backAt?.minus(delta),
                    againAt = it.againAt?.minus(delta),
                    latest = it.latest?.minus(delta),
                    lateAt = it.lateAt?.minus(delta),
                )
            }
    }

    /** After a restart: what is up shows again without sound, unless it was swiped away. */
    fun resume(): SensorEndedEffect? = SensorEndedEffect.SHOW.takeIf { up?.let { it.visible && !it.seen } == true }

    /** Another person's readings, or none any more: nothing of the last sensor is kept. */
    fun clear(): SensorEndedEffect? = end().also { state = null }

    /**
     * When to evaluate again without a new input: when the readings will have stopped, or the end of what holds it (Mute all,
     * [quietUntil]); null = never.
     */
    fun nextCheckAt(
        sensor: SensorEndNow?,
        latest: Long?,
        muteAllUntil: Long,
        now: Long,
        quietUntil: Long = 0,
    ): Long? {
        val silent = sensor?.let { heard(it, latest, now) }?.let { it + SensorTiming.STOPPED_AFTER_S + 1 } ?: 0L
        // a word of the source that it ended goes before the number it still shows
        val stopped = maxOf(silent, sensor?.shownUntil?.takeIf { sensor.endedAt == null } ?: 0L)
        up?.let {
            // told, and nothing has come back since
            if (it.rang && !it.stoppedAgain(latest)) return null
            // held, or another stop to tell; after a start the readings get their time first
            val until = if (muteAllUntil > now) muteAllUntil else quietUntil
            return maxOf(until, stopped).takeIf { at -> at > now && at != Rules.NEVER }
        }
        if (sensor == null || sensor.end == Rules.NEVER) return null
        // said to have ended, its planned end doesn't count
        return maxOf(sensor.end.takeIf { sensor.endedAt == null } ?: 0L, stopped).takeIf { it > now }
    }

    /**
     * While it is up, a newer reading that is old already: the rest of what was missed may be right behind it (a Bluetooth
     * backlog comes oldest hour first), or a source is always this late. The readings get their time again, as after a start.
     */
    private fun late(
        sensor: SensorEndNow,
        latest: Long?,
        now: Long,
    ) {
        val was = up?.takeIf { it.isOf(sensor, latest) } ?: return
        if (latest == null || latest == was.latest) return
        state = was.copy(latest = latest, lateAt = if (was.latest != null && latest > was.latest) now else was.lateAt)
    }

    /** Since when nothing was heard of [sensor], the readings that came late counted from when they came. */
    private fun heard(
        sensor: SensorEndNow,
        latest: Long?,
        now: Long,
    ): Long? = listOfNotNull(sensor.heard(latest, now), up?.takeIf { it.isOf(sensor, latest) }?.lateAt?.takeIf { it <= now }).maxOrNull()

    /**
     * [sensor] is the one this was about: by its id, or without one by its end, which a restart may have lost (the newest
     * reading then tells). A new sensor in between was seen running, which has dropped this one already.
     */
    private fun SavedSensorEnded.isOf(
        sensor: SensorEndNow,
        latest: Long?,
    ): Boolean =
        when {
            sensor.id != null && id != null -> sensor.id == id
            sensor.end > 0 -> abs(sensor.end - end) <= RECENT_S
            else -> latest == null || latest - end <= RECENT_S
        }

    /**
     * Readings were back for [AGAIN_S] since the last ring, gaps or not, the newest at [latest]. None seen coming back: they came
     * while this device was closed or cut off, and count from the ring.
     */
    private fun SavedSensorEnded.stoppedAgain(latest: Long?): Boolean =
        latest != null && (againAt ?: rangAt)?.let { latest - it >= AGAIN_S } == true

    private fun end(): SensorEndedEffect? {
        val was = up ?: return null
        // held it never rang: nothing to remember
        state = if (was.rang || was.takenBack || was.backAt != null) was.copy(seen = false, up = false, shown = false) else null
        return SensorEndedEffect.CLEAR.takeIf { was.visible }
    }

    /** Readings come (again), the newest at [latest]: it goes, and what they prove is remembered. */
    private fun back(
        latest: Long,
        now: Long,
    ): SensorEndedEffect? {
        val was = state?.takeIf { it.rang || it.backAt != null } ?: return end()
        // the answer it rang at brought them: that ring told nothing
        val sameAnswer = was.up && was.rang && !was.takenBack && was.rangAt?.let { now - it in 0..SAME_ANSWER_S } == true
        val since = was.backAt?.takeIf { it <= latest } ?: latest
        state =
            if (sameAnswer) {
                was.copy(up = false, seen = false, rang = false, takenBack = true)
            } else {
                was.copy(
                    up = false,
                    seen = false,
                    shown = false,
                    backAt = since,
                    againAt = was.againAt?.takeIf { it <= latest } ?: latest,
                    disproved = was.disproved || latest - since >= BACK_S,
                )
            }
        return SensorEndedEffect.CLEAR.takeIf { was.visible }
    }

    companion object {
        /** Told at most this long after it ended (s) where no reading of that sensor came while it was new: who follows since
         * today hears nothing of last week's. */
        const val RECENT_S = 12 * 3600L

        /** A reading this long past the end (s) is another sensor's: no sensor sends for longer than its 12 extra hours. */
        const val ANOTHER_S = 24 * 3600L

        /** Readings that come this long after the first one back (s) are another sensor's, or of one that hasn't ended. */
        const val BACK_S = 3600L

        /** Readings back for this long since the last ring (s), and the next stop rings too. */
        const val AGAIN_S = 15 * 60L

        /** A reading this soon after the ring (s) came with the same answer of the source. */
        const val SAME_ANSWER_S = 10L

        /** Whether [latest] is more than a day past [end] (epoch s; 0 and [Rules.NEVER] = none known). */
        fun outlived(
            end: Long,
            latest: Long?,
        ): Boolean = end > 0 && end != Rules.NEVER && latest != null && latest - end > ANOTHER_S
    }
}
