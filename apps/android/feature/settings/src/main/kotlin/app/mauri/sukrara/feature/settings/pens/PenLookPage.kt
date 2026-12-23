// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.pens

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.mauri.sukrara.core.model.CatalogPen
import app.mauri.sukrara.core.model.PenCatalog
import app.mauri.sukrara.core.model.PenLook
import app.mauri.sukrara.designsystem.looks.drawable
import app.mauri.sukrara.designsystem.rows.LookRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.designsystem.rows.SettingsIntro
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.feature.settings.SettingsPage

/** The word of a pen's colour ([CatalogPen.color]), as a sentence has it ("red"); null = none yet. */
@StringRes
internal fun penColor(id: String): Int? =
    when (id) {
        "red" -> R.string.st_pen_color_red
        "blue" -> R.string.st_pen_color_blue
        "silver" -> R.string.st_pen_color_silver
        else -> null
    }

/** The pen page's row: "NovoPen Echo Plus, red", *Plain pen*, *Not chosen*. */
@Composable
internal fun penLookText(look: PenLook?): String {
    val pen = PenCatalog.PENS.firstOrNull { it.look == look }
    return when {
        pen != null -> listOfNotNull(pen.name, penColor(pen.color)?.let { stringResource(it) }).joinToString()
        look != null -> stringResource(R.string.st_pen_look_plain)
        else -> stringResource(R.string.st_pen_look_none)
    }
}

/**
 * Settings › Insulin pens › one pen › *Model and colour* (#338): every pen the catalogue has, whatever model the read
 * said (a pen doesn't say its colour, nor its model for sure), each with its drawing, and the plain one. A tap keeps the
 * choice and goes back. Only the picture changes.
 */
@Composable
fun PenLookPage(
    vm: PenViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p by vm.pen.collectAsStateWithLifecycle()
    val gone by vm.gone.collectAsStateWithLifecycle()
    val back by rememberUpdatedState(onBack)
    if (gone) LaunchedEffect(Unit) { back() }
    val pen = p ?: return
    val locale = LocalConfiguration.current.locales[0]
    val choose = { look: PenLook ->
        vm.actions.setLook(look)
        onBack()
    }
    SettingsPage(stringResource(R.string.st_pen_look), onBack, modifier) {
        SettingsIntro(stringResource(R.string.st_pen_look_intro))
        for ((name, colors) in PenCatalog.PENS.groupBy { it.name }) {
            SettingsGroup(title = name) {
                for (c in colors) {
                    LookRow(
                        c.look.drawable,
                        penColor(c.color)?.let { stringResource(it) }.orEmpty().replaceFirstChar { it.titlecase(locale) },
                        { choose(c.look) },
                        inUse = pen.look == c.look,
                        // two of them are "Blue"
                        spoken = penLookText(c.look),
                    )
                }
            }
        }
        SettingsGroup {
            LookRow(
                PenLook.Other.drawable,
                stringResource(R.string.st_pen_look_plain),
                { choose(PenLook.Other) },
                summary = stringResource(R.string.st_pen_look_plain_summary),
                inUse = pen.look == PenLook.Other,
            )
        }
    }
}
