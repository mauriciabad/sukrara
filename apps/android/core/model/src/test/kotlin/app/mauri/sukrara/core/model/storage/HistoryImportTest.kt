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
import app.mauri.sukrara.core.model.TreatmentOrigin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.util.Random
import kotlin.math.abs

/**
 * THE import path's rules ([HistoryImport]) as properties over many random histories (seeded: a failure names its
 * seed and replays): nothing is ever counted twice, nothing stored is lost, every imported measurement / entry is
 * represented, and running an import again adds nothing. Synthetic data only.
 */
class HistoryImportTest {
    private val t0 = Instant.parse("2026-10-01T08:00:00Z")
    private val tol = HistoryImport.SAME_READING.toMillis()

    // MARK: readings

    private fun reading(
        sec: Long,
        mgdl: Int,
        source: SourceId,
    ) = Reading(t0.plusSeconds(sec), mgdl, null, source)

    /** A random history: the sensor's own runs (1-minute or 5-minute) and earlier imports, any order. */
    private fun storedReadings(r: Random): List<Reading> {
        val out = ArrayList<Reading>()
        repeat(r.nextInt(4)) {
            val start = r.nextInt(6 * 3600).toLong()
            val step = if (r.nextBoolean()) 60L else 300L
            repeat(r.nextInt(40)) { i -> out += reading(start + i * step + r.nextInt(5), 60 + r.nextInt(250), SourceId.Libre3) }
        }
        // an earlier import, already deduplicated
        val earlier =
            (
                0 until
                    r.nextInt(
                        60,
                    )
            ).map { reading(r.nextInt(6 * 3600).toLong(), 60 + r.nextInt(250), ImportSource.Tidepool.readings) }
        return HistoryImport
            .readings(out, earlier)
            .add
            .plus(out)
            .distinctBy { it.t to it.source }
    }

    /** A random batch from one service: 5- or 15-minute history, scans, the same reading from a second device, LO / HI. */
    private fun incomingReadings(r: Random): List<Reading> {
        val source = ImportSource.entries[r.nextInt(ImportSource.entries.size)].readings
        val start = r.nextInt(3 * 3600).toLong()
        val step = if (r.nextBoolean()) 300L else 900L
        val out = ArrayList<Reading>()
        repeat(r.nextInt(80)) { i ->
            val t = start + i * step + r.nextInt(30)
            out += reading(t, 20 + r.nextInt(480), source)
            if (r.nextInt(5) == 0) out += reading(t + r.nextInt(240) - 120, 60 + r.nextInt(250), source) // scan / 2nd device
        }
        return out.shuffled(r)
    }

    private fun near(
        a: Reading,
        b: Reading,
    ) = abs(a.t.toEpochMilli() - b.t.toEpochMilli()) <= tol || ReadingRank.same(a, b)

    /** Two readings of [of] at most [ReadingRank.GAP] apart around [r]: nothing to fill there. */
    private fun between(
        r: Reading,
        of: List<Reading>,
    ): Boolean {
        val before = of.filter { it.t <= r.t }.maxOfOrNull { it.t } ?: return false
        val after = of.filter { it.t >= r.t }.minOfOrNull { it.t } ?: return false
        return Duration.between(before, after) <= ReadingRank.GAP
    }

    @Test fun `readings - never two within two minutes, nothing stored lost, everything represented, idempotent`() {
        repeat(500) { seed ->
            val r = Random(seed.toLong())
            val stored = storedReadings(r)
            val incoming = incomingReadings(r)
            val added = HistoryImport.readings(stored, incoming).add
            val result = stored + added
            for (a in added) {
                assertTrue("seed $seed: $a duplicates", result.none { it !== a && near(it, a) })
                assertTrue("seed $seed: an imported reading is stored as its source", a.source in SourceId.Imported)
            }
            for (i in incoming.mapNotNull(GlucoseRange::normalise)) {
                assertTrue("seed $seed: $i not represented", result.any { near(it, i) } || between(i, stored))
            }
            assertEquals("seed $seed: a second run adds nothing", emptyList<Reading>(), HistoryImport.readings(result, incoming).add)
            assertEquals(
                "seed $seed: the order of the batch doesn't matter",
                added,
                HistoryImport.readings(stored, incoming.shuffled(r)).add,
            )
        }
    }

