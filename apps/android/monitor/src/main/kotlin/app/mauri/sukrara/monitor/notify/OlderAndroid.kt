// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.notify

import android.app.Notification
import android.app.NotificationManager
import android.os.Build

/** Whether an alarm may open full screen: the person's switch from Android 14 on; before, granted with the install (#371). */
val NotificationManager.fullScreenAllowed: Boolean
    get() = Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE || canUseFullScreenIntent()

/** A bar of [perMille] (null = no known end): Android 16's progress card; before, the plain progress bar every version has. */
fun Notification.Builder.progress(perMille: Int?): Notification.Builder =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
        setStyle(
            Notification
                .ProgressStyle()
                .setProgressSegments(listOf(Notification.ProgressStyle.Segment(PROGRESS_MAX)))
                .apply { if (perMille == null) setProgressIndeterminate(true) else setProgress(perMille) },
        )
    } else {
        setStyle(null).setProgress(PROGRESS_MAX, perMille ?: 0, perMille == null)
    }

/**
 * Stays in the shade until it is over, and a swipe takes it away: Android 14 lets a person swipe an ongoing notification, before it one
 * that a swipe must reach can't be ongoing.
 */
fun Notification.Builder.ongoingButSwiped(): Notification.Builder =
    setOngoing(Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE)

/** The Live Update chip's text; nothing shows it before Android 16. */
fun Notification.Builder.chipText(text: String): Notification.Builder =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) setShortCriticalText(text) else this

private const val PROGRESS_MAX = 1000
