// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.history

import app.mauri.sukrara.core.data.carelink.CareLinkReports
import app.mauri.sukrara.core.data.carelink.CareLinkRole
import app.mauri.sukrara.core.data.carelink.ReportAnswer
import app.mauri.sukrara.core.data.carelink.ReportStatus
import app.mauri.sukrara.core.data.carelink.ReportWindow
import app.mauri.sukrara.core.data.history.FillMemory
import app.mauri.sukrara.core.data.history.HistoryFill
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.designsystem.errors.Trouble
import app.mauri.sukrara.integrations.minimed.CareLinkAccount
import app.mauri.sukrara.integrations.minimed.CareLinkSession
import app.mauri.sukrara.integrations.nightscout.site.NetworkState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import java.time.LocalDate

/** Whether Import history's CareLink row downloads (docs/52 H2) or shows the file's steps. */
sealed interface CareLinkAccess {
    /** MiniMed is the source and its CareLink is signed in with the person's own (patient) account. */
    data class Online(
        val username: String,
    ) : CareLinkAccess

    /** MiniMed's CareLink is saved but signed out (or unreadable): its own *Sign in again* first. */
    data object SignIn : CareLinkAccess

    /** No CareLink in Sukrara, a care partner's account, or CareLink refused the report API in this app version. */
    data object File : CareLinkAccess

    companion object {
        fun of(
            miniMed: Boolean,
            saved: CareLinkAccount.Saved,
            refused: Boolean,
        ): CareLinkAccess =
            when {
                !miniMed || refused -> File
                saved is CareLinkAccount.Saved.Unreadable -> SignIn
                saved !is CareLinkAccount.Saved.Readable -> File
                saved.role != CareLinkRole.Patient -> File
                saved.signedOut -> SignIn
                else -> Online(saved.username)
            }
    }
}

/** What the online import waits on, said on its card. */
enum class OnlineWait { None, Preparing, Network, Busy }

/** The online import's progress, for the card and the row. */
data class OnlineProgress(
    val daysDone: Int,
    val days: Int,
    /** CareLink's first day with data, when it is later than the period's first day; null = the whole period. */
    val since: LocalDate? = null,
    /** The days being asked for now. */
    val window: ReportWindow? = null,
    val wait: OnlineWait = OnlineWait.None,
    /** CareLink has nothing in the period. */
    val none: Boolean = false,
)

/**
 * The online import's place (typed state file `carelink-import`): the period, the windows done (newest first), the
 * oldest time they stored, and what they added. *Continue* (after *Stop*, a failure or the process ending) asks only for
 * the windows left. [refusedIn]: the app version in which CareLink refused the report API (the row shows the file's steps
 * until an update). A lost file only costs asking again for windows already stored (nothing is added twice).
 */
@Serializable
data class CareLinkImportProgress(
    /** The period's first and last pump-local days (ISO); "" = no import open. */
    val first: String = "",
    val last: String = "",
    /** CareLink's first day, when later than 90 days ago (ISO). */
    val since: String = "",
    val done: Int = 0,
    /** Epoch s: the oldest reading or entry the newer windows stored; an older window keeps only what is before it. */
    val boundary: Long = 0,
    /** The last window stored was on a clock known for sure: its readings tell the next one's after a *Continue*. */
    val sure: Boolean = false,
    val tally: ImportTally = ImportTally(),
    /** Epoch s of the last save. */
    val at: Long = 0,
    /** It was running at the last save: the process ended under it. */
    val running: Boolean = false,
    /** Times it was continued by itself after the process ended (at most once: never a crash loop). */
    val resumes: Int = 0,
    /** *OK* on its card: the card stays away, the row still offers *Continue*. */
    val dismissed: Boolean = false,
    val refusedIn: String = "",
    /** The app version in which CareLink gave no report with automatic insulin dose by dose ([CareLinkOnline.totals]). */
    val totalsIn: String = "",
    /** The days asked for (ISO), before CareLink's own range clipped them: settled once done ([HistoryFill.settle]). */
    val askedFirst: String = "",
    val askedLast: String = "",
    /** The automatic fill's memory (#299): kept when an import ends. */
    val fill: FillMemory = FillMemory(),
) {
    val open: Boolean get() = first.isNotEmpty()

    /** No import open: what outlives one (the refusal, the automatic fill's memory). */
    fun closed(): CareLinkImportProgress = CareLinkImportProgress(refusedIn = refusedIn, totalsIn = totalsIn, fill = fill)

    fun windows(): List<ReportWindow> =
        if (open) CareLinkReports.windows(LocalDate.parse(first), LocalDate.parse(last)) else emptyList()

    /** What the card and the row say of it. */
    fun progress(): OnlineProgress? {
        if (!open) return null
        val w = windows()
        val f = LocalDate.parse(first)
        val l = LocalDate.parse(last)
        val days = (l.toEpochDay() - f.toEpochDay() + 1).toInt()
        val doneDays = if (done == 0) 0 else (l.toEpochDay() - w[minOf(done, w.size) - 1].first.toEpochDay() + 1).toInt()
        return OnlineProgress(doneDays, days, since.takeIf { it.isNotEmpty() }?.let(LocalDate::parse))
    }

    /** Windows are left to ask for. */
    val unfinished: Boolean get() = open && done < windows().size
}

