// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.notifications

import android.os.Handler
import android.os.HandlerThread
import app.mauri.sukrara.core.model.Survived
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The one notification listener ([AppNotificationListener], bound by the system) as the rest of the process sees it: whether
 * it is [connected], and the looper ([post], [dispatcher]) where every reader's work runs off the main thread: inflating a
 * layout, comparing its pictures, a self-check. What it reads goes through each app's [AppFeed].
 */
object AppNotifications {
    private val bound = MutableStateFlow(false)

    /** The listener is bound, so posts arrive. [joined] and [left] say it. */
    val connected: StateFlow<Boolean> = bound.asStateFlow()

    /** The listener bound now: an older one's late goodbye says nothing about it (main thread). */
    private var listener: Any? = null

    /** [by] is bound; [again] hands its current posts. */
    fun joined(
        by: Any,
        again: (AppFeed<*>?) -> Unit,
    ) {
        listener = by
        reread = again
        bound.value = true
    }

    /** [by] isn't bound any more: it asked to be unbound (Android doesn't say so then), or the system ended it. */
    fun left(by: Any) {
        if (listener !== by) return
        listener = null
        reread = null
        bound.value = false
    }

    /**
     * Hands the listener's current posts again (a receiver that came after the listener connected), those of one feed or, with
     * null, of every one; null = not bound.
     */
    @Volatile var reread: ((AppFeed<*>?) -> Unit)? = null
        private set

    private val thread: HandlerThread by lazy { HandlerThread("notifications").apply { start() } }

    val handler: Handler by lazy { Handler(thread.looper) }

    /**
     * Runs [work] (one post, one removal) on the readers' looper. One that fails is noted and the next one goes on: an error
     * thrown on a looper ends the process, at every post again while the app's notification shows (#315).
     */
    fun post(work: () -> Unit) {
        handler.post {
            try {
                work()
            } catch (e: Throwable) {
                Survived.report("notification post", e)
            }
        }
    }

    val dispatcher: CoroutineDispatcher by lazy { handler.asCoroutineDispatcher("notifications") }
}
