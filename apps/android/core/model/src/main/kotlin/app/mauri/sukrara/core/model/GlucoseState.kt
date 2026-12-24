// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model

import kotlinx.coroutines.flow.StateFlow
import java.time.Duration
import java.time.Instant

/**
 * Everything the app knows about glucose right now, from the one source of truth ([GlucoseHub]). UI, widgets, the
 * live notification, alerts, sharing and uploads all read this; nothing keeps its own copy.
 */
data class GlucoseState(
    /** Whose glucose and where from (docs/44 Person × Source); null until setup has an answer. */
    val spec: SourceSpec?,
    val latest: Reading?,
    /** The recent window, oldest first. */
    val recent: List<Reading>,
    val sensor: SensorState,
    val source: SourceStatus,
    val alerts: AlertUiState,
    /** The link to another Sukrara (a Sukrara stream); null for every other source. */
    val link: LinkState?,
    /**
     * When monitoring started: the current source's start (a sensor paired and connecting, Juggluco chosen, a follow
     * the wearer allowed) or its first reading, whichever came first (persisted; cleared only when the person removes
     * the sensor or changes whose glucose). No data counts from it until a reading: a source that never delivers one still
     * alerts. Null = not monitoring yet, so no "no data" alarm can be armed.
     */
    val monitoringStartedAt: Instant? = null,
    /** Whether the monitoring service runs. */
    val service: ServiceState = ServiceState.NotRunning,
    /** The phone's clock is behind the readings, so the newest ones are dropped (#50); null = it isn't. */
    val clockBehind: ClockBehind? = null,
    /**
     * Whose glucose by name, as the current source names them (a stream's wearer, the person LibreLinkUp reads); null =
     * the source gives none. Never a name another source gave (docs/44 Appendix G finding 3).
     */
    val name: String? = null,
    /** What the source knows of a glucose it can't date ([Undated]); null = it dates its glucose, or it hasn't said yet. */
    val undated: Undated? = null,
    /** The source [sensor] is of: as the source changes, the last one's sensor stays until the next one starts. null = none read yet. */
    val sensorOf: SourceSpec? = null,
) {
    /** Why nothing is monitored yet ("Not monitoring: no sensor yet"), or null while monitoring. */
    val notMonitoring: NotMonitoringReason?
        get() =
            when {
                spec == null -> NotMonitoringReason.SetupIncomplete
                monitoringStartedAt == null -> NotMonitoringReason.NoSensorYet
                else -> null
            }

    /**
     * The newest reading a source said by itself, never one Import history brought back: an import is no news of now, so
     * nothing that asks whether the source is silent goes by it (contracts/alerts SPEC §1 "Imported readings").
     */
    val lastHeard: Reading?
        get() = latest?.takeUnless { it.imported } ?: recent.lastOrNull { !it.imported }

    /**
     * The newest reading [spec]'s own source brought, null = none: what the words about a source may call its last. A
     * change of source keeps the history, so [latest] can be another source's. A reading no source is declared to bring
     * (a debug build's synthetic sensor) counts for whichever is in use; an imported one for none.
     */
    val lastOfSource: Reading?
        get() {
            val s = spec ?: return latest
            val others = SourceId.FirstHand + SourceId.Relayed + SourceId.Imported - s.kind.readings
            return (latest?.let { recent + it } ?: recent).lastOrNull { it.source !in others }
        }

    companion object {
        /** Before anything is known: nothing is shown as a value and no data alarm can fire. */
        val Initial =
            GlucoseState(
                spec = null,
                latest = null,
                recent = emptyList(),
                sensor = SensorState.None,
                source = SourceStatus.NotStarted,
                alerts = AlertUiState(),
                link = null,
            )
    }
}

/**
 * The phone's clock is behind the readings: the newest reading came stamped [ahead] of this phone's time, further than
 * the hub accepts, so it was dropped (and the next ones will be, until the clock is right). [readingAt] = that reading's
 * time; the next reading the hub accepts that is at least as new clears it.
 */
