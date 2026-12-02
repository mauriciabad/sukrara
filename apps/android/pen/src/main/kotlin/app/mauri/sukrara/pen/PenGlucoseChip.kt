// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.pen

import android.content.res.Resources
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.graph.A11y
import app.mauri.sukrara.graph.CardSurface
import app.mauri.sukrara.graph.CardWords
import app.mauri.sukrara.graph.GlucoseCard
import app.mauri.sukrara.graph.GlucoseLook
import app.mauri.sukrara.graph.cardModelOf
import app.mauri.sukrara.graph.face
import app.mauri.sukrara.graph.stats.Bands
import java.time.Instant

/**
 * The current glucose at the top of the pen read's moment (glyph surface `pen-glucose`): the moment covers the screen
 * for a few seconds, so the value stays in sight. Value and arrow from the card's own decision ([GlucoseCard.face]:
 * struck through when late), never formatted here; nothing without a value to show. TalkBack hears the card's sentence
 * ([A11y.value]).
 */
object PenGlucoseChip {
    /** What the chip shows: [look] (a value), its [unit] and what TalkBack says. */
    data class Chip(
        val look: GlucoseLook,
        val unit: GlucoseUnit,
        val spoken: String,
    )

    /** The card's look for [state] at [nowS]; null = no value to show (none yet, no readings, a sensor warming up). */
    fun look(
        state: GlucoseState,
        nowS: Long,
        unit: GlucoseUnit,
    ): GlucoseLook? = GlucoseCard.face(state, nowS, CardSurface.PEN_GLUCOSE, unit).takeIf { it.state == GlucoseLook.State.VALUE }

    fun of(
        state: GlucoseState,
        nowS: Long,
        unit: GlucoseUnit,
        bands: Bands,
        res: Resources,
    ): Chip? {
        val look = look(state, nowS, unit) ?: return null
        val model = cardModelOf(state, emptyList(), Instant.ofEpochSecond(nowS), CardWords.of(res))
        return Chip(look, unit, A11y.value(model, bands, CardSurface.PEN_GLUCOSE, unit, badge = false))
    }
}

/** The chip: *185 mg/dL ↗* on a tonal pill (struck and dimmed when late). */
@Composable
internal fun PenGlucoseChipView(
    chip: PenGlucoseChip.Chip,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val look = chip.look
    Surface(
        modifier.clearAndSetSemantics { contentDescription = chip.spoken },
        shape = CircleShape,
        color = cs.surfaceContainerHighest.copy(alpha = 0.9f),
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                look.text.orEmpty(),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (look.strike) cs.onSurfaceVariant else cs.onSurface,
                textDecoration = if (look.strike) TextDecoration.LineThrough else null,
            )
            Text(
                listOfNotNull(" " + chip.unit.symbol, look.arrowText).joinToString(" "),
                style = MaterialTheme.typography.labelMedium,
                color = cs.onSurfaceVariant,
            )
        }
    }
}
