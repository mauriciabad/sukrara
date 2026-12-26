// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.apple

import app.mauri.sukrara.core.model.PenDoseInfo
import app.mauri.sukrara.core.model.PenQuestionInfo
import app.mauri.sukrara.pen.PenProfiles
import app.mauri.sukrara.pen.PenReadState
import app.mauri.sukrara.pen.Pens
import app.mauri.sukrara.pen.engine.Ledger
import app.mauri.sukrara.pen.engine.PenEngine
import app.mauri.sukrara.pen.engine.PenEntry
import app.mauri.sukrara.pen.engine.PenRules
import app.mauri.sukrara.pen.engine.Session
import app.mauri.sukrara.pen.entryInfo
import app.mauri.sukrara.pen.penInfo
import app.mauri.sukrara.pen.questionInfo
import app.mauri.sukrara.pen.sessionInfo
import kotlinx.serialization.Serializable

// What [PenBook] answers, for Swift (App/Model/PenFacts.swift reads the same names). Times are epoch s, kinds `rapid` / `long`.

/** One dose: [key] names it to [PenBook]; [isNew] = it came with this read, into an injection that was logged before. */
@Serializable
internal data class PenDoseNow(
    val key: String,
    val t: Long,
    val units: Double,
    val primed: Boolean = false,
    val isNew: Boolean = false,
    /** The pen marked it incomplete: it counts with the units the pen reports. */
    val incomplete: Boolean = false,
) {
    constructor(d: PenDoseInfo) : this(d.key, d.t, d.units, d.primed, incomplete = d.incomplete)
}

/** An entry that was typed by hand; [by]: `phone`, `mac` or `follower`. */
@Serializable
internal data class PenTypedNow(
    val id: String,
    val units: Double,
    val t: Long,
    val by: String = "phone",
) {
    constructor(e: PenEntry) : this(e.id, e.a, e.t, e.o)
}

/** One injection: never the sum of several. */
@Serializable
internal data class PenInjectionNow(
    val id: String,
    val kind: String,
    val units: Double,
    val t: Long,
    val primed: Double = 0.0,
    val doses: List<PenDoseNow> = emptyList(),
    val replaced: PenTypedNow? = null,
    /** It was in the log already, with these units. */
    val before: Double? = null,
)

@Serializable
internal data class PenQuestionNow(
    val id: String,
    val serial: String,
    val pen: String,
    val kind: String,
    /** *Same injection?*, else *Priming or injected?*. */
    val same: Boolean,
    val keys: List<String>,
    val doses: List<PenDoseNow>,
    val units: Double,
    val t: Long,
    val candidates: List<PenTypedNow> = emptyList(),
    val asked: Long = 0,
)

/** What a scan brought. */
@Serializable
internal data class PenReadNow(
    val end: String,
    val pen: PenNow? = null,
    /** The first time this iPhone reads it; [isKnown]: the log has injections of it already. */
    val isFirst: Boolean = false,
    val isKnown: Boolean = false,
    /** Doses from before it was read the first time: left out. */
    val older: Int = 0,
    /** A model nobody has tried: it is compared with its display first. */
    val needsCheck: Boolean = false,
    val notUsable: Boolean = false,
    /** Newest first: what this read brings into the log. */
    val injections: List<PenInjectionNow> = emptyList(),
    val questions: List<PenQuestionNow> = emptyList(),
    /** Small doses that an injection may still follow. */
    val waiting: List<PenDoseNow> = emptyList(),
    /** The pen's clock was set: these wait in its doses. */
    val clockChanged: Boolean = false,
    val held: List<PenDoseNow> = emptyList(),
    val offer: PenInjectionNow? = null,
    /** The newest one in the log when the read brought nothing. */
    val last: PenInjectionNow? = null,
    /** An injection of the read is older than three days: the oldest one's time. */
    val oldest: Long? = null,
) {
    companion object {
        const val READ = "read"
        const val LOST = "lost"
        const val BROKE_OFF = "brokeOff"
        const val NOT_A_PEN = "notAPen"
    }
}

