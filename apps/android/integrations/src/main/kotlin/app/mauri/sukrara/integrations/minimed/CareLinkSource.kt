// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.minimed

import app.mauri.sukrara.core.data.carelink.CareLinkSensor
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.LifeSettings
import app.mauri.sukrara.core.model.OnlineHealth
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ReadingSource
import app.mauri.sukrara.core.model.SaidSensor
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.keep
import app.mauri.sukrara.core.model.minimed.MiniMedChannelState
import app.mauri.sukrara.core.model.minimed.MiniMedHealth
import app.mauri.sukrara.core.model.minimed.MiniMedPath
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.integrations.nightscout.site.NsSensor
import app.mauri.sukrara.integrations.nightscout.site.NsSensorLife
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import java.time.Instant

/**
 * The CareLink channel as the MiniMed source reads it (docs/51 D1, [CareLinkChannel]): its [health] (null = not signed
 * in), the readings each answer brings, CareLink's 5-min grid ([phase], seconds into a slot), the sensor it says,
 * whether it is [ahead] of this phone's clock, and whether its readings are [old] ones that look new for that.
 */
class CareLinkFeed(
    val health: Flow<OnlineHealth?> = flowOf(null),
    val readings: Flow<List<Reading>> = emptyFlow(),
    val phase: Flow<Int?> = flowOf(null),
    val sensor: Flow<CareLinkSensor?> = flowOf(null),
    val ahead: Flow<Boolean> = flowOf(false),
    val old: Flow<Boolean> = flowOf(false),
) {
    companion object {
        fun of(c: CareLinkChannel) =
            CareLinkFeed(c.health, c.readings, c.phase, c.view.map { it.sensor }.distinctUntilChanged(), c.ahead, c.old)
    }
}

/** What a [CareLinkSource] remembers: the newest reading's time (epoch s, 0 = none), of either voice. */
@Serializable
data class CareLinkSourceState(
    val lastReadingS: Long = 0,
)

/**
 * What speaks for the pump beside CareLink: MiniMed Mobile's notification on an Android phone ([MiniMedSource]). All that
 * the two change in each other goes through here. The source calls [begin], [decide], [says] and [told] in its turns, one
 * at a time.
 */
interface SecondVoice {
    /** false = CareLink alone for now: someone else's pump, or picked so. */
    val inUse: Boolean

    /** Something waits to be decided: the next turn comes within a second or so. */
    val waits: Boolean

    /** Before the first turn (and when the source starts over): what was stored. */
    suspend fun begin()

    /** After a turn's work: what waited long enough is decided. */
    suspend fun decide()

    /** Where it stands at [now]. */
    suspend fun says(now: Instant): Said

    /** The turn's end: the state of the two together, and the newest reading of either. */
    suspend fun told(
        health: MiniMedHealth,
        lastReading: Instant?,
    )

    /**
     * Its [channel] state (null = not [inUse]); whether it is [connecting], never heard yet; the sensor's warm-up it speaks
     * of ([warmingUp], null = none now); when it was last [heard], in use or not (null = never).
     */
    class Said(
        val channel: MiniMedChannelState?,
        val connecting: Boolean,
        val warmingUp: SensorState.WarmingUp?,
        val heard: Instant?,
    )
}

/**
 * Glucose from a MiniMed pump through CareLink ([careLink]: when to ask is the channel's, [CareLinkTimer]): its readings
 * for the hub, what its silence means, and the sensor's life from the end it says (`maybeEnd`). It needs nothing of
 * Android. On an Android phone MiniMed Mobile's notification speaks beside it ([second], [MiniMedSource]): while that one
 * is live it is the source, and CareLink fills its gaps ([MiniMedHealth.combine], docs/51 D2).
 */
