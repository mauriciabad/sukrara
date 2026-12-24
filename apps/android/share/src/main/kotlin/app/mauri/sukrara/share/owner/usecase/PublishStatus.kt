// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.share.owner.usecase

import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.SensorAction
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.ServiceState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceProblem
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.WearerSource
import app.mauri.sukrara.protocol.SignedEvent
import app.mauri.sukrara.protocol.event.StatusPayload
import app.mauri.sukrara.share.owner.OwnerState

/**
 * What the wearer's phone tells its followers about its source (PROTOCOL-v2 "Source status", contracts/sources/
 * status.json `wearer`): where the glucose comes from, how that is going, and the sensor family when the phone reads
 * the sensor itself. Pure: the engine feeds it the hub's state.
 */
object WearerStatus {
    /** The sensor families a phone that reads the sensor itself can name (sources.json `sensor` readings). */
    private val FAMILIES = setOf(SourceId.Libre3, SourceId.DexcomG7, SourceId.DexcomG6, SourceId.SmartGuide, SourceId.AidexX)

    /**
     * The status for [state], or null when this phone doesn't own the glucose it shows (nothing to share). [phoneApp] =
     * Juggluco's problem on this phone as status.json writes it (`appMissing`, `appUnreachable`, `appRefused`), null =
     * none known. The first rule that matches wins: service stopped, clock behind, the Dexcom app still shows a number,
     * sensor ended, LibreView maintenance, warming up, then by source.
     */
    fun of(
        state: GlucoseState,
        phoneApp: String? = null,
    ): Pair<String, String>? {
        val spec = state.spec?.takeIf { it.owner } ?: return null
        val source = state.source
        val problem = (source as? SourceStatus.Interrupted)?.problem
        val maintenance = problem == SourceProblem.Maintenance
        val shows = problem?.let(::problem)?.takeIf { it in WearerSource.STILL_SHOWN }
        val st =
            when {
                state.service is ServiceState.Stopped -> "monitoringStopped"

                state.clockBehind != null -> "clockBehind"

                // before the sensor's dates, which somebody typed in: a follower's low goes on by this word alone
                shows != null -> shows

                state.sensor == SensorState.Ended -> "ended"

                maintenance && spec.online -> "maintenance"

                state.sensor is SensorState.WarmingUp -> "warmingUp"

                spec.kind == SourceKind.Sensor -> sensor(state)

                spec.kind == SourceKind.PhoneApp -> phoneApp ?: flowing(source, quiet = "noNewReadings")

                else -> online(source)
            }
        return spec.kind.id to st
    }

    /** The whole payload for [state] (null = nothing to share), with [every] the most seconds to the next sign of life. */
    fun payload(
        state: GlucoseState,
        phoneApp: String?,
        every: Long,
    ): StatusPayload? {
        val (src, st) = of(state, phoneApp) ?: return null
        val sensor =
            state.latest
                ?.source
                ?.takeIf { state.spec?.kind == SourceKind.Sensor && it in FAMILIES }
                ?.id
        val until = (state.source as? SourceStatus.Interrupted)?.until?.takeIf { st == "maintenance" }?.epochSecond
        // a follower's No data waits for this one, or a low goes on by it: it never follows the upload interval
        return StatusPayload(src, st, sensor, until, if (st in WearerSource.STILL_SHOWN) PublishReadings.CHUNK_EVERY else every)
    }

    private fun sensor(state: GlucoseState): String =
        when (val s = state.sensor) {
            is SensorState.ActionNeeded -> {
                when (s.action) {
                    SensorAction.TakeOver -> "twoApps"
                    SensorAction.ScanSensor -> "scanNeeded"
                    SensorAction.PairAgain -> "pairAgain"
                    SensorAction.SignInLibreView, SensorAction.GrantBluetooth -> "needsThem"
                }
            }

            SensorState.BluetoothOff -> {
                "bluetoothOff"
            }

            SensorState.None, SensorState.CoreMissing -> {
                "noSensor"
            }

            else -> {
                flowing(state.source, quiet = "noReadings")
            }
        }

    private fun online(source: SourceStatus): String =
        when (source) {
            is SourceStatus.Interrupted -> source.problem?.let(::problem) ?: "late"
            else -> flowing(source, quiet = "late")
        }

    private fun flowing(
        source: SourceStatus,
        quiet: String,
    ): String =
        when (source) {
            is SourceStatus.Live -> "live"
            SourceStatus.Connecting, SourceStatus.NotStarted -> "connecting"
            is SourceStatus.Interrupted -> quiet
        }

