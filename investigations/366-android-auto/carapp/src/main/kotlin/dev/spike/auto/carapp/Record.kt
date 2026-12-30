// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.auto.carapp

import android.content.Context

/**
 * Who installed this app, as Android keeps it. In a real car Android Auto lists an app with car templates only if Google Play installed it,
 * or if the system's installer did and named Google Play (read by others in 17.7 and 17.9; the head unit program on a computer skips it).
 */
data class Record(
    val initiating: String?,
    val installing: String?,
) {
    /** What Android Auto goes by. */
    private val source get() = if (initiating == INSTALLER) installing else initiating

    val accepted get() = source == PLAY

    val says
        get() =
            if (accepted) {
                "Android Auto should list this app in a car."
            } else {
                "Android Auto won't list this app in a car: it has to be installed as from Google Play (started by ${initiating ?: "nobody"}, installed by ${installing ?: "nobody"})."
            }

    companion object {
        const val PLAY = "com.android.vending"
        const val INSTALLER = "com.google.android.packageinstaller"

        fun of(context: Context): Record =
            context.packageManager
                .getInstallSourceInfo(
                    context.packageName,
                ).let { Record(it.initiatingPackageName, it.installingPackageName) }
    }
}
