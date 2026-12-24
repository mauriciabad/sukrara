// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.history

import app.mauri.sukrara.core.data.history.FillMemory
import app.mauri.sukrara.core.data.history.FillStatus
import app.mauri.sukrara.core.data.history.HistoryFill
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ReadingRank
import app.mauri.sukrara.core.model.pump.DeliveryKind
import app.mauri.sukrara.core.model.pump.PumpSourceInfo
import app.mauri.sukrara.core.model.pump.PumpSpan
import app.mauri.sukrara.core.model.pump.PumpUpdate
import app.mauri.sukrara.core.model.storage.HistoryImport
import app.mauri.sukrara.core.model.storage.HistoryImportStore
import app.mauri.sukrara.core.model.storage.ImportEntry
import app.mauri.sukrara.core.model.storage.ImportSource
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.core.model.storage.StoredSpan
import app.mauri.sukrara.core.model.storage.ThisImport
import app.mauri.sukrara.designsystem.errors.Trouble
import app.mauri.sukrara.designsystem.errors.UserErrors
import app.mauri.sukrara.integrations.healthconnect.HcApp
import app.mauri.sukrara.integrations.healthconnect.HealthConnectHistory
import app.mauri.sukrara.integrations.healthconnect.HealthConnectImport
import app.mauri.sukrara.integrations.healthconnect.HealthReadException
import app.mauri.sukrara.integrations.tidepool.TidepoolClient
import app.mauri.sukrara.integrations.tidepool.TpFailure
import app.mauri.sukrara.integrations.tidepool.TpSignedOut
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

/** What an import brought of the pump's own history (the hub's imported rows), counted as it goes. */
@Serializable
data class PumpTally(
    /** Automatic doses, one by one. */
    val doses: Int = 0,
    /** Basal rates. */
    val basal: Int = 0,
    /** Set, pod and reservoir changes. */
    val parts: Int = 0,
    /** Pauses, stops and other modes. */
    val modes: Int = 0,
    val alarms: Int = 0,
    /** Active insulin, as the pump or the loop said it. */
    val activeInsulin: Int = 0,
) {
    val any: Boolean get() = this != PumpTally()

    operator fun plus(u: PumpUpdate) =
        PumpTally(
            doses + u.doses.size,
            // a suspend is its mode's, or the pump's own hold before a low
            basal + u.intervals.count { it.kind != DeliveryKind.Suspended },
            parts + u.parts.size,
            modes + maxOf(u.modes.size, u.intervals.count { it.kind == DeliveryKind.Suspended }),
            alarms + u.alarms.size,
            activeInsulin + u.iob.size,
        )
}

/** What one import did, counted as it goes. */
@Serializable
data class ImportTally(
    val readings: Int = 0,
    val entries: Int = 0,
    /** Readings and entries that were here already (or the same one twice in what was read). */
    val alreadyHere: Int = 0,
    /** Left out only because this import had brought one close enough (Health Connect: its apps may write one a minute). */
    val spare: Int = 0,
    /** Newer than [HistoryImport.NEWEST_AGE] (the sensor's), in the future, or (CareLink online) older than its 90 days. */
    val tooNew: Int = 0,
    /** Health Connect: an app other than Sukrara is on, so what is too new now comes in later by itself. */
    val later: Boolean = false,
    /** Rows that are nothing Sukrara keeps (finger-sticks, ketones, food in servings). */
    val skipped: Int = 0,
    /** CareLink's rows nothing is kept from: the day's automatic total, the programmed basal, glucose alerts, sensor errors… */
    val pumpEvents: Int = 0,
    /** CareLink's boluses and meals left out because *Boluses and meals from the pump* is off (docs/52 D9). */
    val pumpOff: Int = 0,
    /** Stored ones this import put right: moved to their time, or removed as a copy of one (#315). */
    val corrected: Int = 0,
    /** CareLink's readings and entries left out because their pump's clock couldn't be told: guessing would double them. */
    val noClock: Int = 0,
    /** The pump's own history ([PumpTally]). */
    val pump: PumpTally = PumpTally(),
) {
    val added: Int get() = readings + entries
}

/** Why an import ended without finishing. */
sealed interface ImportFailure {
    /** The chosen file isn't a glucose file (LibreView's "Glucose Data" layout, a Sukrara export or CareLink's export). */
    data object NotGlucoseData : ImportFailure

    /** Its times are in a layout Sukrara doesn't know: [example] is the first one it couldn't read, as written. */
    data class UnknownDates(
        val example: String,
    ) : ImportFailure

    /** The file couldn't be opened or read. */
    data object Unreadable : ImportFailure

    /**
     * Not signed in to Tidepool (or Tidepool ended the session): sign in on the Tidepool page. CareLink: the MiniMed
     * source's CareLink is signed out: its own *Sign in again* on the CareLink page.
     */
    data object SignedOut : ImportFailure

    /** CareLink refused the report API (403 / 404, a fresh token refused, an answer it never gives): its file instead. */
    data object Refused : ImportFailure

    /** CareLink answered 5xx, a maintenance page, or stayed busy: import again later. */
    data object Unavailable : ImportFailure

    /** CareLink didn't have a report ready in 90 s, or said it failed. */
    data object TooSlow : ImportFailure

    /** Network or server trouble that didn't pass. */
    data class Network(
        val why: Trouble,
    ) : ImportFailure
}

/** The import's state, for the page and the Share with apps row. */
sealed interface ImportState {
    data object Idle : ImportState

    data class Running(
        val source: ImportSource,
        /**
         * Done of [steps]: a file's kilo-characters read (twice: its dates first), CareLink's windows; [steps] 0 = not
         * known ahead (Tidepool: [reached] says how far back it got). Health Connect's readings, counted on its page.
         */
        val step: Int,
        val steps: Int,
        val tally: ImportTally,
        /** CareLink online: the days, CareLink's first day, the window asked for and what it waits on. */
        val online: OnlineProgress? = null,
        /** Tidepool: the oldest day asked for so far (it reaches back until a year of nothing); Health Connect: the oldest read. */
        val reached: Instant? = null,
    ) : ImportState

    data class Done(
        val source: ImportSource,
        val tally: ImportTally,
        val at: Instant,
        val online: OnlineProgress? = null,
    ) : ImportState

    /**
     * *Stop*: what was stored stays (each week is one transaction); importing again adds only what's missing. CareLink
     * online ([online] set): *Continue* asks only for the days left (also after the process ended under it).
     */
    data class Stopped(
        val source: ImportSource,
        val tally: ImportTally,
        val online: OnlineProgress? = null,
    ) : ImportState

    data class Failed(
        val source: ImportSource,
        val why: ImportFailure,
        val tally: ImportTally,
        /** CareLink online: where it stopped (*Try again* continues). */
        val online: OnlineProgress? = null,
    ) : ImportState
}

/**
 * Import history (Settings › Share with apps › Import history, and setup's *Bring your history back*): everything
 * Tidepool's data API, Tandem Source's pump log ([importTandem]), Health Connect ([importHealthConnect]), LibreView's file, CareLink's export ([CareLinkCsv]: several files at once, each pump placed on
 * its own clock) or a Sukrara export holds (#302), through THE import path ([HistoryImportStore]), one week per
 * transaction. A file is read a record at a time from its spool ([ImportText]), twice for LibreView's layout (its dates
 * first, [HistoryCsv.scan]): years of history never sit in memory. CareLink's boluses and meals are left out (counted) while *Boluses and meals from the pump* is off
 * ([pumpEntries]). Online, CareLink's report API ([careLink], the MiniMed source's session; docs/52 H2) hands the same
 * path one CSV per 14-day window, newest first, each window's place kept ([progress]) so *Continue* asks only for the
 * windows left, after *Stop*, a failure or the process ending. One import at a time; it runs in the app's scope, so
 * leaving the page doesn't stop it, *Stop* does. Readings newer than [HistoryImport.NEWEST_AGE] are left to the sensor.
 *
 * Tidepool: one request per [TIDEPOOL_WINDOW] of data, newest first, back until [TIDEPOOL_EMPTY] of them in a row hold
 * nothing (a year: the account's start) or [TIDEPOOL_FLOOR], then one for the notes; a pause of [pauseMs] between
 * requests; a 429 / 503 waits for Tidepool's `Retry-After` (else [busyWaitS], at most [MAX_WAIT_S]) and tries the same
 * request again, up to [RETRIES] times.
 */
