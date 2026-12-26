// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import android.media.AudioAttributes
import android.net.Uri
import android.os.VibrationEffect
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.monitor.LiveNotification
import app.mauri.sukrara.monitor.notify.SoundGap
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay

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
    /** The channel's `AudioAttributes`: usage and content type, null = not known. */
    val usage: Int? = null,
    val content: Int? = null,
    /** How loud the phone is, for the log. */
    val phone: String = "volume unknown",
    /**
     * Do Not Disturb or the alert's own channel keeps it quiet: then Sukrara on a watch is still too. Never silent mode or a volume at
     * nothing: whoever silences the phone and wears a watch wants the alert there, where every other app's notification vibrates then.
     */
    val silenced: Boolean = !sounds && !vibrates,
) {
    internal val felt get() = sounds || vibrates
}

/** Why Android may have played nothing. */
enum class Silencer(
    val words: String,
) {
    CALL("in a call"),
    CAR("connected to Android Auto"),

    /** *Vibrate only when unlocked*: it vibrates, without the sound. */
    UNLOCKED("in use, where it only vibrates"),
}

/** How far a ring of Sukrara's own has come, by what its player did, never by how long that takes (#372). */
enum class OwnRing {
    /**
     * On its way: its player prepares, starts or plays, and nothing says that it won't be heard. Said once more as the first of its
     * sound comes out: a try of its alert waits for that one, however late it began.
     */
    COMING,

    /** Its sound came out, long enough to be heard, and may go on. One without a sound: it vibrates. */
    HEARD,

    /** Over by itself, once [HEARD]. */
    ENDED,

    /** Its vibration is all there is of it: Android lets no app's alarm sound now (alarm volume 0, or Do Not Disturb without alarms). */
    VIBRATES,

    /** No sound of it comes out any more: Android lets none, or its player failed. It may vibrate on. */
    NONE,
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

    /** Who plays on the phone now what sounds as [ring] does by its channel. Android doesn't say whose it is, only which is the same one. */
    fun playing(ring: RingFacts): Set<Any>

    /** How long [ring]'s sound lasts (ms), null = this app can't read it. */
    fun length(ring: RingFacts): Long?

    /**
     * Whether somebody is on the phone, or it rings with a call: why Android may play nothing. Apart from [silencer], whose answer may come
     * from a stuck app.
     */
    fun inCall(): Boolean

    /** Why else Android may play nothing: a car, or [Silencer.UNLOCKED]. */
    fun silencer(): Silencer?

    /**
     * Sounds and vibrates like [ring], with [sound] and [vibrate], in place of the last one: quiet and short while somebody is on the
     * phone. Never waits for Android: [now] is told how far it has come, from any thread, until it is over or stopped.
     */
    fun play(
        ring: RingFacts,
        sound: Boolean,
        vibrate: Boolean,
        now: (OwnRing) -> Unit,
    )

    /** Android lets this app be heard now. */
    fun audible(): Boolean

    /** The sound and the vibration of [play] stop; [by]: who stops them, for the log. Never waits for Android either. */
    fun stop(by: String)
}

/**
 * THE answer to "has it rung?" (#361, #367, #372). An alert sounds through its notification's channel, and Android can drop that
 * sound without a word: connected to Android Auto, in a call, for a watch's app that asks for quiet, a second within the last
 * one, or because it hangs. So a ring counts as rung only once
 * - System UI has asked for its sound ([asked]: every alert's sound is served by Sukrara, `AlertSoundProvider`), or, for a sound
 *   the person chose in Android's settings, a new one like it went on for longer than another app's beep ([signOf]); or else
 * - Sukrara has played it itself, and it came out ([OwnRing.HEARD]).
 *
 * [expect] runs right before the post and reads what the person chose: what they silenced stays silent. [prove] waits for the
 * sign, which on a normal ring comes at once, and plays the alert when there is none. One sound for all the alerts of one moment, as
 * Android does: that of the one that must be heard first ([RingRank]), never a milder one's.
 *
 * A slow phone needs seconds until a player sounds, and nobody can say how many. So a sound of Sukrara's own is never stopped, nor
 * taken for unheard, for being late: when [prove] can't wait any longer it says [Rang.By.NOBODY] and leaves the sound on its way, and
 * [later] tells when it was heard after all, for every alert it sounds for. Only what the player says ends it, an answer, Android's own
 * sound, or the next ring. A try of the same alert, or a milder one, waits for the sound on its way instead of replacing it
 * ([DueRing.soundsFor]). An answer is its own alert's only: what waited for the same sound and heard nothing of it is still due. So is
 * the alert itself after *Close* on its page, which stops the sound like an answer and is none ([close]). That goes for a sound of
 * Android's as well: asked for isn't heard, for the first of it comes out most of a second later.
 *
 * What can't be seen: whether Android vibrated. A ring that only vibrates is vibrated by Sukrara too in a call or a car (which
 * Android Auto tells some seconds late), and trusted otherwise: a second vibration with every alert would be worse. Nor, for a
 * sound the person chose, whether the one that sounds is that one: another app's in those seconds passes for it if it has the same usage
 * and content type and goes on as long.
 */
