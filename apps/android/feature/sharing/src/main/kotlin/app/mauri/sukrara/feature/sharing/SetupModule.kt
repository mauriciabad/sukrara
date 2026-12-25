// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.sharing

import android.content.Context
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import app.mauri.sukrara.core.data.settings.NotificationStyleSettings
import app.mauri.sukrara.core.data.settings.SchemaSettings
import app.mauri.sukrara.core.model.AlertReadinessSource
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.GlucoseHub
import app.mauri.sukrara.core.model.NotificationStyle
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.SystemAccessPort
import app.mauri.sukrara.core.model.SystemAccessState
import app.mauri.sukrara.core.model.flow.FlowClinic
import app.mauri.sukrara.core.model.pump.PumpSystem
import app.mauri.sukrara.core.model.storage.SettingsRepository
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.core.model.storage.StoredSpan
import app.mauri.sukrara.feature.sharing.setup.AlertSettingsAccess
import app.mauri.sukrara.feature.sharing.setup.AlertThresholds
import app.mauri.sukrara.feature.sharing.setup.DexcomSourcePort
import app.mauri.sukrara.feature.sharing.setup.LluSourcePort
import app.mauri.sukrara.feature.sharing.setup.MiniMedSetupPort
import app.mauri.sukrara.feature.sharing.setup.RestoreGate
import app.mauri.sukrara.feature.sharing.setup.SetupCard
import app.mauri.sukrara.feature.sharing.setup.SetupFacts
import app.mauri.sukrara.feature.sharing.setup.SetupMachine
import app.mauri.sukrara.feature.sharing.setup.SetupRecord
import app.mauri.sukrara.feature.sharing.setup.SetupStep
import app.mauri.sukrara.feature.sharing.setup.SiteSourcePort
import app.mauri.sukrara.feature.sharing.setup.ThresholdField
import app.mauri.sukrara.feature.sharing.setup.UpdateChoice
import app.mauri.sukrara.feature.sharing.share.LaterRequests
import app.mauri.sukrara.share.follower.AskedBeside
import app.mauri.sukrara.share.owner.OwnerShareState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.withLock
import java.time.Instant

/**
 * Whose glucose and where from (`AppGraph`'s own `source` store, read by the hub and the alert runtime; docs/44
 * "Person × Source").
 */
interface SourcePort {
    /** The person's answer; null = setup hasn't one yet. */
    val stored: Flow<SourceSpec?>

    /**
     * What this phone runs on: the answer, else what it is already set up to read (an install updated from before the
     * question, a damaged file): setup asks once more, preselected with it, and monitoring never stops meanwhile.
     */
    val running: Flow<SourceSpec?>

    /** What [set] with [spec] would delete (a person change: every reading and treatment); null = nothing. */
    suspend fun loss(spec: SourceSpec): HistoryLoss?

    /** The readings and treatments on this phone, whoever's they are; null = none. */
    suspend fun held(): HistoryLoss?

    /** Whose the history here is: the source's person, or the one a left link kept it for; null = nobody's yet. */
    suspend fun person(): Person? = null

    /**
     * Someone else's glucose from now on without a change of [Person] (another person's site, another someone else): what is
     * held is deleted as [set] does for a person change, and the sign-ins that stay wait for their own check; [next] = the
     * source that reads the new person already, null = none does yet (its account is taken after this).
     */
    suspend fun leavePerson(next: SourceKind?)

    /**
     * Stores [spec]; a person change deletes the previous person's readings and treatments, a source change keeps them.
     * [same] = the person said that someone else's glucose from it is the same one's (*Is it the same person?*).
     */
    suspend fun set(
        spec: SourceSpec,
        same: Boolean = false,
    )

    /**
     * The person whose glucose shows here, as an id that is new whenever that changes: what *the same person* was said of
     * ([AskedBeside.shown]).
     */
    suspend fun shown(): String

    /**
     * The link is the source, now that the wearer allowed the request [asked] ([Link.asked]). The history stays when it was said
     * to be the same person's and still is ([AskedBeside.keeps]); any other goes. Made again after a cut, it finishes the change.
     */
    suspend fun follow(asked: AskedBeside)

    /**
     * Whether the change for [asked] was made: the source is a link, and another person shows here than when it was asked. A link that
     * was the source by then, its own follow over, still shows that person.
     */
    suspend fun made(asked: AskedBeside): Boolean = false

