// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.pump

import app.mauri.sukrara.core.platform.ZoneId
import app.mauri.sukrara.core.platform.systemZone
import kotlinx.coroutines.flow.StateFlow

/**
 * THE pump hub's rules (contracts/pump/README.md "The hub"; cases/hub.json; the Mac's PumpHub the same): what each
 * attached source said ([PumpFeed]), which one is read ([PumpPick]), how fresh it is ([PumpFresh]) and what the
 * renderer reads ([PumpState], [PumpNow]). `:monitor`'s `PumpHubImpl` runs them on flows.
 */
interface PumpHub {
    val state: StateFlow<PumpState>

    /** Feeds the hub from [source] until the caller is cancelled; then it leaves the hub (its stored rows stay). */
    suspend fun attach(source: PumpSource)
}

/** Pump freshness, by the source's own cadence and delay: struck apart from glucose (its own time). */
object PumpFresh {
    /** Never old before 5 min (glucose's floor). */
    const val FLOOR_S = 300L

    /** A status on time never turns old before the next arrives (glucose's margin, contracts/graph/freshness). */
    const val MARGIN_S = 60L

    /** Lost from 1 h (Nightscout's urgent "Last Clock"), or twice the old step for a slow source. */
    const val LOST_S = 3600L

    fun staleAfterS(
        everyS: Long,
        delayS: Long,
    ): Long = maxOf(FLOOR_S, everyS + delayS + MARGIN_S)

    fun lostAfterS(staleS: Long): Long = maxOf(LOST_S, 2 * staleS)

    /** The link of a status last heard at [t]: fresh, old from [staleAfterS], lost from [lostAfterS]. */
    fun link(
        now: Long,
        t: Long,
        info: PumpSourceInfo,
    ): PumpLink {
        val stale = staleAfterS(info.everyS, info.delayS)
        val age = now - t
        return when {
            age >= lostAfterS(stale) -> PumpLink.Lost
            age >= stale -> PumpLink.Old
            else -> PumpLink.Fresh
        }
    }
}

