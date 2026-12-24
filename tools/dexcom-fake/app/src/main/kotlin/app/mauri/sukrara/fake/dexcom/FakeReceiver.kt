// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.fake.dexcom

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.Log

/**
 * The adb entry (README.md): one command is one whole post.
 *   adb shell am broadcast -n app.mauri.sukrara.fake.dexcom/.FakeReceiver --ei mgdl 137 --ei trend 1
 * `--ei old 130` posts 130 first and the new glucose 2 s later, as the Dexcom app does; `--ez burst true` posts it three
 * times at once.
 */
class FakeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val nm = context.getSystemService(NotificationManager::class.java)
        FakePost.channels(context)
        if (intent.getBooleanExtra("cancel", false)) return nm.cancelAll()
        val post = try {
            FakePost.from(intent.extras)
        } catch (e: IllegalArgumentException) {
            Log.e(TAG, "refused: ${e.message}")
            return
        }
        fun show(p: FakePost) {
            nm.notify(p.kind.id, p.build(context))
            Log.i(TAG, "posted $p")
        }

        fun new() = repeat(if (intent.getBooleanExtra("burst", false)) BURST else 1) { show(post) }
        val old = intent.getIntExtra("old", 0)
        if (old == 0) return new()
        show(post.copy(mgdl = old))
        val pending = goAsync()
        Handler(Looper.getMainLooper()).postDelayed({
            new()
            pending.finish()
        }, OLD_GAP_MS)
    }

    private companion object {
        const val TAG = "DXFAKE"
        const val BURST = 3
        const val OLD_GAP_MS = 2000L
    }
}
