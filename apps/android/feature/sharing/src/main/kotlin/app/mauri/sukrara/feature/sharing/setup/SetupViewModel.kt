// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.sharing.setup

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.core.model.AlertReadiness
import app.mauri.sukrara.core.model.Link
import app.mauri.sukrara.core.model.NotificationStyle
import app.mauri.sukrara.core.model.OnlineHealth
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.SystemAccessState
import app.mauri.sukrara.core.model.flow.FlowClinic
import app.mauri.sukrara.core.model.pump.PumpSystem
import app.mauri.sukrara.designsystem.platform.NeedsAndroid
import app.mauri.sukrara.designsystem.root.AccessProblem
import app.mauri.sukrara.designsystem.root.AccessRunner
import app.mauri.sukrara.feature.sharing.DirectOffer
import app.mauri.sukrara.feature.sharing.HistoryLoss
import app.mauri.sukrara.feature.sharing.LeaveAnswers
import app.mauri.sukrara.feature.sharing.LeaveFacts
import app.mauri.sukrara.feature.sharing.PumpFact
import app.mauri.sukrara.feature.sharing.SetupGarminUpdate
import app.mauri.sukrara.feature.sharing.SetupModule
import app.mauri.sukrara.feature.sharing.SetupWatchApp
import app.mauri.sukrara.feature.sharing.asked
import app.mauri.sukrara.feature.sharing.ended
import app.mauri.sukrara.feature.sharing.following
import app.mauri.sukrara.protocol.event.Avatar
import app.mauri.sukrara.protocol.event.Profile
import app.mauri.sukrara.protocol.invite.Invite
import app.mauri.sukrara.share.ble.NearbyStatus
import app.mauri.sukrara.share.follower.AskedBeside
import app.mauri.sukrara.share.follower.FollowState
import app.mauri.sukrara.share.follower.InviteLookup
import app.mauri.sukrara.share.follower.JoinResult
import app.mauri.sukrara.share.follower.NearbyOffer
import app.mauri.sukrara.share.follower.NearbySearch
import app.mauri.sukrara.share.owner.OwnerShareState
import app.mauri.sukrara.share.owner.usecase.RestoreIdentity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.security.SecureRandom

/** The restore form's state. The code and password never live here (screen-local, not saved). */
sealed interface RestoreUi {
    data object Idle : RestoreUi

    /** Looking for the backup on the relays (up to ~12 s). */
    data object Busy : RestoreUi

    /** Shown inline under the form; the typed code stays so the person can fix it and retry. */
    data class Failed(val result: RestoreIdentity.Result) : RestoreUi

    data class Restored(val followers: Int) : RestoreUi
}

/** The join step's own state (the link itself stays in the screen, never logged). */
sealed interface JoinUi {
    data object Idle : JoinUi

    /** Looking for the invite on the relays (up to ~25 s), or saving the key after *Follow*. */
    data object Busy : JoinUi

    /**
     * The invite was found: who is inviting (the name and picture in it), waiting for *Follow* or *Cancel*. Nothing
     * was saved or sent yet.
     */
    data class Confirm(val invite: Invite) : JoinUi

    data class Failed(val result: JoinResult) : JoinUi
}

/**
 * A source picked on the source step, waiting for the person's confirmation: [loss] = the history a person change
 * deletes from this phone (its own dialog, with *Export CSV first*); null = nothing to delete (a plain confirmation of
 * what changes, or none the first time).
 */
data class SourceChange(
    val spec: SourceSpec,
    val loss: HistoryLoss?,
    /** Something is stored already (Settings › Source, or Back in setup): say what changes before it does. */
    val replaces: SourceSpec? = null,
    /** A sensor is paired on this phone (its pairing is what stays when another source replaces it). */
    val paired: Boolean = false,
    /** The Sukrara link this change leaves (one person, one link); null = none. */
    val link: LinkChange? = null,
    /** Your MiniMed's row: *MiniMed CareLink* (CareLink alone) rather than *MiniMed Mobile + CareLink*. */
    val careLinkOnly: Boolean = false,
    /**
     * Someone else's glucose from another source: the history on this phone, which stays only if it is the same someone
     * (*Same person?*); null = nothing to ask.
     */
    val whose: HistoryLoss? = null,
    /** *Someone else* was tapped: [loss] shows as for a change of person. */
    val another: Boolean = false,
    /** Another Sukrara while a source reads here: nothing changes, the history included, until the other person allows it. */
    val waits: Boolean = false,
    /** What it was asked about: the answer counts for that alone ([SetupViewModel.chooseSource]). */
    val about: AskedAbout? = null,
)

/**
 * What a question of a source change is about: the person who [shown] here (`SourcePort.shown`), the [source] stored, and the
 * [wearer] whose invite it was asked over (their key; null = no invite yet). A question stays open while the world goes on (a
 * follow is allowed, an account reads someone else), and an answer counts only while all of it is still so (#392).
 */
data class AskedAbout(
    val shown: String,
    val source: String,
    val wearer: String? = null,
)

/**
 * What was said for the next request to follow: of whom ([about]), the link it is ([spec]), and whether the history here is that
 * person's too ([same]).
 */
private data class Said(
    val about: AskedAbout,
    val spec: SourceSpec,
    val same: Boolean,
)

/**
 * The link a picked source leaves (contracts/sources/link.json `pick`): [keep] = *Keep following?* shows first (the link
 * is live), else the leave questions ([facts]) at once (it ended: nothing to keep following).
 */
data class LinkChange(
    val facts: LeaveFacts,
    val keep: Boolean,
)

/** Everything one setup screen shows. [step] null = setup is over: go home. */
data class SetupUi(
    val step: SetupStep?,
    /** Where her alarms ring (the pump step's second question, contracts/alerts/SPEC.md §2 "Alert sources"). */
    val rings: Set<app.mauri.sukrara.alerts.AlertRinger> = emptySet(),
    /** 1-based position and the number of steps in [step]'s part ("Step 3 of 5", "Optional step 1 of 3"); 0 = Ready. */
    val index: Int,
    val count: Int,
    val facts: SetupFacts,
    val record: SetupRecord,
    val readiness: AlertReadiness,
    val alerts: AlertThresholds,
    /** Ready: the optional steps that follow (listed by title). */
    val extras: List<SetupStep> = emptyList(),
    val gate: RestoreGate,
    val share: OwnerShareState,
    val restore: RestoreUi,
    val follow: FollowState = FollowState.NotFollowing,
    val join: JoinUi = JoinUi.Idle,
    /** An invite link opened on this phone: the join step's field starts with it. */
    val invite: String? = null,
    /** *Find phones nearby* while it looks (null = not looking). */
    val nearby: NearbySearch? = null,
    val busy: Boolean,
    /** Shown alone (a Finish-setup step, or setup opened on one step): no walk around it; Back leaves. */
    val single: Boolean,
    /** Back shows the previous step ([SetupMachine.previous]); false = Back leaves setup. */
    val canBack: Boolean,
    /** The steps under this one, the one Back shows last ([SetupViewModel.back]); empty = Back leaves setup. */
    val under: List<SetupStep> = emptyList(),
    /** Back leaves setup, or the page the step was opened as: the back gesture shows what is under it. */
    val backLeaves: Boolean = false,
    /** Opened from Settings on one step (Whose glucose, Where it comes from…): no walk, no step counter. */
    val visit: Boolean = false,
    /** Whose glucose picked on the person step (null = not picked in this visit: what the phone runs on). */
    val person: Person? = null,
    /** The source step's open confirmation (null = none). */
    val sourceChange: SourceChange? = null,
    /**
     * A source picked that switches only once it connects (#267, [SetupMachine.switchesWhenConnected]): its Connect step
     * shows while the stored source keeps running; null = none.
     */
    val connecting: SourceSpec? = null,
    /** The root step and the glucose notification step. */
    val root: RootUi = RootUi(),
    /** The online source's Connect step (docs/44 step 1). */
    val site: SiteUi = SiteUi(),
    /** LibreLinkUp's Connect step (docs/44 step 2). */
    val llu: LluUi = LluUi(),
    /** Dexcom Share's Connect step (docs/56). */
    val dexcom: DexcomUi = DexcomUi(),
    /** MiniMed's *Read MiniMed Mobile* step (docs/51). */
    val miniMed: MiniMedSetup = MiniMedSetup(),
    /** A follow this phone left whose wearer hasn't been told yet (their name, "" = unknown); null = none. */
    val untold: String? = null,
    /** Sukrara monitored here and lost what it read (damaged settings): every step says why setup asks again (#315). */
    val sourceLost: Boolean = false,
    /** The Garmin step's apps: what each gives, its store link (once published), whether a watch has it. */
    val garminApps: List<SetupWatchApp> = emptyList(),
    /** The Garmin step's update notice: a watch app reads another version; null = none. */
    val garminUpdate: SetupGarminUpdate? = null,
    /** Reading your sensor directly vs LibreLinkUp: explained, and asked when LibreLinkUp is picked. */
    val direct: DirectUi = DirectUi(),
    /** The source stored has something to read, so a request to follow waits beside it: its words say that it goes on. */
    val reads: Boolean = true,
    /** The family of the sensor this phone reads (a `SensorProfile` id): its row is the one in use. */
    val sensor: String? = null,
    /** The pump chosen on the way here, stored with the source that goes with it ([SetupViewModel.choosePump]); null = none. */
    val pending: PendingPump? = null,
    /** The name of the person shown, someone else's only; null = not known. */
    val personName: String? = null,
    /** Where the glucose goes on to from this phone (LibreView, Tidepool), for the lists' maps. */
    val clinic: FlowClinic = FlowClinic(),
)

