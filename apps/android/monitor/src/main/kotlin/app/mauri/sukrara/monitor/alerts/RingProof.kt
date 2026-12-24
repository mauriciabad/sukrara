// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import android.net.Uri
import android.os.VibrationEffect
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.monitor.notify.SoundGap
import kotlinx.coroutines.delay

/**
 * A ring the rules decided, once its notification was [posted] (false: Android refused it or didn't answer in time). [slot]:
 * whose sound it is, an alert group's wire name, a pump alarm's kind, [SENSOR_ENDED] or [TEST]: each its own, since an answer stops
 * the sound of its slot, and one may ring as another goes. [late]: the post was given up, so it may still land.
 */
data class DueRing(
    val slot: String,
    val kind: AlertKind,
    val alarm: Boolean,
    val posted: Boolean = true,
    val late: Boolean = false,
) {
    companion object {
        const val SENSOR_ENDED = "sensor_ended"
        const val TEST = "test"
    }
}

/** How a ring came out, and in [words] what *Recent activity* says of it. */
data class Rang(
    val by: By,
    val words: String,
) {
    enum class By {
        /** Android played it from its notification, as ever. */
        ANDROID,

        /** Android played nothing, so Sukrara did. */
        SUKRARA,

        /** Nothing was to sound: the person's own choice, or another alert of the same moment that sounds for both. */
        QUIET,

        /** It should have been heard and wasn't: it rings again. */
        NOBODY,
    }
}

/** What a ring is to sound like, by the choices of the person, read right before it is posted. */
data class RingFacts(
    val kind: AlertKind,
    val alarm: Boolean,
    /** The channel has a sound, and neither Do Not Disturb, silent mode nor the volume keeps it quiet. */
    val sounds: Boolean = true,
    val vibrates: Boolean = true,
    /** The channel's sound (null: not known, the alert's own). */
    val sound: Uri? = null,
    val vibration: VibrationEffect? = null,
    /** [sound] is one of Sukrara's, which System UI asks Sukrara for each time it plays it. */
    val asksUs: Boolean = true,
    /** The channel's `AudioAttributes` usage, null = not known. */
    val usage: Int? = null,
    /** How loud the phone is, for the log. */
    val phone: String = "volume unknown",
)

/** Why Android may have played nothing. */
enum class Silencer(
    val words: String,
) {
    CALL("in a call"),
    CAR("connected to Android Auto"),

    /** *Vibrate only when unlocked*: it vibrates, without the sound. */
    UNLOCKED("in use, where it only vibrates"),
}

/** What [RingProof] needs of the phone ([AndroidRingPhone]). */
interface RingPhone {
    /** Keeps the phone awake for as long as a ring and its proof take, let go by itself. */
    fun awake()

    /** The person's choices for a ring on [channelId] now. */
    fun facts(
        channelId: String,
        kind: AlertKind,
        alarm: Boolean,
    ): RingFacts

    /** How many sounds of [usage] play on the phone now, whoever plays them. */
    fun playing(usage: Int): Int

    /** Whether somebody is on the phone, or it rings with a call. Apart from [silencer], whose answer may come from a stuck app. */
    fun inCall(): Boolean

    /** Why else Android may play nothing: a car, or [Silencer.UNLOCKED]. */
    fun silencer(): Silencer?

    /** Sounds and vibrates like [ring], with [sound] and [vibrate]; false when it couldn't start. [ended]: it is over by itself. */
    fun play(
        ring: RingFacts,
        sound: Boolean,
        vibrate: Boolean,
        inCall: Boolean,
        ended: () -> Unit,
    ): Boolean

    /** Whether the sound of the last [play] really came out, long enough to be heard: a player may start and then play nothing. */
    fun cameOut(): Boolean

    /** Android lets this app be heard now. */
    fun audible(): Boolean

    /** The sound and the vibration of [play] stop. Never waits for Android: System UI and the person's answer call it. */
    fun stop()
}

/**
 * THE answer to "has it rung?" (#361, #367, #372). An alert sounds through its notification's channel, and Android can drop that
 * sound without a word: connected to Android Auto, in a call, for a watch's app that asks for quiet, a second within the last
 * one, or because it hangs. So a ring counts as rung only once
 * - System UI has asked for its sound ([asked]: every alert's sound is served by Sukrara, `AlertSoundProvider`), or, for a sound
 *   the person chose in Android's settings, a sound of its usage started; or else
 * - Sukrara has played it itself, and it came out ([RingPhone.cameOut]).
 *
 * [expect] runs right before the post and reads what the person chose: what they silenced stays silent. [prove] waits for the
 * sign, which on a normal ring comes at once, and plays the alert when there is none. One sound for all the alerts of one moment,
 * the first of them, as Android does.
 *
 * What can't be seen: whether Android vibrated. A ring that only vibrates is vibrated by Sukrara too in a call or a car (which
 * Android Auto tells some seconds late), and trusted otherwise: a second vibration with every alert would be worse. Nor, for a
 * sound the person chose, whether the sound that started is that one: another app's of the same usage in those seconds passes
 * for it.
 */
