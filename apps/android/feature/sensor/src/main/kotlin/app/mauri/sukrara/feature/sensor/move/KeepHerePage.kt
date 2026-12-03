// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.sensor.move

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.mauri.sukrara.core.model.OtherReader
import app.mauri.sukrara.designsystem.rows.SettingsScaffoldPage
import app.mauri.sukrara.designsystem.rows.StepRow
import app.mauri.sukrara.feature.sensor.OtherApp
import app.mauri.sukrara.feature.sensor.R
import app.mauri.sukrara.feature.sensor.StopAppSteps
import app.mauri.sukrara.feature.sensor.rememberOpenAppInfo
import app.mauri.sukrara.feature.sensor.rememberOtherApps
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

/**
 * *Keep it in Sukrara* while the sensor is in two apps: [other] app (named when exactly one known reader is installed),
 * Sukrara connected to the sensor again ([connected]: the scan's row ticks by itself when it reconnects first) and
 * [readingsBack] (the first reading since the page opened).
 */
data class KeepHereUi(
    val other: OtherReader = OtherReader.Unknown,
    val connected: Boolean = false,
    val readingsBack: Boolean = false,
)

interface KeepHerePort {
    val state: Flow<KeepHereUi>

    /** Sukrara connects to the sensor again now (`SourceManager.keepHere`); the page opening is the person's choice. */
    fun keepHere()
}

class KeepHereViewModel(private val port: KeepHerePort) : ViewModel() {
    val state: StateFlow<KeepHereUi?> = port.state.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        port.keepHere()
    }

    companion object {
        fun factory(port: KeepHerePort): ViewModelProvider.Factory = viewModelFactory { initializer { KeepHereViewModel(port) } }
    }
}

/**
 * *Keep it in Sukrara* (docs/44 "The way back", two apps on one sensor): steps that tick by themselves: stop every reader
 * app installed here (the one [StopAppSteps] every pairing path shows, re-read on every return: App info is another
 * app), scan the sensor ([onScan]: the new-sensor flow), the readings back. [onBack] any time: the state stays on home
 * and Settings › Sensor until a reading comes.
 */
@Composable
fun KeepHereRoute(
    viewModel: KeepHereViewModel,
    onBack: () -> Unit,
    onScan: () -> Unit,
) {
    val ui by viewModel.state.collectAsStateWithLifecycle()
    KeepHerePage(
        ui = ui ?: return,
        apps = rememberOtherApps(),
        onBack = onBack,
        onOpenAppInfo = rememberOpenAppInfo(),
        onScan = onScan,
    )
}

/** Stateless (the gallery renders it). [apps]: the reader apps installed here; none = the other app is elsewhere. */
@Composable
fun KeepHerePage(
    ui: KeepHereUi,
    apps: List<OtherApp>,
    onBack: () -> Unit,
    onOpenAppInfo: (String) -> Unit,
    onScan: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SettingsScaffoldPage(stringResource(R.string.keep_title), onBack, modifier) {
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.keep_intro), style = MaterialTheme.typography.bodyLarge)
            if (apps.isNotEmpty()) {
                StopAppSteps(apps, onOpenAppInfo, allDone = ui.readingsBack)
            } else {
                // no reader app on this phone: the other one is elsewhere (another phone), nothing to open here
                val stopTitle =
                    when (ui.other) {
                        OtherReader.LibreApp -> R.string.keep_row_stop_libre
                        OtherReader.Juggluco -> R.string.keep_row_stop_juggluco
                        OtherReader.Unknown -> R.string.keep_row_stop_other
                    }
                StepRow(stringResource(stopTitle), stringResource(R.string.keep_row_stop_text), ui.readingsBack)
            }
            StepRow(
                stringResource(R.string.keep_row_scan),
                stringResource(R.string.keep_row_scan_text),
                ui.connected || ui.readingsBack,
                action = stringResource(R.string.keep_scan) to onScan,
            )
            StepRow(stringResource(R.string.keep_row_readings), null, ui.readingsBack)
            Button(onBack, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.move_done)) }
        }
    }
}