/**
 * A pump waiting for its source: [system] (null = *No pump*); [left] = the pump in use that brings the glucose until the
 * new source connects (null = the glucose never came with one).
 */
data class PendingPump(
    val system: PumpSystem?,
    val left: PumpSystem? = null,
)

/**
 * Reading your sensor directly vs LibreLinkUp (`DirectReadExplainer`): [worth] = it applies to this phone
 * ([DirectOffer.recommended]: the picker's *Compare with LibreLinkUp* and the sensor's connect step explain it),
 * [asking] = *Read your sensor directly?* is open, [libreApp] = the Libre app's package (its icon).
 */
data class DirectUi(
    val worth: Boolean = false,
    val asking: Boolean = false,
    val libreApp: String? = null,
)

private val LLU_YOURS = SourceSpec(Person.Yours, SourceKind.LibreLinkUp)
private val MINIMED_YOURS = SourceSpec(Person.Yours, SourceKind.MiniMed)

/** The root step's and the glucose notification step's state. */
data class RootUi(
    /** Root and the LSPosed module now. */
    val access: SystemAccessState = SystemAccessState(),
    /** *Yes, it's rooted* was tapped (or signs of root answered the question): the check and its card show. */
    val rooted: Boolean = false,
    /** A root / LSPosed action is running; [problem] = why the last one failed. */
    val busy: Boolean = false,
    val problem: AccessProblem? = null,
    /** The glucose notification choice now. */
    val style: NotificationStyle = NotificationStyle.Chip,
)

/**
 * Where setup is, kept as screen state in [saved] (a rotation or a process death resumes exactly there; the record
 * only holds answers, so leaving half-way never loses a step):
 *
 * - opened on one step ([openedOn]: Settings › Sharing's *Set up sharing*, *Bring your history back* at launch, the
 *   join step from an invite link or *Join again*): that step alone until it is answered, then back where it was
 *   opened;
 * - opened from home (or at first launch): the walk resumes at the step left (Back walks to the previous one, and on
 *   its first step leaves); once the walk is over, every skipped step that still matters is shown alone, alerts first
 *   (home's *Finish setup*): done or *Later* → the next one, Back → home, then home.
 */
