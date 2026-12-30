// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.history

import app.mauri.sukrara.core.data.carelink.CareLinkReports
import app.mauri.sukrara.core.data.carelink.ReportWindow
import app.mauri.sukrara.core.data.history.FillMemory
import app.mauri.sukrara.core.data.history.HistoryFill
import kotlinx.serialization.Serializable
import java.time.LocalDate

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
