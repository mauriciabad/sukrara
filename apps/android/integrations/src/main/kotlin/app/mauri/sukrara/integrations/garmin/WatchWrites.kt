// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.garmin

import app.mauri.sukrara.core.data.reasonOf
import app.mauri.sukrara.core.data.secure.SecretName
import app.mauri.sukrara.core.model.AlertControls
import app.mauri.sukrara.core.model.AlertNote
import app.mauri.sukrara.core.model.AlertNoteType
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.KindFacts
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.storage.SecretUnreadableException
import app.mauri.sukrara.core.model.storage.SecureStore
import app.mauri.sukrara.integrations.localserver.HttpAnswer
import app.mauri.sukrara.integrations.localserver.HttpRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.net.URLDecoder
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.time.temporal.ChronoUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** One entry from the watch, checked and signed (contracts/watchface/payload README "Entries from the watch"). */
data class WatchEntry(
    /** The watch's id for it, a lowercase UUID v4: the treatment's id in the log. */
    val id: String,
    val kind: TreatmentKind,
    /** The amount exactly as the watch wrote it ("4.5", "30"): the phone's own form rules read it. */
    val amount: String,
    val at: Instant,
    /** The person said *Log anyway* after [WatchLogged.Pen]. */
    val force: Boolean,
    /** Since when one is taken ([WatchWrites.takenSince]): one from before it isn't logged ([WatchLogged.When]). */
    val since: Instant,
    /** The make of watch it came from ([WatchEntries.from]). */
    val watch: WatchKind = WatchKind.Garmin,
)

/** What the phone's entry path did with a [WatchEntry]. */
sealed interface WatchLogged {
    data class Stored(
        val treatment: Treatment,
    ) : WatchLogged

    /** An entry with this id is in the log; [treatment] null = it was deleted on the phone. */
    data class Known(
        val treatment: Treatment?,
    ) : WatchLogged

    /** A pen entry of this insulin already logged it: [at] epoch s, [units]. */
    data class Pen(
        val at: Long,
        val units: Double,
    ) : WatchLogged

    data object Amount : WatchLogged

    data object When : WatchLogged

    data object Off : WatchLogged
}

/** What the phone's delete did with the watch's *Undo* of an entry (the answer's `r`). */
enum class WatchUndone(
    val r: String,
) {
    Done("done"),
    Gone("gone"),
    Unknown("unknown"),
    Foreign("foreign"),
    Off("off"),
}

/**
 * The phone's own treatment entry, for entries from the watch (AppGraph: the treatments module's, so a watch entry goes
 * through exactly what the phone's Add treatment runs: who may add, the form's limits, *Already logged by your pen?*,
 * the log, sync, the alert runtime's quiet rules).
 */
interface WatchEntries {
    /** Whether this phone takes entries now (its Add treatment is offered). */
    val open: Flow<Boolean>

    suspend fun add(e: WatchEntry): WatchLogged

    /** [e] was answered [WatchLogged.When]: the watch lets it go, so the phone keeps it and tells the person ([NotLogged]). */
    suspend fun notLogged(e: WatchEntry) = Unit

    /**
     * The watch's *Undo* of entry [id]: only an entry it logged, through the phone's own delete. One that isn't in the log was taken
     * back before it got there, so it leaves what the phone kept of it too ([notLogged]).
     */
    suspend fun undo(id: String): WatchUndone

    /** What THE kinds' order is decided from now, as the phone's Add treatment decides it (the payload's `log.order`). */
    suspend fun facts(): KindFacts

    /** How long an entry logged now quiets this phone's alerts, as the phone's Add treatment says it (`log.<kind>.q`). */
    suspend fun quiet(): WatchQuiet = WatchQuiet.NONE

    companion object {
        /** No entry path (tests, a build without treatments): nothing is taken. */
        val None =
            object : WatchEntries {
                override val open: Flow<Boolean> = flowOf(false)

                override suspend fun add(e: WatchEntry) = WatchLogged.Off

                override suspend fun undo(id: String) = WatchUndone.Off

                override suspend fun facts() = KindFacts.NONE
            }
    }
}