/** Everything one source said, kept for [PumpFeed.KEEP_S], only what its [PumpCaps] can say. */
data class PumpFeed(
    val info: PumpSourceInfo,
    val status: PumpStatus? = null,
    val iob: List<IobPoint> = emptyList(),
    val doses: List<AutoDose> = emptyList(),
    val intervals: List<DeliveryInterval> = emptyList(),
    val modes: List<PumpMode> = emptyList(),
    val parts: List<PumpPart> = emptyList(),
    val alarms: List<PumpAlarm> = emptyList(),
    val maxBasal: Double? = null,
    val boluses: List<PumpBolusDetail> = emptyList(),
) {
    /** [u] merged in (its keys replace, [PumpUpdate.covers] clears its span first), older than [KEEP_S] dropped. */
    fun apply(
        u: PumpUpdate,
        now: Long,
    ): PumpFeed = merge(accept(u)).window(now)

    /**
     * [u] as this source can say it ([PumpCaps]): what the hub merges and the stores keep (contracts/pump/README.md
     * "The stores"). Accepting an accepted update changes nothing.
     */
    fun accept(u: PumpUpdate): PumpUpdate {
        val caps = info.caps
        // two doses of one kind at one time in a batch are one (a source without the split: basal and bolus add up)
        val doses =
            u.doses
                .mapNotNull(::dose)
                .groupBy { it.t to it.bolus }
                .map { (k, ds) -> AutoDose(k.first, ds.sumOf { it.units }, k.second) }
        return u.copy(
            status = u.status?.let(::status),
            iob = if (caps.sendsIob) u.iob.map { it.copy(units = minus(it.units)) } else emptyList(),
            doses = doses,
            intervals = u.intervals.map(::interval),
            maxBasal = if (caps.sendsMax) u.maxBasal else null,
        )
    }

    /**
     * Accepted [u] merged in with no age limit (the stores keep everything, as readings): its keys replace, its
     * [PumpUpdate.covers] clears the span's doses, intervals and bolus details it lacks first ([PumpSpan]); an imported
     * history's, everything there: a report lists all of it, so importing again never leaves a row an earlier import
     * placed at another time.
     */
    fun merge(u: PumpUpdate): PumpFeed {
        val cover = u.covers

        fun out(t: Long) = cover == null || t < cover.from || t > cover.to

        fun said(t: Long) = info.rank != PumpRank.Imported || out(t)
        return copy(
            status = u.status ?: status,
            iob = merge(iob.filter { said(it.t) }, u.iob, { it.t }, { it.t }),
            doses = merge(doses.filter { out(it.t) }, u.doses, { it.t to it.bolus }, { it.t }),
            intervals = merge(intervals.filter { out(it.start) }, u.intervals, { it.start }, { it.start }),
            modes = merge(modes.filter { said(it.start) }, u.modes, { it.id }, { it.start }),
            parts = merge(parts.filter { said(it.start) }, u.parts, { it.kind to it.start }, { it.start }),
            alarms = merge(alarms.filter { said(it.t) }, u.alarms, { it.kind to it.t }, { it.t }),
            maxBasal = if (info.caps.sendsMax) u.maxBasal ?: maxBasal else null,
            boluses = merge(boluses.filter { out(it.t) }, u.boluses, { it.record }, { it.t }),
        )
    }

    /**
     * What the hub keeps at [now]: [KEEP_S] of rows, intervals, modes and alarms still running or ending inside it, each
     * part kind's newest session.
     */
    fun window(now: Long): PumpFeed {
        val from = now - KEEP_S
        return copy(
            iob = iob.filter { it.t >= from },
            doses = doses.filter { it.t >= from },
            intervals = intervals.filter { (it.end ?: now) >= from },
            modes = modes.filter { (it.end ?: now) >= from },
            parts = keepParts(parts, from),
            alarms = alarms.filter { (it.cleared ?: now) >= from },
            boluses = boluses.filter { it.t >= from },
        )
    }

    /** This feed as one update: the stores' replay, which [apply] turns back into the same feed. */
    fun toUpdate(): PumpUpdate = PumpUpdate(status, iob, doses, intervals, modes, parts, alarms, maxBasal, boluses = boluses)

    /** No minus unless the source sends one. */
    private fun minus(units: Double) = if (info.caps.sendsMinus) units else maxOf(0.0, units)

    private fun status(s: PumpStatus): PumpStatus {
        val caps = info.caps
        val live = setOf(BolusPhase.Starting, BolusPhase.Delivering, BolusPhase.Extended)
        return s.copy(
            delivery = if (caps.liveRate) s.delivery else s.delivery?.copy(rate = null),
            iob = if (caps.sendsIob) s.iob?.let { it.copy(units = minus(it.units)) } else null,
            bolus = s.bolus?.takeIf { caps.liveBolus || it.phase !in live },
        )
    }

    /** A rate source's auto basal is in its rates, never also in slots; without the split every dose is basal. */
    private fun dose(d: AutoDose): AutoDose? {
        val bolus = d.bolus && info.caps.separatesAutoBoluses
        if (info.caps.liveRate && !bolus) return null
        return if (bolus == d.bolus) d else d.copy(bolus = bolus)
    }

    /** A dose-only source's intervals say the kind only: its insulin is in the slots. */
    private fun interval(i: DeliveryInterval) = if (info.caps.liveRate) i else i.copy(rate = null, percent = null, units = null)

    companion object {
        /** 15 days: her typical peak looks 14 days back ([PumpPeak.LOOKBACK_DAYS]), her usual 7. */
        const val KEEP_S = 15 * 86_400L

        private fun <T, K> merge(
            old: List<T>,
            new: List<T>,
            key: (T) -> K,
            time: (T) -> Long,
        ): List<T> {
            if (new.isEmpty()) return old
            val m = LinkedHashMap<K, T>()
            for (x in old) m[key(x)] = x
            for (x in new) m[key(x)] = x
            return m.values.sortedBy(time)
        }

        /** Each kind's newest session always stays (a 7-day set started long ago still counts its days). */
        private fun keepParts(
            parts: List<PumpPart>,
            from: Long,
        ): List<PumpPart> {
            val newest =
                parts
                    .groupBy { it.kind }
                    .values
                    .map { ps -> ps.maxBy { it.start } }
                    .toSet()
            return parts.filter { it.start >= from || it in newest }
        }
    }
}

/**
 * Which source the hub reads: the highest-ranked fresh one; with none fresh, the one heard last. An imported history
 * ([PumpRank.Imported]) is never read on its own: it fills the time before the read source's data ([PumpHistory]).
 */
