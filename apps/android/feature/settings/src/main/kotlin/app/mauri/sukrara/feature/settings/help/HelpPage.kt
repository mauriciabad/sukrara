// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.help

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.mauri.sukrara.designsystem.rows.Category
import app.mauri.sukrara.designsystem.rows.CategoryIcon
import app.mauri.sukrara.designsystem.rows.FooterText
import app.mauri.sukrara.designsystem.rows.NavigationRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.feature.settings.SettingsPage
import app.mauri.sukrara.feature.settings.search.Section
import app.mauri.sukrara.feature.settings.search.SectionIcon
import app.mauri.sukrara.graph.ClockText
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import app.mauri.sukrara.core.designsystem.R as DsR

/** What is left of a report or an idea: when it was last changed, and whether it was handed to another app already. */
data class DraftRow(
    val at: Instant,
    val handed: Boolean,
)

/** Where *Help and feedback*'s rows go. */
class HelpActions(
    val report: () -> Unit,
    val idea: () -> Unit,
    val reliability: () -> Unit,
    val guides: () -> Unit,
)

/**
 * Settings › Help and feedback (#312): report a problem and suggest an idea (a draft left halfway is named on its row),
 * then the two pages that answer most questions, and what this isn't for.
 */
@Composable
fun HelpContent(
    problem: DraftRow?,
    idea: DraftRow?,
    actions: HelpActions,
    now: Instant,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    SettingsPage(stringResource(R.string.st_help_title), onBack) {
        SettingsGroup {
            NavigationRow(
                stringResource(DsR.string.ds_report_problem),
                actions.report,
                summary = problem?.words(context, now) ?: stringResource(R.string.st_help_report_summary),
                leading = { CategoryIcon(DsR.drawable.ds_ic_bug_report, Category.Blue) },
            )
            NavigationRow(
                stringResource(R.string.st_help_idea),
                actions.idea,
                summary = idea?.words(context, now) ?: stringResource(R.string.st_help_idea_summary),
                leading = { CategoryIcon(DsR.drawable.ds_ic_lightbulb, Category.Orange) },
            )
        }
        SettingsGroup {
            NavigationRow(
                stringResource(R.string.st_reliability_title),
                actions.reliability,
                summary = stringResource(R.string.st_help_reliability_summary),
                leading = { SectionIcon(Section.Reliability) },
            )
            NavigationRow(
                stringResource(R.string.st_guides_title),
                actions.guides,
                summary = stringResource(R.string.st_guides_summary),
                leading = { SectionIcon(Section.Guides) },
            )
        }
        FooterText(stringResource(R.string.st_help_not_medical))
    }
}

private fun DraftRow.words(
    context: Context,
    now: Instant,
): String =
    if (handed) {
        context.getString(R.string.st_help_sent)
    } else {
        context.getString(R.string.st_help_draft, whenWords(context, at, now, start = false))
    }

/** "today at 3:20", "yesterday at 3:20" or "12 Dec 3:20"; [start]: as the first words of a line. */
fun whenWords(
    context: Context,
    at: Instant,
    now: Instant,
    start: Boolean,
    zone: ZoneId = ZoneId.systemDefault(),
): String {
    val time = ClockText.time(at.epochSecond, zone = zone)
    val today = if (start) R.string.st_help_today_start else R.string.st_help_today
    val yesterday = if (start) R.string.st_help_yesterday_start else R.string.st_help_yesterday
    return when (ChronoUnit.DAYS.between(at.atZone(zone).toLocalDate(), now.atZone(zone).toLocalDate())) {
        0L -> context.getString(today, time)
        1L -> context.getString(yesterday, time)
        else -> ClockText.dayTime(at.epochSecond, zone = zone)
    }
}
