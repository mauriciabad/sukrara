// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.notifications

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The listener's own unbind, for good. Android ignores an unbind while the listener is snoozed (`ManagedServices
 * .setComponentState`: the state doesn't change), and it binds a snoozed one by itself 10 s after an app update. The service
 * would stay bound and deaf, and no later rebind would help, as it is "already bound" (#315). So a [rebind] first: it ends
 * the snooze, and does nothing else while bound. Then the [unbind] counts.
 */
internal fun unbindForGood(
    rebind: () -> Unit,
    unbind: () -> Unit,
) {
    rebind()
    unbind()
}

/**
 * Keeps the notification listener bound while a source wants it (docs/51 "Rebind after process death or an update"). Wanted,
 * not bound and the access allowed → a rebind at once, whatever made it so (the listener's own unbind, a process that starts
 * with it snoozed, the system's), and again after [WAITS] until it is bound: a request the system loses is only late. Still
 * not bound after [TOGGLE_AFTER] requests → the component toggle too (once per process, [ListenerAccess.toggle]): Android
 * answers a rebind only for a listener that unbound itself. Nothing runs while it is bound or nobody wants it.
 */
class ListenerKeeper(
    private val access: () -> Boolean,
    private val connected: Flow<Boolean>,
    private val rebind: () -> Unit,
    private val toggle: () -> Unit,
) {
    private val looks = Channel<Unit>(Channel.CONFLATED)

    /** The access may have changed (a page came back): looks now, not at the next try. */
    fun look() {
        looks.trySend(Unit)
    }

    /** Runs for the app's life. */
    suspend fun keep(wanted: Flow<Boolean>) =
        combine(wanted, connected) { w, c -> w && !c }.distinctUntilChanged().collectLatest { missing ->
            var asked = 0
            while (missing) {
                if (access()) {
                    if (asked >= TOGGLE_AFTER) toggle()
                    rebind()
                    asked++
                } else {
                    asked = 0
                }
                // a look asks at once and doesn't count as a try that went unanswered
                val looked = withTimeoutOrNull(WAITS[asked.coerceAtMost(WAITS.lastIndex)]) { looks.receive() } != null
                if (looked && asked > 0) asked--
            }
        }

    internal companion object {
        /** How long after each request (ms), the last one from then on; the first: how soon a new access is seen. */
        val WAITS = listOf(30_000L, 3_000L, 12_000L, 30_000L, 60_000L)

        /** Unanswered requests (15 s) before the component toggle. */
        const val TOGGLE_AFTER = 2
    }
}