class RingProof(
    private val phone: RingPhone,
    /** A clock in ms that never jumps. */
    private val clock: () -> Long,
    /** The questions to Android: one that isn't answered is done without, and never costs the player its turn. */
    private val questions: AndroidCalls = AndroidCalls.Direct,
    /** The same for [RingPhone.silencer], which asks another app: one that is stuck for minutes doesn't hide a call. */
    private val others: AndroidCalls = AndroidCalls.Direct,
    /** The same for [RingPhone.length], which reads a file. */
    private val files: AndroidCalls = AndroidCalls.Direct,
    /** A ring that [prove] said nobody heard was heard after all, and how: it isn't to ring again. From any thread. */
    private val later: (DueRing, how: String) -> Unit = { _, _ -> },
) {
    private class Expected(
        val facts: RingFacts,
        val at: Long,
        /** Who sounded like it before its post and hasn't stopped since: none of them plays it. */
        var before: Set<Any>,
        /** Only a line on the notification that another alert rings by: Android plays nothing for it. */
        val line: Boolean = false,
    ) {
        /** Who else sounds like it now, each since when. */
        var since: Map<Any, Long> = emptyMap()

        /** How long one of them has to go on (ms), known from the first look on. */
        var enough: Long? = null

        /** When the one began that did: Android plays the ring, also once that sound is over. */
        var began: Long? = null
    }

    /** Sukrara's own ring: the last one, on its way, playing or heard to its end. */
    private class Own(
        /** The alert that it sounds like. */
        val ring: DueRing,
        val facts: RingFacts,
        /** When it was asked for, or began to come out. */
        var since: Long,
    ) {
        var now = OwnRing.COMING

        /** When it had come out, long enough to be heard. */
        var heardAt: Long? = null

        /** When it was over by itself. */
        var endedAt: Long? = null

        /** What stopped it: its alert was answered or is over ([ANSWERED]), or its page was closed ([CLOSED]). */
        var stopped: Rang? = null

        /** The rings that wait for it: all it sounds for of which [prove], which couldn't wait any longer, said that nobody heard them. */
        val left = mutableListOf<DueRing>()

        /** An earlier try of [due] waits for it. */
        fun waits(due: DueRing) = left.any(due::isOf)

        /**
         * It came out only after it was [left], and just now for a ring posted [at]: that one is the next try, which the runtime was about
         * already before it could take in that this one was heard ([later]).
         */
        fun cameFor(at: Long) = left.isNotEmpty() && (heardAt ?: Long.MIN_VALUE) >= at - LATE_MS

        /** [rings] are proven anew: that says what comes of them. */
        fun take(rings: List<DueRing>) = left.removeAll { old -> rings.any(old::isOf) }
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

    /** When the person last answered each slot, null = all at once; and when they last closed its page. */
    private val answeredAt = HashMap<String?, Long>()
    private val closedAt = HashMap<String?, Long>()

    /** When each slot's newest ring began: right before its post, or for one that Android didn't take as [prove] turned to it. */
    private val beganAt = HashMap<String, Long>()

    private val askedAt = HashMap<AlertKind, Long>()
    private var own: Own? = null

    /** The sound that Android plays: the last one it asked for, or that was seen to start. */
    private class Theirs(
        val at: Long,
        /** When the first of it comes out. */
        val from: Long,
    ) {
        /** The rings it sounds for. */
        val slots = mutableSetOf<String>()
    }

    private var theirs: Theirs? = null

    /** A ring that was heard, or felt where it only vibrates: when, and when it began. */
    private class Heard(
        val slot: String,
        val facts: RingFacts,
        val at: Long,
        val since: Long,
    )

    private var last: Heard? = null

    /**
     * A post that rings on [channelId] follows. [line]: it is only a line on the notification that a louder alert rings by. Whether that
     * one's sound does for both is [prove]'s to say, by what became of it, never the shade's. No lock around the calls into Android: any of
     * them may never return. True: it is [quiet].
     */
    fun expect(
        slot: String,
        channelId: String,
        kind: AlertKind,
        alarm: Boolean,
        line: Boolean = false,
    ): Boolean {
        val facts = choices(channelId, kind, alarm)
        val before = if (facts.asksUs) emptySet() else runCatching { phone.playing(facts) }.getOrDefault(emptySet())
        synchronized(this) {
            // one time for all: an answer or *Close* comes before the ring or after it, never in between
            val now = clock()
            known[kind to alarm] = facts
            posts[kind] = Post(slot, now, late = slot in hanging)
            // one that was given up before it came this far has had its ring
            if (slot in hanging) return facts.silenced
            expected[slot] = Expected(facts, now, before, line)
            beganAt[slot] = now
            if (own?.let { it.endedAt != null && !it.cameFor(now) } == true) own = null
        }
        return facts.silenced
    }

    /** Do Not Disturb or the channel's own choices would keep a ring on [channelId] quiet now ([RingFacts.silenced]). */
    fun quiet(
        channelId: String,
        kind: AlertKind,
        alarm: Boolean,
    ): Boolean = choices(channelId, kind, alarm).silenced

    /** A phone that can't say its settings still gets its alert, by the alert's own sound. */
    private fun choices(
        channelId: String,
        kind: AlertKind,
        alarm: Boolean,
    ) = runCatching { phone.facts(channelId, kind, alarm) }.getOrDefault(RingFacts(kind, alarm))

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
        val late =
            synchronized(this) {
                val post = posts[kind]
                if (post != null && (post.late || (stopped(post.slot, post.at) != null && clock() - post.at < LATE_MS))) return false
                val ours = own
                val ended = ours?.endedAt
                // it gets no sound, so it is no sign that Android plays one either
                if (ended != null && ours.facts.kind == kind && clock() - ended < LATE_MS) return false
                askedAt[kind] = clock()
                val sound = Theirs(at = clock(), from = clock() + FADES_MS).also { theirs = it }
                post?.let { sound.slots += it.slot }
                if (ours == null || ended != null) return true
                own = null
                phone.stop("Android plays the alert itself")
                // the sound of one that waits for ours, which counts for the milder ones with it; or another alert's, and none of theirs
                val rung = ours.left.firstOrNull { it.kind == kind && it.slot == post?.slot }
                rung?.let { heard(it.slot, unread(it)) }
                rung?.let { h -> listOf(h) + ours.left.filter(h::leads) }.orEmpty().onEach { sound.slots += it.slot }
            }
        late.forEachIndexed { i, ring -> later(ring, if (i == 0) "rang late" else SHARED.words) }
        return true
    }

    /** The person answered [slot]'s alert (null: every one), or it is over: its sound stops, and one that hasn't started never does. */
    @Synchronized
    fun stop(slot: String?) {
        if (slot == null) theirs = null else theirs?.slots?.remove(slot)
        stop(slot, answeredAt, ANSWERED, "answered, or over")
    }

    /**
     * The person closed the page of [slot]'s alert: [stop], but no answer, so what nobody has heard yet is still due. [prove] says so of a
     * ring on its way. Of one that it took for rung this does: the slots whose sound Android had only just begun, in the first [ENOUGH_MS]
     * of it. The caller stops that sound.
     */
    @Synchronized
    fun close(slot: String): Set<String> {
        stop(slot, closedAt, CLOSED, "its page was closed")
        val sound = theirs?.takeIf { slot in it.slots && clock() < it.from + ENOUGH_MS } ?: return emptySet()
        theirs = null
        return sound.slots
    }

    /**
     * Whether [slot]'s newest ring began after its page was last closed ([close]). *Close* meant the ring before it, so whoever carries it
     * out leaves this one alone. Decided here, where both come in one after the other: [stopped] says the same of the same two times.
     */
    @Synchronized
    fun rangAfterClose(slot: String): Boolean {
        val closed = closedAt[slot] ?: return false
        return beganAt[slot].let { it != null && it >= closed }
    }

    /** Whether [slot]'s newest ring was stopped, by an answer or *Close*: then no notification stays up for its sound. */
    @Synchronized
    fun silenced(slot: String): Boolean = beganAt[slot]?.let { stopped(slot, it) } != null

    private fun stop(
        slot: String?,
        at: MutableMap<String?, Long>,
        how: Rang,
        by: String,
    ) {
        at[slot] = clock()
        val ours = own ?: return
        if (slot != null && ours.ring.slot != slot) return
        ours.stopped = how
        own = null
        phone.stop(by)
    }

    /** What comes of [slot]'s ring, on its way since [since], when its sound was stopped; null = it wasn't. */
    @Synchronized
    private fun stopped(
        slot: String,
        since: Long,
    ): Rang? {
        fun Map<String?, Long>.later() = listOfNotNull(get(slot), get(null)).any { it > since }
        return if (answeredAt.later()) ANSWERED else CLOSED.takeIf { closedAt.later() }
    }

    private class Ring(
        val due: DueRing,
        /** null = posted without a sound of its own: another alert of the same moment is louder. */
        val facts: RingFacts?,
        val seen: Expected?,
        /** Its alert's answer, or *Close*, counts for it from then on. */
        val since: Long,
    )

    /**
     * How each ring of [due], those of one moment in any order, came out; waits up to [PLAYS_MS], or [ENOUGH_MS] more for a sound that has
     * begun by then, and plays what Android didn't. The one that must be heard first sounds for all, so none counts as heard because a
     * milder one was.
     */
    suspend fun prove(due: List<DueRing>): List<Rang> {
        val rings =
            due.map { d ->
                synchronized(this) {
                    if (d.late) {
                        hanging += d.slot
                        posts[d.kind]?.takeIf { it.slot == d.slot }?.late = true
                    }
                    val seen = expected.remove(d.slot)
                    val since = seen?.at ?: clock()
                    // Sukrara rings for a post that never came that far
                    if (seen == null && !d.posted) beganAt[d.slot] = since
                    Ring(d, seen?.facts ?: if (d.posted) null else unread(d), seen, since)
                }
            }
        // a line that an earlier ring's sound does for answers for itself alone, never for what comes with it
        val shared = rings.filter { r -> r.seen?.let { it.line && it.facts.felt && sharesTheLast(it, listOf(r.due)) } == true }.toSet()
        val inOrder = (rings - shared).sortedBy { it.due.rank }
        val first = inOrder.firstOrNull { it.facts?.sounds == true } ?: inOrder.firstOrNull { it.facts?.vibrates == true }
        val lead = first?.facts ?: return rings.map { if (it in shared) SHARED else Rang(Rang.By.QUIET, quiet(it.facts)) }
        // the person silenced this one, not the other
        val silenced = inOrder.filter { it.facts?.sounds == false && lead.sounds }.toSet()
        val how = prove(first, lead, (rings - shared - silenced).map { it.due })
        return rings.map { r ->
            when {
                r in shared -> SHARED
                r in silenced -> Rang(Rang.By.QUIET, quiet(r.facts))
                r === first || how.by == Rang.By.NOBODY -> how
                how == ANSWERED || how.by == Rang.By.STOPPED -> stopped(r.due.slot, r.since) ?: NOT_THEIRS
                else -> SHARED
            }
        }
    }

    /** What to ring by when Android didn't even say the person's choices: as last read, else the alert's own sound. */
    private fun unread(d: DueRing): RingFacts = synchronized(this) { known[d.kind to d.alarm] } ?: RingFacts(d.kind, d.alarm)

    private fun quiet(facts: RingFacts?) = "shown without sound, as the phone is set" + facts?.let { " (${it.phone})" }.orEmpty()

    /** How [ring] came out, by its [facts]: the first of [all] that are to be heard at this moment. */
    private suspend fun prove(
        ring: Ring,
        facts: RingFacts,
        all: List<DueRing>,
    ): Rang {
        val seen = ring.seen
        val line = seen?.line == true
        val from = clock()

        // no longer waited for then either: the answer itself waits for this to end (the runtime does one thing at a time)
        val end = { stopped(ring.due.slot, ring.since) }
        // a normal ring ends here, and nothing else is asked. One that wasn't posted in time is never Android's: its sound is cut off
        val watched = facts.sounds && seen != null && !line && ring.due.posted
        if (watched && sounded(seen, from + SOON_MS, end)) return byAndroid(ring, facts, all, "rang")
        val why = silencer(seen.takeIf { watched })
        if (watched && sounded(seen, from + patience(facts, why), end)) return byAndroid(ring, facts, all, "rang")
        end()?.let { return it }
        if (seen != null && sharesTheLast(seen, all)) return SHARED
        if (!facts.sounds && ring.due.posted && !line && why != Silencer.CALL && why != Silencer.CAR) {
            heard(ring.due.slot, facts)
            return Rang(Rang.By.ANDROID, "vibrated, without sound, as the phone is set (${facts.phone})")
        }
        // in use, a notification that is up has vibrated
        val vibrate = facts.vibrates && (line || !(why == Silencer.UNLOCKED && ring.due.posted))
        // together, or an answer could come in between and find nothing to stop
        val mine =
            synchronized(this) {
                end()?.let { return it }
                val before = own?.takeIf { it.ring.soundsFor(ring.due) }
                // left on its way at the last try, it came out meanwhile
                if (before != null && before.waits(ring.due) && before.cameFor(ring.since)) {
                    before.take(all)
                    return CAME
                }
                // or is waited for once more, as is that of an alert that must be heard before this one
                if (before != null && before.now == OwnRing.COMING && from - before.since < LATEST_MS) {
                    before.also { it.take(all) }
                } else {
                    Own(ring.due, facts, from).also { new ->
                        own = new
                        phone.play(facts, facts.sounds, vibrate) { told(new, it) }
                    }
                }
            }
        val cause =
            when {
                line -> "the louder alert didn't sound for it"
                ring.due.posted -> "Android played nothing"
                else -> "Android didn't show it"
            }
        val said = cause + why?.let { ", the phone is ${it.words}" }.orEmpty() + " (${facts.phone})"
        return when (outcome(mine, all)) {
            // meanwhile the person stopped it (that comes first), Android's own came after all, or another alert took its place
            null -> {
                val by = mine.stopped
                end() ?: when {
                    by != null -> if (mine.ring.slot == ring.due.slot) by else NOT_THEIRS
                    watched && signOf(seen) -> byAndroid(ring, facts, all, "rang late")
                    else -> Rang(Rang.By.NOBODY, "another sound came in between, tries again: $said")
                }
            }

            OwnRing.HEARD, OwnRing.ENDED -> {
                when {
                    !counts(mine, questions.runOr(true) { phone.audible() }) -> {
                        Rang(Rang.By.NOBODY, "couldn't sound, tries again: $said")
                    }

                    mine.ring.isOf(ring.due) -> {
                        val did = if (mine.facts.sounds) "rang with Sukrara's own player" else "vibrated by Sukrara, without sound"
                        Rang(Rang.By.SUKRARA, "$did: $said")
                    }

                    else -> {
                        SHARED
                    }
                }
            }

            OwnRing.COMING -> {
                Rang(Rang.By.NOBODY, "Sukrara's own sound isn't out yet, tries again unless it comes: $said")
            }

            OwnRing.VIBRATES -> {
                Rang(Rang.By.NOBODY, "only vibrated, Android lets no alarm sound: $said", vibrated = true)
            }

            // the vibration may be all there is of it: that goes on, until it is answered
            OwnRing.NONE -> {
                Rang(Rang.By.NOBODY, "couldn't sound, tries again: $said")
            }
        }
    }

    /**
     * How far [mine] has come: waits until it was heard or can't be, up to [COMES_OUT_MS]. Then it is left on its way
     * ([OwnRing.COMING]), and [all] with it. null: it was stopped before anybody heard it.
     */
    private suspend fun outcome(
        mine: Own,
        all: List<DueRing>,
    ): OwnRing? {
        val until = clock() + COMES_OUT_MS
        while (true) {
            synchronized(this) {
                if (mine.heardAt != null) return mine.now
                if (own !== mine) return null
                if (mine.now == OwnRing.NONE || mine.now == OwnRing.VIBRATES) return mine.now
                if (clock() >= until) {
                    mine.left += all
                    return mine.now
                }
            }
            delay(LOOK_MS)
        }
    }

    /** The phone says how far [mine] has come. Once it was stopped, or another one rings, nothing of it counts any more. */
    private fun told(
        mine: Own,
        now: OwnRing,
    ) {
        val late =
            synchronized(this) {
                if (own !== mine) return
                mine.now = now
                if (now == OwnRing.COMING) mine.since = clock()
                if (now == OwnRing.HEARD) mine.heardAt = clock()
                if (now == OwnRing.ENDED) mine.endedAt = clock()
                if (now == OwnRing.HEARD) mine.left.toList() else emptyList()
            }
        if (late.isEmpty() || !counts(mine, runCatching { phone.audible() }.getOrDefault(true))) return
        for (ring in late) later(ring, if (mine.ring.isOf(ring)) CAME.words else SHARED.words)
    }

    /**
     * Whether [mine], which came out, was heard. Not where Android keeps this app silent ([audible]; no answer is no reason to stop a sound
     * that came out): then it stops, for it rings again in a minute, and where Android said so wrongly nothing could stop it by then.
     */
    private fun counts(
        mine: Own,
        audible: Boolean,
    ): Boolean {
        if (audible) {
            heard(mine.ring.slot, mine.facts)
            return true
        }
        synchronized(this) {
            if (own === mine) {
                own = null
                phone.stop("Android lets nobody hear it")
            }
        }
        return false
    }

    private fun heard(
        slot: String,
        facts: RingFacts,
        at: Long = clock(),
    ) {
        synchronized(this) { last = Heard(slot, facts, at, since = beganAt[slot] ?: clock()) }
    }

    /**
     * Android plays one sound per app and second, so it drops a ring that comes right after another alert's. That one sounds for
     * both, as when they come together, unless the later is the one that must be heard. A line has that one's sound for as long as it may
     * last, also one that was heard only after it. "Must be heard first" is [RingRank], the one order there is. Only a ring that was heard
     * counts, that nobody stopped and that no newer one of its slot has followed; never a test's, nor a vibration for one that has a sound.
     * [all] share it: closed in its first moment, it was theirs too ([close]).
     */
    @Synchronized
    private fun sharesTheLast(
        seen: Expected,
        all: List<DueRing>,
    ): Boolean {
        val before = last?.takeIf { it.slot != DueRing.TEST && it.since == beganAt[it.slot] && stopped(it.slot, it.since) == null }
        val sound = before?.facts ?: return false
        val mine = seen.facts
        if (sound.kind == mine.kind || (mine.sounds && !sound.sounds)) return false
        val ago = seen.at - before.at
        if (if (seen.line) ago > LiveNotification.RING_WINDOW_MS else ago !in 0..SoundGap.GAP_MS) return false
        val louder = RingRank(sound.alarm, sound.kind) < RingRank(mine.alarm, mine.kind)
        if (louder) theirs?.takeIf { before.slot in it.slots }?.let { it.slots += all.map(DueRing::slot) }
        return louder
    }

    /** Android plays [ring], for [all] of its moment. Its page closed just as that began: nobody has heard it. */
    private fun byAndroid(
        ring: Ring,
        facts: RingFacts,
        all: List<DueRing>,
        how: String,
    ): Rang {
        // one that nothing asked for was listened to: it is heard since it began, not since that was over
        val began = ring.seen?.began ?: clock()
        synchronized(this) {
            val sound = theirs?.takeIf { it.at >= ring.since } ?: Theirs(at = began, from = began)
            val closed = closedAt[ring.due.slot] ?: Long.MIN_VALUE
            if (stopped(ring.due.slot, ring.since) == CLOSED && closed < sound.from + ENOUGH_MS) return CLOSED
            theirs = sound
            sound.slots += all.map { it.slot }
        }
        heard(ring.due.slot, facts, at = began)
        return Rang(Rang.By.ANDROID, "$how (${facts.phone})")
    }

    /**
     * Why Android may play nothing. The ring [seen] is listened to meanwhile: another app answers, which may have to start for it (up to
     * 0.5 s), and Android's sound begins just then. A start that nobody saw leaves too little of a short one to tell it from a beep.
     */
    private suspend fun silencer(seen: Expected?): Silencer? {
        if (questions.runOr(false) { phone.inCall() }) return Silencer.CALL
        return coroutineScope {
            val why = async(start = CoroutineStart.UNDISPATCHED) { others.runOr(null) { phone.silencer() } }
            while (seen != null && !why.isCompleted && !signOf(seen)) delay(STEP_MS)
            why.await()
        }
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

    /**
     * Whether there is a sign that Android plays the ring [seen] being posted, looked for [until] then (at least once) or its [end]. A
     * sound that has begun by then is listened to until it is the alert's or over.
     */
    private suspend fun sounded(
        seen: Expected,
        until: Long,
        end: () -> Rang?,
    ): Boolean {
        while (true) {
            if (signOf(seen)) return true
            if (end() != null || clock() >= until + (if (seen.since.isEmpty()) 0 else ENOUGH_MS)) return false
            delay(STEP_MS)
        }
    }

    /** Sukrara's own sound for an earlier alert comes out only now, or is about to: a new alarm's sound as well. */
    @Synchronized
    private fun ownComes(seen: Expected): Boolean {
        val ours = own?.takeIf { it.facts.sounds && seen.facts.usage == AudioAttributes.USAGE_ALARM } ?: return false
        return ours.now == OwnRing.COMING || (ours.now == OwnRing.HEARD && (ours.heardAt ?: 0) > seen.at)
    }

    /**
     * Whether Android plays the ring [seen]. Of Sukrara's own sound only [asked] says so, from the first ring on: while another app listens
     * Android withholds an alert's sound, and that app's beep, of the same usage, isn't it (#431). Nothing asks for a sound the person
     * chose, so there a new player like its channel's is the sign, once it has gone on for all of that sound or, of a longer one, for
     * longer than any beep.
     */
    private suspend fun signOf(seen: Expected): Boolean {
        val facts = seen.facts
        if (seen.began != null || synchronized(this) { askedAt[facts.kind]?.let { it >= seen.at } == true }) return true
        if (facts.asksUs || ownComes(seen)) return false
        // before the first look: later, a slow answer would hide the end of a short sound
        val enough =
            seen.enough ?: run {
                val length = files.runOr(null) { phone.length(facts) } ?: BEEP_MS
                (minOf(length, ENOUGH_MS) - 2 * STEP_MS).also { seen.enough = it }
            }
        val now = questions.runOr(null) { phone.playing(facts) } ?: return false
        val at = clock()
        seen.before = seen.before intersect now
        seen.since = now.filter { it !in seen.before }.associateWith { seen.since[it] ?: at }
        seen.began =
            seen.since.values
                .minOrNull()
                ?.takeIf { at - it >= enough }
        return seen.began != null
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

        /** How much of a ring has to come out (ms), of Sukrara's own also all of one that is shorter: half of its sounds are. */
        const val ENOUGH_MS = 1_500L

        /**
         * Another app's beep is over by then (ms): Google's recogniser's last 0.3 to 0.7 s (Android's audio log, #431). For a chosen sound
         * whose length Sukrara can't read, a file of the person's own: a shorter one rings twice, by Android and then by Sukrara.
         */
        const val BEEP_MS = 1_000L

        /**
         * How long after asking for a sound System UI plays it (ms): it waits for the music to go down, also when there is none, 0.7 s for
         * an alarm and 0.5 s for any other alert (its log on the bench, #372; AOSP `NotificationPlayer`).
         */
        const val FADES_MS = 750L

        /**
         * How long [prove] waits for that (ms), since the next alert and the check's broadcast wait too. It decides nothing: a sound that
         * needs longer goes on, and counts when it comes out. On the bench a very busy machine needed 5 s and more.
         */
        const val COMES_OUT_MS = 5_000L

        /**
         * How long Sukrara's own sound may be on its way (ms) before a new one takes its place: a try comes a minute after the last one.
         * Until then a try waits for the one on its way, and as long again once some of its sound has come out. The player itself says long
         * before when it stands still; this is for a call into Android that doesn't return, and for a phone that fell asleep in between:
         * nothing rings late then.
         */
        const val LATEST_MS = 55_000L
        private const val LOOK_MS = 100L
        private const val STEP_MS = 50L
        private val SHARED = Rang(Rang.By.QUIET, "shown, one sound with the other alert")
        private val ANSWERED = Rang(Rang.By.QUIET, "answered before it sounded")
        private val CLOSED = Rang(Rang.By.STOPPED, "its page was closed before it sounded, tries again")

        /** Two alerts waited for one sound, and the person stopped the other one's. */
        private val NOT_THEIRS = Rang(Rang.By.STOPPED, "the other alert's sound was stopped before anybody heard it, tries again")
        private val CAME = Rang(Rang.By.SUKRARA, "rang late, with Sukrara's own player")
    }
}