data class ClockBehind(
    val readingAt: Instant,
    val ahead: Duration,
)

/** The wearer's sensor as the person needs to see it. */
sealed interface SensorState {
    /** No sensor set up yet ("Not monitoring: no sensor yet"). */
    data object None : SensorState

    /**
     * Warming up until [readyAt]; null = the source only says that it warms up, not until when (MiniMed's notification):
     * every place then says that alone, and no countdown, reminder or sensor's end comes from it. The source says it until
     * its first reading. [id]: the source's identity of the sensor (its serial; null = the source doesn't know one).
     * [saidAt]: when a source that doesn't know the end began saying it, no end either: only the no-data alert's quiet
     * counts from it (`AlertRuntime.windowOf`). [from]: when it really started, or was paired if that came later (a Dexcom put
     * on while the last one still sent): the readings up to then are the last sensor's. null = the source doesn't say.
     */
    data class WarmingUp(
        val readyAt: Instant?,
        val id: String? = null,
        val saidAt: Instant? = null,
        val from: Instant? = null,
    ) : SensorState

    /**
     * [id]: the source's identity of the sensor (its serial; null = the source doesn't know one). [shownUntil]: as in [PastEnd], for a
     * card that is drawn at the end itself.
     */
    data class Active(val endsAt: Instant?, val id: String? = null, val shownUntil: Instant? = null) : SensorState

    /**
     * Past its end at [endedAt] and still sending readings, which can stop at any moment (#343,
     * [SensorTiming.phase]); [id] as in [Active]. A source without a reading yet says this too, never [Ended]: whether its
     * readings have stopped is the hub's to decide, from the stored ones. [sourceStart]: the source started then and no
     * reading has come since, so nobody knows yet whether the sensor still sends (the hub's only; null = known). [shownUntil]: the
     * source's app still shows the last reading's number, and until then that puts off [Ended]; never a reading (the hub's only,
     * from [AlertUiState.shownUntil]; null = it doesn't).
     */
    data class PastEnd(
        val endedAt: Instant,
        val id: String? = null,
        val sourceStart: Instant? = null,
        val shownUntil: Instant? = null,
    ) : SensorState

    /** Past its end and its readings have stopped (the hub says so), or the sensor itself said it ended (its source does). */
    data object Ended : SensorState

    /** This build has no Libre 3 native core (a debug build made without Juggluco). */
    data object CoreMissing : SensorState

    data object BluetoothOff : SensorState

    /** The sensor can't be read until the person does something (the UI words live in the new-sensor flow and Settings › Sensor). */
    data class ActionNeeded(val action: SensorAction) : SensorState
}

/** When this sensor ends or ended while it sends readings ([SensorState.Active], [SensorState.PastEnd]); null = not known. */
val SensorState.endsAt: Instant?
    get() =
        when (this) {
            is SensorState.Active -> endsAt
            is SensorState.PastEnd -> endedAt
            else -> null
        }

/** Until when the source's word that its app still shows the last number puts off [SensorState.Ended]; null = nothing does. */
val SensorState.shownUntil: Instant?
    get() =
        when (this) {
            is SensorState.Active -> shownUntil
            is SensorState.PastEnd -> shownUntil
            else -> null
        }

/**
 * When the warm-up that ends at [readyS] began (epoch s), for the card and the alerts alike: the default length before, or
 * [SensorState.WarmingUp.from] when that is later. A reading since then is the sensor's first and ends its warm-up.
 */
fun SensorState.WarmingUp.startS(readyS: Long): Long =
    maxOf(readyS - SensorTiming.DEFAULT_WARMUP_MIN * 60L, from?.epochSecond ?: Long.MIN_VALUE)

/** What the person has to do so the sensor can be read again (home's no-data reason and Settings › Sensor say it). */
enum class SensorAction {
    /** Scan the sensor with the phone (NFC): a lost or unreadable pairing, a sensor this version can't read. */
    ScanSensor,

