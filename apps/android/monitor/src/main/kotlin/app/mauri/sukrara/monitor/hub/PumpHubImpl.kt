// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.hub

import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.DispatcherProvider
import app.mauri.sukrara.core.model.pump.PumpFeed
import app.mauri.sukrara.core.model.pump.PumpHub
import app.mauri.sukrara.core.model.pump.PumpSource
import app.mauri.sukrara.core.model.pump.PumpState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * THE pump hub ([PumpHub]), beside the glucose hub: every attached [PumpSource]'s updates merged into its own
 * [PumpFeed], and [state] = the one [app.mauri.sukrara.core.model.pump.PumpPick] chooses (the highest-ranked fresh
 * source). Bookkeeping runs on one serial dispatcher; [start] re-picks every minute, so a source that turns old hands
 * over to a fresh one without a new update. A3 stores each update before it lands here and replays the stores at start.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PumpHubImpl(
    private val scope: CoroutineScope,
    dispatchers: DispatcherProvider,
    private val clock: Clock,
) : PumpHub {
    private val serial = dispatchers.default.limitedParallelism(1)
    private val mutableState = MutableStateFlow(PumpState.None)
    override val state: StateFlow<PumpState> = mutableState.asStateFlow()

    // serial dispatcher only
    private val feeds = LinkedHashMap<String, PumpFeed>()
    private val jobs = HashMap<String, Job>()

    /** Re-picks the source every [TICK_MS] while two or more are attached. */
    fun start(): Job =
        scope.launch(serial) {
            while (true) {
                delay(TICK_MS)
                if (feeds.size > 1) publish()
            }
        }

    /** [source] feeds the hub until the caller is cancelled; attaching the same id again replaces the first. */
    override suspend fun attach(source: PumpSource) {
        val id = source.info.id
        withContext(serial) {
            jobs[id]?.cancelAndJoin()
            val self = coroutineContext[Job]!!
            jobs[id] = self
            feeds[id] = PumpFeed(source.info)
            publish()
            try {
                source.updates.collect { u ->
                    feeds[id] = feeds.getValue(id).apply(u, clock.now().epochSecond)
                    publish()
                }
            } finally {
                withContext(NonCancellable) {
                    if (jobs[id] === self) {
                        jobs -= id
                        feeds -= id
                        publish()
                    }
                }
            }
        }
    }

    private fun publish() {
        mutableState.value = PumpState.of(clock.now().epochSecond, feeds.values.toList())
    }

    companion object {
        const val TICK_MS = 60_000L
    }
}
