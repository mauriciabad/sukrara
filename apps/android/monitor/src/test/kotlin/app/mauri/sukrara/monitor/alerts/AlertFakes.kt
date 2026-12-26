// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import app.mauri.sukrara.alerts.AlertGroup
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.Doses
import app.mauri.sukrara.alerts.Firing
import app.mauri.sukrara.alerts.PumpAlertKind
import app.mauri.sukrara.alerts.Side
import app.mauri.sukrara.core.model.AlertUiState
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.LinkState
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.TreatmentOrigin
import app.mauri.sukrara.core.model.pump.AlarmKind
import app.mauri.sukrara.core.model.pump.PumpAlarm
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemorySettingsRepository
import app.mauri.sukrara.core.testing.InMemoryStateStore
import app.mauri.sukrara.core.testing.SentLog
import app.mauri.sukrara.monitor.lockedboot.LockedBootPlan
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/** What a test's fake notification shade shows: one entry per group slot. */
class FakePresenter : AlertPresenter {
    val slots = linkedMapOf<AlertGroup, String>()
    val log = mutableListOf<String>()

    /** Whose alert each [show] was (the wearer's name on a follower). */
    val who = mutableListOf<String?>()

    /** How many times an alert waited for its turn to ring ([beforeRing]: every loud post, never a silent one). */
    var waits = 0

    /** How long each of them waits (ms). */
    var turn = 0L

    override suspend fun beforeRing() {
        waits++
        delay(turn)
    }

    /** Every post of an alert: its kind, the value it showed, without sound or not, and when (#195). */
    val posts = mutableListOf<Post>()

    /** [alarm]: like an alarm, as the notifier reads it from the settings it is given (`AlertNotifier`). */
    data class Post(
        val kind: AlertKind,
        val mgdl: Int?,
        val silent: Boolean,
        val now: Long,
        val id: String = "",
        val alarm: Boolean = false,
    )

    /** Groups the person swiped or tapped away (gone from the shade, [isShowing] false). */
    val gone = mutableSetOf<AlertGroup>()

    override fun show(
        firing: Firing,
        settings: AlertSettings,
        silent: Boolean,
        who: String?,
        relaxedMin: Int,
        now: Long,
    ) {
        slots[firing.kind.group] = firing.kind.wire
        gone.remove(firing.kind.group)
        log += (if (silent) "resume " else "show ") + firing.kind.wire
        posts += Post(firing.kind, firing.reading?.mgdl, silent, now, firing.id, settings.rule(firing.kind).alarm || firing.escalated)
        this.who += who
    }

    override fun isShowing(group: AlertGroup): Boolean = group in slots && group !in gone

    override fun showPlain(firing: Firing, settings: AlertSettings, silent: Boolean, who: String?) {
        slots[firing.kind.group] = "plain ${firing.kind.wire}"
        log += (if (silent) "plain resume " else "plain ") + firing.kind.wire
    }

    override fun showProblem(group: AlertGroup, kind: AlertKind, silent: Boolean) {
        slots[group] = "problem"
        log += (if (silent) "problem resume " else "problem ") + group.wire
    }

    override fun showMuted(group: AlertGroup, side: Side, kind: AlertKind, until: Long, settings: AlertSettings, now: Long) {
        slots[group] = "muted ${side.wire} until $until"
        log += "muted ${side.wire}"
    }

    override fun clear(group: AlertGroup) {
        slots.remove(group)
        log += "clear ${group.wire}"
    }

    /** The pump alarms' notifications (SPEC §8): what each kind shows, its posts and whose they were. */
    val pump = linkedMapOf<PumpAlertKind, AlarmKind>()
    val pumpLog = mutableListOf<String>()
    val pumpWho = mutableListOf<String?>()

    override fun showPump(kind: PumpAlertKind, cause: PumpAlarm, who: String?, silent: Boolean) {
        pump[kind] = cause.kind
        pumpLog += (if (silent) "show " else "ring ") + kind.wire
        pumpWho += who
    }

    override fun clearPump(kind: PumpAlertKind) {
        pump.remove(kind)
        pumpLog += "clear ${kind.wire}"
    }

    /** *Sensor ended* on a phone that doesn't read your own glucose (SPEC §10). */
    val endedLog = mutableListOf<String>()

    /** How each one sounds: no data like an alarm, at notification volume, or null: no data off, no sound. */
    val endedAlarm = mutableListOf<Boolean?>()

    override fun showSensorEnded(who: String?, sure: Boolean, alarm: Boolean?, silent: Boolean) {
        endedAlarm += alarm
        endedLog += (if (silent) "show " else "ring ") + who + if (sure) "" else ", not sure"
    }

    override fun clearSensorEnded() {
        endedLog += "clear"
    }
}

/** [base], and what a person reads on each alert's notification: its kind, its glucose and how old that looks. */
class ReadPresenter(private val base: FakePresenter) : AlertPresenter by base {
    private val texts = HashMap<AlertGroup, String>()

    /** What [group]'s notification says ("low 63 late"), or null: none is on screen. */
    fun says(group: AlertGroup): String? = texts[group].takeIf { base.isShowing(group) }

    override fun show(firing: Firing, settings: AlertSettings, silent: Boolean, who: String?, relaxedMin: Int, now: Long) {
        base.show(firing, settings, silent, who, relaxedMin, now)
        val look = firing.reading?.let { AlertLiveValue.look(it, now) }
        texts[firing.kind.group] =
            listOfNotNull(
                firing.kind.wire,
                look?.mgdl,
                "late".takeIf { look?.late == true && !look.struck },
                "old".takeIf { look?.struck == true },
                "no response".takeIf { firing.escalated },
                "less often".takeIf { relaxedMin > 0 },
            ).joinToString(" ")
    }