    @Test fun `readings - the stored one wins, LO and HI are the flags, nonsense is dropped`() {
        val stored = listOf(reading(0, 120, SourceId.Libre3))
        val incoming =
            listOf(
                reading(90, 125, ImportSource.LibreView.readings),
                reading(-120, 118, ImportSource.LibreView.readings),
                reading(300, 25, ImportSource.LibreView.readings),
                reading(600, 450, ImportSource.LibreView.readings),
                reading(900, 0, ImportSource.LibreView.readings),
            )
        val added = HistoryImport.readings(stored, incoming).add
        assertEquals(listOf(GlucoseRange.LO, GlucoseRange.HI), added.map { it.mgdl })
        assertEquals(listOf(300L, 600L), added.map { it.t.epochSecond - t0.epochSecond })
    }

    @Test fun `every import source has its own reading source and none is the phone's sensor`() {
        assertEquals(SourceId.Imported, ImportSource.entries.map { it.readings }.toSet())
        assertTrue(SourceId.Imported.none { it in SourceId.FirstHand || it in SourceId.Relayed })
        assertTrue(SourceId.Imported.all { ReadingRank.of(it) == ReadingRank.Rank.Imported })
    }

    // MARK: treatments

    private fun entry(
        id: String,
        kind: TreatmentKind,
        amount: Double,
        sec: Long,
        note: String = "",
        deleted: Boolean = false,
        from: ImportSource? = null,
    ) = TreatmentRecord(
        Treatment(id, kind, amount, t0.plusSeconds(sec), note, t0.plusSeconds(sec), deleted, TreatmentOrigin.Phone),
        importedFrom = from,
    )

    private fun pump(
        id: String,
        amount: Double,
        sec: Long,
        from: ImportSource? = null,
        kind: TreatmentKind = TreatmentKind.RapidInsulin,
        deleted: Boolean = false,
    ) = entry(id, kind, amount, sec, deleted = deleted, from = from).copy(via = TreatmentRecord.FROM_CARELINK)

    private fun add(
        stored: List<TreatmentRecord>,
        vararg incoming: ImportEntry,
    ) = HistoryImport.treatments(stored, incoming.toList()).add.map { it.treatment.id }

