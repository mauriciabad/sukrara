// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.rows

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.designsystem.R
import app.mauri.sukrara.designsystem.haptics.rememberHaptics
import com.android.settingslib.spa.framework.compose.HighlightSurface
import com.android.settingslib.spa.framework.theme.SettingsShape
import com.android.settingslib.spa.widget.ui.SettingsBody
import com.android.settingslib.spa.widget.ui.SettingsTitle

/**
 * An option of Settings › Source's lists (a pump, a sensor, an app, an account), as [LookRow] with a 40 dp picture: the
 * [tag] stands beside the title, under it when the line is full, so the texts keep the row's width. [inUse]: the one in
 * effect, with its mark. [selected] not null: one of a radio group whose answer waits for the page's button, so it is a
 * radio button and nothing happens yet. [greyed] writes its reason under the summary, not dimmed; a tap says it.
 */
@Composable
fun PickRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    tag: String? = null,
    inUse: Boolean = false,
    selected: Boolean? = null,
    greyed: Greyed? = null,
    leading: @Composable () -> Unit,
) {
    val haptics = rememberHaptics()
    val grey = rowGrey(greyed)
    val state = listOfNotNull(stringResource(R.string.ds_in_use).takeIf { inUse }, tag).joinToString()
    val shape = SettingsShape.CornerExtraSmall2
    val tap = {
        haptics.tick()
        onClick()
    }
    val press =
        when {
            selected != null -> Modifier.selectable(selected, enabled = grey.usable, role = Role.RadioButton, onClick = tap)
            grey.usable -> Modifier.clickable(role = Role.Button, onClick = tap)
            else -> Modifier
        }
    Greyable(greyed, modifier.testTag(ROW_TAG)) { usable ->
        HighlightSurface(title, MaterialTheme.colorScheme.groupCard, shape, Modifier.fillMaxWidth().clip(shape)) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .then(press)
                    .semantics(mergeDescendants = true) { if (state.isNotEmpty()) stateDescription = state }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val dim = if (usable) Modifier else Modifier.alpha(DIM)
                if (selected != null) RadioButton(selected, onClick = null, modifier = dim, enabled = usable)
                Box(dim.size(40.dp), contentAlignment = Alignment.Center) { leading() }
                Column(Modifier.weight(1f)) {
                    Column(dim) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            itemVerticalAlignment = Alignment.CenterVertically,
                        ) {
                            SettingsTitle(title)
                            tag?.let { RowTag(it, Modifier.clearAndSetSemantics {}) }
                        }
                        summary?.let { SettingsBody(it) }
                    }
                    // the reason is what the person came for: never dimmed, read once (the tap's own semantics say it)
                    if (grey.written) Box(Modifier.padding(top = 4.dp).clearAndSetSemantics {}) { SettingsBody(grey.why!!.reason) }
                }
                ChoiceMark(inUse)
            }
        }
    }
}

/** Material's disabled content. */
private const val DIM = 0.38f
