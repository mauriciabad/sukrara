// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.share.owner.usecase

import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.protocol.SignedEvent
import app.mauri.sukrara.protocol.Wire
import app.mauri.sukrara.protocol.event.AlertPayload
import app.mauri.sukrara.protocol.event.LivePayload
import app.mauri.sukrara.protocol.event.PumpRows
import app.mauri.sukrara.protocol.event.SensorLife
import app.mauri.sukrara.protocol.event.WireReading
import app.mauri.sukrara.protocol.owner.IdentityCheck
import app.mauri.sukrara.protocol.owner.IdentityConflict
import app.mauri.sukrara.share.owner.ConflictRecord
import app.mauri.sukrara.share.owner.OwnerState
import java.util.TreeMap

/**
 * Readings to followers: a live event for each new reading younger than [LIVE_MAX_AGE], and again when the newest one's
 * value is corrected under its time; hour chunks for
 * every hour that changed — earlier hours at once, the current hour at most every [chunkEvery] (the upload interval,
 * [CHUNK_EVERY] by default) — with `created_at`
 * strictly increasing per hour. Keeps the last [BACKFILL_HOURS] in memory (what a new follower or a rotation gets).
 * An **imported** reading newer than the source's own last one waits ([held]): on a follower's device it would end or put
 * off *No data* while the source is silent (contracts/alerts/SPEC.md §1 "Imported readings", #324). One the wearer deleted
 * since (*Delete what came from Health Connect*) goes from here too: its hour is sent again without it ([importedGone]).
 * The wearer's sensor (PROTOCOL-v2 "Sensor life") rides on every live event; a **reading-less live event** carries it
 * alone when it changes ([onSensor]: a new sensor, one that ended early, none any more) and at every [tick] while the
 * sensor warms up, so followers see a warm-up and a sensor end before any reading. Not thread-safe: the engine calls
 * it on its serial dispatcher.
 */
class PublishReadings(private val ctx: OwnerContext) {
    private val readings = TreeMap<Long, WireReading>()

    /** The wearer's pump rows by hour (PROTOCOL-v2 "Pump"), and whether it has a pump source ([pumpOn]: chunks carry `p`). */
    private var pumpRows: Map<Long, PumpRows> = emptyMap()
    private var pumpOn = false
    private val dirty = sortedSetOf<Long>()
    private val chunkSentAt = mutableMapOf<Long, Long>()
    private val chunkCreatedAt = mutableMapOf<Long, Long>()
    private var newestLive = 0L

    /** Imported readings that wait ([held]): with the source's next reading, else at the [tick] after [IMPORTED_HOLD]. */
    private var waiting: List<WireReading> = emptyList()

    /** The times in [readings] that came from imported ones: only those may go again ([importedGone]). */
    private val imported = HashSet<Long>()

    /** Hours that lost an imported reading ([importedGone]) and weren't sent since. */
    private val lost = HashSet<Long>()

    /** The sensor every live event carries (null = the wearer knows none). */
    private var sensor: SensorLife? = null

    /** The newest reading handed out (unix s, 0 = none): the source status's heartbeat waits while readings flow. */
    val newestReading: Long get() = readings.lastEntry()?.key ?: 0L

    /** Seconds between two publishes of the current hour's chunk ([app.mauri.sukrara.share.owner.RelayPolicy.chunkEvery]). */
    var chunkEvery: Long = CHUNK_EVERY

