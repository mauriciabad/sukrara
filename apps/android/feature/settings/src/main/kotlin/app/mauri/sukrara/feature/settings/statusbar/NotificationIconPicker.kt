// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.statusbar

import android.graphics.Bitmap
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.NotificationIcon
import app.mauri.sukrara.core.model.NotificationStyle
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.designsystem.rows.Greyed
import app.mauri.sukrara.designsystem.rows.RadioRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.designsystem.rows.greyedUnless
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.graph.ArrowStyle
import app.mauri.sukrara.graph.BarInsulin
import app.mauri.sukrara.graph.BarParts
import app.mauri.sukrara.graph.CardSurface
import app.mauri.sukrara.graph.GlucoseCard
import app.mauri.sukrara.graph.GlucoseLook
import app.mauri.sukrara.graph.TrendMark
import app.mauri.sukrara.graph.ValueGlyphs
import app.mauri.sukrara.graph.faceSensor
import app.mauri.sukrara.graph.stats.toPoint
import java.time.Instant
import app.mauri.sukrara.core.designsystem.R as DsR

/**
 * The picker's pictures (glyph surface `notification-icon-preview`): the person's newest reading as the glucose
 * notification would draw each icon, from the card's own face and glyphs.
 */
object NotificationIconPreview {
    /**
     * The newest of [readings] (the hub's, oldest first, trend already worked out) as the card shows it at [now]; the
     * [sensor]'s warm-up or end in its place, as there.
     */
    fun look(
        readings: List<Reading>,
        now: Instant,
        unit: GlucoseUnit,
        sensor: SensorState = SensorState.None,
    ): GlucoseLook? {
        val newest = readings.lastOrNull()?.toPoint()
        val state = sensor.faceSensor(newest?.t, now.epochSecond)
        if (newest == null && state == null) return null
        return GlucoseCard.face(newest, now.epochSecond, state, CardSurface.NOTIFICATION_ICON_PREVIEW, unit)
    }

    /**
     * [icon] for [look] as the notification's small icon draws it (an alpha mask, the arrow in [arrows]' style); active
     * insulin without data from the pump now is the glucose, as there. Null = Sukrara's own icon or none.
     */
    fun bitmap(
        icon: NotificationIcon,
        look: GlucoseLook,
        arrows: ArrowStyle,
        insulin: BarInsulin? = null,
        size: Int = 96,
    ): Bitmap? =
        when (icon) {
            NotificationIcon.ValueTrend -> {
                ValueGlyphs.icon(look, arrows, size)
            }

            NotificationIcon.Value -> {
                ValueGlyphs.icon(look, arrows, size, trend = false)
            }

            NotificationIcon.Trend -> {
                val arrow = look.trend == TrendMark.ARROW
                ValueGlyphs.trendIcon(look.rate.takeIf { arrow }, look.band.takeIf { arrow }, arrows, size)
            }

            NotificationIcon.Insulin -> {
                val units = insulin?.units?.takeUnless { insulin.old }
                if (units == null) ValueGlyphs.icon(look, arrows, size) else ValueGlyphs.insulinIcon(BarParts.amount(units), size)
            }

            NotificationIcon.App, NotificationIcon.None -> {
                null
            }
        }
}

/**
 * *What the icon shows*: every icon with its picture, always there. With the chip its icon is the trend, picked and
 * greyed; without the notification all are greyed with the stored one picked ([greyed] says why). Active insulin needs a
 * pump that sends it ([insulinGreyed]), *None* the status bar text; it says when the LSPosed module it needs isn't
 * working ([moduleActive]).
 */
@Composable
internal fun NotificationIconPicker(
    style: NotificationStyle,
    icon: NotificationIcon,
    scene: BarScene,
    moduleActive: Boolean,
    greyed: Greyed?,
    insulinGreyed: Greyed?,
    onChoose: (NotificationIcon) -> Unit,
) {
    val picked = if (style == NotificationStyle.Chip) NotificationIcon.Trend else icon
    SettingsGroup(Modifier.selectableGroup(), title = stringResource(R.string.st_statusbar_icon_group), greyed = greyed) {
        for (option in NotificationIcon.entries) {
            val (title, summary) = iconWords(option)
            val hidden = option == NotificationIcon.None
            val inText = style == NotificationStyle.Text
            RadioRow(
                stringResource(title),
                option == picked,
                { onChoose(option) },
                summary = stringResource(if (hidden && inText && !moduleActive) R.string.st_statusbar_icon_none_module else summary),
                greyed =
                    when (option) {
                        NotificationIcon.Insulin -> insulinGreyed
                        NotificationIcon.None -> greyedUnless(inText, stringResource(R.string.st_bar_needs_text))
                        else -> null
                    },
                leading = { IconPicture(option, scene, 24.dp) },
                tag = if (hidden) stringResource(DsR.string.ds_tag_root) else null,
            )
        }
    }
}

private fun iconWords(icon: NotificationIcon): Pair<Int, Int> =
    when (icon) {
        NotificationIcon.ValueTrend -> R.string.st_statusbar_icon_value_trend to R.string.st_statusbar_icon_value_trend_summary
        NotificationIcon.Value -> R.string.st_statusbar_icon_value to R.string.st_statusbar_icon_value_summary
        NotificationIcon.Trend -> R.string.st_statusbar_icon_trend to R.string.st_statusbar_icon_trend_summary
        NotificationIcon.Insulin -> R.string.st_statusbar_icon_insulin to R.string.st_statusbar_icon_insulin_summary
        NotificationIcon.App -> R.string.st_statusbar_icon_app to R.string.st_statusbar_icon_app_summary
        NotificationIcon.None -> R.string.st_statusbar_icon_none to R.string.st_statusbar_icon_none_summary
    }
