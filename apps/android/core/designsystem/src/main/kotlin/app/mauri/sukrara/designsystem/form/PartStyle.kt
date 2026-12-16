// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.form

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.designsystem.field.highContrast

/**
 * How a form's part looks ([MomentPicker], [SetCards]): its colours, corners and outline (null = none), as it is and
 * when chosen. [PartStyles] has the app's; a form whose other inputs look different passes a copy.
 */
@Immutable
data class PartStyle(
    val container: Color,
    val content: Color,
    val selected: Color,
    val onSelected: Color,
    val shape: CornerBasedShape,
    val selectedShape: CornerBasedShape = shape,
    val outline: BorderStroke? = null,
    val selectedOutline: BorderStroke? = null,
)

/** The app's look. With Android's contrast set high, what isn't chosen is outlined too, as the text fields are. */
object PartStyles {
    /** The day buttons: M3's connected buttons, round ends, the chosen one a pill. */
    val days: PartStyle
        @Composable
        get() =
            MaterialTheme.colorScheme.run {
                PartStyle(
                    surfaceBright,
                    onSurfaceVariant,
                    primary,
                    onPrimary,
                    RoundedCornerShape(CornerSize(percent = 50)),
                    outline = resting(),
                )
            }

    /** The time's fields, the same box as `SukraraTextField` ([PartStyle.selected] = the chosen half of a 12-hour day). */
    val time: PartStyle
        @Composable
        get() =
            MaterialTheme.colorScheme.run {
                PartStyle(
                    surfaceContainerLowest,
                    onSurface,
                    tertiaryContainer,
                    onTertiaryContainer,
                    RoundedCornerShape(12.dp),
                    outline = resting(),
                )
            }

    /** The cards of the infusion sets: the chosen one filled, rounder and outlined (the light fill alone is hard to see). */
    val cards: PartStyle
        @Composable
        get() =
            MaterialTheme.colorScheme.run {
                PartStyle(
                    surfaceBright,
                    onSurface,
                    secondaryContainer,
                    onSecondaryContainer,
                    RoundedCornerShape(16.dp),
                    RoundedCornerShape(28.dp),
                    outline = resting(),
                    selectedOutline = BorderStroke(2.dp, primary),
                )
            }

    @Composable
    private fun resting(): BorderStroke? = if (highContrast()) BorderStroke(1.dp, MaterialTheme.colorScheme.outline) else null
}