    /** The hub's recent readings (oldest first). Returns the events to publish. */
    fun onReadings(s: OwnerState, new: List<Reading>, now: Long): List<SignedEvent> {
        val minT = Wire.hourOf(now) - (BACKFILL_HOURS - 1) * Wire.HOUR
        val out = mutableListOf<SignedEvent>()
        clockSetBack(new, now)
        importedGone(new, now)
        val own = new.filter { !it.imported && it.t.epochSecond <= now + FUTURE_SLACK }.maxOfOrNull { it.t.epochSecond } ?: 0
        val (later, send) = new.sortedBy { it.t }.partition { it.imported && held(it.t.epochSecond, own, now) }
        waiting = later.map(::wire)
        for (r in send) {
            val w = wire(r)
            if (w.t < minT || w.t > now + FUTURE_SLACK) continue
            val had = readings.put(w.t, w)
            if (r.imported) imported += w.t else imported -= w.t
            if (had != w) dirty += Wire.hourOf(w.t)
            val corrected = w.t == newestLive && had != null && had.sgv != w.sgv
            if (!r.imported && (w.t > newestLive || corrected) && now - w.t < LIVE_MAX_AGE) {
                newestLive = w.t
                out += live(s, LivePayload(w, sensor), now)
            }
        }
        prune(now)
        return out + flush(s, now, force = false)
    }

    /**
     * What went live last is ahead of the clock and no longer among the hub's readings ([new]): the clock was set back, and
     * the hub leaves out those from before (#355). They go from here too, so the next reading is live at once instead of
     * waiting until the clock is past them. What followers already have stays theirs.
     */
    private fun clockSetBack(new: List<Reading>, now: Long) {
        if (newestLive <= now || new.any { it.t.epochSecond >= newestLive }) return
        val still = new.mapTo(HashSet()) { it.t.epochSecond }
        readings.keys.retainAll(still)
        newestLive = readings.lastEntry()?.key ?: 0
    }

    /**
     * Imported readings handed out that the hub's ([new], the last [HUB_HOURS] at least) no longer has: the wearer deleted what
     * the import brought, or the source's own replaced one. Nobody gets them any more: a new follower, a rotation, and
     * the relays, whose hour is replaced. What a follower's device already stored stays there.
     */
    private fun importedGone(new: List<Reading>, now: Long) {
        if (imported.isEmpty()) return
        val here = new.mapTo(HashSet()) { it.t.epochSecond }
        val gone = imported.filter { it > now - HUB_HOURS * Wire.HOUR + FUTURE_SLACK && it !in here }
        for (t in gone) {
            readings -= t
            imported -= t
            dirty += Wire.hourOf(t)
            lost += Wire.hourOf(t)
        }
    }

    private fun wire(r: Reading) = WireReading(r.t.epochSecond, r.mgdl, r.sensorRate)

    /**
     * An imported reading of [t] waits while it is newer than the source's own newest ([own]). After [IMPORTED_HOLD] it goes
     * out all the same: too old by then to change any device's *No data*.
     */
    private fun held(
        t: Long,
        own: Long,
        now: Long,
    ): Boolean = t > own && now - t < IMPORTED_HOLD

    /** The imported readings that waited long enough: their hours go out again with them. */
    private fun release(now: Long) {
        val (still, due) = waiting.partition { now - it.t < IMPORTED_HOLD }
        waiting = still
        for (w in due) {
            if (readings.put(w.t, w) != w) dirty += Wire.hourOf(w.t)
            imported += w.t
        }
    }

    /** Every hour of the last 24 h again under the current epoch (start, approval, rotation, a follower's request). */
    fun republish(s: OwnerState, now: Long, since: Long = 0): List<SignedEvent> {
        val from = Wire.hourOf(maxOf(since, now - 24 * Wire.HOUR))
        dirty += readings.keys.filter { it >= from }.map(Wire::hourOf)
        dirty += pumpRows.keys.filter { it >= from }
        return flush(s, now, force = true)
    }