class RingProof(
    private val phone: RingPhone,
    /** A clock in ms that never jumps. */
    private val clock: () -> Long,
    /** The player's calls that could hang: never the ones of the notifications, which may hang already. */
    private val calls: AndroidCalls = AndroidCalls.Direct,
    /** The questions to Android: one that isn't answered is done without, and never costs the player its turn. */
    private val questions: AndroidCalls = AndroidCalls.Direct,
    /** The same for [RingPhone.silencer], which asks another app: one that is stuck for minutes doesn't hide a call. */
    private val others: AndroidCalls = AndroidCalls.Direct,
) {
    private class Expected(
        val facts: RingFacts,
        val at: Long,
        /** The fewest sounds of its usage playing since: one more is a new one. */
        var playing: Int,
    )

    /** Sukrara's own ring: the last one, playing or [heard] to its end. */
    private class Own(
        val slot: String,
        val kind: AlertKind,
    ) {
        var heardAt: Long? = null

        /** Only its vibration started, though it was to sound. */
        var soundless = false
    }

    /** A post that rings, by the kind whose sound it asks for: the newest. */
    private class Post(
        val slot: String,
        val at: Long,
        /** It was given up, and Sukrara rang for it: it gets no sound when it lands after all. */
        var late: Boolean,
    )

    private val posts = HashMap<AlertKind, Post>()

    /** The slots whose post was given up and may still land ([landed]). */
    private val hanging = HashSet<String>()

    private val expected = HashMap<String, Expected>()
    private val known = HashMap<Pair<AlertKind, Boolean>, RingFacts>()

    /** When the person last answered each slot, null = all at once. */
    private val stoppedAt = HashMap<String?, Long>()

    private val askedAt = HashMap<AlertKind, Long>()

    /** System UI does ask on this phone: then a sound that merely plays isn't taken for the alert's. */
    private var asks = false
    private var own: Own? = null

    /** The last ring that was heard, and when. */
    private var last: Pair<RingFacts, Long>? = null

    /** A post that rings on [channelId] follows. No lock around the calls into Android: any of them may never return. */
    fun expect(
        slot: String,
        channelId: String,
        kind: AlertKind,
        alarm: Boolean,
    ) {
        // a phone that can't say its settings still gets its alert, by the alert's own sound
        val facts = runCatching { phone.facts(channelId, kind, alarm) }.getOrDefault(RingFacts(kind, alarm))
        val playing = facts.usage?.let { runCatching { phone.playing(it) }.getOrNull() } ?: 0
        synchronized(this) {
            known[kind to alarm] = facts
            posts[kind] = Post(slot, clock(), late = slot in hanging)
            // one that was given up before it came this far has had its ring
            if (slot in hanging) return
            expected[slot] = Expected(facts, clock(), playing)
            if (own?.heardAt != null) own = null
        }
    }

    /** A ring is on its way: the phone doesn't fall asleep before it is proven, whatever hangs meanwhile. */
    suspend fun awake() = questions.runOr(Unit) { phone.awake() }

    /** Android has returned from every post: what is posted from now on is a new ring. */
    @Synchronized
    fun landed() = hanging.clear()

    /**
     * System UI asks for [kind]'s sound; false = give it none. Of two sounds the second yields: Sukrara's own stops when Android's
     * comes while it plays, and Android's doesn't play when Sukrara's was just heard to its end. A post that was given up and lands
     * after all gets none: the runtime takes it away at once ([AlertPresenter.late]), so of its sound only the first moment would be
     * heard, and Sukrara's, which plays by then, not even to its end. Nor does one that the person has answered meanwhile.
     */
    fun asked(kind: AlertKind): Boolean {
        synchronized(this) {
            asks = true
            val post = posts[kind]
            if (post != null && (post.late || (answered(post.slot, post.at) && clock() - post.at < LATE_MS))) return false
            askedAt[kind] = clock()
            val ours = own ?: return true
            val heard = ours.heardAt
            if (heard != null) return ours.kind != kind || clock() - heard >= LATE_MS
            own = null
        }
        phone.stop()
        return true
    }

    /** The person answered [slot]'s alert (null: every one), or it is over: its sound stops, and one that hasn't started never does. */
    fun stop(slot: String?) {
        synchronized(this) {
            stoppedAt[slot] = clock()
            val ours = own ?: return
            if (slot != null && ours.slot != slot) return
            own = null
        }
        phone.stop()
    }

    /** Whether [slot]'s ring, on its way since [since], was answered. */
    @Synchronized
    private fun answered(
        slot: String,
        since: Long,
    ) = maxOf(stoppedAt[slot] ?: Long.MIN_VALUE, stoppedAt[null] ?: Long.MIN_VALUE) > since

    private class Ring(
        val due: DueRing,
        /** null = posted without a sound of its own: another alert of the same moment is louder. */
        val facts: RingFacts?,
        val seen: Expected?,
    )

    /** How each ring of [due] came out, the one to be heard first; waits up to [PLAYS_MS] and plays what Android didn't. */
    suspend fun prove(due: List<DueRing>): List<Rang> {
        val rings =
            due.map { d ->
                val seen =
                    synchronized(this) {
                        if (d.late) {
                            hanging += d.slot
                            posts[d.kind]?.takeIf { it.slot == d.slot }?.late = true
                        }
                        expected.remove(d.slot)
                    }
                Ring(d, seen?.facts ?: if (d.posted) null else unread(d), seen)
            }
        val first = rings.firstOrNull { it.facts?.sounds == true } ?: rings.firstOrNull { it.facts?.vibrates == true }
        val lead = first?.facts ?: return rings.map { Rang(Rang.By.QUIET, quiet(it.facts)) }
        val how = prove(first, lead)
        return rings.map { r ->
            // the person silenced this one, not the other
            val silenced = r.facts?.sounds == false && lead.sounds
            when {
                silenced -> Rang(Rang.By.QUIET, quiet(r.facts))
                r === first || how.by == Rang.By.NOBODY -> how
                else -> SHARED
            }
        }
    }

    /** What to ring by when Android didn't even say the person's choices: as last read, else the alert's own sound. */
    private fun unread(d: DueRing): RingFacts = synchronized(this) { known[d.kind to d.alarm] } ?: RingFacts(d.kind, d.alarm)

    private fun quiet(facts: RingFacts?) = "shown without sound, as the phone is set" + facts?.let { " (${it.phone})" }.orEmpty()

    private suspend fun prove(
        ring: Ring,
        facts: RingFacts,
    ): Rang {
        val seen = ring.seen
        val from = clock()

        // no longer waited for then either: the answer itself waits for this to end (the runtime does one thing at a time)
        val answer = { answered(ring.due.slot, seen?.at ?: from) }
        // a normal ring ends here, and nothing else is asked. One that wasn't posted in time is never Android's: its sound is cut off
        val watched = facts.sounds && seen != null && ring.due.posted
        if (watched && sounded(seen, from + SOON_MS, answer)) return byAndroid(facts)
        val why = if (questions.runOr(false) { phone.inCall() }) Silencer.CALL else others.runOr(null) { phone.silencer() }
        if (watched && sounded(seen, from + patience(facts, why), answer)) return byAndroid(facts)
        if (answer()) return ANSWERED
        if (seen != null && sharesTheLast(seen)) return SHARED
        if (!facts.sounds && ring.due.posted && why != Silencer.CALL && why != Silencer.CAR) {
            return Rang(Rang.By.ANDROID, "vibrated, without sound, as the phone is set (${facts.phone})")
        }
        // in use, a notification that is up has vibrated
        val vibrate = facts.vibrates && !(why == Silencer.UNLOCKED && ring.due.posted)
        var played = false
        for (first in listOf(true, false)) {
            if (!first && watched && signOf(seen)) return byAndroid(facts)
            val mine = Own(ring.due.slot, facts.kind)
            synchronized(this) {
                if (answer()) return ANSWERED
                own = mine
            }
            val started =
                calls.runOr<Boolean?>(null) {
                    val started = phone.play(facts, facts.sounds, vibrate && first, why == Silencer.CALL) { ended(mine) }
                    if (gone(mine)) phone.stop()
                    started
                }
            played = started == true && (!facts.sounds || cameOut(mine))
            // meanwhile Android's own came after all, or the person answered
            if (gone(mine)) {
                return if (watched && signOf(seen)) Rang(Rang.By.ANDROID, "rang late (${facts.phone})") else ANSWERED
            }
            if (played) break
            if (started == false) {
                // no sound starts any better a second time. The vibration may be all there is of it: that goes on, until it is answered
                synchronized(this) { mine.soundless = true }
                break
            }
            synchronized(this) { if (own === mine) own = null }
            if (started == null) break
            // it started and played nothing: it may the next time
            phone.stop()
        }
        val cause = if (ring.due.posted) "Android played nothing" else "Android didn't show it"
        val said = cause + why?.let { ", the phone is ${it.words}" }.orEmpty() + " (${facts.phone})"
        // no answer because Android hangs is no reason to stop a sound that came out
        if (played && questions.runOr(true) { phone.audible() }) {
            heard(facts)
            return Rang(Rang.By.SUKRARA, "rang with Sukrara's own player: $said")
        }
        // it goes on where Android said wrongly that nobody hears it, and it rings again in a minute: nothing could stop it by then
        if (played) {
            synchronized(this) { own = null }
            phone.stop()
        }
        return Rang(Rang.By.NOBODY, "couldn't sound, tries again: $said")
    }

    /** Waits until [mine] has come out; false when it hasn't in its time, or was stopped. */
    private suspend fun cameOut(mine: Own): Boolean {
        val until = clock() + COMES_OUT_MS
        while (!gone(mine)) {
            if (calls.runOr(false) { phone.cameOut() }) return true
            if (clock() >= until) return false
            delay(LOOK_MS)
        }
        return false
    }

    /** [mine] was stopped while it started, or took too long to start: it must not go on. */
    private fun gone(mine: Own): Boolean = synchronized(this) { own !== mine && mine.heardAt == null }

    private fun ended(mine: Own) {
        synchronized(this) {
            // nobody heard this one: should Android's sound come after all, it plays
            if (!mine.soundless) {
                mine.heardAt = clock()
            } else if (own === mine) {
                own = null
            }
        }
    }

    private fun heard(facts: RingFacts) {
        synchronized(this) { last = facts to clock() }
    }

    /**
     * Android plays one sound per app and second, so it drops a ring that comes right after another alert's. That one sounds for
     * both, as when they come together, unless the later is the one that must be heard.
     */
    private fun sharesTheLast(seen: Expected): Boolean {
        val (before, at) = synchronized(this) { last } ?: return false
        if (before.kind == seen.facts.kind || seen.at - at !in 0..SoundGap.GAP_MS) return false
        return if (before.alarm != seen.facts.alarm) before.alarm else before.kind.severity >= seen.facts.kind.severity
    }

    private fun byAndroid(facts: RingFacts): Rang {
        heard(facts)
        return Rang(Rang.By.ANDROID, "rang (${facts.phone})")
    }

    /** How long Android's sound may take, when [why] says that none is likely to come or nothing does. */
    private fun patience(
        facts: RingFacts,
        why: Silencer?,
    ): Long =
        when {
            why == Silencer.UNLOCKED && facts.vibrates -> EXPECTED_MS
            facts.asksUs && (why == Silencer.CAR || why == Silencer.CALL) -> EXPECTED_MS
            facts.asksUs -> ASKS_MS
            else -> PLAYS_MS
        }

    /** Whether there is a sign that Android plays the ring [seen] being posted, looked for [until] then (at least once) or its [answer]. */
    private suspend fun sounded(
        seen: Expected,
        until: Long,
        answer: () -> Boolean,
    ): Boolean {
        while (true) {
            if (signOf(seen)) return true
            if (answer() || clock() >= until) return false
            delay(STEP_MS)
        }
    }

    private suspend fun signOf(seen: Expected): Boolean {
        val byAsking =
            synchronized(this) {
                if (askedAt[seen.facts.kind]?.let { it >= seen.at } == true) return true
                seen.facts.asksUs && asks
            }
        if (byAsking) return false
        val usage = seen.facts.usage ?: return false
        val now = questions.runOr(seen.playing) { phone.playing(usage) }
        if (now > seen.playing) return true
        seen.playing = now
        return false
    }

    companion object {
        /**
         * How long System UI may take to ask for a sound after the post (ms): 0.2 to 0.6 s, and up to 2.5 s on a very busy phone
         * (measured, #372). Only a ring that Android drops comes this much later; one it plays costs nothing. When Android is
         * slower still, Sukrara's sound stops as Android's starts ([asked]).
         */
        const val ASKS_MS = 3_000L

        /** Nearly every ring that Android plays has asked by then (ms). */
        const val SOON_MS = 600L

        /** The wait (ms) where Android is known to be quiet: a call, a car, *Vibrate only when unlocked*. */
        const val EXPECTED_MS = 1_000L

        /** How long a sound that doesn't ask us may take to start (ms): System UI first turns the music down, up to 1.2 s. */
        const val PLAYS_MS = 4_000L

        /** After Sukrara's own ring was heard, Android's of the same alert is late, not a new one (ms). */
        const val LATE_MS = 10_000L

        /** How much of Sukrara's own ring has to come out (ms), or all of one that is shorter: half of its sounds are. */
        const val ENOUGH_MS = 1_500L

        /** How long that may take (ms). On the bench a busy machine let 1 of 6 start and play 23 ms of it. */
        const val COMES_OUT_MS = 3_000L
        private const val LOOK_MS = 100L
        private const val STEP_MS = 50L
        private val SHARED = Rang(Rang.By.QUIET, "shown, one sound with the other alert")
        private val ANSWERED = Rang(Rang.By.QUIET, "answered before it sounded")
    }
}
