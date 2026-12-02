// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.sensor.move

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.mauri.sukrara.core.model.OtherReader
import app.mauri.sukrara.designsystem.rows.SettingsScaffoldPage
import app.mauri.sukrara.designsystem.rows.StepRow
import app.mauri.sukrara.feature.sensor.R
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

/**
 * *Keep it in Sukrara* while the sensor is in two apps: [other] app ([appPackage] when known), Sukrara connected to the
 * sensor again ([connected]: the scan's row ticks by itself when it reconnects first) and [readingsBack] (the first
 * reading since the page opened).
 */
data class KeepHereUi(
    val other: OtherReader = OtherReader.Unknown,
    val appPackage: String? = null,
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
 * *Keep it in Sukrara* (docs/44 "The way back", two apps on one sensor): three steps that tick by themselves: stop the
 * other app (re-read on every return: App info is another app), scan the sensor ([onScan]: the new-sensor flow), the
 * readings back. [onBack] any time: the state stays on home and Settings › Sensor until a reading comes.
 */
@Composable
fun KeepHereRoute(
    viewModel: KeepHereViewModel,
    onBack: () -> Unit,
    onScan: () -> Unit,
) {
    val ui by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val pkg = ui?.appPackage
    var stopped by remember(pkg) { mutableStateOf(false) }
    LifecycleResumeEffect(pkg) {
        stopped = cantRun(context.packageManager, pkg)
        onPauseOrDispose { }
    }
    KeepHerePage(
        ui = ui ?: return,
        stopped = stopped,
        onBack = onBack,
        onOpenAppInfo =
            pkg?.let { p ->
                {
                    runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", p, null))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }
                }
            },
        onScan = onScan,
    )
}

/** The other app can't connect now: removed, or force-stopped (`FLAG_STOPPED`, unverified for another app). */
private fun cantRun(
    pm: PackageManager,
    pkg: String?,
): Boolean {
    if (pkg == null) return false
    val info = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull() ?: return true
    return info.flags and ApplicationInfo.FLAG_STOPPED != 0
}

/** Stateless (the gallery renders it). */
@Composable
fun KeepHerePage(
    ui: KeepHereUi,
    stopped: Boolean,
    onBack: () -> Unit,
    onOpenAppInfo: (() -> Unit)?,
    onScan: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SettingsScaffoldPage(stringResource(R.string.keep_title), onBack, modifier) {
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.keep_intro), style = MaterialTheme.typography.bodyLarge)
            val stopTitle =
                when (ui.other) {
                    OtherReader.LibreApp -> R.string.keep_row_stop_libre
                    OtherReader.Juggluco -> R.string.keep_row_stop_juggluco
                    OtherReader.Unknown -> R.string.keep_row_stop_other
                }
            StepRow(
                stringResource(stopTitle),
                stringResource(R.string.keep_row_stop_text),
                stopped || ui.readingsBack,
                action = onOpenAppInfo?.let { stringResource(R.string.keep_open_app_info) to it },
            )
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