    /**
     * Real days: things happen at least 3 minutes apart, their amounts mostly the same few. Each route has some of them,
     * up to a minute off and rounded; what is stored plus what an import adds is each thing once.
     */
    @Test fun `entries - every event once, equal doses minutes apart kept, tombstones stay, idempotent, any order`() {
        repeat(500) { seed ->
            val r = Random(seed.toLong())
            val kinds =
                listOf(
                    TreatmentKind.RapidInsulin,
                    TreatmentKind.RapidInsulin,
                    TreatmentKind.LongInsulin,
                    TreatmentKind.Carbs,
                    TreatmentKind.Note,
                )
            var sec = 0L
            val events =
                (0 until 60).map { i ->
                    sec += 181 + r.nextInt(600)
                    val kind = kinds[r.nextInt(kinds.size)]
                    val note = if (kind == TreatmentKind.Note) listOf("walk", "pizza")[r.nextInt(2)] else ""
                    entry("e$i", kind, if (kind == TreatmentKind.Note) 0.0 else 1.0 + r.nextInt(2), sec, note)
                }
            val stored = events.filter { r.nextBoolean() }.map { it.withDeleted(r.nextInt(8) == 0) }
            val from = ImportSource.entries[r.nextInt(ImportSource.entries.size)]

            fun copy(
                e: TreatmentRecord,
                device: String,
            ): ImportEntry {
                val here = stored.any { it.treatment.id == e.treatment.id }
                val t = e.treatment
                // its own id only where the service kept it (an entry Sukrara sent there)
                val id = if (here && r.nextInt(4) == 0) t.id else HistoryImport.treatmentId(from, "$device-${t.id}")
                val off = if (here || device == "second") r.nextInt(60).toLong() else 0L
                return ImportEntry(
                    entry(
                        id,
                        t.kind,
                        t.amount +
                            if (t.amount >
                                0
                            ) {
                                0.04
                            } else {
                                0.0
                            },
                        t.at.epochSecond - t0.epochSecond + off,
                        " ${t.note} ",
                        from = from,
                    ),
                    device = device,
                )
            }
            val first = events.filter { r.nextInt(3) > 0 }
            val incoming = (first.map { copy(it, "first") } + first.filter { r.nextInt(4) == 0 }.map { copy(it, "second") }).shuffled(r)
            val added = HistoryImport.treatments(stored, incoming).add
            val want = first.map { it.treatment.id }.toSet() - stored.map { it.treatment.id }.toSet()
            assertEquals("seed $seed", want.size, added.size)
            assertTrue("seed $seed: marked with its origin", added.all { it.importedFrom == from })
            val result = stored + added
            assertEquals("seed $seed: a second run", EntryImport(emptyList()), HistoryImport.treatments(result, incoming))
            assertEquals("seed $seed: any order", added, HistoryImport.treatments(stored, incoming.shuffled(r)).add)
        }
    }

    private fun TreatmentRecord.withDeleted(d: Boolean) = copy(treatment = treatment.copy(deleted = d))

    @Test fun `entries - a second equal dose is never taken for the first one's copy`() {
        val one = pump("live", 1.0, 0)
        // the route that has both brings the second
        assertEquals(listOf("b"), add(listOf(one), ImportEntry(pump("a", 1.0, 20)), ImportEntry(pump("b", 1.0, 260))))
        assertEquals(
            emptyList<String>(),
            add(listOf(one, pump("live2", 1.0, 240)), ImportEntry(pump("a", 1.0, 20)), ImportEntry(pump("b", 1.0, 260))),
        )
        // every copy 100 s late: each the nearest of the wrong one, yet all there already
        val stored = (0 until 6).map { entry("s$it", TreatmentKind.RapidInsulin, 2.0, it * 130L) }
        val late = (0 until 6).map { ImportEntry(entry("l$it", TreatmentKind.RapidInsulin, 2.0, it * 130L + 100)) }
        assertEquals(emptyList<String>(), add(stored, *late.toTypedArray()))
        // one device's two equal doses a minute apart (a split injection) are two, two devices' copies of them still two
        val split =
            listOf("a" to 0L, "b" to 60L).map { (id, t) ->
                ImportEntry(entry(id, TreatmentKind.LongInsulin, 12.0, t), device = "pen")
            }
        val again =
            listOf("c" to 5L, "d" to 65L).map { (id, t) ->
                ImportEntry(entry(id, TreatmentKind.LongInsulin, 12.0, t), device = "phone")
            }
        assertEquals(listOf("a", "b"), add(emptyList(), *(split + again).toTypedArray()))
        // both devices have the one entry logged here
        assertEquals(emptyList<String>(), add(listOf(entry("mine", TreatmentKind.LongInsulin, 12.0, 0)), split[0], again[0]))
    }

    @Test fun `entries - a pump's bolus is its copy anywhere from programmed to delivered, and five minutes around`() {
        val live = pump("live", 2.1, 0)

        fun copy(
            sec: Long,
            until: Long = sec,
            amount: Double = 2.1,
        ) = ImportEntry(pump("imp", amount, sec, ImportSource.CareLink), until = t0.plusSeconds(until))
        assertEquals(emptyList<String>(), add(listOf(live), copy(-300)))
        assertEquals(listOf("imp"), add(listOf(live), copy(-301)))
        // programmed 18 minutes before, delivered now
        assertEquals(emptyList<String>(), add(listOf(live), copy(-1100, until = -20)))
        assertEquals(listOf("imp"), add(listOf(live), copy(-60, amount = 2.5)))
        // not a pump entry: the ordinary rule
        assertEquals(listOf("imp"), add(listOf(entry("mine", TreatmentKind.RapidInsulin, 2.1, 0)), copy(-240)))
    }

