// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data.readings

import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.TakenAhead
import app.mauri.sukrara.core.model.storage.ReadingsRepository
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.core.model.storage.StoredSpan
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import java.time.Duration
import java.time.Instant

/**
 * The stored readings that are left out because the phone's clock was set back after them (typed state `earlier-clock`),
 * by their times (epoch ms). They stay in the history's storage: nothing is moved or deleted.
 */
@Serializable
data class EarlierReadings(
    /** When the clock was last found set back, on the clock that runs since; 0 = never. */
    val at: Long = 0,
    /** The newest of [ahead] while the clock hasn't gone well past it yet; 0 = it has. */
    val until: Long = 0,
    /** Later than [at] when it was found: their times come again. */
    val ahead: List<Long> = emptyList(),
    /** Shortly before [at]: they look taken just now and are older than that by as much as the clock went back. */
    val near: List<Long> = emptyList(),
    /** Those of the wearer's phone from when its clock was ahead of this one and believed ([TakenAhead]). */
    val theirs: List<Long> = emptyList(),
)

/** Which readings [EarlierClock] leaves out now. */
class LeftOut internal constructor(
    of: EarlierReadings,
) {
    private val times: Set<Long> = if (of.ahead.isEmpty() && of.near.isEmpty()) emptySet() else HashSet(of.ahead).apply { addAll(of.near) }

    private val theirs: Set<Long> = if (of.theirs.isEmpty()) emptySet() else HashSet(of.theirs)
    internal val isNone get() = times.isEmpty() && theirs.isEmpty()

    /** [r] is listed: stamped by the clock from before it was set back, or beside what it stamped ([EarlierClock.BESIDE]). */
    fun has(r: Reading): Boolean =
        (times.isNotEmpty() && r.t.toEpochMilli() in times && (EarlierClock.stampedHere(r.source) || r.source in EarlierClock.BESIDE)) ||
            (theirs.isNotEmpty() && r.source in SourceId.Relayed && r.t.toEpochMilli() in theirs)

    /** [list] (oldest first) as read at [now]: without the listed ones, nor any this phone would only take in later. */
    internal fun visible(
        list: List<Reading>,
        now: Instant,
    ): List<Reading> {
        val limit = now + EarlierClock.AHEAD
        val none = isNone && list.lastOrNull()?.t?.isAfter(limit) != true
        if (none) return list
        val beside = EarlierClock.besides(list)
        return list.filterNot { hides(it, limit, beside) }
    }

    /** [beside]: the online sources whose readings lie among the phone's own ([EarlierClock.besides]). */
    internal fun hides(
        r: Reading,
        limit: Instant,
        beside: Set<SourceId> = EarlierClock.BESIDE.keys,
    ): Boolean = has(r) || (r.t.isAfter(limit) && (EarlierClock.stampedHere(r.source) || r.source in beside))
}

/**
 * THE phone's clock set back, for everything that reads readings (#355). A reading stored before would count as the
 * newest until the clock caught up, and a new one, a low too, reached neither the alert rules nor the card, the widgets
 * or the followers. So the readings of the clock from before are left out ([ClockedReadings]):
 * - those later than the clock now ([EarlierReadings.ahead]). Their times come again with other readings: one time, one
 *   reading, the one of the clock that runs. Those whose time doesn't come again (the clock was put forward past them)
 *   are back once the clock is [NEAR] past them.
 * - those of the [NEAR] before ([EarlierReadings.near]), until the clock is [NEAR] further: they'd pass for the last
 *   minutes, and a trend between one of them and a new reading would say a fall or a rise that never was.
 *
 * Only readings this phone's clock stamped ([stampedHere]): another person's, an online source's or imported ones keep
 * their own. But CareLink's go with the notification's beside it ([BESIDE]): one of an hour ago in a gap of the
 * notification would be the newest in the new hour, and its low would ring. Nothing is moved, deleted or sent again: what was uploaded stays as it is. A time zone or daylight saving
 * changes no instant, so nothing here. Of another person's only those are left out that this phone took in on the wearer's word on the time
 * alone, and that proved wrong (#396, [EarlierReadings.theirs]). The alert rules move what they keep by themselves (`AlertEngine.shiftBack`).
 */
