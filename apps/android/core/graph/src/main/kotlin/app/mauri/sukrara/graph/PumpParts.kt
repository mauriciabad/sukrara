// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.model.pump.CareLevel
import app.mauri.sukrara.core.model.pump.PartKind

/**
 * One part as the Pump page lists it (docs/50 "Badges and parts"): the card's badge exactly ([PumpBadges], so the page
 * and the card never disagree), its [level] and what TalkBack says ([spoken]).
 */
class PumpPartLine internal constructor(
    val kind: PartKind,
    val text: String,
    val spoken: String,
    val level: CareLevel,
    internal val item: PumpBadges.Item,
) {
    companion object {
        /** Every part with something to show, the card's order (site, insulin, battery, the phone when low). */
        fun of(
            parts: List<PumpCard.Part>,
            words: CardWords,
        ): List<PumpPartLine> = PumpBadges.items(parts, words).map { PumpPartLine(it.kind, it.text, it.spoken, it.level, it) }
    }
}

/**
 * The colour [level] has on the card's badges (a warning the high amber, an error the low red; ok = null): for the words
 * a page writes beside a part (the Pump page's set day count), so the page and the badge say it alike. The Mac's twin
 * is `PumpPartLine.color`.
 */
@Composable
fun pumpLevelColor(level: CareLevel): Color? {
    if (level == CareLevel.Ok) return null
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    return Color(PumpBadges.color(level, GraphPalette.of(dark)))
}

/** The example's reservoir or battery ([kind]) as the card writes it with [format]: the picture of that choice. */
@Composable
fun ExamplePartBadge(
    kind: PartKind,
    format: BadgeFormat,
    modifier: Modifier = Modifier,
) {
    val resources = LocalResources.current
    val line =
        remember(resources, kind, format) {
            val item = PumpBadges.items(ExampleCard.PARTS.filter { it.kind == kind }, CardWords.of(resources), format, format).single()
            PumpPartLine(kind, item.text, item.spoken, item.level, item)
        }
    PumpPartBadge(line, modifier, height = 16.dp)
}

/**
 * [line]'s badge as the card draws it, [height] tall (decoration: the row says [PumpPartLine.spoken]). Where there's no
 * room, [mark] off leaves its number alone; [ground] = what it stands on (its colours are laid opaque over it).
 */
@Composable
fun PumpPartBadge(
    line: PumpPartLine,
    modifier: Modifier = Modifier,
    height: Dp = 20.dp,
    mark: Boolean = true,
    ground: Color = MaterialTheme.colorScheme.surface,
) {
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val pal = GraphPalette.of(dark)
    val rgb = PumpRgb.of(ground.toArgb())
    Canvas(modifier.width(pumpPartBadgeWidth(line, height, mark)).height(height).clearAndSetSemantics { }) {
        drawIntoCanvas { PumpBadges.draw(it.nativeCanvas, line.item, 0f, 0f, size.height, pal, rgb, mark) }
    }
}

/** How wide [PumpPartBadge] is. */
@Composable
fun pumpPartBadgeWidth(
    line: PumpPartLine,
    height: Dp,
    mark: Boolean = true,
): Dp {
    val density = LocalDensity.current
    return with(density) { remember(line.item, height, mark, density) { PumpBadges.width(line.item, height.toPx(), mark) }.toDp() }
}
