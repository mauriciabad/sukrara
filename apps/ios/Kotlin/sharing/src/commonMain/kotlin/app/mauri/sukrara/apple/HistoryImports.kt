// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.apple

import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ReadingRank
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.Survived
import app.mauri.sukrara.core.model.pump.PumpSourceInfo
import app.mauri.sukrara.core.model.pump.PumpUpdate
import app.mauri.sukrara.core.model.storage.HistoryImport
import app.mauri.sukrara.core.model.storage.HistoryImportStore
import app.mauri.sukrara.core.model.storage.ImportCount
import app.mauri.sukrara.core.model.storage.ImportEntry
import app.mauri.sukrara.core.model.storage.ImportSource
import app.mauri.sukrara.core.model.storage.PumpReport
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.designsystem.errors.Trouble
import app.mauri.sukrara.integrations.history.CareLinkCsv
import app.mauri.sukrara.integrations.history.HistoryImporter
import app.mauri.sukrara.integrations.history.ImportFailure
import app.mauri.sukrara.integrations.history.ImportState
import app.mauri.sukrara.integrations.history.ImportTally
import app.mauri.sukrara.integrations.history.ImportText
import app.mauri.sukrara.integrations.history.TandemRegion
import app.mauri.sukrara.integrations.history.TandemSignIn
import app.mauri.sukrara.integrations.history.TandemSource
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.time.Instant
import java.time.ZoneId
import kotlin.coroutines.resume

/**
 * One import on this iPhone: what is here already, and the folder that takes what is new of it. The folder counts for nothing until the
 * person says yes, so an import that is left in the middle leaves nothing. Every answer comes once, on any thread.
 */
interface ImportPlace {
    /** Readings in [from, to), epoch ms, of whatever source, this import's own too. */
    fun readings(from: Long, to: Long, answer: (List<HereReading>) -> Unit)

    /** Every entry, deleted and imported ones too, without this import's own. */
    fun entries(answer: (List<HereEntry>) -> Unit)

    /** false: there is no room for them. */
    fun keep(readings: List<NewReading>, answer: (Boolean) -> Unit)

    fun keep(entries: List<NewEntry>, answer: (Boolean) -> Unit)

    /** A pump's own history: Swift's `PumpSourceInfo` and `PumpUpdate`. */
    fun keep(pump: String, update: String, answer: (Boolean) -> Unit)
}

/** [source]: whose reading it is, as contracts/sources names them (`carelink`, `import-tidepool` …). */
class HereReading(val at: Long, val mgdl: Int, val source: String)

/** [from]: the import it came with (`carelink`, `tidepool` …), null = none. */
class HereEntry(val entry: Entry, val isPumps: Boolean, val from: String?)

class NewReading internal constructor(val at: Long, val mgdl: Int)

/** [isPumps]: the pump says it, so nobody changes it here. */
class NewEntry internal constructor(val entry: Entry, val isPumps: Boolean)

enum class ImportStage { Reading, Done, Stopped, Failed }

enum class ImportTrouble { NotGlucoseData, UnknownDates, SignedOut, Refused, Unavailable, Offline, NoAnswer, NoRoom }

/** An import now, whole. */
class ImportNow internal constructor(
    val stage: ImportStage,
    /** 0...1; -1: how much there is isn't known. */
    val done: Double,
    /** How far back it is, epoch s; 0 = nothing was asked for yet. */
    val reached: Long,
    val alreadyHere: Int,
    /** From the last 15 minutes or later. */
    val tooNew: Int,
    /** What Sukrara has no place for, a pump's own events too. */
    val skipped: Int,
    /** Of a pump whose clock can't be told. */
    val noClock: Int,
    val trouble: ImportTrouble?,
    /** The first time that couldn't be read, as written. */
    val dates: String,
)

/** Tandem's own sign-in page, on its way: the password is for Tandem alone. */
class TandemVisit internal constructor(internal val signIn: TandemSignIn) {
    val page: String get() = signIn.page
}