    /**
     * Another app took the sensor over (Abbott's app, Juggluco: it keeps refusing Sukrara): close that app, then scan
     * the sensor (NFC) to take it back.
     */
    TakeOver,

    /** A sensor found by a scan refused the pairing (wrong id, refused, PIN not entered): pair it again. */
    PairAgain,

    /** Sign in to LibreView so Sukrara can start / take over the sensor with the account's receiver ID. */
    SignInLibreView,

    /** Grant the Nearby devices (Bluetooth) permission. */
    GrantBluetooth,
}

/** Why the app isn't monitoring yet. Shown as "Not monitoring: no sensor yet" with the action "Set up sensor". */
enum class NotMonitoringReason {
    /** First-run setup has no answer yet for whose glucose and where from. */
    SetupIncomplete,

    /** A source is chosen but no reading has come from it yet (no sensor paired / not joined, or waiting). */
    NoSensorYet,
}

/** The monitoring foreground service, as the person needs to see it. */
sealed interface ServiceState {
    data object Running : ServiceState

    /** Not started (yet), or nothing to monitor. */
    data object NotRunning : ServiceState

    /** Android refused or ended it; shown as "Monitoring stopped — tap to resume". */
    data class Stopped(val reason: StopReason) : ServiceState
}

enum class StopReason {
    /** Android didn't allow starting it from the background (ForegroundServiceStartNotAllowedException). */
    StartDenied,
}

/** Whether readings are arriving from the current source. */
sealed interface SourceStatus {
    /** LibreView's maintenance, the source waiting for it to end ([Interrupted.until], when known); null = not in one. */
    val maintenance: Interrupted? get() = (this as? Interrupted)?.takeIf { it.problem == SourceProblem.Maintenance }

    /** Monitoring hasn't started (no alarm about missing data in this state). */
    data object NotStarted : SourceStatus

    data object Connecting : SourceStatus

    data class Live(val lastReadingAt: Instant) : SourceStatus

    /**
     * No readings since [since]; [problem]: why, when the source knows (an online source's health, docs/44); [until]:
     * when it ends, when known (LibreView's maintenance window from Abbott's status page, docs/45).
     */
    data class Interrupted(
        val since: Instant,
        val problem: SourceProblem? = null,
        val until: Instant? = null,
    ) : SourceStatus
}

/**
 * What the alert runtime shows: which alert kinds are firing (contract kind ids), *Mute all* ([mutedUntil] null = off,
 * [UNTIL_TURNED_OFF] = until the person turns it off) and the sides that are quiet or remind less ([quiet]), each with
 * its way out ([AlertControls]), the badge's answer for the card ([status], every card surface draws it) and how long
 * each treatment quiets alerts ([treatmentQuiet]: the cards' mute lines and last-treatment ring).
 */