class CareLinkSource(
    private val careLink: CareLinkFeed,
    private val store: StateStore<CareLinkSourceState>,
    private val clock: Clock,
    /** The person's side of the sensor's life: the wear length and a manual start. */
    private val life: Flow<LifeSettings> = flowOf(LifeSettings()),
    private val log: (String) -> Unit = {},
    private val second: SecondVoice? = null,
) : ReadingSource {
    /** What the source has to do, one after the other. */
    private val turns = Channel<suspend () -> Unit>(Channel.UNLIMITED)

    private val out = Channel<List<Reading>>(BUFFERED_BATCHES, BufferOverflow.DROP_OLDEST)

    private val statusFlow = MutableStateFlow<SourceStatus>(SourceStatus.Connecting)
    override val status: StateFlow<SourceStatus> = statusFlow.asStateFlow()

    private val sensorFlow = MutableStateFlow<SensorState>(SensorState.Active(endsAt = null))
    override val sensor: StateFlow<SensorState> = sensorFlow.asStateFlow()

    /** The sensor's life (sources.json `maybeEnd`): CareLink's end less the wear length, or a manual start with it. */
    val sensorLife: Flow<NsSensor?> =
        combine(life, careLink.sensor) { lf, s -> lifeOf(lf, s, clock.now()) }.distinctUntilChanged()

    private fun lifeOf(
        lf: LifeSettings,
        s: CareLinkSensor?,
        now: Instant,
    ): NsSensor? = NsSensorLife.effective(SourceKind.MiniMed, s?.let { SaidSensor.ending(it.id, it.end) }, lf, now)

    /** The readings wait in a buffer until the hub collects them. */
    override val readings: Flow<List<Reading>> = out.receiveAsFlow()

    /** Another person's glucose from now on: readings the hub hasn't taken yet go with the history, not into theirs. */
    fun leavePerson() {
        while (out.tryReceive().isSuccess) Unit
    }

    override fun onBluetoothOn() = Unit

    override fun onBluetoothOff() = Unit

    /** Look again now. */
    fun refresh() = turn {}

    /** [work] is the next turn: the source's state is said anew after it. */
    internal fun turn(work: suspend () -> Unit) {
        turns.trySend(work)
    }

    /** Readings of the [second] voice, for the hub. */
    internal fun hand(batch: List<Reading>) {
        out.trySend(batch)
    }

    /** Runs for the app's life, whether or not the hub collects (it gets the readings when it does). */
    fun start(scope: CoroutineScope) {
        scope.keep("minimed") { careLink.health.collect { refresh() } }
        scope.keep("minimed") { careLink.sensor.collect { refresh() } }
        // CareLink's readings join the second voice's: the hub ranks them (D2: CareLink only fills gaps). Not old ones
        // while the phone's clock is behind CareLink's: the notification is on the phone's, and beside it a value CareLink
        // read an hour ago would pass for the newest, and ring (#355)
        scope.keep("minimed") {
            careLink.readings.collect { batch ->
                if (batch.isNotEmpty() && (second?.inUse != true || !careLink.old.first())) {
                    hand(batch)
                    val newestS = batch.maxOf { it.t.epochSecond }
                    turn { store.update { it.copy(lastReadingS = maxOf(it.lastReadingS, newestS)) } }
                }
            }
        }
        scope.keep("minimed") { life.collect { refresh() } }
        scope.keep("minimed") {
            second?.begin()
            while (true) {
                val wait = if (second?.waits == true) SETTLE_TICK_MS else TICK_MS
                val work = withTimeoutOrNull(wait) { turns.receive() }
                try {
                    work?.invoke()
                    second?.decide()
                    publish()
                } catch (x: CancellationException) {
                    throw x
                } catch (x: Exception) {
                    log("minimed source: ${x.javaClass.simpleName}")
                }
            }
        }
    }

    private suspend fun publish() {
        val now = clock.now()
        val other = second?.says(now)
        val health = MiniMedHealth.combine(other?.channel, careLink.health.first())
        val lastReading =
            store.data
                .first()
                .lastReadingS
                .takeIf { it > 0 }
                ?.let(Instant::ofEpochSecond)
        val said = careLink.sensor.first()
        statusFlow.value =
            when {
                health.path != MiniMedPath.None -> {
                    lastReading?.let { SourceStatus.Live(it) } ?: SourceStatus.Connecting
                }

                other?.connecting == true ||
                    health.notification == MiniMedChannelState.WarmingUp ||
                    (health.notification == null && health.careLink == OnlineHealth.Connecting) -> {
                    SourceStatus.Connecting
                }

                else -> {
                    SourceStatus.Interrupted(
                        lastReading ?: other?.heard ?: now,
                        health.notification?.problem ?: health.careLink?.problem,
                    )
                }
            }
        sensorFlow.value =
            other?.warmingUp
                ?: lifeOf(life.first(), said, now)?.said(lastReading, now)
                ?: SensorState.Active(endsAt = null)
        second?.told(health, lastReading)
    }

    private companion object {
        const val TICK_MS = 30_000L
        const val SETTLE_TICK_MS = 1_000L
        const val BUFFERED_BATCHES = 64
    }
}
