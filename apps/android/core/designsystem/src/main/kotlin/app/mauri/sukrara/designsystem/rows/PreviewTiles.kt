// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.rows

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.designsystem.haptics.rememberHaptics
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.motion.Motion
import com.android.settingslib.spa.framework.compose.HighlightBox
import com.android.settingslib.spa.framework.theme.SettingsOpacity.alphaForEnabled
import com.android.settingslib.spa.widget.ui.SettingsBody

/**
 * One tile of [PreviewTiles]: its [title] and its [picture], drawn on [PreviewTiles]' tile colour. [mark]: a label that judges
 * it (*Recommended*). [greyed]: why this one alone can't be picked now, written under its title. [spoken]: what the picture
 * shows, for TalkBack, where the title alone doesn't say it.
 */
class PreviewTile(
    val title: String,
    val mark: String? = null,
    val greyed: Greyed? = null,
    val spoken: String? = null,
    val picture: @Composable (ground: Color) -> Unit,
)

/**
 * A look picked by its picture (the owner: a style setting shows every style to pick from): tiles, [perRow] side by side,
 * each the picture of one choice over its radio button and name, the chosen one outlined in the primary colour (the
 * stroke grows in with the settings' spring; still with reduced motion). The whole tile selects (TalkBack: "[title],
 * radio button, selected"); the pictures are decorative. Settings › Insulin pump › Shape, Lock screen's looks, and every
 * other choice whose options are looks. [pictureHeight] = the pictures' box; null = each picture's own height. [greyed]:
 * why none can be picked now, written under the tiles.
 */
@Composable
fun PreviewTiles(
    tiles: List<PreviewTile>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    pictureHeight: Dp? = 88.dp,
    perRow: Int = tiles.size,
    greyed: Greyed? = null,
) {
    val grey = rowGrey(greyed)
    Column(modifier) {
        Column(
            Modifier
                .fillMaxWidth()
                .saysWhy(grey.why)
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            for (row in tiles.withIndex().chunked(perRow)) {
                // more words under one of them: the tiles beside it stay as tall
                val uneven = row.any { (_, tile) -> tile.mark != null || tile.greyed != null }
                Row(
                    Modifier.fillMaxWidth().then(if (uneven) Modifier.height(IntrinsicSize.Max) else Modifier),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val size = Modifier.weight(1f).then(if (uneven) Modifier.fillMaxHeight() else Modifier)
                    for ((i, tile) in row) Tile(tile, i == selected, { onSelect(i) }, grey, pictureHeight, size)
                    // a last row that isn't full keeps the tiles' width
                    repeat(perRow - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        if (grey.written) Box(Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp)) { SettingsBody(grey.why!!.reason) }
    }
}

@Composable
private fun Tile(
    tile: PreviewTile,
    on: Boolean,
    onSelect: () -> Unit,
    all: RowGrey,
    pictureHeight: Dp?,
    modifier: Modifier = Modifier,
) {
    val own = rowGrey(tile.greyed)
    val grey = if (all.usable) own else all
    // the reason for all of them stands under the tiles, one tile's own under its title
    val reason = own.why?.reason?.takeIf { all.usable && own.written }
    val haptics = rememberHaptics()
    val reduced = LocalReducedMotion.current
    val tileColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val stroke by animateDpAsState(if (on) 2.5.dp else 0.dp, Motion.defaultEffects(reduced), label = "tile-stroke")
    val strokeColor by animateColorAsState(
        if (on) MaterialTheme.colorScheme.primary else Color.Transparent,
        Motion.defaultEffects(reduced),
        label = "tile-stroke-colour",
    )
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier
            .clip(shape)
            .background(tileColor)
            .saysWhy(own.why.takeIf { all.usable })
            .border(BorderStroke(stroke, strokeColor), shape)
            .selectable(on, enabled = grey.usable, role = Role.RadioButton) {
                if (!on) haptics.tick()
                onSelect()
            }.padding(12.dp),
    ) {
        val box =
            Modifier.fillMaxWidth().then(
                if (pictureHeight ==
                    null
                ) {
                    Modifier.padding(bottom = 8.dp)
                } else {
                    Modifier.height(pictureHeight)
                },
            )
        // what the picture shows, and the reason where it isn't written: on its own box, because Android gives a screen reader none
        // without a size
        val said = listOfNotNull(tile.spoken, grey.why?.reason.takeIf { reason == null }).joinToString(". ")
        val read = if (said.isEmpty()) Modifier else Modifier.semantics { contentDescription = said }
        Box(box.then(read).alphaForEnabled(grey.usable), contentAlignment = Alignment.Center) { tile.picture(tileColor) }
        // A search result brings the choice's title into view, even when its picture fills most of the screen.
        HighlightBox(tile.title) {
            Row(Modifier.alphaForEnabled(grey.usable), verticalAlignment = Alignment.CenterVertically) {
                // the tile is the control: the radio button only shows it
                RadioButton(selected = on, onClick = null, enabled = grey.usable)
                Text(
                    tile.title,
                    Modifier.padding(start = 8.dp),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        tile.mark?.let { Box(Modifier.padding(top = 4.dp).alphaForEnabled(grey.usable)) { RowTag(it) } }
        reason?.let { Box(Modifier.padding(top = 4.dp)) { SettingsBody(it) } }
    }
}
