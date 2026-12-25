// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import app.mauri.sukrara.alerts.AlertEngine
import app.mauri.sukrara.alerts.AlertEvent
import app.mauri.sukrara.alerts.AlertGroup
import app.mauri.sukrara.alerts.AlertInput
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertReading
import app.mauri.sukrara.alerts.AlertRole
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.AlertSettingsCodec
import app.mauri.sukrara.alerts.Asking
import app.mauri.sukrara.alerts.Doses
import app.mauri.sukrara.alerts.Firing
import app.mauri.sukrara.alerts.MirrorMemory
import app.mauri.sukrara.alerts.PumpAlertKind
import app.mauri.sukrara.alerts.PumpSetNow
import app.mauri.sukrara.alerts.Rules
import app.mauri.sukrara.alerts.Side
import app.mauri.sukrara.alerts.WearerMirror
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.LinkState
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.WearerSource
import app.mauri.sukrara.core.model.at
import app.mauri.sukrara.core.model.nextPhaseAt
import app.mauri.sukrara.core.model.pump.AlarmKind
import app.mauri.sukrara.core.model.pump.PumpAlarm
import app.mauri.sukrara.core.model.pump.PumpAlarmsNow
import app.mauri.sukrara.core.model.storage.SettingSpec
import app.mauri.sukrara.core.model.storage.SettingsRepository
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.monitor.hub.GlucoseHubImpl
import app.mauri.sukrara.monitor.hub.MonitorRecord
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/*
 * THE alert runtime for an app that is mostly asleep. A phone that never sleeps keeps one AlertRuntime and one exact alarm. An iPhone
 * wakes Sukrara for seconds, in one of two processes (the app, the notification extension), and can only ring at a time what was given
 * to the system before. So every look is a restart: the same AlertRuntime over what was saved, at the moment it was saved; its own timer
 * up to now, for what the system has rung meanwhile; what is new, at now; and its own timer again into the time to come, which is the
 * plan. No rule and no decision is written here.
 */

/** A moment as the device's clocks say it. */
@Serializable
data class Moment(
    /** The clock on the wall (epoch s). */
    val t: Long,
    /** A clock that never jumps and goes on through a sleep (s), and which start of the device it counts from. */
    val elapsed: Long,
    val boot: String = "",
    val zone: String = "UTC",
    /** The app's version. */
    val app: String = "",
)

/** What is new at a look, in the order it came. */
sealed interface WakeEvent {
    /** What the hub knows now (source, readings, sensor). One from before a reading that was heard elsewhere takes nothing back. */
    class Hub internal constructor(
        internal val feed: AlertFeed,
    ) : WakeEvent {
        constructor(state: GlucoseState) : this(AlertFeed.of(state))
    }

    /**
     * A push of the followed phone, where there is no hub (the notification extension): [readings] with their trend, what it says of
     * its [sensor] (null = nothing new) and of its [source]. The rest is what the last look knew. What of it counts is the hub's own
     * word ([GlucoseHubImpl.sorted], [GlucoseHubImpl.arms]).
     */
    data class Push(
        val readings: List<Reading> = emptyList(),
        val sensor: SensorState? = null,
        val source: WearerSource? = null,
    ) : WakeEvent

    /** The wearer's alert, or what the person does: *Mute*, *Unmute*, *Remind less*, *Mute all*. */
    data class Given(
        val input: AlertInput,
    ) : WakeEvent

    /** This device's own alert settings. */
    data class Own(
        val settings: AlertSettings,
    ) : WakeEvent

    /** The settings *Settings from* chooses for the mirrored rows (null = this phone's own). */
    data class Wearers(
        val settings: AlertSettings?,
    ) : WakeEvent

    data class Log(
        val doses: Doses,
    ) : WakeEvent

    data class Pump(
        val alarms: PumpAlarmsNow?,
    ) : WakeEvent

    data class PumpSet(
        val set: PumpSetNow?,
    ) : WakeEvent

    /** The person swiped [slot]'s notification away ([Ring.slot]), the one of firing [id] where it is a glucose alert's. */
    data class Seen(
        val slot: String,
        val id: String? = null,
    ) : WakeEvent

