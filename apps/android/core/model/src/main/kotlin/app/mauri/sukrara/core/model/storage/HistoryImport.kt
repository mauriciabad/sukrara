// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.storage

import app.mauri.sukrara.core.model.GlucoseRange
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ReadingRank
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import java.time.Duration
import java.time.Instant
import java.util.IdentityHashMap
import java.util.TreeMap
import java.util.TreeSet
import java.util.UUID
import kotlin.math.abs

/**
 * Where imported history came from (Settings › Share with apps › Import history). Its readings are stored under
 * [readings] (one source per origin, [SourceId.Imported]); its entries carry it as [TreatmentRecord.importedFrom].
 * Imported history is never uploaded anywhere (LibreView, Nightscout, Tidepool, Health Connect): it came from one of
 * those services or from an app that already sent it there, and a second copy would count twice.
 */
enum class ImportSource(
    val id: String,
) {
    /** LibreView's *Download glucose data* file. */
    LibreView("libreview"),

    /** The Tidepool account (its data API). */
    Tidepool("tidepool"),

    /** A Sukrara export (this app's, or the earlier app's *Export data*), contracts/export. */
    File("file"),

    /**
     * CareLink's *Data export (CSV)* (docs/52, contracts/history): the MiniMed pump's sensor glucose, manual boluses and
     * the wizard's carbs. Its entries are also pump entries ([TreatmentRecord.fromPump]: read-only, *From your pump*).
     */
    CareLink("carelink"),

    /**
     * Tandem Source (docs/54 I6, contracts/history/tandem-source.json): a t:slim X2 or Mobi pump's history, downloaded
     * once after a sign-in on Tandem's page; history only, never live.
     */
    Tandem("tandem"),

    /**
     * Health Connect on this phone (docs/57, contracts/history/healthconnect): the glucose other apps saved there, only
     * from the apps the person picks, and what Sukrara saved there itself; never live, never a source.
     */
    HealthConnect("health"),
    ;

    val readings: SourceId get() = SourceId("import-$id")

    companion object {
        fun of(id: String?): ImportSource? = entries.firstOrNull { it.id == id }
    }
}

/**
 * An entry an import brings ([record]) with what tells two doses of the same amount apart: the device that wrote it and
 * how long the bolus ran.
 */
data class ImportEntry(
    val record: TreatmentRecord,
    /**
     * When a pump wrote the bolus as delivered; null = [TreatmentRecord.treatment]'s `at` alone. Its copy from another
     * route may carry any time in between: a MiniMed 780G's report writes that row up to 19 minutes after the bolus was
     * programmed (docs/52 "Duplicates").
     */
    val until: Instant? = null,
    /** The device or upload it came from ("" = the import is one device): two entries of one device are two events. */
    val device: String = "",
    /** The report's first minutes hold only its end: it began before them, and the report before has it whole. */
    val cut: Boolean = false,
) {
    val treatment: Treatment get() = record.treatment
    val fromPump: Boolean get() = record.fromPump
    val imported: Boolean get() = record.imported
}

/**
 * What a pump's own report (CareLink's) says of the time it covers: there it lists everything the pump did, so it may
 * correct what is stored from that pump ([HistoryImport.treatments], [HistoryImport.readings]). Only for a report whose
 * clock is known for sure.
 */
data class PumpReport(
    /** The spans it lists in full (its first to its last pump row, per pump). */
    val covers: List<Pair<Instant, Instant>>,
    /** Doses and meals it lists that are no entry here (an unknown bolus source, a meal without its bolus). */
    val others: List<ImportEntry> = emptyList(),
)

/** What a batch did to the stores: how many [added], and how many stored ones [corrected] (moved, or a copy removed). */
data class ImportCount(
    val added: Int,
    val corrected: Int = 0,
    /** Not added because of what the same import had brought ([ThisImport]), not of what was here before it. */
    val spare: Int = 0,
)

/** What one import has stored so far, for an importer that tells *already here* from its own ([ReadingImport.spare]). */
class ThisImport {
    private val times = HashSet<Pair<Long, SourceId>>()

    operator fun contains(r: Reading): Boolean = (r.t.toEpochMilli() to r.source) in times

