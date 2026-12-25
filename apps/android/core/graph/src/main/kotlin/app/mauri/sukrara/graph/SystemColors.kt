// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import android.content.Context
import android.graphics.Path
import android.graphics.RectF
import android.os.Build

/**
 * The phone's Material You colours by role. Android names the roles from 14 on; Android 13 has only the palettes
 * they come from, so there each role is its nearest tone (#371).
 */
object SystemColors {
    fun surfaceContainer(
        context: Context,
        dark: Boolean,
    ): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            context.pick(dark, android.R.color.system_surface_container_light, android.R.color.system_surface_container_dark)
        } else {
            context.pick(dark, android.R.color.system_neutral1_50, android.R.color.system_neutral1_900)
        }

    fun surfaceContainerHigh(
        context: Context,
        dark: Boolean,
    ): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            context.pick(dark, android.R.color.system_surface_container_high_light, android.R.color.system_surface_container_high_dark)
        } else {
            context.pick(dark, android.R.color.system_neutral1_50, android.R.color.system_neutral1_800)
        }

    fun onSurface(
        context: Context,
        dark: Boolean,
    ): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            context.pick(dark, android.R.color.system_on_surface_light, android.R.color.system_on_surface_dark)
        } else {
            context.pick(dark, android.R.color.system_neutral1_900, android.R.color.system_neutral1_100)
        }

    fun onSurfaceVariant(
        context: Context,
        dark: Boolean,
    ): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            context.pick(dark, android.R.color.system_on_surface_variant_light, android.R.color.system_on_surface_variant_dark)
        } else {
            context.pick(dark, android.R.color.system_neutral2_700, android.R.color.system_neutral2_200)
        }

    fun outlineVariant(
        context: Context,
        dark: Boolean,
    ): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            context.pick(dark, android.R.color.system_outline_variant_light, android.R.color.system_outline_variant_dark)
        } else {
            context.pick(dark, android.R.color.system_neutral2_200, android.R.color.system_neutral2_700)
        }

    private fun Context.pick(
        dark: Boolean,
        light: Int,
        night: Int,
    ) = getColor(if (dark) night else light)
}

/** The box of the path's ink. The overload without `exact` is Android 16's; the flag has long been ignored. */
@Suppress("DEPRECATION")
internal fun Path.ink(): RectF = RectF().also { computeBounds(it, true) }
