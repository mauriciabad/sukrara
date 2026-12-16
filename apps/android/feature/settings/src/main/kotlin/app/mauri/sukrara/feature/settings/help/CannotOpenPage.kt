// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.help

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.designsystem.banner.NoticeCard
import app.mauri.sukrara.designsystem.banner.NoticeDefaults
import app.mauri.sukrara.designsystem.banner.NoticeTone
import app.mauri.sukrara.designsystem.icons.Service
import app.mauri.sukrara.designsystem.icons.ServiceIcon
import app.mauri.sukrara.designsystem.rows.FooterText
import app.mauri.sukrara.designsystem.rows.InfoRow
import app.mauri.sukrara.designsystem.rows.NavigationRow
import app.mauri.sukrara.designsystem.rows.SettingsChrome
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.core.designsystem.R as DsR

/** What the page that opens when Sukrara can't offers; *Try again* opens Sukrara the normal way. */
class CannotOpenActions(
    val tryAgain: () -> Unit,
    val report: () -> Unit,
    val update: () -> Unit,
    val freeSpace: () -> Unit,
)

/**
 * *Sukrara can't open* (#312), in the help process, so it opens whatever fails in the app: first not to rely on Sukrara
 * and where to look instead, then trying again, telling us, and looking for a fix. [full]: the phone's storage is full,
 * the one cause the person can mend. No *App info*: what it adds is *Uninstall* and *Clear storage*.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CannotOpenContent(
    follower: Boolean,
    full: Boolean,
    actions: CannotOpenActions,
    modifier: Modifier = Modifier,
) = SettingsChrome {
    Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.verticalScroll(rememberScrollState()).safeDrawingPadding().padding(vertical = 24.dp)) {
            ServiceIcon(Service.Sukrara, Modifier.padding(horizontal = 24.dp).size(56.dp))
            Text(
                stringResource(R.string.st_crash_title),
                Modifier.padding(horizontal = 24.dp, vertical = 12.dp).semantics { heading() },
                // as every page's title
                style = MaterialTheme.typography.displaySmallEmphasized,
            )
            NoticeCard(
                stringResource(if (follower) R.string.st_crash_rely_follower else R.string.st_crash_rely_text),
                Modifier.padding(NoticeDefaults.PageMargins),
                title = stringResource(R.string.st_crash_rely),
                tone = NoticeTone.Error,
                icon = DsR.drawable.ds_ic_warning,
            )
            if (full) {
                Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp)) {
                    Text(stringResource(R.string.st_crash_full), style = MaterialTheme.typography.titleMedium)
                    Text(
                        stringResource(R.string.st_crash_full_text),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (full) Main(R.string.st_crash_free, actions.freeSpace) else Main(R.string.st_crash_try, actions.tryAgain)
                if (full) Second(R.string.st_crash_try, actions.tryAgain)
                Second(DsR.string.ds_report_problem_action, actions.report)
            }
            SettingsGroup {
                // advice: no app can restart the phone
                InfoRow(
                    stringResource(R.string.st_crash_restart),
                    summary = stringResource(R.string.st_crash_restart_summary),
                    icon = DsR.drawable.ds_ic_restart_alt,
                )
                NavigationRow(
                    stringResource(R.string.st_crash_update),
                    actions.update,
                    summary = stringResource(R.string.st_crash_update_summary),
                    icon = DsR.drawable.ds_ic_download,
                )
            }
            FooterText(stringResource(R.string.st_crash_keep))
        }
    }
}

/** Buttons the width of the page, a little taller than Material's: the two things to do here. */
private val TALL = PaddingValues(horizontal = 24.dp, vertical = 16.dp)

@Composable
private fun Main(
    text: Int,
    onClick: () -> Unit,
) = Button(onClick, Modifier.fillMaxWidth(), contentPadding = TALL) { Text(stringResource(text)) }

@Composable
private fun Second(
    text: Int,
    onClick: () -> Unit,
) = FilledTonalButton(onClick, Modifier.fillMaxWidth(), contentPadding = TALL) { Text(stringResource(text)) }