/**
 * Minutes a treatment logged now quiets the alerts it answers, the phone's Add treatment's quiet line ("Highs quiet for
 * 1 h"): after rapid insulin the highs, after carbs the lows; null = that rule is off, alerts are off, or this phone
 * mirrors the wearer's alerts (the dialog says nothing then either).
 */
data class WatchQuiet(
    val afterInsulinMin: Int?,
    val afterCarbsMin: Int?,
) {
    companion object {
        val NONE = WatchQuiet(null, null)
    }
}

/**
 * The key the watch signs its writes with: 32 random bytes made once on this phone and kept in the secure store with the time
 * they were made ([since]), pushed only to Sukrara's app (never the fetch, never a log line). Null while it can't be made or
 * read, with what the store said in [error] (#429: it was swallowed, and no watch ever got a key). A store that is busy keeps
 * the key it has: the next ask may work. One damaged for good is replaced, as nothing else is lost with it: the next push
 * brings the new one.
 *
 * **Each person has a key of their own** ([cameAt]): a watch that hasn't heard of the change yet still shows the glucose of the one before,
 * and what is logged or muted on it is theirs. Signed with their key, none of it is taken; the watch learns the new one together with
 * the new glucose (contracts/watchface/payload README "Another person's glucose").
 */
class WatchKey(
    private val secure: SecureStore,
    private val clock: Clock,
    /**
     * Garmin's and Pebble's are two: [since] judges what a watch kept from before, so one kind's key must never be made by the other
     * kind's link, nor reach its watches by it.
     */
    private val name: String = NAME,
    /** When the person came whose glucose this phone shows (epoch ms), 0 = it never changed: a key made for another moment isn't theirs. */
    private val cameAt: suspend () -> Long = { 0 },
    /**
     * Held by each write from its signature to its answer: one at a time, and a change of whose glucose waits for the one under way, so
     * that it is in the log that goes with the person before.
     */
    val turn: Mutex = Mutex(),
) {
    private class Kept(
        val key: ByteArray,
        val since: Instant,
        /** [cameAt] when it was made. */
        val whose: Long,
    ) {
        /**
         * The change of person, its second included: nothing a watch took before then is this person's. Not [since], which can be days
         * later (the key is made when a watch first asks for it), only never after it: the phone's clock may have been ahead.
         */
        val another: Instant?
            get() =
                Instant
                    .ofEpochMilli(whose)
                    .truncatedTo(ChronoUnit.SECONDS)
                    .plusSeconds(1)
                    .coerceAtMost(since.plusSeconds(1))
                    .takeIf { whose != 0L }

        fun bytes(): ByteArray =
            key +
                ByteBuffer
                    .allocate(2 * Long.SIZE_BYTES)
                    .putLong(since.epochSecond)
                    .putLong(whose)
                    .array()
    }

    private val lock = Mutex()

    @Volatile private var kept: Kept? = null

    /** Why there was no key the last time it was asked for ([reasonOf]: never a content); null = there was one. */
    @Volatile var error: String? = null
        private set

    suspend fun get(): ByteArray? = kept()?.key

    /**
     * When this phone made it. What a watch kept from before has waited for a key that never came (a phone whose Sukrara made
     * none, another phone, one restored), not for the phone to be near: it isn't taken (contracts/watchface/payload README
     * "What waited for a key"). For what the watch doesn't say so of itself: a mute, and an entry of the watch apps before.
     */
    suspend fun since(): Instant? = kept()?.let { if (it.whose == 0L) it.since else it.since.plusSeconds(1) }

    /** When the person came whose glucose this phone shows: an entry from before then isn't theirs; null = it never changed. */
    suspend fun another(): Instant? = kept()?.another

    private suspend fun kept(): Kept? =
        lock.withLock {
            try {
                val now = clock.now().truncatedTo(ChronoUnit.SECONDS)
                val whose = cameAt()
                val had = (kept ?: read())?.takeIf { it.whose == whose }
                val k =
                    when {
                        had == null -> Kept(ByteArray(SIZE).also { SecureRandom().nextBytes(it) }, now, whose)

                        // the phone's clock was ahead when it was made, and nothing would be taken until then
                        had.since > now -> Kept(had.key, now, whose)

                        else -> had
                    }
                if (k !== had) secure.write(name, k.bytes())
                kept = k
                error = null
                k
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = reasonOf(e)
                null
            }
        }

    /** The stored one, null when there is none (or none that will ever open again). */
    private suspend fun read(): Kept? {
        val b =
            try {
                secure.read(name)
            } catch (e: SecretUnreadableException) {
                if (e.transient) throw e
                null
            }
        if (b == null || b.size != SIZE + 2 * Long.SIZE_BYTES) return null
        val at = ByteBuffer.wrap(b, SIZE, 2 * Long.SIZE_BYTES)
        return Kept(b.copyOf(SIZE), Instant.ofEpochSecond(at.long), whose = at.long)
    }

    companion object {
        /** Garmin's. */
        const val NAME = SecretName.WATCH_KEY
        const val SIZE = 32

        fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    }
}

