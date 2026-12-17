// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.data.settings

import app.mauri.sukrara.core.model.NotificationIcon
import app.mauri.sukrara.core.model.NotificationStyle
import app.mauri.sukrara.core.model.storage.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first

/**
 * THE glucose notification choice ([NotificationStyle]) and its icon ([NotificationIcon]), read and written in one
 * place so the settings page, setup and the monitor can't disagree (docs/36 §14).
 */
object NotificationStyleSettings {
    /** The choice now. */
    fun flow(
        settings: SettingsRepository,
    ): Flow<NotificationStyle> =
        combine(settings.flow(SurfaceSettings.StatusShow), RootSettings.allowed(settings)) { key, root ->
            // with Use root off the text can't show: the glucose is where it is for everyone, and the choice is kept
            NotificationStyle.of(key).takeIf { root || it != NotificationStyle.Text } ?: NotificationStyle.DEFAULT
        }.distinctUntilChanged()

    /** The icon the notification shows for [style] (one the style offers; the stored one when it does). */
    fun icon(
        style: NotificationStyle,
        key: String,
    ): NotificationIcon {
        val stored = NotificationIcon.of(key)
        val offered = NotificationIcon.offered(style)
        return if (stored in offered || offered.isEmpty()) stored else NotificationIcon.DEFAULT
    }

    /** The icon now, for the choice now. */
    fun iconFlow(settings: SettingsRepository): Flow<NotificationIcon> =
        combine(flow(settings), settings.flow(SurfaceSettings.NotifIcon)) { style, key -> icon(style, key) }

    /**
     * Stores [style]. *Text* hides the notification's icon when it would repeat the value the bar now shows (the
     * person can pick another after); *Icon* brings the value back to an icon that can't show (hidden: only with the
     * text).
     */
    suspend fun set(
        settings: SettingsRepository,
        style: NotificationStyle,
    ) {
        val icon = NotificationIcon.of(settings.flow(SurfaceSettings.NotifIcon).first())
        when {
            style == NotificationStyle.Text && (icon == NotificationIcon.ValueTrend || icon == NotificationIcon.Value) -> {
                settings.set(SurfaceSettings.NotifIcon, NotificationIcon.None.key)
            }

            style == NotificationStyle.Icon && icon !in NotificationIcon.offered(style) -> {
                settings.set(SurfaceSettings.NotifIcon, NotificationIcon.DEFAULT.key)
            }
        }
        // choosing the text is asking for root (setup's step too)
        if (style == NotificationStyle.Text) RootSettings.set(settings, true)
        settings.set(SurfaceSettings.StatusShow, style.key)
    }

    suspend fun setIcon(
        settings: SettingsRepository,
        icon: NotificationIcon,
    ) = settings.set(SurfaceSettings.NotifIcon, icon.key)
}