    private val hour = 3600L

    private fun report(
        stored: List<TreatmentRecord>,
        incoming: List<ImportEntry>,
        others: List<ImportEntry> = emptyList(),
        covers: LongRange = -10 * hour..10 * hour,
    ): Map<String, TreatmentRecord?> {
        val from = t0.plusSeconds(covers.first) to t0.plusSeconds(covers.last)
        val plan = HistoryImport.treatments(stored, incoming, PumpReport(listOf(from), others), now = t0.plusSeconds(20 * hour))
        val after = (stored.associateBy { it.treatment.id } + (plan.add + plan.change).associateBy { it.treatment.id })
        assertEquals(
            "again: nothing",
            EntryImport(emptyList()),
            HistoryImport.treatments(after.values.toList(), incoming, PumpReport(listOf(from), others), now = t0.plusSeconds(30 * hour)),
        )
        return after.filterValues { !it.treatment.deleted }
    }

    @Test fun `a pump's report on its right clock moves its own entry and removes the copy of one it lists`() {
        val r = ImportEntry(pump("r", 4.0, 0, ImportSource.CareLink))
        // an earlier import placed it an hour late: it moves
        val moved = report(listOf(pump("r", 4.0, hour, ImportSource.CareLink)), listOf(r))
        assertEquals(listOf("r"), moved.keys.toList())
        assertEquals(t0, moved.getValue("r")!!.treatment.at)
        // the live one is there too: the import's goes
        assertEquals(setOf("live"), report(listOf(pump("live", 4.0, 5), pump("r", 4.0, hour, ImportSource.CareLink)), listOf(r)).keys)
        // a copy under another id, an hour off: the report lists none there
        assertEquals(setOf("live"), report(listOf(pump("live", 4.0, 5), pump("old", 4.0, hour)), listOf(r)).keys)
        // a copy a rule removed comes back when nothing else stands for it
        val gone = entry("r", TreatmentKind.RapidInsulin, 4.0, hour, deleted = true, from = ImportSource.CareLink)
        assertEquals(setOf("r"), report(listOf(gone), listOf(r)).keys)
    }

    @Test fun `a pump's report never removes a dose it can't speak for`() {
        val r = ImportEntry(pump("r", 4.0, 0, ImportSource.CareLink))
        val later = pump("later", 4.0, 3 * hour)
        // it lists both
        val both = listOf(r, ImportEntry(pump("r2", 4.0, 3 * hour + 10, ImportSource.CareLink)))
        assertEquals(setOf("r", "later"), report(listOf(later), both).keys)
        // outside what it covers, or at its edge (a bolus cut in two)
        assertEquals(setOf("r", "later"), report(listOf(later), listOf(r), covers = -hour..hour).keys)
        assertEquals(setOf("r", "later"), report(listOf(later), listOf(r), covers = -hour..3 * hour + 600).keys)
        // it lists one of that amount there, under a source Sukrara doesn't take for hers
        assertEquals(
            setOf("r", "later"),
            report(listOf(later), listOf(r), others = listOf(ImportEntry(pump("x", 4.0, 3 * hour + 60)))).keys,
        )
        // an amount it lists nowhere, and her own entry
        assertEquals(setOf("r", "odd"), report(listOf(pump("odd", 3.0, 3 * hour)), listOf(r)).keys)
        assertEquals(setOf("r", "mine"), report(listOf(entry("mine", TreatmentKind.RapidInsulin, 4.0, 3 * hour)), listOf(r)).keys)
    }

