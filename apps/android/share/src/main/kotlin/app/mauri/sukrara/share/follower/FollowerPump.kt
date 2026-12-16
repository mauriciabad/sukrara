// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.share.follower

import app.mauri.sukrara.core.model.keep
import app.mauri.sukrara.core.model.pump.PumpAlarmsNow
import app.mauri.sukrara.core.model.pump.PumpPerson
import app.mauri.sukrara.core.model.pump.PumpSource
import app.mauri.sukrara.core.model.pump.PumpSourceInfo
import app.mauri.sukrara.core.model.pump.PumpUpdate
import app.mauri.sukrara.protocol.event.PumpPayload
import app.mauri.sukrara.protocol.event.PumpRows
import app.mauri.sukrara.share.pump.PumpWire
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow

/** How a follower hands the wearer's pump to this phone's pump hub (`PumpHub.attach`, until cancelled). */
fun interface PumpAttach {
    suspend fun attach(source: PumpSource)

    companion object {
        /** No pump hub (tests): nothing is attached. */
        val None = PumpAttach { }
    }
}

/**
 * The wearer's pump as one source of this phone's pump hub (PROTOCOL-v2 "Pump"): `sukrara`, rank `sukrara`, with the
 * wearer's source info. Each accepted pump event is one update and each chunk's `p` one update covering its hour
 * ([PumpWire]); a "no pump" event detaches it; a new source info attaches again under the same id (the hub replaces
 * it). A pump the wearer's app can't say is theirs ([PumpPerson.relayed]: an older version shares one) is no pump here.
 * Attached only while the follower is hosted ([start] / [stop]); chunk rows that come before any pump event wait in
 * memory for it. Not thread-safe: the follower engine calls it under its lock.
 */
class FollowerPump(
    private val hub: PumpAttach,
    /**
     * The wearer has no pump: the hub lets go of the one it only replayed from its stores at start (an attached one leaves
     * with its [PumpAttach.attach]).
     */
    private val gone: suspend () -> Unit = {},
) {
    private var scope: CoroutineScope? = null
    private var info: PumpSourceInfo? = null
    private var updates: Channel<PumpUpdate>? = null
    private var job: Job? = null
    private var leaving: Job? = null

    /** The wearer's newest event is a pump not known to be theirs: its hours' rows are dropped too. */
    private var refused = false
    private val waiting = ArrayDeque<PumpUpdate>()
    private val _alarms = MutableStateFlow<PumpAlarmsNow?>(null)

    /**
     * The wearer's pump alarms as the newest pump event says them (contracts/alerts/SPEC.md §8): what this phone's pump
     * alerts read; null = no pump event heard in this run (nothing changes). [stop] keeps it (a connection that ends
     * says nothing about the pump); [forget] drops it.
     */
    val alarms: StateFlow<PumpAlarmsNow?> = _alarms.asStateFlow()

    /** Hosted in [scope] (the connection's): [newest] (the record's newest pump event) brings the source back. */
    fun start(
        scope: CoroutineScope,
        newest: PumpPayload?,
    ) {
        this.scope = scope
        newest?.let(::onPump)
    }

    /** Not hosted any more: the source leaves the hub (its stored rows stay). */
    fun stop() {
        detach()
        scope = null
        waiting.clear()
    }

    /** Another person, or *Stop following*: their pump's alarms are no longer this phone's to ring. */
    fun forget() {
        _alarms.value = null
        refused = false
    }

    fun onPump(payload: PumpPayload) {
        refused = payload.src?.let { PumpPerson.relayed(it.id) } == false
        val p = if (refused) PumpPayload() else payload
        _alarms.value = PumpWire.alarmsNow(p)
        val i = PumpWire.info(p)
        val u = PumpWire.update(p)
        if (i == null || u == null) {
            detach()
            leaving = scope?.keep("followed pump gone") { gone() }
            // rows that came before are that pump's too
            waiting.clear()
            return
        }
        val out = if (i == info) updates else attach(i)
        out ?: return
        out.trySend(u)
        while (waiting.isNotEmpty()) out.trySend(waiting.removeFirst())
    }

    fun onChunk(
        hour: Long,
        rows: PumpRows,
    ) {
        if (refused) return
        val u = PumpWire.update(hour, rows)
        val out = updates
        if (out != null) {
            out.trySend(u)
        } else {
            waiting.addLast(u)
            while (waiting.size > WAITING_MAX) waiting.removeFirst()
        }
    }

    private fun attach(i: PumpSourceInfo): Channel<PumpUpdate>? {
        val s = scope ?: return null
        val ch = Channel<PumpUpdate>(Channel.UNLIMITED)
        val source =
            object : PumpSource {
                override val info = i
                override val updates: Flow<PumpUpdate> = ch.receiveAsFlow()
            }
        // the hub replaces a source of the same id itself: the old attach ends there
        val before = leaving
        job =
            s.keep("followed pump") {
                before?.join()
                hub.attach(source)
            }
        info = i
        updates = ch
        return ch
    }

    private fun detach() {
        job?.cancel()
        job = null
        info = null
        updates?.close()
        updates = null
    }

    companion object {
        /** A day of hours' rows at most wait for the first pump event. */
        const val WAITING_MAX = 25
    }
}