    /**
     * The wearer's pump rows changed ([hours]: by hour, [on]: a pump source is attached): the hours whose rows changed
     * go out with the readings' rules (earlier hours at once, the current one at most every [chunkEvery]).
     */
    fun onPump(s: OwnerState, hours: Map<Long, PumpRows>, on: Boolean, now: Long): List<SignedEvent> {
        val cutoff = Wire.hourOf(now) - (BACKFILL_HOURS - 1) * Wire.HOUR
        val new = hours.filterKeys { it >= cutoff && it <= now + FUTURE_SLACK }
        dirty += (new.keys + pumpRows.keys).filter { new[it] != pumpRows[it] }
        if (on != pumpOn) dirty += readings.keys.map(Wire::hourOf)
        pumpRows = new
        pumpOn = on
        return flush(s, now, force = false)
    }

    /**
     * The wearer's sensor changed ([new] null = none any more): a reading-less live event says so at once. The first
     * known sensor counts as a change, so one that started while sharing was off reaches followers without waiting
     * for a reading; a first null (nothing known yet) sends nothing.
     */
    fun onSensor(s: OwnerState, new: SensorLife?, now: Long): List<SignedEvent> {
        if (new == sensor) return emptyList()
        sensor = new
        return listOf(sensorOnly(s, now))
    }

    /**
     * Called every [CHUNK_EVERY]: the current hour's chunk if it changed and [chunkEvery] has passed, and the sensor
     * again while it warms up, and the imported readings that waited [IMPORTED_HOLD] (live events aren't stored by relays: a follower that connects during the warm-up gets it
     * from the next tick).
     */
    fun tick(s: OwnerState, now: Long): List<SignedEvent> {
        release(now)
        return flush(s, now, force = false) + listOfNotNull(sensor?.takeIf { warming(it, now) }?.let { sensorOnly(s, now) })
    }

    /**
     * Warming up as followers draw it (`:core:graph` SensorLife.warming): started, no reading since its start, and not
     * more than [WARMUP_GRACE] past the warm-up's end (a warm-up that brings no reading).
     */
    private fun warming(sensor: SensorLife, now: Long): Boolean =
        now >= sensor.start && now < sensor.warmupEnd + WARMUP_GRACE && (readings.lastEntry()?.key ?: 0) < sensor.start

    private fun sensorOnly(s: OwnerState, now: Long): SignedEvent = live(s, LivePayload(null, sensor), now)

    private fun live(s: OwnerState, payload: LivePayload, now: Long): SignedEvent =
        ctx.events.live(s.device(ctx.crypto), s.readKey(ctx.crypto).public, payload, now)

    fun publishAlert(s: OwnerState, alert: AlertPayload, now: Long): SignedEvent =
        ctx.events.alert(s.device(ctx.crypto), s.readKey(ctx.crypto).public, alert, now)

    private fun flush(s: OwnerState, now: Long, force: Boolean): List<SignedEvent> {
        val current = Wire.hourOf(now)
        val out = mutableListOf<SignedEvent>()
        for (h in dirty.descendingSet().toList()) {
            // one sent later than now was sent before the clock went back: long ago
            if (!force && h >= current && now - (chunkSentAt[h] ?: 0) in 0 until chunkEvery) continue
            dirty -= h
            val rows = readings.subMap(h, h + Wire.HOUR).values
            val pump = if (pumpOn) pumpRows[h] ?: PumpRows() else null
            // one that was sent and lost the readings it had goes out empty: the relays would keep the one with them
            val emptied = lost.remove(h) && h in chunkSentAt
            if (rows.isEmpty() && (pump == null || pump.isEmpty()) && !emptied) continue
            val createdAt = maxOf(now, (chunkCreatedAt[h] ?: 0) + 1)
            out += ctx.events.chunk(s.device(ctx.crypto), s.readKey(ctx.crypto).public, s.sid, h, rows, createdAt, pump)
            chunkSentAt[h] = now
            chunkCreatedAt[h] = createdAt
        }
        return out
    }

