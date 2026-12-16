// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.source

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.designsystem.R
import app.mauri.sukrara.designsystem.haptics.rememberHaptics

/**
 * THE question whose data something is, when no account or address says it: another Nightscout site, another source of
 * someone else's ([onSame] keeps the history on this phone, [onAnother] goes on to what is deleted), or a pump
 * ([WhosePumpDialog]). *Cancel*, Back or a tap outside changes nothing: a pump stays hidden.
 */
@Composable
fun SamePersonDialog(
    title: String,
    text: String,
    same: String,
    another: String,
    onSame: () -> Unit,
    onAnother: () -> Unit,
    onCancel: () -> Unit,
) {
    val haptics = rememberHaptics()
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(text)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        haptics.confirm()
                        onSame()
                    }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(same) }
                    OutlinedButton(onClick = onAnother, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(another) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.ds_cancel)) } },
    )
}
