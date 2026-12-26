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
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.designsystem.R
import app.mauri.sukrara.designsystem.haptics.rememberHaptics
import com.android.settingslib.spa.framework.compose.HighlightSurface
import com.android.settingslib.spa.framework.theme.SettingsOpacity.alphaForEnabled
import com.android.settingslib.spa.framework.theme.SettingsShape
import com.android.settingslib.spa.widget.ui.SettingsBody
import com.android.settingslib.spa.widget.ui.SettingsTitle

/** A drawing of what a person wears (a sensor, an infusion set): decorative, the words beside it name it. */
@Composable
fun LookImage(
    @DrawableRes look: Int,
    size: Dp,
    modifier: Modifier = Modifier,
) = Image(painterResource(look), contentDescription = null, modifier = modifier.size(size).testTag(lookTag(look)))

/** The test tag of a [LookImage] (tests check which row carries which drawing). */
fun lookTag(
    @DrawableRes look: Int,
) = "look:$look"

/**
 * An option of a list told apart by its drawing (which sensor, which infusion set): a button, as [ChoiceRow], whose
 * picture is 56 dp (SPA's row gives an icon 40). [tag] stands beside the [title], or under it when the line is full;
 * [tagDescription] is what TalkBack says for it. [inUse]: the one in effect. [spoken]: what TalkBack calls it where the
 * [title] needs its group's to be told apart ("Blue"). Put the rows in a [SettingsGroup].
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
    spoken: String? = null,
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
                    }.semantics(mergeDescendants = true) {
                        if (state.isNotEmpty()) stateDescription = state
                        spoken?.let { contentDescription = it }
                    }.padding(horizontal = 16.dp, vertical = 8.dp),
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
                        if (spoken == null) SettingsTitle(title) else Box(Modifier.clearAndSetSemantics {}) { SettingsTitle(title) }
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
 * What a worn thing does or has left now, as [WornHeader] says it under its name: the [picture] the card gives it and its
 * words, in the card's own colour for it ([color], null = the text's). [quiet]: nothing to look at (auto mode on).
 */
class WornState(
    val text: String,
    val color: Color? = null,
    val quiet: Boolean = false,
    val picture: (@Composable () -> Unit)? = null,
)

/**
 * The top of a page about what a person wears (#315: an infusion set, a sensor, a pump): its drawing at 96 dp ([look]), what
 * it is in large ([title], with a [tag]), smaller its [state], smallest a date or its data's age ([detail]). What the page
 * is about comes first, its momentary state second; the drawing never changes with it. Not [usable]: greyed.
 */
@Composable
fun WornHeader(
    title: String,
    modifier: Modifier = Modifier,
    tag: String? = null,
    state: WornState? = null,
    detail: String? = null,
    usable: Boolean = true,
    look: @Composable () -> Unit,
) = Row(
    modifier.alphaForEnabled(usable).semantics(mergeDescendants = true) {},
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(16.dp),
) {
    look()
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            // a long name in two even lines, never a last word alone nor a brand cut in two ("FreeStyle Li-bre")
            Text(title, style = MaterialTheme.typography.titleLarge.copy(lineBreak = LineBreak.Heading, hyphens = Hyphens.None))
            tag?.let { RowTag(it) }
        }
        state?.let { StateLine(it) }
        detail?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
private fun StateLine(state: WornState) =
    Row(
        Modifier.padding(vertical = if (state.picture != null) 2.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val ink = state.color ?: if (state.quiet) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
        CompositionLocalProvider(LocalContentColor provides ink) {
            state.picture?.invoke()
            Text(state.text, style = MaterialTheme.typography.bodyLarge)
        }
    }

/**
 * [WornHeader] as one row of a [SettingsGroup], with the page's one [action], flashed by a search result for it. [open]: the
 * card is a button too, spoken as its first.
 */
@Composable
fun WornCard(
    @DrawableRes look: Int,
    title: String,
    modifier: Modifier = Modifier,
    tag: String? = null,
    state: WornState? = null,
    detail: String? = null,
    action: Pair<String, () -> Unit>? = null,
    open: Pair<String, () -> Unit>? = null,
) = CardRow(
    open?.let { (label, onClick) ->
        modifier.clip(SettingsShape.CornerExtraSmall2).clickable(onClickLabel = label, role = Role.Button, onClick = onClick)
    } ?: modifier,
    title = action?.first,
) {
    WornHeader(title, tag = tag, state = state, detail = detail) { LookImage(look, WORN_LOOK) }
    action?.let { (label, onClick) ->
        Button(onClick, Modifier.fillMaxWidth().padding(top = 8.dp)) { Text(label, textAlign = TextAlign.Center) }
    }
}

/** The size of the drawing in [WornHeader], and of its state's icon. */
val WORN_LOOK = 96.dp
val WORN_STATE = 20.dp
