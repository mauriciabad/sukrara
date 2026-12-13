// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.history

import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.storage.HistoryImport
import app.mauri.sukrara.core.model.storage.HistoryImportStore
import app.mauri.sukrara.core.model.storage.ImportSource
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.core.model.storage.TreatmentRecord
import app.mauri.sukrara.designsystem.errors.Trouble
import app.mauri.sukrara.designsystem.errors.UserErrors
import app.mauri.sukrara.integrations.tidepool.TidepoolClient
import app.mauri.sukrara.integrations.tidepool.TpFailure
import app.mauri.sukrara.integrations.tidepool.TpSignedOut
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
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

/** What one import did, counted as it goes. */
@Serializable
data class ImportTally(
    val readings: Int = 0,
    val entries: Int = 0,
    /** Readings and entries that were here already (or the same one twice in what was read). */
    val alreadyHere: Int = 0,
    /** Older than the history the phone keeps ([HistoryImport.PERIOD]), or newer than [HistoryImport.NEWEST_AGE]. */
    val outsidePeriod: Int = 0,
    /** Rows that are nothing Sukrara keeps (finger-sticks, ketones, food in servings). */
    val skipped: Int = 0,
    /** CareLink's: automatic doses and pump events (basal, suspends, alerts, sensor errors…), which Sukrara doesn't keep. */
    val pumpEvents: Int = 0,
    /** CareLink's boluses and meals left out because *Boluses and meals from the pump* is off (docs/52 D9). */
    val pumpOff: Int = 0,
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
        /** Weeks of history done of [steps] (a file: weeks of it). */
        val step: Int,
        val steps: Int,
        val tally: ImportTally,
        /** CareLink online: the days, CareLink's first day, the window asked for and what it waits on. */
        val online: OnlineProgress? = null,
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
 * Import history (Settings › Share with apps › Import history, and setup's *Bring your history back*): the last
 * [HistoryImport.PERIOD] from Tidepool's data API, LibreView's file, CareLink's export ([CareLinkCsv]: several files at
 * once, each pump placed on its own clock) or a Sukrara export, through THE import path ([HistoryImportStore]), one week
 * at a time. CareLink's boluses and meals are left out (counted) while *Boluses and meals from the pump* is off
 * ([pumpEntries]). Online, CareLink's report API ([careLink], the MiniMed source's session; docs/52 H2) hands the same
 * path one CSV per 14-day window, newest first, each window's place kept ([progress]) so *Continue* asks only for the
 * windows left, after *Stop*, a failure or the process ending. One import at a time; it runs in the app's scope, so
 * leaving the page doesn't stop it, *Stop* does. Readings newer than [HistoryImport.NEWEST_AGE] are left to the sensor.
 *
 * Tidepool: one request per week of data and one for the notes, a pause of [pauseMs] between requests; a 429 / 503
 * waits for Tidepool's `Retry-After` (else [busyWaitS], at most [MAX_WAIT_S]) and tries the same request again, up to
 * [RETRIES] times.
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
    /** The last import's outcome (typed state file `history-import-last`): Import history shows it after its card. */
    private val last: StateStore<LastImport> = InMemoryLastImport(),
) {
    private val mutableState = MutableStateFlow<ImportState>(ImportState.Idle)
    val state: StateFlow<ImportState> = mutableState.asStateFlow()

    private var scope: CoroutineScope? = null
    private var job: Job? = null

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
        read: suspend () -> FileText?,
        ended: (ImportState) -> Unit = {},
    ) = launch(ended) {
        val file = read()
        importTexts(listOf(file?.text), file?.leftOut ?: 0)
    }

    /** Starts importing the files [reads] return (several at once: one import, one tally); ignored while one runs. */
    fun launchFiles(reads: List<suspend () -> FileText?>) =
        launch {
            val files = reads.map { it() }
            importTexts(files.map { it?.text }, files.sumOf { it?.leftOut ?: 0 })
        }

    /** Starts the Tidepool download; ignored while an import runs. */
    fun launchTidepool() = launch { importTidepool() }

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
                val slots = store.slotsPerHour(now - HistoryImport.PERIOD - Duration.ofDays(1), now)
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

    /**
     * Imports files' texts as one import (null: one couldn't be read): each one LibreView's, a Sukrara export or CareLink's.
     * One that can't be read refuses them all, before anything is added. [leftOut]: rows already left out as older than
     * the history the phone keeps ([HistoryTrim]), counted with the ones the import leaves out.
     */
    suspend fun importTexts(
        texts: List<String?>,
        leftOut: Int = 0,
    ) {
        var source =
            if (texts.isNotEmpty() &&
                texts.all { it != null && CareLinkCsv.isCareLink(it) }
            ) {
                ImportSource.CareLink
            } else {
                ImportSource.File
            }
        mutableState.value = ImportState.Running(source, 0, 1, ImportTally())
        if (texts.isEmpty() || texts.any { it == null }) return fail(source, ImportFailure.Unreadable, ImportTally())
        val histories = ArrayList<FileHistory>()
        for (text in texts) {
            when (val read = read(text!!)) {
                is Read.Refused -> {
                    // the layout only (digits as 0): never a reading's time in the log
                    when (val why = read.why) {
                        is ImportFailure.UnknownDates -> log("import file: dates not read, like \"${FileDates.shape(why.example)}\"")
                        else -> log("import file: not a glucose file")
                    }
                    return fail(read.source, read.why, ImportTally())
                }

                is Read.Ok -> {
                    histories += read.history
                }
            }
        }
        source = histories.map { it.source }.distinct().singleOrNull() ?: ImportSource.File
        var readings = histories.flatMap { it.readings }
        var treatments = histories.flatMap { it.treatments }
        var pumpOff = 0
        if (treatments.any { it.fromPump } && !pumpEntries()) {
            pumpOff = treatments.count { it.fromPump }
            treatments = treatments.filterNot { it.fromPump }
        }
        var tally =
            ImportTally(
                skipped = histories.filter { it.source != ImportSource.CareLink }.sumOf { it.skipped },
                pumpEvents = histories.filter { it.source == ImportSource.CareLink }.sumOf { it.skipped + it.pumpEvents },
                pumpOff = pumpOff,
            )
        val weeks = weeks()
        runSteps(source, { tally }) {
            for ((i, week) in weeks.withIndex()) {
                tally = store(tally, week, readings, treatments)
                mutableState.value = ImportState.Running(source, i + 1, weeks.size, tally)
            }
            tally = tally.copy(outsidePeriod = tally.outsidePeriod + outside(readings, treatments) + leftOut)
        }
        log(
            "import file (${source.id}, ${texts.size}): ${tally.readings} readings, ${tally.entries} entries, ${tally.alreadyHere} here" +
                if (source == ImportSource.CareLink) ", ${tally.pumpEvents} pump events, ${tally.pumpOff} off" else "",
        )
    }

    private sealed interface Read {
        data class Ok(
            val history: FileHistory,
        ) : Read

        data class Refused(
            val source: ImportSource,
            val why: ImportFailure,
        ) : Read
    }

    /** One file: CareLink's export (each pump anchored: [CareLinkCsv.anchor]), else LibreView's layout. */
    private suspend fun read(text: String): Read {
        if (CareLinkCsv.isCareLink(text)) {
            return when (val parsed = withContext(io) { CareLinkCsv.parse(text) }) {
                is CareLinkCsv.Result.Refused -> Read.Refused(ImportSource.CareLink, failure(parsed.why))
                is CareLinkCsv.Result.Ok -> Read.Ok(CareLinkCsv.place(parsed.parsed, anchors(parsed.parsed)))
            }
        }
        return when (val parsed = withContext(io) { HistoryCsv.parse(text, clock.zone, clock.now()) }) {
            is HistoryCsv.Result.Refused -> Read.Refused(ImportSource.File, failure(parsed.why))
            is HistoryCsv.Result.Ok -> Read.Ok(parsed.history)
        }
    }

    private fun failure(problem: FileProblem): ImportFailure =
        when (problem) {
            is FileProblem.UnknownDates -> ImportFailure.UnknownDates(problem.example)
            FileProblem.NotGlucoseData -> ImportFailure.NotGlucoseData
        }

    /** The last read had a pump whose clock couldn't be told: left out, its days not settled. */
    private var unplaced = false

    /**
     * Each pump's clock offset (docs/52 D7): by the readings stored around its last day, else the phone's zone; after a
     * recent pump clock change (the live channel left a span out) by the stored readings only, else the pump is left out.
     */
    private suspend fun anchors(parsed: CareLinkCsv.Parsed): Map<String, Long> {
        val doubt = leftOut()?.let { it > clock.now() - CLOCK_DOUBT } == true
        return parsed.devices
            .mapNotNull { d ->
                val newest = Instant.ofEpochSecond(d.newest)
                val stored = store.storedReadings(newest - ANCHOR_REACH - Duration.ofDays(1), newest + ANCHOR_REACH)
                val offset = if (doubt) CareLinkCsv.lined(d, stored, clock.zone) else CareLinkCsv.anchor(d, stored, clock.zone)
                if (offset == null) {
                    unplaced = true
                    log("import carelink: a pump's clock can't be told yet (a clock change): left out")
                }
                offset?.let { d.serial to it }
            }.toMap()
    }

    /** Downloads the last [HistoryImport.PERIOD] from the signed-in Tidepool account. */
    suspend fun importTidepool() {
        val source = ImportSource.Tidepool
        var tally = ImportTally()
        val weeks = weeks()
        val steps = weeks.size + 1
        mutableState.value = ImportState.Running(source, 0, steps, tally)
        try {
            runSteps(source, { tally }) {
                val ran =
                    tidepool { client ->
                        for ((i, week) in weeks.withIndex()) {
                            if (i > 0) pause(pauseMs)
                            val data = politely { client.data(week.first, week.second, TidepoolHistory.TYPES) }
                            tally = store(tally, week, TidepoolHistory.readings(data), TidepoolHistory.treatments(data))
                            mutableState.value = ImportState.Running(source, i + 1, steps, tally)
                        }
                        pause(pauseMs)
                        val (from, to) = weeks.first().first to weeks.last().second
                        val notes = TidepoolHistory.notes(politely { client.notes(from, to) })
                        tally = store(tally, from to to, emptyList(), notes)
                        mutableState.value = ImportState.Running(source, steps, steps, tally)
                    }
                if (ran == null) throw TpSignedOut()
            }
        } catch (e: TpSignedOut) {
            fail(source, ImportFailure.SignedOut, tally)
        } catch (e: TpFailure) {
            log("import tidepool: ${e.message}")
            fail(source, ImportFailure.Network(e.trouble), tally)
        } catch (e: IOException) {
            log("import tidepool: ${e.javaClass.simpleName}")
            fail(source, ImportFailure.Network(UserErrors.of(e)), tally)
        }
        log("import tidepool: ${tally.readings} readings, ${tally.entries} entries, ${tally.alreadyHere} here")
    }

    /**
     * Downloads the last [HistoryImport.PERIOD] from CareLink's report API (docs/52 H2) with the MiniMed source's session:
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
                            askedFirst = asked.askedFirst,
                            askedLast = asked.askedLast,
                            fill = p.fill,
                        )
                }
                p = p.copy(running = true, dismissed = false, at = clock.now().epochSecond)
                progress.update { p }
                val windows = p.windows()
                for (i in p.done until windows.size) {
                    if (i > 0) pause(CareLinkOnline.BETWEEN_MS)
                    val w = windows[i]
                    show(i, windows.size, p.progress()?.copy(window = w))
                    val text = online.window(patient, w)
                    unplaced = false
                    val history =
                        when {
                            // days without data: the header block alone
                            emptyReport(text) -> {
                                FileHistory(source, emptyList(), emptyList(), 0)
                            }

                            // anything else that isn't CareLink's export: the API changed
                            !CareLinkCsv.isCareLink(text) -> {
                                throw CareLinkStop(ImportFailure.Refused)
                            }

                            else -> {
                                when (val r = read(text)) {
                                    is Read.Ok -> r.history
                                    is Read.Refused -> throw CareLinkStop(r.why as? ImportFailure.UnknownDates ?: ImportFailure.Refused)
                                }
                            }
                        }
                    val before = p.boundary.takeIf { it > 0 }
                    val readings = history.readings.filter { before == null || it.t.epochSecond < before }
                    var treatments = history.treatments.filter { before == null || it.treatment.at.epochSecond < before }
                    var pumpOff = 0
                    if (treatments.any { it.fromPump } && !pumpEntries()) {
                        pumpOff = treatments.count { it.fromPump }
                        treatments = treatments.filterNot { it.fromPump }
                    }
                    val now = clock.now()
                    tally =
                        store(tally, (now - HistoryImport.PERIOD) to now, readings, treatments).let {
                            it.copy(
                                outsidePeriod = it.outsidePeriod + outside(readings, treatments),
                                pumpEvents = it.pumpEvents + history.skipped + history.pumpEvents,
                                pumpOff = it.pumpOff + pumpOff,
                            )
                        }
                    val oldest =
                        (history.readings.map { it.t.epochSecond } + history.treatments.map { it.treatment.at.epochSecond }).minOrNull()
                    val boundary = listOfNotNull(before, oldest).minOrNull() ?: 0L
                    p =
                        p.copy(
                            done = i + 1,
                            boundary = boundary,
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
        log("import carelink: ${tally.readings} readings, ${tally.entries} entries, ${tally.alreadyHere} here, ${p.done} windows")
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

    /** A report of days without data: nothing, or CareLink's header block without a section. */
    private fun emptyReport(text: String): Boolean {
        val t = text.removePrefix("\uFEFF").trim()
        return t.isEmpty() || (t.trimStart('"').startsWith("Last Name") && !CareLinkCsv.isCareLink(t))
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
                log("import tidepool: busy (${e.code}), waiting ${waitS}s")
                pause(waitS * 1000)
            }
        }
    }

    /** The history the phone keeps, as weeks oldest first: [from, to) each, the last one ending now. */
    private fun weeks(): List<Pair<Instant, Instant>> {
        val now = clock.now()
        val from = now - HistoryImport.PERIOD
        return generateSequence(from) { it + WEEK }
            .takeWhile { it < now }
            .map { it to minOf(it + WEEK, now) }
            .toList()
    }

    /** Stores the part of [readings] and [treatments] in [week] (readings only up to [HistoryImport.NEWEST_AGE] ago). */
    private suspend fun store(
        tally: ImportTally,
        week: Pair<Instant, Instant>,
        readings: List<Reading>,
        treatments: List<TreatmentRecord>,
    ): ImportTally {
        val newest = clock.now() - HistoryImport.NEWEST_AGE
        val rs = readings.filter { it.t >= week.first && it.t < week.second && it.t <= newest }
        val ts = treatments.filter { it.treatment.at >= week.first && it.treatment.at < week.second }
        val r = store.importReadings(rs)
        val t = store.importTreatments(ts)
        return tally.copy(
            readings = tally.readings + r,
            entries = tally.entries + t,
            alreadyHere = tally.alreadyHere + (rs.size - r) + (ts.size - t),
        )
    }

    /** How many of a file's readings and entries fall outside the period (older, in the future, or too fresh). */
    private fun outside(
        readings: List<Reading>,
        treatments: List<TreatmentRecord>,
    ): Int {
        val now = clock.now()
        val from = now - HistoryImport.PERIOD
        val newest = now - HistoryImport.NEWEST_AGE
        return readings.count { it.t < from || it.t > newest } + treatments.count { it.treatment.at < from || it.treatment.at >= now }
    }

    companion object {
        val WEEK: Duration = Duration.ofDays(7)

        /** How far a pump's clock may be from UTC: the stored readings an anchor looks at, either side. */
        val ANCHOR_REACH: Duration = Duration.ofHours(15)

        /** A span the live CareLink channel left out this recently means a pump clock changed: no zone guesses. */
        val CLOCK_DOUBT: Duration = Duration.ofHours(26)
        const val RETRIES = 3
        const val MAX_WAIT_S = 120L

        /** The days the online CareLink import asks for (today and the 89 before: [HistoryImport.PERIOD]). */
        val PERIOD_DAYS = HistoryImport.PERIOD.toDays().toInt()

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