class EarlierClock(
    private val store: StateStore<EarlierReadings>,
    private val clock: Clock,
    /** The monotonic clock in ms (`SystemClock.elapsedRealtime`): how far the clock was set back; null = unknown. */
    private val elapsed: () -> Long? = { null },
    private val log: (String) -> Unit = {},
) {
    private val mutex = Mutex()

    /** What is left out (null: not read yet), and how often it was looked at anew (what is ahead of the clock changes too). */
    private val state = MutableStateFlow<Pair<EarlierReadings, Int>?>(null)

    @Volatile private var out = LeftOut(EarlierReadings())

    private val ahead = TakenAhead(clock, elapsed)

    /** The clock and the monotonic one as last seen. */
    private var seen: Pair<Instant, Long?>? = null

    /** [r] is one of those left out: never the same measurement as a new one, so THE rank rule doesn't compare them. */
    fun leavesOut(r: Reading): Boolean = out.has(r)

    /** What is left out of [base], again at every change. */
    internal fun leftOut(base: ReadingsRepository): Flow<LeftOut> =
        flow {
            mutex.withLock { loaded(base) }
            emitAll(state.map { out })
        }

    /** The system said that the clock or its zone changed. */
    internal suspend fun changed(base: ReadingsRepository) =
        mutex.withLock {
            set(theirs(look(base, loaded(base))), again = true)
        }

    /** Before [readings] are stored in [base]. */
    internal suspend fun before(
        base: ReadingsRepository,
        readings: List<Reading>,
    ) = mutex.withLock {
        val s = theirs(look(base, loaded(base), readings), readings)
        // the very second of a reading left out: a new one replaces it, unless its source only sent the old one again. One
        // just taken is new whatever its value: MiniMed's come on a 5-minute grid and a sensor's on the minutes of its
        // count, so after an hour on the old ones' times
        val now = clock.now()
        val (taken, same) =
            readings.filter { LeftOut(s).has(it) && stampedHere(it.source) }.partition { r ->
                val age = Duration.between(r.t, now)
                when (r.source) {
                    SourceId.MiniMed -> !age.isNegative && age <= LATE_SLOT
                    in COUNTED -> age in JUST_TAKEN.negated()..LATE_SLOT
                    else -> !age.isNegative && age <= JUST_TAKEN
                }
            }
        val other =
            if (same.isEmpty()) {
                emptyList()
            } else {
                // not readable: each counts as new, a low never waits for the storage
                val there = safely("read") { base.range(same.minOf { it.t }, same.maxOf { it.t }.plusMillis(1)) }.orEmpty()
                val stored = there.associate { (it.t to it.source) to it.mgdl }
                same.filter { stored[it.t to it.source] != it.mgdl }
            }
        val fresh = (taken + other).map { it.t.toEpochMilli() }.toSet()
        set(if (fresh.isEmpty()) s else s.copy(ahead = s.ahead - fresh, near = s.near - fresh))
    }

    /** After [readings] were stored in [base]: what the clock has gone well past needn't be left out any more. */
    internal suspend fun after(
        base: ReadingsRepository,
        readings: List<Reading>,
    ) = mutex.withLock {
        val s = loaded(base)
        if (s.near.isEmpty() && s.until == 0L) return@withLock
        val limit = clock.now() + AHEAD
        val newest = readings.filterNot { out.hides(it, limit) }.maxOfOrNull { it.t.toEpochMilli() } ?: return@withLock
        var next = s
        if (newest >= s.at + NEAR.toMillis()) next = next.copy(near = emptyList())
        if (s.until > 0 && newest >= s.until + NEAR.toMillis()) {
            // not readable: looked at again with the next reading
            val passed =
                safely("read") { base.range(Instant.ofEpochMilli(s.at), Instant.ofEpochMilli(s.until + 1)) } ?: return@withLock
            val again =
                passed
                    .filterNot(out::has)
                    .maxOfOrNull { it.t.toEpochMilli() } ?: s.at
            val oldest = clock.now().minus(KEPT).toEpochMilli()
            next = next.copy(ahead = s.ahead.filter { it <= again + AGAIN.toMillis() && it >= oldest }, until = 0)
        }
        set(next)
    }

    /** No reading is left out. */
    internal suspend fun leavesOutNone(base: ReadingsRepository): Boolean =
        mutex.withLock { LeftOut(loaded(base)).isNone }

    /** A person change: their readings went. */
    internal suspend fun clear() = 
        mutex.withLock {
            ahead.clear()
            set(EarlierReadings())
        }

    /** [s], with what of the wearer's readings proved dated by a clock that was ahead; [incoming] are about to be stored. */
    private fun theirs(
        s: EarlierReadings,
        incoming: List<Reading> = emptyList(),
    ): EarlierReadings {
        val relayed = incoming.filter { it.source in SourceId.Relayed }
        val was = ahead.out
        if (ahead.took(relayed) && ahead.out.size > was.size) log("the wearer's clock was ahead: ${ahead.out.size} readings left out")
        if (s.theirs.isEmpty() && ahead.out.isEmpty()) return s
        // those of before a start stay left out, until another comes for their time
        val back = (was + relayed.map { it.t }).map { it.toEpochMilli() }.toSet()
        val oldest = clock.now().minus(KEPT).toEpochMilli()
        val all = (s.theirs.toSet() - back + ahead.out.map { it.toEpochMilli() }).filter { it >= oldest }.sorted()
        return if (all == s.theirs) s else s.copy(theirs = all)
    }

    private suspend fun loaded(base: ReadingsRepository): EarlierReadings {
        state.value?.let { return it.first }
        val saved = safely("read") { store.data.first() } ?: EarlierReadings()
        out = LeftOut(saved)
        state.value = saved to 0
        // those of later than this phone's clock, kept from before the start, may be from the wearer's clock ahead too
        val now = clock.now()
        ahead.took(safely("read") { base.range(now, now + HORIZON) }.orEmpty().filter { it.source in SourceId.Relayed })
        // the clock may have been set back while the app wasn't running
        return look(base, saved).also { set(it) }
    }

    /** [s], with what a clock found set back now leaves out. */
    private suspend fun look(
        base: ReadingsRepository,
        s: EarlierReadings,
        /** What is about to be stored: it says which source is in use now. */
        incoming: List<Reading> = emptyList(),
    ): EarlierReadings {
        val at = clock.now()
        val was = seen
        val back = setBack(at)
        return safely("look") {
            var beside: Set<SourceId>? = null

            // the times (epoch ms) of those the clock stamped, and of those beside them
            suspend fun List<Reading>.times(): List<Long> {
                if (beside == null && any { it.source in BESIDE }) beside = besides(incoming + base.range(at - IN_USE, at + HORIZON))
                return filter { stampedHere(it.source) || it.source in beside.orEmpty() }.map { it.t.toEpochMilli() }.distinct()
            }
            val later = base.range(at.plusMillis(1), at + HORIZON).times().minus(s.ahead.toSet())
            // no source on this phone's clock is this far ahead of it: the clock went back with the app not running
            val far = later.filter { it > (at + AHEAD).toEpochMilli() }
            when {
                back != null || far.any { it <= s.until } || (far.isNotEmpty() && s.until == 0L) -> {
                    val before = base.range(at - NEAR, at.plusMillis(1)).times()
                    val near =
                        if (back == null || back > AHEAD || far.isNotEmpty()) {
                            before
                        } else {
                            // set back a little: only those that look as new as the last one is, or newer
                            val last = (before + later).maxOrNull() ?: 0
                            before.filter { it >= last - (back + TOLERANCE).toMillis() }
                        }
                    if (later.isEmpty() && near.isEmpty()) return@safely s
                    log("the clock was set back: ${later.size} readings ahead of it and ${near.size} just before left out")
                    s.copy(
                        at = at.toEpochMilli(),
                        until = maxOf(s.until, later.maxOrNull() ?: 0),
                        ahead = (s.ahead + later).sorted(),
                        near = (s.near + near).distinct().sorted(),
                    )
                }

                // set back further than [HORIZON]: the next of them
                far.isNotEmpty() -> {
                    s.copy(until = far.max(), ahead = (s.ahead + far).sorted())
                }

                else -> {
                    s
                }
            }
        } ?: s.also { seen = was } // the readings couldn't be read: looked at again the next time
    }

    /** How far the clock went back since it was last seen, null = not by more than a correction ([TOLERANCE]). */
    private fun setBack(at: Instant): Duration? {
        val mono = elapsed()
        val was = seen
        seen = at to mono
        if (was == null) return null
        val passed = was.second?.let { prev -> mono?.minus(prev)?.takeIf { it >= 0 } } ?: 0
        return Duration.between(at, was.first.plusMillis(passed)).takeIf { it > TOLERANCE }
    }

    /** In memory first: a file that can't be written leaves the readings as right as before, until a restart. */
    private suspend fun set(
        s: EarlierReadings,
        again: Boolean = false,
    ) {
        val was = state.value
        val same = was?.first == s
        if (same && !again) return
        out = LeftOut(s)
        state.value = s to (was?.second ?: 0) + 1
        if (!same) safely("save") { store.update { s } }
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun <T> safely(
        what: String,
        block: suspend () -> T,
    ): T? =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("clock set back, $what failed: ${e.javaClass.simpleName}")
            null
        }

    companion object {
        /** What a new reading may be compared with: the trend's look-back ([TrendReadings.LOOKBACK]). */
        val NEAR: Duration = TrendReadings.LOOKBACK

        /** How far ahead of the clock a reading is taken in (the hub's tolerance). */
        val AHEAD: Duration = Duration.ofMinutes(5)

        /** A clock set back by less is a correction (the alert rules' `CLOCK_BACK_TOLERANCE_S`). */
        val TOLERANCE: Duration = Duration.ofMinutes(1)

        /** A reading this young was taken now: a sensor's is stamped as it comes, one sent again is older. */
        val JUST_TAKEN: Duration = Duration.ofSeconds(30)

        /**
         * The same for MiniMed's notification: its reading sits on the pump's 5-minute grid, up to 2.5 minutes before the
         * post and the seconds that one settles in (`MiniMedSlots`). It never sends a reading again.
         */
        val LATE_SLOT: Duration = Duration.ofMinutes(3)

        /**
         * The sensors whose readings are timed by the whole minutes of their own count (`:sensor` `SensorStart`): up to a
         * minute and a half late, up to half a minute ahead. One of them never sends a reading again at its time from before
         * the clock changed.
         */
        val COUNTED: Set<SourceId> = setOf(SourceId.SmartGuide, SourceId.AidexX)

        /** How far ahead the readings are listed at once; those later aren't read before the clock gets there. */
        val HORIZON: Duration = Duration.ofDays(2)

        /** A time comes again with a new reading at most this long before it. */
        val AGAIN: Duration = Duration.ofMinutes(10)

        /** How long they stay listed: what the graph and the averages look back on. */
        val KEPT: Duration = Duration.ofDays(90)

        /** A source with readings this recent is in use: MiniMed's notification beside CareLink ([besides]). */
        val IN_USE: Duration = Duration.ofDays(1)

        /**
         * An online source that fills the gaps of one this phone's clock stamps, and that one's readings: CareLink beside
         * MiniMed Mobile's notification ([SourceKind.MiniMed]).
         */
        val BESIDE: Map<SourceId, Set<SourceId>> by lazy {
            SourceId.Online
                .associateWith { o ->
                    SourceKind.entries
                        .filter { o in it.readings }
                        .flatMap { it.readings }
                        .filter(::stampedHere)
                        .toSet()
                }.filterValues { it.isNotEmpty() }
        }

        /** Of [BESIDE], those whose phone-stamped source has a reading in [list]: CareLink alone keeps its own times. */
        fun besides(list: List<Reading>): Set<SourceId> =
            BESIDE.filterValues { here -> list.any { it.source in here } }.keys

        /** This phone's clock stamps what [source] reads (a sensor, an app on this phone); any other brings its own times. */
        fun stampedHere(source: SourceId): Boolean =
            source !in SourceId.Online && source !in SourceId.Relayed && source !in SourceId.Imported
    }
}