data class AlertUiState(
    val firingKinds: Set<String> = emptySet(),
    /**
     * What this phone's watches say on the wrist (contracts/alerts/SPEC.md §1 "On the wrist", #248): the [firingKinds]
     * whose own notification is up on this phone (posted, or its stand-in; not swiped or tapped away, #195) and rang
     * while the phone was locked, with no unlock since (an unlock = the person saw it). The runtime decides it.
     */
    val wristKinds: Set<String> = emptySet(),
    val status: CardStatus = CardStatus.None,
    val treatmentQuiet: TreatmentQuiet = TreatmentQuiet(),
    val mutedUntil: Instant? = null,
    val quiet: List<AlertQuietSide> = emptyList(),
    /** The night alerts apply until then (contracts/alerts/SPEC.md §1 "Night alerts", #38); null = the day rules. */
    val nightUntil: Instant? = null,
    /**
     * A sensor whose readings have stopped past its end is told as *Sensor ended*; false = only as *No readings*, on a phone
     * that shows someone else's glucose while the source doesn't stand behind that end (contracts/alerts/SPEC.md §10): it
     * can't be reached, or somebody typed the sensor's start in. A new sensor may be on.
     */
    val sensorEndSure: Boolean = true,
    /**
     * Until when the Dexcom app's word that the last reading's number still shows puts off *Sensor ended* (contracts/alerts/SPEC.md §10,
     * `AlertEngine.shownUntil`): the hub gives it to the sensor's state, so every surface waits as the notice does. null = nothing waits.
     */
    val shownUntil: Instant? = null,
    /**
     * The start of your own source ([SensorState.PastEnd.sourceStart]) after which its app has shown the last number ([repeatsHere]): it
     * gives the readings no more time to come. Told with [shownUntil], never before it, or a screen would say *ended* in between.
     * null = none.
     */
    val startHeard: Instant? = null,
    /**
     * The runtime's steps that failed on their last attempt, each with the exception's class (`Show:level
     * NotFoundException`, `Alarm SecurityException`, `Save IOException`…; never a value), each until it works again.
     * The alert checklist ([AlertReadiness]) reads it: a `Show` step is [AlertRequirement.AlertShown], the others
     * [AlertRequirement.AlertDelivery].
     */
    val failedSteps: Set<String> = emptySet(),
    /** What alerted and what the person did lately on this phone, newest first (Settings › Alerts › Lately). */
    val lately: List<AlertNote> = emptyList(),
    /**
     * A low nobody can date, or an old one the Dexcom app still shows, is up (SPEC §1 "A number of unknown age", "A low that
     * lasts"): said beside the card, whose advice follows the readings and which has no value by then.
     */
    val heldLow: HeldLow? = null,
) {
    val mutedUntilTurnedOff: Boolean get() = mutedUntil == UNTIL_TURNED_OFF

    companion object {
        /** *Mute all* with no end. */
        val UNTIL_TURNED_OFF: Instant = Instant.ofEpochSecond(Long.MAX_VALUE / 1000)
    }
}

/**
 * The low alert [kind] (contract kind id) about [number], which the Dexcom app shows; its *Mute* is for [muteMin] minutes.
 * [still]: over 15 min old and shown still, so since when is what to say; else its age isn't known. [quiet]: its alert is
 * quiet now (muted, or carbs answered it), the low is there all the same.
 */
data class HeldLow(
    val kind: String,
    val number: UndatedNumber,
    val muteMin: Int,
    val still: Boolean = false,
    val quiet: Boolean = false,
)

/**
 * How long a treatment quiets the alerts it answers, as the alert engine runs it now (on a follower mirroring the
 * wearer, the wearer's rules): [rapidS] after rapid insulin, [carbsS] after carbs, in seconds; null = that rule is off,
 * or no engine runs. [rapidLiftedAt] / [carbsLiftedAt] (epoch s, 0 = none): when *Alert me anyway* lifted the quiet
 * of the open high / low episode: the doses logged up to then stop quieting at that moment. Every card draws its mute
 * lines and last-treatment ring from it, so they end where the engine's quiet does (contracts/alerts/SPEC.md §2).
 */
data class TreatmentQuiet(
    val rapidS: Long? = null,
    val carbsS: Long? = null,
    val rapidLiftedAt: Long = 0,
    val carbsLiftedAt: Long = 0,
) {
    /** No treatment quiets anything. */
    val none: Boolean get() = rapidS == null && carbsS == null

    /** When [t]'s quiet ends (epoch s), or null: its kind quiets nothing (long-acting, a note, a rule that's off). */
    fun until(t: Treatment): Long? {
        val (window, lifted) =
            when (t.kind) {
                TreatmentKind.RapidInsulin -> rapidS to rapidLiftedAt
                TreatmentKind.Carbs -> carbsS to carbsLiftedAt
                else -> return null
            }
        val at = t.at.epochSecond
        val end = at + (window ?: return null)
        return if (lifted > 0 && at <= lifted) minOf(end, lifted) else end
    }
}

