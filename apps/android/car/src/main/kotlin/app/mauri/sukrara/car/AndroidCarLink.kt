// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.car

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import app.mauri.sukrara.core.model.Survived
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

/**
 * Android Auto's own word on whether it shows on a car's screen (what `androidx.car.app`'s `CarConnection` reads, without that
 * library): a broadcast says that something changed, its provider says what. The broadcast can come from any app, so it only makes
 * Sukrara ask. An *unstable* client, as in `:monitor`'s `AndroidRingPhone.inCar`: an Android Auto that crashes while it is asked
 * doesn't take Sukrara with it.
 *
 * The one place that follows it, for the music's cover and for the widgets on the car's screen alike (`CarState.connected`).
 * `AndroidRingPhone` asks for itself, at the moment an alert rings: the alerts depend on nothing here.
 */
internal class AndroidCarLink(
    private val context: Context,
    io: CoroutineDispatcher,
) : CarLink {
    private val looks = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** The last answer. */
    @Volatile private var last: Boolean? = null

    /**
     * Asked at the start and whenever Android Auto says that something changed. In a car also as the phone's screen goes on or off: a
     * goodbye that never came would keep the widgets drawing for nobody. The same after a failure, until there is an answer. Out of a
     * car that asks nothing: it would start Android Auto each time.
     */
    override val connected: Flow<Boolean?> =
        callbackFlow {
            val receiver =
                object : BroadcastReceiver() {
                    override fun onReceive(
                        context: Context,
                        intent: Intent,
                    ) {
                        if (intent.action == UPDATED || last != false) trySend(Unit)
                    }
                }
            val news = IntentFilter(UPDATED)
            news.addAction(Intent.ACTION_SCREEN_ON)
            news.addAction(Intent.ACTION_SCREEN_OFF)
            context.registerReceiver(receiver, news, Context.RECEIVER_EXPORTED)
            launch { looks.collect { trySend(Unit) } }
            trySend(Unit)
            awaitClose { context.unregisterReceiver(receiver) }
        }.conflate()
            .map { onScreen() ?: onceMore() }
            .onEach { last = it }
            .distinctUntilChanged()
            .flowOn(io)

    override fun look() {
        looks.tryEmit(Unit)
    }

    /** One question that failed ends no drive: Android Auto may be starting again. Failing twice, nothing is known. */
    private suspend fun onceMore(): Boolean? {
        delay(AGAIN_MS)
        return onScreen()
    }

    /** False = no car, no Android Auto, or an old one that has no such provider; null = it failed. */
    @Suppress("TooGenericExceptionCaught")
    private fun onScreen(): Boolean? {
        try {
            val auto = context.contentResolver.acquireUnstableContentProviderClient(PROVIDER) ?: return false
            return auto.use { a ->
                a.query(PROVIDER, arrayOf(STATE), null, null, null)?.use {
                    it.moveToFirst() && it.getInt(it.getColumnIndexOrThrow(STATE)) == PROJECTION
                }
            }
        } catch (e: Exception) {
            Survived.report("car link", e)
            return null
        }
    }

    companion object {
        /** The constants of `androidx.car.app.connection.CarConnection`. */
        const val UPDATED = "androidx.car.app.connection.action.CAR_CONNECTION_UPDATED"
        const val AUTHORITY = "androidx.car.app.connection"
        const val STATE = "CarConnectionState"
        const val PROJECTION = 2

        /** How long a failed question waits for its second try, ms. */
        const val AGAIN_MS = 3_000L

        private val PROVIDER: Uri = Uri.parse("content://$AUTHORITY")

        /** Android Auto, on every phone. */
        const val ANDROID_AUTO = "com.google.android.projection.gearhead"
    }
}
