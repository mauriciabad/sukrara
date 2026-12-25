// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.platform

import android.os.Build

/**
 * What the phone's Android has, where a plain `SDK_INT` isn't enough (#371).
 *
 * `Build.VERSION.SDK_INT_FULL` is itself a field of Android 16. In the built app D8 answers it on an older phone (`SDK_INT` with
 * no minor version); a unit test doesn't go through D8, so it is read behind `SDK_INT`.
 */
object PhoneVersion {
    /** Live Updates (promoted ongoing notifications): Android 16 QPR2. */
    val hasLiveUpdates: Boolean
        get() =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA &&
                Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.BAKLAVA_1
}
