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
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.designsystem.haptics.rememberHaptics
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.motion.Motion
import com.android.settingslib.spa.framework.theme.SettingsOpacity.alphaForEnabled
import com.android.settingslib.spa.widget.ui.SettingsBody

/** One tile of [PreviewTiles]: its [title] and its [picture], drawn on [PreviewTiles]' tile colour. */
class PreviewTile(
    val title: String,
    val picture: @Composable (ground: Color) -> Unit,
)

/**
 * A look picked by its picture (the owner: a style setting shows every style to pick from): side-by-side tiles, each the
 * picture of one choice over its radio button and name, the chosen one outlined in the primary colour (the stroke grows
 * in with the settings' spring; still with reduced motion). The whole tile selects (TalkBack: "[title], radio button,
 * selected"); the pictures are decorative. Settings › Insulin pump › Shape, and every other choice whose options are
 * looks. [pictureHeight] = the pictures' box. [greyed]: why none can be picked now, written under the tiles.
 */
@Composable
fun PreviewTiles(
    tiles: List<PreviewTile>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    pictureHeight: Dp = 88.dp,
    greyed: Greyed? = null,
) {
    val haptics = rememberHaptics()
    val reduced = LocalReducedMotion.current
    val tileColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val grey = rowGrey(greyed)
    Column(modifier) {
        Row(
            Modifier
                .fillMaxWidth()
                .saysWhy(grey.why)
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            for ((i, tile) in tiles.withIndex()) {
                val on = i == selected
                val stroke by animateDpAsState(if (on) 2.5.dp else 0.dp, Motion.defaultEffects(reduced), label = "tile-stroke")
                val strokeColor by animateColorAsState(
                    if (on) MaterialTheme.colorScheme.primary else Color.Transparent,
                    Motion.defaultEffects(reduced),
                    label = "tile-stroke-colour",
                )
                val shape = RoundedCornerShape(18.dp)
                Column(
                    Modifier
                        .weight(1f)
                        .clip(shape)
                        .background(tileColor)
                        .border(BorderStroke(stroke, strokeColor), shape)
                        .selectable(on, enabled = grey.usable, role = Role.RadioButton) {
                            if (!on) haptics.tick()
                            onSelect(i)
                        }.padding(12.dp),
                ) {
                    Box(Modifier.fillMaxWidth().height(pictureHeight).alphaForEnabled(grey.usable), contentAlignment = Alignment.Center) {
                        tile.picture(tileColor)
                    }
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
                    // TalkBack reads the reason with each tile
                    grey.why?.let { Box(Modifier.semantics { text = AnnotatedString(it.reason) }) }
                }
            }
        }
        if (grey.written) Box(Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp)) { SettingsBody(grey.why!!.reason) }
    }
}
