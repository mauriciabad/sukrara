// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.source

import android.text.format.DateUtils
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.mauri.sukrara.core.data.history.FillStatus
import app.mauri.sukrara.designsystem.rows.ActionRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.feature.settings.R
import java.time.Instant
import app.mauri.sukrara.core.designsystem.R as DsR

/**
 * Juggluco's *Bring back your history* (#299, the Nightscout source's row, one pattern): its summary is the read-back's
 * state (everything Juggluco has comes back by itself once: *Bringing back readings: back to 3 Mar 2025 · tap to stop*
 * while it runs, *Stopped: tap to continue*, *Juggluco didn't answer: it tries again later*); a tap is the person's
 * ask, or *Stop* while it runs. [pulling]: how far back a running read-back has got.
 */
@Composable
fun JugglucoHistoryRow(
    pulling: Instant?,
    fill: FillStatus,
    pull: () -> Unit,
    stop: () -> Unit,
) {
    SettingsGroup {
        ActionRow(
            stringResource(R.string.st_juggluco_history),
            if (pulling != null) stop else pull,
            summary =
                if (pulling != null) {
                    stringResource(
                        R.string.st_juggluco_history_pulling,
                        DateUtils.formatDateTime(
                            LocalContext.current,
                            pulling.toEpochMilli(),
                            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_ABBREV_MONTH,
                        ),
                    )
                } else {
                    stringResource(
                        when (fill) {
                            FillStatus.Fills -> R.string.st_juggluco_history_fills
                            FillStatus.Running -> R.string.st_juggluco_history_running
                            FillStatus.Stopped -> R.string.st_juggluco_history_stopped
                            FillStatus.Retrying -> R.string.st_juggluco_history_retrying
                            FillStatus.None -> R.string.st_juggluco_history_summary
                        },
                    )
                },
            icon = DsR.drawable.ds_ic_download,
            onClickLabel =
                stringResource(if (pulling != null) R.string.st_juggluco_history_stop_action else R.string.st_juggluco_history_action),
        )
    }
}