/** What is a history that Android's Kotlin reads. */
class HistoryFiles {
    /** [head]: the file's first characters. */
    fun isCareLink(head: String): Boolean = CareLinkCsv.isCareLink(head)
}

/**
 * Android's import of a history ([HistoryImporter] with its readers and THE rules of `HistoryImport`) over the iPhone's files: CareLink's
 * export, all of a Tidepool account, a Tandem pump's log. One of these is one import.
 *
 * Unlike on Android nothing that is here is ever moved or removed by a pump's report: an import is asked about first and can be taken out
 * whole, so it only ever adds.
 */
class HistoryImports(
    place: ImportPlace,
    web: Web,
    version: String,
    /** The iPhone's clock, epoch ms, and the name of its time zone. */
    nowMs: () -> Long,
    zone: () -> String,
    /** Between two questions to the same service: it is never asked in a burst. */
    pauseMs: Long,
    log: (String) -> Unit,
    private val tell: (ImportNow) -> Unit,
) {
    private val zoneNow = zone
    private val clock =
        object : Clock {
            override fun now(): Instant = Instant.ofEpochMilli(nowMs())

            override val zone: ZoneId get() = ZoneId.of(zoneNow())
        }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e -> Survived.report("import", e) })
    private val store = AskedStore(place)
    private val tandem = TandemSource(okHttp(web), version, system = "iPhone")
    private var account: TidepoolSending? = null

    private val importer =
        HistoryImporter(
            store,
            tidepool = { account?.withAccount(it) },
            clock = clock,
            io = Dispatchers.IO,
            log = log,
            pauseMs = pauseMs,
            pump = store::keep,
            tandem = tandem,
        )

    init {
        importer.start(scope)
    }

    fun careLink(text: String) = begin { importer.launchFile({ ImportText.Text(text) }) }

    /** Of the account that [account] is signed in to. */
    fun tidepool(account: TidepoolSending) {
        this.account = account
        begin { importer.launchTidepool() }
    }

    /** Where the person signs in; in the United States Tandem has other accounts than elsewhere. */
    fun tandemVisit(isUnitedStates: Boolean): TandemVisit = TandemVisit(tandem.begin(if (isUnitedStates) TandemRegion.US else TandemRegion.EU))

    /** Whether [url] is where the sign-in comes back: that page isn't opened, its address goes to [tandem]. */
    fun isBack(visit: TandemVisit, url: String): Boolean = tandem.isRedirect(visit.signIn, url)

    fun tandem(visit: TandemVisit, back: String) = begin { importer.launchTandem(visit.signIn, back) }

    /** What came until now stays in the folder, and [tell] says that it stopped. */
    fun stop() = importer.stop()

    private fun begin(what: () -> Unit) {
        what()
        scope.launch {
            importer.state
                .takeWhile { state ->
                    now(state)?.let(tell)
                    state is ImportState.Idle || state is ImportState.Running
                }.collect {}
        }
    }

    private fun now(state: ImportState): ImportNow? =
        when (state) {
            ImportState.Idle -> null
            is ImportState.Running ->
                now(
                    ImportStage.Reading,
                    state.tally,
                    if (state.steps == 0) -1.0 else state.step.toDouble() / state.steps,
                    state.reached?.epochSecond ?: 0,
                )
            is ImportState.Done -> now(ImportStage.Done, state.tally)
            is ImportState.Stopped -> now(ImportStage.Stopped, state.tally)
            is ImportState.Failed -> now(ImportStage.Failed, state.tally, why = state.why)
        }

    private fun now(stage: ImportStage, tally: ImportTally, done: Double = 1.0, reached: Long = 0, why: ImportFailure? = null) =
        ImportNow(
            stage,
            done,
            reached,
            tally.alreadyHere,
            tally.tooNew,
            tally.skipped + tally.pumpEvents,
            tally.noClock,
            why?.let { if (store.isFull) ImportTrouble.NoRoom else trouble(it) },
            (why as? ImportFailure.UnknownDates)?.example.orEmpty(),
        )
}

