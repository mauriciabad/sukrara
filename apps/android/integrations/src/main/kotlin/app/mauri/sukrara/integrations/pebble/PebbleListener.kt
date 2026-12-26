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

    /** What a message needs: where it goes, and where it is worked on. */
    class Incoming(
        val link: PebbleLink,
        val scope: CoroutineScope,
    )
}

/**
 * Where the Pebble app brings what a watch sends (PebbleKit Android 2's `RECEIVE_DATA_FROM_WATCH`). Any app on the phone can bind
 * it, since the Pebble apps hold no permission that Sukrara could ask for: the library's own is defined by nobody any more, and
 * one that Sukrara defined could be asked for by anybody. So:
 * - it is switched off ([PebblePort.receive]) until the person has turned Pebble on and a known Pebble app is here;
 * - every call is looked at before anything of it is read: who calls, by the uid Android gives, its package and its signing
 *   certificate ([PebblePhoneApps.caller]). A stranger gets no answer at all, always the same, and leaves nothing behind;
 * - the real one is taken only while it is the chosen one, else it gets an empty answer, as the library gives.
 */
class PebbleListener : Service() {
    /** Who is known (tests sign their own). */
    internal lateinit var apps: PebblePhoneApps

    override fun onCreate() {
        super.onCreate()
        if (!::apps.isInitialized) apps = PebblePhoneApps(this)
    }

    override fun onBind(intent: Intent?): IBinder =
        PebbleWire.Service(apps::caller) { app, request, answer ->
            val host = (applicationContext as? PebbleHost)?.pebble
            if (host == null || !host.link.listensTo(app)) return@Service answer(Bundle())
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
