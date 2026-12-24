// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.alerts

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * One alert firing: the [n]th of its episode, from [reading] (null for no data without a reading), [threshold] that
 * matched, [treated] = the treatments the headline acknowledges (0, 1, 2 = two or more; SPEC §1 "Headline").
 */
@Serializable
data class Firing(
    val kind: AlertKind,
    val id: String,
    val n: Int,
    val reading: AlertReading?,
    val threshold: Double,
    val at: Long,
    val treated: Int = 0,
    /** A follower shows the wearer's very low escalated: nobody answered it on the wearer's phone (#39). */
    val escalated: Boolean = false,
    /** No data waits, the source shows the same number still: a silent notice, not the alarm (SPEC §1 "The same number"). */
    val waiting: Boolean = false,
    /** [reading] is a number of unknown age (SPEC §1): the alert says so. */
    val unsure: Boolean = false,
    /** [reading] is over 15 min old and the source still shows it (SPEC §1 "A low that lasts"): said as an old number. */
    val still: Boolean = false,
) {
    /** The clock was set back by [delta] s: its reading and when it rang move with it, so a newer reading is newer (#355). */
    fun shiftedBack(delta: Long): Firing = copy(reading = reading?.shiftedBack(delta), at = at.shiftedBack(delta))
}

/**
 * This device's notification actions on one side: muted until [until] (0 = not), repeats relaxed to [relaxMin]
 * (0 = not). [backSince]: since when the side has been back by the margin without crossing out again (0 = it isn't).
 */
@Serializable
data class Snooze(val until: Long = 0, val relaxMin: Int = 0, val backSince: Long = 0) {
    val isEmpty: Boolean get() = until == 0L && relaxMin == 0
}

/** Why an episode is quiet right now (for the UI; null = alerting). */
@Serializable
enum class EpisodeQuiet { TREATMENT, FALLING, RISING, NOTIFICATION, ALL }

/**
 * One episode (SPEC §1): a stretch of time on one [side]. Mutable, owned by one [AlertEngine]; [copy] for snapshots.
 */
@Serializable
class Episode(val side: Side, var start: Long, var kind: AlertKind) {
    /** The condition held at the last evaluation, and when it last did. */
    var on: Boolean = true
    var lastIn: Long = start

    /** The firing whose notification is up (gone when the condition goes, a mute starts or the kind changes). */
    var shown: Firing? = null
    var n: Int = 0
    var firedAt: Long? = null
    var firedKind: AlertKind = kind
    var quiet: EpisodeQuiet? = null
    var quietUntil: Long = 0

    /** When the next alert is due (Long.MAX_VALUE = never), from the last evaluation. */
    var next: Long = start

    /** *Unmute* / *Alert me anyway* at this time (0 = never): treatments up to then and the trend quiets are lifted. */
    var lifted: Long = 0

    /** Lifted since the last alert: the next match alerts at once. */
    var liftPending: Boolean = false

    /**
     * Since when the side has been out of range in a row (by the margin, SPEC §1 #37; 0 = it is back): a waiting first
     * alert counts from here.
     */
    var outSince: Long = start

    /** The clock was set back by [delta] s: every time moves with it (what is due stays as far away as it was). */
    fun shiftBack(delta: Long) {
        start = start.shiftedBack(delta)
        lastIn = lastIn.shiftedBack(delta)
        firedAt = firedAt?.shiftedBack(delta)
        quietUntil = quietUntil.shiftedBack(delta)
        next = next.shiftedBack(delta)
        lifted = lifted.shiftedBack(delta)
        outSince = outSince.shiftedBack(delta)
        shown = shown?.shiftedBack(delta)
    }

    fun copy(): Episode =
        Episode(side, start, kind).also {
            it.on = on
            it.lastIn = lastIn
            it.shown = shown
            it.n = n
            it.firedAt = firedAt
            it.firedKind = firedKind
            it.quiet = quiet
            it.quietUntil = quietUntil
            it.next = next
            it.lifted = lifted
            it.liftPending = liftPending
            it.outSince = outSince
        }
}