internal fun trouble(why: ImportFailure): ImportTrouble =
    when (why) {
        ImportFailure.NotGlucoseData, ImportFailure.Unreadable -> ImportTrouble.NotGlucoseData
        is ImportFailure.UnknownDates -> ImportTrouble.UnknownDates
        ImportFailure.SignedOut -> ImportTrouble.SignedOut
        ImportFailure.Refused -> ImportTrouble.Refused
        ImportFailure.Unavailable, ImportFailure.TooSlow -> ImportTrouble.Unavailable
        is ImportFailure.Network ->
            when (why.why) {
                Trouble.NoInternet, Trouble.ServerNotFound, Trouble.CantConnect -> ImportTrouble.Offline
                Trouble.ServerError, Trouble.Maintenance -> ImportTrouble.Unavailable
                Trouble.Refused -> ImportTrouble.Refused
                Trouble.SignIn -> ImportTrouble.SignedOut
                else -> ImportTrouble.NoAnswer
            }
    }

/** The import's store: what [HistoryImport] says is new goes into the folder, what is here is only looked at. */
internal class AskedStore(
    private val swift: ImportPlace,
    /** The log is asked for once: nothing else comes into it while this import lasts. false: [ImportPlace.entries] has this import's own too. */
    private val isShort: Boolean = true,
    /** What ends the import when the folder takes no more. */
    private val noRoom: () -> Exception = ::NoRoom,
) : HistoryImportStore {
    private class NoRoom : Exception()

    /** The folder took no more. */
    var isFull = false
        private set

    /** Of the whole log once, and this import's own. */
    private var entries: List<TreatmentRecord>? = null

    // [report] stays unused on purpose, here and below: it would move and remove what is here
    override suspend fun importReadings(batch: List<Reading>, report: Boolean): ImportCount {
        if (batch.isEmpty()) return ImportCount(0)
        val stored = storedReadings(batch.minOf { it.t } - ReadingRank.REACH, batch.maxOf { it.t } + ReadingRank.REACH)
        val new = HistoryImport.readings(stored, batch).add
        if (new.isNotEmpty()) kept { swift.keep(readings = new.map { NewReading(it.t.toEpochMilli(), it.mgdl) }, answer = it) }
        return ImportCount(new.size)
    }

    override suspend fun importTreatments(batch: List<ImportEntry>, report: PumpReport?): ImportCount {
        if (batch.isEmpty()) return ImportCount(0)
        val stored =
            entries ?: suspendCancellableCoroutine { c -> swift.entries { if (c.isActive) c.resume(it) } }.mapNotNull { e ->
                SwiftLog.record(e.entry)?.let { r ->
                    r.copy(via = if (e.isPumps) TreatmentRecord.FROM_CARELINK else r.via, importedFrom = ImportSource.of(e.from))
                }
            }
        val new = HistoryImport.treatments(stored, batch).add
        if (new.isNotEmpty()) kept { swift.keep(entries = new.map { NewEntry(SwiftLog.entry(it), it.fromPump) }, answer = it) }
        if (isShort) entries = stored + new
        return ImportCount(new.size)
    }

    override suspend fun storedReadings(from: Instant, to: Instant): List<Reading> =
        suspendCancellableCoroutine { c ->
            // the last millisecond too, as Android's store
            swift.readings(from.toEpochMilli(), to.toEpochMilli() + 1) { if (c.isActive) c.resume(it) }
        }.map { Reading(Instant.ofEpochMilli(it.at), it.mgdl, null, SourceId(it.source)) }

    suspend fun keep(info: PumpSourceInfo, update: PumpUpdate) = kept { swift.keep(PumpJson.of(info), PumpJson.of(update), it) }

    private suspend fun kept(ask: ((Boolean) -> Unit) -> Unit) {
        if (suspendCancellableCoroutine { c -> ask { if (c.isActive) c.resume(it) } }) {
            isFull = false
            return
        }
        isFull = true
        throw noRoom()
    }
}