    /**
     * Finishes a change of whose glucose that was cut before the history went (Android ended the app): it goes now, before
     * anything of the new person's is stored or shown.
     */
    suspend fun finish()
}

/**
 * The history a person change deletes (the previous person's): [glucoseMinutes] of glucose (`StoredSpan.glucoseMinutes`,
 * the export's measure) and [treatments] logged treatments, together spanning [from]..[to]. Setup asks before deleting
 * it (#125).
 */
data class HistoryLoss(
    val glucoseMinutes: Long,
    val treatments: Int,
    val from: Instant,
    val to: Instant,
) {
    companion object {
        /** Null when both spans are empty: nothing to ask about. */
        fun of(
            readings: StoredSpan,
            treatments: StoredSpan,
        ): HistoryLoss? {
            val firsts = listOfNotNull(readings.first, treatments.first)
            val lasts = listOfNotNull(readings.last, treatments.last)
            if (readings.count + treatments.count == 0 || firsts.isEmpty() || lasts.isEmpty()) return null
            return HistoryLoss(readings.glucoseMinutes, treatments.count, firsts.min(), lasts.max())
        }
    }
}

/**
 * The GitHub version's update suggestion as setup's *Keep Sukrara up to date* step sees it (the app's
 * `UpdateSuggestion`; null in the Google Play build, which has no updater).
 */
class SetupUpdates(
    val choice: Flow<UpdateChoice>,
    /** *Turn on*: the daily check is on. */
    val turnOn: suspend () -> Unit,
    /** *Not now*: the daily check stays off and the suggestion is closed (home's banner doesn't ask again). */
    val notNow: suspend () -> Unit,
)

/**
 * Insulin pens as setup's optional *Insulin pens* step sees them (the pen module).
 */
class SetupPens(
    /** Reading is answered (on or off, anywhere); false = still *Ask at the first pen tap*; null = no NFC here. */
    val answered: Flow<Boolean?>,
    /** *Read my pens*: reading on. */
    val turnOn: suspend () -> Unit,
)

/**
 * Sukrara's Garmin apps as setup's optional *Garmin* step sees them (the integrations' Garmin link, #199).
 */
class SetupGarmin(
    /** Garmin Connect is on this phone or a watch has one of Sukrara's apps: the step is offered. */
    val offered: Flow<Boolean>,
    /** *Send to Sukrara on your watch* (`apps.garmin`, on by default). */
    val on: Flow<Boolean>,
    val setOn: suspend (Boolean) -> Unit,
    /** Each of Sukrara's watch apps, in the registry's order. */
    val apps: Flow<List<SetupWatchApp>>,
    /** One of them reads another version of this phone's payload (THE VERSION RULE): the update notice; null = none. */
    val update: Flow<SetupGarminUpdate?> = flowOf(null),
)

/**
 * The update notice on setup's Garmin step (the designsystem's `updateBanner`, as on the Garmin page and home): the
 * app [name] (its registry [app] key) on [watch], and [newer] = it is newer than this phone's Sukrara.
 */
data class SetupGarminUpdate(
    val app: String,
    @param:StringRes val name: Int,
    val watch: String,
    val newer: Boolean,
)

/**
 * Reading your own sensor directly vs LibreLinkUp: [recommended] = *LibreLinkUp* picked asks first and the direct
 * option explains why (`MoveRules.recommendDirect`); [libreApp] = the FreeStyle Libre 3 app installed here, null = none.
 */
data class DirectOffer(
    val recommended: Boolean = false,
    val libreApp: String? = null,
)

/**
 * One of Sukrara's watch apps on setup's Garmin step: its [name] and what it gives in one line ([what]; the
 * integrations' strings), its kind's Connect IQ [icon], its Connect IQ store listing for a language ([url]) and
 * whether a watch has it already ([onWatch]).
 */
data class SetupWatchApp(
    val key: String,
    @param:StringRes val name: Int,
    @param:StringRes val what: Int,
    @param:DrawableRes val icon: Int,
    val url: (language: String) -> String,
    val onWatch: Boolean,
)

/**
 * What the setup flow and the sharing screens need from the app: `AppGraph` implements it by returning its
 * [SetupModule]. Navigation to other features (the sensor flow) goes through callbacks the app passes to the screens.
 */
interface SharingDeps {
    val setup: SetupModule
}

