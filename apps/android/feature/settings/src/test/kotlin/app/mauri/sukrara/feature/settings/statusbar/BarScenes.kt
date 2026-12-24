// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.statusbar

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.mauri.sukrara.core.data.settings.HookPosition
import app.mauri.sukrara.core.model.ChipBeside
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.LiveUpdateApp
import app.mauri.sukrara.core.model.LiveUpdatesNow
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
        hide: ChipHidePrefs = ChipHidePrefs(),
    ) {
        val config = GraphConfig()
        StatusBarContent(
            prefs(style, pump, shows, icon, coloured).copy(chipHide = hide),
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

    fun prefs(
        style: NotificationStyle,
        pump: Boolean,
        shows: BarText = BarText.GLUCOSE,
        icon: NotificationIcon = NotificationIcon.DEFAULT,
        coloured: Boolean = false,
    ): NotificationPagePrefs {
        // the person's own, an hour later than the example: no glucose of theirs in a picture
        val look = ExampleCard.highLook(CardSurface.NOTIFICATION_ICON_PREVIEW, GlucoseUnit.MGDL).copy(text = "163", rate = -1.2, band = -1)
        return NotificationPagePrefs(
            style,
            icon,
            lockScreen = true,
            colorize = coloured,
            position = HookPosition.DEFAULT,
            rootColor = true,
            alertsInside = true,
            shows = shows,
            yours = BarScene(look, 163, BarInsulin(1.9).takeIf { pump }, GraphConfig()),
        )
    }

    private val APPS = listOf(LiveUpdateApp("com.example.maps", "Maps"), LiveUpdateApp("com.example.phone", "Phone"))

    /** *Hide the chip* on, with the access, while Maps shows directions; the chip stays for calls. */
    val HIDING = ChipHidePrefs(true, setOf(APPS[1].pkg), LiveUpdatesNow(allowed = true, apps = APPS, showing = setOf(APPS[0].pkg)))

    @Composable
    fun Hide(
        hide: ChipHidePrefs,
        style: NotificationStyle = NotificationStyle.Chip,
        own: Boolean = false,
        liveUpdates: Boolean = true,
    ) = ChipHideContent(
        prefs(style, pump = false).copy(chipHide = hide),
        PumpHere(),
        ChipHideActions(),
        OwnPreview(choice = PreviewChoice().apply { yours = own }),
        liveUpdates,
    ) {}

    /** Not a page: the bar beside another app's chip in each case, to look at. */
    @Composable
    fun Beside(modifier: Modifier = Modifier) =
        Column(modifier) {
            val scene = BarScene.example(GraphConfig(), false)
            for (other in listOf(null) + ChipBeside.entries) StatusBarStrip(BarChoice(NotificationStyle.Chip), scene, other = other)
        }

    @Composable
    fun Placement(module: Boolean = true) =
        PlacementContent(HookPosition.DEFAULT, module, BarScene.example(GraphConfig(), true), BarText.GLUCOSE, true, {}, {})
}