    fun stored(rs: List<Reading>) = rs.forEach { times += it.t.toEpochMilli() to it.source }
}

/** The readings to add and the stored ones to remove. */
data class ReadingImport(
    val add: List<Reading>,
    val remove: List<Reading> = emptyList(),
    /** How many are left out only because of ones this import brought. */
    val spare: Int = 0,
)

/** The entries to add and the new versions of stored ones (moved to their right time, or deleted as a copy). */
data class EntryImport(
    val add: List<TreatmentRecord>,
    val change: List<TreatmentRecord> = emptyList(),
)

/**
 * THE import path's rules, shared by every importer (LibreView, Tidepool, CareLink, Tandem Source, Health Connect, a file) and pure so
 * they can be property tested. Nothing is ever counted twice, no real dose is swallowed, and an import run twice changes
 * nothing:
 *
 * - **Readings**: one measurement is one reading. An imported reading within [SAME_READING] (either way) of a stored one,
 *   whatever its source, or of one kept earlier in the same import, is the same measurement and is dropped (a MiniMed
 *   pump's within half its 5-minute step: [ReadingRank.same]): what is stored wins, and the phone's own sensor wins over
 *   every import (`ReadingsRepository.upsert`). Between two stored readings at most [ReadingRank.GAP] apart there is
 *   nothing to fill, so a copy on another clock never draws a second line.
 * - **Entries**: an entry whose id is stored is that entry (an origin id, e.g. a Sukrara entry sent to Tidepool and read
 *   back, keeps its id). The others are paired with the stored ones, **one to one** ([pairs]): the same kind and amount
 *   (insulin within [INSULIN_UNITS], carbs within [CARB_GRAMS]: a file rounds them) or the same note text, within
 *   [SAME_TREATMENT_S], or [SAME_PUMP_ENTRY_S] around the whole bolus for two pump entries. Two equal doses minutes apart
 *   are two entries of one device, so they only ever pair with two stored ones: a second dose is never taken for the first
 *   one's copy. A deleted entry stays deleted, except a pump's: nobody deletes those by hand.
 * - **A pump's report** whose clock is known ([PumpReport]) also corrects what is stored from that pump: an entry of its
 *   own stored at another time moves, a copy of one of its doses at a time it lists none goes, and readings it doesn't
 *   confirm make room for its own. That is how importing again cleans what an earlier import placed on a wrong clock.
 */
object HistoryImport {
    /** Two readings this close (either way) are the same measurement. */
    val SAME_READING: Duration = ReadingRank.WINDOW

    /** How far apart (s) two entries may be and still be the same one (as Nightscout linking). */
    const val SAME_TREATMENT_S = 120L

    /**
     * How far apart (s) two pump entries may be and still be the same bolus or meal: the wizard's row can be minutes
     * before the bolus, and one route may say when it was programmed, the other when it ended (docs/52 D8).
     */
    const val SAME_PUMP_ENTRY_S = 300L

    /** A copy of a dose on another clock is looked for this far from it: any time zone, and a date line. */
    val COPY_REACH: Duration = Duration.ofHours(26)

    /** A report's first and last minutes may cut a bolus in two: nothing is corrected there. */
    val REPORT_EDGE: Duration = Duration.ofMinutes(30)

    /** How far around a batch's entries the stored ones are compared (s). */
    fun reach(batch: List<ImportEntry>): Long = if (batch.any { it.fromPump }) COPY_REACH.seconds else SAME_TREATMENT_S

    /** Insulin amounts this close are the same (a file writes tenths of a unit). */
    const val INSULIN_UNITS = 0.05

    /** Carbs this close are the same (a file writes whole grams). */
    const val CARB_GRAMS = 0.5

    /**
     * The last 90 days: what CareLink's report API reaches (it keeps 90 days), and the automatic fill's look-back (#299:
     * it keeps those days whole and never asks for older ones by itself). A file, Tidepool and the person's Nightscout
     * read-back bring back everything there is (#302).
     */
    val RECENT: Duration = Duration.ofDays(90)

