// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.minimed

import android.os.Handler
import android.os.HandlerThread
import app.mauri.sukrara.core.model.Survived
import app.mauri.sukrara.core.model.minimed.MiniMedSnapshot
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The process-wide hand-off from [MiniMedListener] (bound by the system) to [MiniMedSource] (built by the app):
 * whether the listener is [connected], whether the app wants it bound ([wanted]: MiniMed is the source, or its setup
 * step is open; null until the app knows), and where posts go ([receiver]). One looper ([dispatcher]) does MiniMed's
 * work off the main thread: inflating its layout, masking its arrows, the self-check.
 */
object MiniMedFeed {
    /** What the listener tells the source. Every call comes on MiniMed's looper and only hands off. */
    interface Receiver {
        /** A post of a trusted package, [snapshot] read with [vocabulary] (its words at its [versionCode]). */
        fun posted(
            pkg: String,
            versionCode: Long,
            snapshot: MiniMedSnapshot,
            vocabulary: LoadedVocabulary,
        )

        /**
         * An alerting post (not ongoing) of a trusted package (#288): the pump's alerts on *Pump Notifications*, or any
         * other of MiniMed's notifications, read with MiniMed's words ([vocabulary]); [key] = the notification's key (its
         * removal clears the alarm).
         */
        fun alert(
            pkg: String,
            versionCode: Long,
            key: String,
            snapshot: MiniMedSnapshot,
            vocabulary: LoadedVocabulary,
        )

        /** The alerting post [key] went away (dismissed on the phone or by MiniMed). */
        fun alertRemoved(key: String)

        /** The alerting posts showing now ([keys]), after the listener handed them again at its connect. */
        fun alertsShowing(keys: Set<String>)

        /** A post Sukrara can't read: a package not signed by Medtronic, or one whose words didn't load. */
        fun refused(pkg: String)

        /** MiniMed's status notification went away, or isn't there when the listener connects. */
        fun removed()

        /** MiniMed was updated or installed: check the new version before trusting it. */
        fun updated(pkg: String)
    }

    private val bound = MutableStateFlow(false)

    /** The listener is bound, so posts arrive. [joined] and [left] say it. */
    val connected: StateFlow<Boolean> = bound.asStateFlow()

    /** The listener bound now: an older one's late goodbye says nothing about it (main thread). */
    private var listener: Any? = null

    /** [by] is bound; [again] hands its current posts. */
    fun joined(
        by: Any,
        again: () -> Unit,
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

    val wanted = MutableStateFlow<Boolean?>(null)

    @Volatile var receiver: Receiver? = null

    /** Hands the listener's current posts again (a receiver that came after the listener connected), null = not bound. */
    @Volatile var reread: (() -> Unit)? = null
        private set

    private val thread: HandlerThread by lazy { HandlerThread("minimed").apply { start() } }

    val handler: Handler by lazy { Handler(thread.looper) }

    /**
     * Runs [work] (one post, one removal) on MiniMed's looper. One that fails is noted and the next one goes on: an error
     * thrown on a looper ends the process, at every post again while MiniMed's notification shows (#315).
     */
    fun post(work: () -> Unit) {
        handler.post {
            try {
                work()
            } catch (e: Throwable) {
                Survived.report("minimed post", e)
            }
        }
    }

    val dispatcher: CoroutineDispatcher by lazy { handler.asCoroutineDispatcher("minimed") }
}
