// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.pebble

import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.IBinder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** The Application has the link: the Pebble app starts Sukrara's process with [PebbleListener]. */
interface PebbleHost {
    val pebble: Incoming?

    /** What a message needs: who may bring it, where it goes, and where it is worked on. */
    class Incoming(
        val apps: PebblePhoneApps,
        val link: PebbleLink,
        val scope: CoroutineScope,
    )
}

/**
 * Where the Pebble app brings what a watch sends (PebbleKit Android 2's `RECEIVE_DATA_FROM_WATCH`). It has to be exported
 * without a permission, since the Pebble app has none to show: every call is taken only from the chosen Pebble app, named by
 * Android and checked by its certificate, and any other gets an empty answer, as the library gives.
 */
class PebbleListener : Service() {
    override fun onBind(intent: Intent?): IBinder =
        PebbleWire.Service { uid, request, answer ->
            val host = (applicationContext as? PebbleHost)?.pebble
            val app = host?.apps?.caller(uid)
            if (host == null || app == null || !host.link.listensTo(app)) return@Service answer(Bundle())
            host.scope.launch { answer(runCatching { take(host, app, request) }.getOrDefault(Bundle())) }
        }

    private suspend fun take(
        host: PebbleHost.Incoming,
        app: PebblePhoneApp,
        request: Bundle,
    ): Bundle {
        val uuid = request.getString(PebbleWire.APP) ?: return Bundle()
        val watch = request.getString(PebbleWire.WATCH) ?: return Bundle()
        when (request.getString(PebbleWire.ACTION)) {
            PebbleWire.GOT_DATA -> {
                return PebbleWire.took(host.link.message(app, uuid, watch, PebbleWire.parts(request.getBundle(PebbleWire.DATA))))
            }

            PebbleWire.GOT_OPENED, PebbleWire.GOT_CLOSED -> {
                // the Pebble app waits for this answer before it brings the first message
                host.scope.launch { host.link.moved() }
            }
        }
        return Bundle()
    }
}