    private fun problem(p: SourceProblem): String =
        when (p) {
            SourceProblem.NoNewReadings -> "noNewReadings"
            SourceProblem.Offline -> "offline"
            SourceProblem.Unreachable -> "unreachable"
            SourceProblem.SignedOut -> "signedOut"
            SourceProblem.RateLimited -> "rateLimited"
            SourceProblem.ActionNeeded -> "actionNeeded"
            SourceProblem.NotShared -> "notShared"
            SourceProblem.Stopped -> "stopped"
            SourceProblem.Maintenance -> "maintenance"
            SourceProblem.NotificationAccess -> "notificationAccess"
            SourceProblem.PumpOutOfRange -> "pumpOutOfRange"
            SourceProblem.PumpAppQuiet -> "pumpAppQuiet"
            SourceProblem.PumpAppChanged -> "pumpAppChanged"
            SourceProblem.DexcomAccess -> "dexcomAccess"
            SourceProblem.DexcomMissing -> "dexcomMissing"
            SourceProblem.DexcomQuiet -> "dexcomQuiet"
            SourceProblem.DexcomChanged -> "dexcomChanged"
            SourceProblem.DexcomSame -> WearerSource.SAME_NUMBER
            SourceProblem.DexcomOld -> WearerSource.OLD_NUMBER
            SourceProblem.DexcomUnsure -> WearerSource.UNSURE_NUMBER
        }
}

/**
 * The status event (PROTOCOL-v2 "Source status"), signed by D under the current epoch: at once when it changes, again at
 * every start and new epoch, and as a heartbeat at the chunk tick while neither a status nor a reading newer than
 * `every` went out (readings already prove the phone is alive), and [stillSame]. `created_at` strictly increases per publish
 * (replaceable event). Not thread-safe: the engine calls it on its serial dispatcher.
 */
class PublishStatus(private val ctx: OwnerContext) {
    /** The newest status (null = nothing to say yet). */
    private var current: StatusPayload? = null

    /** `created_at` of the last status published. */
    private var publishedAt = 0L

    /** The status changed (the engine debounces it): an event when it differs from the last one. */
    fun onStatus(
        s: OwnerState,
        new: StatusPayload?,
        now: Long,
    ): List<SignedEvent> {
        if (new == null || new == current) return emptyList()
        current = new
        return listOf(event(s, now))
    }

    /** The last status again (start, new epoch, relays back on); nothing before the first one. */
    fun republish(
        s: OwnerState,
        now: Long,
    ): List<SignedEvent> = if (current == null) emptyList() else listOf(event(s, now))

    /** The heartbeat, at the chunk tick: due when neither a status nor a reading ([newestReading], unix s) is newer than `every`. */
    fun tick(
        s: OwnerState,
        newestReading: Long,
        now: Long,
    ): List<SignedEvent> {
        val st = current ?: return emptyList()
        // a tick a few seconds early still counts: the next one would leave a gap of two ticks
        return if (now - maxOf(publishedAt, newestReading) >= st.every - TICK_SLACK) listOf(event(s, now)) else emptyList()
    }

    /**
     * The source still shows the same number (its belief moved on, at most every 4 min): the heartbeat of that status without
     * waiting for the tick, which stands still while the phone sleeps between two posts of the Dexcom app.
     */
    fun stillSame(
        s: OwnerState,
        now: Long,
    ): List<SignedEvent> =
        if (stillShown(current) && now - publishedAt >= SAME_AGAIN) listOf(event(s, now)) else emptyList()

    /** [new] says that a number is still shown, or no longer: the readings not sent yet go out before it. */
    fun readingsFirst(new: StatusPayload?): Boolean = new != null && new != current && (stillShown(new) || stillShown(current))

    private fun stillShown(st: StatusPayload?): Boolean = st?.st in WearerSource.STILL_SHOWN

    private fun event(
        s: OwnerState,
        now: Long,
    ): SignedEvent {
        val at = maxOf(now, publishedAt + 1)
        publishedAt = at
        return ctx.events.status(s.device(ctx.crypto), s.readKey(ctx.crypto).public, s.sid, current!!, at)
    }

    companion object {
        private const val TICK_SLACK = 30L

        /** [stillSame] this long after the last one at the soonest (s). */
        private const val SAME_AGAIN = 200L

        /** The most seconds to the next sign of life: the chunk tick, or the upload interval when longer. */
        fun every(chunkEvery: Long): Long = maxOf(PublishReadings.CHUNK_EVERY, chunkEvery)
    }
}