    @Test fun `a pump's report makes room for its readings where CareLink's stored ones say otherwise`() {
        val mine = ImportSource.CareLink.readings
        val curve = (0 until 40).map { 100 + it * it % 37 + it }
        val report = curve.mapIndexed { i, v -> reading(i * 300L, v, mine) }
        // an earlier import an hour late: its readings sat on every slot
        val late = curve.mapIndexed { i, v -> reading(i * 300L + hour, v, mine) }
        val plan = HistoryImport.readings(late, report, report = true)
        val result = (late - plan.remove.toSet() + plan.add).sortedBy { it.t }.take(40)
        assertTrue(result.zip(report).all { (a, b) -> abs(a.mgdl - b.mgdl) <= 1 && a.t == b.t })
        assertEquals(ReadingImport(emptyList()), HistoryImport.readings(late - plan.remove.toSet() + plan.add, report, report = true))
        // the notification's and any other source's stay, and without a known clock so does everything
        val other = curve.mapIndexed { i, v -> reading(i * 300L + hour, v, SourceId.MiniMed) }
        assertEquals(emptyList<Reading>(), HistoryImport.readings(other, report, report = true).remove)
        assertEquals(emptyList<Reading>(), HistoryImport.readings(late, report).remove)
        // a hole in the report says nothing about what is in it
        val hole = report.filterIndexed { i, _ -> i !in 10..20 }
        assertTrue(HistoryImport.readings(late, hole, report = true).remove.none { it.t > hole[9].t && it.t < hole[10].t })
    }

    @Test fun `a pump's report that misses a reading never takes the stored one`() {
        val curve = (0 until 40).map { 100 + it * 7 % 60 }
        val live = curve.mapIndexed { i, v -> reading(i * 300L, v, SourceId.CareLink) }
        for (holes in listOf(setOf(7), setOf(7, 8), setOf(3, 5, 7, 20, 21, 22, 38))) {
            val report = curve.mapIndexedNotNull { i, v -> reading(i * 300L, v, ImportSource.CareLink.readings).takeIf { i !in holes } }
            assertEquals("$holes", ReadingImport(emptyList()), HistoryImport.readings(live, report, report = true))
        }
    }

    @Test fun `entries - the Nightscout linking rule with a file's rounding`() {
        val stored = entry("a", TreatmentKind.RapidInsulin, 2.25, 0)

        fun same(other: TreatmentRecord) = HistoryImport.same(stored.treatment, other.treatment)
        assertTrue(same(entry("b", TreatmentKind.RapidInsulin, 2.3, 120)))
        assertTrue(!same(entry("b", TreatmentKind.RapidInsulin, 2.3, 121)))
        assertTrue(!same(entry("b", TreatmentKind.RapidInsulin, 2.4, 0)))
        assertTrue(!same(entry("b", TreatmentKind.LongInsulin, 2.25, 0)))
        val carbs = entry("c", TreatmentKind.Carbs, 44.6, 0)
        assertTrue(HistoryImport.same(carbs.treatment, entry("d", TreatmentKind.Carbs, 45.0, -60).treatment))
        val note = entry("n", TreatmentKind.Note, 0.0, 0, "walk")
        assertTrue(HistoryImport.same(note.treatment, entry("m", TreatmentKind.Note, 0.0, 30, " walk ").treatment))
        assertTrue(!HistoryImport.same(note.treatment, entry("m", TreatmentKind.Note, 0.0, 30, "run").treatment))
    }

    @Test fun `an imported entry's id is stable, a lowercase UUID, and differs per origin`() {
        val a = HistoryImport.treatmentId(ImportSource.File, "rapid|1792067696|2.5|")
        assertEquals(a, HistoryImport.treatmentId(ImportSource.File, "rapid|1792067696|2.5|"))
        assertTrue(a != HistoryImport.treatmentId(ImportSource.LibreView, "rapid|1792067696|2.5|"))
        assertTrue(Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}").matches(a))
        assertTrue(Duration.ofDays(90) == HistoryImport.RECENT)
    }
}