@Serializable
internal data class PenNow(
    val serial: String,
    val name: String,
    val model: String,
    val kind: String,
    val since: Long,
    val lastScan: Long,
    val older: Int = 0,
    val untested: Boolean = false,
    /** Of an untested one: `none`, `ok` or `failed`. */
    val check: String = "none",
    /** Of one to be checked: the dose its display should show, and when it was read. */
    val shows: PenDoseNow? = null,
    val readAt: Long? = null,
    val look: String? = null,
    val review: PenReviewNow? = null,
)

/** The last read that logged an injection older than three days. */
@Serializable
internal data class PenReviewNow(
    val at: Long,
    val since: Long,
    val entries: Int,
    val keys: List<String>,
)

@Serializable
internal data class PensNow(
    val pens: List<PenNow>,
    val questions: List<PenQuestionNow>,
    /** Then small doses that wait will be asked about. */
    val wake: Long? = null,
)

@Serializable
internal data class PenSessionNow(
    val serial: String,
    val t: Long,
    val units: Double,
    val primed: Double,
    /** `Logged`, `Merged`, `Corrected`, `Priming`, `Waiting`, `Review`, `NotLogged`, `Before` or `Ignored`. */
    val status: String,
    val entry: String? = null,
    val question: String? = null,
    val mergedFrom: Double? = null,
    val doses: List<PenDoseNow> = emptyList(),
    /** Held back after the pen's clock changed: the logged injection they belong to. */
    val joins: PenTypedNow? = null,
)

/** A pen's entry of the log; [version] = its `u`. */
@Serializable
internal data class PenEntryNow(
    val id: String,
    val pen: String,
    val kind: String,
    val units: Double,
    val primed: Double,
    val t: Long,
    val note: String,
    val doses: List<PenDoseNow>,
    val version: Long,
    val replacedUnits: Double? = null,
    val replacedAt: Long? = null,
)

/** [was]: the record this began with; [versions]: the `u` of each changed entry then. Something else now = nothing is written. */
@Serializable
internal data class PenChanges(
    val was: String?,
    val ledger: String,
    val entries: List<PenEntry>,
    val versions: Map<String, Long>,
)