object PumpPick {
    fun pick(
        now: Long,
        all: List<PumpFeed>,
    ): PumpFeed? {
        val feeds = all.filter { it.info.rank != PumpRank.Imported }
        val heard = feeds.filter { it.status != null }
        val fresh = heard.filter { PumpFresh.link(now, it.status!!.t, it.info) == PumpLink.Fresh }
        if (fresh.isNotEmpty()) return fresh.minWith(compareBy<PumpFeed> { it.info.rank.ordinal }.thenByDescending { it.status!!.t })
        if (heard.isNotEmpty()) return heard.minWith(compareByDescending<PumpFeed> { it.status!!.t }.thenBy { it.info.rank.ordinal })
        return feeds.minByOrNull { it.info.rank.ordinal }
    }
}

/**
 * An imported pump history (Import history's Tidepool, rank [PumpRank.Imported]) under the source the hub reads
 * (contracts/pump/README.md "Imported history"; cases/hub.json `history`): its rows from before the read source's first
 * insulin row ([cut]: active insulin, automatic doses, delivery intervals, bolus details) fill that time, an interval
 * crossing it ends there. After it only the read source speaks, so nothing counts twice; a read source with no insulin
 * rows yet takes the whole history.
 */
object PumpHistory {
    /** Where the read source's own insulin data starts; null = it has none. */
    fun cut(f: PumpFeed): Long? =
        listOfNotNull(
            f.iob.minOfOrNull { it.t },
            f.doses.minOfOrNull { it.t },
            f.intervals.minOfOrNull { it.start },
            f.boluses.minOfOrNull { it.t },
        ).minOrNull()

    /** Where [f]'s insulin data ends: its newest insulin row; null = it has none. */
    private fun reach(f: PumpFeed): Long? =
        listOfNotNull(
            f.iob.maxOfOrNull { it.t },
            f.doses.maxOfOrNull { it.t },
            f.intervals.maxOfOrNull { it.start },
            f.boluses.maxOfOrNull { it.t },
        ).maxOrNull()

    /**
     * [read] with [imported] histories' rows before its [cut] under it, every series oldest first. Two histories of one
     * pump (Tidepool's and Tandem Source's) never both speak for a moment: the one reaching later goes first, each next
     * one only before what is already there.
     */
    fun under(
        read: PumpFeed,
        imported: List<PumpFeed>,
    ): PumpFeed =
        imported
            .sortedWith(compareByDescending<PumpFeed> { reach(it) ?: Long.MIN_VALUE }.thenBy { it.info.id })
            .fold(read) { f, h -> layer(f, h) }

    /** [read] with [h]'s rows before its [cut] under it, an interval or mode crossing the cut ending there. */
    private fun layer(
        read: PumpFeed,
        h: PumpFeed,
    ): PumpFeed {
        val cut = cut(read) ?: Long.MAX_VALUE

        fun ends(end: Long?) = end?.let { minOf(it, cut) } ?: cut
        return read.copy(
            iob = (h.iob.filter { it.t < cut } + read.iob).sortedBy { it.t },
            doses = (h.doses.filter { it.t < cut } + read.doses).sortedBy { it.t },
            intervals =
                (
                    h.intervals.filter { it.start < cut }.map { if (it.end != null && it.end <= cut) it else it.copy(end = ends(it.end)) } +
                        read.intervals
                ).sortedBy { it.start },
            modes =
                (
                    h.modes.filter { it.start < cut }.map { if (it.end != null && it.end <= cut) it else it.copy(end = ends(it.end)) } +
                        read.modes
                ).sortedBy { it.start },
            parts = (h.parts.filter { it.start < cut } + read.parts).sortedBy { it.start },
            alarms = (h.alarms.filter { it.t < cut } + read.alarms).sortedBy { it.t },
            boluses = (h.boluses.filter { it.t < cut } + read.boluses).sortedBy { it.t },
        )
    }
}

/**
 * One pump read by two sources (contracts/pump/README.md "One pump, two sources"; cases/hub.json `kin`): AAPS's broadcast
 * on this phone and the Nightscout site it uploads to ([PumpSourceInfo.system]). The hub reads one of them ([PumpPick]);
 * its kin only fills what the read one doesn't say, so nothing counts twice: the kin's rows from before the read source's
 * first insulin row ([PumpHistory.cut]: the history it has had no time to gather), a series the read source has no row
 * of at all (AAPS's broadcast sends no automatic dose, mode or part) whole, and its status's empty parts.
 */
object PumpKin {
    fun same(
        a: PumpFeed,
        b: PumpFeed,
    ): Boolean = a.info.system != null && a.info.system == b.info.system