/**
 * One line of the alerts' recent history: [kind] (an alert kind's wire name, null for Mute all) alerted at [mgdl],
 * cleared, or the person muted it for [minutes] (null = until turned off)… [remote]: the wearer's alert, mirrored.
 */
data class AlertNote(
    val at: Instant,
    val type: AlertNoteType,
    val kind: String? = null,
    val mgdl: Int? = null,
    val minutes: Int? = null,
    val remote: Boolean = false,
    /** The wearer's escalation or its answer while nobody followed (no active follower, or sharing off): nobody was told. */
    val nobody: Boolean = false,
)

/** [AllBack]: a timed Mute all ended by itself; [Resumed]: an alert shown again without sound after a restart. */
enum class AlertNoteType {
    Fired,
    Cleared,
    Muted,
    Unmuted,
    RemindLess,
    RemindAsUsual,
    Back,
    AllMuted,
    AllUnmuted,
    AllBack,
    Resumed,

    /** #39: a very low nobody answered on the wearer's phone (the wearer told its followers; a follower showed it). */
    Escalated,

    /** #39: it was answered on the wearer's phone after that. */
    Answered,
}

/** Why a side is quiet (contracts/alerts/SPEC.md §2 "States and exits"). */
enum class AlertQuietReason {
    /** Muted from a notification or the app ("Unmute", "Change time"). */
    Muted,

    /** Carbs logged in the window ("Alert me anyway"). */
    AfterCarbs,

    /** Rapid insulin logged in the window ("Alert me anyway"). */
    AfterInsulin,

    /** A high falling back into range ("Alert me anyway"). */
    FallingBack,

    /** A low rising back into range ("Alert me anyway", #193). */
    RisingBack,
}

/**
 * One side the person can act on now. [kind] = the episode's kind (contract id; the side's main kind without one);
 * [matching] = it still matches; [reason] null = not quiet but reminding less every [relaxMin] minutes; [until] the
 * quiet's end (null = no fixed end); [canRemindLess] = *Remind less* would slow it down.
 */
data class AlertQuietSide(
    val kind: String,
    val matching: Boolean,
    val reason: AlertQuietReason?,
    val until: Instant?,
    val relaxMin: Int,
    val canRemindLess: Boolean,
)

/** A follower's link to the wearer it follows. */
data class LinkState(
    val wearerName: String?,
    val lastHeardAt: Instant?,
    val revoked: Boolean = false,
    /** The wearer allowed this follow: their readings are expected from now on. */
    val active: Boolean = false,
    /** The wearer's events are of another version (THE VERSION RULE): which app to update; null = they match. */
    val update: LinkUpdate? = null,
    /** What the wearer's phone last said about its source (#265); null = nothing yet. [lastHeardAt] counts it too. */
    val source: WearerSource? = null,
) {
    /** The wearer's phone is heard now (its newest reading or source status, status.json `connected`). */
    fun connected(now: Instant): Boolean = WearerSource.connected(lastHeardAt, source?.every, now)
}

/** Which app must update to read the wearer's events (docs/48 "When versions differ"): this one, or the wearer's. */
enum class LinkUpdate { ThisApp, Wearer }

/**
 * The single glucose state source. Exactly one input per source feeds it (the sensor or Juggluco; a Sukrara stream: the
 * follower engine). Implemented in `:monitor`.
 */
interface GlucoseHub {
    val state: StateFlow<GlucoseState>

    suspend fun ingest(
        readings: List<Reading>,
        from: SourceId,
    )

    fun setSource(status: SourceStatus)

    /** The sensor as shown (a follower mirrors the wearer's). */
    fun setSensor(sensor: SensorState)

    /** The alert runtime's summary (firing kinds, mute) for every surface. */
    fun setAlerts(alerts: AlertUiState)

    /** The follower's link to the wearer. */
    fun setLink(link: LinkState?)
}