    private fun prune(now: Long) {
        val cutoff = Wire.hourOf(now) - BACKFILL_HOURS * Wire.HOUR
        readings.headMap(cutoff).clear()
        imported.removeIf { it < cutoff }
        lost.removeIf { it < cutoff }
        pumpRows = pumpRows.filterKeys { it >= cutoff }
        dirty.removeIf { it < cutoff }
        chunkSentAt.keys.removeIf { it < cutoff - Wire.HOUR }
        chunkCreatedAt.keys.removeIf { it < cutoff - Wire.HOUR }
    }

    companion object {
        const val BACKFILL_HOURS = 25L

        /** The hub's window: what it lacks inside it isn't stored any more. */
        const val HUB_HOURS = 24L
        const val CHUNK_EVERY = 300L
        const val LIVE_MAX_AGE = 600L
        const val FUTURE_SLACK = 60L

        /** Older than any *No data* limit (240 min at most, settings.json `thresholdNoData`), and an hour for two clocks apart. */
        const val IMPORTED_HOLD = 5 * Wire.HOUR

        /** How long past its warm-up's end a sensor with no reading yet still counts as warming up (15 min). */
        const val WARMUP_GRACE = 15 * 60L
    }
}

/**
 * Watches the roster / backup events signed by our identity that come back from relays. One from another device
 * (e.g. the old phone still sharing after a restore) blocks roster / backup / rotation publishing until the person
 * retries — never republishing back and forth.
 */
class IdentityConflictDetector(private val ctx: OwnerContext) {
    /** The state with the conflict recorded, or null when [ev] is fine (ours, older or unrelated). */
    fun check(s: OwnerState, ev: SignedEvent, now: Long): OwnerState? =
        when (val r = IdentityConflict.check(ctx.crypto, s.marks(ctx.crypto), ev)) {
            IdentityCheck.Fine -> {
                null
            }

            is IdentityCheck.Conflict -> {
                val newest = maxOf(ev.createdAt, s.conflict?.eventCreatedAt ?: 0)
                // an unknown epoch stays the reason (followers stopped taking our readings) whatever comes after it
                val unknown = IdentityCheck.Reason.RosterUnknownEpoch
                val reason = if (s.conflict?.reason == unknown) unknown else r.reason
                s.copy(conflict = ConflictRecord(reason, now, newest))
            }
        }

    /**
     * "I turned it off — retry": clears the block and republishes roster and backup with `created_at` past the other
     * app's events ([found]: what the relays hold signed by our identity), so relays keep ours. When the other app holds
     * an epoch we don't, rotate above its newest instead ([IdentityConflict.retryEpoch]): followers rank rosters and
     * keys by epoch number, so only a higher epoch naming this phone wins them back. If the other app is still running,
     * its next event blocks again.
     */
    fun retry(s: OwnerState, found: List<SignedEvent>, now: Long): Step {
        val conflict = s.conflict ?: return Step(s)
        val identity = s.identity(ctx.crypto).public.hex
        val newestOther = found.filter { it.pubkey == identity && it.kind == Wire.KIND_DATA }.maxOfOrNull { it.createdAt } ?: 0
        // the floor for this publish (ControlEvents.nextAt), then it is forgotten
        val floored = s.copy(conflict = conflict.copy(eventCreatedAt = maxOf(conflict.eventCreatedAt, newestOther)))
        val unknownEpoch = conflict.reason == IdentityCheck.Reason.RosterUnknownEpoch
        val step =
            when (val epoch = IdentityConflict.retryEpoch(ctx.crypto, s.marks(ctx.crypto), found, unknownEpoch)) {
                null -> ControlEvents.roster(ctx, floored, now) + { ControlEvents.backup(ctx, it, now) }
                else -> Rotate(ctx)(floored, now, epoch)
            }
        return Step(step.state.copy(conflict = null), step.publish)
    }

    companion object {
        /** Whether followers still accept this phone's readings during [reason] (false once the other app rotated). */
        fun followersReceiving(reason: IdentityCheck.Reason): Boolean = reason != IdentityCheck.Reason.RosterUnknownEpoch
    }
}