/** Why the online import stopped. */
class CareLinkStop(
    val why: ImportFailure,
) : Exception(why.toString())

/**
 * One online import's calls (docs/52 "Online"): the MiniMed source's session borrowed through
 * [CareLinkAccount.session] (its single-flight refresh, never a sign-in, never [CareLinkAccount.call]: a refused report
 * call must never mark the source signed out), each call's answer acted on as `carelink-reports.json` says:
 * one refresh per import on a 401, then a 401 is a refusal; 429 / 503 waits for `Retry-After` (else [busyWaitS], at most
 * [MAX_WAIT_S]) up to [RETRIES] times; a lost network waits for it to come back (at most [networkWaitMs]); reportStatus
 * polled with a growing wait for at most 90 s. Throws [CareLinkStop].
 */
class CareLinkOnline(
    private val account: CareLinkAccount,
    private val network: NetworkState,
    private val clock: Clock,
    private val io: CoroutineDispatcher,
    private val log: (String) -> Unit,
    private val pause: suspend (Long) -> Unit,
    private val busyWaitS: Long = 30,
    private val networkWaitMs: Long = 5 * 60_000L,
) {
    private val reports = CareLinkReports(account.api)
    private var access = ""
    private var origin = ""
    private var refreshed = false

    /**
     * Ask for automatic insulin as daily totals only. Dose by dose is asked first (the pump's history then has it, docs/52
     * "The pump's history in a report"); the first report CareLink won't make or that isn't its export turns this on.
     */
    var totals = false

    /** Told what the import waits on. */
    var waiting: (OnlineWait) -> Unit = {}

    /** The session and the patient id: throws when there's no working session. */
    suspend fun begin(): String {
        refreshed = false
        var lost = 0
        while (true) {
            when (val s = account.session()) {
                is CareLinkSession.Ready -> {
                    if (s.account.carePartner) throw CareLinkStop(ImportFailure.Refused)
                    access = s.account.access
                    origin = CareLinkReports.origin(s.account.region.careLink) ?: throw CareLinkStop(ImportFailure.Refused)
                    break
                }

                CareLinkSession.SignedOut -> {
                    throw CareLinkStop(ImportFailure.SignedOut)
                }

                CareLinkSession.Retired -> {
                    throw CareLinkStop(ImportFailure.Refused)
                }

                is CareLinkSession.RateLimited -> {
                    throw CareLinkStop(ImportFailure.Unavailable)
                }

                CareLinkSession.Failed -> {
                    if (++lost > RETRIES || !waitForNetwork()) throw CareLinkStop(ImportFailure.Unavailable)
                }
            }
        }
        val me = ask("users/me") { reports.me(origin, it) }
        return CareLinkReports.patientId(me)
            ?: throw CareLinkStop(ImportFailure.Refused).also { log("import carelink: users/me without an id") }
    }

    /** CareLink's first and last days with data (null where it doesn't say: the whole period is asked). */
    suspend fun range(): Pair<LocalDate?, LocalDate?> =
        try {
            CareLinkReports.range(ask("snapshotTimelinesRange") { reports.range(origin, it) })
        } catch (e: CareLinkStop) {
            // only the availability: the reports themselves say whether they're refused
            if (e.why == ImportFailure.Refused) null to null else throw e
        }

    /** One window's CSV, automatic insulin dose by dose while CareLink gives it ([totals]). */
    suspend fun window(
        patientId: String,
        w: ReportWindow,
    ): String {
        if (!totals) {
            try {
                val csv = report(patientId, w, totals = false)
                if (CareLinkCsv.isCareLink(csv) || emptyReport(csv)) return csv
                log("import carelink: no export with every automatic dose")
            } catch (e: CareLinkStop) {
                if (e.why != ImportFailure.Refused && e.why != ImportFailure.TooSlow && e.why != ImportFailure.Unavailable) throw e
                log("import carelink: no report with every automatic dose")
            }
            totals = true
            waiting(OnlineWait.None)
        }
        return report(patientId, w, totals = true)
    }

    /** One report: generateReport, reportStatus until READY, reportCsv. */
    private suspend fun report(
        patientId: String,
        w: ReportWindow,
        totals: Boolean,
    ): String {
        val body = CareLinkReports.body(patientId, w, clock.now().atZone(clock.zone).toOffsetDateTime(), totals)
        val uuid =
            CareLinkReports.uuid(ask("generateReport") { reports.generate(origin, body, it) })
                ?: throw CareLinkStop(ImportFailure.Refused).also { log("import carelink: generateReport without a uuid") }
        waiting(OnlineWait.Preparing)
        var ready = false
        for (wait in listOf(0L) + CareLinkReports.pollWaits()) {
            if (wait > 0) pause(wait)
            when (CareLinkReports.status(ask("reportStatus") { reports.status(origin, uuid, it) })) {
                ReportStatus.Ready -> {
                    ready = true
                    break
                }

                ReportStatus.Failed -> {
                    log("import carelink: report failed")
                    throw CareLinkStop(ImportFailure.TooSlow)
                }

                ReportStatus.Waiting -> {}
            }
        }
        if (!ready) {
            log("import carelink: report not ready in time")
            throw CareLinkStop(ImportFailure.TooSlow)
        }
        val csv = ask("reportCsv") { reports.csv(origin, uuid, it) }
        waiting(OnlineWait.None)
        return csv
    }

    /** One call with the session's token, its answer acted on; the body when it's ok. */
    private suspend fun ask(
        name: String,
        call: (String) -> ReportAnswer,
    ): String {
        var busy = 0
        var lost = 0
        while (true) {
            val token = access
            when (val a = withContext(io) { call(token) }) {
                is ReportAnswer.Ok -> {
                    return a.body
                }

                ReportAnswer.Expired -> {
                    if (refreshed) {
                        // a fresh token refused too: the report API doesn't take it (the session itself is fine)
                        log("import carelink: $name refused a fresh token")
                        throw CareLinkStop(ImportFailure.Refused)
                    }
                    refreshed = true
                    access =
                        when (val s = account.session(refused = token)) {
                            is CareLinkSession.Ready -> s.account.access
                            CareLinkSession.SignedOut -> throw CareLinkStop(ImportFailure.SignedOut)
                            CareLinkSession.Retired -> throw CareLinkStop(ImportFailure.Refused)
                            else -> throw CareLinkStop(ImportFailure.Unavailable)
                        }
                }

                ReportAnswer.Refused -> {
                    log("import carelink: $name refused")
                    throw CareLinkStop(ImportFailure.Refused)
                }

                is ReportAnswer.Busy -> {
                    if (++busy > RETRIES) throw CareLinkStop(ImportFailure.Unavailable)
                    val waitS = (a.retryAfterS ?: busyWaitS).coerceIn(1, MAX_WAIT_S)
                    log("import carelink: $name busy, waiting ${waitS}s")
                    waiting(OnlineWait.Busy)
                    pause(waitS * 1000)
                    waiting(OnlineWait.None)
                }

                ReportAnswer.Down -> {
                    log("import carelink: $name down")
                    throw CareLinkStop(ImportFailure.Unavailable)
                }

                ReportAnswer.NoAnswer -> {
                    if (++lost >
                        RETRIES
                    ) {
                        throw CareLinkStop(ImportFailure.Network(if (network.online()) Trouble.CantConnect else Trouble.NoInternet))
                    }
                    if (!waitForNetwork()) throw CareLinkStop(ImportFailure.Network(Trouble.NoInternet))
                    if (network.online()) pause(LOST_WAIT_MS * lost)
                }
            }
        }
    }

    /** Online now, or once it comes back within [networkWaitMs]; false when it didn't. */
    private suspend fun waitForNetwork(): Boolean {
        if (network.online()) return true
        waiting(OnlineWait.Network)
        val back = withTimeoutOrNull(networkWaitMs) { network.back.first() } != null || network.online()
        waiting(OnlineWait.None)
        return back
    }

    companion object {
        /** A report of days without data: nothing, or CareLink's header block without a section. */
        fun emptyReport(text: String): Boolean {
            val t = text.removePrefix("\uFEFF").trim()
            return t.isEmpty() || (t.trimStart('"').startsWith("Last Name") && !CareLinkCsv.isCareLink(t))
        }

        const val RETRIES = 3
        const val MAX_WAIT_S = 120L
        const val LOST_WAIT_MS = 5_000L

        /** A pause between windows (one report at a time, never a burst). */
        const val BETWEEN_MS = 1_000L
    }
}