class SetupViewModel(
    private val m: SetupModule,
    private val openedOn: SetupStep? = null,
    private val saved: SavedStateHandle = SavedStateHandle(),
    /**
     * Opened on the source step to confirm this source at once (the new-sensor flow while someone else's glucose
     * shows: your own sensor is a change of whose glucose, asked with its history first). Once per opening.
     */
    review: SourceSpec? = null,
    /** A pump chosen before this opened (`PumpSystem.id`, `none`): stored with the source picked here, not before. */
    pump: String? = null,
) : ViewModel() {
    /** Walk, Finish or Visit ([Mode]); null until setup opened from home has read what is left. */
    private val mode = saved.getMutableStateFlow(MODE, if (openedOn != null) Mode.Visit.name else null)

    /** Finish / Visit: the step shown alone; null = it was answered and nothing is left (the screen leaves). */
    private val alone = saved.getMutableStateFlow(ALONE, openedOn?.name)

    /** Finish: the steps already shown in this visit (done or *Later* moves on, never back to one). */
    private val visited = saved.getMutableStateFlow(VISITED, "")

    /** Walk: the step Back went to (its answer is kept); null = the first unanswered step. */
    private val shown = saved.getMutableStateFlow<String?>(SHOWN, null)

    private val restore = MutableStateFlow<RestoreUi>(RestoreUi.Idle)
    private val joining = MutableStateFlow<JoinUi>(JoinUi.Idle)
    private val busy = MutableStateFlow(false)

    /** The source step's confirmation; kept while *Export CSV first* is open, so it shows again on the way back. */
    private val sourceChange = MutableStateFlow<SourceChange?>(null)

    /** Whose glucose picked on the person step (screen state: a rotation keeps it); the source step stores it. */
    private val person = saved.getMutableStateFlow<String?>(PERSON, null)

    /** The pump chosen on the pump step (or before setup opened), waiting for its source: `PumpSystem.id`, `none`; null = none. */
    private val pendingPump = saved.getMutableStateFlow<String?>(PUMP, pump)

    /** The source waiting to connect before it replaces the stored one ([SetupUi.connecting]): "person/kind". */
    private val connecting = saved.getMutableStateFlow<String?>(CONNECTING, null)

    /** The source waiting to connect is another someone else's: the history goes when it replaces the stored one. */
    private val leaving = saved.getMutableStateFlow(LEAVING, false)

    /** *Same person* on *Is it the same person?*, kept until the source is stored. */
    private val samePerson = saved.getMutableStateFlow(SAME_PERSON, false)

    /**
     * What was said here ([Said], null = nothing): of the source that waits to connect, or for the next request to follow. One
     * that is sent keeps it ([AskedBeside]).
     */
    private val said = saved.getMutableStateFlow<String?>(SAID, null)

    /** *Follow* on an invite whose person nothing was said of yet: it goes on once *Is it the same person?* is answered. */
    private var followNext: (() -> Unit)? = null

    /** The thresholds being edited on the alert step (null = the stored ones). */
    private val editing = MutableStateFlow<AlertSettings?>(null)

    /** *Yes, it's rooted* on the root step (screen state: a rotation keeps it). */
    private val saidRooted = saved.getMutableStateFlow(ROOTED, false)

    private val runner = AccessRunner(viewModelScope)

    private val rootUi =
        combine(
            m.access,
            saidRooted,
            combine(runner.busy, runner.problem, ::Pair),
            m.notificationStyle,
        ) { access, said, (busy, problem), style ->
            RootUi(access, said || access.rootSeen, busy, problem, style)
        }

    /** The step where [spec] connects: *Follow someone* for another Sukrara, else its Connect step. */
    private fun connectStep(spec: SourceSpec) = if (spec.stream) SetupStep.Join else SetupStep.Sensor

    private val inputs =
        combine(
            m.setupStore.data,
            combine(m.sources.stored, m.sources.running, ::Pair),
            m.hub.state,
            combine(m.sharing.state, m.follower.state, ::Pair),
            combine(
                combine(m.alertSettings.settings, m.alertsConfirmedAt, ::Pair),
                m.updateChoice,
                m.pensAnswered,
                m.rootGranted,
                combine(m.garminFact, m.pumpFact, ::Pair),
            ) { (a, c), u, p, r, (g, pump) -> Answers(a, c != null, u, p, r, g, pump) },
        ) {
            record,
            (spec, running),
            glucose,
            (share, follow),
            answers,
            ->
            Inputs(record, spec, running, glucose, share, follow, answers)
        }

    val ui: StateFlow<SetupUi?> =
        // the checklist is THE live flow (the monitor computes it asynchronously): never a copy taken on resume
        combine(
            inputs,
            m.readiness.readiness,
            combine(mode, alone, shown, connecting, pendingPump, ::Where),
            combine(restore, busy, editing, ::Locals),
            combine(
                joining,
                m.pendingInvite,
                combine(sourceChange, person, ::Pair),
                combine(rootUi, m.untoldLeave, m.sourceLost, m.clinic, ::Beside),
                ::Others,
            ),
        ) { i, readiness, (modeName, aloneName, backTo, waiting, waitingPump), l, (join, invite, pending, beside) ->
            val (root, untold, lost, clinic) = beside
            val (change, picked) = pending
            // opened from home: nothing until the walk-or-finish decision is made (no step flashes, no early "over")
            val mode = modeName?.let(Mode::valueOf) ?: return@combine null
            val now = m.clock.now()
            val facts =
                SetupFacts(
                    spec = i.spec,
                    running = i.running,
                    following = i.follow.following,
                    ownSensorLive = RestoreGate.ownSensorLive(i.glucose, now),
                    hasIdentity = i.share is OwnerShareState.Sharing || i.share is OwnerShareState.AnotherAppSharingAsYou,
                    alertsConfirmed = i.answers.confirmed,
                    updates = i.answers.updates,
                    pens = i.answers.pens,
                    root = i.answers.root && NeedsAndroid.rootWorks,
                    rootWorks = NeedsAndroid.rootWorks,
                    garmin = i.answers.garmin,
                    pump = i.answers.pump?.user,
                    pumpSystem = i.answers.pump?.system,
                    pumpHeld = i.answers.pump?.held == true,
                    pumpAnswered = i.answers.pump?.answered == true,
                    pumpSuggested = i.answers.pump?.suggested,
                    sets = i.answers.pump?.sets == true,
                )
            val waitingFor = waiting?.let(::specOf)?.takeIf { it != i.spec }
            // *Follow someone* belongs to a phone that reads another Sukrara, and to one that asks for it beside its source
            val asks = waitingFor?.stream == true || i.follow.asked != null
            val steps = SetupMachine.steps(facts).let { if (asks && SetupStep.Join !in it) it + SetupStep.Join else it }
            val single = mode != Mode.Walk
            val step =
                if (single) {
                    // *Choose pump* opens from Settings whoever's glucose shows: the walk asks it of your own only
                    val visits = mode == Mode.Visit && facts.pump != null
                    aloneName?.let(SetupStep::valueOf)?.takeIf { it in steps || (it == SetupStep.Pump && visits) }
                } else {
                    backTo?.let(SetupStep::valueOf)?.takeIf { it in steps } ?: SetupMachine.next(i.record, facts)
                }
            // "Step 2 of 5" within its part (the essentials or the optional steps); Ready: none. A step opened from
            // Settings (Whose glucose, Where it comes from…) is no walk: no counter
            val place =
                step?.takeIf { mode != Mode.Visit && it in SetupMachine.steps(facts) }?.let { SetupMachine.place(it, facts) }
            SetupUi(
                step = step,
                rings = i.answers.alerts.rings,
                index = place?.first ?: 0,
                count = place?.second ?: 0,
                facts = facts,
                record = i.record,
                readiness = readiness,
                alerts = AlertThresholds(l.editing ?: i.answers.alerts),
                extras = if (step == SetupStep.Ready) SetupMachine.extrasLeft(i.record, facts) else emptyList(),
                gate = RestoreGate.evaluate(facts.ownSensorLive, (facts.spec ?: facts.running)?.kind),
                share = i.share,
                restore = l.restore,
                follow = i.follow,
                reads = !asks || i.spec == null || m.sourceReads(i.spec),
                join = join,
                invite = invite,
                busy = l.busy,
                single = single,
                canBack = !single && step != null && SetupMachine.previous(step, facts) != null,
                visit = mode == Mode.Visit,
                person = picked?.let(Person::of),
                sourceChange = change.takeIf { step == SetupStep.Source || step == SetupStep.Join },
                connecting = waitingFor,
                personName = i.glucose.name?.takeIf { it.isNotBlank() && i.running?.person == Person.Theirs },
                clinic = clinic,
                pending =
                    waitingPump?.let { p ->
                        PendingPump(
                            PumpSystem.of(p),
                            i.answers.pump
                                ?.system
                                ?.takeIf { it.source != null && it.source == i.spec?.kind },
                        )
                    },
                root = root,
                untold = untold,
                sourceLost = lost,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        if (review != null && saved.get<Boolean>(REVIEWED) != true) {
            saved[REVIEWED] = true
            person.value = review.person.id
            viewModelScope.launch { reviewChosen(review) }
        }
        // opened from home: the walk where it stopped, or (the walk is over) the first skipped step that still matters
        if (mode.value == null) {
            viewModelScope.launch {
                val p = m.progress.first()
                if (SetupMachine.next(p.record, p.facts) != null) {
                    mode.value = Mode.Walk.name
                } else {
                    showAlone(SetupMachine.nextItem(p.record, p.facts, emptySet()))
                    mode.value = Mode.Finish.name
                }
            }
        }
    }

    fun onResume() {
        m.refresh()
        viewModelScope.launch { offerDirect() }
        viewModelScope.launch { sensor.value = m.sensorRead() }
    }

    /**
     * Back: the previous step in the walk (its answer is kept), or [onLeave] (the walk's first step: home's banner
     * resumes it there later). A step shown alone just leaves and stays as it was (a skipped one stays on home's
     * banner); only *Bring your history back* on its own is answered by Back (*Start empty*, written first), or it
     * would come back at every launch.
     */
    fun back(onLeave: () -> Unit) {
        // an invite shown for confirmation: Back is its Cancel (the step stays)
        if (joining.value is JoinUi.Confirm) return cancelInvite()
        // the join step's list is gone: Bluetooth stops looking
        searching.value = null
        val u = ui.value ?: return onLeave()
        val step = u.step ?: return onLeave()
        val to = stepsUnder(u).lastOrNull()
        // a source waiting to connect: Back from its Connect step returns to the picker, nothing changed (#267)
        if (u.connecting != null && step == connectStep(u.connecting)) connecting.value = null
        if (u.single) {
            if (to != null) {
                // *Choose pump* went on to the source: Back there returns to the pumps, nothing changed
                if (to == SetupStep.Pump) pendingPump.value = null
                alone.value = to.name
                return
            }
            if (step != SetupStep.History) return onLeave()
            // leaving clears this view model and its scope: the answer is written before the screen leaves
            viewModelScope.launch {
                try {
                    m.setupStore.update { SetupMachine.skip(it, step) }
                } finally {
                    onLeave()
                }
            }
            return
        }
        shown.value = (to ?: return onLeave()).name
    }

    /** The steps under [u]'s, the one Back shows last; empty = Back leaves setup. */
    private fun stepsUnder(u: SetupUi): List<SetupStep> {
        val step = u.step ?: return emptyList()
        if (u.single) {
            // *Choose pump* and Settings › Source's *Whose glucose* (the pick kept) go on to the source, a source that
            // switches only once connected (#267) to its Connect step
            val first = listOfNotNull(openedOn.takeIf { u.visit && (it == SetupStep.Pump || it == SetupStep.Person) })
            return when {
                step == SetupStep.Source -> first
                u.connecting != null && step == connectStep(u.connecting) -> first + SetupStep.Source
                else -> emptyList()
            }
        }
        if (u.connecting != null && step == connectStep(u.connecting)) return listOf(SetupStep.Source)
        val previous = SetupMachine.previous(step, u.facts) ?: return emptyList()
        // someone else's glucose was just picked (not stored yet): no pump was asked on the way here
        val asked = previous != SetupStep.Pump || u.person != Person.Theirs
        return listOf(if (asked) previous else SetupStep.Person)
    }

    /** [u] with what [back] does there: the steps under it, and whether it leaves setup. */
    fun placed(u: SetupUi): SetupUi =
        stepsUnder(u).let { u.copy(under = it, backLeaves = it.isEmpty() && u.join !is JoinUi.Confirm) }

    fun readinessFix(r: app.mauri.sukrara.core.model.AlertRequirement) = m.readiness.fix(r)

    fun readinessAnswerUnlocked(answer: app.mauri.sukrara.core.model.UnlockedSound) = m.readiness.answerUnlockedSound(answer)

    fun readinessTestUnlocked(): Boolean = m.readiness.testUnlockedSound()

    fun readinessLetThroughDnd(through: Boolean) = m.readiness.letThroughDnd(through)

    fun continueWelcome() = record(SetupMachine::completeWelcome)

    /**
     * A tap on a person card: whose glucose is picked (nothing stored yet) and the next question shows: in the walk the
     * pump for your own, else the source; on its own (Settings › Source's *Whose glucose*) the source.
     */
    fun choosePerson(picked: Person) {
        person.value = picked.id
        if (mode.value == Mode.Walk.name) {
            val asks = picked == Person.Yours && ui.value?.facts?.pump != null
            shown.value = (if (asks) SetupStep.Pump else SetupStep.Source).name
        } else {
            alone.value = SetupStep.Source.name
        }
    }

    /**
     * A tap on a source in the picker ([SetupMachine.pick], #267): the one in use goes on to its own step; [spec] is
     * stored at once the first time or when the source stored has nothing to lose; otherwise its confirmation shows
     * first ([SetupUi.sourceChange]) and nothing changes until the person confirms ([chooseSource]); a failed check
     * leaves the step as it was.
     */
    fun reviewSource(spec: SourceSpec) {
        if (busy.value) return
        // already asked, and no answer yet: that request, with its way out (looking at it says nothing new of whose it is)
        val waiting = (m.follower.state.value as? FollowState.Following)?.takeIf { it.asked?.answer?.open == true }?.beside
        if (spec.stream && waiting != null) {
            said.value = null
            showConnect(askedSource(waiting))
            return
        }
        viewModelScope.launch {
            busy.value = true
            var running = false
            val change =
                try {
                    val replaces = m.sources.stored.first()
                    // whatever it has delivered so far: a source just connected has no reading yet, and dropping it stops the glucose
                    running = replaces != null && m.sourceReads(replaces)
                    SourceChange(
                        spec,
                        m.sources.loss(spec),
                        replaces = replaces,
                        paired = m.sensorPaired(),
                        link = linkChange(spec),
                        careLinkOnly =
                            spec == MINIMED_YOURS && (
                                miniMedPick ?: m.miniMed.state
                                    .first()
                                    .careLinkOnly
                            ),
                        whose = otherSomeone(spec, running),
                        waits =
                            replaces != null && spec.stream && SetupMachine.switchesWhenConnected(spec, replaces, connected(spec), running),
                        about = now(),
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    android.util.Log.w("Sukrara.setup", "source check failed: ${e.javaClass.simpleName}")
                    null
                } finally {
                    busy.value = false
                }
            if (change == null) return@launch
            // LibreLinkUp while a Libre 3 is read here: giving the sensor back is its own page (#272)
            if (spec == LLU_YOURS && change.replaces?.kind == SourceKind.Sensor && m.libre3Read()) {
                moveBack.value = true
                return@launch
            }
            // LibreLinkUp for your own glucose while Sukrara could read the sensor: *Read your sensor directly?* first,
            // nothing changes until a choice (once per visit: *Use LibreLinkUp* isn't asked again)
            if (spec == LLU_YOURS && change.replaces != spec && !keptLlu && offerDirect().recommended) {
                direct.value = direct.value.copy(asking = true)
                return@launch
            }
            connecting.value = null
            val replaces = change.replaces
            when (
                SetupMachine.pick(
                    spec,
                    replaces,
                    deletes = change.link != null || change.loss != null || change.whose != null,
                    running = running,
                )
            ) {
                SourcePick.Same -> {
                    // the source is right already: the pump that asked for it is stored now
                    pendingPump.value?.let { m.pump?.choose(PumpSystem.of(it)) }
                    pendingPump.value = null
                    // your MiniMed's other row: the same source read another way, its step next
                    val row = miniMedPick?.takeIf { spec == MINIMED_YOURS }
                    miniMedPick = null
                    if (row != null && row !=
                        m.miniMed.state
                            .first()
                            .careLinkOnly
                    ) {
                        act {
                            m.miniMed.setCareLinkOnly(row)
                            afterSource(spec, another = true)
                        }
                    } else {
                        afterSource(spec)
                    }
                }

                SourcePick.Store -> {
                    act {
                        // nothing was asked about this one: an answer to a change left half way isn't its answer
                        leaving.value = false
                        samePerson.value = false
                        storeSource(spec)
                    }
                }

                SourcePick.Ask -> {
                    sourceChange.value = change
                }
            }
        }
    }

    /** [spec] chosen somewhere else (a pump, its page): your MiniMed with its app's notification when that is on this phone. */
    private suspend fun reviewChosen(spec: SourceSpec) {
        if (spec == MINIMED_YOURS && m.sources.stored.first() != spec) {
            reviewMiniMed(
                !m.miniMed.state
                    .first()
                    .installed,
            )
        } else {
            reviewSource(spec)
        }
    }

    /**
     * What picking [spec] asks of the Sukrara link this phone runs on (link.json `pick`, [Link.pick]): *Keep following?*
     * while it is live, the leave questions at once when it ended, nothing without one (or for the link again).
     */
    private suspend fun linkChange(spec: SourceSpec): LinkChange? {
        val running = m.sources.running.first()
        val follow = m.follower.state.value
        val linked =
            when {
                running?.stream != true -> Link.Linked.None
                follow.ended -> Link.Linked.Ended
                follow.following -> Link.Linked.Active
                else -> Link.Linked.None
            }
        val ask = Link.pick(linked, spec.kind) ?: return null
        val facts = m.link.facts(spec) ?: return null
        return LinkChange(facts, keep = ask == Link.Ask.KeepFollowing)
    }

    /**
     * Someone else's glucose now, or kept here from a link that was left, and someone else's from [spec]: two people can be
     * someone else, and no account or address says whether it is the same one, so the history asks. (Leaving a Sukrara link has its
     * own questions, and a request to follow asks over its invite, where nothing [reads] any more: [waitsFor].)
     */
    private suspend fun otherSomeone(
        spec: SourceSpec,
        reads: Boolean,
    ): HistoryLoss? {
        val running = m.sources.running.first()
        if ((running?.person ?: m.sources.person()) != Person.Theirs || spec.person != Person.Theirs) return null
        if (running != null && (running.kind == spec.kind || running.stream)) return null
        if (spec.stream && (running == null || !reads)) return null
        return m.sources.held()
    }

    /** *Someone else* on *Same person?*: what goes is said first, as for any change of person. */
    fun anotherSomeone() {
        sourceChange.value =
            sourceChange.value?.let {
                it.copy(spec = if (it.waits) anotherLink(it.spec) else it.spec, another = true, loss = it.whose)
            }
    }

    /** The link to follow when it isn't the person's of [link]: someone else's, or your other phone if that was picked. */
    private fun anotherLink(link: SourceSpec): SourceSpec =
        connecting.value?.let(::specOf)?.takeIf { it.stream && it.person != link.person } ?: SourceSpec.TheirSukrara

    /** *Stop following* on *Keep following?*: the leave questions show in its place. */
    fun stopFollowingFirst() {
        val change = sourceChange.value ?: return
        val link = change.link ?: return
        sourceChange.value = change.copy(link = link.copy(keep = false))
    }

    /**
     * *Stop following* on the leave questions: the link is left with [answers] (settings, history, the wearer told),
     * then the picked source is stored and its own step follows. The key store refusing leaves everything as it was.
     */
    fun leaveAndChoose(answers: LeaveAnswers) {
        val change = sourceChange.value ?: return
        answer(change.spec, change) {
            if (!m.link.leave(answers, change.spec)) return@answer
            storeSource(change.spec)
        }
    }

    /**
     * Reading your sensor directly vs LibreLinkUp ([SetupUi.direct]): whether it is worth explaining (re-read on resume
     * and at each pick) and whether *Read your sensor directly?* is open.
     */
    val direct = MutableStateFlow(DirectUi())

    /** *Use LibreLinkUp* answered in this visit: the pick goes on without asking again. */
    private var keptLlu = false

    private suspend fun offerDirect(): DirectOffer {
        val offer =
            try {
                m.directOffer()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("Sukrara.setup", "direct offer failed: ${e.javaClass.simpleName}")
                DirectOffer()
            }
        direct.value = direct.value.copy(worth = offer.recommended, libreApp = offer.libreApp)
        return offer
    }

    /** *Compare with LibreLinkUp* under the picker: the same question, opened by the person. */
    fun compareDirect() {
        direct.value = direct.value.copy(asking = true)
    }

    /** *Read it directly*: the sensor is picked as if tapped in the list (its own step follows). */
    fun readDirectly() {
        direct.value = direct.value.copy(asking = false)
        reviewSource(SourceSpec(Person.Yours, SourceKind.Sensor))
    }

    /** *Use LibreLinkUp*: the pick goes on as it was (not asked again in this visit). */
    fun keepLlu() {
        keptLlu = true
        direct.value = direct.value.copy(asking = false)
        reviewSource(LLU_YOURS)
    }

    /** The sheet swiped away (or Back): the picker as it was, nothing changed. */
    fun dismissDirect() {
        direct.value = direct.value.copy(asking = false)
    }

    /** *LibreLinkUp* picked while a Libre 3 is read here: the screen opens *Move to the Libre app* (once). */
    val moveBack = MutableStateFlow(false)

    fun moveBackShown() {
        moveBack.value = false
    }

    /**
     * The MiniMed row picked for your glucose (true = *MiniMed CareLink*, CareLink alone), kept from the tap until the
     * source is stored or the change cancelled.
     */
    private var miniMedPick: Boolean?
        get() = saved.get<Boolean>(MINIMED_PICK)
        set(value) {
            saved[MINIMED_PICK] = value
        }

    /** A tap on one of your MiniMed's rows: *MiniMed CareLink* ([careLinkOnly]) or *MiniMed Mobile + CareLink*. */
    fun reviewMiniMed(careLinkOnly: Boolean) {
        if (busy.value) return
        miniMedPick = careLinkOnly
        reviewSource(MINIMED_YOURS)
    }

    /** Cancel on the source confirmation: the source stays as it was and nothing is deleted. */
    fun cancelSource() {
        sourceChange.value = null
        followNext = null
        miniMedPick = null
        // the pump asked for this source: not taken, so it doesn't wait for another one the person picks later
        if (PumpSystem.of(pendingPump.value)?.source != null) pendingPump.value = null
    }

    /**
     * P10: the confirmation's OK (or, when it deletes history, *Delete and continue*): [spec] is stored, or, an online
     * source of the same person not connected yet ([SetupMachine.switchesWhenConnected]), its Connect step shows and it
     * replaces the stored source once it connects ([switchWhenConnected]); another Sukrara while a source reads here shows
     * *Follow someone*, and takes its place once the other person allows it ([beside]). A change of whose glucose, or of how it
     * alerts (the wearer's own alerts ↔ a stream's), resets the alert runtime first; a source change for the same
     * person keeps the episodes.
     */
    fun chooseSource(spec: SourceSpec) {
        val change = sourceChange.value?.takeIf { it.spec == spec }
        answer(spec, change) {
            val follow = followNext
            followNext = null
            val stored = m.sources.stored.first()
            if (follow != null && change != null) {
                // said over an invite: the request goes on, and nothing changes here before it is allowed
                sourceChange.value = null
                keepSaid(Said(change.about ?: now(), spec, same = !change.another))
                if (stored?.stream == false) showConnect(spec)
                follow()
                return@answer
            }
            leaving.value = change?.another == true
            samePerson.value = change?.whose != null && !change.another
            val reads = stored != null && m.sourceReads(stored)
            if (SetupMachine.switchesWhenConnected(spec, stored, connected(spec), reads)) {
                sourceChange.value = null
                val same = !leaving.value && (spec.person == Person.Yours || samePerson.value)
                keepSaid(Said(change?.about ?: now(), spec, same))
                showConnect(spec)
            } else {
                storeSource(spec)
            }
        }
    }

    private fun saidOf(): Said? {
        val (shown, source, wearer, spec, same) = said.value?.split(SAID_SEP)?.takeIf { it.size == 5 } ?: return null
        return Said(AskedAbout(shown, source, wearer.ifEmpty { null }), specOf(spec) ?: return null, same.toBoolean())
    }

    private fun keepSaid(s: Said?) {
        said.value = s?.run { listOf(about.shown, about.source, about.wearer.orEmpty(), idOf(spec), "$same").joinToString(SAID_SEP) }
    }

    /** What an answer given now would be about ([AskedAbout]). */
    private suspend fun now(wearer: String? = null) =
        AskedAbout(
            m.sources.shown(),
            m.sources.stored
                .first()
                ?.let(::idOf)
                .orEmpty(),
            wearer,
        )

    /**
     * THE rule for an answer to a question of a source change (Windows' `StillSo`): it counts only for what was so when it was
     * asked. While the question was open a follow may have been allowed, or someone else come to show here: then nothing of it
     * is done, and what is so by now is asked.
     */
    private fun answer(
        spec: SourceSpec,
        change: SourceChange?,
        block: suspend () -> Unit,
    ) = act {
        val about = change?.about
        if (about == null || about == now(about.wearer)) return@act block()
        sourceChange.value = null
        askAgain(spec)
    }

    /** [spec] asked about anew, or the invite it was asked over, once this step is done. */
    private fun askAgain(spec: SourceSpec) {
        val again = followNext
        followNext = null
        viewModelScope.launch {
            busy.first { !it }
            if (again != null) {
                again()
            } else {
                if (mode.value == Mode.Walk.name) shown.value = SetupStep.Source.name else alone.value = SetupStep.Source.name
                reviewSource(spec)
            }
        }
    }

    /** [spec]'s own step shows while the source stored goes on. */
    private fun showConnect(spec: SourceSpec) {
        connecting.value = idOf(spec)
        val step = connectStep(spec).name
        if (mode.value == Mode.Walk.name) shown.value = step else alone.value = step
    }

    private fun askedSource(beside: AskedBeside) = SourceSpec(Person.of(beside.person) ?: Person.Theirs, SourceKind.Sukrara)

    /** What a request waits beside ([asked], null = nothing: the link is the source at once), or what has to be said [first]. */
    private class Waits(
        val asked: AskedBeside?,
        val first: SourceChange? = null,
    )

    /**
     * THE rule for a request to follow [wearer] (their key), whatever this phone reads (#392): whose the history here is decides,
     * never whose link the source is. It is [wearer]'s when it came through their own link, or when that was said of them (here, or
     * with an earlier request) while the same person showed here as now. Of any other history it is asked, before anything
     * is sent; one that isn't theirs stays until they allow this phone ([AskedBeside]).
     */
    private suspend fun waitsFor(wearer: String): Waits {
        val stored = m.sources.stored.first()
        val person = m.sources.person()
        val shown = m.sources.shown()
        val held = m.sources.held()
        val was = (m.follower.state.value as? FollowState.Following)?.takeIf { it.identity == wearer }
        val answer = saidOf()?.takeIf { it.about.shown == shown && (it.about.wearer == null || it.about.wearer == wearer) }
        val earlier = was?.beside?.takeIf { it.shown == shown }
        val theirs = stored?.stream == true && was != null && was.beside == null
        if (held != null && answer == null && earlier == null && !theirs) {
            val link = SourceSpec(person ?: Person.Theirs, SourceKind.Sukrara)
            return Waits(null, SourceChange(link, loss = null, replaces = stored, whose = held, waits = true, about = now(wearer)))
        }
        val spec =
            answer?.spec
                ?: earlier?.let(::askedSource)
                ?: stored?.takeIf { it.stream }
                ?: connecting.value?.let(::specOf)?.takeIf { it.stream }
                ?: SourceSpec.TheirSukrara
        val same = (person == null || person == spec.person) && (answer?.same ?: earlier?.same ?: (theirs || spec.person == Person.Yours))
        if (same || held == null) {
            // nothing to wait beside: the link is the source, or is now that nothing else reads (link.json `asked`), and nothing goes
            if (stored == null || stored == spec) return Waits(null)
            if (stored.stream || !m.sourceReads(stored)) {
                m.sources.set(spec, same)
                connecting.value = null
                return Waits(null)
            }
        }
        if (stored?.stream == false) connecting.value = idOf(spec)
        return Waits(AskedBeside(spec.person.id, shown, same))
    }

    /**
     * Sends the request [join] makes to [wearer], or asks first whose the history here is ([again] = this once more, answered);
     * null = asked.
     */
    private suspend fun request(
        wearer: String,
        again: () -> Unit,
        join: suspend (AskedBeside?) -> JoinResult,
    ): JoinResult? {
        val waits = waitsFor(wearer)
        if (waits.first != null) {
            followNext = again
            sourceChange.value = waits.first
            return null
        }
        return join(waits.asked).also { if (it == JoinResult.Joined) keepSaid(null) }
    }

    /** *Cancel request* (the other person is told), or closing one that ended: the source in use goes on as it was. */
    fun cancelRequest() =
        act {
            val was = (m.follower.state.value as? FollowState.Following)?.beside
            if (!m.follower.cancelRequest()) return@act
            // the page stays: another link pasted here is asked beside the source too, never in its place
            keepSaid(null)
            val beside =
                m.sources.stored
                    .first()
                    ?.stream == false
            connecting.value = was?.takeIf { beside }?.let { idOf(askedSource(it)) }
        }

    /** [spec]'s account or site is saved and answering already: picking it is connecting it. */
    private suspend fun connected(spec: SourceSpec): Boolean =
        when (spec.kind) {
            SourceKind.LibreLinkUp -> {
                m.llu.connection
                    .first()
                    .let { it.signedIn && it.patient.isNotEmpty() && it.health != OnlineHealth.SignedOut }
            }

            SourceKind.DexcomShare -> {
                m.dexcom.connection
                    .first()
                    .let { it.signedIn && it.health != OnlineHealth.SignedOut }
            }

            SourceKind.Nightscout -> {
                m.site.connection
                    .first()
                    .let { it.saved && it.root.isNotEmpty() && it.health != OnlineHealth.SignedOut }
            }

            // following already (kept behind another source): only a request still to be answered waits, and one that can't be read
            // now may be that
            SourceKind.Sukrara -> {
                m.follower.state.value
                    .let { it is FollowState.Following && it.following && it.asked == null }
            }

            else -> {
                true
            }
        }

    /** The source waiting on its Connect step connected: it replaces the stored one now (#267). */
    private suspend fun switchWhenConnected() {
        val spec = connecting.value?.let(::specOf) ?: return
        connecting.value = null
        // a follow was allowed while its step was open: the link is the source by now, and leaving it is asked first
        if (saidOf().let { it != null && it.about.source != now().source }) return askAgain(spec)
        storeSource(spec)
    }

    private suspend fun storeSource(spec: SourceSpec) {
        sourceChange.value = null
        searching.value = null
        val before = m.sources.running.first()
        val person = before?.person ?: m.sources.person()
        // a request that ended is over once another link is picked: they are told, and an answer heard late changes nothing
        if (spec.stream && m.follower.state.value.asked
                ?.answer
                ?.open == false
        ) {
            m.follower.cancelRequest()
        }
        if (before == null || before.person != spec.person || before.owner != spec.owner ||
            before.stream != spec.stream
        ) {
            m.resetAlerts()
        }
        // your MiniMed: the row picked is stored with it (before, so it never reads the other way first)
        if (spec == MINIMED_YOURS) miniMedPick?.let { m.miniMed.setCareLinkOnly(it) }
        miniMedPick = null
        // another someone else: the one before's history goes now that the new source is there
        val leave = leaving.value && person == spec.person
        leaving.value = false
        if (leave) {
            m.resetAlerts()
            m.sources.leavePerson(spec.kind)
        }
        val same = samePerson.value
        samePerson.value = false
        m.sources.set(spec, same)
        // the link is the source at once: whose the history is was said by picking it, for the first invite that opens here
        keepSaid(if (spec.stream && (same || spec.person == Person.Yours)) Said(now(), spec, same = true) else null)
        this.person.value = null
        // the pump that waited for this source, or the one the source brings; another source picked apart keeps the pump
        val pump = pendingPump.value
        pendingPump.value = null
        if (spec.person == Person.Yours) {
            if (pump != null) {
                m.pump?.choose(PumpSystem.of(pump))
            } else if (spec == MINIMED_YOURS) {
                m.pump?.choose(PumpSystem.MiniMed)
            }
        }
        m.startMonitoring()
        // another person: LibreLinkUp's pick (cleared with the other person's history) is made again by the rule
        val another = before != null && before.person != spec.person
        if (another && spec.kind == SourceKind.LibreLinkUp) recheckLlu()
        afterSource(spec, another)
    }

    /**
     * After the source is stored: in the walk, the next unanswered step follows by itself; on its own (Settings ›
     * Source), a stream not joined yet goes on to the join step, a sensor or app not read yet (or [another] person's
     * now) to the connect step, otherwise the visit is over.
     */
    private suspend fun afterSource(
        spec: SourceSpec,
        another: Boolean = false,
    ) {
        person.value = null
        if (mode.value == Mode.Walk.name) {
            shown.value = null
            return
        }
        val facts = m.progress.first().facts
        // live from the source just chosen: the hub may not have its answer yet, and the last source's reading
        // proves nothing about this one
        val live = RestoreGate.ownSensorLive(m.hub.state.value, m.clock.now(), spec.kind)
        alone.value =
            when {
                spec.stream && !facts.following -> SetupStep.Join.name

                // another person: the source's site or pick was the other person's, so its Connect step confirms it
                !spec.stream && (another || !live) -> SetupStep.Sensor.name

                else -> null
            }
    }

    /** The invite link opened on this phone that was already looked up by itself (not again after a rotation). */
    private var openedLookedUp: String? = null

    /**
     * *Join*: looks up the invite behind [link] (reads only) and shows who is inviting with *Follow* / *Cancel*. An
     * invite link opened on this phone is looked up by itself, once per opening ([opened]).
     */
    fun lookUp(
        link: String,
        opened: Boolean = false,
    ) {
        if (joining.value == JoinUi.Busy || joining.value is JoinUi.Confirm) return
        if (opened) {
            if (link == openedLookedUp) return
            openedLookedUp = link
        }
        joining.value = JoinUi.Busy
        viewModelScope.launch {
            val found =
                try {
                    m.follower.lookUp(link)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    InviteLookup.Failed(JoinResult.Offline)
                }
            // what was said before any invite was open is about the first person whose invite opens, not the next one's
            if (found is InviteLookup.Found) {
                keepSaid(saidOf()?.let { it.copy(about = it.about.copy(wearer = it.about.wearer ?: found.invite.identity.hex)) })
            }
            joining.value =
                when (found) {
                    is InviteLookup.Found -> JoinUi.Confirm(found.invite)
                    is InviteLookup.Failed -> JoinUi.Failed(found.result)
                }
        }
    }

    /** *Follow* on the invite shown: joins as [name] (with a new picture); then monitoring starts, which sends the request. */
    fun join(name: String) {
        val invite = (joining.value as? JoinUi.Confirm)?.invite ?: return
        joining.value = JoinUi.Busy
        viewModelScope.launch {
            val result =
                try {
                    request(invite.identity.hex, again = { join(name) }) { m.follower.join(invite, profileFor(name), it) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    JoinResult.Offline
                }
            if (result == null) {
                // the question shows over the invite
                joining.value = JoinUi.Confirm(invite)
                return@launch
            }
            joining.value = if (result == JoinResult.Joined) JoinUi.Idle else JoinUi.Failed(result)
            if (result == JoinResult.Joined) {
                m.pendingInvite.value = null
                openedLookedUp = null
                // the follow's own link takes over: a second search would spend the shared scan budget
                searching.value = null
            }
        }
    }

    /**
     * *Cancel* (or Back) on the invite shown: nothing was sent. A link opened on this phone leaves the field too (the
     * person may not have wanted it); a pasted one stays.
     */
    fun cancelInvite() {
        if (joining.value !is JoinUi.Confirm) return
        joining.value = JoinUi.Idle
        m.pendingInvite.value = null
        openedLookedUp = null
    }

    private val siteAttempt = MutableStateFlow(SiteUi())

    /** What *Connect* tried, for the answer to whose site it is (in memory only: the token is never kept elsewhere). */
    private var siteTried: Pair<String, String>? = null

    /** The online source's Connect step: the saved site, its health, the last *Connect*. */
    val site: StateFlow<SiteUi> =
        combine(m.site.connection, siteAttempt) { c, a -> a.copy(connection = c) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SiteUi())

    /** *Connect* on the online source's step: one try; the answer shows on the field it is about. */
    fun connectSite(
        address: String,
        credential: String,
    ) = trySite(address, credential, null)

    /**
     * Whose the new site is ([SiteUi.whose]): [same] = the same person's, the history stays; else someone else's: what goes
     * is said first, then the history goes once the site answers. Your own glucose becomes someone else's with it.
     */
    fun answerSite(same: Boolean) {
        val asked = siteAttempt.value.whose ?: return
        val (address, credential) = siteTried ?: return
        if (!same && !asked.deleting) {
            siteAttempt.value = siteAttempt.value.copy(whose = asked.copy(deleting = true))
            return
        }
        siteAttempt.value = siteAttempt.value.copy(whose = null)
        trySite(
            address,
            credential,
            if (same) {
                SiteAnswer.Same
            } else {
                SiteAnswer.Another {
                    m.resetAlerts()
                    if (asked.person == Person.Yours) {
                        m.sources.set(SourceSpec(Person.Theirs, SourceKind.Nightscout))
                    } else {
                        m.sources.leavePerson(SourceKind.Nightscout)
                    }
                }
            },
        )
    }

    /** *Cancel*: the site read stays, nothing changed. */
    fun cancelSiteAnswer() {
        siteTried = null
        siteAttempt.value = SiteUi()
    }

    /** The question a site that answered asks, null = none: only while a site is read here, with a history to lose. */
    private suspend fun whoseSite(r: SiteConnectResult.Whose): SiteWhose? {
        val running =
            m.sources.running
                .first()
                ?.takeIf { it.kind == SourceKind.Nightscout } ?: return null
        val loss = m.sources.held() ?: return null
        return SiteWhose(r.before, r.next, running.person, loss)
    }

    private fun trySite(
        address: String,
        credential: String,
        whose: SiteAnswer?,
    ) {
        if (siteAttempt.value.connecting) return
        siteAttempt.value = SiteUi(connecting = true)
        viewModelScope.launch {
            val r =
                try {
                    val first = m.site.connect(address, credential, whose)
                    val asked = (first as? SiteConnectResult.Whose)?.let { whoseSite(it) }
                    if (asked != null) {
                        siteTried = address to credential
                        siteAttempt.value = SiteUi(whose = asked)
                        return@launch
                    }
                    // nothing to lose, or another source is read until this one connects (it asked when it was picked)
                    if (first is SiteConnectResult.Whose) m.site.connect(address, credential, SiteAnswer.Unasked) else first
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    android.util.Log.w("Sukrara.setup", "site connect failed: ${e.javaClass.simpleName}")
                    SiteConnectResult.Unreachable
                }
            siteTried = null
            siteAttempt.value = SiteUi(connecting = false, result = r)
            // connected: the site replaces the source waiting for it, and monitoring reads it now (the step waits for
            // its first reading)
            if (r == SiteConnectResult.Connected) {
                switchWhenConnected()
                m.startMonitoring()
            }
        }
    }

    /** Typing again clears the last answer. */
    fun clearSiteResult() {
        if (siteAttempt.value.result != null) siteAttempt.value = siteAttempt.value.copy(result = null)
    }

    private val lluAttempt = MutableStateFlow(LluUi())

    /** LibreLinkUp's Connect step: the saved account, whom it reads, its health, the last attempt. */
    val llu: StateFlow<LluUi> =
        combine(m.llu.connection, lluAttempt) { c, a -> a.copy(connection = c) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LluUi())

    /** *Sign in* on LibreLinkUp's step: one try; a refused password is never retried by itself. */
    fun connectLlu(
        email: String,
        password: String,
    ) = lluAttempt { m.llu.connect(email, password) }

    /** *Sign in as …*: THE LibreView account's saved sign-in (your own glucose, the same account). */
    fun connectLluLibreView() = lluAttempt { m.llu.connectWithLibreView() }

    /** *Try again* once the Libre app shares with the account (or the new terms are accepted). */
    fun recheckLlu() = lluAttempt { m.llu.recheck() }

    /** The person picked among several: the source reads them from now. */
    fun chooseLlu(patient: String) {
        viewModelScope.launch {
            m.llu.choose(patient)
            lluAttempt.value = LluUi(result = LluConnectOutcome.Connected)
            switchWhenConnected()
            m.startMonitoring()
        }
    }

    /** *Cancel* on another person a sign-in or *Try again* found: the person read stays. */
    fun keepLluPerson() = m.llu.keepPerson()

    private val dexcomAttempt = MutableStateFlow(DexcomUi())

    /** Dexcom Share's Connect step: the saved account, its health, the last attempt and what it waits for. */
    val dexcom: StateFlow<DexcomUi> =
        combine(m.dexcom.connection, dexcomAttempt) { c, a -> a.copy(connection = c) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DexcomUi())

    /** *Sign in* on Dexcom Share's step: one tap, one try; nothing tries again by itself (retries lock the account). */
    fun connectDexcom(
        country: DexcomCountry,
        name: String,
        password: String,
    ) = dexcomTry { m.dexcom.connect(country, name, password) }

    /** *Try again* while the account has no glucose. */
    fun recheckDexcom() = dexcomTry { m.dexcom.recheck() }

    /** *Use it anyway*: read though it has no glucose yet. */
    fun useDexcomAnyway() = dexcomTry { m.dexcom.useAnyway() }

    /** *Change account* on an account without glucose: it is dropped, the one read stays. */
    fun changeDexcom() {
        if (dexcomAttempt.value.connecting) return
        m.dexcom.discard()
        dexcomAttempt.value = DexcomUi()
    }

    /**
     * Whose the other account is ([DexcomUi.whose]): [same] = the same person's, the history stays; else someone else's:
     * what goes is said first, then the history goes and the account is read. Your own glucose becomes someone else's
     * with it.
     */
    fun answerDexcom(same: Boolean) {
        val asked = dexcomAttempt.value.whose ?: return
        if (!same && !asked.deleting) {
            dexcomAttempt.value = dexcomAttempt.value.copy(whose = asked.copy(deleting = true))
            return
        }
        dexcomAttempt.value = dexcomAttempt.value.copy(whose = null)
        dexcomTry {
            if (!same) {
                m.resetAlerts()
                if (asked.person == Person.Yours) {
                    m.sources.set(SourceSpec(Person.Theirs, SourceKind.DexcomShare))
                } else {
                    m.sources.leavePerson(null)
                }
            }
            m.dexcom.accept(same)
        }
    }

    /** *Cancel*: the account read stays, nothing changed. */
    fun cancelDexcomAnswer() {
        m.dexcom.discard()
        dexcomAttempt.value = DexcomUi()
    }

    /** Typing again clears the last answer. */
    fun clearDexcomResult() {
        if (dexcomAttempt.value.result != null) dexcomAttempt.value = dexcomAttempt.value.copy(result = null)
    }

    /** The question another account asks, null = none: only while Dexcom Share is read here, with a history to lose. */
    private suspend fun whoseDexcom(): DexcomWhose? {
        val running =
            m.sources.running
                .first()
                ?.takeIf { it.kind == SourceKind.DexcomShare } ?: return null
        val loss = m.sources.held() ?: return null
        return DexcomWhose(running.person, loss)
    }

    private fun dexcomTry(call: suspend () -> DexcomConnectOutcome) {
        if (dexcomAttempt.value.connecting) return
        val waited = dexcomAttempt.value.waiting
        dexcomAttempt.value = DexcomUi(connecting = true, waiting = waited)
        viewModelScope.launch {
            val r =
                try {
                    val first = call()
                    val asked = if (first == DexcomConnectOutcome.Whose) whoseDexcom() else null
                    if (asked != null) {
                        dexcomAttempt.value = DexcomUi(waiting = waited, whose = asked)
                        return@launch
                    }
                    // nothing to lose, or another source is read until this one connects (it asked when it was picked)
                    if (first == DexcomConnectOutcome.Whose) m.dexcom.accept(false) else first
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    android.util.Log.w("Sukrara.setup", "dexcom share connect failed: ${e.javaClass.simpleName}")
                    DexcomConnectOutcome.Unreachable
                }
            val connected = r == DexcomConnectOutcome.Connected
            dexcomAttempt.value = DexcomUi(waiting = !connected && (waited || r == DexcomConnectOutcome.NoGlucose), result = r)
            // read from now on: Dexcom Share replaces the source waiting for it, and monitoring reads it now (the step
            // waits for its first reading)
            if (connected) {
                switchWhenConnected()
                m.startMonitoring()
            }
        }
    }

    /** *Read MiniMed Mobile*: MiniMed's notification channel as the step shows it. */
    val miniMed: StateFlow<MiniMedSetup> =
        m.miniMed.state.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MiniMedSetup())

    fun miniMedHold(): AutoCloseable = m.miniMed.hold()

    fun miniMedRefresh() = m.miniMed.refresh()

    fun miniMedCheckAgain() = m.miniMed.checkAgain()

    fun miniMedOpen(screen: MiniMedScreen) = m.miniMed.open(screen)

    fun miniMedAnswerUnit(switch: Boolean) {
        viewModelScope.launch { m.miniMed.answerUnit(switch) }
    }

    fun clearLluResult() {
        if (lluAttempt.value.result != null) lluAttempt.value = lluAttempt.value.copy(result = null)
    }

    private fun lluAttempt(call: suspend () -> LluConnectOutcome) {
        if (lluAttempt.value.connecting) return
        lluAttempt.value = lluAttempt.value.copy(connecting = true, result = null)
        viewModelScope.launch {
            val r =
                try {
                    call()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    android.util.Log.w("Sukrara.setup", "librelinkup connect failed: ${e.javaClass.simpleName}")
                    LluConnectOutcome.Unreachable
                }
            lluAttempt.value = LluUi(connecting = false, result = r)
            // someone to read: LibreLinkUp replaces the source waiting for it, and monitoring reads it now (the step
            // waits for its first reading)
            if (r == LluConnectOutcome.Connected) {
                switchWhenConnected()
                m.startMonitoring()
            }
        }
    }

    /**
     * *Continue* on the history step while your CareLink or your own site brings the 90 days back by itself (#299): the
     * step is done.
     */
    fun historyComing() = record(SetupMachine::completeHistory)

    /** null = not looking; each new number starts a fresh search (after Bluetooth or the permission came back). */
    private val searching = MutableStateFlow<Int?>(null)

    /** *Find phones nearby*: Bluetooth looks only while the join step shows the list. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val nearbySearch: StateFlow<NearbySearch?> =
        searching
            .flatMapLatest { on ->
                if (on !=
                    null
                ) {
                    m.follower.findNearby().onStart { emit(NearbySearch(NearbyStatus.Searching, emptyList())) }
                } else {
                    flowOf(null)
                }
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun findNearby(on: Boolean) {
        searching.value = if (on) (searching.value ?: 0) + 1 else null
        clearJoinError()
    }

    /** Bluetooth turned on / Nearby devices allowed: a running search starts again. */
    fun refreshNearby() {
        searching.value?.let { searching.value = it + 1 }
    }

    /** Asks the wearer whose phone offered *Pair nearby*; the search stops (the follow's own link takes over). */
    fun joinNearby(
        offer: NearbyOffer,
        name: String,
    ) {
        if (joining.value == JoinUi.Busy) return
        viewModelScope.launch {
            joining.value = JoinUi.Busy
            searching.value = null
            val result =
                try {
                    request(offer.pairing.identity.hex, again = { joinNearby(offer, name) }) {
                        m.follower.joinNearby(offer, profileFor(name), it)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    JoinResult.Offline
                }
            if (result == null) {
                joining.value = JoinUi.Idle
                return@launch
            }
            joining.value = if (result == JoinResult.Joined) JoinUi.Idle else JoinUi.Failed(result)
        }
    }

    /** *Same code* uses the wearer's key; *Different code* ends the join and says why (back to the link and the list). */
    fun confirmNearby(same: Boolean) {
        viewModelScope.launch {
            val done = m.follower.confirmNearby(same)
            if (done && !same) joining.value = JoinUi.Failed(JoinResult.CodesDiffered)
        }
    }

    private fun profileFor(name: String) =
        name
            .trim()
            .take(Profile.MAX_NAME)
            .takeIf { it.isNotEmpty() }
            ?.let { Profile(it, Avatar.random(SecureRandom())) }

    fun clearJoinError() {
        if (joining.value is JoinUi.Failed) joining.value = JoinUi.Idle
    }

    fun completeJoin() {
        searching.value = null
        val facts = ui.value?.facts ?: return
        // asked beside the source in use: the request waits by itself from here
        connecting.value = null
        record { SetupMachine.completeJoin(it, facts) }
    }

    fun completePermissions() = record(SetupMachine::completePermissions)

    fun completeSensor() {
        val facts = ui.value?.facts ?: return
        record { SetupMachine.completeSensor(it, facts) }
    }

    fun completeConnect() = record(SetupMachine::completeConnect)

    fun editThreshold(
        kind: AlertKind,
        value: Double,
    ) {
        val field = ThresholdField.entries.firstOrNull { it.kind == kind } ?: return
        val current = ui.value?.alerts ?: return
        editing.value = current.with(field, value).settings
    }

    /** P4: saves exactly what is shown to the store the alert runtime reads, then completes the step. */
    fun confirmAlerts() =
        act {
            val shownAlerts = ui.value?.alerts ?: return@act
            if (!shownAlerts.ordered) return@act
            m.confirmAlerts(shownAlerts)
            editing.value = null
            write(SetupMachine::confirmAlerts)
        }

    /** P10: called after the person confirmed what Start fresh means, with how they appear to followers. */
    fun startFresh(profile: Profile) =
        act {
            val created = m.sharing.startFresh(profile)
            val facts = ui.value?.facts ?: return@act
            write { SetupMachine.completeIdentity(it, facts.copy(hasIdentity = created || facts.hasIdentity)) }
        }

    fun completeIdentity() {
        val facts = ui.value?.facts ?: return
        record { SetupMachine.completeIdentity(it, facts) }
    }

    fun retryConflict() = act { m.sharing.retryConflict() }

    /** Restores only through an open gate, re-checked here (the facts may have changed since the screen drew). */
    fun restore(
        code: String,
        password: String?,
    ) = act {
        val u = ui.first { it != null }!!
        val gate = RestoreGate.evaluate(ownSensorLive = RestoreGate.ownSensorLive(m.hub.state.value, m.clock.now()))
        if (!gate.open) return@act
        restore.value = RestoreUi.Busy
        // an unexpected failure is "nothing changed, try again", never a stuck spinner
        val result =
            try {
                m.sharing.restore(code.trim(), password?.takeIf { it.isNotEmpty() })
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                RestoreIdentity.Result.RelaysUnreachable
            }
        restore.value = if (result is RestoreIdentity.Result.Restored) RestoreUi.Restored(result.followers) else RestoreUi.Failed(result)
        if (result is RestoreIdentity.Result.Restored) write { SetupMachine.completeIdentity(it, u.facts.copy(hasIdentity = true)) }
    }

    fun clearRestoreError() {
        if (restore.value is RestoreUi.Failed) restore.value = RestoreUi.Idle
    }

    /**
     * *Later* / *Skip*: the step goes to *Finish setup*. On the Connect step of a source waiting to connect it drops that
     * source instead (nothing changed): the walk goes on with the source stored, a step opened on its own leaves.
     */
    fun skip(step: SetupStep) {
        if (step == SetupStep.Sensor && connecting.value != null) {
            connecting.value = null
            if (mode.value == Mode.Walk.name) shown.value = null else alone.value = null
            return
        }
        record { SetupMachine.skip(it, step) }
    }

    /** *Set up the rest* on Ready: the walk goes on into the optional steps. */
    fun setUpRest() = record(SetupMachine::continueExtras)

    /** *Read my pens*: pen reading on, the pens step done. */
    fun readPens() =
        act {
            m.pens?.turnOn?.invoke()
            write(SetupMachine::completePens)
        }

    /** The family of the sensor this phone reads, re-read on resume ([SetupUi.sensor]). */
    val sensor = MutableStateFlow<String?>(null)

    /**
     * A tap in the pump list (null = *No pump*). A pump that brings the glucose goes on to its source, which is stored with
     * it. One that doesn't is stored at once, and the glucose stays as it is; but while the pump in use brings the glucose
     * nothing stops yet: the source step asks where it comes from now, and both change together once that connects.
     */
    fun choosePump(system: PumpSystem?) {
        if (busy.value) return
        viewModelScope.launch {
            busy.value = true
            try {
                val stored = m.sources.stored.first()
                val used = m.pump?.chosen?.first()
                val brings = system?.source
                val leaves = stored != null && stored.person == Person.Yours && used?.source == stored.kind && system != used
                if (brings != null || leaves) {
                    pendingPump.value = system?.id ?: PumpSystem.NONE
                } else {
                    pendingPump.value = null
                    m.pump?.choose(system)
                }
                if (mode.value == Mode.Walk.name) {
                    m.setupStore.update(SetupMachine::completePump)
                    shown.value = SetupStep.Source.name
                } else {
                    alone.value = SetupStep.Source.name.takeIf { brings != null || leaves }
                }
                busy.value = false
                if (brings != null) reviewChosen(SourceSpec(Person.Yours, brings))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("Sukrara.setup", "pump failed: ${e.javaClass.simpleName}")
            } finally {
                busy.value = false
            }
        }
    }

    /** A tick on *Where should your alerts ring?* (SPEC §2 "Alert sources"): saved at once, as in Settings. */
    fun setRing(
        r: app.mauri.sukrara.alerts.AlertRinger,
        on: Boolean,
    ) = act { m.saveRing(r, on) }

    /** *Continue* on the infusion sets' step. */
    fun completeSets() = record(SetupMachine::completeSets)

    /** *I don't use a smart pen* (final: a pen tap still asks), or *Continue* once pens are read: the pens step is done. */
    fun completePens() = record(SetupMachine::completePens)

    /** *Yes, it's rooted*, or signs of root on the root step: ask for root now (the root manager's prompt). */
    fun checkRoot() {
        saidRooted.value = true
        runner.run {
            m.systemAccess.checkRoot()
            null
        }
    }

    /** *No* (final), or *Continue* once Sukrara has root. */
    fun completeRoot() = record(SetupMachine::completeRoot)

    fun requestScope() = runner.run { m.systemAccess.requestScope() }

    fun restartSystemUi() = runner.run { m.systemAccess.restartSystemUi() }

    /** A choice on the glucose notification step, stored at once (as on the settings page). */
    fun chooseNotification(style: NotificationStyle) {
        viewModelScope.launch {
            m.setNotificationStyle(style)
            if (style == NotificationStyle.Text && ui.value
                    ?.root
                    ?.access
                    ?.granted == false
            ) {
                checkRoot()
            }
        }
    }

    /** The glucose notification step shows: with root, the status bar text is picked (once; the person may change it). */
    fun notificationShown() {
        if (saved.get<Boolean>(PICKED) == true || ui.value?.facts?.root != true) return
        saved[PICKED] = true
        viewModelScope.launch { m.setNotificationStyle(NotificationStyle.Text) }
    }

    /** *Continue* on the glucose notification step. */
    fun completeNotification() = record(SetupMachine::completeNotification)

    /** The Garmin step's switch: *Send to Sukrara on your watch*, stored at once (the step stays open). */
    fun setGarmin(on: Boolean) {
        viewModelScope.launch { m.garmin?.setOn?.invoke(on) }
    }

    /** *Continue* on the Garmin step: the switch stays as set, the walk goes on. */
    fun completeGarmin() = record(SetupMachine::completeGarmin)

    /** Sukrara's watch apps on the Garmin step. */
    val garminApps: StateFlow<List<SetupWatchApp>> =
        m.garminApps.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            emptyList(),
        )

    /** The Garmin step's update notice. */
    val garminUpdate: StateFlow<SetupGarminUpdate?> =
        m.garminUpdate.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** *Turn on* (or *Keep it on*) on the updates step: the daily check is on, then the walk goes on. */
    fun turnOnUpdates() =
        act {
            m.updates?.turnOn()
            write(SetupMachine::completeUpdates)
        }

    /** *Not now* (or *Turn off*) on the updates step: the check stays off, the suggestion closed, the walk goes on. */
    fun updatesNotNow() =
        act {
            m.updates?.notNow()
            write { SetupMachine.skip(it, SetupStep.Updates) }
        }

    /**
     * *Bring it back*: the history step is done (written first, while this screen still lives), then [open] runs
     * (Import history takes setup's place: there is nothing after this step to come back to).
     */
    fun openHistoryImport(open: () -> Unit) {
        viewModelScope.launch {
            try {
                write(SetupMachine::completeHistory)
            } finally {
                open()
            }
        }
    }

    private fun record(change: (SetupRecord) -> SetupRecord) = act { write(change) }

    /**
     * Writes [change]. A step shown alone is over once [change] answers it ([SetupMachine.answers]): Finish setup
     * moves on to the next skipped step not shown yet, a step opened on its own goes back where it was opened.
     */
    private suspend fun write(change: (SetupRecord) -> SetupRecord) {
        m.setupStore.update(change)
        val step = alone.value?.let(SetupStep::valueOf) ?: return
        if (mode.value == Mode.Walk.name || !SetupMachine.answers(step, change)) return
        if (mode.value == Mode.Finish.name) {
            val p = m.progress.first()
            showAlone(SetupMachine.nextItem(p.record, p.facts, visitedSteps()))
        } else {
            alone.value = null
        }
    }

    /** Finish setup shows [step] alone next (null = nothing left: home). */
    private fun showAlone(step: SetupStep?) {
        if (step != null) visited.value = (visitedSteps() + step).joinToString(",") { it.name }
        alone.value = step?.name
    }

    private fun visitedSteps(): Set<SetupStep> =
        visited.value
            .split(',')
            .filter { it.isNotEmpty() }
            .map(SetupStep::valueOf)
            .toSet()

    private fun act(block: suspend () -> Unit) {
        viewModelScope.launch {
            busy.value = true
            try {
                block()
                // the walk goes on from the first unanswered step (a step reached with Back was just answered); a source
                // waiting to connect keeps its Connect step
                if (mode.value == Mode.Walk.name && connecting.value == null) shown.value = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // the class only (no message: it could carry a code or a value); the screen stays on the step to retry
                android.util.Log.w("Sukrara.setup", "setup action failed: ${e.javaClass.simpleName}")
            } finally {
                busy.value = false
            }
        }
    }

    private data class Inputs(
        val record: SetupRecord,
        val spec: SourceSpec?,
        val running: SourceSpec?,
        val glucose: app.mauri.sukrara.core.model.GlucoseState,
        val share: OwnerShareState,
        val follow: FollowState,
        val answers: Answers,
    )

    /** The answers kept elsewhere: the thresholds, whether they were confirmed, updates, pens, root and Garmin. */
    private data class Answers(
        val alerts: AlertSettings,
        val confirmed: Boolean,
        val updates: UpdateChoice?,
        val pens: Boolean?,
        val root: Boolean,
        val garmin: Boolean?,
        val pump: PumpFact?,
    )

    private data class Others(
        val join: JoinUi,
        val invite: String?,
        val change: Pair<SourceChange?, String?>,
        val beside: Beside,
    )

    /** What every step may show: root, the follow not told yet, damaged settings, the clinic the glucose goes on to. */
    private data class Beside(
        val root: RootUi,
        val untold: String?,
        val lost: Boolean,
        val clinic: FlowClinic,
    )

    /** Where setup is: the mode, the step shown alone, the walk's Back target, the source waiting to connect. */
    private data class Where(
        val mode: String?,
        val alone: String?,
        val shown: String?,
        val connecting: String?,
        val pump: String?,
    )

    private data class Locals(
        val restore: RestoreUi,
        val busy: Boolean,
        val editing: AlertSettings?,
    )

    /** How setup was opened ([SetupViewModel]): walking, Finish setup's skipped steps, or one step on its own. */
    private enum class Mode { Walk, Finish, Visit }

    companion object {
        private const val MODE = "setup.mode"
        private const val ALONE = "setup.alone"
        private const val VISITED = "setup.visited"
        private const val SHOWN = "setup.shown"
        private const val SAID_SEP = "|"
        private const val ROOTED = "setup.rooted"
        private const val PICKED = "setup.rootPicked"
        private const val PERSON = "setup.person"
        private const val REVIEWED = "setup.reviewed"
        private const val CONNECTING = "setup.connecting"
        private const val LEAVING = "setup.leaving"
        private const val SAME_PERSON = "setup.same-person"
        private const val SAID = "setup.said"
        private const val MINIMED_PICK = "setup.miniMedPick"
        private const val PUMP = "setup.pump"

        private fun idOf(spec: SourceSpec) = "${spec.person.id}/${spec.kind.id}"

        private fun specOf(id: String): SourceSpec? =
            id.split('/').takeIf { it.size == 2 }?.let { (p, k) -> SourceSpec.of(Person.of(p), SourceKind.of(k)) }

        fun factory(
            module: SetupModule,
            startAt: SetupStep? = null,
            review: SourceSpec? = null,
            pump: String? = null,
        ) = viewModelFactory { initializer { SetupViewModel(module, startAt, createSavedStateHandle(), review, pump) } }
    }
}
