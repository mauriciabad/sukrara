// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.pen

import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.pen.engine.PdDose
import app.mauri.sukrara.pen.engine.PenEngine
import app.mauri.sukrara.pen.engine.PenEntry
import app.mauri.sukrara.pen.engine.Question

/**
 * What a pen read's full-screen moment shows ([PenMomentScreen]), decided from the read ([PenReadState]) and its card
 * words ([PenCardText.card]) without any UI (`PenMomentTest`).
 *
 * **The big number is one injection, never a sum of injections** (the engine's own rule: `PenEngine.clusters`, doses
 * each within `PenRules.cluster` of the one before are one session = one entry): it is the newest entry the read
 * logged ([big]). When that entry holds several injected doses (a top-up) they are its [doses], one number with its
 * *2 doses · one injection* block; priming is never in it ([primed]). Every other entry of the read is an [earlier]
 * injection, its own row, never added.
 */
data class PenMoment(
    val stage: Stage,
    val card: PenCard,
    /** The newest injection the read logged: its units are the big number. */
    val big: PenEntry? = null,
    /** How many injections the read logged (*Latest of 2 injections logged* above the number when more than one). */
    val injections: Int = 0,
    /** [big]'s injected doses when there are several (one injection), oldest first; empty for a single dose. */
    val doses: List<Dose> = emptyList(),
    /** Units primed before [big] (never counted in it); null = none. */
    val primed: Double? = null,
    /** The hand-typed treatment [big] replaced (merged), and whether a follower had typed it. */
    val replaced: PenEntry? = null,
    /** The read's other injections, newest first: rows of their own, never in the big number. */
    val earlier: List<PenEntry> = emptyList(),
    /** The question the read asks, as rows (its doses, or the pen's injection and the typed treatments). */
    val question: Question? = null,
    val rows: List<Row> = emptyList(),
    /** The buttons that answer something (the question's, *Turn on* / *No*, *Review*, *Check it*): no countdown. */
    val answers: List<PenAction> = emptyList(),
    /** *Undo* the read (only until the next pen change). */
    val undo: Boolean = false,
    /** *Nothing new*: the pen's last injection, as a row. */
    val last: PenEntry? = null,
    /** The card's lines this screen shows as text (failures, *Only priming so far*, a new pen…); the rest are rows. */
    val lines: List<String> = emptyList(),
) {
    /** Reading (the ring), a logged dose (the big number), a question to answer, or a message (everything else). */
    enum class Stage { Reading, Dose, Question, Message }

    /** One dose of [big]'s injection: [new] = it arrived with this read (a top-up since the last read). */
    data class Dose(
        val t: Long,
        val a: Double,
        val new: Boolean,
    )

    /** A dose row: its kind's mark, amount, what it is, and when. */
    data class Row(
        val kind: String,
        val a: Double,
        val label: Label,
        val t: Long,
    )

    enum class Label { Earlier, Last, SmallPriming, Injected, FromPen, Typed }

    /** What an exit does with *Also took*. */
    enum class Leave { Save, Close }

    /** It asks something: it stays until answered, *Decide later* or *Close* (never a countdown). */
    val asks: Boolean get() = answers.isNotEmpty()

    /** The doses question asks for each dose, the same-injection question for the injection and the typed ones. */
    val isQuestion: Boolean get() = question != null

    /** The pen is what the middle of the screen shows: while it is read, and where no check or error mark stands. */
    val showsPen: Boolean
        get() = stage == Stage.Reading || (stage != Stage.Dose && card.glyph == PenCard.Glyph.Pen)

    /** The pen's insulin (the fields offer the other two kinds). */
    val penKind: String get() = big?.k ?: "rapid"

    companion object {
        /** The answers a moment offers; *Undo* is its own button. */
        private fun answers(card: PenCard) = card.actions.filter { it != PenAction.Undo && it != PenAction.AddTreatment }

        fun of(
            st: PenReadState,
            card: PenCard,
            text: PenCardText,
            canUndo: Boolean,
        ): PenMoment {
            if (st.stage == PenReadState.Stage.Reading) return PenMoment(Stage.Reading, card, lines = card.lines)
            val answers = answers(card)
            val l = st.ledger
            val q =
                if (st.stage == PenReadState.Stage.Done && !st.undone) {
                    st.report
                        ?.asked
                        ?.firstNotNullOfOrNull { id -> l.questions.firstOrNull { it.id == id && it.answer == null } }
                } else {
                    null
                }
            val rows = q?.let { questionRows(it, st) }.orEmpty()
            val askLine = q?.let { text.questionLine(it, l, st.log) }
            val undo = PenAction.Undo in card.actions && canUndo && !st.undone
            val logged = st.entries.filter { !it.del }
            if (st.stage == PenReadState.Stage.Done && !st.undone && logged.isNotEmpty()) {
                val big = logged.maxBy { it.t }
                val before = st.undo?.before?.get(big.id)
                val injected = big.pd.orEmpty().filter { !it.p }
                val old =
                    before
                        ?.pd
                        .orEmpty()
                        .filter { !it.p }
                        .toSet()
                val doses =
                    if (injected.size >
                        1
                    ) {
                        injected.sortedBy { it.t }.map { Dose(it.t, it.a, before != null && it !in old) }
                    } else {
                        emptyList()
                    }
                val primed =
                    big.pr?.takeIf { it > 0 } ?: big.pd
                        .orEmpty()
                        .filter(PdDose::p)
                        .sumOf { it.a }
                        .takeIf { it > 0 }
                val r = st.report
                val replaced =
                    st.serial
                        ?.let { l.pens[it] }
                        ?.replaced
                        ?.get(big.id)
                        ?.takeIf { r != null && big.id in r.merged }
                return PenMoment(
                    Stage.Dose,
                    card,
                    big = big,
                    injections = logged.size,
                    doses = doses,
                    primed = primed?.let(PenEngine::r1),
                    replaced = replaced,
                    earlier = logged.filter { it.id != big.id }.sortedByDescending { it.t },
                    question = q,
                    rows = rows,
                    answers = answers,
                    undo = undo,
                )
            }
            if (q != null) {
                return PenMoment(
                    Stage.Question,
                    card,
                    question = q,
                    rows = rows,
                    answers = answers,
                    lines = card.lines.filter { it != askLine },
                )
            }
            // *Nothing new* names the pen's last injection as a row, not a line
            return PenMoment(
                Stage.Message,
                card,
                answers = answers,
                last = card.last,
                lines = if (card.last != null) emptyList() else card.lines,
            )
        }

        /** A question's rows: each dose (*Small: priming?* / *Injected?*), or the pen's injection and the typed ones. */
        private fun questionRows(
            q: Question,
            st: PenReadState,
        ): List<Row> {
            val pen = st.ledger.pens[q.serial]
            val kind = pen?.kind ?: "rapid"
            val doses = q.keys.mapNotNull { pen?.doses?.get(it) }
            if (q.type == PenEngine.DOSES) {
                return doses.sortedBy { it.t }.map { Row(kind, it.a, if (it.p) Label.SmallPriming else Label.Injected, it.t) }
            }
            val inj = doses.filter { !it.p }.ifEmpty { doses }
            val fromPen = inj.minOfOrNull { it.t }?.let { Row(kind, PenEngine.r1(inj.sumOf { d -> d.a }), Label.FromPen, it) }
            val typed =
                q.cands
                    .mapNotNull { id -> st.log.firstOrNull { it.id == id && !it.del } }
                    .map { Row(it.k, it.a, Label.Typed, it.t) }
            return listOfNotNull(fromPen) + typed
        }

        /**
         * *Also took*: the other two of Add treatment's three amounts (rapid, long, carbs; the pen's own kind left out),
         * in THE kinds' order [order] ([app.mauri.sukrara.core.model.KindOrder]: after a rapid pen long-acting first,
         * carbs first while low).
         */
        fun fields(
            penKind: String,
            order: List<TreatmentKind>,
        ): List<TreatmentKind> {
            val own = if (penKind == "long") TreatmentKind.LongInsulin else TreatmentKind.RapidInsulin
            return order.filter { it != own && it != TreatmentKind.Note }
        }

        /** A plain result's time on screen before it closes by itself (A2: the countdown on *Done*). */
        const val CLOSE_MS = 8_000L

        /**
         * When the moment closes by itself (ms from its last touch), or null = it stays until *Done* or Back: while
         * reading, when it asks something, while anything is typed or a field is focused (nothing typed is ever closed
         * away by a timer), or under TalkBack ([touchExploration]). Longer with Android's accessibility timeout
         * ([recommended]).
         */
        fun closeAfter(
            m: PenMoment,
            typing: Boolean,
            touchExploration: Boolean,
            recommended: (Long) -> Long = { it },
        ): Long? {
            if (m.stage == Stage.Reading || m.asks || typing || touchExploration) return null
            return maxOf(CLOSE_MS, recommended(CLOSE_MS))
        }

        /**
         * What leaving does with what was [typed]: it is saved (never lost), also by Back or Home. Once the read was [undone] only its own
         * button *Save* does ([bySave]): whoever undoes a dose and leaves takes all of it back, and carbs that nobody ate would quiet
         * the lows (#234).
         */
        fun leave(
            typed: Boolean,
            undone: Boolean = false,
            bySave: Boolean = false,
        ): Leave = if (typed && (bySave || !undone)) Leave.Save else Leave.Close
    }
}