    /**
     * Imported readings are at least this old: alerts ignore readings older than 15 minutes (contracts/alerts SPEC), so
     * an import never rings, and the card never shows an imported value as the current one.
     */
    val NEWEST_AGE: Duration = Duration.ofMinutes(15)

    /**
     * What to do with the readings of [incoming] next to [stored] (every stored reading around their times, any source):
     * LO / HI normalised, implausible values dropped, each one no stored reading's and no earlier kept one's copy, and in
     * a gap. [report]: they are a pump's own report on a clock known for sure, so CareLink's stored readings between them
     * are put right first: one that none of them confirms goes (never where the report misses one), and so does one the
     * rank rule wouldn't store today (a second copy of a slot). [ours]: what this import stored before, so that a reading
     * left out because of it isn't counted as here already ([ReadingImport.spare]). Oldest first.
     */
    fun readings(
        stored: List<Reading>,
        incoming: List<Reading>,
        report: Boolean = false,
        ours: ThisImport? = null,
    ): ReadingImport {
        val batch =
            incoming.mapNotNull(GlucoseRange::normalise).sortedWith(compareBy({ it.t }, { it.source.id }, { it.mgdl }))
        val remove = if (report) wrong(stored, batch) else emptyList()
        val gone = remove.toSet()
        val kept = stored.filter { it !in gone }
        val taken = Taken(kept)
        val before = ours?.let { o -> Taken(kept.filterNot { it in o }) }
        var spare = 0
        val out = ArrayList<Reading>()
        for (r in batch) {
            if (taken.covers(r)) {
                if (before != null && !before.covers(r)) spare++
                continue
            }
            taken.add(r)
            out += r
        }
        return ReadingImport(out, remove, spare)
    }

    /**
     * Readings that are there: a new one [covers] says is the same measurement as one of them or as an [add]ed one, or lies in
     * no gap between the ones that were there first.
     */
    private class Taken(
        there: List<Reading>,
    ) {
        private val times = TreeSet(there.map { it.t.toEpochMilli() })
        private val at = TreeMap<Long, ArrayList<Reading>>()

        init {
            there.forEach(::add)
        }

        fun add(r: Reading) {
            at.getOrPut(r.t.toEpochMilli()) { ArrayList(1) } += r
        }

        fun covers(r: Reading): Boolean {
            val t = r.t.toEpochMilli()
            val around = at.subMap(t - ReadingRank.SLOT.toMillis(), true, t + ReadingRank.SLOT.toMillis(), true).values
            if (around.any { rs -> rs.any { abs(it.t.toEpochMilli() - t) <= SAME_READING.toMillis() || ReadingRank.same(it, r) } }) {
                return true
            }
            val before = times.floor(t)
            val after = times.ceiling(t)
            return before != null && after != null && after - before <= ReadingRank.GAP.toMillis()
        }
    }

    /**
     * CareLink's stored readings that shouldn't be there: between two of [report]'s own with nothing missing between them
     * ([ReadingRank.GAP]), those none of its readings says (another clock's), and second copies ([ReadingRank.plan] over
     * all that is stored). Where the report misses a reading, the stored one may be it: it stays.
     */
    private fun wrong(
        stored: List<Reading>,
        report: List<Reading>,
    ): List<Reading> {
        val said = TreeMap<Long, Reading>()
        report.forEach { said[it.t.toEpochMilli()] = it }
        val (pump, others) = stored.partition { it.source == SourceId.CareLink || it.source == ImportSource.CareLink.readings }
        val (inside, outside) =
            pump.partition { r ->
                val before = said.floorKey(r.t.toEpochMilli())
                val after = said.ceilingKey(r.t.toEpochMilli())
                before != null && after != null && after - before <= ReadingRank.GAP.toMillis()
            }
        val confirmed =
            inside.filter { r ->
                val t = r.t.toEpochMilli()
                val near = said.subMap(t - ReadingRank.SLOT.toMillis(), true, t + ReadingRank.SLOT.toMillis(), true).values
                near.any { abs(it.mgdl - r.mgdl) <= 1 }
            }
        val kept = ReadingRank.plan(others + outside, confirmed).upsert.toSet()
        return inside.filter { it !in kept }
    }

