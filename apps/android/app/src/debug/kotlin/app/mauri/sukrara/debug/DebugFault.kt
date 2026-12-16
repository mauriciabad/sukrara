// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.debug

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import java.io.File

/**
 * `FAULT --es at start|later|native|none [--ei times N]`: the next N starts (default: every one) fail in the app's start,
 * 5 s after it (`later`), or with a native abort, until `none`. Kept in a file, so a start finds it before anything else.
 */
internal object DebugFault {
    private fun file(context: Context) = File(context.createDeviceProtectedStorageContext().filesDir, "debug-fault")

    fun set(
        context: Context,
        intent: Intent,
    ) {
        val at = intent.getStringExtra("at") ?: "none"
        if (at == "none") file(context).delete() else file(context).writeText("$at ${intent.getIntExtra("times", Int.MAX_VALUE)}")
    }

    fun run(context: Context) {
        val f = file(context)
        if (!f.exists()) return
        val (at, times) = f.readText().split(' ').let { it[0] to (it.getOrNull(1)?.trim()?.toIntOrNull() ?: Int.MAX_VALUE) }
        if (times <= 0) return
        if (times != Int.MAX_VALUE) f.writeText("$at ${times - 1}")
        when (at) {
            "start" -> error("planted fault")
            "later" -> Handler(Looper.getMainLooper()).postDelayed({ error("planted fault") }, 5_000)
            "native" -> android.os.Process.sendSignal(android.os.Process.myPid(), 6)
        }
    }
}
