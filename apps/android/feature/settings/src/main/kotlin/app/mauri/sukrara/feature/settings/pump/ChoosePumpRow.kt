// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.pump

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.designsystem.icons.Service
import app.mauri.sukrara.designsystem.icons.ServiceIcon
import app.mauri.sukrara.designsystem.rows.NavigationRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.designsystem.rows.groupCard
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.feature.settings.source.SourceNow
import app.mauri.sukrara.feature.settings.source.pumpLine
import java.time.Instant
import app.mauri.sukrara.core.designsystem.R as DsR

/**
 * THE first row of a page that needs a pump: without one ([used] false) *Choose pump*, which opens Settings › Source's
 * list; with one whose data doesn't come, the pump as Settings › Source says it ([now], at [at]), which opens Source.
 */
@Composable
internal fun ChoosePumpRow(
    used: Boolean,
    now: SourceNow?,
    at: Instant,
    openChoosePump: () -> Unit,
    openSource: () -> Unit,
) = SettingsGroup {
    if (used) {
        NavigationRow(
            stringResource(R.string.st_pump_title),
            openSource,
            summary = now?.let { pumpLine(it, at) } ?: stringResource(R.string.st_pump_not_here),
            icon = DsR.drawable.ds_ic_dia_pump,
        )
    } else {
        NavigationRow(
            stringResource(DsR.string.ds_choose_pump),
            openChoosePump,
            summary = stringResource(R.string.st_pump_page_needs),
            icon = DsR.drawable.ds_ic_dia_pump,
            trailing = { PumpBrands() },
        )
    }
}

/** The pumps Sukrara shows live, so people see there is something here for them; decorative (the row says the rest). */
@Composable
internal fun PumpBrands() =
    Row(Modifier.padding(start = 8.dp).clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy((-6).dp)) {
        for (s in listOf(Service.MiniMed, Service.Omnipod5, Service.Aaps)) {
            Box(
                Modifier.background(MaterialTheme.colorScheme.groupCard, CircleShape).padding(1.5.dp),
            ) { ServiceIcon(s, Modifier.size(26.dp)) }
        }
    }