    /**
     * What to do with the entries of [incoming] next to [stored] (every stored entry around their times, [reach], and
     * every one with one of their ids, tombstones included): see the rules above. [report]: what the pump's own report
     * covers, when its clock is known for sure. A new version of a stored entry carries [now] as its change. Oldest first.
     */
    fun treatments(
        stored: List<TreatmentRecord>,
        incoming: List<ImportEntry>,
        report: PumpReport? = null,
        now: Instant = Instant.EPOCH,
    ): EntryImport {
        val byId = stored.associateBy { it.treatment.id }
        val batch = incoming.sortedWith(ORDER).distinctBy { it.treatment.id }
        // the stored entries one of these is (by its id or as its copy)
        val known = HashSet<String>()
        val add = ArrayList<TreatmentRecord>()
        val change = LinkedHashMap<String, TreatmentRecord>()

        fun version(
            r: TreatmentRecord,
            t: Treatment,
        ) = r.copy(treatment = t.copy(modifiedAt = maxOf(now, r.treatment.modifiedAt.plusMillis(1))))

        // a pump entry is read-only: its tombstone is a rule's (a copy that went, the switch), never the person's word
        fun blocks(r: TreatmentRecord) = !r.treatment.deleted || !(r.fromPump || r.importedFrom == ImportSource.CareLink)

        for ((_, device) in batch.groupBy { it.device }.toSortedMap()) {
            // each device's entries on their own: two devices may both have a copy of one stored entry, one device never two
            val taken = HashSet<String>()
            val free = ArrayList<ImportEntry>()
            for (e in device) {
                val own = byId[e.treatment.id]
                when {
                    own == null -> {
                        free += e
                    }

                    // the report knows better when it was, or brings back what a rule removed
                    report != null && (!blocks(own) || (!own.treatment.deleted && apart(own.treatment.at, e.treatment.at) > 2)) -> {
                        taken += e.treatment.id
                        free += e
                    }

                    else -> {
                        taken += e.treatment.id
                    }
                }
            }
            val pool = stored.filter { it.treatment.id !in taken && blocks(it) } + add
            val pairs = pairs(pool, free)
            for (e in free) {
                val copy = pairs[e]
                val own = byId[e.treatment.id]
                if (copy != null) taken += copy.treatment.id
                when {
                    own == null && copy == null -> {
                        add += e.record
                    }

                    own == null -> {}

                    // stored under its own id at another time, and its right one is here already: one of them goes
                    copy != null -> {
                        if (!own.treatment.deleted) {
                            change[own.treatment.id] =
                                version(own, own.treatment.copy(deleted = true)).copy(via = null)
                        }
                    }

                    else -> {
                        change[own.treatment.id] = version(own, e.treatment.copy(note = own.treatment.note)).copy(via = e.record.via)
                    }
                }
            }
            known += taken
        }
        if (report != null) {
            for (r in copies(stored.filter { it.treatment.id !in known && it.fromPump && !it.treatment.deleted }, batch, report)) {
                change[r.treatment.id] = version(r, r.treatment.copy(deleted = true)).copy(via = null)
            }
        }
        return EntryImport(add.sortedWith(compareBy({ it.treatment.at }, { it.treatment.id })), change.values.toList())
    }

    /**
     * The stored pump entries [left] (paired with none of the report's) that are copies of a dose or meal it lists, on
     * another clock: inside what it covers, where it lists nothing of that amount, with that amount within [COPY_REACH].
     */
    fun copies(
        left: List<TreatmentRecord>,
        batch: List<ImportEntry>,
        report: PumpReport,
    ): List<TreatmentRecord> =
        left.filter { r ->
            val t = r.treatment
            report.covers.any { (a, b) -> t.at > a + REPORT_EDGE && t.at < b - REPORT_EDGE } &&
                report.others.none { alike(t, it.treatment) && apart(t.at, it) <= SAME_PUMP_ENTRY_S } &&
                batch.any { alike(t, it.treatment) && apart(t.at, it) <= COPY_REACH.seconds }
        }