    /**
     * The app is in front again (or starts) after nothing could reach it, and asks its source now: No data gives the answer its time
     * (SPEC §1 "It asks first"). Never for a push: that is the source speaking.
     */
    data object Opened : WakeEvent
}

/** The same event, taken [ago] s after it was: a Mute has only the rest of its time. */
internal fun WakeEvent.given(ago: Long): WakeEvent {
    val mute = (this as? WakeEvent.Given)?.input as? AlertInput.Mute ?: return this
    return WakeEvent.Given(mute.copy(minutes = mute.minutes - (ago / 60).toInt()))
}

/** One ring, now or planned. */
data class Ring(
    /** Its place on the screen: an alert's group, a pump alarm's kind, [DueRing.SENSOR_ENDED], [HIGH_CHECK]. */
    val slot: String,
    /** By the clock on the wall (epoch s), for its words. */
    val at: Long,
    /** By the clock that never jumps ([Moment.elapsed]): the system is asked for the time from now to it, whatever the other clock says. */
    val elapsed: Long,
    /** Like an alarm: through silence, until it is answered. */
    val alarm: Boolean = false,
    val firing: Firing? = null,
    val pump: PumpAlarm? = null,
    /** *Sensor ended*, or only that no readings come. */
    val sure: Boolean = true,
    val who: String? = null,
    /** After this one Sukrara can't ring until it runs again, though it would have to: it says so. */
    val last: Boolean = false,
    /** The start of the device that [elapsed] counts from. */
    val boot: String = "",
    /**
     * The same ring has the same id in every look and both processes: what is planned already stays as it is, and nothing rings twice.
     * The wearer's alert that has just come goes by its own ([of]), else it is what it says and the time: a low's repeat never
     * stands for the very low of the same second, nor a ring for the one an hour before it when the clock was set back.
     */
    val id: String = "${firing?.kind?.wire ?: slot}@$elapsed/$boot",
) {
    companion object {
        const val HIGH_CHECK = "high_check"

        /** The [Ring.id] of the wearer's alert [e]; its escalated copy rings once more. */
        fun of(e: AlertEvent): String = if (e.esc == null) e.id else "${e.id}|esc"
    }
}

/** What a side of the wearer's alerts must not ring here, for who rings before this ran ([Waked.hush]). */
@Serializable
data class Hush(
    /** null = every side. */
    val side: Side?,
    val until: Long,
    /** *Remind less*: only kinds up to this severity; a more severe one rings. */
    val upTo: Int? = null,
)

@Serializable
data class Hushes(
    /** The alerts are off, or this phone doesn't mirror the wearer: nothing of theirs rings by itself. */
    val off: Boolean = true,
    val sides: List<Hush> = emptyList(),
    /** The newest firing of each group: the same one again (another way, or sent twice) is no news. */
    val heard: Set<String> = emptySet(),
    /** The groups whose escalation has rung: the next one follows the quiet states. */
    val escalated: Set<AlertGroup> = emptySet(),
    val takesEscalations: Boolean = true,
) {
    /** THE rule for who rings first: whether [e], which has just come at [now], rings here. The runtime's own answer is the same. */
    fun rings(
        e: AlertEvent,
        now: Long,
    ): Boolean {
        if (off || e.state != AlertEvent.State.FIRE || e.k == AlertKind.NO_DATA || now - e.at > AlertEvent.MAX_AGE_S) return false
        if (takesEscalations && e.esc != null && e.k.group !in escalated) return true
        return e.id !in heard &&
            sides.none { (it.side ?: e.k.side) == e.k.side && it.until > now && e.k.severity <= (it.upTo ?: Int.MAX_VALUE) }
    }
}

