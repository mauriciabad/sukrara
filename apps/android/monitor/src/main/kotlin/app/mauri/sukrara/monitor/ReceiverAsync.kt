// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor

import android.content.BroadcastReceiver
import android.util.Log
import app.mauri.sukrara.core.model.Survived
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Runs [block] off the main thread within the broadcast's time ([BroadcastReceiver.goAsync]: 10 s for the shortest, and
 * Android stops an app that takes longer: https://developer.android.com/topic/performance/anrs/diagnose-and-fix-anrs), then
 * finishes it. At the end of that time [block] is cut off and the broadcast finished at once, also while something in it
 * that can't be cut off (an alert already on its way, #361) goes on in the process. A failure or a timeout is logged under [what] (an action name, never data) and never takes the process (and the
 * monitoring service) down. The one helper of every monitor and alert receiver.
 */
internal fun BroadcastReceiver.runAsync(
    what: String,
    block: suspend () -> Unit,
) {
    val pending = goAsync()
    // null where nothing was broadcast: a test that calls onReceive itself
    receiverScope.runBroadcast(what, { pending?.finish() }, block)
}

/** [runAsync]'s own part, without Android's (its test runs it on a made-up clock). */
@Suppress("TooGenericExceptionCaught")
internal fun CoroutineScope.runBroadcast(
    what: String,
    finish: () -> Unit,
    block: suspend () -> Unit,
) = launch {
    val work =
        launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // also out of memory: the broadcast is over, the service and its alarms aren't
                Survived.report("receiver $what", e)
            }
        }
    try {
        if (withTimeoutOrNull(RECEIVER_BUDGET_MS) { work.join() } == null) {
            Log.w(RECEIVER_TAG, "$what timed out")
            work.cancel()
        }
    } finally {
        finish()
    }
}

/**
 * The alert [check], and [next] (the service's start) once it is done or its share of the time is over. What it had decided
 * by then still rings, beside [next]: this returns only after it, so the broadcast keeps the phone awake for it.
 */
internal suspend fun <T> afterAlertCheck(
    check: suspend () -> Unit,
    next: suspend () -> T,
): T =
    coroutineScope {
        val work = launch { check() }
        if (withTimeoutOrNull(ALERT_CHECK_BUDGET_MS) { work.join() } == null) {
            Log.w(RECEIVER_TAG, "alert check timed out")
            work.cancel()
        }
        next()
    }

/**
 * An alert [check] that Android may end before it is done: it runs [again] in a minute, set before it starts and called off once
 * it is over ([app.mauri.sukrara.monitor.service.AndroidAlarms.checkAgain]). Cut off, it stays set.
 */
internal suspend fun checkOrAgain(
    again: (Boolean) -> Unit,
    check: suspend () -> Unit,
) {
    again(true)
    check()
    again(false)
}

/** The alert check's share of [RECEIVER_BUDGET_MS] (alarm, boot): the service start after it always gets the rest. */
internal const val ALERT_CHECK_BUDGET_MS = 6_000L

/** Below the 10 s a receiver may run after goAsync. */
internal const val RECEIVER_BUDGET_MS = 9_000L
private const val RECEIVER_TAG = "Sukrara.receiver"

/**
 * The receivers' process-wide scope. It can't come from the app graph's dispatchers: a receiver is often the first
 * thing a cold process runs, and it must be able to start before the graph is ready.
 */
private val receiverScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