/**
 * `POST /sukrara/entries`, `POST /sukrara/undo` and `POST /sukrara/mute` (contracts/watchface/payload README "Entries
 * from the watch", "Undo from the watch", "Mute from the watch"): the watch's writes through Garmin Connect's loopback proxy. Each is checked in the contract's
 * order (the key's signature, the send time, the id, the fields) and handed to the phone's own path ([entries], the
 * alert runtime's [alerts]); every answer about a write is a 200 with `{id, r, …}`.
 */
class WatchWrites(
    /** null = this phone gives its watches no key: nothing is taken, and nothing answered ([checked]). */
    private val key: WatchKey?,
    private val entries: WatchEntries,
    private val alerts: AlertControls?,
    private val clock: Clock,
    private val log: (String) -> Unit = {},
    /** The alerts' recent history (*Lately*): what the person muted on this phone since a press on the watch. */
    private val lately: suspend () -> List<AlertNote> = { emptyList() },
    /** A mute came: whether it says when it was pressed. One that doesn't is never done: the watch app needs its update. */
    private val dated: (Boolean) -> Unit = {},
) {
    private val turn = key?.turn ?: Mutex()

    /** Mute actions already done (by id) in the last [DAY_S], as long as any of them counts: the same one again does nothing. */
    private val doneMutes = LinkedHashMap<String, Long>()

    /**
     * What the watch took back before it was here (an *Undo* of an id that isn't in the log), by id, in the last [DAY_S]: an entry can
     * still be on its way then, and one with that id is never logged. A try counts for [CLOCK_S] at most ([checked]), so memory is
     * enough.
     */
    private val takenBack = LinkedHashMap<String, Long>()

    /**
     * When the newest *Unmute* and *Remind as usual* of each side that this phone did were pressed. The watch takes a mute back with
     * them, and the mute itself can come after: pressed before, it isn't done.
     */
    private val broughtBack = HashMap<String, Long>()

    /**
     * The answer to [req]; what the phone couldn't do (it has no key or couldn't read it, its storage failed, no time) is none, and
     * the watch keeps the write.
     */
    fun answer(req: HttpRequest): HttpAnswer =
        runBlocking {
            try {
                withTimeoutOrNull(TIMEOUT_MS) {
                    turn.withLock {
                        when (req.path) {
                            ENTRIES -> entry(req)
                            UNDO -> undo(req)
                            MUTE -> mute(req)
                            else -> HttpAnswer.NOT_FOUND
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log("watch write failed: ${reasonOf(e)}, the watch keeps it")
                null
            } ?: HttpAnswer("503 Service Unavailable", "{}")
        }

    private suspend fun entry(req: HttpRequest): HttpAnswer {
        val f = fields(req) ?: return BAD
        versioned(f)?.let { return it }
        val id = f["id"] ?: return BAD
        val k = f["k"] ?: return BAD
        val a = f["a"] ?: return BAD
        val t = f["t"] ?: return BAD
        val s = f["s"] ?: return BAD
        val force = f["f"] ?: return BAD
        val mac = f["mac"] ?: return BAD
        // the watch apps from before 26 December 2026 don't say whether it waited for the key
        val late = f["late"]
        checked(id, listOfNotNull(id, k, a, t, s, force, late), s, mac)?.let { return it }
        if (!UUID_V4.matches(id)) return ok(id, "id")
        val kind = KINDS[k] ?: return ok(id, "kind")
        val at = t.toLongOrNull()?.let(Instant::ofEpochSecond) ?: return ok(id, "when")
        val e = WatchEntry(id, kind, a, at, force == "1", takenSince(late))
        val done = if (id in takenBack) WatchLogged.Known(null) else entries.add(e)
        // the phone keeps it before the watch hears that it may let it go; one from the future (a wrong clock) as of now
        if (done == WatchLogged.When && !ofThePersonBefore(at, late)) entries.notLogged(e.copy(at = minOf(at, clock.now())))
        // ids and outcomes only, never an amount or the key
        log("watch entry: ${done.javaClass.simpleName}")
        return when (done) {
            is WatchLogged.Stored -> ok(id, "stored", "e" to entryJson(done.treatment))
            is WatchLogged.Known -> ok(id, "known", "e" to (done.treatment?.let(::entryJson) ?: JsonNull))
            is WatchLogged.Pen -> ok(id, "pen", "pen" to JsonObject(mapOf("t" to JsonPrimitive(done.at), "a" to JsonPrimitive(done.units))))
            WatchLogged.Amount -> ok(id, "amount")
            WatchLogged.When -> ok(id, "when")
            WatchLogged.Off -> ok(id, "off")
        }
    }

    /**
     * Since when an entry is logged by itself, by what the watch says of it ([late]). "1": it waited there for the key, also after
     * this phone had made it (Garmin Connect can hold a push back for hours), and the person, who saw that, may have logged it
     * here: never. "0": the watch had the key when it was confirmed, so whatever it waited was for the phone to be near: always.
     * Null, a watch app that doesn't say: since this phone made the key, which is all that is known.
     *
     * After a change of whose glucose none from before it, whatever the watch says: with *Log anyway* it says "0" of one that the phone
     * asked about when it was the other person's. And never one of a watch app that doesn't say.
     */
    private suspend fun takenSince(late: String?): Instant {
        val another = key?.another()
        return when (late) {
            null -> if (another != null) Instant.MAX else checkNotNull(key?.since()) { "no key" }
            "0" -> another ?: Instant.EPOCH
            else -> Instant.MAX
        }
    }

    /**
     * An entry that isn't logged ([takenSince]) was confirmed for the person whose glucose this phone showed before: the phone doesn't
     * list it, as a tap there would log it for the one shown now. The watch says that it wasn't logged. "1" is always theirs: a watch
     * that had no key of the new person had not shown their glucose either.
     */
    private suspend fun ofThePersonBefore(
        at: Instant,
        late: String?,
    ): Boolean = key?.another()?.let { late == "1" || at < it } ?: false

    private suspend fun undo(req: HttpRequest): HttpAnswer {
        val f = fields(req) ?: return BAD
        versioned(f)?.let { return it }
        val id = f["id"] ?: return BAD
        val s = f["s"] ?: return BAD
        val mac = f["mac"] ?: return BAD
        checked(id, listOf(id, s), s, mac)?.let { return it }
        if (!UUID_V4.matches(id)) return ok(id, "id")
        val now = clock.now().epochSecond
        takenBack.entries.removeAll { now - it.value > DAY_S }
        val done = entries.undo(id).also { if (it == WatchUndone.Unknown) takenBack[id] = now }
        log("watch undo: ${done.r}")
        return ok(id, done.r)
    }

    private suspend fun mute(req: HttpRequest): HttpAnswer {
        val f = fields(req) ?: return BAD
        versioned(f)?.let { return it }
        val id = f["id"] ?: return BAD
        val act = f["do"] ?: return BAD
        val side = f["side"] ?: return BAD
        val min = f["min"] ?: return BAD
        val s = f["s"] ?: return BAD
        val mac = f["mac"] ?: return BAD
        // the watch apps from before 26 December 2026 don't say when it was pressed
        val pressed = f["c"]
        checked(id, listOfNotNull(id, act, side, min, s, pressed), s, mac)?.let { return it }
        if (!UUID_V4.matches(id)) return ok(id, "id")
        val minutes = min.toIntOrNull()
        val valid =
            side in SIDES &&
                when (act) {
                    // until turned off is Mute all's only: a side's mute always ends (contracts/alerts SPEC: 1–720 min)
                    "mute" -> minutes in MUTE_MINUTES && (side == "all" || minutes != 0)

                    "unmute" -> min == "0"

                    // Remind less / Remind as usual: one side's reminders (relaxMin), never Mute all
                    "less", "usual" -> min == "0" && side != "all"

                    else -> false
                }
        if (!valid) return ok(id, "action")
        dated(pressed != null)
        val controls = alerts ?: return ok(id, "off")
        val now = clock.now().epochSecond
        doneMutes.entries.removeAll { now - it.value > DAY_S }
        if (id in doneMutes) return ok(id, "known")
        if (!inTime(act, pressed?.toLongOrNull(), now)) {
            log("watch $act $side: ${if (pressed == null) "doesn't say when it was pressed" else "pressed too long ago"}, not done")
            return ok(id, "when")
        }
        if (silencedSince(act, side, pressed?.toLongOrNull())) {
            log("watch $act $side: muted on this phone since it was pressed, not done")
            return ok(id, "when")
        }
        val back = BRINGS_BACK[act]
        if (back != null && checkNotNull(pressed).toLong() < (broughtBack["$back $side"] ?: 0L)) {
            log("watch $act $side: taken back on the watch since it was pressed, not done")
            return ok(id, "when")
        }
        // the alert runtime's own actions, the ones the notification and home offer
        when {
            act == "unmute" && side == "all" -> controls.unmuteAll()
            act == "unmute" -> controls.unmute(side)
            act == "less" -> controls.remindLess(side)
            act == "usual" -> controls.remindAsUsual(side)
            side == "all" -> controls.muteAll(minutes.takeIf { it != 0 })
            else -> controls.mute(side, minutes!!)
        }
        doneMutes[id] = now
        if (act in BRING_BACK) broughtBack["$act $side"] = maxOf(broughtBack["$act $side"] ?: 0L, checkNotNull(pressed).toLong())
        log("watch $act $side ${minutes ?: 0} min")
        return ok(id, "done")
    }

    /**
     * Whether an action [pressed] then may still be done [now]: the watch keeps what it couldn't send, and no alert is ever
     * silenced by an old press. *Mute* and *Remind less* count for [MUTE_S], a moment without the phone; *Unmute* and *Remind as
     * usual* bring alerts back, so they count for a day, as an entry does. None from before the phone had its key, and none
     * that doesn't say when.
     */
    private suspend fun inTime(
        act: String,
        pressed: Long?,
        now: Long,
    ): Boolean {
        val since = key?.since()?.epochSecond ?: return false
        if (pressed == null || pressed < since || pressed > now + CLOCK_S) return false
        return now - pressed <= if (act == "mute" || act == "less") MUTE_S else DAY_S
    }

    /**
     * Whether the person silenced on this phone, after they pressed *Unmute* or *Remind as usual* on the watch ([act], [pressed]),
     * what it would bring back: their later word counts, and nothing they muted since rings for an old press. Later by more than
     * [CLOCK_S], as the watch only estimates this phone's clock: *Undo* right after a mute is never taken for older than it.
     */
    private suspend fun silencedSince(
        act: String,
        side: String,
        pressed: Long?,
    ): Boolean {
        if (pressed == null || act !in BRING_BACK) return false
        return lately().any { n ->
            val same =
                when (n.type) {
                    AlertNoteType.AllMuted -> act == "unmute" && side == "all"
                    AlertNoteType.Muted -> act == "unmute" && WatchPayload.sideOf(n.kind) == side
                    AlertNoteType.RemindLess -> act == "usual" && WatchPayload.sideOf(n.kind) == side
                    else -> false
                }
            same && n.at.epochSecond > pressed + CLOCK_S
        }
    }

    /**
     * THE VERSION RULE, before anything else is read: a write of another version (its `v`; none =
     * [UNVERSIONED]) is answered `r: v` with this phone's version, and nothing else of it is read (the watch keeps it
     * until the versions match). Null = this version.
     */
    private fun versioned(f: Map<String, String>): HttpAnswer? {
        val v = f["v"]?.let { it.toIntOrNull() ?: -1 } ?: UNVERSIONED
        if (v == WatchPayload.VERSION) return null
        log("watch write of version $v: answered v")
        return ok(f["id"].orEmpty(), "v", "v" to JsonPrimitive(WatchPayload.VERSION))
    }

    /**
     * The signature and the send time: null when both hold, else the answer. A key that can't be read now, or that this phone doesn't
     * give (yet, or not any more), is no wrong signature: after `sig` the watch waits for another key, and this phone's, once it is
     * there, may be the one that watch has. So there is no answer then, and it sends the write again.
     */
    private suspend fun checked(
        id: String,
        signed: List<String>,
        s: String,
        mac: String,
    ): HttpAnswer? {
        val k = checkNotNull(key?.get()) { "no key" }
        if (!MessageDigest.isEqual(sign(k, signed).toByteArray(), mac.lowercase().toByteArray())) return ok(id, "sig")
        val now = clock.now().epochSecond
        val sent = s.toLongOrNull()
        if (sent == null || kotlin.math.abs(sent - now) > CLOCK_S) return ok(id, "clock", "now" to JsonPrimitive(now))
        return null
    }

    private fun entryJson(t: Treatment): JsonElement =
        JsonObject(
            mapOf(
                "t" to JsonPrimitive(t.at.epochSecond),
                "k" to JsonPrimitive(word(t.kind)),
                "a" to JsonPrimitive(t.amount),
            ),
        )

    private fun ok(
        id: String,
        r: String,
        vararg more: Pair<String, JsonElement>,
    ) = HttpAnswer("200 OK", JsonObject(mapOf("id" to JsonPrimitive(id), "r" to JsonPrimitive(r)) + more).toString())

    companion object {
        const val ENTRIES = GarminApp.ENTRIES
        const val MUTE = "sukrara/mute"
        const val UNDO = "sukrara/undo"

        /**
         * The version of a fetch or a write without `v` (contracts/apps/formats.json `unversioned`): the watch builds of
         * payload version 5 from before the watch said its version.
         */
        const val UNVERSIONED = 5

        /** The send time may be this far from the phone's clock (s). */
        const val CLOCK_S = 300L

        /** *Mute* and *Remind less* may be this old (s): one or two of the watch's own tries, 5 min apart. */
        const val MUTE_S = 600L

        /** *Unmute* and *Remind as usual* (s), and how far back an entry may be (the phone's Add treatment: 1439 min). */
        const val DAY_S = 1439 * 60L

        /** The mute lengths the watch offers (minutes; 0 = until turned off). */
        val MUTE_MINUTES = setOf(15, 30, 60, 120, 0)
        val SIDES = setOf("all", "low", "high")
        private val BRING_BACK = setOf("unmute", "usual")

        /** What takes each back. */
        private val BRINGS_BACK = mapOf("mute" to "unmute", "less" to "usual")

        private const val TIMEOUT_MS = 4_000L

        internal val KINDS =
            mapOf("rapid" to TreatmentKind.RapidInsulin, "long" to TreatmentKind.LongInsulin, "carbs" to TreatmentKind.Carbs)

        /** The contract's word for [kind]. */
        internal fun word(kind: TreatmentKind): String = KINDS.entries.first { it.value == kind }.key

        private val UUID_V4 = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$")
        private val BAD = HttpAnswer("400 Bad Request", """{"r":"bad"}""")

        /** HMAC-SHA256 with [key] over the fields joined by `|`, lowercase hex. */
        fun sign(
            key: ByteArray,
            fields: List<String>,
        ): String {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(key, "HmacSHA256"))
            return WatchKey.hex(mac.doFinal(fields.joinToString("|").toByteArray()))
        }

        /** The body's fields as strings: a JSON object or a form; null when it is neither. */
        internal fun fields(req: HttpRequest): Map<String, String>? {
            val type =
                req.headers["content-type"]
                    ?.substringBefore(';')
                    ?.trim()
                    ?.lowercase()
            val body = req.body.trim()
            return if (type == "application/json" || (type == null && body.startsWith("{"))) {
                val o = runCatching { Json.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: return null
                o.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.takeIf { it !is JsonNull }?.let { k to it.content } }.toMap()
            } else {
                body
                    .split('&')
                    .filter { it.isNotEmpty() }
                    .associate {
                        runCatching { URLDecoder.decode(it.substringBefore('='), "UTF-8") }.getOrDefault("") to
                            runCatching { URLDecoder.decode(it.substringAfter('=', ""), "UTF-8") }.getOrDefault("")
                    }.takeIf { it.isNotEmpty() }
            }
        }
    }
}
