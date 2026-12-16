// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.navigation3.runtime.rememberNavBackStack
import app.mauri.sukrara.core.model.NavTargets
import app.mauri.sukrara.designsystem.motion.ScreenHost
import app.mauri.sukrara.designsystem.motion.ScreenMotion
import app.mauri.sukrara.designsystem.theme.SukraraTheme
import app.mauri.sukrara.feature.settings.SettingsRoute
import app.mauri.sukrara.feature.settings.sets.InfusionSetPages
import app.mauri.sukrara.graph.LocalMySets

/**
 * Settings' *Add infusion set* ([NavTargets.ADD_SET_ACTIVITY]) over the quick actions dialog: the + after its sets. The
 * dialog waits under it with what was typed, also the one opened from the lock screen or over another app, so *Back* from
 * the list returns there and not into Sukrara's settings. The same pages: a brand and *Custom set* open over the list.
 */
class AddSetActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            SukraraTheme {
                val mine by remember { graph.mySets }.collectAsState(emptyList())
                CompositionLocalProvider(LocalMySets provides mine) {
                    val stack = rememberNavBackStack(SettingsKey.of(SettingsRoute.AddSet))
                    // the window itself is clear: nothing of the dialog shows through, also while a page comes in
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        ScreenHost(stack, key = { it }, motion = { ScreenMotion.Page }, onBack = { stack.removeLastOrNull() }) { key ->
                            InfusionSetPages(
                                graph.infusionSet,
                                (key as SettingsKey).route(),
                                navigate = { stack.add(SettingsKey.of(it)) },
                                onBack = { if (stack.size > 1) stack.removeLastOrNull() else finish() },
                                openSensorEnd = {},
                                openChoosePump = {},
                            )
                        }
                    }
                }
            }
        }
    }
}
