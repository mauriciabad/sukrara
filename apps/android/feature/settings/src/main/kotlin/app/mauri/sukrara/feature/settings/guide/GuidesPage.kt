// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.guide

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.designsystem.rows.CardRow
import app.mauri.sukrara.designsystem.rows.ROW_TAG
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.feature.settings.ExamplePicture
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.feature.settings.SettingsPage
import app.mauri.sukrara.graph.ExampleCard
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.core.designsystem.R as DsR

/**
 * Settings › Guides: what teaches Sukrara, one big card per guide, in a list. The first: *What the symbols mean*
 * ([GuideContent]), under the made-up day it explains, with the person's own settings ([config]) and, for a pump user, the
 * pump's part ([pump]).
 */
@Composable
fun GuidesContent(
    pump: Boolean,
    config: GraphConfig,
    openSymbols: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) = SettingsPage(stringResource(R.string.st_guides_title), onBack, modifier) {
    GuideCard(stringResource(DsR.string.ds_guide_title), stringResource(R.string.st_guide_summary), openSymbols) {
        ExamplePicture(ExampleCard.Card(pump), config, Modifier.fillMaxWidth(), MaterialTheme.colorScheme.surfaceBright)
    }
}

/** One guide: its [picture] (decorative: the words under it say what it is), its [title] and what it teaches. */
@Composable
private fun GuideCard(
    title: String,
    summary: String,
    open: () -> Unit,
    picture: @Composable () -> Unit,
) = SettingsGroup {
    // a row of the page for the search and its tests, as any other
    CardRow(Modifier.testTag(ROW_TAG).clickable(role = Role.Button, onClick = open), title = title) {
        picture()
        Text(title, Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleLarge)
        Text(summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
