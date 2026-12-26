// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.apple

import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.PenLook
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.pen.BigUndo
import app.mauri.sukrara.pen.PenLog
import app.mauri.sukrara.pen.PenReadState
import app.mauri.sukrara.pen.PenReading
import app.mauri.sukrara.pen.PenRecords
import app.mauri.sukrara.pen.Pens
import app.mauri.sukrara.pen.engine.Offer
import app.mauri.sukrara.pen.engine.PdDose
import app.mauri.sukrara.pen.engine.PenEntry
import app.mauri.sukrara.pen.engine.PenRules
import app.mauri.sukrara.pen.opennov.Hex
import app.mauri.sukrara.pen.opennov.NotAPenException
import app.mauri.sukrara.pen.opennov.OpenNovReader
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.IOException
import java.time.Instant
import java.time.ZoneId

/** The pen held to the iPhone, as Core NFC reaches it. Asked from the thread that reads, which waits for it. */
interface PenWire {
    /** A command and the pen's answer with its two status bytes, in hex; null = it is gone. */
    fun send(command: String): String?

    /** What is held there is a pen. */
    fun answered()

    /** How much of its doses has come, 0 to 1. */
    fun came(share: Double)
}

/** This iPhone's clock, in ms since 1970. */
interface PenClock {
    fun ms(): Long
}

/** *Automatic detection* (contracts/settings `pens.*`), in the settings' own units: minutes, hours, units, percent. */
class PenLimits(
    val primeBelow: Double,
    val cluster: Int,
    val primeBefore: Int,
    val pending: Int,
    val match: Int,
    val matchUnits: Double,
    val matchShare: Int,
    val offer: Int,
) {
    internal fun rules() =
        PenRules(
            primeBelow = primeBelow,
            cluster = cluster * 60L,
            primeBefore = primeBefore * 60L,
            pending = pending * 60L,
            match = match * 60L,
            matchUnits = matchUnits,
            matchShare = matchShare / 100.0,
            offer = offer * 3600L,
        )
}

/**
 * Android's pens ([Pens]: the protocol, the rules, the pens' record) over the record and the insulin that Swift hands over.
 * **What a read or an answer changes stays in here**: on the iPhone nothing of a pen is in the log before the person said so,
 * and then [changes] holds all of it, for one write. A book that is dropped has changed nothing, and the pen keeps its doses.
 *
 * [kept]: the pens' record as it was stored, null before the first pen. [entries]: the log's insulin, deleted entries too, as
 * they travel (contracts/treatments SPEC §1), a JSON list. For one thread at a time; every answer is JSON (PenFacts.kt).
 */
