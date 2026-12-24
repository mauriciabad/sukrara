// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.desktop

import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.integrations.nightscout.site.NetworkState
import app.mauri.sukrara.monitor.alerts.AlertAlarm
import app.mauri.sukrara.share.transport.NetworkWatch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import java.util.concurrent.CopyOnWriteArraySet

/** The network as the windows' process hears it from the system (`network` messages), for the relays and the sources. */
class HostNetwork : NetworkState, NetworkWatch {
    @Volatile private var up = true
    private val watchers = CopyOnWriteArraySet<() -> Unit>()
    override val back = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    override fun online() = up

    override fun watch(onAvailable: () -> Unit): AutoCloseable {
        watchers += onAvailable
        return AutoCloseable { watchers -= onAvailable }
    }

    /** [again]: a network came (also another one, and after sleep). */
    fun set(online: Boolean, again: Boolean = online) {
        up = online
        if (!again) return
        back.tryEmit(Unit)
        watchers.forEach { it() }
    }
}

/** One alarm of this process: it goes by the wall clock, looked at every few seconds, so a sleep or a changed clock never makes it late. */
class HostAlarm(private val scope: CoroutineScope, private val clock: Clock, private val planned: (Long?) -> Unit = {}, private val ring: suspend () -> Unit) : AlertAlarm {
    private var job: Job? = null

    @Synchronized
    override fun set(at: Long?) {
        job?.cancel()
        planned(at)
        job =
            at?.let {
                scope.launch {
                    while (clock.now().epochSecond < at) delay(((at - clock.now().epochSecond) * 1000).coerceIn(50, LOOK_MS))
                    // on its own: the ring sets the next alarm, which cancels this one
                    scope.launch { ring() }
                }
            }
    }

    private companion object {
        const val LOOK_MS = 5_000L
    }
}
