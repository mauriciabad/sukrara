// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model

import app.mauri.sukrara.core.platform.Duration
import app.mauri.sukrara.core.platform.Instant
import app.mauri.sukrara.core.platform.TreeMap
import app.mauri.sukrara.core.platform.between
import app.mauri.sukrara.core.platform.durationOfSeconds
import app.mauri.sukrara.core.platform.identitySet
import kotlin.math.abs

/**
 * THE rank rule (contracts/sources/dedup.json, docs/44 "Data" rule 5): one reading per measurement, whichever sources
 * brought it. Two readings are the same measurement when
 * - two sources have them within [WINDOW] (either way), or
 * - both come from a MiniMed pump or a Dexcom's app and account ([FIVE_MINUTES]: one reading every 5 minutes) within half of that,
 *   [SLOT], and say the same value ([SAME_MGDL]): MiniMed Mobile's notification is on the phone's clock and CareLink's on
 *   the pump's, set by hand, so the same reading can be minutes apart (#315); also within one source, whose clock was
 *   read another way the second time. Another value is another reading, however near: after a reconnect MiniMed posts the
 *   value from before, then the new one, and the newest is never dropped for an older one.
 *
 * The higher [Rank] wins: a lower stored reading goes when the higher one arrives, a lower incoming one is dropped; with
 * equal ranks what is stored first stays (relay and nearby carry the same reading; another value at its very time is the
 * wearer's phone correcting it, and counts). A source re-sending its own time
 * replaces itself, or goes when a better one has that measurement. Any other source's own readings never merge (a sensor reads every minute).
 *
 * A lower reading only fills gaps: between two higher-ranked ones at most [GAP] apart there is none to fill, whatever
 * its clock says, so it is dropped (or goes when the second of them arrives, or when its source sends that slot again). Every store of readings goes through
 * [plan].
 *
 * The fence (contracts/sources/link.json `fence`, docs/44 Appendix G finding 5): when the source changes for the same
 * person, or a link is left with its history kept, the next source continues that history. Its backfill fills gaps but
 * never replaces a kept reading at or before the fence (the last kept reading); after the fence the rank rule applies.
 */
object ReadingRank {
    /** Two readings of different sources this close are the same measurement (Import history's rule too). */
    val WINDOW: Duration = durationOfSeconds(2 * 60)

    /** Two readings of [FIVE_MINUTES] this close with one value are the same one, whichever way they came (dedup.json `slot_s`). */
    val SLOT: Duration = durationOfSeconds(150)

    /** One value, whatever unit it was shown in: mmol/L rounds to this (dedup.json `slot_mgdl`). */
    const val SAME_MGDL = 1

    /** The sources that read a MiniMed pump, or a Dexcom's app or account: one reading every 5 minutes (dedup.json `slotSources`). */
    val FIVE_MINUTES: Set<SourceId> = SourceId.Pump + SourceId("import-carelink") + SourceId.Dexcom

    /** Two better readings this close leave no gap between them: a 5-minute sensor's, and some slack (dedup.json `gap_s`). */
    val GAP: Duration = durationOfSeconds(330)

    /** How far around a batch the stored readings matter to [plan]. */
    val REACH: Duration = GAP

    /** Highest first (dedup.json `rank`). */
    enum class Rank { Sensor, PhoneApp, Network, Online, OnlineHistory, Sukrara, Imported }

    private val RANKS: Map<String, Rank> =
        buildMap {
            for (s in SourceKind.Sensor.readings) put(s.id, Rank.Sensor)
            put(SourceId.Juggluco.id, Rank.PhoneApp)
            // MiniMed Mobile's notification ranks above CareLink, which only fills its gaps (docs/51 D2)
            put(SourceId.MiniMed.id, Rank.PhoneApp)
            put(SourceId.DexcomApp.id, Rank.PhoneApp)
            // the Mac's Juggluco on the network: never stored here, ranked as the contract says
            put("juggluco-lan", Rank.Network)
            for (s in SourceId.Online) put(s.id, Rank.Online)
            // an online source's graph points only fill gaps between its live readings
            put(SourceId.LibreLinkUpGraph.id, Rank.OnlineHistory)
            for (s in SourceId.Relayed) put(s.id, Rank.Sukrara)
            for (s in SourceId.Imported) put(s.id, Rank.Imported)
        }

    /** [source]'s rank; an id no source declares (a debug build's made-up source) ranks as a sensor. */
    fun of(source: SourceId): Rank = RANKS[source.id] ?: Rank.Sensor

