// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.minimed

import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import app.mauri.sukrara.integrations.notifications.OWN_TASK
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Developer options, watched and never changed (docs/51 D9): MiniMed Mobile won't open after a restart or an update
 * while they are on (docs/49), so Sukrara warns and offers *Turn off* (it opens them). On = Developer options' switch,
 * or USB debugging (only reachable through them: some phones answer the switch's setting late or not at all to apps).
 */
class DevOptionsWatch(
    private val context: Context,
) {
    fun on(): Boolean = read(Settings.Global.DEVELOPMENT_SETTINGS_ENABLED) || read(Settings.Global.ADB_ENABLED)

    private fun read(key: String): Boolean =
        runCatching {
            Settings.Global.getInt(
                context.contentResolver,
                key,
                0,
            ) != 0
        }.getOrDefault(false)

    val flow: Flow<Boolean> =
        callbackFlow {
            val observer =
                object : ContentObserver(Handler(Looper.getMainLooper())) {
                    override fun onChange(selfChange: Boolean) {
                        trySend(on())
                    }
                }
            for (key in listOf(Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, Settings.Global.ADB_ENABLED)) {
                context.contentResolver.registerContentObserver(Settings.Global.getUriFor(key), false, observer)
            }
            trySend(on().also { Log.i(TAG, "developer options on: $it") })
            awaitClose { context.contentResolver.unregisterContentObserver(observer) }
        }.distinctUntilChanged()

    /** Developer options, where the person turns them off. */
    fun page(): Intent = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).addFlags(OWN_TASK)

    private companion object {
        const val TAG = "Sukrara.MiniMed"
    }
}
