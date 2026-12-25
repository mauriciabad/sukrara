// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Whether the phone is locked, for the wrist (#248, contracts/alerts/SPEC.md §1 "On the wrist"): the watches say an
 * alert only when it rang with the phone out of the person's hand, until they unlock it. Locked = the screen is off or
 * the lock screen is up (Android's own *user present*, as its notification cooldown counts it: false from SCREEN_OFF,
 * true from USER_PRESENT), so a phone without a lock screen counts as locked with its screen off. The runtime reads
 * [now] at every ring; [locked] is read again on screen off, screen on and unlock (they can't be declared in the
 * manifest: registered while it is collected, by the monitoring service), so an unlock takes the alert off the wrist
 * within the link's settle time.
 */
class PhoneLock(
    context: Context,
) {
    private val context = context.applicationContext

    val locked: Flow<Boolean> =
        callbackFlow {
            fun read() = trySend(runCatching { now(context) }.getOrDefault(true))
            val receiver =
                object : BroadcastReceiver() {
                    override fun onReceive(
                        c: Context,
                        intent: Intent,
                    ) {
                        read()
                        if (intent.action == Intent.ACTION_USER_PRESENT) {
                            launch {
                                delay(UNLOCK_SETTLE_MS)
                                read()
                            }
                        }
                    }
                }
            val filter =
                IntentFilter(Intent.ACTION_SCREEN_OFF).apply {
                    addAction(Intent.ACTION_SCREEN_ON)
                    addAction(Intent.ACTION_USER_PRESENT)
                }
            // System UI tells of the unlock, and Android keeps what isn't the system's own process or this app from a receiver that isn't
            // exported (`BroadcastSkipPolicy`). All three are protected broadcasts: no other app can send them
            context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
            read()
            awaitClose { runCatching { context.unregisterReceiver(receiver) } }
        }.distinctUntilChanged()

    companion object {
        /** The unlock's message can come while Android still says *locked*; after this long (ms) it is over, and looked at once more. */
        const val UNLOCK_SETTLE_MS = 1_500L

        /** The rule (JVM-tested): locked unless the screen is on and no lock screen is up. */
        fun locked(
            interactive: Boolean,
            keyguard: Boolean,
        ): Boolean = !interactive || keyguard

        fun now(context: Context): Boolean =
            locked(
                interactive = context.getSystemService(PowerManager::class.java)?.isInteractive ?: false,
                keyguard = context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked ?: true,
            )
    }
}