    override fun showMuted(group: AlertGroup, side: Side, kind: AlertKind, until: Long, settings: AlertSettings, now: Long) {
        base.showMuted(group, side, kind, until, settings, now)
        texts[group] = "${side.wire} muted"
    }
}

/** The checklist's notification (SPEC §9): `true` a post with sound, `false` without, null a clear. */
class FakeHighCheck : HighCheckPresenter {
    val calls = mutableListOf<Boolean?>()

    override fun ask(silent: Boolean) {
        calls += !silent
    }

    override fun clear() {
        calls += null
    }
}

class FakeAlarm : AlertAlarm {
    var at: Long? = null

    /** Every time it was set. */
    val sets = mutableListOf<Long?>()

    override fun set(at: Long?) {
        this.at = at
        sets += at
    }
}

/** One phone's alert runtime over in-memory stores that outlive it (a "process death" = a new [runtime()]). */
class AlertRig(
    val clock: FakeClock = FakeClock(Instant.ofEpochSecond(1_760_000_040L)),
    val record: StateStore<AlertRecord> = InMemoryStateStore(AlertRecord()),
    /** What the runtime takes for the time: [clock], or that one put right by what is heard (#396). */
    private val time: Clock = clock,
) {
    val settingsRepo = InMemorySettingsRepository()

    /** The pump in use when *Alert sources* is answered. */
    var pump = "miniMed"
    val store = AlertStateStore(settingsRepo, record) { pump }
    val presenter = FakePresenter()
    val alarm = FakeAlarm()
    val highCheck = FakeHighCheck()
    val treatments = MutableStateFlow<List<Treatment>>(emptyList())
    var published = AlertUiState()
        set(value) {
            field = value
            publishes += value
        }

    /** Every [published], in order. */
    val publishes = mutableListOf<AlertUiState>()

    /** The last plan the runtime saved for the time before the first unlock (lockedboot). */
    var lockedBoot: LockedBootPlan? = null

    /** The monotonic clock the runtime reads (s; null = none, as a test that never moves the wall clock back). */
    var elapsed: Long? = null

    /** Whether the phone is locked (the runtime reads it at every ring, #248); it starts so, in a pocket. */
    var locked = true

    /** Runs as the runtime asks that: a ring is decided by then, and not posted yet. */
    var asksLocked: () -> Unit = {}

    /** The diagnostic log's lines. */
    val logged = mutableListOf<String>()

    /** The diagnostic log's events: what rang and how. */
    val said = mutableListOf<String>()
    private var ids = 0

    /** Where the phone is. */
    var zone: ZoneId = ZoneOffset.UTC

    fun runtime(
        stored: Flow<List<Treatment>> = treatments,
        presenter: AlertPresenter = this.presenter,
        calls: AndroidCalls = AndroidCalls.Direct,
        alarmCalls: AndroidCalls = AndroidCalls.Direct,
        alarm: AlertAlarm = this.alarm,
        events: AlertEventSink = AlertEventSink { },
        asked: SourceAsked? = null,
        ringsHold: (String, Long) -> Boolean = { _, _ -> true },
    ) = AlertRuntime(
        store,
        stored,
        presenter,
        alarm,
        events,
        { published = it },
        time,
        newId = { "id${++ids}" },
        lockedBoot = { lockedBoot = it },
        elapsed = { elapsed },
        zone = { zone },
        locked = {
            asksLocked()
            locked
        },
        highCheckPresenter = highCheck,
        log = {
            logged += it
            SentLog.line(it)
        },
        logEvent = {
            said += it
            SentLog.line(it)
        },
        ringsHold = ringsHold,
        calls = calls,
        alarmCalls = alarmCalls,
        asked = asked,
    )

    fun reading(mgdl: Int, at: Instant = clock.now()) = Reading(at, mgdl, null, SourceId.Libre3)

    fun wearerState(latest: Reading?, monitoring: Boolean = true) =
        GlucoseState.Initial.copy(
            spec = SourceSpec.YourSensor,
            latest = latest,
            monitoringStartedAt = if (monitoring) latest?.t ?: clock.now() else null,
        )

    /** A follower's hub state: the wearer's readings over the follow stream, the link to [wearer]. */
    fun followerState(latest: Reading?, wearer: String = "Ana") =
        GlucoseState.Initial.copy(
            spec = SourceSpec.TheirSukrara,
            latest = latest?.copy(source = SourceId.Relay),
            link = LinkState(wearer, latest?.t),
            name = wearer,
            monitoringStartedAt = latest?.t ?: clock.now(),
        )
}

/** [d] as the treatment log the runtime reads after a restart. */
fun treatmentsOf(d: Doses): List<Treatment> =
    d.carbs.mapIndexed { i, t -> treatment("c$i", TreatmentKind.Carbs, t) } +
        d.rapid.mapIndexed { i, t -> treatment("r$i", TreatmentKind.RapidInsulin, t) }

private fun treatment(id: String, kind: TreatmentKind, t: Long) =
    Treatment(id, kind, 1.0, Instant.ofEpochSecond(t), modifiedAt = Instant.ofEpochSecond(t), origin = TreatmentOrigin.Phone)