/**
 * The first-run setup and sharing graph (A4: one line in `AppGraph`). Nothing is read from disk in the constructor.
 *
 * - [setupStore]: typed store `setup` ([SetupRecord]); a damaged file only shows skipped steps again (the source is
 *   in [sources]).
 * - [resetAlerts]: the alert runtime's `AlertsModule.reset()`, called when whose glucose (or how it alerts) changes,
 *   before any monitoring, so no phantom no-data alarm survives. Not on identity "Start fresh": by then the sensor
 *   runs, and a reset stops alerts until the hub reports a source again (or for a minute, when nothing changes).
 * - [readiness]: THE alert checklist, the same instance home's reliability row reads.
 */
class SetupModule(
    context: Context,
    val setupStore: StateStore<SetupRecord>,
    val sources: SourcePort,
    val hub: GlucoseHub,
    val sharing: OwnerSharing,
    val alertSettings: AlertSettingsAccess,
    /** The app's schema settings: setup records `alerts.thresholdsConfirmedAt` (shared with Settings › Alerts). */
    private val settings: SettingsRepository,
    val resetAlerts: suspend () -> Unit,
    /** Starts monitoring once the source is stored (the monitor decides whether it can read anything yet). */
    val startMonitoring: () -> Unit,
    val readiness: AlertReadinessSource,
    val clock: Clock,
    /** A Sukrara stream (join, stop following). */
    val follower: FollowerSharing = FollowerSharing.None,
    /** The updates step's port; null = this build has no updater (Google Play): no step. */
    val updates: SetupUpdates? = null,
    /** The insulin pens step's port; null = a build without pens (no step). */
    val pens: SetupPens? = null,
    /** The Garmin step's port; null = none in this build or test (no step). */
    val garmin: SetupGarmin? = null,
    /** *Do you use an insulin pump?*'s port; null = a build without the pump's settings (no step). */
    val pump: SetupPump? = null,
    /** Root and the LSPosed module (the root step, the status bar text). */
    val systemAccess: SystemAccessPort,
    /** The online source's site (Connect, *Bring back 90 days*); none in a build or test without one. */
    val site: SiteSourcePort = SiteSourcePort.None,
    /** The LibreLinkUp source (sign in, whose glucose); none in a build or test without one. */
    val llu: LluSourcePort = LluSourcePort.None,
    /** The Dexcom Share source (sign in, whose account); none in a build or test without one. */
    val dexcom: DexcomSourcePort = DexcomSourcePort.None,
    /** The MiniMed source's notification channel (*Read MiniMed Mobile*); none in a build or test without one. */
    val miniMed: MiniMedSetupPort = MiniMedSetupPort.None,
    /** A sensor is paired on this phone (what a source change says stays). */
    val sensorPaired: suspend () -> Boolean = { false },
    /**
     * A source is set up to read (signed in, paired, a site, a follow: the monitoring starter's own rule), whatever it has
     * brought so far: in use, it is never replaced unasked.
     */
    val sourceReads: suspend (SourceSpec) -> Boolean,
    /** A Libre 3 is read on this phone: *LibreLinkUp* opens *Move to the Libre app* instead of a switch (#272). */
    val libre3Read: suspend () -> Boolean = { false },
    /** The family of the sensor read on this phone (a `SensorProfile` id), null = none paired: *In use* on its row. */
    val sensorRead: suspend () -> String? = { null },
    /**
     * Reading your sensor directly is worth recommending over LibreLinkUp (`MoveRules.recommendDirect`: a Libre 3 from
     * the Libre 3 app, no loop or pump app), and the Libre app installed here (its icon in the explainer); read fresh.
     */
    val directOffer: suspend () -> DirectOffer = { DirectOffer() },
    /** Leaving the Sukrara link (one person, one link): what it asks and the leave itself. */
    val link: LinkPort = LinkPort.None,
    /**
     * A follow this phone left whose `leave` no relay or wearer's phone took yet (offline): the wearer's name ("" =
     * unknown), null = none; setup says so until it goes (PROTOCOL-v2 "Leave").
     */
    val untoldLeave: Flow<String?> = flowOf(null),
    /** Sukrara monitored here and its damaged settings lost what: setup says why it is asking again (#315). */
    val sourceLost: Flow<Boolean> = flowOf(false),
    /** Where the glucose goes on to from here (LibreView, Tidepool), as Settings › Source's map has it. */
    val clinic: Flow<FlowClinic> = flowOf(FlowClinic()),
) {
    /** Root as setup's facts see it ([SetupFacts.root]): Sukrara has root. */
    val rootGranted: Flow<Boolean> by lazy { systemAccess.state.map { it.granted }.distinctUntilChanged() }

    /** Root and the module now (the root step's card). */
    val access: Flow<SystemAccessState> get() = systemAccess.state

    /** THE glucose notification choice, as Settings › Glucose notification stores it. */
    val notificationStyle: Flow<NotificationStyle> by lazy { NotificationStyleSettings.flow(settings) }

    suspend fun setNotificationStyle(style: NotificationStyle) = NotificationStyleSettings.set(settings, style)

    /** Pens on this phone ([SetupFacts.pens]); null = it can't read them. */
    val pensAnswered: Flow<Boolean?> by lazy { pens?.answered ?: flowOf(null) }

    /** The pump step's and the infusion sets' facts ([SetupFacts.pump], [SetupFacts.sets]); null = no such steps in this build. */
    val pumpFact: Flow<PumpFact?> by lazy {
        pump?.let { combine(it.chosen, it.sets, it.held, it.answered, it.suggested, ::PumpFact) }
            ?: flowOf(null)
    }

    /** The Garmin step's fact ([SetupFacts.garmin]): the switch while the step is offered, else null. */
    val garminFact: Flow<Boolean?> by lazy {
        garmin?.let { g -> combine(g.offered, g.on) { offered, on -> on.takeIf { offered } }.distinctUntilChanged() } ?: flowOf(null)
    }

    /** The daily update check's answer ([SetupFacts.updates]); null = no updater in this build. */
    val updateChoice: Flow<UpdateChoice?> by lazy { updates?.choice ?: flowOf(null) }

    /** An invite link opened on this phone before it follows anyone: setup's join step starts with it. */
    val pendingInvite = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    /** When the alert thresholds were confirmed (setup or Settings › Alerts), null = never. */
    val alertsConfirmedAt: Flow<Instant?> by lazy {
        settings.flow(THRESHOLDS_CONFIRMED_AT).map { text ->
            text.takeIf { it.isNotEmpty() }?.let { runCatching { Instant.parse(it) }.getOrNull() }
        }
    }

    /** One tick of where her alarms ring (SPEC §2 "Alert sources"), applied to the current alert settings. */
    suspend fun saveRing(
        r: app.mauri.sukrara.alerts.AlertRinger,
        on: Boolean,
    ) = ringsLock.withLock {
        val s = alertSettings.settings.first()
        alertSettings.save(s.copy(rings = if (on) s.rings + r else s.rings - r))
    }

    /** Two quick ticks never undo each other: each reads what the one before saved. */
    private val ringsLock = kotlinx.coroutines.sync.Mutex()

    /**
     * P4: the shown thresholds become the runtime's (merged into the current settings, so nothing changed meanwhile in
     * Settings › Alerts is lost), then the confirmation is recorded.
     */
    suspend fun confirmAlerts(shown: AlertThresholds) {
        val current = alertSettings.settings.first()
        val merged =
            ThresholdField.entries.fold(current) { s, f -> s.withRule(f.kind, s.rule(f.kind).copy(threshold = shown.value(f))) }
        alertSettings.save(merged)
        settings.set(THRESHOLDS_CONFIRMED_AT, clock.now().toString())
    }

    /** Access requests put off with Later in the approve dialog (process memory). */
    val laterRequests = LaterRequests()

    /** Import history still to offer on its own ([SetupMachine.historyDue]): the app opens that one step once per launch. */
    val historyDue: Flow<Boolean> by lazy {
        progress.map { SetupMachine.historyDue(it.record, it.facts) }.distinctUntilChanged()
    }

    /** The database was replaced by an empty one (a version change): offer Import history again. */
    suspend fun offerHistoryAgain() = setupStore.update { SetupMachine.reopen(it, SetupStep.History) }

    /** The Garmin step's apps (none without the port). */
    val garminApps: Flow<List<SetupWatchApp>> by lazy { garmin?.apps ?: flowOf(emptyList()) }

    /** The Garmin step's update notice (none without the port). */
    val garminUpdate: Flow<SetupGarminUpdate?> by lazy { garmin?.update ?: flowOf(null) }

    /** Home and setup call this on resume: permissions change in the system's settings. */
    fun refresh() {
        readiness.refresh()
    }

    /**
     * What the person answered with the facts it is read against: home's banner ([card]), the history step at launch
     * ([historyDue]) and setup's own start (resume the walk, or walk the skipped steps) read this one flow.
     */
    val progress: Flow<SetupProgress> by lazy {
        combine(
            setupStore.data,
            combine(sources.stored, sources.running, ::Pair),
            hub.state,
            combine(sharing.state, follower.state, ::Pair),
            combine(
                combine(alertsConfirmedAt, readiness.readiness, ::Pair),
                updateChoice,
                pensAnswered,
                rootGranted,
                combine(garminFact, pumpFact, ::Pair),
            ) { (c, r), u, p, root, (g, pump) ->
                Answers(c, r, u, p, root, g, pump)
            },
        ) {
            record,
            (spec, running),
            glucose,
            (share, follow),
            answers,
            ->
            val (confirmed, checklist, updates, pens, root) = answers
            SetupProgress(
                record,
                SetupFacts(
                    spec = spec,
                    running = running,
                    following = follow.following,
                    ownSensorLive = RestoreGate.ownSensorLive(glucose, clock.now()),
                    hasIdentity = share is OwnerShareState.Sharing || share is OwnerShareState.AnotherAppSharingAsYou,
                    alertsConfirmed = confirmed != null,
                    alertsReady = checklist.setupReady,
                    updates = updates,
                    pens = pens,
                    root = root,
                    garmin = answers.garmin,
                    pump = answers.pump?.user,
                    pumpSystem = answers.pump?.system,
                    pumpHeld = answers.pump?.held == true,
                    pumpAnswered = answers.pump?.answered == true,
                    sets = answers.pump?.sets == true,
                ),
            )
        }
    }

    /** Settings' *Finish setup*: the optional steps still open ([SetupMachine.extrasLeft]); empty hides the row. */
    val extrasLeft: Flow<List<SetupStep>> by lazy {
        progress.map { SetupMachine.extrasLeft(it.record, it.facts) }.distinctUntilChanged()
    }

    /** Settings' *Finish setup*: the walk goes on into the open extras (the app then opens setup). */
    suspend fun continueExtras() = setupStore.update(SetupMachine::continueExtras)

    /** The home "Finish setup" banner ([SetupMachine.card]); null before a source and once nothing is left. */
    val card: Flow<SetupCard?> by lazy { progress.map { SetupMachine.card(it.record, it.facts) }.distinctUntilChanged() }

    private companion object {
        val THRESHOLDS_CONFIRMED_AT = SchemaSettings.text("alerts.thresholdsConfirmedAt", default = "")
    }
}

