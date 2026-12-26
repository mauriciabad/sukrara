// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.sharing.setup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.designsystem.haptics.rememberHaptics
import app.mauri.sukrara.designsystem.sheet.SukraraSheet
import app.mauri.sukrara.designsystem.source.DirectReadExplainer
import app.mauri.sukrara.feature.sharing.R
import app.mauri.sukrara.core.designsystem.R as DsR

/**
 * *Read your sensor directly?* (the owner, 2026-12-03): *LibreLinkUp* picked for your own glucose while Sukrara could
 * read the sensor itself ([DirectUi.worth]), or *Compare with LibreLinkUp* under the picker. The app's sheet with THE
 * explainer ([DirectReadExplainer]: the two paths drawn, then what reading directly keeps and why it is safe to try)
 * and the two choices, full width so the largest font wraps: **Read it directly** (the sensor picked, its step
 * follows; confirm haptic) or *Use LibreLinkUp* (the pick goes on, not asked again in this visit). Swiped away or Back:
 * the picker as it was, nothing changed.
 */
@Composable
internal fun DirectReadSheet(
    libreApp: String?,
    onDirect: () -> Unit,
    onLlu: () -> Unit,
    onDismiss: () -> Unit,
) {
    SukraraSheet(onDismiss) {
        DirectReadContent(libreApp, onDirect, onLlu)
    }
}

/** The sheet's content (the gallery renders it without the sheet's window). */
@Composable
internal fun DirectReadContent(
    libreApp: String?,
    onDirect: () -> Unit,
    onLlu: () -> Unit,
    modifier: Modifier = Modifier,
    /** Screenshots: the explainer's drops held this many ms after they left. */
    stillAt: Float? = null,
) {
    val haptics = rememberHaptics()
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
            stringResource(R.string.sh_direct_title),
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.headlineSmall,
        )
        DirectReadExplainer(libreAppPackage = libreApp, stillAt = stillAt)
        Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                {
                    haptics.confirm()
                    onDirect()
                },
                Modifier.fillMaxWidth().heightIn(min = 48.dp),
                contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
            ) {
                Icon(painterResource(DsR.drawable.ds_ic_dia_sensor), contentDescription = null, Modifier.size(ButtonDefaults.IconSize))
                Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                Text(stringResource(R.string.sh_direct_read), textAlign = TextAlign.Center)
            }
            OutlinedButton(onLlu, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(stringResource(R.string.sh_direct_keep_llu), textAlign = TextAlign.Center)
            }
        }
    }
}

/** *Compare with LibreLinkUp* under the source picker: the same sheet, opened before picking. */
@Composable
internal fun CompareDirectButton(onClick: () -> Unit) {
    TextButton(onClick, Modifier.heightIn(min = 48.dp)) {
        Icon(painterResource(DsR.drawable.ds_ic_sync_alt), contentDescription = null, Modifier.size(ButtonDefaults.IconSize))
        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
        Text(stringResource(R.string.sh_direct_compare))
    }
}
