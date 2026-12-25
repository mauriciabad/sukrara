// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data.history

import app.mauri.sukrara.core.model.storage.GLUCOSE_SLOT_S
import kotlinx.serialization.Serializable
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * What the automatic fill remembers (#299; CareLink's in `CareLinkImportProgress`, Nightscout's in the source's state):
 * whose account or site it is about, the days already asked for, the person's *Stop*, its back-off, and (a source that
 * keeps more than [HistoryFill]'s look-back: Nightscout) how far its one read-back of everything has got.
 */
@Serializable
data class FillMemory(
    /** The CareLink account (username) this memory is about; another account starts over. */
    val account: String = "",
    /**
     * Days CareLink was asked for once they had ended (epoch day, the phone's zone) → the 5-minute stretches the phone
     * held of that day right after. Never asked again while it still holds as many: CareLink had nothing more.
     */
    val settled: Map<Long, Int> = emptyMap(),
    /** The person stopped an import: nothing starts by itself until they bring their history back by hand. */
    val off: Boolean = false,
    /** Automatic fills in a row that didn't finish (CareLink down or slow, no network, the process ending under one). */
    val failures: Int = 0,
    /** Epoch s of the last automatic start. */
    val triedAt: Long = 0,
    /** Days asked (epoch day) → when (epoch s): one asked under [HistoryFill.RETRY_OPEN] ago isn't asked again yet. */
    val asked: Map<Long, Long> = emptyMap(),
    /** The source's whole history came back once, to its first reading ([HistoryFill.plan]): from then on missing days only. */
    val whole: Boolean = false,
    /**
     * A read-back of everything under way: the epoch s it got back to (what is older comes next; kept through the app
     * ending, a failure and a stop); 0 = none under way.
     */
    val wholeTo: Long = 0,
)

/** What a fill reads next ([HistoryFill.plan], fill.json `plan`). */
sealed interface FillPlan {
    /** Nothing now (not due, stopped, someone else's site not asked for). */
    data object None : FillPlan

    /** The missing days of the look-back ([HistoryFill.missing]). */
    data object Missing : FillPlan

    /** Everything the source has older than [until], newest first. */
    data class Whole(val until: Instant) : FillPlan
}

/** What the automatic fill is doing, for the CareLink page's row and home's tip (the tip is only the fallback). */
enum class FillStatus {
    /** No automatic fill: CareLink isn't the person's own, signed in and taking report requests. */
    None,

    /** Missing days come back by themselves (none now, or the next read starts it). */
    Fills,

    /** Running now. */
    Running,

    /** The person stopped it: it waits for them (*Continue*, *Bring back 90 days*, home's tip). */
    Stopped,

    /** The last tries didn't finish: it tries again by itself later ([HistoryFill.BACK_OFF]), or now by hand. */
    Retrying,
    ;

    /** Home's *Bring back 90 days* tip may show: the automatic fill can't bring the days by itself now. */
    val needsHand: Boolean get() = this == None || this == Stopped || this == Retrying

    companion object {
        fun of(
            online: Boolean,
            running: Boolean,
            memory: FillMemory,
        ): FillStatus =
            when {
                running -> Running
                !online -> None
                memory.off -> Stopped
                memory.failures > 0 -> Retrying
                else -> Fills
            }
    }
}

/**
 * The automatic fill's rules (#299, docs/52 "Automatic"), pure: while the person's own CareLink is connected, the days
 * of the last 90 that miss readings come back from CareLink by themselves, at setup, after a reinstall, after a gap
 * longer than CareLink's live 24 hours, whenever the card's metrics would lack them. A day is **missing** when its part
 * older than [LIVE] (the live channel brings the rest) holds under [MIN_COVER] of its 5-minute stretches; a day CareLink
 * was asked for once it had ended is **settled** and never asked again while the phone still holds what it held then
 * (CareLink had nothing more: a sensor's warm-up, a day without a sensor). Never a loop: a stop sticks ([FillMemory.off]),
 * failures back off ([BACK_OFF]), two automatic starts are at least [MIN_GAP] apart.
 */
object HistoryFill {
    /** CareLink's live channel brings its last 24 hours: the fill asks only for what is older. */
    val LIVE: Duration = Duration.ofHours(24)

    /** A day whose part older than [LIVE] holds fewer of its 5-minute stretches than this misses readings. */
    const val MIN_COVER = 0.8

    /** A day is settled once CareLink was asked for it at least this long after it ended (late uploads). */
    val SETTLE_AFTER: Duration = Duration.ofHours(2)

    /** The waits after automatic fills that didn't finish: 1 h, 4 h, then a day each time. */
    val BACK_OFF: List<Duration> = listOf(Duration.ofHours(1), Duration.ofHours(4), Duration.ofDays(1))

    /** Never two automatic starts closer than this, whatever the first one did. */
    val MIN_GAP: Duration = Duration.ofMinutes(30)

    /** A day asked this recently isn't asked again yet (today never settles: not at every read). */
    val RETRY_OPEN: Duration = Duration.ofHours(2)

    private const val SLOTS_PER_HOUR = (3600 / GLUCOSE_SLOT_S).toInt()

    /** [memory] when it is about [account], else a fresh one for it (another login starts over). */
    fun memoryFor(
        memory: FillMemory,
        account: String,
    ): FillMemory = if (memory.account == account) memory else FillMemory(account)

    /** An automatic fill may start now: not stopped by the person, [MIN_GAP] since the last start, the back-off over. */
    fun due(
        memory: FillMemory,
        now: Instant,
    ): Boolean {
        if (memory.off) return false
        if (memory.triedAt == 0L) return true
        val since = Duration.ofSeconds(now.epochSecond - memory.triedAt)
        if (since < MIN_GAP) return false
        if (memory.failures == 0) return true
        return since >= BACK_OFF[minOf(memory.failures, BACK_OFF.size) - 1]
    }

    /**
     * What a source that keeps more than the look-back (Nightscout) reads next, when [due]: a read-back of everything under
     * way goes on where it got to ([FillMemory.wholeTo]; the person's on someone else's site too); your own ([own]) source's
     * whole history once, from where the live window starts; then only the missing days. Someone else's: nothing by itself.
     */
    fun plan(
        memory: FillMemory,
        own: Boolean,
        now: Instant,
    ): FillPlan =
        when {
            !due(memory, now) -> FillPlan.None
            memory.wholeTo > 0 -> FillPlan.Whole(Instant.ofEpochSecond(memory.wholeTo))
            !own -> FillPlan.None
            !memory.whole -> FillPlan.Whole(now - LIVE)
            else -> FillPlan.Missing
        }

    /**
     * The person's *Bring back your history* at [now]: a stop of theirs and the back-off are lifted (it starts now), and
     * a read-back of everything goes on where it got to, else starts from where the live window starts.
     */
    fun ask(
        memory: FillMemory,
        now: Instant,
    ): FillMemory =
        memory.copy(
            off = false,
            failures = 0,
            triedAt = 0,
            wholeTo =
                memory.wholeTo.takeIf { it > 0 } ?: (now - LIVE).epochSecond,
        )

    /**
     * [memory] with a read-back of everything got back to [t] (rounded up: the second holding it is read again). Further back than
     * before, the failures on the way are forgotten: they weren't in a row.
     */
    fun reached(
        memory: FillMemory,
        t: Instant,
    ): FillMemory {
        val to = Math.floorDiv(t.toEpochMilli() + 999, 1000L)
        return memory.copy(wholeTo = to, failures = if (to < memory.wholeTo) 0 else memory.failures)
    }

    /** [memory] after a read-back of everything reached the source's first reading. */
    fun wholeDone(memory: FillMemory): FillMemory = memory.copy(whole = true, wholeTo = 0, failures = 0)

    /**
     * The missing days of the [days] up to today (oldest first), from the stretches stored per epoch hour ([slots]):
     * each day's part older than [LIVE] holds under [MIN_COVER] of its stretches and the day isn't settled. [leftOut]:
     * where the live channel's span starts when it left out what came before (CareLink couldn't tell two pump clocks
     * apart, docs/51 "Clocks"): the part of a day before it counts too. A day [asked] under [RETRY_OPEN] ago waits.
     */
    fun missing(
        now: Instant,
        zone: ZoneId,
        slots: Map<Long, Int>,
        settled: Map<Long, Int>,
        days: Int,
        leftOut: Instant? = null,
        asked: Map<Long, Long> = emptyMap(),
    ): List<LocalDate> {
        val today = now.atZone(zone).toLocalDate()
        val liveFrom =
            maxOf((now - LIVE).epochSecond / 3600, leftOut?.let { Math.floorDiv(it.epochSecond + 3599, 3600L) } ?: Long.MIN_VALUE)
        return (days - 1 downTo 0).map { today.minusDays(it.toLong()) }.filter { day ->
            asked[day.toEpochDay()]?.let { if (now.epochSecond - it < RETRY_OPEN.seconds) return@filter false }
            val (first, end) = hours(day, zone)
            val old = minOf(end, liveFrom)
            if (old <= first) return@filter false // the live channel's
            val held = (first until old).sumOf { minOf(SLOTS_PER_HOUR, slots[it] ?: 0) }
            if (held >= MIN_COVER * (old - first) * SLOTS_PER_HOUR) return@filter false
            val was = settled[day.toEpochDay()]
            was == null || held(day, zone, slots) < was
        }
    }

    /** The stretches [slots] hold of the whole [day]: what [FillMemory.settled] keeps. */
    fun held(
        day: LocalDate,
        zone: ZoneId,
        slots: Map<Long, Int>,
    ): Int {
        val (first, end) = hours(day, zone)
        return (first until end).sumOf { minOf(SLOTS_PER_HOUR, slots[it] ?: 0) }
    }

    /**
     * [memory]'s settled days after CareLink was asked for [asked] at [now]: each day that ended at least [SETTLE_AFTER]
     * before keeps what the phone holds of it now ([slots]); days older than [days] go.
     */
    fun settle(
        memory: FillMemory,
        asked: Iterable<LocalDate>,
        now: Instant,
        zone: ZoneId,
        slots: Map<Long, Int>,
        days: Int,
    ): FillMemory {
        val oldest =
            now
                .atZone(zone)
                .toLocalDate()
                .minusDays(days - 1L)
                .toEpochDay()
        val added =
            asked
                .filter {
                    !it
                        .plusDays(1)
                        .atStartOfDay(zone)
                        .toInstant()
                        .plus(SETTLE_AFTER)
                        .isAfter(now)
                }.associate { it.toEpochDay() to held(it, zone, slots) }
        return memory.copy(settled = (memory.settled + added).filterKeys { it >= oldest })
    }

    /** The epoch hours [day] starts in and ends before (an hour shared with the next day counts for this one). */
    private fun hours(
        day: LocalDate,
        zone: ZoneId,
    ): Pair<Long, Long> =
        day.atStartOfDay(zone).toEpochSecond() / 3600 to day.plusDays(1).atStartOfDay(zone).toEpochSecond() / 3600
}
