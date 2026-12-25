// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.platform

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.mauri.sukrara.core.designsystem.R
import app.mauri.sukrara.designsystem.rows.Greyed

/** THE reason of what a newer Android brought (#371; docs/SETTINGS.md: greyed with its reason, never hidden). */
object NeedsAndroid {
    /** Null on Android [sdk] or newer, else "Needs Android [name] or newer". */
    @Composable
    fun greyed(
        sdk: Int,
        name: String,
    ): Greyed? = if (Build.VERSION.SDK_INT >= sdk) null else Greyed(stringResource(R.string.ds_needs_android, name))

    /**
     * Whether root can do anything for Sukrara: its part in System UI takes the glucose only from Sukrara, and before Android 14 a
     * broadcast can't say who sent it (`SystemUiHook`). Before it nothing asks for root. (The version is 0 in a test without Android.)
     */
    val rootWorks: Boolean get() = Build.VERSION.SDK_INT !in 1 until Build.VERSION_CODES.UPSIDE_DOWN_CAKE

    /** Why what uses root can't be used here, null = it can ([rootWorks]). */
    @Composable
    fun root(): Greyed? = greyed(Build.VERSION_CODES.UPSIDE_DOWN_CAKE, "14")
}
