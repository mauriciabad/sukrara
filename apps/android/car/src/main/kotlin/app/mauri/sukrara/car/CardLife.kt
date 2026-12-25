// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.car

import android.app.PendingIntent
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * When our card in the car begins and ends (docs/58 "How a card ends"): one [CardSession] after the other for as long as the process
 * lives, because a goodbye goes on after its drive, and the next drive has to know of it.
 *
 * **What the car held of a card never comes back on the next one.** Android Auto keeps an ended session's card for some seconds, and a
 * new session of ours takes that card over, with its picture. So a goodbye that is still being said is taken back and the card goes on,
 * and after an end no card begins for [REST_MS] ([restsMs]).
 *
 * On the car thread, [scope]'s.
 */
internal class CardLife(
    private val scope: CoroutineScope,
    private val session: CardSession,
    private val shelf: CoverShelf,
    /** A clock that stands still while the phone sleeps: Android Auto forgets nothing meanwhile either. */
    private val nowMs: () -> Long = SystemClock::uptimeMillis,
) {
    /** There is a session, also while it says goodbye. */
    private var there = false
    private var play: Play? = null
    private var song: Song? = null

    private var goodbye: Job? = null
    private var emptying: Job? = null

    /** When the last card ended. */
    private var endedAtMs: Long? = null

    /** The car lists it: a session without a state or a song has no card. */
    private val listed: Boolean get() = play != null && song != null

    /** How long no card may begin yet, ms; 0 = [open] may be called. */
    fun restsMs(): Long {
        val ended = endedAtMs
        return if (there || ended == null) 0 else (ended + REST_MS - nowMs()).coerceAtLeast(0)
    }

    /** The card there is, also out of its goodbye, else a new one; the rest as [CardSession.open] has it. @return there was one. */
    fun open(
        keys: PendingIntent?,
        remote: MusicRemote,
    ): Boolean {
        goodbye?.cancel()
        emptying?.cancel()
        val was = there
        there = true
        session.open(keys, remote)
        return was
    }

    fun post(play: Play) {
        this.play = play
        session.post(play)
    }

    fun post(
        song: Song,
        pictures: CarPictures,
    ) {
        this.song = song
        session.post(song, pictures)
    }

    /** [CardSession.listAgain], while there is a card. */
    fun listAgain() {
        if (there) session.listAgain()
    }

    /**
     * Says "paused" and takes the glucose off ([Face.Plain] twice) at once. The session ends [GOODBYE_MS] after the car has no glucose of
     * ours any more, which on a slow phone is seconds later, and [GOODBYE_MOST_MS] from now at the latest: behind some cards the car opens
     * nothing. Its buttons work until then.
     */
    fun close() {
        if (!there) return
        if (!listed) {
            end()
            return
        }
        goodbye?.cancel()
        // first: it ends whatever fails below
        goodbye =
            scope.launch {
                withTimeoutOrNull(GOODBYE_MOST_MS - GOODBYE_MS) { shelf.held.first { it?.glucose == null } }
                delay(GOODBYE_MS)
                end()
            }
        shelf.takeGlucose()
        play?.let { session.post(it.paused(SystemClock.elapsedRealtime())) }
        song?.let { session.post(it, plainPictures(it, shelf)) }
    }

    /** Ends it now: its card goes, and the picture that the car holds of it. */
    fun drop() {
        if (!there) return
        goodbye?.cancel()
        end()
    }

    private fun end() {
        if (listed) endedAtMs = nowMs()
        there = false
        play = null
        song = null
        session.end()
        shelf.cardGone()
        // its last cover, without glucose, stays for a car that asks late
        emptying?.cancel()
        emptying =
            scope.launch {
                delay(REST_MS)
                shelf.clear()
            }
    }

    companion object {
        /** The car gets to draw a cover that it has opened, ms. */
        const val GOODBYE_MS = 2_000L

        /** A cover that isn't opened by then won't be, ms: one took 2.7 s on a very busy phone with the card in front. */
        const val GOODBYE_MOST_MS = 10_000L

        /**
         * How long there is no card of ours after one ended, ms. Android Auto keeps an ended session's card for 3 s, counted from when its
         * own busy main thread gets to it: 3.0 to 6.7 s in 26 ends on the bench.
         */
        const val REST_MS = 10_000L
    }
}