    /** [read] with its [kin]'s rows and status parts where it says none. */
    fun with(
        read: PumpFeed,
        kin: List<PumpFeed>,
    ): PumpFeed {
        if (kin.isEmpty()) return read
        val cut = PumpHistory.cut(read) ?: Long.MAX_VALUE

        fun <T> fill(
            own: List<T>,
            all: (PumpFeed) -> List<T>,
            t: (T) -> Long,
        ): List<T> {
            val theirs = kin.flatMap(all)
            return if (own.isEmpty()) theirs.sortedBy(t) else (theirs.filter { t(it) < cut } + own).sortedBy(t)
        }

        fun ends(end: Long?) = end?.let { minOf(it, cut) } ?: cut
        val intervals =
            if (read.intervals.isEmpty()) {
                kin.flatMap { it.intervals }.sortedBy { it.start }
            } else {
                (
                    kin.flatMap { it.intervals }.filter { it.start < cut }.map {
                        if (it.end != null &&
                            it.end <= cut
                        ) {
                            it
                        } else {
                            it.copy(end = ends(it.end))
                        }
                    } +
                        read.intervals
                ).sortedBy { it.start }
            }
        val other = kin.mapNotNull { it.status }.maxByOrNull { it.t }
        return read.copy(
            status = read.status?.let { s -> other?.let { status(s, it) } ?: s },
            iob = fill(read.iob, { it.iob }, { it.t }),
            doses = fill(read.doses, { it.doses }, { it.t }),
            intervals = intervals,
            modes = fill(read.modes, { it.modes }, { it.start }),
            parts = fill(read.parts, { it.parts }, { it.start }),
            alarms = fill(read.alarms, { it.alarms }, { it.t }),
            maxBasal = read.maxBasal ?: kin.firstNotNullOfOrNull { it.maxBasal },
            boluses = fill(read.boluses, { it.boluses }, { it.t }),
        )
    }

    /** The read status, its empty parts from the kin's; the automation said last (a running mode beats no word). */
    private fun status(
        s: PumpStatus,
        k: PumpStatus,
    ): PumpStatus {
        val a = s.automation
        val b = k.automation
        val automation =
            when {
                a == null || a.state == Automation.Unknown -> b?.takeIf { it.state != Automation.Unknown } ?: a ?: b
                b == null || b.state == Automation.Unknown -> a
                else -> if (b.t > a.t) b else a
            }
        return s.copy(
            model = s.model ?: k.model,
            automation = automation,
            insulin = s.insulin ?: k.insulin,
            battery = s.battery ?: k.battery,
            controller = s.controller ?: k.controller,
            alarm = s.alarm ?: k.alarm,
        )
    }
}

/** The pump logic's settings (docs/54 A2). */
data class PumpParams(
    /** The rate's window, minutes. */
    val windowMin: Int = 30,
    /** Automatic boluses count in the rate and her usual. */
    val corrections: Boolean = true,
    /** The shape's scale, with the days her usual and her typical peak count. */
    val scale: PumpScale = PumpScale(),
    /** When a day starts, minutes after midnight (`alerts.night.to`). */
    val dayStartMin: Int = 420,
    val zone: ZoneId = systemZone(),
    /** Her set settings: the site badge's type and length ([PumpSets]). */
    val sets: SetConfig = SetConfig(),
)

/**
 * What the hub reads now: the chosen source and its data, every series oldest first. [slots] are [doses] grouped
 * ([PumpRate.slots]). [attached] lists every attached source id, best first.
 */