    /**
     * Which of [stored] each of [incoming] (one device's) is a copy of, one to one: of every way to pair them in their
     * order in time, the one that pairs the most, then the nearest. Never one for two.
     */
    fun pairs(
        stored: List<TreatmentRecord>,
        incoming: List<ImportEntry>,
    ): Map<ImportEntry, TreatmentRecord> {
        val out = IdentityHashMap<ImportEntry, TreatmentRecord>()
        val mine = incoming.groupBy { it.treatment.kind }
        for ((kind, theirs) in stored.groupBy { it.treatment.kind }) {
            val es = mine[kind]?.sortedWith(ORDER) ?: continue
            val rs = theirs.sortedWith(compareBy({ it.treatment.at }, { it.treatment.id }))
            // stretches with nothing near on either side are paired on their own
            var from = 0
            var r0 = 0
            while (from < es.size) {
                var to = from + 1
                var end = maxOf(es[from].treatment.at, es[from].until ?: Instant.MIN)
                while (to < es.size && es[to].treatment.at <= end.plusSeconds(2 * SAME_PUMP_ENTRY_S)) {
                    end = maxOf(end, es[to].treatment.at, es[to].until ?: Instant.MIN)
                    to++
                }
                val first = es[from].treatment.at.minusSeconds(SAME_PUMP_ENTRY_S)
                while (r0 < rs.size && rs[r0].treatment.at < first) r0++
                var r1 = r0
                while (r1 < rs.size && rs[r1].treatment.at <= end.plusSeconds(SAME_PUMP_ENTRY_S)) r1++
                pair(rs.subList(r0, r1), es.subList(from, to), out)
                from = to
            }
        }
        return out
    }

    private fun pair(
        rs: List<TreatmentRecord>,
        es: List<ImportEntry>,
        out: MutableMap<ImportEntry, TreatmentRecord>,
    ) {
        if (rs.isEmpty() || es.isEmpty()) return
        // best[i][j]: of the first i stored and j incoming, how many pair and how far apart they are in all
        val count = Array(rs.size + 1) { IntArray(es.size + 1) }
        val cost = Array(rs.size + 1) { LongArray(es.size + 1) }

        fun better(
            c: Int,
            d: Long,
            i: Int,
            j: Int,
        ) = c > count[i][j] || (c == count[i][j] && d < cost[i][j])
        for (i in 1..rs.size) {
            for (j in 1..es.size) {
                count[i][j] = count[i - 1][j]
                cost[i][j] = cost[i - 1][j]
                if (better(count[i][j - 1], cost[i][j - 1], i, j)) {
                    count[i][j] = count[i][j - 1]
                    cost[i][j] = cost[i][j - 1]
                }
                val d = copyDistance(rs[i - 1], es[j - 1]) ?: continue
                if (better(count[i - 1][j - 1] + 1, cost[i - 1][j - 1] + d, i, j)) {
                    count[i][j] = count[i - 1][j - 1] + 1
                    cost[i][j] = cost[i - 1][j - 1] + d
                }
            }
        }
        var i = rs.size
        var j = es.size
        while (i > 0 && j > 0) {
            when {
                count[i][j] == count[i - 1][j] && cost[i][j] == cost[i - 1][j] -> {
                    i--
                }

                count[i][j] == count[i][j - 1] && cost[i][j] == cost[i][j - 1] -> {
                    j--
                }

                else -> {
                    out[es[j - 1]] = rs[i - 1]
                    i--
                    j--
                }
            }
        }
    }

    /** How far apart (s) [r] and [e] are when one may be the other's copy; null: they aren't. */
    private fun copyDistance(
        r: TreatmentRecord,
        e: ImportEntry,
    ): Long? {
        if (!alike(r.treatment, e.treatment)) return null
        val d = apart(r.treatment.at, e)
        return d.takeIf { it <= if (r.fromPump && e.fromPump) SAME_PUMP_ENTRY_S else SAME_TREATMENT_S }
    }

    /** From [t] to [e], which lasts from its time until [ImportEntry.until] (s; 0 inside). */
    private fun apart(
        t: Instant,
        e: ImportEntry,
    ): Long {
        val until = e.until ?: e.treatment.at
        return when {
            t < e.treatment.at -> apart(t, e.treatment.at)
            t > until -> apart(t, until)
            else -> 0
        }
    }