/** Everything one look leaves for the next one, whichever process it runs in. */
@Serializable
data class Saved(
    /** Counts the looks: two that start from the same one are two writers at once. */
    val rev: Long = 0,
    val record: AlertRecord = AlertRecord(),
    val moment: Moment? = null,
    /** The system rings the plan until then (epoch s): up to there what fell due has rung. */
    val planned: Long = 0,
    /** The slots that were to ring at this look, as long as nobody has said that they did ([Waked.claim]). */
    val claimed: Set<String> = emptySet(),
    val claim: Boolean = false,
    val own: String? = null,
    val wearers: String? = null,
    val carbs: List<Long> = emptyList(),
    val rapid: List<Long> = emptyList(),
    val feed: SavedFeed? = null,
    val pump: SavedPump? = null,
    val pumpSet: SavedPumpSet? = null,
    val heardSince: Long? = null,
    val tried: Map<String, Long> = emptyMap(),
    val again: Long? = null,
    val hush: Hushes = Hushes(),
    /**
     * The source reaches this device also while the app sleeps (a push, a sensor's Bluetooth). false: a service that is only asked
     * while the app runs. Then a plan can ring No data although readings exist; what it should do instead is the owner's to decide,
     * so it changes nothing yet.
     */
    val heardAsleep: Boolean = true,
)

@Serializable
data class SavedPump(
    val t: Long,
    val staleS: Long,
    val open: List<Alarm> = emptyList(),
    val pump: Boolean = true,
) {
    @Serializable
    data class Alarm(
        val kind: String,
        val t: Long,
        val code: String? = null,
    )

    constructor(p: PumpAlarmsNow) : this(
        p.t,
        p.staleS,
        p.open.filter { it.cleared == null }.map { Alarm(it.kind.id, it.t, it.code) },
        p.pump,
    )

    val now get() = PumpAlarmsNow(t, staleS, open.mapNotNull { a -> AlarmKind.of(a.kind)?.let { PumpAlarm(it, a.code, a.t) } }, pump)
}

@Serializable
data class SavedPumpSet(
    val start: Long?,
    val pump: Boolean,
)

/** [AlertFeed] as saved. */
@Serializable
data class SavedFeed(
    val role: String?,
    val who: String?,
    val startedMs: Long?,
    val sensor: Sensor,
    val sensorSaid: Boolean,
    val latest: AlertReading?,
    val staleS: Long?,
    val delivered: Boolean,
    val says: Boolean,
    val dated: Boolean,
) {
    @Serializable
    data class Sensor(
        val type: String,
        val at: Long? = null,
        val id: String? = null,
        val from: Long? = null,
        val saidAt: Long? = null,
        val sourceStart: Long? = null,
    )

    internal constructor(f: AlertFeed) : this(
        f.role?.name,
        f.wearerName,
        f.monitoringStartedAt?.toEpochMilli(),
        when (val s = f.sensor) {
            is SensorState.Active -> Sensor(ACTIVE, s.endsAt?.epochSecond, s.id)

            is SensorState.PastEnd -> Sensor(PAST_END, s.endedAt.epochSecond, s.id, sourceStart = s.sourceStart?.epochSecond)

            is SensorState.WarmingUp -> Sensor(WARMING, s.readyAt?.epochSecond, s.id, s.from?.epochSecond, s.saidAt?.epochSecond)

            SensorState.Ended -> Sensor(ENDED)

            // the rules read nothing else of a sensor
            else -> Sensor(NONE)
        },
        f.sensorSaid,
        f.latest,
        f.staleS,
        f.delivered,
        f.says,
        f.dated,
    )

    internal val feed: AlertFeed
        get() =
            AlertFeed(
                role?.let(AlertSide::valueOf),
                who,
                startedMs?.let(Instant::ofEpochMilli),
                sensor.run {
                    when (type) {
                        ACTIVE -> SensorState.Active(time(at), id)
                        PAST_END -> SensorState.PastEnd(time(at)!!, id, time(sourceStart))
                        WARMING -> SensorState.WarmingUp(time(at), id, time(from), time(saidAt))
                        ENDED -> SensorState.Ended
                        else -> SensorState.None
                    }
                },
                sensorSaid,
                latest,
                staleS,
                delivered,
                says,
                dated,
            )
}

private const val ACTIVE = "active"
private const val PAST_END = "pastEnd"
private const val WARMING = "warming"
private const val ENDED = "ended"
private const val NONE = "none"

private fun time(s: Long?) = s?.let(Instant::ofEpochSecond)

/** What stands on the screen after a look: all of it, so whatever else is there goes. */
data class Standing(
    val slot: String,
    val firing: Firing? = null,
    val pump: PumpAlarm? = null,
    val sure: Boolean = true,
    val mutedUntil: Long? = null,
)

