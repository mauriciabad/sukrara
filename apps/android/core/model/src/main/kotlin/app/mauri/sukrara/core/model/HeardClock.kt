// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model

import java.time.Duration
import java.time.Instant
import kotlin.concurrent.Volatile

/**
 * This device's time, put right by the readings that come from elsewhere (#396; contracts/sources/clock.json, the Mac's
 * `HeardClock`): **it can't be earlier than a reading was when it came, plus the time that has passed since**, measured on the
 * clock that never jumps ([elapsed]). So with this device's clock behind, a reading keeps the age it has, a new one is taken in as
 * what it is, and the alert rules see no jump. With the clock right (or ahead) it is the device's own, to the millisecond.
 *
 * Only a source that brings its own times says anything ([heard]): another Sukrara, an account, a site. What this phone stamps
 * itself (its sensor, an app on it) goes by its clock, whatever that says ([stamps]); a change of source forgets what was heard ([forget]).
 */
class HeardClock(
    private val device: Clock,
    /** The clock that never jumps, in ms; null = unknown (it then goes by the device's own). */
    private val elapsed: () -> Long?,
) : Clock {
    /** It was [at] when this device's clock said [here] and the one that never jumps [ms]. */
    private class Mark(
        val at: Instant,
        val here: Instant,
        val ms: Long?,
        /** A stored reading's time alone: how old it is by now nobody knows. */
        val guess: Boolean = false,
    )

    @Volatile private var mark: Mark? = null

    /** A time earlier than [mark]'s, heard once: the next one decides. */
    @Volatile private var doubt: Mark? = null

    /** The last answer of a server, by its own time. */
    @Volatile private var server: Mark? = null

    /** The readings in use are stamped by this device: nobody else's word counts. */
    @Volatile private var own = false

    @Volatile override var takenBack = 0
        private set

    override val zone get() = device.zone

    override fun now(): Instant = now(device.now())

    private fun now(here: Instant): Instant = mark?.by(here)?.takeIf { it > here + TOLERANCE } ?: here

    override val behind: Duration?
        get() {
            val here = device.now()
            if (server?.by(here)?.let { near(it, here) } == true) return null // the other one is ahead
            return Duration.between(here, now(here)).takeIf { it > TOLD && mark?.guess == false }
        }

    override fun here(at: Instant): Instant = device.now().let { at.minus(Duration.between(it, now(it))) }

    override fun served(at: Instant) {
        server = mark(at)
        // somebody ahead of this device's clock was believed before: it was right
        val here = device.now()
        if (near(at, here) && now(here) != here) set(here)
    }

    override fun heard(answer: Collection<Instant>) {
        val latest = server?.by(device.now())?.plus(TOLD) ?: Instant.MAX
        answer.filter { it <= latest }.maxOrNull()?.let { heard(it) }
    }

    override fun heard(
        at: Instant,
        live: Boolean,
    ) {
        val here = device.now()
        if (own || at > here + MOST) return
        val now = now(here)
        val said = server?.by(here)
        // a server says that this device's clock is right, whatever a reading or the wearer's phone does: nothing moves
        if (said != null && near(said, here)) return set(here)
        // without one only what is said at that very moment tells the time: a message kept somewhere may be dated by a clock that was
        // ahead then
        if (!live && said == null) return
        // the wearer's phone was well ahead and is right again: it says the same as this device's clock. (Not for a few minutes: a
        // message that comes a little late would say the same with this clock behind)
        if (said == null && near(at, here) && now > here + TOLD) return set(here)
        val server = if (live) null else said
        val was = mark
        when {
            // ahead of what a server says too: one entry with a wrong date, an uploader whose clock is fast
            server != null && at > server + TOLD -> {
                return
            }

            at > now + TOLERANCE || (was?.guess == true && now != here) -> {
                set(if (server != null) maxOf(at, server) else at)
            }

            // nothing is known better than that this device's clock is right
            now == here -> {
                if (near(at, here)) {
                    set(here)
                } else if (was == null || at > was.by(here)) {
                    set(at)
                }
            }

            near(at, now) || (server != null && near(server, now)) -> {
                set(now)
            }

            // earlier than it should be: late, or the clock that was ahead is right again
            else -> {
                val before = doubt
                val again = before != null && at > before.at && near(before.by(here), at, AGREES)
                if (again && (live || at > here - TOLD)) set(at) else doubt = mark(at)
            }
        }
    }

    override fun stored(newest: Instant) {
        val here = device.now()
        if (!own && mark == null && newest > here + TOLERANCE &&
            newest < here + KEPT
        ) {
            mark = Mark(newest + UNKNOWN_AGE, here, elapsed(), guess = true)
        }
    }

    override fun forget() {
        mark = null
        doubt = null
    }

    override fun stamps(own: Boolean) {
        this.own = own
        if (own) forget()
    }

    /** It is [at] now. Earlier than it was taken to be: somebody's clock was ahead and believed. */
    private fun set(at: Instant) {
        val here = device.now()
        val was = now(here)
        mark = mark(at)
        doubt = null
        // (a late word with this clock right moves nothing)
        if (was > now(here) + TOLERANCE) takenBack++
    }

    private fun mark(at: Instant) = Mark(at, device.now(), elapsed())

    /** What time it is by this mark, with this device's clock at [now]. */
    private fun Mark.by(now: Instant): Instant {
        val passed = ms?.let { was -> elapsed()?.minus(was)?.takeIf { it >= 0 } } ?: Duration.between(here, now).toMillis().coerceAtLeast(0)
        return at.plusMillis(passed)
    }

    private fun near(
        a: Instant,
        b: Instant,
        by: Duration = TOLERANCE,
    ) = a <= b + by && b <= a + by

    companion object {
        /** Two right clocks differ by less (the alert rules' `CLOCK_BACK_TOLERANCE_S`). */
        val TOLERANCE: Duration = Duration.ofMinutes(1)

        /** Behind by more than this the person is told. */
        val TOLD: Duration = Duration.ofMinutes(5)

        /** Two times heard one after the other are of one clock: as far apart as the time that passed between them. */
        val AGREES: Duration = Duration.ofSeconds(30)

        /** A stored reading dated after now, at a start: nobody knows how old it is. As old as this: struck through, never a value of now. */
        val UNKNOWN_AGE: Duration = Duration.ofMinutes(10)

        /** A stored one dated further ahead than this says nothing about the clock. */
        val KEPT: Duration = Duration.ofDays(2)

        /** Nor does anything heard that is further ahead: no clock is set back this far, a damaged or absurd time is. */
        val MOST: Duration = Duration.ofDays(366)
    }
}

