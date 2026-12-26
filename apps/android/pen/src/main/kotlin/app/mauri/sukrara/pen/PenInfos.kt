// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.pen

import app.mauri.sukrara.core.model.PenCandidate
import app.mauri.sukrara.core.model.PenCatalog
import app.mauri.sukrara.core.model.PenCheck
import app.mauri.sukrara.core.model.PenDoseInfo
import app.mauri.sukrara.core.model.PenEntryInfo
import app.mauri.sukrara.core.model.PenHeldDose
import app.mauri.sukrara.core.model.PenInfo
import app.mauri.sukrara.core.model.PenQuestionInfo
import app.mauri.sukrara.core.model.PenReview
import app.mauri.sukrara.core.model.PenSessionInfo
import app.mauri.sukrara.core.model.PenSessionStatus
import app.mauri.sukrara.core.model.PenTypedBy
import app.mauri.sukrara.pen.engine.Ledger
import app.mauri.sukrara.pen.engine.PenEngine
import app.mauri.sukrara.pen.engine.PenEntry
import app.mauri.sukrara.pen.engine.Question
import app.mauri.sukrara.pen.engine.Seen
import app.mauri.sukrara.pen.engine.Session
import app.mauri.sukrara.pen.opennov.PenRead
import kotlin.math.abs

// The pens' record (Ledger) and the log as the screens of every app show them: nothing here decides about a dose.

/** A pen as the screens show it. [held]: the read of an untested one that waits for its display check. */
fun penInfo(
    serial: String,
    l: Ledger,
    entries: List<PenEntry>,
    held: PenRead?,
): PenInfo {
    val p = l.pens.getValue(serial)
    val profile = PenProfiles.byId(p.model) ?: PenProfiles.ECHO_PLUS
    val toCheck =
        held?.takeIf { !profile.verified && p.check == null }?.let { r ->
            r.doses.maxByOrNull { it.time }?.let { PenHeldDose(it.units, it.time, r.scanTime) }
        }
    return PenInfo(
        serial = serial,
        name = Pens.displayName(serial, l.pens),
        model = profile.name,
        kind = p.kind,
        since = p.since,
        first = p.first,
        lastScan = p.lastScan,
        older = p.older,
        returningSince =
            if (p.returning) {
                entries.filter { it.pen == serial }.flatMap { it.pd.orEmpty() }.maxOfOrNull { it.t }
            } else {
                null
            },
        untested = !profile.verified,
        check =
            when (p.check) {
                Pens.CHECK_OK -> PenCheck.Ok
                Pens.CHECK_FAILED -> PenCheck.Failed
                else -> PenCheck.None
            },
        opened = p.opened,
        held = toCheck,
        review =
            p.big?.let { b ->
                PenReview(b.at, b.since, b.entries.size, b.merged, b.undo.keys.toSet())
            },
        look = p.look?.let(PenCatalog::lookOf),
    )
}

/** A session of *Doses read* as the screens show it: [entry] = the treatment it became. */
fun sessionInfo(
    s: Session,
    doses: Map<String, Seen>,
    entry: PenEntry?,
    mergedFrom: Double?,
    l: Ledger,
) = PenSessionInfo(
    serial = s.serial,
    t = s.t,
    units = entry?.takeIf { !it.del }?.a ?: s.a,
    primed = s.pr,
    status = STATUS[s.status] ?: PenSessionStatus.NotLogged,
    entry = s.entry,
    question = s.question,
    sameQuestion = l.questions.firstOrNull { it.id == s.question }?.type == PenEngine.MATCH_Q,
    candidates =
        l.questions
            .firstOrNull { it.id == s.question }
            ?.cands
            ?.size ?: 0,
    mergedFrom = mergedFrom,
    incomplete = s.incomplete,
    doses =
        s.keys
            .mapNotNull { k ->
                doses[k]?.let { PenDoseInfo(k, it.t, it.a, k in s.primed, it.inc) }
            }.sortedBy { it.t },
)

/** The pen entry [id] of the log with its doses; null = none, or it is deleted. */
fun entryInfo(
    id: String,
    l: Ledger,
    log: List<PenEntry>,
): PenEntryInfo? {
    val e = log.firstOrNull { it.id == id && !it.del && it.pen != null && !it.pd.isNullOrEmpty() } ?: return null
    val pen = l.pens[e.pen]
    val inc = pen?.doses?.values.orEmpty()
    return PenEntryInfo(
        id = e.id,
        serial = e.pen!!,
        kind = e.k,
        units = e.a,
        primed = e.pr ?: 0.0,
        t = e.t,
        note = e.n,
        doses =
            e.pd!!.mapIndexed { i, d ->
                PenDoseInfo(
                    "$i",
                    d.t,
                    d.a,
                    d.p,
                    inc.any { it.t == d.t && PenEngine.tenths(it.a) == PenEngine.tenths(d.a) && it.inc },
                )
            },
        replaced = pen?.replaced?.get(e.id)?.let { it.a to it.t },
    )
}

/**
 * An open question as the screens show it: its doses (the suggestion's roles), what answering logs (the suggestion,
 * or the pen's injection a *Same injection?* asks about) and the live typed entries it may be, nearest first. Null when
 * its doses are gone from the ledger.
 */
fun questionInfo(
    q: Question,
    l: Ledger,
    log: List<PenEntry>,
): PenQuestionInfo? {
    val pen = l.pens[q.serial] ?: return null
    val seen = q.keys.mapNotNull { k -> pen.doses[k]?.let { k to it } }
    if (seen.isEmpty()) return null
    val inj = seen.filter { !it.second.p }
    val t = (inj.ifEmpty { seen }).minOf { it.second.t }
    val live = log.associateBy { it.id }
    return PenQuestionInfo(
        id = q.id,
        serial = q.serial,
        same = q.type == PenEngine.MATCH_Q,
        keys = q.keys,
        doses = seen.map { (k, d) -> PenDoseInfo(k, d.t, d.a, d.p, d.inc) }.sortedBy { it.t },
        units = PenEngine.r1(inj.sumOf { it.second.a }),
        t = t,
        candidates =
            q.cands
                .mapNotNull { id -> live[id]?.takeIf { !it.del } }
                .sortedBy { abs(it.t - t) }
                .map { PenCandidate(it.id, it.a, it.t, TYPED_BY[it.o] ?: PenTypedBy.Phone) },
        asked = q.at,
    )
}

private val TYPED_BY = mapOf("phone" to PenTypedBy.Phone, "mac" to PenTypedBy.Mac, "follower" to PenTypedBy.Follower)

private val STATUS =
    mapOf(
        Session.LOGGED to PenSessionStatus.Logged,
        Session.MERGED to PenSessionStatus.Merged,
        Session.CORRECTED to PenSessionStatus.Corrected,
        Session.PRIMING to PenSessionStatus.Priming,
        Session.WAITING to PenSessionStatus.Waiting,
        Session.REVIEW to PenSessionStatus.Review,
        Session.NOT_LOGGED to PenSessionStatus.NotLogged,
        Session.BEFORE to PenSessionStatus.Before,
        Session.IGNORED to PenSessionStatus.Ignored,
    )
