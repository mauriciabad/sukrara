// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.sensor

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.mauri.sukrara.designsystem.rows.StepRow
import app.mauri.sukrara.sensor.SensorProfile
import app.mauri.sukrara.sensor.source.ReaderApps
import app.mauri.sukrara.sensor.source.holdsSession

/**
 * An app on this phone that reads sensors over Bluetooth by itself ([ReaderApps]) and could fight Sukrara for one (two
 * apps on one sensor: both are dropped, nobody gets readings; docs/44 "The way back"). [label] is its name on this
 * phone (*FreeStyle Libre 3*, *Juggluco*), [official] one of Abbott's Libre apps, [stopped] it can't run now
 * (force-stopped: `FLAG_STOPPED`).
 */
data class OtherApp(
    val pkg: String,
    val label: String,
    val official: Boolean,
    val stopped: Boolean,
)

/**
 * The reader apps installed on this phone, read fresh (every gate, every return from App info). The official ones need
 * a `<queries>` entry in this module's manifest, Juggluco's and xDrip+'s are in `:core:designsystem`'s (OtherAppsTest).
 */
object OtherApps {
    /** Abbott's apps ([ReaderApps.OFFICIAL]): this module's `<queries>`. */
    val OFFICIAL = ReaderApps.OFFICIAL

    /** Every reader app installed here, in [ReaderApps.ALL]'s order; none = empty. */
    fun installed(pm: PackageManager): List<OtherApp> = ReaderApps.ALL.mapNotNull { of(pm, it) }

    private fun of(
        pm: PackageManager,
        pkg: String,
    ): OtherApp? {
        val info = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull() ?: return null
        val label = runCatching { pm.getApplicationLabel(info).toString() }.getOrNull()?.takeIf { it.isNotBlank() } ?: pkg
        return OtherApp(pkg, label, pkg in OFFICIAL, info.flags and ApplicationInfo.FLAG_STOPPED != 0)
    }
}

/**
 * The apps of this list that could hold [profile]'s sensor: none for a family Sukrara only reads along (the G7) or
 * through another app (Juggluco); every reader for a Libre 3; the DIY readers (not Abbott's apps) for the families
 * found by a scan.
 */
fun List<OtherApp>.fightingFor(profile: SensorProfile): List<OtherApp> =
    when {
        !profile.holdsSession -> emptyList()
        profile == SensorProfile.Libre3 -> this
        else -> filterNot { it.official }
    }

/** Some app of this list can run and take the sensor: the check isn't done. */
val List<OtherApp>.anyRunning: Boolean get() = any { !it.stopped }

/**
 * THE step that keeps a fight from starting (every way to pair or take over a sensor: the new-sensor flow's *Stop the
 * other app first* and *Take the sensor from the Libre app*, *Keep it in Sukrara*): one [StepRow] per app, *Force-stop
 * <app>* with *Open App info*, ticking by itself (the check pops in, the confirm haptic) once the app can't run. The
 * caller re-reads [apps] on every return ([rememberOtherApps], or the flow's gates).
 */
@Composable
fun StopAppSteps(
    apps: List<OtherApp>,
    onOpenAppInfo: (String) -> Unit,
    modifier: Modifier = Modifier,
    /** Ticks every row whatever Android says (*Keep it in Sukrara*: the readings are back). */
    allDone: Boolean = false,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        apps.forEach { app ->
            key(app.pkg) {
                StepRow(
                    stringResource(R.string.other_app_stop, app.label),
                    stringResource(R.string.keep_row_stop_text),
                    app.stopped || allDone,
                    action = stringResource(R.string.keep_open_app_info) to { onOpenAppInfo(app.pkg) },
                )
            }
        }
    }
}

/** The reader apps installed here, re-read every time the screen comes back (from App info: another app). */
@Composable
fun rememberOtherApps(): List<OtherApp> {
    val pm = LocalContext.current.packageManager
    var apps by remember { mutableStateOf(OtherApps.installed(pm)) }
    LifecycleResumeEffect(pm) {
        apps = OtherApps.installed(pm)
        onPauseOrDispose { }
    }
    return apps
}

/** Android's App info page of [pkg] (Force stop, Uninstall); a phone without it: nothing happens. */
@Composable
fun rememberOpenAppInfo(): (String) -> Unit {
    val context = LocalContext.current
    return remember(context) {
        { pkg: String ->
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", pkg, null))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
            Unit
        }
    }
}