/**
 * Everything one [AlertEngine] must keep across a process restart: open episodes (so an ongoing alert isn't taken for
 * a new one and rings again: "two sounds at once" after an update), this device's mutes / Remind less, its
 * Mute all, the last reading and the few minutes before it (the trend) and when the reading source started (no data
 * counts from the newer of the two, also from the alarm receiver with the service dead).
 */
@Serializable
data class AlertMemory(
    val episodes: Map<AlertGroup, Episode> = emptyMap(),
    val snoozes: Map<Side, Snooze> = emptyMap(),
    val muteAllUntil: Long = 0,
    val last: AlertReading? = null,
    /** The last few minutes of readings: the falling / rising quiet's trend, also from the alarm with the service dead. */
    val recent: List<AlertReading> = emptyList(),
    val sourceStart: Long = 0,
    val sourceDelivered: Boolean = false,
    val sameNumber: SameNumberMemory? = null,
    val held: List<AlertReading> = emptyList(),
    /** The reading's time whose sensor's end was said ([AlertEngine.sensorIs]), 0 = none. */
    val endSaid: Long = 0,
)

/** Which number a source that can't date its glucose still shows (contracts/sources/dexcom-app/health.json `shown`). */
@Serializable
enum class ShownNumber {
    /** The last reading's, and it can be a steady glucose: no data waits (SPEC §1 "The same number"). */
    STEADY,

    /** The last reading's, and it can't be steady: LOW, HIGH, a slanted arrow. */
    OLD,

    /** The newest one of unknown age. */
    HELD,
}

/**
 * The source still showed the number [mgdl] of [t] ([shown]: the last reading's, or a held one), believed [until] (SPEC §1
 * "The same number", "A low that lasts").
 */
@Serializable
data class SameNumberMemory(
    val until: Long,
    val t: Long,
    val mgdl: Int,
    val shown: ShownNumber = ShownNumber.STEADY,
)

/** Which rules a device runs (SPEC §2/§3): the wearer, or a follower with its own rules or mirroring the wearer. */
@Serializable
enum class AlertRole { WEARER, FOLLOWER_OWN, FOLLOWER_MIRROR }

/**
 * The persisted alert state of one device ([AlertMachine.snapshot]), stored by the runtime in a typed DataStore.
 * [local] drives this device's notifications; [shared] is the wearer's second run without this device's actions
 * (what the followers get, SPEC §2) — saved too, so a restart doesn't re-publish `fire` and ring the followers twice.
 * [role] tags it: a state saved under another role is dropped. Settings are not here: they live in the settings store.
 */
@Serializable
data class AlertState(
    val v: Int = VERSION,
    val role: AlertRole,
    val local: AlertMemory = AlertMemory(),
    val shared: AlertMemory? = null,
    val mirror: MirrorMemory? = null,
    /** The newest `now` the machine has seen: a later `now` before it means the clock was set back. */
    val lastNow: Long = 0,
    /** The wearer's wait for an answer to a very low (#39): kept, so a restart neither escalates twice nor forgets it. */
    val escalation: EscalationMemory = EscalationMemory(),
    /** The doses of the last two days and what is known of their ages (#359). */
    val doses: KnownDoses = KnownDoses(),
) {
    companion object {
        const val VERSION = 1
    }
}

/**
 * The wearer's escalation of a very low (SPEC §4 "No answer to a very low", #39): [id] = the newest very-low firing the
 * followers got in this stretch (null = none), [since] = the stretch's first very-low firing, [sent] = escalated,
 * [answered] = answered on this phone since [since].
 */
@Serializable
data class EscalationMemory(val id: String? = null, val since: Long = 0, val sent: Boolean = false, val answered: Boolean = false)

/** [AlertState] ⇄ JSON. */
object AlertStateCodec {
    private val json =
        Json {
            ignoreUnknownKeys = true
            allowSpecialFloatingPointValues = false
        }

    fun encode(state: AlertState): String = json.encodeToString(AlertState.serializer(), state)

    /**
     * The saved state, or null when it is missing, corrupt or of another version: the caller starts empty (an
     * ongoing alert may ring again, the safe direction) and never trusts a Mute all it couldn't read.
     */
    fun decode(text: String): AlertState? =
        try {
            json.decodeFromString(AlertState.serializer(), text).takeIf { it.v == AlertState.VERSION }
        } catch (e: SerializationException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        }
}
