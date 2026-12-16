// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.sensor.move

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.mauri.sukrara.core.model.LibreAppHere
import app.mauri.sukrara.core.model.MoveBackRules
import app.mauri.sukrara.core.model.MoveProgress
import app.mauri.sukrara.core.model.MoveRow
import app.mauri.sukrara.designsystem.banner.NoticeCard
import app.mauri.sukrara.designsystem.banner.NoticeTone
import app.mauri.sukrara.designsystem.haptics.rememberHaptics
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.motion.Motion
import app.mauri.sukrara.designsystem.openPage
import app.mauri.sukrara.designsystem.rows.SettingsScaffoldPage
import app.mauri.sukrara.designsystem.rows.StepRow
import app.mauri.sukrara.feature.sensor.R

/**
 * *Move to the Libre app* (#272, docs/44 "The way back"): from Settings › Sensor, *Where it comes from* → *LibreLinkUp*
 * while a Libre 3 is read here, *Your sensor is in two apps* and an ended sensor. [onTakeBack] opens the takeover (the
 * new-sensor flow); [onSeeHere] LibreLinkUp's Connect (*See your glucose here too*, without LibreLinkUp).
 */
@Composable
fun MoveBackRoute(
    viewModel: MoveBackViewModel,
    onBack: () -> Unit,
    onSeeHere: () -> Unit,
) {
    val ui by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    MoveBackPage(
        ui = ui ?: return,
        onBack = onBack,
        onMove = viewModel::move,
        onDone = {
            viewModel.done()
            onBack()
        },
        onOpenLibreApp =
            ui?.appPackage?.let { pkg ->
                context.packageManager.getLaunchIntentForPackage(pkg)?.let { intent ->
                    { context.openPage(intent) }
                }
            },
        onSeeHere = onSeeHere,
    )
}

/** Stateless (the gallery renders it). */
@Composable
fun MoveBackPage(
    ui: MoveBackUi,
    onBack: () -> Unit,
    onMove: () -> Unit,
    onDone: () -> Unit,
    onOpenLibreApp: (() -> Unit)?,
    onSeeHere: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val reduced = LocalReducedMotion.current
    val haptics = rememberHaptics()
    SettingsScaffoldPage(stringResource(R.string.move_title), onBack, modifier) {
        AnimatedContent(ui.progress.moved, transitionSpec = { Motion.fadeThrough(reduced) }, label = "move") { moved ->
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!moved) {
                    Before(ui) {
                        haptics.confirm()
                        onMove()
                    }
                } else {
                    After(ui.progress, ui.app, onOpenLibreApp, onSeeHere, onDone)
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.Before(
    ui: MoveBackUi,
    onMove: () -> Unit,
) {
    val body = MaterialTheme.typography.bodyLarge
    Text(stringResource(if (ui.newSensor) R.string.move_intro_new_sensor else R.string.move_intro), style = body)
    Text(stringResource(if (ui.llu) R.string.move_with_llu else R.string.move_without_llu), style = body)
    Text(stringResource(R.string.move_history_stays), style = body)
    if (ui.signIn && !ui.newSensor) Text(stringResource(R.string.move_sign_in_ahead), style = body)
    if (ui.app == LibreAppHere.LibreNew && !ui.newSensor) {
        NoticeCard(stringResource(R.string.move_new_libre_app), tone = NoticeTone.Warning)
    }
    if (ui.waitFirst && !ui.newSensor) NoticeCard(stringResource(R.string.move_wait_in_range), tone = NoticeTone.Warning)
    Button(onMove, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("move-go")) { Text(stringResource(R.string.move_title)) }
}

@Composable
private fun ColumnScope.After(
    p: MoveProgress,
    app: LibreAppHere,
    onOpenLibreApp: (() -> Unit)?,
    onSeeHere: () -> Unit,
    onDone: () -> Unit,
) {
    val open = onOpenLibreApp?.let { stringResource(R.string.move_open_libre_app) to it }
    for (row in MoveBackRules.rows(p)) {
        val done = MoveBackRules.ticked(p, row)
        when (row) {
            MoveRow.LetGo -> {
                StepRow(stringResource(R.string.move_row_let_go), null, done)
            }

            MoveRow.Scan -> {
                when {
                    p.newSensor -> {
                        StepRow(
                            stringResource(R.string.move_row_start_new),
                            stringResource(R.string.move_row_start_new_text),
                            done,
                            action = open,
                        )
                    }

                    app == LibreAppHere.None -> {
                        StepRow(
                            stringResource(R.string.move_row_install),
                            stringResource(R.string.move_row_install_text, p.email),
                            done,
                        )
                    }

                    else -> {
                        StepRow(stringResource(R.string.move_row_scan), stringResource(R.string.move_row_scan_text), done, action = open)
                    }
                }
            }

            MoveRow.SignIn -> {
                StepRow(stringResource(R.string.move_row_sign_in), stringResource(R.string.move_row_sign_in_text, p.email), done)
            }

            MoveRow.LibreLinkUp -> {
                StepRow(stringResource(R.string.move_row_llu), null, done)
            }
        }
    }
    if (!p.viaLlu) {
        Text(
            stringResource(R.string.move_see_here_text),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onSeeHere, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.move_see_here)) }
    }
    Text(
        stringResource(R.string.move_come_back),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp),
    )
    Button(onDone, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("move-done")) { Text(stringResource(R.string.move_done)) }
}