/** The answers kept elsewhere that setup's facts read (thresholds, checklist, updates, pens, root, Garmin). */
private data class Answers(
    val confirmed: Instant?,
    val checklist: app.mauri.sukrara.core.model.AlertReadiness,
    val updates: UpdateChoice?,
    val pens: Boolean?,
    val root: Boolean,
    val garmin: Boolean?,
    val pump: PumpFact?,
)

/** The pump used ([system]; null = none, or not answered) and whether *My infusion sets* has one ([sets]). */
data class PumpFact(
    val system: PumpSystem?,
    val sets: Boolean,
    val held: Boolean = false,
    val answered: Boolean = false,
    val suggested: PumpSystem? = null,
) {
    val user: Boolean get() = system != null
}

/**
 * *Do you use an insulin pump?*, the same list as Settings › Source › *Choose pump*: the one used ([chosen], schema
 * `source.pump`) and [choose], which stores it with the pump defaults (`GraphSettings.choosePump`; null = *No pump*).
 */
class SetupPump(
    val chosen: Flow<PumpSystem?>,
    /** *My infusion sets* has one. */
    val sets: Flow<Boolean> = flowOf(false),
    /** It isn't on the card: whose it is isn't known, or it only comes with its own glucose. */
    val held: Flow<Boolean> = flowOf(false),
    val answered: Flow<Boolean> = flowOf(false),
    /** Not answered, and this phone says which one it was (an earlier version read it): offered first, never chosen by itself. */
    val suggested: Flow<PumpSystem?> = flowOf(null),
    val choose: suspend (PumpSystem?) -> Unit,
)

/** The setup record and the facts it is read against, at one moment ([SetupModule.progress]). */
data class SetupProgress(
    val record: SetupRecord,
    val facts: SetupFacts,
)
