// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.fake.minimed

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * The adb broadcast entry: hands the extras to [FakeService], or posts a pump alert ([FakeAlert]).
 *   adb shell am broadcast -n app.mauri.sukrara.fake.minimed/.FakeReceiver --ei mgdl 137 --ei arrows 1
 * Starting a foreground service from a broadcast needs the app exempt from background limits, which the README's
 * setup does (`dumpsys deviceidle whitelist +…`); once the service runs, a command is a plain startService.
 */
class FakeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // a pump alert (#288) is a plain post: no service
        if (FakeAlert.handles(intent.extras)) return FakeAlert.run(context, intent.extras!!)
        if (!FakeService.running && intent.getBooleanExtra("cancel", false)) return
        val forward = Intent(context, FakeService::class.java).putExtras(intent)
        try {
            if (FakeService.running) context.startService(forward) else context.startForegroundService(forward)
        } catch (e: IllegalStateException) {
            Log.e(
                FakeService.TAG,
                "couldn't start the service (${e.javaClass.simpleName}): run `adb shell dumpsys deviceidle whitelist " +
                    "+${context.packageName}` once, or start it with am start-foreground-service",
            )
        }
    }
}
