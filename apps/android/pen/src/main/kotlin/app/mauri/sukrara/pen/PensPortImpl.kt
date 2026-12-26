// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.pen

import android.content.Context
import android.content.Intent
import android.provider.Settings
import app.mauri.sukrara.core.data.nfc.TagIntents
import app.mauri.sukrara.core.model.PenAnswer
import app.mauri.sukrara.core.model.PenEntryInfo
import app.mauri.sukrara.core.model.PenInfo
import app.mauri.sukrara.core.model.PenLook
import app.mauri.sukrara.core.model.PenNearEntry
import app.mauri.sukrara.core.model.PenQuestionInfo
import app.mauri.sukrara.core.model.PenReadUndo
import app.mauri.sukrara.core.model.PenSessionInfo
import app.mauri.sukrara.core.model.PenTaps
import app.mauri.sukrara.core.model.PensPort
import app.mauri.sukrara.designsystem.opensOneOf
import app.mauri.sukrara.pen.engine.PdDose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart

/** Settings' view of the pens ([PensPort]) over the pen runtime; nothing here decides about doses. */
class PensPortImpl(
    private val context: Context,
    private val module: PensModule,
) : PensPort {
    private val pensRt get() = module.pens

    // the ledger loaded first: a page reopened after the app was killed must not see "no pens" and close
    override val pens: Flow<List<PenInfo>> =
        pensRt.ledger.onStart { pensRt.load() }.map { l ->
            val entries = if (l.pens.values.any { it.returning }) module.penEntries() else emptyList()
            l.pens.values
                .sortedBy { it.first }
                .map { penInfo(it.serial, l, entries, pensRt.heldForCheck(it.serial)) }
        }

    override val questions: Flow<List<PenQuestionInfo>> =
        kotlinx.coroutines.flow
            .combine(pensRt.ledger.onStart { pensRt.load() }, module.logChanges) { l, _ -> l }
            .map { l ->
                val open = l.open().sortedBy { it.at }
                if (open.isEmpty()) return@map emptyList()
                val log = module.penEntries()
                open.mapNotNull { q -> questionInfo(q, l, log) }
            }

    override suspend fun answer(
        question: PenQuestionInfo,
        answer: PenAnswer,
    ): Boolean {
        val k = keysOf(question.id, question.keys) ?: return false
        val done =
            when (answer) {
                PenAnswer.Suggested -> pensRt.acceptSuggestion(question.id, k)
                PenAnswer.AllPriming -> pensRt.allPriming(question.id, k)
                is PenAnswer.Same -> pensRt.answerMatch(question.id, answer.entry, k)
            }
        module.syncNotices()
        return done
    }

    override fun sessions(serial: String): Flow<List<PenSessionInfo>> =
        kotlinx.coroutines.flow.combine(pensRt.ledger, module.logChanges) { l, _ -> l }.map { l ->
            val pen = l.pens[serial] ?: return@map emptyList()
            val (sessions, entries) = pensRt.history(serial)
            val byId = entries.associateBy { it.id }
            sessions.map { s -> sessionInfo(s, pen.doses, byId[s.entry], pen.replaced[s.entry]?.a, l) }
        }

    override suspend fun entry(id: String): PenEntryInfo? = entryInfo(id, pensRt.load(), module.penEntries())

    override suspend fun rename(
        serial: String,
        name: String,
    ) = pensRt.update(serial) { it.copy(name = name.trim().take(40)) }

    override suspend fun setKind(
        serial: String,
        kind: String,
    ) = pensRt.update(serial) { it.copy(kind = if (kind == "long") "long" else "rapid") }

    override suspend fun setLook(
        serial: String,
        look: PenLook,
    ) = pensRt.update(serial) { it.copy(look = look.id) }

    override suspend fun opened(serial: String) = pensRt.opened(serial)

    override suspend fun forget(serial: String) = pensRt.forget(serial)

    override suspend fun logDoses(
        serial: String,
        doses: Map<String, Boolean>,
    ) = pensRt.logDoses(serial, doses).also { if (it) module.syncNotices() }

    override suspend fun sessionEntry(
        serial: String,
        t: Long,
    ) = pensRt.sessionEntry(serial, t)?.let { PenNearEntry(it.id, it.a, it.t) }

    override suspend fun joinEntry(
        serial: String,
        doses: Map<String, Boolean>,
        id: String,
    ) = pensRt.joinEntry(serial, doses, id)

    override suspend fun match(
        serial: String,
        t: Long,
        units: Double,
    ) = pensRt.match(serial, t, units)?.let { PenNearEntry(it.id, it.a, it.t) }

    override suspend fun correct(
        shown: PenEntryInfo,
        primed: List<Boolean>,
    ): PenEntryInfo? {
        // the doses exactly as the sheet showed them: an entry a read changed meanwhile isn't touched
        val pd = shown.doses.map { PdDose(it.t, it.units, it.primed) }
        return pensRt.correct(shown.id, pd, primed)?.let { shown }
    }

    override suspend fun restore(was: PenEntryInfo) = pensRt.restoreLast(was.id)

    /** The question's keys in its own order when they are the doses the page showed; null = it changed. */
    private suspend fun keysOf(
        question: String,
        shown: List<String>,
    ): List<String>? =
        pensRt
            .load()
            .questions
            .firstOrNull { it.id == question }
            ?.keys
            ?.takeIf { it.toSet() == shown.toSet() }

    override suspend fun undoRead(serial: String): PenReadUndo =
        when (pensRt.undoBig(serial)) {
            BigUndo.Done -> PenReadUndo.Done.also { module.syncNotices() }
            BigUndo.Changed -> PenReadUndo.Changed
            BigUndo.Gone -> PenReadUndo.Gone
        }

    override suspend fun checkPassed(
        serial: String,
        readAt: Long,
    ): Boolean = pensRt.checkPassed(serial, readAt)

    override suspend fun checkFailed(serial: String) = pensRt.checkFailed(serial)

    override suspend fun checkAgain(serial: String) = pensRt.checkAgain(serial)

    override fun taps(): PenTaps = module.taps()

    override fun openTagSettings(): Boolean = TagIntents.openAllow(context)

    override fun openNfcSettings() {
        start(Intent(Settings.ACTION_NFC_SETTINGS))
    }

    override fun openNotifySettings() {
        start(module.notices.readChannelSettings())
    }

    private fun start(i: Intent): Boolean = context.opensOneOf(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
