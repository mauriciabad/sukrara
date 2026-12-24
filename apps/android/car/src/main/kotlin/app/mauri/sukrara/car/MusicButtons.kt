// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.car

import android.media.session.PlaybackState

/**
 * The music app's own buttons as ours. A button's picture lives in the music app, where the car can't look it up for our card, so it
 * needs one of ours. Which one is only known where the app says what its picture means: apps on media3 do ([ICON_KEY]). The others'
 * buttons are left out: a heart that is really a *dislike* would be worse than none.
 */
internal object MusicButtons {
    /** media3's `MediaConstants.EXTRAS_KEY_COMMAND_BUTTON_ICON_COMPAT`: one of `CommandButton`'s `ICON_` constants. */
    const val ICON_KEY = "androidx.media3.session.EXTRAS_KEY_COMMAND_BUTTON_ICON_COMPAT"

    /** media3's `CommandButton.ICON_…` → our picture. */
    private val ICONS =
        mapOf(
            59517 to R.drawable.car_ic_heart, // ICON_HEART_UNFILLED
            1042557 to R.drawable.car_ic_heart_filled,
            59612 to R.drawable.car_ic_thumb_up, // ICON_THUMB_UP_UNFILLED
            1042652 to R.drawable.car_ic_thumb_up_filled,
            59611 to R.drawable.car_ic_thumb_down, // ICON_THUMB_DOWN_UNFILLED
            1042651 to R.drawable.car_ic_thumb_down_filled,
            57671 to R.drawable.car_ic_add, // ICON_PLUS_CIRCLE_UNFILLED
            1042540 to R.drawable.car_ic_added, // ICON_CHECK_CIRCLE_FILLED
            1040452 to R.drawable.car_ic_shuffle, // ICON_SHUFFLE_OFF
            57411 to R.drawable.car_ic_shuffle_on,
            1040448 to R.drawable.car_ic_repeat, // ICON_REPEAT_OFF
            57408 to R.drawable.car_ic_repeat_on, // ICON_REPEAT_ALL
            57409 to R.drawable.car_ic_repeat_one,
        )

    fun of(actions: List<PlaybackState.CustomAction>): List<MusicButton> =
        actions.mapNotNull { a ->
            val icon = ICONS[a.extras?.getInt(ICON_KEY) ?: 0] ?: return@mapNotNull null
            val name = a.name?.toString().orEmpty()
            if (name.isBlank() || a.action.isNullOrEmpty()) null else MusicButton(a.action, name, icon)
        }
}