class HistoryImporter(
    private val store: HistoryImportStore,
    /** Runs a block with the signed-in Tidepool client (`TidepoolUploader.withAccount`); null when signed out. */
    private val tidepool: suspend (suspend (TidepoolClient) -> Unit) -> Unit?,
    private val clock: Clock,
    private val io: CoroutineDispatcher,
    private val log: (String) -> Unit = {},
    /** *Boluses and meals from the pump* (schema `source.careLinkTreatments`): false leaves CareLink's out. */
    private val pumpEntries: suspend () -> Boolean = { true },
    private val pauseMs: Long = 1000,
    private val busyWaitS: Long = 30,
    private val pause: suspend (Long) -> Unit = { delay(it) },
    /** CareLink's report API with the MiniMed source's session; null: no online CareLink import (tests of other paths). */
    private val careLink: CareLinkOnline? = null,
    /** Where the online CareLink import is (typed state file `carelink-import`). */
    private val progress: StateStore<CareLinkImportProgress> = InMemoryProgress(),
    /** This app's version: CareLink's refusal of the report API holds until an update. */
    private val appVersion: String = "",
    /**
     * Where the live CareLink channel's span starts when it left out what came before (two pump clocks it couldn't tell
     * apart after a change set by hand, docs/51 "Clocks"), else null: the fill asks for that span, and while it is recent
     * a pump is placed only by the readings stored, never by the phone's zone.
     */
    private val leftOut: suspend () -> Instant? = { null },
    /**
     * The live CareLink channel's pump clocks (its state's `clocks.anchors`), oldest first: a pump's anchor when the
     * readings stored can't line it up (docs/52 D7 (2)).
     */
    private val liveClocks: suspend () -> List<CareLinkCsv.LiveClock> = { emptyList() },
    /**
     * Where the live CareLink channel placed the pump's stamps of its last day (its state's `clocks.pins`): the report has
     * the same stamps, so they tell its clock exactly (docs/52 "Duplicates").
     */
    private val livePins: suspend () -> Map<String, Long> = { emptyMap() },
    /** The last import's outcome (typed state file `history-import-last`): Import history shows it after its card. */
    private val last: StateStore<LastImport> = InMemoryLastImport(),
    /**
     * A pump's history brought back (Tidepool's basal, automatic doses, bolus details, parts, alarms, modes, active
     * insulin: [TidepoolHistory.pump]) to the pump hub's imported history (`PumpHubImpl.imported`): stored, and drawn
     * where the live pump source has nothing yet.
     */
    private val pump: suspend (PumpSourceInfo, PumpUpdate) -> Unit = { _, _ -> },
    /** Tandem Source (docs/54 I6): the sign-in's code exchanged, then the pump log; null: no Tandem import (tests of other paths). */
    private val tandem: TandemSource? = null,
    /** Health Connect on this phone (docs/57); null: no such import (tests of other paths). */
    private val healthConnect: HealthConnectImport? = null,
    /** When the glucose's source started (the hub's), null: nothing is read. *No data* counts from it until a reading comes. */
    private val sourceStart: suspend () -> Instant? = { null },
) {
    /** *Delete what came from Health Connect* ([deleteHealthConnect]). */
    enum class Deletion { None, Running, Failed }

    private val mutableState = MutableStateFlow<ImportState>(ImportState.Idle)
    val state: StateFlow<ImportState> = mutableState.asStateFlow()

    private var scope: CoroutineScope? = null
    private var job: Job? = null

    /** Health Connect's holes filling by themselves ([fillHealthConnect]): an import that starts ends it. */
    private var filling: Job? = null

    /** What came from Health Connect being deleted: an import that starts waits for it. */
    private var deleting: Job? = null

    fun start(scope: CoroutineScope) {
        this.scope = scope
        scope.launch { restore() }
    }

    /** The last import's outcome, null before any. */
    val lastImport: Flow<LastImport?> = last.data.map { it.takeIf { l -> l.source.isNotEmpty() } }

    /**
     * After the process ended under an online CareLink import: it goes on by itself once (never a crash loop), else its
     * card says where it stopped with *Continue* (unless *OK* put it away: the row still offers *Continue*), and the
     * automatic fill counts a failed try (its back-off).
     */
    private suspend fun restore() {
        val p = progress.data.first()
        if (!p.unfinished || !fresh(p)) return
        if (p.running && p.resumes < 1 && careLink != null) {
            progress.update { it.copy(resumes = it.resumes + 1) }
            log("import carelink: going on after the app restarted")
            launch { importCareLink() }
        } else {
            val now = clock.now().epochSecond
            progress.update {
                if (it.running) it.copy(running = false, fill = it.fill.copy(failures = it.fill.failures + 1, triedAt = now)) else it
            }
            if (!p.dismissed && mutableState.value == ImportState.Idle) {
                mutableState.value = ImportState.Stopped(ImportSource.CareLink, p.tally, p.progress())
            }
        }
    }

    private fun fresh(p: CareLinkImportProgress) = clock.now().epochSecond - p.at < RESUME_WITHIN.seconds

    /**
     * Starts importing the file [read] returns (null: it couldn't be read); ignored while an import runs. [ended] gets
     * the import's end state (its log line).
     */
    fun launchFile(
        read: suspend () -> ImportText?,
        ended: (ImportState) -> Unit = {},
    ) = launch(ended) { importFiles(listOf(read())) }

    /** Starts importing the files [reads] return (several at once: one import, one tally); ignored while one runs. */
    fun launchFiles(reads: List<suspend () -> ImportText?>) = launch { importFiles(reads.map { it() }) }

    /** Starts the Tidepool download; ignored while an import runs. */
    fun launchTidepool() = launch { importTidepool() }

    /**
     * Starts the Tandem Source download with the sign-in that came back at [callback] (`TandemSignInActivity`); ignored
     * while an import runs.
     */
    fun launchTandem(
        signIn: TandemSignIn,
        callback: String,
    ) = launch { importTandem(signIn, callback) }

    /**
     * Starts (or continues) the online CareLink import, the person's ask (*Continue*, *Bring back 90 days*, setup, home's
     * tip): a stop of theirs is lifted and the back-off forgotten, so missing days come back by themselves again after
     * it. Ignored while an import runs.
     */
    fun launchCareLink() =
        launch {
            progress.update { it.copy(fill = it.fill.copy(off = false, failures = 0)) }
            importCareLink()
        }

    /**
     * The automatic fill (#299, [HistoryFill]): called after a CareLink read that worked, with the person's own
     * [account] (MiniMed their source, their own login). Starts an import when it is due (not stopped by the person, the
     * back-off over) and days of the last 90 miss readings, for those days only (an open import goes on where it
     * stopped instead); otherwise nothing. Ignored while an import runs.
     */
    suspend fun fillCareLink(account: String) {
        if (careLink == null || job?.isActive == true) return
        val p = progress.data.first()
        val memory = HistoryFill.memoryFor(p.fill, account)
        if (memory != p.fill) progress.update { it.copy(fill = memory) }
        val now = clock.now()
        if (!HistoryFill.due(memory, now)) return
        val want =
            if (p.unfinished && fresh(p)) {
                null
            } else {
                val slots = store.slotsPerHour(now - HistoryImport.RECENT - Duration.ofDays(1), now)
                val left = leftOut()
                val days = HistoryFill.missing(now, clock.zone, slots, memory.settled, PERIOD_DAYS, left, memory.asked)
                if (days.isEmpty()) return
                // after a pump clock change the newest window reaches today, where the live readings anchor it
                val today = now.atZone(clock.zone).toLocalDate()
                days.first() to (if (left != null && left > now - CLOCK_DOUBT) today else days.last())
            }
        val oldest =
            now
                .atZone(clock.zone)
                .toLocalDate()
                .minusDays(PERIOD_DAYS - 1L)
                .toEpochDay()
        val asked =
            want
                ?.let { (a, b) ->
                    generateSequence(a) { it.plusDays(1) }.takeWhile { it <= b }.associate {
                        it.toEpochDay() to
                            now.epochSecond
                    }
                }.orEmpty()
        progress.update {
            it.copy(fill = it.fill.copy(triedAt = now.epochSecond, asked = (it.fill.asked + asked).filterKeys { d -> d >= oldest }))
        }
        log("import carelink: by itself, ${want?.let { "${it.second.toEpochDay() - it.first.toEpochDay() + 1} days" } ?: "the rest"}")
        launch { importCareLink(want) }
    }

    /** The automatic fill's state ([FillStatus]); [online]: the CareLink row downloads ([CareLinkAccess.Online]). */
    fun fillStatus(online: Flow<Boolean>): Flow<FillStatus> =
        combine(online, state, progress.data) { o, s, p ->
            FillStatus.of(o, s is ImportState.Running && s.source == ImportSource.CareLink && s.online != null, p.fill)
        }.distinctUntilChanged()

    /** *Stop*: cancels the running import (what it stored stays). */
    fun stop() {
        job?.cancel()
    }

    /**
     * The person's history is deleted (a change of whose glucose, another person read from now on): a running import ends
     * before it, so none of its rows land in the next person's, and one to continue is forgotten with what it stored.
     */
    suspend fun leavePerson() {
        job?.cancelAndJoin()
        filling?.cancelAndJoin()
        deleting?.join()
        mutableDeletion.value = Deletion.None
        healthConnect?.forget()
        mutableState.value = ImportState.Idle
        progress.update { CareLinkImportProgress() }
        last.update { LastImport() }
    }

    /** *OK* on a finished, stopped or failed import: back to the sources (an open CareLink import stays continuable). */
    fun dismiss() {
        if (mutableState.value is ImportState.Running) return
        mutableState.value = ImportState.Idle
        scope?.launch { progress.update { if (it.open) it.copy(dismissed = true) else it } }
    }

    private fun launch(
        ended: (ImportState) -> Unit = {},
        block: suspend () -> Unit,
    ) {
        val s = scope ?: return
        if (job?.isActive == true) return
        job =
            s.launch {
                try {
                    filling?.cancelAndJoin()
                    deleting?.join()
                    block()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // never the process the alerts run in: a storage error is a failed import, said on the page
                    log("import: ${e.javaClass.simpleName}")
                    val running = mutableState.value as? ImportState.Running
                    fail(running?.source ?: ImportSource.File, ImportFailure.Network(UserErrors.of(e)), running?.tally ?: ImportTally())
                } finally {
                    // its end, kept: the card goes with *OK* or the process, the outcome stays findable
                    LastImport.of(mutableState.value, clock.now())?.let { l -> withContext(NonCancellable) { last.update { l } } }
                    ended(mutableState.value)
                }
            }
    }

    /** Imports a file's text (null: unreadable). */
    suspend fun importFile(text: String?) = importTexts(listOf(text))

    /** [importFiles] of texts in memory (null: one couldn't be read). */
    suspend fun importTexts(texts: List<String?>) = importFiles(texts.map { it?.let(ImportText::Text) })

    /**
     * Imports files as one import (null: one couldn't be read): each one LibreView's, a Sukrara export or CareLink's,
     * everything in it (#302). One that can't be read refuses them all, before anything is added: CareLink's (at most
     * its 90 days) is read whole, LibreView's layout a record at a time, a first pass for its dates ([HistoryCsv.scan])
     * and a second for its rows ([HistoryCsv.Rows]), its readings stored a week per transaction as they come, its
     * entries at the end (a note joins its dose: [HistoryCsv.mergeNotes]; on *Stop*, the ones read so far). The files
     * are deleted at the end ([ImportText.delete]).
     */
    suspend fun importFiles(files: List<ImportText?>) {
        try {
            importAll(files)
        } finally {
            files.forEach { it?.delete() }
        }
    }

    private suspend fun importAll(files: List<ImportText?>) {
        val heads = files.map { f -> f?.let { runCatching { withContext(io) { it.head() } }.getOrNull() } }
        var source =
            if (heads.isNotEmpty() && heads.all { it != null && CareLinkCsv.isCareLink(it) }) ImportSource.CareLink else ImportSource.File
        mutableState.value = ImportState.Running(source, 0, 1, ImportTally())
        if (files.isEmpty() || heads.any { it == null }) return fail(source, ImportFailure.Unreadable, ImportTally())
        val careLinkAt = heads.map { CareLinkCsv.isCareLink(it!!) }
        val steps = files.indices.sumOf { i -> files[i]!!.chars * (if (careLinkAt[i]) 1 else 2) }
        var done = 0L

        fun show(
            at: Long,
            tally: ImportTally,
        ) {
            mutableState.value = ImportState.Running(source, (at / 1024).toInt(), maxOf(1, (steps / 1024).toInt()), tally)
        }
        // the first pass of every file: refused, nothing is added
        val exports = ArrayList<CareLinkCsv.Parsed>()
        val layouts = ArrayList<Pair<ImportText, HistoryCsv.Layout>>()
        for ((i, f) in files.withIndex()) {
            val file = f!!
            val refused: Read.Refused? =
                if (careLinkAt[i]) {
                    if (file.chars > MAX_WHOLE) {
                        Read.Refused(ImportSource.CareLink, ImportFailure.NotGlucoseData)
                    } else {
                        when (val read = withContext(io) { CareLinkCsv.parse(file.reader().use { it.readText() }) }) {
                            is CareLinkCsv.Result.Refused -> Read.Refused(ImportSource.CareLink, failure(read.why))
                            is CareLinkCsv.Result.Ok -> null.also { exports += read.parsed }
                        }
                    }.also { done += file.chars }
                } else {
                    val from = done
                    val scan =
                        withContext(io) {
                            file.reader().use { r -> HistoryCsv.scan(r, clock.zone, clock.now()) { c -> show(from + c, ImportTally()) } }
                        }
                    done += file.chars
                    when (scan) {
                        is HistoryCsv.Scan.Refused -> Read.Refused(ImportSource.File, failure(scan.why))
                        is HistoryCsv.Scan.Ok -> null.also { layouts += file to scan.layout }
                    }
                }
            if (refused != null) {
                // the layout only (digits as 0): never a reading's time in the log
                when (val why = refused.why) {
                    is ImportFailure.UnknownDates -> {
                        log(
                            "import file: dates not read, of the shape ${FileDates.shape(why.example).replace('0', 'n')}",
                        )
                    }

                    else -> {
                        log("import file: not a glucose file")
                    }
                }
                return fail(refused.source, refused.why, ImportTally())
            }
        }
        // the newest first: the live channel knows its clock, and each older one shares days with the one before
        window = Window()
        val careLink = exports.sortedByDescending { e -> e.devices.maxOfOrNull { it.newest } ?: 0 }.flatMap { placed(it) }
        source = (careLink.map { it.source } + layouts.map { it.second.source }).distinct().singleOrNull() ?: ImportSource.File
        val (reports, pumpOff) = switched(careLink)
        val sink =
            Sink(
                ImportTally(
                    pumpEvents = careLink.filter { it.source == ImportSource.CareLink }.sumOf { it.skipped + it.pumpEvents },
                    skipped = careLink.filter { it.source != ImportSource.CareLink }.sumOf { it.skipped },
                    pumpOff = pumpOff,
                    noClock = careLink.sumOf { it.noClock },
                ),
            )
        // the entries of the file being read (a note joins its dose, anywhere in it: at its end, or at *Stop*)
        val read = ArrayList<ImportEntry>()
        val places = ArrayList<String>()
        runSteps(source, { sink.tally }) {
            try {
                for (h in reports) sink.tally = store(sink.tally, h, Instant.MIN)
                show(done, sink.tally)
                for ((file, layout) in layouts) {
                    val from = done
                    val placed = if (layout.order == null) null else FileClock(store::storedReadings)
                    file.reader().use { r ->
                        val rows = HistoryCsv.Rows(r, layout, clock.zone)
                        while (true) {
                            val part = HistoryCsv.Part()
                            val more = withContext(io) { rows.next(ROWS_AT_ONCE, part) }
                            read += part.treatments
                            places += part.places
                            sink.tally = sink.tally.copy(skipped = sink.tally.skipped + part.skipped)
                            sink.readings(placed?.place(part.readings) ?: part.readings)
                            show(from + rows.chars, sink.tally)
                            if (!more) break
                        }
                    }
                    done += file.chars
                    sink.entries(HistoryCsv.mergeNotes(read, places).let { placed?.entries(it) ?: it })
                    read.clear()
                    places.clear()
                }
                sink.flush()
                sink.storeEntries()
            } catch (e: CancellationException) {
                // *Stop*: what was read stays, its entries too
                withContext(NonCancellable) {
                    sink.entries(HistoryCsv.mergeNotes(read, places))
                    sink.flush()
                    sink.storeEntries()
                }
                throw e
            }
        }
        val tally = sink.tally
        log(
            "import file (${source.id}, ${files.size} files): ${tally.readings} readings, ${tally.entries} entries, " +
                "${tally.alreadyHere} entries here before" +
                if (source ==
                    ImportSource.CareLink
                ) {
                    ", ${tally.pumpEvents} events of the pump, ${tally.pumpOff} entries with it off"
                } else {
                    ""
                },
        )
    }

    /**
     * Where an import's readings and entries go, in buckets of a week, each stored in one transaction and gone once
     * stored: readings once [FLUSH_READINGS] wait (years of them never sit in memory) and at [flush], entries at
     * [storeEntries]. Readings newer than [HistoryImport.NEWEST_AGE] and entries in the future are left out (counted).
     */
    private inner class Sink(
        var tally: ImportTally,
        /** The newest reading it stores (Health Connect: [HealthConnectHistory.limit]). */
        limit: Instant? = null,
        /** What it stored, to tell its own from what was here before ([ImportTally.spare]); null: not told apart. */
        private val ours: ThisImport? = null,
    ) {
        private val now = clock.now()
        private val newest = limit ?: (now - HistoryImport.NEWEST_AGE)
        private val weeks = java.util.TreeMap<Long, ArrayList<Reading>>()
        private var waiting = 0

        suspend fun readings(rs: List<Reading>) {
            for (r in rs) {
                if (r.t > newest) {
                    tally = tally.copy(tooNew = tally.tooNew + 1)
                    continue
                }
                weeks.getOrPut(week(r.t)) { ArrayList() } += r
                waiting++
            }
            if (waiting >= FLUSH_READINGS) flush()
        }

        suspend fun flush() {
            while (true) {
                val rs = weeks.firstEntry()?.value ?: break
                val count = store.importReadings(rs, ours = ours)
                // gone once stored: a *Stop* in between stores only the weeks left
                weeks.pollFirstEntry()
                waiting -= rs.size
                tally =
                    tally.copy(
                        readings = tally.readings + count.added,
                        alreadyHere = tally.alreadyHere + rs.size - count.added - count.spare,
                        spare = tally.spare + count.spare,
                    )
            }
        }

        private val entries = ArrayList<ImportEntry>()

        /** Entries stored before near a batch's ends: told again with the next, so an equal dose beside one is its own. */
        private var edge = emptyList<ImportEntry>()

        fun entries(ts: List<ImportEntry>) {
            for (t in ts) {
                if (t.treatment.at >= now) tally = tally.copy(tooNew = tally.tooNew + 1) else entries += t
            }
        }

        /** Stores the entries waiting, at most [ENTRIES_AT_ONCE] or so per transaction, never cut between two close ones. */
        suspend fun storeEntries() {
            entries.sortBy { it.treatment.at }
            while (entries.isNotEmpty()) {
                var n = minOf(ENTRIES_AT_ONCE, entries.size)
                while (n < entries.size && entries[n].treatment.at <= entries[n - 1].treatment.at + CLOSE) n++
                val ts = entries.subList(0, n).toList()
                val added = store.importTreatments(ts + edge).added
                entries.subList(0, n).clear()
                val first = ts.first().treatment.at + CLOSE
                val last = ts.last().treatment.at - CLOSE
                edge = (ts + edge).filter { it.treatment.at <= first || it.treatment.at >= last }.takeLast(ENTRIES_AT_ONCE)
                tally = tally.copy(entries = tally.entries + added, alreadyHere = tally.alreadyHere + ts.size - added)
            }
        }

        /** Stores [ts] now (Tidepool: a window at a time). */
        suspend fun treatments(ts: List<ImportEntry>) {
            entries(ts)
            storeEntries()
        }

        private fun week(t: Instant): Long = Math.floorDiv(t.epochSecond, WEEK.seconds)
    }

    private sealed interface Read {
        /** CareLink's: what is on a clock known for sure, then what was placed by the phone's zone ([FileHistory.report]). */
        data class Ok(
            val histories: List<FileHistory>,
        ) : Read

        data class Refused(
            val source: ImportSource,
            val why: ImportFailure,
        ) : Read
    }

    /** One CareLink report's text, each pump on its clock ([placed]). */
    private suspend fun read(text: String): Read =
        when (val parsed = withContext(io) { CareLinkCsv.parse(text) }) {
            is CareLinkCsv.Result.Refused -> Read.Refused(ImportSource.CareLink, failure(parsed.why))
            is CareLinkCsv.Result.Ok -> Read.Ok(placed(parsed.parsed))
        }

    private fun failure(problem: FileProblem): ImportFailure =
        when (problem) {
            is FileProblem.UnknownDates -> ImportFailure.UnknownDates(problem.example)
            FileProblem.NotGlucoseData -> ImportFailure.NotGlucoseData
        }

    /** The last read had a pump whose clock couldn't be told: left out, its days not settled. */
    private var unplaced = false

    /** The newer window's stamps and where they went (an older window shares a day with it): its clock, exactly. */
    private class Window(
        /** Placed on clocks known for sure. */
        val pins: Map<String, Long> = emptyMap(),
        /** Placed by the phone's zone: the older window goes the same way, as a guess. */
        val guesses: Map<String, Long> = emptyMap(),
        /** An earlier run stored the newer windows on clocks it knew (*Continue*): their readings here tell this one's. */
        val stored: Boolean = false,
    )

    private var window = Window()

    /**
     * Each pump of an export on its clock ([CareLinkCsv.anchor], docs/52 D7): by the stamps the live channel placed, its
     * readings here, its pump clock, else other readings stored; after a recent pump clock change (the live channel left a
     * span out) by stamps and readings only. With none of those the phone's zone is a guess: taken only when no stored
     * reading says otherwise, and it never corrects anything. Else the pump is left out (counted), never doubled.
     */
    private suspend fun placed(parsed: CareLinkCsv.Parsed): List<FileHistory> {
        val doubt = leftOut()?.let { it > clock.now() - CLOCK_DOUBT } == true
        val live = if (doubt) emptyList() else liveClocks()
        val pins = livePins() + window.pins
        val sure = HashMap<String, Long>()
        val guessed = HashMap<String, Long>()
        var noClock = 0
        val next = HashMap<String, Long>()
        val nextGuesses = HashMap<String, Long>()
        for (d in parsed.devices) {
            val newest = Instant.ofEpochSecond(d.newest)
            val stored = store.storedReadings(newest - ANCHOR_REACH - Duration.ofDays(1), newest + ANCHOR_REACH)
            val a =
                CareLinkCsv.anchor(d, stored, clock.zone, live, pins, window.stored).let { a ->
                    if (a.sure) a else CareLinkCsv.pinned(d, window.guesses)?.let { a.copy(offsetS = it) } ?: a
                }
            val here =
                if (a.sure) {
                    emptyList()
                } else {
                    val from = Instant.ofEpochSecond((d.readings.firstOrNull()?.local ?: d.newest) - a.offsetS)
                    store.storedReadings(from - ReadingRank.SLOT, newest - Duration.ofSeconds(a.offsetS) + ReadingRank.SLOT)
                }
            if (a.sure) {
                sure[d.serial] = a.offsetS
            } else if (!doubt && CareLinkCsv.agrees(d, a.offsetS, here)) {
                guessed[d.serial] = a.offsetS
            } else {
                unplaced = true
                noClock += d.readings.size + d.entries.size
                log("import carelink: a pump's clock can't be told: left out")
                continue
            }
            (if (a.sure) next else nextGuesses) += CareLinkCsv.pins(d, a.offsetS)
        }
        window = Window(next, nextGuesses)
        return listOfNotNull(
            CareLinkCsv.place(parsed, sure, sure = true).copy(noClock = noClock),
            if (guessed.isEmpty()) null else CareLinkCsv.place(parsed, guessed).copy(skipped = 0, pumpEvents = 0),
        )
    }

    /** [histories] without their pump entries while *Boluses and meals from the pump* is off, and how many those were. */
    private suspend fun switched(
        histories: List<FileHistory>,
        /** Only those before it are counted (the newer window counted the rest). */
        before: Instant = Instant.MAX,
    ): Pair<List<FileHistory>, Int> {
        val n = histories.sumOf { h -> h.treatments.count { it.fromPump && it.treatment.at < before } }
        if (pumpEntries()) return histories to 0
        return histories.map { h -> h.copy(treatments = h.treatments.filterNot { it.fromPump }) } to n
    }

    /**
     * Downloads everything the signed-in Tidepool account holds (#302): [TIDEPOOL_WINDOW] at a time, newest first, back
     * until [TIDEPOOL_EMPTY] windows in a row hold nothing (a year without data: the account's start) or [TIDEPOOL_FLOOR];
     * then the notes of all of it. Each window is stored as it comes (*Stop* keeps them).
     */
    suspend fun importTidepool() {
        val source = ImportSource.Tidepool
        val sink = Sink(ImportTally())
        val now = clock.now()
        mutableState.value = ImportState.Running(source, 0, 0, sink.tally, reached = now)
        try {
            runSteps(source, { sink.tally }) {
                val ran =
                    tidepool { client ->
                        var to = now
                        var oldest = now
                        var empty = 0
                        var i = 0
                        while (empty < TIDEPOOL_EMPTY && to > TIDEPOOL_FLOOR) {
                            if (i++ > 0) pause(pauseMs)
                            val from = maxOf(to - TIDEPOOL_WINDOW, TIDEPOOL_FLOOR)
                            val data = politely { client.data(from, to, TidepoolHistory.TYPES) }
                            val readings = TidepoolHistory.readings(data)
                            val treatments = TidepoolHistory.treatments(data)
                            val pumped = TidepoolHistory.pump(data)
                            val rows = pumpRows(pumped)
                            if (readings.isEmpty() && treatments.isEmpty() && rows == 0) empty++ else empty = 0
                            if (readings.isNotEmpty() || treatments.isNotEmpty() || rows > 0) oldest = from
                            if (rows > 0) {
                                // all the account has there: what an earlier import placed elsewhere goes
                                pump(TidepoolHistory.INFO, pumped.copy(covers = PumpSpan(from.epochSecond, to.epochSecond - 1)))
                                sink.tally = sink.tally.copy(pump = sink.tally.pump + pumped)
                            }
                            sink.readings(readings)
                            sink.flush()
                            sink.treatments(treatments)
                            mutableState.value = ImportState.Running(source, i, 0, sink.tally, reached = from)
                            to = from
                        }
                        pause(pauseMs)
                        sink.treatments(TidepoolHistory.notes(politely { client.notes(oldest, now) }))
                        mutableState.value = ImportState.Running(source, i, 0, sink.tally, reached = oldest)
                    }
                if (ran == null) throw TpSignedOut()
            }
        } catch (e: TpSignedOut) {
            fail(source, ImportFailure.SignedOut, sink.tally)
        } catch (e: TpFailure) {
            log("import tidepool: ${e.message}")
            fail(source, ImportFailure.Network(e.trouble), sink.tally)
        } catch (e: IOException) {
            log("import tidepool: ${e.javaClass.simpleName}")
            fail(source, ImportFailure.Network(UserErrors.of(e)), sink.tally)
        }
        val tally = sink.tally
        log("import tidepool: ${tally.readings} readings, ${tally.entries} entries, ${tally.alreadyHere} entries here before")
    }

    /**
     * Tandem Source (docs/54 I6): the sign-in's code for a session (memory only: dropped when this ends), the account's
     * pumps, then each pump's log from its last day back to its first, [TANDEM_DAYS] at a time, newest first, each asked
     * for with a day more on either side (a bolus, a basal record or a mode crossing the edge read whole once: kept on the
     * days of the window), one [pauseMs] apart; each window stored as it comes (*Stop* keeps them). Readings, her boluses
     * and carbs go through THE import path; basal, automatic doses, bolus details, parts, alarms and modes to the pump
     * hub's imported history. The pump's clock is read in the phone's time zone.
     */
    suspend fun importTandem(
        signIn: TandemSignIn,
        callback: String,
    ) {
        val source = ImportSource.Tandem
        val client = tandem ?: return
        val sink = Sink(ImportTally())
        mutableState.value = ImportState.Running(source, 0, 0, sink.tally, reached = clock.now())
        try {
            runSteps(source, { sink.tally }) {
                val session = tandemPolitely { client.session(signIn, callback) }
                val pumps = tandemPolitely { client.pumps(session) }
                val zone = clock.zone
                var i = 0
                for (p in pumps) {
                    var to = p.last
                    while (to >= p.first) {
                        if (i++ > 0) pause(pauseMs)
                        val from = maxOf(to.minusDays(TANDEM_DAYS - 1), p.first)
                        val data = tandemPolitely { client.logs(session, p, from.minusDays(1), to.plusDays(1)) }
                        val parsed = withContext(io) { TandemHistory.parse(data, zone, from..to) }
                        if (parsed.pumpRows > 0) {
                            val span =
                                PumpSpan(from.atStartOfDay(zone).toEpochSecond(), to.plusDays(1).atStartOfDay(zone).toEpochSecond() - 1)
                            pump(TandemHistory.INFO, parsed.pump.copy(covers = span))
                            sink.tally = sink.tally.copy(pump = sink.tally.pump + parsed.pump)
                        }
                        sink.readings(parsed.readings)
                        sink.flush()
                        sink.treatments(parsed.treatments)
                        mutableState.value =
                            ImportState.Running(source, i, 0, sink.tally, reached = from.atStartOfDay(zone).toInstant())
                        to = from.minusDays(1)
                    }
                }
            }
        } catch (e: TandemFailure) {
            log("import tandem: ${e.message}")
            val why =
                when {
                    e.signedOut -> ImportFailure.SignedOut
                    e.busy || e.down -> ImportFailure.Unavailable
                    e.code == 0 && e.message?.endsWith("not JSON") == true -> ImportFailure.Unavailable
                    else -> ImportFailure.Refused
                }
            fail(source, why, sink.tally)
        } catch (e: IOException) {
            log("import tandem: ${e.javaClass.simpleName}")
            fail(source, ImportFailure.Network(UserErrors.of(e)), sink.tally)
        }
        val tally = sink.tally
        log("import tandem: ${tally.readings} readings, ${tally.entries} entries, ${tally.alreadyHere} entries here before")
    }

    /** One blocking Tandem Source request on [io], tried again after a 429 / 503 as Tandem asks. */
    private suspend fun <T> tandemPolitely(request: () -> T): T {
        var tries = 0
        while (true) {
            try {
                return withContext(io) { request() }
            } catch (e: TandemFailure) {
                if (!e.busy || ++tries > RETRIES) throw e
                val waitS = (e.retryAfterS ?: busyWaitS).coerceIn(1, MAX_WAIT_S)
                log("import tandem: busy (status ${e.code}), waiting ${waitS}s")
                pause(waitS * 1000)
            }
        }
    }

    /**
     * Starts the import from Health Connect of [apps], as its page counted and ordered them, of the ones [shown] there;
     * ignored while one runs.
     */
    fun launchHealthConnect(
        apps: List<HcApp>,
        shown: List<HcApp> = apps,
    ) = launch { importHealthConnect(apps, shown) }

    /**
     * The glucose [apps] saved in Health Connect (docs/57 D3, D8): one app after another, the fullest first, each a page
     * at a time from its newest reading back, every page stored as it comes (*Stop* keeps them). Nothing goes past the
     * source's last reading ([HealthConnectHistory.limit]): what is left out comes with a later [fillHealthConnect].
     */
    suspend fun importHealthConnect(
        apps: List<HcApp>,
        shown: List<HcApp> = apps,
    ) {
        val source = ImportSource.HealthConnect
        val health = healthConnect ?: return
        val now = clock.now()
        val steps = maxOf(1, apps.sumOf { it.readings })
        var sink = Sink(ImportTally())
        var read = 0
        mutableState.value = ImportState.Running(source, 0, steps, sink.tally, reached = now)
        try {
            runSteps(source, { sink.tally }) {
                val live = store.newestLive()
                val start = sourceStart()
                val on = apps.map { it.app }.toSet()
                health.choose(shown.map { it.app }.toSet(), on)
                // only what fills by itself comes in later
                val later = health.recheck().read && (on - HealthConnectHistory.OWN).isNotEmpty()
                sink = Sink(ImportTally(later = later), HealthConnectHistory.limit(now, live, start), ThisImport())
                for (a in apps) {
                    health.read(a.app) { records ->
                        val rs = records.mapNotNull(HealthConnectHistory::reading)
                        sink.tally = sink.tally.copy(skipped = sink.tally.skipped + records.size - rs.size)
                        sink.readings(rs)
                        sink.flush()
                        read += rs.size
                        // records saved since the page counted them: the bar waits at its end
                        mutableState.value =
                            ImportState.Running(source, minOf(read, steps), steps, sink.tally, reached = records.lastOrNull()?.t ?: now)
                    }
                }
                health.looked(now, HealthConnectHistory.held(now, live, start))
                health.finished()
            }
        } catch (e: HealthReadException) {
            log("import health connect: error ${e.code}")
            health.recheck()
            fail(source, if (e.refused) ImportFailure.Refused else ImportFailure.Unavailable, sink.tally)
        } catch (e: SecurityException) {
            log("import health connect: not allowed any more")
            health.recheck()
            fail(source, ImportFailure.Refused, sink.tally)
        }
        val tally = sink.tally
        log("import health connect: ${tally.readings} readings from ${apps.size} apps, ${tally.alreadyHere} readings here before")
    }

    private val mutableChanged = MutableStateFlow(0)

    /** Goes up each time the stored days changed without an import's card: a fill, a deletion (home reads them again). */
    val changed: StateFlow<Int> = mutableChanged.asStateFlow()

    private val mutableDeletion = MutableStateFlow(Deletion.None)

    /** How *Delete what came from Health Connect* goes. */
    val deletion: StateFlow<Deletion> = mutableDeletion.asStateFlow()

    /** The readings Health Connect brought that are here now. */
    suspend fun fromHealthConnect(): StoredSpan = store.imported(ImportSource.HealthConnect)

    /**
     * *Delete what came from Health Connect* (docs/57 "Taking it out again"): another person's came in. Every app is off
     * first, so nothing comes back by itself whatever happens after; then its readings go, and no others. In the app's
     * scope: leaving the page doesn't stop it. Ignored while an import runs (its *Stop* comes first).
     */
    fun deleteHealthConnect() {
        val s = scope ?: return
        if (job?.isActive == true || deleting?.isActive == true) return
        mutableDeletion.value = Deletion.Running
        deleting =
            s.launch {
                var how = Deletion.Failed
                try {
                    filling?.cancelAndJoin()
                    healthConnect?.forget()
                    val n = store.deleteImported(ImportSource.HealthConnect)
                    log("health connect: deleted $n readings an import brought")
                    // a card or a last import that says they came in would speak of readings that aren't here
                    if (mutableState.value.origin == ImportSource.HealthConnect) mutableState.value = ImportState.Idle
                    last.update { if (it.importSource == ImportSource.HealthConnect) LastImport() else it }
                    how = Deletion.None
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // the row says so and offers it again; never the process the alerts run in
                    log("health connect: deleting failed, ${e.javaClass.simpleName}")
                } finally {
                    // also after a failure: a part of them may be gone
                    mutableChanged.value++
                    mutableDeletion.value = how
                }
            }
    }

    /**
     * Sukrara came to the front (docs/57 D5): what the source missed comes in from the apps turned on, without a word: no
     * card, no *Last import*. A moment later, so that a source that reads now brings its own readings first. [own]: this
     * phone shows the person's own glucose. Ignored while an import or another fill runs; an import that starts ends it.
     */
    fun fillHealthConnect(own: suspend () -> Boolean) {
        val s = scope ?: return
        if (healthConnect == null || filling?.isActive == true || deleting?.isActive == true) return
        filling =
            s.launch {
                try {
                    pause(FILL_AFTER_OPEN_MS)
                    fillFromHealthConnect(own())
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // the next time Sukrara opens tries again
                    log("fill health connect: ${e.javaClass.simpleName}")
                }
            }
    }

    /** Fills now what is due ([HealthConnectHistory.fill]); how many readings it added. */
    suspend fun fillFromHealthConnect(own: Boolean): Int {
        val health = healthConnect ?: return 0
        val allowed = health.recheck()
        val apps = health.choice.first().apps
        val memory = health.remembered()
        val now = clock.now()
        val live = store.newestLive()

        fun at(s: Long) = s.takeIf { it > 0 }?.let(Instant::ofEpochSecond)
        val (from, until) =
            HealthConnectHistory.fill(
                now,
                own,
                allowed.read,
                apps,
                importing = job?.isActive == true,
                last = at(memory.looked),
                held = at(memory.held),
                live = live,
            ) ?: return 0
        val others = apps - HealthConnectHistory.OWN
        // the fullest first, as an import does
        val order =
            if (others.size == 1) {
                others.toList()
            } else {
                val counter = HealthConnectHistory.Counter()
                for (a in others) if (!health.read(a, from, until, wait = false) { counter.add(it) }) return 0
                counter.apps().map { it.app }
            }
        val sink = Sink(ImportTally(), until)
        var whole = true
        for (a in order) {
            whole =
                health.read(a, from, until, wait = false) { records ->
                    sink.readings(records.mapNotNull(HealthConnectHistory::reading))
                    sink.flush()
                }
            if (!whole) break
        }
        // left before the end: not a look, the next time Sukrara opens looks again
        if (whole) health.looked(now, HealthConnectHistory.held(now, live, start = null))
        val added = sink.tally.readings
        log("fill health connect: $added readings, ${sink.tally.alreadyHere} readings here before${if (whole) "" else ", cut short"}")
        if (added > 0) mutableChanged.value++
        return added
    }

    private fun pumpRows(u: PumpUpdate) =
        u.iob.size + u.doses.size + u.intervals.size + u.modes.size + u.parts.size + u.alarms.size + u.boluses.size

    /**
     * Downloads the last [HistoryImport.RECENT] from CareLink's report API (docs/52 H2) with the MiniMed source's session:
     * the period from CareLink's own range (`snapshotTimelinesRange`: days it has nothing for are never asked), then
     * 14-day windows newest first, each window's CSV through [read] and [store] as a chosen file is, one at a time with
     * a pause between. An open import continues where it stopped (the windows done stay done); a finished one is
     * forgotten. A window keeps only what is older than what the newer windows stored (they share an edge day, so the
     * pump's clock is anchored by readings already here).
     */
    suspend fun importCareLink(want: Pair<LocalDate, LocalDate>? = null) {
        val source = ImportSource.CareLink
        val online = careLink ?: return
        var p = progress.data.first()
        if (!p.unfinished || !fresh(p)) p = p.closed()
        var tally = p.tally

        fun show(
            step: Int,
            steps: Int,
            o: OnlineProgress?,
        ) {
            mutableState.value = ImportState.Running(source, step, steps, tally, o)
        }
        show(p.done, maxOf(1, p.windows().size), p.progress() ?: OnlineProgress(0, PERIOD_DAYS))
        online.waiting = { w ->
            (mutableState.value as? ImportState.Running)?.let { r ->
                if (r.source == source) mutableState.value = r.copy(online = r.online?.copy(wait = w))
            }
        }
        var anyUnplaced = false
        window = Window(stored = p.done > 0 && p.sure)
        try {
            runSteps(source, { tally }, { p.progress() }) {
                val patient = online.begin()
                if (!p.open) {
                    val today = clock.now().atZone(clock.zone).toLocalDate()
                    val periodFirst = today.minusDays(PERIOD_DAYS - 1L)
                    // the automatic fill asks for its missing days only, the person for the whole period
                    val (askFirst, askLast) = want ?: (periodFirst to today)
                    val (since, until) = online.range()
                    val first = maxOf(askFirst, since ?: askFirst)
                    val last = minOf(askLast, until ?: askLast)
                    val asked = p.copy(askedFirst = askFirst.toString(), askedLast = askLast.toString())
                    if (first > last) {
                        log("import carelink: nothing in the period")
                        p = asked
                        throw NothingThere()
                    }
                    p =
                        CareLinkImportProgress(
                            first.toString(),
                            last.toString(),
                            since?.takeIf { it > periodFirst }?.toString().orEmpty(),
                            refusedIn = p.refusedIn,
                            totalsIn = p.totalsIn,
                            askedFirst = asked.askedFirst,
                            askedLast = asked.askedLast,
                            fill = p.fill,
                        )
                }
                p = p.copy(running = true, dismissed = false, at = clock.now().epochSecond)
                progress.update { p }
                val windows = p.windows()
                online.totals = appVersion.isNotEmpty() && p.totalsIn == appVersion
                for (i in p.done until windows.size) {
                    if (i > 0) pause(CareLinkOnline.BETWEEN_MS)
                    val w = windows[i]
                    show(i, windows.size, p.progress()?.copy(window = w))
                    val text = online.window(patient, w)
                    unplaced = false
                    val histories =
                        when {
                            // days without data: the header block alone
                            CareLinkOnline.emptyReport(text) -> {
                                emptyList()
                            }

                            // anything else that isn't CareLink's export: the API changed
                            !CareLinkCsv.isCareLink(text) -> {
                                throw CareLinkStop(ImportFailure.Refused)
                            }

                            else -> {
                                when (val r = read(text)) {
                                    is Read.Ok -> r.histories
                                    is Read.Refused -> throw CareLinkStop(r.why as? ImportFailure.UnknownDates ?: ImportFailure.Refused)
                                }
                            }
                        }
                    val before = p.boundary.takeIf { it > 0 }
                    val (on, pumpOff) = switched(histories, before?.let(Instant::ofEpochSecond) ?: Instant.MAX)
                    val now = clock.now()
                    for (h in on) {
                        // a bolus that began before this window: the older one has it whole
                        val whole = if (i == windows.lastIndex) h else h.copy(treatments = h.treatments.filterNot { it.cut })
                        // the day it shares with the newer window is stored again (never twice), and counted once
                        tally = store(tally, whole, now - HistoryImport.RECENT, before?.let(Instant::ofEpochSecond))
                    }
                    tally =
                        tally.copy(
                            pumpEvents = tally.pumpEvents + histories.sumOf { it.skipped + it.pumpEvents },
                            pumpOff = tally.pumpOff + pumpOff,
                            noClock = tally.noClock + histories.sumOf { it.noClock },
                        )
                    val oldest =
                        histories
                            .flatMap { h -> h.readings.map { it.t.epochSecond } + h.treatments.map { it.treatment.at.epochSecond } }
                            .minOrNull()
                    val boundary = listOfNotNull(before, oldest).minOrNull() ?: 0L
                    p =
                        p.copy(
                            done = i + 1,
                            totalsIn = if (online.totals) appVersion else "",
                            boundary = boundary,
                            sure = if (histories.isEmpty()) p.sure else histories.all { it.report != null },
                            tally = tally,
                            at = now.epochSecond,
                            // a pump left out (its clock not told yet): its days stay missing, asked again later
                            fill = if (unplaced) p.fill else settled(p.fill, w.first, w.last),
                        )
                    anyUnplaced = anyUnplaced || unplaced
                    progress.update { p }
                    show(i + 1, windows.size, p.progress())
                }
            }
            // done: forgotten (a new import asks for the whole period again); every day asked is settled
            val fill = (if (anyUnplaced) p.fill else settled(p.fill, p.askedFirst, p.askedLast)).copy(failures = 0)
            progress.update { it.closed().copy(fill = fill) }
        } catch (e: NothingThere) {
            mutableState.value = ImportState.Done(source, tally, clock.now(), OnlineProgress(0, 0, none = true))
            val fill = settled(p.fill, p.askedFirst, p.askedLast).copy(failures = 0)
            progress.update { it.closed().copy(fill = fill) }
        } catch (e: CareLinkStop) {
            val now = clock.now().epochSecond
            progress.update {
                when (e.why) {
                    ImportFailure.Refused -> it.copy(refusedIn = appVersion)

                    // the session's own state says it (the source's *Sign in again*): no try counted
                    ImportFailure.SignedOut -> it

                    // may pass by itself: the automatic fill tries again after its back-off
                    else -> it.copy(fill = it.fill.copy(failures = it.fill.failures + 1, triedAt = now))
                }
            }
            fail(source, e.why, tally, p.progress())
        } catch (e: CancellationException) {
            // *Stop*: it sticks, nothing starts by itself until the person brings their history back by hand
            withContext(NonCancellable) { progress.update { it.copy(fill = it.fill.copy(off = true)) } }
            throw e
        } finally {
            online.waiting = {}
            // ended here (stopped, failed, done): not running; only the process ending leaves `running` set
            withContext(NonCancellable) { progress.update { if (it.open) it.copy(running = false) else it } }
        }
        log(
            "import carelink: ${tally.readings} readings, ${tally.entries} entries, ${tally.alreadyHere} entries here before, ${p.done} windows",
        )
    }

    /** CareLink has nothing in the period. */
    private class NothingThere : Exception()

    /** [fill] with the days [first]..[last] (ISO; "" = none) settled as the phone holds them now ([HistoryFill.settle]). */
    private suspend fun settled(
        fill: FillMemory,
        first: String,
        last: String,
    ): FillMemory =
        if (first.isEmpty() || last.isEmpty()) fill else settled(fill, LocalDate.parse(first), LocalDate.parse(last))

    private suspend fun settled(
        fill: FillMemory,
        first: LocalDate,
        last: LocalDate,
    ): FillMemory {
        val now = clock.now()
        val zone = clock.zone
        val from = first.atStartOfDay(zone).toInstant() - Duration.ofHours(1)
        val to = last.plusDays(1).atStartOfDay(zone).toInstant() + Duration.ofHours(1)
        val days = generateSequence(first) { it.plusDays(1) }.takeWhile { it <= last }.toList()
        return HistoryFill.settle(fill, days, now, zone, store.slotsPerHour(from, to), PERIOD_DAYS)
    }

    /** Runs [work]; at its end the state is Done, or Stopped when it was cancelled (what it stored stays). */
    private suspend fun runSteps(
        source: ImportSource,
        tally: () -> ImportTally,
        online: () -> OnlineProgress? = { null },
        work: suspend () -> Unit,
    ) {
        try {
            work()
            mutableState.value = ImportState.Done(source, tally(), clock.now(), online())
        } catch (e: CancellationException) {
            mutableState.value = ImportState.Stopped(source, tally(), online())
            throw e
        }
    }

    private fun fail(
        source: ImportSource,
        why: ImportFailure,
        tally: ImportTally,
        online: OnlineProgress? = null,
    ) {
        mutableState.value = ImportState.Failed(source, why, tally, online)
    }

    /** One blocking Tidepool request on [io], tried again after a 429 / 503 as Tidepool asks. */
    private suspend fun <T> politely(request: () -> T): T {
        var tries = 0
        while (true) {
            try {
                return withContext(io) { request() }
            } catch (e: TpFailure) {
                if (!e.busy || ++tries > RETRIES) throw e
                val waitS = (e.retryAfterS ?: busyWaitS).coerceIn(1, MAX_WAIT_S)
                log("import tidepool: busy (status ${e.code}), waiting ${waitS}s")
                pause(waitS * 1000)
            }
        }
    }

    /**
     * Stores a CareLink report's readings and entries from [from] on (readings only up to [HistoryImport.NEWEST_AGE] ago),
     * one transaction each; with its clock known it corrects what is stored from the pump ([FileHistory.report]). Counted:
     * those before [before] (the newer window counted the rest), and the ones outside.
     */
    private suspend fun store(
        tally: ImportTally,
        h: FileHistory,
        from: Instant,
        before: Instant? = null,
    ): ImportTally {
        val now = clock.now()
        val newest = now - HistoryImport.NEWEST_AGE
        val rs = h.readings.filter { it.t >= from && it.t <= newest }
        val ts = h.treatments.filter { it.treatment.at >= from && it.treatment.at < now }
        val r = store.importReadings(rs, report = h.report != null)
        val t = store.importTreatments(ts, h.report)

        fun mine(at: Instant) = before == null || at < before
        val here = rs.count { mine(it.t) } - r.added + ts.count { mine(it.treatment.at) } - t.added
        val outside =
            h.readings.count { mine(it.t) && (it.t < from || it.t > newest) } +
                h.treatments.count { mine(it.treatment.at) && (it.treatment.at < from || it.treatment.at >= now) }
        return tally.copy(
            readings = tally.readings + r.added,
            entries = tally.entries + t.added,
            alreadyHere = tally.alreadyHere + maxOf(0, here),
            tooNew = tally.tooNew + outside,
            corrected = tally.corrected + r.corrected + t.corrected,
            pump = history(h, before).fold(tally.pump, PumpTally::plus),
        )
    }

    /** Hands the pump's own history in [h] to the hub, what is before [before] (the newer window brought the rest). */
    private suspend fun history(
        h: FileHistory,
        before: Instant?,
    ): List<PumpUpdate> {
        val end = before?.epochSecond ?: Long.MAX_VALUE
        val updates =
            h.pump.mapNotNull { u ->
                val part =
                    u.copy(
                        iob = u.iob.filter { it.t < end },
                        doses = u.doses.filter { it.t < end },
                        intervals = u.intervals.filter { it.start < end },
                        modes = u.modes.filter { it.start < end },
                        parts = u.parts.filter { it.start < end },
                        alarms = u.alarms.filter { it.t < end },
                        boluses = u.boluses.filter { it.t < end },
                        covers = u.covers?.takeIf { it.from < end }?.let { it.copy(to = minOf(it.to, end - 1)) },
                    )
                part.takeIf { it != PumpUpdate() }
            }
        updates.forEach { pump(CareLinkPumpRows.INFO, it) }
        return updates
    }

    companion object {
        val WEEK: Duration = Duration.ofDays(7)

        /** Entries stored in one transaction, about. */
        const val ENTRIES_AT_ONCE = 500

        /** Entries this close are always stored together: which is whose copy is told by all of them. */
        val CLOSE: Duration = Duration.ofMinutes(15)

        /** Readings an import holds before it stores them (a week per transaction): about 70 days of 5-minute ones. */
        const val FLUSH_READINGS = 20_000

        /** A file's records read between two looks at *Stop* and the progress. */
        const val ROWS_AT_ONCE = 5_000

        /** CareLink's export is read whole (at most its 90 days): far bigger isn't one (characters). */
        const val MAX_WHOLE = 64L * 1024 * 1024

        /** Tidepool's data asked for at once. */
        val TIDEPOOL_WINDOW: Duration = Duration.ofDays(28)

        /** Days of a Tandem Source window (asked for with one more on each side: Tandem answers at most about four weeks). */
        const val TANDEM_DAYS = 26L

        /** Tidepool windows in a row with nothing (about a year) end the walk back: the account's data starts after them. */
        const val TIDEPOOL_EMPTY = 13

        /** Never asked for before this (no CGM upload is older). */
        val TIDEPOOL_FLOOR: Instant = Instant.parse("2005-01-01T00:00:00Z")

        /** How far a pump's clock may be from UTC: the stored readings an anchor looks at, either side. */
        val ANCHOR_REACH: Duration = Duration.ofHours(15)

        /** A span the live CareLink channel left out this recently means a pump clock changed: no zone guesses. */
        val CLOCK_DOUBT: Duration = Duration.ofHours(26)
        const val RETRIES = 3

        /** After Sukrara opens, how long the fill from Health Connect waits for the source's own readings. */
        const val FILL_AFTER_OPEN_MS = 10_000L
        const val MAX_WAIT_S = 120L

        /** The days the online CareLink import asks for (today and the 89 before: [HistoryImport.RECENT]). */
        val PERIOD_DAYS = HistoryImport.RECENT.toDays().toInt()

        /** An open online CareLink import continues within this long; later it starts over. */
        val RESUME_WITHIN: Duration = Duration.ofDays(7)
    }
}