    /** What a store does with a batch: the readings to write and the stored ones to remove. */
    data class Plan(
        val upsert: List<Reading>,
        val remove: List<Reading>,
    )

    /** [a] and [b] are one measurement: see the rule. */
    fun same(
        a: Reading,
        b: Reading,
    ): Boolean {
        val apart = abs(a.t.toEpochMilli() - b.t.toEpochMilli())
        if (a.source in FIVE_MINUTES && b.source in FIVE_MINUTES) return apart <= SLOT.toMillis() && abs(a.mgdl - b.mgdl) <= SAME_MGDL
        return a.source != b.source && apart <= WINDOW.toMillis()
    }

    /**
     * The plan for [incoming] against [stored] (every stored reading within [REACH] of the batch, any source), batch
     * in time order: what to write ([Plan.upsert]) and which stored readings it replaces ([Plan.remove]). A stored
     * reading at or before [fence] is kept whatever comes: an incoming one of the same measurement is dropped.
     */
    fun plan(
        stored: List<Reading>,
        incoming: List<Reading>,
        fence: Instant? = null,
    ): Plan {
        val pool = TreeMap<Long, ArrayList<Reading>>()
        for (r in stored) pool.getOrPut(r.t.toEpochMilli()) { ArrayList(1) } += r
        val written = identitySet<Reading>()
        val removed = ArrayList<Reading>()

        fun around(
            t: Long,
            reach: Duration,
        ) = pool.between(t - reach.toMillis(), t + reach.toMillis()).values.flatten()

        fun drop(r: Reading) {
            pool[r.t.toEpochMilli()]?.let { at ->
                at.remove(r)
                if (at.isEmpty()) pool.remove(r.t.toEpochMilli())
            }
            if (!written.remove(r)) removed += r
        }

        /** Between two better readings at most [GAP] apart. */
        fun fillsNothing(r: Reading): Boolean {
            val better = around(r.t.toEpochMilli(), GAP).filter { of(it.source) < of(r.source) }.map { it.t.toEpochMilli() }
            val t = r.t.toEpochMilli()
            val before = better.filter { it <= t }.maxOrNull() ?: return false
            val after = better.filter { it >= t }.minOrNull() ?: return false
            return after - before <= GAP.toMillis()
        }

        /** A better reading has [r]'s measurement. */
        fun copies(r: Reading) = around(r.t.toEpochMilli(), SLOT).any { of(it.source) < of(r.source) && same(it, r) }

        /** Stored before this batch (not written by it) at or before [fence]. */
        fun kept(r: Reading) = fence != null && !r.t.isAfter(fence) && r !in written
        for (r in incoming.sortedWith(compareBy({ it.t }, { of(it.source) }, { it.source.id }))) {
            val t = r.t.toEpochMilli()
            val around = around(t, SLOT)
            val own = around.filter { it.source == r.source && it.t == r.t }
            val near = around.filter { same(it, r) && (it.source != r.source || it.t != r.t) }
            if (copies(r) || fillsNothing(r)) {
                // sent again, and a copy of a better one: the stored one shouldn't be there either
                own.filterNot(::kept).forEach(::drop)
                // nor a copy its source sent at another time: what wouldn't be stored today
                around.filter { it.source == r.source && it.t != r.t && !kept(it) && (copies(it) || fillsNothing(it)) }.forEach(::drop)
                continue
            }
            // its own re-send replaces it whatever equal is near
            val equals = near.filter { of(it.source) == of(r.source) }
            val corrects = of(r.source) == Rank.Sukrara && equals.any { it.t == r.t && it.mgdl != r.mgdl }
            if (own.isEmpty() && equals.isNotEmpty() && !corrects) continue
            // a kept reading behind the fence: this one is the same measurement (or its re-send) and never replaces it
            if ((near + own).any(::kept)) continue
            near.filter { of(it.source) > of(r.source) }.forEach(::drop)
            if (corrects) equals.filter { it.t == r.t }.forEach(::drop)
            for (o in own) {
                pool[t]?.remove(o)
                written.remove(o)
            }
            pool.getOrPut(t) { ArrayList(1) } += r
            written += r
            // what filled a gap this one closes
            around(t, GAP).filter { of(it.source) > of(r.source) && !kept(it) && fillsNothing(it) }.forEach(::drop)
        }
        return Plan(written.sortedWith(compareBy({ it.t }, { it.source.id })), removed)
    }
}
