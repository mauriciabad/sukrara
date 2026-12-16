// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.support

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.mauri.sukrara.core.designsystem.R
import app.mauri.sukrara.core.model.NavTargets
import app.mauri.sukrara.core.model.support.ReportPlace
import app.mauri.sukrara.designsystem.openPage
import app.mauri.sukrara.designsystem.rows.NavigationRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup

/** Opens *Report a problem* (#312) from anywhere in the app; [crash]: about the last crash. */
fun Context.reportProblem(
    place: ReportPlace = ReportPlace.App,
    crash: Boolean = false,
) {
    openPage(
        Intent(NavTargets.ACTION_REPORT)
            .setClassName(packageName, NavTargets.HELP_ACTIVITY)
            .putExtra(NavTargets.EXTRA_REPORT_PLACE, place.name)
            .putExtra(NavTargets.EXTRA_REPORT_CRASH, crash)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
}

/** Opens *Suggest an idea*. */
fun Context.suggestIdea() {
    openPage(Intent(NavTargets.ACTION_IDEA).setClassName(packageName, NavTargets.HELP_ACTIVITY).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** The last row of a widget's and a watch's own page: *Report a problem*, with its [place] chosen. */
@Composable
fun ReportProblemGroup(place: ReportPlace) {
    val context = LocalContext.current
    SettingsGroup {
        NavigationRow(
            stringResource(R.string.ds_report_problem),
            { context.reportProblem(place) },
            icon = R.drawable.ds_ic_bug_report,
        )
    }
}
