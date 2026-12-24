// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings

import android.os.Build
import androidx.annotation.StringRes

/**
 * The texts that name a swipe on a notification, as this phone's Android allows it (#371): the glucose notification, with the
 * alerts and the warm-up countdown in it, can be swiped away from Android 14 on. (The version is 0 in a test without Android.)
 */
internal object SwipeTexts {
    private val stays: Boolean
        get() = Build.VERSION.SDK_INT in 1 until Build.VERSION_CODES.UPSIDE_DOWN_CAKE

    /** What counts as an answer to an alert. */
    @get:StringRes
    val escalation: Int
        get() = if (stays) R.string.st_escalation_footer_13 else R.string.st_escalation_footer

    /** The foot of Settings › Sensor end. */
    @get:StringRes
    val sensorEnd: Int
        get() = if (stays) R.string.st_sensorend_footer_13 else R.string.st_sensorend_footer
}
