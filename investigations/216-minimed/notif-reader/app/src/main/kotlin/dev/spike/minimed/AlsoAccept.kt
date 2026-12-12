// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.minimed

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Debug option: one more package the listener reads besides Medtronic's (tools/minimed-fake on an emulator).
 *   adb shell am broadcast -n dev.spike.minimed/.AlsoAccept --es package app.mauri.sukrara.fake.minimed
 *   adb shell am broadcast -n dev.spike.minimed/.AlsoAccept --es package off
 * The package must also be in the manifest's <queries>, so the listener can load its resources.
 */
class AlsoAccept : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pkg = intent.getStringExtra("package")?.takeIf { it.isNotBlank() && it != "off" }
        prefs(context).edit().putString(KEY, pkg).apply()
        Log.i("MMSPIKE", "also accepting: ${pkg ?: "nothing"}")
    }

    companion object {
        private const val KEY = "alsoAccept"
        private fun prefs(ctx: Context) = ctx.getSharedPreferences("spike", Context.MODE_PRIVATE)

        fun accepts(ctx: Context, pkg: String) = pkg.startsWith("com.medtronic.") || pkg == prefs(ctx).getString(KEY, null)
    }
}