data class PumpState(
    val source: PumpSourceInfo? = null,
    val status: PumpStatus? = null,
    val iob: List<IobPoint> = emptyList(),
    val doses: List<AutoDose> = emptyList(),
    val slots: List<AutoSlot> = emptyList(),
    val intervals: List<DeliveryInterval> = emptyList(),
    val modes: List<PumpMode> = emptyList(),
    val parts: List<PumpPart> = emptyList(),
    val alarms: List<PumpAlarm> = emptyList(),
    val maxBasal: Double? = null,
    val attached: List<String> = emptyList(),
    /** The bolus details of the chosen source (its boluses' marks: delivered of programmed, extended, unconfirmed). */
    val boluses: List<PumpBolusDetail> = emptyList(),
    /**
     * Pump sources set up on this phone that aren't shown: not known to be the person's whose glucose shows
     * ([PumpPerson]). Ids only, never their data.
     */
    val withheld: List<String> = emptyList(),
) {
    /** The link now; null = nothing heard yet. */
    fun link(now: Long): PumpLink? {
        val s = source ?: return null
        return status?.let { PumpFresh.link(now, it.t, s) }
    }

    /** The A1 logic on this state at [now]; null = no source, or nothing heard yet. */
    fun now(
        now: Long,
        params: PumpParams = PumpParams(),
        treatment: PumpOverride? = null,
    ): PumpNow? {
        val src = source ?: return null
        val st = status ?: return null
        // a follower's source carries the wearer's (her week may be missing here: PROTOCOL-v2 "Pump")
        val usual = st.usual ?: PumpUsual.uh(now, slots, intervals, params.corrections, params.scale.used.tipDays)
        return PumpNow(
            link = PumpFresh.link(now, st.t, src),
            ageS = now - st.t,
            rate = rate(now, st, src, params),
            usual = usual,
            full = params.scale.tip(usual),
            peak = st.peak ?: PumpPeak.typical(iob, now, params.dayStartMin, params.zone, params.scale.used.colourDays),
            overrides = PumpOverrides.active(now, st, modes, treatment),
            modes = modes.filter { it.start <= now && (it.end == null || it.end > now) },
            bolus = st.bolus,
            iob = st.iob,
            alarm = st.alarm?.takeIf { it.cleared == null },
        )
    }

    /**
     * [PumpRate.now] with the rate's window at the last contact: old data shows the last rate known (struck, with its
     * age), not a window emptied by the missing data; the flow stays at [now] (a pause runs out by the clock).
     */
    private fun rate(
        now: Long,
        st: PumpStatus,
        src: PumpSourceInfo,
        params: PumpParams,
    ): PumpRateNow {
        val flow = PumpRate.flow(now, st, modes, slots, intervals)
        if (flow != PumpFlow.Flowing) return PumpRateNow(0.0, flow)
        val at = minOf(now, st.t)
        return PumpRateNow(PumpRate.uh(at, st, slots, params.windowMin, params.corrections, src.bolusWindowMin, src.caps.liveRate), flow)
    }

    companion object {
        val None = PumpState()

        /**
         * [s] with the newest active insulin [f] knows: a point of the series newer than the status's own wins, with its
         * own time (MiniMed Mobile's notification says the number every 5 min, the rest comes from CareLink: #315). The
         * status's [PumpStatus.t] stays: the rate, the modes and the parts are as old as they are.
         */
        private fun newestIob(
            s: PumpStatus,
            f: PumpFeed,
        ): PumpStatus {
            val p = f.iob.lastOrNull() ?: return s
            val own = s.iob ?: return s
            return if (p.t > own.t) s.copy(iob = PumpIob(p.units, own.counts, p.t)) else s
        }

        /** The state of the feed [PumpPick] chooses at [now]. */
        fun of(
            now: Long,
            feeds: List<PumpFeed>,
        ): PumpState {
            val read = PumpPick.pick(now, feeds) ?: return None
            val order =
                feeds.sortedWith(compareBy<PumpFeed> { it !== read }.thenBy { it.info.rank.ordinal }).map { it.info.id }
            val kin = PumpKin.with(read, feeds.filter { it !== read && it.info.rank != PumpRank.Imported && PumpKin.same(it, read) })
            val f = PumpHistory.under(kin, feeds.filter { it.info.rank == PumpRank.Imported })
            return PumpState(
                f.info,
                f.status?.let { newestIob(it, f) },
                f.iob,
                f.doses,
                PumpRate.slots(f.doses),
                f.intervals,
                f.modes,
                f.parts,
                f.alarms,
                f.maxBasal,
                order,
                f.boluses,
            )
        }
    }
}

/** The A1 logic at one moment: what every pump surface draws (G milestones). */
data class PumpNow(
    val link: PumpLink,
    /** Seconds since the source's last contact. */
    val ageS: Long,
    val rate: PumpRateNow,
    /** Her usual, u/h; null = under a day of data. */
    val usual: Double?,
    /** *Full at*, u/h; null = no scale (the neutral form). */
    val full: Double?,
    /** Her typical peak, units (the fill's scale). */
    val peak: Double,
    val overrides: List<PumpOverride>,
    /** The modes running now, oldest first. */
    val modes: List<PumpMode>,
    val bolus: PumpBolus?,
    val iob: PumpIob?,
    /** The pump's alarm while not cleared. */
    val alarm: PumpAlarm?,
)
