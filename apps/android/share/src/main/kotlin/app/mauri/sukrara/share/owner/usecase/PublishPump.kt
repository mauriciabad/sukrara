// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.share.owner.usecase

import app.mauri.sukrara.protocol.SignedEvent
import app.mauri.sukrara.protocol.event.PumpPayload
import app.mauri.sukrara.share.owner.OwnerState

/**
 * The pump event (PROTOCOL-v2 "Pump"), signed by D under the current epoch: at once when its content changes (the
 * engine debounces), again at every start and new epoch. `created_at` strictly increases per publish (replaceable
 * event). Not thread-safe: the engine calls it on its serial dispatcher.
 */
class PublishPump(private val ctx: OwnerContext) {
    /** The newest content (null = nothing to say yet). */
    private var current: PumpPayload? = null

    /** `created_at` of the last pump event published. */
    private var publishedAt = 0L

    /**
     * The pump changed: an event when it differs from the last one (null = nothing to say: keeps the last). [withheld]:
     * this phone has a pump source it doesn't show (not known to be the wearer's), which an earlier version may have
     * shared: "no pump" is said once a run.
     */
    fun onPump(
        s: OwnerState,
        new: PumpPayload?,
        now: Long,
        withheld: Boolean = false,
    ): List<SignedEvent> {
        if (new == null || new == current) return emptyList()
        // "no pump" only once this run knew one: a start before the hub replayed its sources says nothing
        if (new.none && current?.none != false && !withheld) return emptyList()
        current = new
        return listOf(event(s, now))
    }

    /** The last pump event again (start, new epoch); nothing before the first one. */
    fun republish(
        s: OwnerState,
        now: Long,
    ): List<SignedEvent> = if (current == null) emptyList() else listOf(event(s, now))

    private fun event(
        s: OwnerState,
        now: Long,
    ): SignedEvent {
        val at = maxOf(now, publishedAt + 1)
        publishedAt = at
        return ctx.events.pump(s.device(ctx.crypto), s.readKey(ctx.crypto).public, s.sid, current!!, at)
    }
}