/** The pens' record and the log's insulin in those words. */
internal class PenFacts(
    private val ledger: Ledger,
    private val log: List<PenEntry>,
    private val rules: PenRules,
) {
    private val byId = log.associateBy { it.id }

    private fun pen(serial: String, read: app.mauri.sukrara.pen.opennov.PenRead? = null): PenNow? {
        if (serial !in ledger.pens) return null
        val p = penInfo(serial, ledger, log, read)
        return PenNow(
            serial = serial,
            name = p.name,
            model = p.model,
            kind = p.kind,
            since = p.since,
            lastScan = p.lastScan,
            older = p.older,
            untested = p.untested,
            check = p.check.name.lowercase(),
            shows = p.held?.let { PenDoseNow("", it.t, it.units) },
            readAt = p.held?.readAt,
            look = p.look?.id,
            review = p.review?.let { PenReviewNow(it.at, it.since, it.entries, it.keys.toList()) },
        )
    }

    private fun question(q: PenQuestionInfo) =
        PenQuestionNow(
            id = q.id,
            serial = q.serial,
            pen = Pens.displayName(q.serial, ledger.pens),
            kind = ledger.pens[q.serial]?.kind ?: "rapid",
            same = q.same,
            keys = q.keys,
            doses = q.doses.map(::PenDoseNow),
            units = q.units,
            t = q.t,
            candidates = q.candidates.map { PenTypedNow(it.id, it.units, it.t, it.by.name.lowercase()) },
            asked = q.asked,
        )

    private fun injection(e: PenEntry, before: PenEntry? = null): PenInjectionNow {
        val old = before?.takeIf { it.pen != null }?.pd.orEmpty().filter { !it.p }.toSet()
        return PenInjectionNow(
            id = e.id,
            kind = e.k,
            units = e.a,
            t = e.t,
            primed = e.pr ?: 0.0,
            doses =
                e.pd.orEmpty().mapIndexed { i, d ->
                    PenDoseNow("$i", d.t, d.a, d.p, isNew = old.isNotEmpty() && !d.p && d !in old)
                },
            replaced = e.pen?.let { ledger.pens[it] }?.replaced?.get(e.id)?.let(::PenTypedNow),
            before = before?.takeIf { it.pen != null && !it.del }?.a,
        )
    }

    /** [written]: the entries that the read, and what was answered in it, changed. */
    fun read(st: PenReadState, written: Set<String>): PenReadNow {
        val serial = st.serial ?: return PenReadNow(PenReadNow.BROKE_OFF)
        if (st.stage == PenReadState.Stage.Untested) {
            return PenReadNow(
                PenReadNow.READ,
                pen(serial, st.read),
                needsCheck = !st.notUsable,
                notUsable = st.notUsable,
            )
        }
        val r = st.report ?: return PenReadNow(PenReadNow.BROKE_OFF)
        val logged = written.mapNotNull(byId::get).filter { !it.del && it.pen == serial }.sortedByDescending { it.t }
        val seen = ledger.pens[serial]?.doses.orEmpty()

        fun waiting(role: String) =
            seen.entries
                .filter { it.value.role == role }
                .map { (k, d) -> PenDoseNow(k, d.t, d.a, primed = d.p, incomplete = d.inc) }
                .sortedBy { it.t }
        return PenReadNow(
            end = PenReadNow.READ,
            pen = pen(serial),
            isFirst = r.first,
            isKnown = r.returning,
            older = r.older,
            injections = logged.map { injection(it, st.undo?.before?.get(it.id)) },
            questions =
                ledger
                    .open()
                    .filter { it.serial == serial }
                    .sortedBy { it.at }
                    .mapNotNull { questionInfo(it, ledger, log) }
                    .map(::question),
            waiting = waiting(PenEngine.PENDING_ROLE),
            clockChanged = r.clockChanged,
            held = waiting(PenEngine.REVIEW),
            offer =
                r.offer?.let { o ->
                    PenInjectionNow(
                        id = "",
                        kind = ledger.pens[serial]?.kind ?: "rapid",
                        units = o.a,
                        t = o.t,
                        primed = o.pr,
                        doses = o.doses.mapNotNull { (k, p) -> seen[k]?.let { PenDoseNow(k, it.t, it.a, p) } }.sortedBy { it.t },
                        replaced = o.match?.let(byId::get)?.let(::PenTypedNow),
                    )
                },
            last = st.last?.let { injection(it) },
            oldest = r.bigSince,
        )
    }

    fun now() =
        PensNow(
            pens =
                ledger.pens.values
                    .sortedBy { it.first }
                    .mapNotNull { pen(it.serial) },
            questions =
                ledger
                    .open()
                    .sortedBy { it.at }
                    .mapNotNull { questionInfo(it, ledger, log) }
                    .map(::question),
            wake = PenEngine.nextWake(ledger, rules),
        )

    fun sessions(serial: String, sessions: List<Session>): List<PenSessionNow> {
        val pen = ledger.pens[serial] ?: return emptyList()
        val engine = PenEngine(rules)
        return sessions.map { s ->
            val i = sessionInfo(s, pen.doses, byId[s.entry], pen.replaced[s.entry]?.a, ledger)
            PenSessionNow(
                serial = serial,
                t = i.t,
                units = i.units,
                primed = i.primed,
                status = i.status.name,
                entry = i.entry,
                question = i.question,
                mergedFrom = i.mergedFrom,
                doses = i.doses.map(::PenDoseNow),
                joins = if (s.status == Session.REVIEW) engine.sessionEntry(log, serial, s.t)?.let(::PenTypedNow) else null,
            )
        }
    }

    fun entry(id: String): PenEntryNow? {
        val e = entryInfo(id, ledger, log) ?: return null
        return PenEntryNow(
            id = e.id,
            pen = if (e.serial in ledger.pens) Pens.displayName(e.serial, ledger.pens) else PenProfiles.ECHO_PLUS.name,
            kind = e.kind,
            units = e.units,
            primed = e.primed,
            t = e.t,
            note = e.note,
            doses = e.doses.map(::PenDoseNow),
            version = byId.getValue(id).u,
            replacedUnits = e.replaced?.first,
            replacedAt = e.replaced?.second,
        )
    }
}
