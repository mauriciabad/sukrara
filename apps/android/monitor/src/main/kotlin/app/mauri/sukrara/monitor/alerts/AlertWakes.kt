// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * Where the looks are kept, for the app and its extension: one file a look, named by its [Saved.rev]. No lock: iOS ends an app that it
 * suspends while it holds one, and one that is suspended would hold it for hours.
 */
interface WakeShelf {
    enum class Put { DONE, TAKEN, FAILED }

    /** Every look there is, the newest first, each with its number (the last two or three: older ones may go). */
    suspend fun all(): List<Pair<Long, String>>

    /**
     * Adds [look] as number [rev], whole or not at all (a hard link to the finished file). [Put.TAKEN] when there is one, or a newer one:
     * who was suspended on the way comes with a number that is long gone, and its news would be read by nobody.
     */
    suspend fun put(rev: Long, look: String): Put

    /** [look] in place of number [rev], whole or not at all. A newer one may be there: [all] has that one first. */
    suspend fun replace(rev: Long, look: String)
}

/** What the system does for a look. All of it can be done again without harm: a ring by its [Ring.id], what stands as a whole. */
interface WakeDevice {
    fun now(): Moment

    suspend fun pause(ms: Long)

    /**
     * Rings [ring] at its [Ring.at], which is now. One whose [Ring.id] has rung already, by the plan of a second ago, isn't rung again.
     * false: nobody hears it, because the system refused it or its time is over (this process was suspended on the way).
     */
    suspend fun ring(ring: Ring): Boolean

    /** Ends the sound of these, if it still goes on. */
    suspend fun stop(ids: Set<String>)

    suspend fun show(standing: List<Standing>)

    /**
     * [rings] is all that is planned from [at] on: what is there already stays untouched, the new ones are added, and only then the
     * others go, so the system is never without a plan. One whose time has come since [at] rings at once. Where that is
     * [AlertWakes.CRASHED_AFTER_S] ago, this process was suspended on the way and nothing is changed: there may be a newer plan.
     * How many, from the first on, the system took.
     */
    suspend fun plan(
        rings: List<Ring>,
        at: Moment,
    ): Int
}

/**
 * The looks of two processes over one [shelf]: the app, suspended for hours in the middle of anything, and the notification extension.
 * Neither remembers anything between two looks. Each look is claimed before it rings and confirmed once it has: so of two at once one
 * starts over before anything has rung, and one that ended half way rings again (rather twice than never).
 */
class AlertWakes(
    private val shelf: WakeShelf,
    private val device: WakeDevice,
    private val ahead: Ahead = Ahead(),
) {
    /** One look at [events]; [already] as in [wake]. */
    suspend fun look(
        events: List<WakeEvent>,
        already: Set<String> = emptySet(),
    ): Waked {
        val asked = device.now()
        var news = events
        var rang = already
        while (true) {
            val saved = newest()
            val now = device.now()
            // suspended before its claim, a Mute still ends when it was to end
            val given = news.map { it.given(since(asked, now)) }
            var looked = wake(saved, given, now, rang, ahead = ahead)
            val claim = looked.claim
            val put = shelf.put(claim.rev, encode(claim))
            if (put == WakeShelf.Put.TAKEN) continue
            val silent = HashSet<String>()
            for (r in looked.rings) if (device.ring(r)) rang = rang + r.id else silent += r.slot
            if (silent.isNotEmpty()) looked = wake(saved, given, now, rang, silent, ahead)
            if (looked.stop.isNotEmpty()) device.stop(looked.stop)
            // before what stands: one that ends on the way leaves the plan of now behind, not the one before
            val taken = device.plan(looked.plan, now)
            device.show(looked.standing)
            // suspended somewhere since: what was due meanwhile rang by nothing, and whoever else came knows better what is planned
            if (since(now) >= CRASHED_AFTER_S) {
                if (put == WakeShelf.Put.DONE) news = emptyList()
                continue
            }
            // a full disk costs no ring, only that the next look rings again
            if (put == WakeShelf.Put.DONE) shelf.replace(claim.rev, encode(looked.done(taken)))
            return looked
        }
    }

    /** The newest look that can be read. One that is still under way in the other process gets its time to end. */
    private suspend fun newest(): Saved {
        while (true) {
            val all = shelf.all()
            val rev = all.maxOfOrNull { it.first } ?: 0
            val (of, saved) = all.firstNotNullOfOrNull { (of, text) -> decode(text)?.let { of to it } } ?: (0L to Saved())
            // the newest can't be read: what it planned isn't known, as of one that ended half way
            if (of != rev) return saved.copy(rev = rev, claim = true, planned = 0)
            val underWay = saved.claim && saved.moment?.let { since(it) < CRASHED_AFTER_S } == true
            if (!underWay) return saved.copy(rev = rev)
            device.pause(LOOK_AGAIN_MS)
        }
    }

    /** Seconds from [then] to [now]; another start of the device: long. */
    private fun since(
        then: Moment,
        now: Moment = device.now(),
    ): Long = (now.elapsed - then.elapsed).takeIf { it >= 0 && now.boot == then.boot } ?: CRASHED_AFTER_S

    companion object {
        /** A look takes a fraction of a second. One that is claimed and not confirmed for this long (s) has ended, or is suspended. */
        const val CRASHED_AFTER_S = 5L
        private const val LOOK_AGAIN_MS = 100L
        private val json = Json { ignoreUnknownKeys = true }

        fun encode(s: Saved): String = json.encodeToString(Saved.serializer(), s)

        fun decode(text: String): Saved? =
            try {
                json.decodeFromString(Saved.serializer(), text)
            } catch (_: SerializationException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }
    }
}
