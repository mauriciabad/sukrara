// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.statusbar

import androidx.compose.runtime.Composable
import app.mauri.sukrara.core.data.settings.HookPosition
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.ModuleState
import app.mauri.sukrara.core.model.NotificationIcon
import app.mauri.sukrara.core.model.NotificationStyle
import app.mauri.sukrara.core.model.RootAccess
import app.mauri.sukrara.core.model.SystemAccessState
import app.mauri.sukrara.feature.settings.OwnPreview
import app.mauri.sukrara.feature.settings.PreviewChoice
import app.mauri.sukrara.feature.settings.graph.PumpHere
import app.mauri.sukrara.feature.settings.pump.PumpScenes
import app.mauri.sukrara.graph.BarInsulin
import app.mauri.sukrara.graph.BarText
import app.mauri.sukrara.graph.CardSurface
import app.mauri.sukrara.graph.ExampleCard
import app.mauri.sukrara.graph.GraphConfig

/** Settings › Status bar in the states its drawings have (#315): a pump user's and a pen user's. */
internal object BarScenes {
    private val PUMP = PumpHere(user = true, source = PumpScenes.SOURCE)
    private val ACTIVE = SystemAccessState(root = RootAccess.Granted, module = ModuleState.Active, framework = "LSPosed")

    @Composable
    fun Page(
        style: NotificationStyle,
        pump: Boolean,
        shows: BarText = if (pump) BarText.WITH_INSULIN else BarText.GLUCOSE,
        icon: NotificationIcon = if (style == NotificationStyle.Text) NotificationIcon.None else NotificationIcon.DEFAULT,
        coloured: Boolean = false,
        own: Boolean = false,
        access: SystemAccessState = ACTIVE,
    ) {
        val config = GraphConfig()
        // the person's own, an hour later than the example: no glucose of theirs in a picture
        val look = ExampleCard.highLook(CardSurface.NOTIFICATION_ICON_PREVIEW, GlucoseUnit.MGDL).copy(text = "163", rate = -1.2, band = -1)
        StatusBarContent(
            NotificationPagePrefs(
                style,
                icon,
                lockScreen = true,
                colorize = coloured,
                position = HookPosition.DEFAULT,
                rootColor = true,
                alertsInside = true,
                shows = shows,
                yours = BarScene(look, 163, BarInsulin(1.9).takeIf { pump }, config),
            ),
            AndroidNotification(liveUpdates = true, shown = style != NotificationStyle.Off),
            access,
            busy = false,
            problem = null,
            NotificationPageActions(),
            if (pump) PUMP else PumpHere(),
            OwnPreview(choice = PreviewChoice().apply { yours = own }),
            { exampleNotification(config, pump, it) },
        ) {}
    }

    @Composable
    fun Placement(module: Boolean = true) =
        PlacementContent(HookPosition.DEFAULT, module, BarScene.example(GraphConfig(), true), BarText.GLUCOSE, true, {}, {})
}