/**
 * What one keeper of readings took in only because somebody else said that it is later than this device's clock says (#396; the Mac's
 * `TakenAhead`): without that word they'd have been refused as from the future. Once the word proves wrong ([Clock.takenBack]: the
 * wearer's clock was ahead, this one right) they are left [out] of what shows and of what the alert rules hear: else the last of them
 * would be the newest until its time comes, and a new low reach neither. Nothing is deleted, and if the word was right after all they
 * are back at once.
 *
 * **With this device's clock right no right reading is ever left out:** one is noted only if it is dated over 5 minutes after that clock
 * as it comes. What was read from a history, an import or a sensor of its own never is.
 */
class TakenAhead(
    private val clock: Clock,
    /** The clock that never jumps, in ms; null = unknown, then nothing is left out. */
    private val elapsed: () -> Long?,
) {
    /** When it came first, by [elapsed]: a clock moved by hand meanwhile changes nothing. */
    private class Came(
        val ms: Long,
        val mgdl: Int,
    )

    private val came = mutableMapOf<Instant, Came>()
    private var seen = clock.takenBack

    /** The times of those left out. */
    var out: Set<Instant> = emptySet()
        private set

    /** [new] came (or nothing, and the time may have proved another). True: others are left out than before. */
    fun took(new: List<Reading>): Boolean {
        val ms = elapsed() ?: return false
        val before = out
        val now = clock.now()
        val latest = clock.here(now) + LIMIT
        // (the same one told again says nothing new: it is as wrong as it was)
        for (r in new.filter { came[it.t]?.mgdl != it.mgdl }) {
            if (r.t > latest) came[r.t] = Came(ms, r.mgdl) else came.remove(r.t)
            out = out - r.t
        }
        if (came.size > MOST) came.keys.sorted().take(came.size - MOST + 60).forEach { came.remove(it) }
        val turned = clock.takenBack != seen
        seen = clock.takenBack
        if (!turned && out.isEmpty()) return out != before
        // from the future still, by what is known now of the moment it came
        val wrong = came.filter { (t, one) -> t > now.plusMillis(one.ms - ms) + LIMIT }.keys
        out = if (turned) wrong.toSet() else out.intersect(wrong)
        return out != before
    }

    /** Another person's readings from here on. */
    fun clear() {
        came.clear()
        out = emptySet()
        seen = clock.takenBack
    }

    companion object {
        /** How far ahead of now a reading is taken in anyway (`reading-in-future`, the hub's tolerance). */
        val LIMIT: Duration = Duration.ofMinutes(5)
        private const val MOST = 1500
    }
}
