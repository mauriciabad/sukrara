// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.rows

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.designsystem.R
import app.mauri.sukrara.designsystem.haptics.rememberHaptics
import com.android.settingslib.spa.framework.compose.HighlightSurface
import com.android.settingslib.spa.framework.theme.SettingsShape
import com.android.settingslib.spa.widget.ui.SettingsBody
import com.android.settingslib.spa.widget.ui.SettingsTitle

/** A drawing of what a person wears (a sensor, an infusion set): decorative, the words beside it name it. */
@Composable
fun LookImage(
    @DrawableRes look: Int,
    size: Dp,
    modifier: Modifier = Modifier,
) = Image(painterResource(look), contentDescription = null, modifier = modifier.size(size))

/**
 * An option of a list told apart by its drawing (which sensor, which infusion set): a button, as [ChoiceRow], whose
 * picture is 56 dp (SPA's row gives an icon 40). [tag] stands beside the [title], or under it when the line is full;
 * [tagDescription] is what TalkBack says for it. [inUse]: the one in effect. Put the rows in a [SettingsGroup].
 */
@Composable
fun LookRow(
    @DrawableRes look: Int,
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    tag: String? = null,
    tagDescription: String? = tag,
    inUse: Boolean = false,
) {
    val haptics = rememberHaptics()
    val state = listOfNotNull(stringResource(R.string.ds_in_use).takeIf { inUse }, tagDescription).joinToString()
    val shape = SettingsShape.CornerExtraSmall2
    Box(modifier.testTag(ROW_TAG)) {
        // a search result for the row flashes it, as SPA's own rows
        HighlightSurface(title, MaterialTheme.colorScheme.groupCard, shape, Modifier.fillMaxWidth().clip(shape)) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button) {
                        haptics.tick()
                        onClick()
                    }.semantics(mergeDescendants = true) { if (state.isNotEmpty()) stateDescription = state }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                LookImage(look, 56.dp)
                Column(Modifier.weight(1f)) {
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
                ChoiceMark(inUse)
            }
        }
    }
}

/**
 * The top of a page about what a person wears: its drawing at 96 dp, the one thing to know in large ([headline]: *9 days
 * left*), its [name] (with a [tag]), when it ends ([detail]) and the page's one [action]. The state stays in words: the
 * drawing never changes with it. One row of a [SettingsGroup], flashed by a
 * search result for its action.
 */
@Composable
fun WornCard(
    @DrawableRes look: Int,
    headline: String,
    modifier: Modifier = Modifier,
    name: String? = null,
    tag: String? = null,
    detail: String? = null,
    action: Pair<String, () -> Unit>? = null,
) = CardRow(modifier, title = action?.first) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        LookImage(look, 96.dp)
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(headline, style = MaterialTheme.typography.titleLarge)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                name?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
                tag?.let { RowTag(it) }
            }
            detail?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
    action?.let { (label, onClick) ->
        Button(onClick, Modifier.fillMaxWidth().padding(top = 8.dp)) { Text(label, textAlign = TextAlign.Center) }
    }
}