class PenBook(
    kept: String?,
    entries: String,
    limits: PenLimits,
    private val clock: PenClock,
    private val note: (String) -> Unit,
) {
    private class Copy(
        var ledger: String?,
    ) : PenLog {
        val records = LinkedHashMap<String, TreatmentRecord>()

        /** What was written since it was handed over. */
        val written = LinkedHashSet<String>()

        override suspend fun ledger(): String? = ledger

        override suspend fun all(): List<TreatmentRecord> = records.values.toList()

        // whoever makes a book may write
        override fun canWrite(): Boolean = true

        override suspend fun commit(
            ledger: String,
            records: List<TreatmentRecord>,
        ) {
            this.ledger = ledger
            for (r in records) {
                val id = r.treatment.id
                if (this.records[id]?.let { it.treatment.modifiedAt >= r.treatment.modifiedAt } == true) continue
                this.records[id] = r
                written += id
            }
        }

        fun entries(): List<PenEntry> = records.values.map(PenRecords::entry)
    }

    private val handedOver = kept
    private val versions: Map<String, Long>
    private val copy = Copy(kept)
    private var offer: Offer? = null
    private var shown: PenReadState? = null
    private val rules = limits.rules()
    private val pens =
        Pens(
            log = copy,
            clock =
                object : Clock {
                    override fun now(): Instant = Instant.ofEpochMilli(clock.ms())

                    override val zone: ZoneId get() = ZoneId.systemDefault()
                },
            rules = { rules },
            // the hub asks only for one's own glucose, and on an iPhone every read is a scan the person has opened
            available = { true },
            reading = { PenReading.On },
            setReading = {},
            diagnostic = note,
        )

    init {
        val list = runCatching { JSON.decodeFromString<List<PenEntry>>(entries) }.getOrElse { emptyList() }
        for (e in list) copy.records[e.id] = PenRecords.record(e, null)
        versions = list.associate { it.id to it.u }
    }

    private fun facts() = PenFacts(runBlocking { pens.load() }, copy.entries(), rules)

    private fun done(what: suspend () -> Boolean): Boolean =
        runCatching { runBlocking { what() } }.onFailure { note("pens: ${it::class.simpleName}") }.getOrElse { false }

    // ------------------------------------------------------------ a read

    /** Reads the pen (`PenReadNow`). It blocks for as long as the pen talks; what broke off left nothing. */
    fun read(wire: PenWire): String {
        var gone = false
        var isPen = false
        val read =
            runCatching {
                OpenNovReader.read(
                    { command -> wire.send(Hex.of(command))?.let(Hex::bytes) ?: throw IOException("gone").also { gone = true } },
                    nowEpochS = clock.ms() / 1000,
                    stopBeforeFor = { serial -> runBlocking { pens.stopBefore(serial) } },
                    progress = { wire.came(it.toDouble()) },
                    onSelected = {
                        isPen = true
                        wire.answered()
                    },
                )
            }
        val error = read.exceptionOrNull()
        if (error != null) {
            val end =
                when {
                    !isPen && error is NotAPenException && !gone -> PenReadNow.NOT_A_PEN
                    isPen -> PenReadNow.BROKE_OFF
                    else -> PenReadNow.LOST
                }
            note("pen: $end (${error::class.simpleName})")
            return JSON.encodeToString(PenReadNow(end))
        }
        val state =
            runCatching { runBlocking { pens.onRead(read.getOrThrow()) } }
                .onFailure { note("pen: read, but not understood: ${it::class.simpleName}") }
                .getOrNull() ?: return JSON.encodeToString(PenReadNow(PenReadNow.BROKE_OFF))
        offer = state.report?.offer
        return show(state)
    }

    private fun show(state: PenReadState): String {
        shown = state
        return JSON.encodeToString(facts().read(state, copy.written))
    }

    /** What the read shows after something in it was answered. */
    fun again(): String = shown?.let(::show) ?: JSON.encodeToString(PenReadNow(PenReadNow.LOST))

    /** *It matches*: an untested pen's display shows the newest dose of the read made at [readAt], which now counts. */
    fun matches(serial: String, readAt: Long): String {
        if (done { pens.checkPassed(serial, readAt) }) {
            val state = pens.read.value
            offer = state?.report?.offer
            if (state != null) return show(state)
        }
        return again()
    }

    /** *It doesn't*: nothing of this pen is logged. */
    fun doesNotMatch(serial: String): Boolean = done { pens.checkFailed(serial).let { true } }

    /** The first read's one offer: the injection just before it. */
    fun takeOffer(): Boolean {
        val it = offer ?: return false
        val serial = shown?.serial ?: return false
        return done { pens.logDoses(serial, it.doses) }.also { ok -> if (ok) offer = null }
    }

    // ------------------------------------------------------------ questions

    /** *Priming or injected?*: [primed] of its [keys], as they were shown, were priming. */
    fun answer(question: String, keys: List<String>, primed: List<String>): Boolean =
        done { pens.answerDoses(question, primed.toSet(), keys) }

    /** *Same injection?*: [entry] is the typed one it is, null = another injection. */
    fun answer(question: String, keys: List<String>, entry: String?): Boolean = done { pens.answerMatch(question, entry, keys) }

    // ------------------------------------------------------------ the pens

    /** The pens and what they still ask (`PensNow`). Small doses whose wait is over are asked about from here on. */
    fun now(): String {
        done { pens.refresh().let { true } }
        return JSON.encodeToString(facts().now())
    }

    /** A pen's doses by session, newest first (a list of `PenSessionNow`). */
    fun sessions(serial: String): String {
        val history = runCatching { runBlocking { pens.history(serial) } }.getOrNull() ?: return "[]"
        return JSON.encodeToString(facts().sessions(serial, history.first))
    }

    /** The doses of the log's entry [id] (`PenEntryNow`); null = it isn't a pen's. */
    fun entry(id: String): String? = facts().entry(id)?.let { JSON.encodeToString(it) }

    fun rename(serial: String, name: String): Boolean = change(serial) { it.copy(name = name.trim().take(40)) }

    fun setKind(serial: String, kind: String): Boolean = change(serial) { it.copy(kind = if (kind == "long") "long" else "rapid") }

    /** Its picture, one of contracts/pens/pens.json's `looks`. */
    fun setLook(serial: String, look: String): Boolean =
        PenLook.entries.any { it.id == look } && change(serial) { it.copy(look = look) }

    private fun change(serial: String, to: (app.mauri.sukrara.pen.engine.Pen) -> app.mauri.sukrara.pen.engine.Pen): Boolean =
        done { (serial in pens.load().pens).also { if (it) pens.update(serial, to) } }

    /** Its record goes, its treatments stay. */
    fun forget(serial: String): Boolean = done { pens.forget(serial).let { true } }

    fun checkAgain(serial: String): Boolean = done { pens.checkAgain(serial).let { true } }

    /** The last big read taken back: `done`, `changed` (an entry of it was changed since: nothing is touched) or `gone`. */
    fun undoBig(serial: String): String =
        when (runCatching { runBlocking { pens.undoBig(serial) } }.getOrElse { BigUndo.Gone }) {
            BigUndo.Done -> "done"
            BigUndo.Changed -> "changed"
            BigUndo.Gone -> "gone"
        }

    /**
     * *Log this injection*: these doses of a session that isn't logged, [primed] of them priming. [into]: the entry whose
     * session they belong to, for doses that were held back after the pen's clock changed.
     */
    fun logDoses(serial: String, keys: List<String>, primed: List<String>, into: String?): Boolean =
        keys.associateWith { it in primed }.let { doses ->
            done { if (into == null) pens.logDoses(serial, doses) else pens.joinEntry(serial, doses, into) }
        }

    /** The typed entry that logging [units] at [at] would replace (`PenTypedNow`), if it is just one. */
    fun replaces(serial: String, at: Long, units: Double): String? =
        runCatching { runBlocking { pens.match(serial, at, units) } }
            .getOrNull()
            ?.let { JSON.encodeToString(PenTypedNow(it)) }

    /** Entry [id]'s doses again, [primed] of them (`PenDoseNow.key`) priming; all of them = it leaves the log. Not one changed since [version]. */
    fun correct(id: String, version: Long, primed: List<String>): Boolean {
        val e = copy.records[id]?.let(PenRecords::entry) ?: return false
        val pd: List<PdDose> = e.pd ?: return false
        if (e.u != version) return false
        return done { pens.correct(id, pd, pd.indices.map { "$it" in primed }) != null }
    }

    // ------------------------------------------------------------ to be stored

    /** Everything that changed (`PenChanges`), to be written at once or not at all; null = nothing did. */
    val changes: String?
        get() {
            val ledger = copy.ledger ?: return null
            if (ledger == handedOver && copy.written.isEmpty()) return null
            return JSON.encodeToString(
                PenChanges(
                    was = handedOver,
                    ledger = ledger,
                    entries = copy.entries().filter { it.id in copy.written },
                    versions = versions.filterKeys { it in copy.written },
                ),
            )
        }

    companion object {
        internal val JSON =
            Json {
                ignoreUnknownKeys = true
                encodeDefaults = true
                explicitNulls = false
            }

        /**
         * *Already logged by your pen?*: every live pen entry of [kind] near [at] (a list of `PenTypedNow`), oldest first.
         * [entries] as in [PenBook].
         */
        fun near(entries: String, kind: String, at: Long, limits: PenLimits): String {
            val list = runCatching { JSON.decodeFromString<List<PenEntry>>(entries) }.getOrElse { emptyList() }
            return JSON.encodeToString(
                app.mauri.sukrara.pen.engine.PenEngine
                    .near(list, kind, at, limits.rules().match)
                    .map(::PenTypedNow),
            )
        }
    }
}