/** An import's outcome as Import history keeps it (typed state file `history-import-last`; never a value or a time of one). */
@Serializable
data class LastImport(
    /** [ImportSource.id]; "" = none yet. */
    val source: String = "",
    val outcome: Outcome = Outcome.Done,
    /** When it ended (epoch seconds). */
    val at: Long = 0,
    val tally: ImportTally = ImportTally(),
) {
    enum class Outcome { Done, Stopped, Failed }

    val importSource: ImportSource? get() = ImportSource.entries.firstOrNull { it.id == source }

    companion object {
        /** [state]'s outcome when it is one (an import that ended), else null. */
        fun of(
            state: ImportState,
            now: Instant,
        ): LastImport? =
            when (state) {
                is ImportState.Done -> LastImport(state.source.id, Outcome.Done, state.at.epochSecond, state.tally)
                is ImportState.Stopped -> LastImport(state.source.id, Outcome.Stopped, now.epochSecond, state.tally)
                is ImportState.Failed -> LastImport(state.source.id, Outcome.Failed, now.epochSecond, state.tally)
                else -> null
            }
    }
}

/** No file: the last import is forgotten with the process (tests, previews). */
class InMemoryLastImport : StateStore<LastImport> {
    private val flow = MutableStateFlow(LastImport())
    override val data: Flow<LastImport> = flow

    override suspend fun update(transform: (LastImport) -> LastImport) {
        flow.value = transform(flow.value)
    }
}

/** No file: the online CareLink import starts over each time (tests, previews). */
class InMemoryProgress : StateStore<CareLinkImportProgress> {
    private val flow = MutableStateFlow(CareLinkImportProgress())
    override val data: Flow<CareLinkImportProgress> = flow

    override suspend fun update(transform: (CareLinkImportProgress) -> CareLinkImportProgress) {
        flow.value = transform(flow.value)
    }
}
