// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.haptics

import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView
import androidx.core.view.HapticFeedbackConstantsCompat
import androidx.core.view.ViewCompat

/**
 * Haptics that confirm what the person just did. Only call these from a user action (a tap, a toggle, a saved
 * value) — never from a passive update such as a new reading: alerts own the phone's vibration for glucose.
 * Goes through androidx's [ViewCompat.performHapticFeedback]: it honours the system's touch-feedback setting and plays the
 * nearest effect where Android doesn't have one yet (toggles, ticks and thresholds are Android 14's).
 */
class Haptics internal constructor(
    private val view: View,
) {
    /** A change was accepted (saved, toggled, added). */
    fun confirm() {
        ViewCompat.performHapticFeedback(view, HapticFeedbackConstantsCompat.CONFIRM)
    }

    /** An action was refused (invalid value, nothing to undo). */
    fun reject() {
        ViewCompat.performHapticFeedback(view, HapticFeedbackConstantsCompat.REJECT)
    }

    /** One option of a set picked (a shuffle, a swatch): a light tick. */
    fun tick() = tick(view)

    /** A wheel passed one more value under the finger: the lightest, frequent tick. */
    fun scrollTick() {
        ViewCompat.performHapticFeedback(view, HapticFeedbackConstantsCompat.SEGMENT_FREQUENT_TICK)
    }

    /** A swipe crossed the point where letting go acts ([on]), or went back before it. */
    fun threshold(on: Boolean) {
        ViewCompat.performHapticFeedback(
            view,
            if (on) {
                HapticFeedbackConstantsCompat.GESTURE_THRESHOLD_ACTIVATE
            } else {
                HapticFeedbackConstantsCompat.GESTURE_THRESHOLD_DEACTIVATE
            },
        )
    }

    /** A long press opened something (a row's menu). */
    fun longPress() {
        ViewCompat.performHapticFeedback(view, HapticFeedbackConstantsCompat.LONG_PRESS)
    }

    /** A toggle switched on / off. */
    fun toggle(on: Boolean) {
        ViewCompat.performHapticFeedback(
            view,
            if (on) HapticFeedbackConstantsCompat.TOGGLE_ON else HapticFeedbackConstantsCompat.TOGGLE_OFF,
        )
    }

    companion object {
        /** [Haptics.tick] for code that has only a window's [view]. */
        fun tick(view: View) {
            ViewCompat.performHapticFeedback(view, HapticFeedbackConstantsCompat.SEGMENT_TICK)
        }
    }
}

/** The [Haptics] of the current view. */
@Composable
fun rememberHaptics(): Haptics {
    val view = LocalView.current
    return remember(view) { Haptics(view) }
}