/** [base] without the readings a clock set back leaves out ([EarlierClock]): under every reader of readings. */
@OptIn(ExperimentalCoroutinesApi::class)
class ClockedReadings(
    private val base: ReadingsRepository,
    private val earlier: EarlierClock,
    private val clock: Clock,
) : ReadingsRepository {
    override fun window(from: Instant): Flow<List<Reading>> =
        combine(base.window(from), earlier.leftOut(base)) { list, out -> out.visible(list, clock.now()) }.distinctUntilChanged()

    override fun latest(): Flow<Reading?> =
        combine(base.latest(), earlier.leftOut(base)) { r, out ->
            val left = r != null && out.hides(r, clock.now() + EarlierClock.AHEAD)
            r.takeUnless { left } to left
        }.distinctUntilChanged()
            .flatMapLatest { (r, left) ->
                // the newest stored is left out: the newest of the last day that isn't
                if (left) window(clock.now() - Duration.ofDays(1)).map { it.lastOrNull() } else flowOf(r)
            }.distinctUntilChanged()

    override suspend fun range(
        from: Instant,
        to: Instant,
    ): List<Reading> = earlier.leftOut(base).first().visible(base.range(from, to), clock.now())

    override suspend fun upsert(readings: List<Reading>) {
        if (readings.isEmpty()) return
        earlier.before(base, readings)
        base.upsert(readings)
        earlier.after(base, readings)
    }

    override suspend fun clockChanged() = earlier.changed(base)

    override suspend fun spanOf(sources: Set<SourceId>): StoredSpan = base.spanOf(sources)

    override suspend fun span(
        from: Instant?,
        to: Instant?,
    ): StoredSpan = base.span(from, to)

    /** With readings of the clock from before, no time says whose they are: all go. */
    override suspend fun deleteAll(before: Instant?): Int =
        base.deleteAll(before?.takeIf { earlier.leavesOutNone(base) }).also { earlier.clear() }
}