/** What a look decided. */
class Waked internal constructor(
    /** To ring now, the most urgent first. Not those that who called has rung already. */
    val rings: List<Ring>,
    /** What rings if nothing new comes, in order. */
    val plan: List<Ring>,
    /** The plan is whole until then: nothing else rings before it. */
    val until: Long,
    val standing: List<Standing>,
    /** What was rung already, but the rules wouldn't have: to stop, if it still sounds. */
    val stop: Set<String>,
    /** The wearer's alerts for the followers. */
    val tell: List<AlertEvent>,
    /** What the system rang by the last plan (for *Lately* and the log). */
    val rangMeanwhile: List<Ring>,
    private val state: Saved,
) {
    /**
     * To be saved before anything rings. Whoever finds it some seconds later ([AlertWakes]) knows that this look ended in between: what it
     * was to ring rings again, and nothing it was told is lost.
     */
    val claim: Saved get() = state.copy(claimed = rings.map { it.slot }.toSet(), planned = 0, claim = true)

    /** To be saved once it rings: the system took the first [taken] of the [plan]. */
    fun done(taken: Int = plan.size): Saved = state.copy(planned = if (taken >= plan.size) until else plan[taken].at - 1)
}

/** How far a look plans: iOS keeps an app's 64 soonest requests. */
data class Ahead(
    val seconds: Long = 12 * 3600L,
    val rings: Int = 40,
)

/**
 * One look at [now]: [saved], and what is [events] since. [already]: what rang before this ran, by its [Ring.id].
 * [silent]: the slots whose ring just failed, so nobody heard them: they are tried again as on a phone that couldn't sound them.
 */
suspend fun wake(
    saved: Saved,
    events: List<WakeEvent>,
    now: Moment,
    already: Set<String> = emptySet(),
    silent: Set<String> = emptySet(),
    ahead: Ahead = Ahead(),
    newId: () -> String = AlertEngine::randomId,
): Waked = Look(saved, now, already, silent, newId).run(events, ahead)

