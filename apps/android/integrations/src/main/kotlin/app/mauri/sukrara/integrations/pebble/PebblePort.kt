// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.pebble

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.IBinder
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** A watch the Pebble app has connected now: [id] is that app's name for it (a serial number in Pebble's own: never logged). */
data class PebbleDevice(
    val id: String,
    val name: String,
    val platform: String?,
    /** The UUID of what is open on it; null = not known. */
    val open: String?,
)

/** How Sukrara reaches a Pebble: the chosen Pebble app on this phone ([PebbleKit]). Tests swap it. */
interface PebblePort {
    fun installed(): Map<PebblePhoneApp, PebbleTrust>

    /** The watches connected now with what is open on each; null = [app] didn't say. Starts [app] if Android had ended it. */
    suspend fun watches(app: PebblePhoneApp): List<PebbleDevice>?

    /** Whenever [app]'s watches change (one connects or goes), told by Android without keeping [app] awake. */
    fun changes(app: PebblePhoneApp): Flow<Unit>

    /** Whether other apps can bind [PebbleListener]: only while Pebble is on. Android keeps it, also through an update. */
    fun receive(on: Boolean)

    /** Sends [parts] to the watch app [uuid] on [watch]. */
    suspend fun send(
        app: PebblePhoneApp,
        uuid: String,
        watch: String,
        parts: Map<Int, ByteArray>,
    ): PebbleSent

    /** Opens the watch app [uuid] on [watch]; false = the Pebble app didn't take it. Whether it opened, only the watch app says. */
    suspend fun open(
        app: PebblePhoneApp,
        uuid: String,
        watch: String,
    ): Boolean
}

/** [PebblePort] over PebbleKit Android 2 ([PebbleWire]): the service to send with, the provider that says what is connected. */
class PebbleKit(
    context: Context,
    private val apps: PebblePhoneApps,
    io: CoroutineDispatcher,
) : PebblePort {
    private val context = context.applicationContext
    private val lock = Mutex()
    private val asking = CoroutineScope(SupervisorJob() + io)

    @Volatile private var bound: Bound? = null

    private inner class Bound(
        val app: PebblePhoneApp,
    ) : ServiceConnection {
        val binder = CompletableDeferred<IBinder?>()

        override fun onServiceConnected(
            name: ComponentName?,
            service: IBinder?,
        ) {
            binder.complete(service)
        }

        // Android would bring it back by itself: the next send binds again, after a new look at the certificate
        override fun onServiceDisconnected(name: ComponentName?) = drop()

        override fun onBindingDied(name: ComponentName?) = drop()

        override fun onNullBinding(name: ComponentName?) = drop()

        fun drop() {
            binder.complete(null)
            if (bound === this) bound = null
            runCatching { context.unbindService(this) }
        }
    }

    override fun installed() = apps.installed()

    private suspend fun service(app: PebblePhoneApp): IBinder? =
        lock.withLock {
            if (apps.trust(app) != PebbleTrust.Known) {
                bound?.drop()
                return null
            }
            bound?.let { b ->
                if (b.app == app && b.binder.isCompleted) {
                    b.binder
                        .await()
                        ?.takeIf { it.isBinderAlive }
                        ?.let { return it }
                }
                b.drop()
            }
            val b = Bound(app)
            bound = b
            val ok =
                runCatching {
                    context.bindService(Intent(PebbleWire.SEND).setPackage(app.pkg), b, Context.BIND_AUTO_CREATE)
                }.getOrDefault(false)
            val binder = if (ok) withTimeoutOrNull(BIND_MS) { b.binder.await() } else null
            if (binder == null) b.drop()
            binder
        }

    private suspend fun ask(
        app: PebblePhoneApp,
        action: String,
        uuid: String,
        watch: String,
        parts: Map<Int, ByteArray>? = null,
    ): PebbleSent {
        val request =
            Bundle().apply {
                putString(PebbleWire.ACTION, action)
                putString(PebbleWire.APP, uuid)
                putStringArray(PebbleWire.WATCHES, arrayOf(watch))
                parts?.let { putBundle(PebbleWire.DATA, PebbleWire.dictionary(it)) }
            }
        val service = service(app) ?: return PebbleSent.NoAnswer
        val answer = PebbleWire.ask(service, request, ANSWER_MS) ?: return PebbleSent.NoAnswer
        return PebbleWire.results(answer)[watch] ?: PebbleSent.NoAnswer
    }

    override suspend fun send(
        app: PebblePhoneApp,
        uuid: String,
        watch: String,
        parts: Map<Int, ByteArray>,
    ) = ask(app, PebbleWire.DO_SEND, uuid, watch, parts)

    override suspend fun open(
        app: PebblePhoneApp,
        uuid: String,
        watch: String,
    ) = ask(app, PebbleWire.DO_START, uuid, watch) == PebbleSent.Taken

    /** The provider waits for the Pebble app's start (BasePebbleKitProvider `initializedLatch`), so it is asked with an end. */
    override suspend fun watches(app: PebblePhoneApp): List<PebbleDevice>? {
        if (apps.trust(app) != PebbleTrust.Known) return null
        val stop = CancellationSignal()
        val rows =
            asking.async {
                runCatching {
                    query(app, WATCHES, listOf("ID", "NAME", "PLATFORM"), stop)?.mapNotNull { w ->
                        val id = w[0] ?: return@mapNotNull null
                        val open = query(app, "$OPEN/${Uri.encode(id)}", listOf("ID"), stop)?.firstOrNull()?.get(0)
                        PebbleDevice(id, w[1].orEmpty(), w[2], open)
                    }
                }.getOrNull()
            }
        return withTimeoutOrNull(QUERY_MS) { rows.await() }.also { if (it == null) runCatching { stop.cancel() } }
    }

    private fun query(
        app: PebblePhoneApp,
        path: String,
        columns: List<String>,
        stop: CancellationSignal,
    ): List<List<String?>>? =
        context.contentResolver.query(Uri.parse("${at(app)}/$path"), columns.toTypedArray(), null, null, null, stop)?.use { c ->
            buildList { while (c.moveToNext()) add(columns.indices.map(c::getString)) }
        }

    override fun changes(app: PebblePhoneApp): Flow<Unit> =
        callbackFlow {
            val watching =
                object : ContentObserver(null) {
                    override fun onChange(self: Boolean) {
                        trySend(Unit)
                    }
                }
            // what is open on a watch is under the watch's own address: told of too
            for (path in listOf(WATCHES, OPEN)) {
                runCatching { context.contentResolver.registerContentObserver(Uri.parse("${at(app)}/$path"), true, watching) }
            }
            awaitClose { context.contentResolver.unregisterContentObserver(watching) }
        }.conflate()

    override fun receive(on: Boolean) {
        val state = if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        val listener = ComponentName(context, PebbleListener::class.java)
        runCatching { context.packageManager.setComponentEnabledSetting(listener, state, PackageManager.DONT_KILL_APP) }
    }

    private fun at(app: PebblePhoneApp) = "content://${app.pkg}.pebblekit"

    internal companion object {
        // PebbleKitProviderContract's paths
        const val WATCHES = "connectedWatches"
        const val OPEN = "activeApp"

        const val BIND_MS = 5_000L

        /** Longer than the 10 s the Pebble app gives the watch, so its own answer comes first. */
        const val ANSWER_MS = 12_000L
        const val QUERY_MS = 5_000L
    }
}
