// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.debug

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import app.mauri.sukrara.graph
import app.mauri.sukrara.integrations.minimed.CareLinkBegin
import app.mauri.sukrara.integrations.minimed.CareLinkSignInActivity
import kotlinx.coroutines.launch

/**
 * Debug builds only: CareLink's sign-in from no page (docs/51 M3, the `CARELINK` command's fake), for walking the Auth
 * Tab and the WebView on an emulator: `adb shell am start -n app.mauri.sukrara/.debug.DebugCareLinkActivity --es country
 * ES`. It runs the channel's begin, opens the sign-in and hands the page's answer to the channel; the outcome goes to
 * logcat (`SukraraDebug`). The app's own pages sign in the same way.
 */
class DebugCareLinkActivity : ComponentActivity() {
    private val signIn =
        registerForActivityResult(CareLinkSignInActivity.Contract()) { callback ->
            lifecycleScope.launch {
                val r = graph.integrations.careLinkChannel.finish(callback)
                Log.i(TAG, "CARELINK sign-in: ${if (callback == null) "closed" else "came back"} -> $r")
                finish()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return
        val country = intent.getStringExtra("country") ?: "ES"
        lifecycleScope.launch {
            graph.ready.await()
            val integrations = graph.integrations
            when (val b = integrations.careLinkChannel.begin(country)) {
                is CareLinkBegin.Page -> {
                    Log.i(
                        TAG,
                        "CARELINK sign-in: opening ${if (integrations.careLinkWebView || CareLinkSignInActivity.authTabBrowser(
                                this@DebugCareLinkActivity,
                            ) == null
                        ) {
                            "the WebView"
                        } else {
                            "an Auth Tab"
                        }}",
                    )
                    signIn.launch(CareLinkSignInActivity.Page(b.url, b.scheme, integrations.careLinkWebView))
                }

                else -> {
                    Log.i(TAG, "CARELINK sign-in: $b")
                    finish()
                }
            }
        }
    }

    private companion object {
        const val TAG = "SukraraDebug"
    }
}
