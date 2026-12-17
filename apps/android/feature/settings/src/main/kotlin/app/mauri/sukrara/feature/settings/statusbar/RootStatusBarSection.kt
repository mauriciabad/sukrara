// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.statusbar

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.data.settings.HookPosition
import app.mauri.sukrara.core.model.NotificationStyle
import app.mauri.sukrara.core.model.SystemAccessState
import app.mauri.sukrara.designsystem.banner.NoticeDefaults
import app.mauri.sukrara.designsystem.root.AccessProblem
import app.mauri.sukrara.designsystem.root.AccessStepBanner
import app.mauri.sukrara.designsystem.root.accessStep
import app.mauri.sukrara.designsystem.rows.Greyed
import app.mauri.sukrara.designsystem.rows.RadioRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.designsystem.rows.greyedUnless
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.feature.settings.SettingsPage
import app.mauri.sukrara.graph.BarText

/** A placement's name. */
@StringRes
fun placementLabel(pos: String): Int =
    when (pos) {
        HookPosition.AFTER_CLOCK -> R.string.st_root_pos_after_clock
        HookPosition.BEFORE_CLOCK -> R.string.st_root_pos_before_clock
        HookPosition.LEFT_OF_ICONS -> R.string.st_root_pos_left_of_icons
        HookPosition.SLOT_PREFIX -> R.string.st_root_pos_with_icons
        "${HookPosition.SLOT_PREFIX}vpn" -> R.string.st_root_pos_after_vpn
        "${HookPosition.SLOT_PREFIX}bluetooth" -> R.string.st_root_pos_after_bluetooth
        HookPosition.DEFAULT -> R.string.st_root_pos_before_mobile
        "${HookPosition.SLOT_PREFIX}mobile" -> R.string.st_root_pos_after_mobile
        else -> R.string.st_root_pos_after_wifi
    }

/**
 * The root choice's missing step with its fix (the shared card, as setup's root step and the lock screen page show it):
 * root for Sukrara first, then the LSPosed module.
 */
@Composable
fun RootAccessCard(
    access: SystemAccessState,
    busy: Boolean,
    problem: AccessProblem?,
    actions: NotificationPageActions,
    modifier: Modifier = Modifier,
) = AccessStepBanner(
    accessStep(access, true),
    access,
    busy,
    problem,
    actions.checkRoot,
    actions.requestScope,
    actions.restart,
    modifier.padding(NoticeDefaults.PageMargins),
)

/**
 * Settings › Status bar › *Placement*: where the status bar text goes, each place drawn on the bar it changes ([scene],
 * [shows]). Without the LSPosed module only *With the system icons* works as it is; the other icon places say what shows
 * meanwhile, and the clock's are greyed.
 */
@Composable
fun PlacementContent(
    current: String,
    module: Boolean,
    scene: BarScene,
    shows: BarText,
    colour: Boolean,
    onPick: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    /** Why root can't be used ([rootNeeds]); null = it can. */
    needsRoot: Greyed? = null,
) {
    SettingsPage(stringResource(R.string.st_root_placement), onBack, modifier) {
        SettingsGroup(Modifier.selectableGroup(), greyed = needsRoot) {
            for (pos in HookPosition.ALL) {
                val full = module || !HookPosition.needsModule(pos)
                val icons = !full && HookPosition.isSystemIcons(pos)
                RadioRow(
                    stringResource(placementLabel(pos)),
                    pos == current,
                    { onPick(pos) },
                    summary =
                        when {
                            icons -> stringResource(R.string.st_root_pos_needs_module_icons)
                            pos == HookPosition.SLOT_PREFIX -> stringResource(R.string.st_root_pos_with_icons_summary)
                            pos == HookPosition.LEFT_OF_ICONS -> stringResource(R.string.st_root_pos_left_of_icons_summary)
                            else -> null
                        },
                    greyed = greyedUnless(full || icons, stringResource(R.string.st_root_module_needed)),
                    below = { PlacePicture(BarChoice(NotificationStyle.Text, shows, position = pos, colour = colour), scene) },
                )
            }
        }
    }
}

/** The status bar with the text in one place, a little smaller than the phone's. */
@Composable
private fun PlacePicture(
    choice: BarChoice,
    scene: BarScene,
) {
    Surface(
        Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 2.dp),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        val d = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(d.density * 0.86f, 1f)) { StatusBarStrip(choice, scene, all = true) }
    }
}