    private fun apart(
        a: Instant,
        b: Instant,
    ): Long = abs(a.epochSecond - b.epochSecond)

    private val ORDER = compareBy<ImportEntry>({ it.treatment.at }, { it.treatment.id })

    /** [a] and [b] are one entry: the same kind within [SAME_TREATMENT_S], the same amount or note. */
    fun same(
        a: Treatment,
        b: Treatment,
    ): Boolean = apart(a.at, b.at) <= SAME_TREATMENT_S && alike(a, b)

    /** The same kind and amount (a file's rounding), or the same note. */
    private fun alike(
        a: Treatment,
        b: Treatment,
    ): Boolean =
        a.kind == b.kind &&
            when (a.kind) {
                TreatmentKind.RapidInsulin, TreatmentKind.LongInsulin -> abs(a.amount - b.amount) <= INSULIN_UNITS + 1e-9
                TreatmentKind.Carbs -> abs(a.amount - b.amount) <= CARB_GRAMS + 1e-9
                TreatmentKind.Note -> a.note.trim() == b.note.trim()
                TreatmentKind.SiteChange -> true
            }

    /**
     * A stable id for an imported entry from its origin [key] (the service's own id, or what the file says about it): the
     * same entry imported again gets the same id. A name-based UUID, lowercase, as the treatments contract wants.
     */
    fun treatmentId(
        source: ImportSource,
        key: String,
    ): String = UUID.nameUUIDFromBytes("sukrara-import|${source.id}|$key".toByteArray()).toString()
}

/**
 * THE import path (Import history): every importer stores through it, so [HistoryImport]'s rules hold whatever the
 * origin. Each call is one transaction (an import interrupted half way keeps what it stored; running it again adds only
 * what is missing).
 */
interface HistoryImportStore {
    companion object {
        /** Before every reading ([newestLive]). */
        val LONG_AGO: Instant = Instant.ofEpochSecond(1)
    }

    /**
     * Stores [HistoryImport.readings] of [batch] against everything stored around it ([report]: a pump's own report on a
     * clock known for sure, which corrects that pump's stored readings); returns how many were added and corrected.
     * [ours] keeps what this import stored from one batch to the next ([ImportCount.spare]).
     */
    suspend fun importReadings(
        batch: List<Reading>,
        report: Boolean = false,
        ours: ThisImport? = null,
    ): ImportCount

    /** The stored readings [source] brought: how many, their first and last time. */
    suspend fun imported(source: ImportSource): StoredSpan

    /**
     * Deletes every reading [source] brought and nothing else, a part at a time so that a new reading never waits for all of
     * it; returns how many. Its treatments stay.
     */
    suspend fun deleteImported(source: ImportSource): Int

    /**
     * Stores [HistoryImport.treatments] of [batch] against everything stored around it ([report] likewise); returns how
     * many were added and corrected.
     */
    suspend fun importTreatments(
        batch: List<ImportEntry>,
        report: PumpReport? = null,
    ): ImportCount

    /** The readings stored in [from, to), any source (what a CareLink export's clock is lined up with: docs/52 D7). */
    suspend fun storedReadings(
        from: Instant,
        to: Instant,
    ): List<Reading>

    /**
     * The newest stored reading that wasn't imported, null when there is none: the source's last word. *No data* counts
     * from the newest reading, so an import of Health Connect never goes past it (docs/57 D6). Without those a clock set
     * back leaves out (#355); [LONG_AGO] when that leaves none: nothing may come in before the source reads again.
     */
    suspend fun newestLive(): Instant?

    /**
     * Per epoch hour of [from, to): how many [GLUCOSE_SLOT_S] stretches hold a reading, any source (hours without one
     * are left out). What the automatic history fill measures a day's missing readings by (docs/52 "Automatic").
     */
    suspend fun slotsPerHour(
        from: Instant,
        to: Instant,
    ): Map<Long, Int> =
        storedReadings(from, to)
            .groupBy { it.t.epochSecond / 3600 }
            .mapValues { (_, rs) -> rs.map { it.t.epochSecond / GLUCOSE_SLOT_S }.distinct().size }
}