private class Look(
    private val saved: Saved,
    private val now: Moment,
    private val already: Set<String>,
    private val silent: Set<String>,
    newId: () -> String,
) {
    private enum class Part {
        /** Starting where the last look ended: nothing is new. */
        BACK,

        /** The time since, in which the system rang the plan. */
        PLANNED,
        NOW,
        AHEAD,
    }

    private val from = saved.moment ?: now

    /**
     * The device has been on since the last look: how long is known, and the system has rung the plan. After another start nobody can say
     * for how long it was off nor what rang before, so this look begins at [now], as Android's runtime after a start of its phone, and
     * what is due rings, perhaps once more.
     */
    private val sameStart = from.boot == now.boot && now.elapsed >= from.elapsed
    private val begin = if (sameStart) from else now

    /**
     * Whether this look goes on where the last one ended, as an app that stayed awake, however long ago that was: what comes wakes it,
     * so nothing was missed. A true start, with Android's rules for one, is only: another start of the phone, another version of the
     * app, and a last look that never said it was done, because it ended half way or can't be read ([Saved.claim]).
     */
    private val ranOn = sameStart && from.app == now.app && !saved.claim
    private var part = if (sameStart) Part.BACK else Part.NOW

    // the runtime's clocks, moved by hand
    private var wall = begin.t
    private var elapsed = begin.elapsed
    private var zone: ZoneId = ZoneId.of(begin.zone)

    private var alarmAt: Long? = null
    private var own = saved.own?.let(AlertSettingsCodec::decode) ?: AlertSettings()
    private var doses = Doses(saved.carbs, saved.rapid)
    private var feed = saved.feed?.feed

    private val meanwhile = mutableListOf<Ring>()
    private val rings = mutableListOf<Ring>()
    private val plan = mutableListOf<Ring>()
    private val rangIds = HashSet<String>()

    /** The wearer's alert that is being heard. */
    private var event: AlertEvent? = null
    private val toldBefore = LinkedHashMap<AlertGroup, AlertEvent>()
    private val told = mutableListOf<AlertEvent>()

    private val record = MemoryStore(crashed(saved.record))
    private val screen = Screen()

    /** What a look that ended half way was to ring counts as heard by nobody. */
    private fun crashed(r: AlertRecord) =
        r.copy(unheardSince = r.unheardSince + (saved.claimed - Ring.HIGH_CHECK).associateWith { from.t })

    private val runtime =
        AlertRuntime(
            AlertStateStore(OneSetting { AlertSettingsCodec.encode(own) }, record),
            flowOf(treatmentsOf(doses)),
            screen,
            { alarmAt = it },
            ::tell,
            {},
            object : Clock {
                override fun now(): Instant = Instant.ofEpochSecond(wall)

                override val zone: ZoneId get() = this@Look.zone
            },
            newId,
            elapsed = { elapsed },
            zone = { zone },
            highCheckPresenter = screen.check,
            remembered =
                AlertRuntime.InMemory(
                    ranOn,
                    saved.wearers?.let(AlertSettingsCodec::decode),
                    saved.pump?.now,
                    saved.pumpSet?.takeIf { it.pump }?.let { PumpSetNow(it.start) },
                    saved.pumpSet != null,
                    saved.heardSince,
                    saved.tried + saved.claimed.associateWith { from.t },
                    if (saved.claimed.isEmpty()) saved.again else from.t + AlertRuntime.RING_AGAIN_S,
                ),
        )

    suspend fun run(
        events: List<WakeEvent>,
        ahead: Ahead,
    ): Waked {
        if (!sameStart) keepAge(from.t)
        runtime.goOn(feed)
        if (sameStart) {
            // what the saved clock says now, had nobody touched it
            val there = from.t + now.elapsed - from.elapsed
            part = Part.PLANNED
            while (true) {
                // what is due in this very second waits for what is new: its ring has the same id, so it rings once whoever is first
                if (!step(minOf(saved.planned, there - 1))) break
            }
            part = Part.NOW
            // from there to the device's clock as it is: a jump is measured, as in an app that never ended
            keepAge(there)
            elapsed = now.elapsed
            wall = now.t
            zone = ZoneId.of(now.zone)
        }
        for (e in events) take(e)
        // nothing came, or only what the runtime takes without a look at its rules. What the person does makes nothing ring: a ring that
        // nobody heard waits for its minute, as on a phone that is awake
        if (events.lastOrNull().let { it !is WakeEvent.Given && it !is WakeEvent.Log && it !is WakeEvent.Seen }) runtime.tick()
        phase()
        val state = state()
        val standing = screen.standing()
        val hush = hush(state.record)
        part = Part.AHEAD
        val until = ahead(ahead)
        // the same alert once more, by another way: what rang for it before goes on
        val up = standing.mapNotNull { it.firing?.id }
        val stop = already.filterNot { id -> id in rangIds || up.any { id.startsWith(it) } }.toSet()
        return Waked(rings, plan, until, standing, stop, tellNow(), meanwhile, state.copy(hush = hush))
    }

    /** The clock was set back from [there] meanwhile: the last reading keeps its age, as in the runtime. */
    private fun keepAge(there: Long) {
        val back = there - now.t
        if (back > Rules.CLOCK_BACK_TOLERANCE_S) feed = feed?.let { f -> f.copy(latest = f.latest?.shiftedBack(back)) }
    }

    /** The next thing the runtime or the hub does by itself, if it is due by [until]. */
    private suspend fun step(until: Long): Boolean {
        val phaseAt = feed?.let { f -> f.sensor.nextPhaseAt(f.latest?.t, wall) }
        val at = listOfNotNull(alarmAt, phaseAt).minOrNull()?.let { maxOf(it, wall) } ?: return false
        if (at > until || (at == wall && ++standstill > 3)) return false
        if (at > wall) standstill = 0
        elapsed += at - wall
        wall = at
        phase()
        if (alarmAt.let { it != null && it <= wall }) runtime.tick()
        return true
    }

    private var standstill = 0

    /** The hub's own look at the sensor: running, past its end, its readings stopped (`GlucoseHubImpl.showSensor`). */
    private suspend fun phase() {
        val f = feed ?: return
        val sensor = f.sensor.at(f.latest?.t, wall, (f.sensor as? SensorState.PastEnd)?.sourceStart?.epochSecond)
        if (sensor == f.sensor) return
        feed = f.copy(sensor = sensor).also { runtime.onFeed(it) }
    }

    private suspend fun take(e: WakeEvent) {
        when (e) {
            is WakeEvent.Hub -> {
                feed = newest(feed, e.feed).also { runtime.onFeed(it) }
            }

            is WakeEvent.Given -> {
                when (val i = e.input) {
                    is AlertInput.Settings -> own = i.settings

                    is AlertInput.Treatments -> doses = i.doses

                    // told past the hub: what the hub said before no longer holds
                    is AlertInput.Reading, is AlertInput.Sensor, is AlertInput.Source -> feed = null

                    else -> Unit
                }
                event = (e.input as? AlertInput.Remote)?.event
                runtime.process(e.input)
                event = null
            }

            is WakeEvent.Push -> {
                feed = pushed(e).also { runtime.onFeed(it) }
            }

            is WakeEvent.Own -> {
                own = e.settings
                runtime.onSettings(own)
            }

            is WakeEvent.Wearers -> {
                runtime.onWearerSettings(e.settings)
            }

            is WakeEvent.Log -> {
                doses = e.doses
                runtime.onDoses(doses)
            }

            is WakeEvent.Pump -> {
                runtime.onPumpAlarms(e.alarms)
            }

            is WakeEvent.PumpSet -> {
                runtime.onPumpSet(e.set)
            }

            is WakeEvent.Seen -> {
                seen(e)
            }

            WakeEvent.Opened -> {
                // while an earlier opening still waits, its time goes on: opening it again and again puts nothing off
                val waits =
                    record.value.machine
                        ?.local
                        ?.asking
                        ?.let { wall < it.from + Asking.WAIT_S } == true
                if (!waits) runtime.process(AlertInput.Slept(maxOf(0, now.t - from.t)))
            }
        }
    }

    private suspend fun seen(e: WakeEvent.Seen) {
        val group = AlertGroup.entries.firstOrNull { it.wire == e.slot }
        when {
            e.slot == DueRing.SENSOR_ENDED -> {
                runtime.sensorEndedSeen()
                screen.gone(e.slot)
            }

            e.slot == Ring.HIGH_CHECK -> {
                runtime.highCheckSeen()
            }

            group == null -> {
                runtime.pumpSeen(e.slot)
                screen.gone(e.slot)
            }

            else -> {
                val up = screen.firing(group) ?: return
                runtime.dismissed(up.kind.wire, e.id)
                if (e.id == null || e.id == up.id) runtime.acknowledge(up.kind.wire, swipe = true)
            }
        }
    }

    /** [next], but where it is of the same source and knows less than [was]: a reading the other process heard, the known sensor. */
    private fun newest(
        was: AlertFeed?,
        next: AlertFeed,
    ): AlertFeed {
        fun whose(f: AlertFeed) = Triple(f.role, f.wearerName, f.monitoringStartedAt)
        if (was == null || whose(was) != whose(next)) return next
        // a hub that has just started, its source not yet attached, says "no sensor": No data would ring past the end of the one known
        val known = if (next.sensorSaid) next else next.copy(sensor = was.sensor, sensorSaid = was.sensorSaid)
        if ((was.latest?.t ?: 0) <= (known.latest?.t ?: 0)) return known
        return known.copy(latest = was.latest, staleS = was.staleS, delivered = was.delivered)
    }

    /** What the hub would say after [p]: the same steps, over what it said last. */
    private fun pushed(p: WakeEvent.Push): AlertFeed {
        val now = Instant.ofEpochSecond(wall)
        val spec = SourceSpec.TheirSukrara
        val valid = GlucoseHubImpl.sorted(p.readings, spec, now).second
        val was = feed
        val read = valid.maxOfOrNull { it.t }?.epochSecond ?: was?.latest?.t
        val started = was?.monitoringStartedAt ?: now.takeIf { GlucoseHubImpl.arms(MonitorRecord(), valid) }
        val next =
            AlertFeed.of(
                GlucoseState.Initial.copy(
                    spec = spec,
                    name = was?.wearerName,
                    link = LinkState(was?.wearerName, now, active = true, source = p.source),
                    monitoringStartedAt = started,
                    latest = valid.maxByOrNull { it.t },
                    sensorOf = spec,
                    sensor = (p.sensor ?: was?.sensor ?: SensorState.None).at(read, wall),
                ),
            )
        return newest(was, if (p.source == null) next.copy(says = was?.says == true) else next)
    }

    /** Runs on by itself; until when the plan is whole. */
    private suspend fun ahead(ahead: Ahead): Long {
        val start = wall
        standstill = 0
        while (step(start + FURTHEST_S)) {
            val here = plan.count { it.at == wall }
            if (here == 0) continue
            val before = plan.size - here
            // one more than the plan holds: it says only that the last one isn't the end
            if (before > 0 && (before >= ahead.rings || wall > start + ahead.seconds)) {
                val next = wall
                repeat(here) { plan.removeAt(plan.lastIndex) }
                plan[plan.lastIndex] = plan.last().copy(last = true)
                return next - 1
            }
        }
        return start + FURTHEST_S
    }

    private suspend fun state(): Saved {
        val m = runtime.inMemory()
        return Saved(
            rev = saved.rev + 1,
            record = record.value,
            moment = now,
            own = AlertSettingsCodec.encode(own),
            wearers = m.wearer?.let(AlertSettingsCodec::encode),
            carbs = doses.carbs,
            rapid = doses.rapid,
            feed = feed?.let(::SavedFeed),
            pump = m.pump?.let(::SavedPump),
            pumpSet = if (m.pumpSetHeard) SavedPumpSet(m.pumpSet?.start, m.pumpSet != null) else null,
            heardSince = m.heardSince,
            tried = m.tried,
            again = m.again,
            heardAsleep = saved.heardAsleep,
        )
    }

    private fun hush(r: AlertRecord): Hushes {
        val machine = r.machine?.takeIf { it.role == AlertRole.FOLLOWER_MIRROR } ?: return Hushes()
        val m = machine.mirror ?: MirrorMemory()
        val sides =
            m.snoozes.flatMap { (side, sn) ->
                val shown = m.lastShown[side.mainKind.group]?.takeIf { it.kind.side == side && sn.relaxMin > 0 }
                val less = shown?.let { it.at + sn.relaxMin * 60L - WearerMirror.ON_ITS_WAY_S }
                listOfNotNull(Hush(side, sn.until).takeIf { sn.until > 0 }, less?.let { Hush(side, it, shown.kind.severity) })
            }
        return Hushes(
            off = !own.on,
            sides = sides + listOfNotNull(Hush(null, m.muteAllUntil).takeIf { m.muteAllUntil > 0 }),
            heard =
                m.newest.values
                    .map { it.id }
                    .toSet(),
            escalated = m.escalated,
            takesEscalations = own.escalation.follow,
        )
    }

    private fun tell(e: AlertEvent) {
        when (part) {
            Part.BACK, Part.AHEAD -> Unit
            Part.PLANNED -> toldBefore[e.k.group] = e
            Part.NOW -> told += e
        }
    }

    /**
     * The followers get what the rules said while nothing could be sent, the last word of each group only. What is over by now they get
     * without a sound: the *clear* that follows names it.
     */
    private fun tellNow(): List<AlertEvent> =
        toldBefore.values.map { e ->
            val over = e.state == AlertEvent.State.FIRE && told.any { it.k.group == e.k.group }
            if (over) e.copy(state = AlertEvent.State.SHOW) else e
        } + told

    /** Everything the runtime shows: what rings goes by the part of the look, what stands is kept whole. */
    private inner class Screen : AlertPresenter {
        private val up = LinkedHashMap<String, Standing>()
        private val who = HashMap<String, String?>()

        fun firing(group: AlertGroup) = up[group.wire]?.firing

        fun standing() = up.values.toList()

        /** The person swiped it away: Android's own screen does that by itself. */
        fun gone(slot: String) {
            up.remove(slot)
        }

        val check =
            object : HighCheckPresenter {
                override fun ask(silent: Boolean) {
                    up[Ring.HIGH_CHECK] = Standing(Ring.HIGH_CHECK)
                    if (!silent) rang(Ring(Ring.HIGH_CHECK, wall, elapsed, boot = now.boot))
                }

                override fun clear() {
                    up.remove(Ring.HIGH_CHECK)
                }
            }

        private fun rang(r: Ring): Boolean {
            when (part) {
                Part.PLANNED -> {
                    meanwhile += r
                }

                Part.AHEAD -> {
                    plan += r
                }

                Part.BACK, Part.NOW -> {
                    val ring = event?.takeIf { it.id == r.firing?.id }?.let { r.copy(id = Ring.of(it)) } ?: r
                    rangIds += ring.id
                    if (ring.id in already) return true
                    rings += ring
                    return r.slot !in silent
                }
            }
            return true
        }

        override suspend fun prove(due: List<DueRing>): List<Rang> =
            due.map { d ->
                val s = up[d.slot]
                val ring = Ring(d.slot, wall, elapsed, d.alarm, s?.firing, s?.pump, s?.sure ?: true, who[d.slot], boot = now.boot)
                val heard = rang(ring)
                if (heard) Rang(Rang.By.ANDROID, "rang") else Rang(Rang.By.NOBODY, "couldn't be set")
            }

        override fun show(
            firing: Firing,
            settings: AlertSettings,
            silent: Boolean,
            who: String?,
            relaxedMin: Int,
            now: Long,
        ) {
            up[firing.kind.group.wire] = Standing(firing.kind.group.wire, firing)
            this.who[firing.kind.group.wire] = who
        }

        override fun showPlain(
            firing: Firing,
            settings: AlertSettings,
            silent: Boolean,
            who: String?,
        ) = show(firing, settings, silent, who, 0, wall)

        override fun showProblem(
            group: AlertGroup,
            kind: AlertKind,
            silent: Boolean,
        ) = Unit

        override fun showMuted(
            group: AlertGroup,
            side: Side,
            kind: AlertKind,
            until: Long,
            settings: AlertSettings,
            now: Long,
        ) {
            up[group.wire] = Standing(group.wire, mutedUntil = until)
        }

        override fun clear(group: AlertGroup) {
            up.remove(group.wire)
        }

        override fun showPump(
            kind: PumpAlertKind,
            cause: PumpAlarm,
            who: String?,
            silent: Boolean,
        ) {
            up[kind.wire] = Standing(kind.wire, pump = cause)
            this.who[kind.wire] = who
        }

        override fun clearPump(kind: PumpAlertKind) {
            up.remove(kind.wire)
        }

        override fun showSensorEnded(
            who: String?,
            sure: Boolean,
            alarm: Boolean?,
            silent: Boolean,
        ) {
            up[DueRing.SENSOR_ENDED] = Standing(DueRing.SENSOR_ENDED, sure = sure)
            this.who[DueRing.SENSOR_ENDED] = who
        }

        override fun clearSensorEnded() {
            up.remove(DueRing.SENSOR_ENDED)
        }
    }

    private companion object {
        /** How far it looks for the first ring, or for one more after the plan (s): past any night and any mute with an end. */
        const val FURTHEST_S = 3 * 86_400L

        fun treatmentsOf(d: Doses): List<Treatment> =
            d.carbs.map { dose(TreatmentKind.Carbs, it) } + d.rapid.map { dose(TreatmentKind.RapidInsulin, it) }

        fun dose(
            kind: TreatmentKind,
            t: Long,
        ) = Instant.ofEpochSecond(t).let { Treatment("${kind.name}$t", kind, 1.0, it, modifiedAt = it, origin = TreatmentOrigin.Phone) }
    }
}

private class MemoryStore(
    initial: AlertRecord,
) : StateStore<AlertRecord> {
    private val state = MutableStateFlow(initial)
    val value get() = state.value
    override val data: Flow<AlertRecord> = state

    override suspend fun update(transform: (AlertRecord) -> AlertRecord) {
        state.value = transform(state.value)
    }
}

/** The runtime reads one setting, its alerts', and changes none. */
private class OneSetting(
    private val alerts: () -> String,
) : SettingsRepository {
    @Suppress("UNCHECKED_CAST")
    override fun <T> flow(spec: SettingSpec<T>): Flow<T> = flowOf(alerts() as T)

    override suspend fun <T> set(
        spec: SettingSpec<T>,
        value: T,
    ) = error("a look changes no setting")

    override suspend fun <T> update(
        spec: SettingSpec<T>,
        transform: (T) -> T,
    ) = error("a look changes no setting")
}
