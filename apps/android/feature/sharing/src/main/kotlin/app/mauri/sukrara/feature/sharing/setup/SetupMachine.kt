// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.sharing.setup

import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.pump.PumpSystem
import kotlinx.serialization.Serializable

/**
 * The first-run setup steps, in their binding order, in two parts (#181): the **essentials** (what must be set before
 * monitoring and alerts can be trusted: whose glucose and where from, the follow, what alerts need, the sensor, the
 * thresholds), then
 * [Ready], then the **extras** (useful, never needed to start: updates, followers, insulin pens, history), which the
 * person walks right away or later from Settings › *Finish setup*. The sensor runs before the identity can be
 * restored (a restore moves the followers to this phone, so it waits until this phone has the sensor).
 */
enum class SetupStep {
    Welcome,

    /**
     * *Whose glucose will Sukrara show?*: yours or someone else's, two illustrated choices (docs/44 "Setup"). Only a
     * pick: [Source] stores both answers together.
     */
    Person,

    /**
     * Her own glucose, in a build with the pump's settings (null [SetupFacts.pump]: no step): *Do you use an insulin
     * pump?*, Settings' own list, *No* first. Asked before the source, because the pump decides how the glucose can arrive:
     * one that brings it is connected right away, another goes on to [Source], which then puts first what goes with it.
     */
    Pump,

    /** *Where does it come from?*: the sources the person can use, grouped by what they feel; stores the answer. */
    Source,

    /** A Sukrara stream only: join with the invite link (not skippable: the stream is the source). */
    Join,
    Permissions,
    Sensor,

    Alerts,

    /**
     * Between the parts: the essentials are behind; what is left is listed, *Set up the rest* walks it now, *Later*
     * leaves it for Settings › *Finish setup* (skipped = later). Not shown when this phone has no extras.
     */
    Ready,

    /**
     * Her own glucose with a pump (any, also one Sukrara can't read), first of the optional ones: *Which infusion sets do
     * you use?*, the same list as Settings › My infusion sets. *Continue* once one is added, *Later* keeps it on *Finish
     * setup*, where it also waits for someone who used a pump before it existed, until a set is added anywhere.
     */
    Sets,

    /**
     * The GitHub version only (null [SetupFacts.updates] = a build without an updater, Google Play: never shown):
     * *Keep Sukrara up to date*, the opt-in for the daily update check (F-Droid's rule: updates that bypass a store are
     * opt-in, declining no harder than accepting). *Turn on* or *Not now*, both final here; Settings › About keeps the
     * switch.
     */
    Updates,

    /**
     * Before [Notification]: *Root*, whether this phone is rooted. Signs of root (LSPosed, a root manager) skip the
     * question. *Yes* asks for root at once (the root manager's prompt), then the one missing step with its fix and
     * *Check again* (the same card as Settings › Glucose notification); granted root completes it and picks the
     * status bar text on the next step. *No* is final; *Later* keeps it on *Finish setup*. Done by itself once Sukrara
     * has root.
     */
    Root,

    /**
     * *Glucose notification* (docs/36 §11): the same choice as Settings › Glucose notification (chip, notification
     * icon, status bar text with root), the status bar text already picked when Sukrara has root. *Continue* keeps the
     * choice; no *Later*: the chip is already an answer, and Settings changes it any time.
     */
    Notification,
    Identity,

    /**
     * Wearer with NFC only (null [SetupFacts.pens]): *Insulin pens*, whether to read smart pens. *Read my pens* turns
     * reading on, *I don't use one* is final (a pen tap still asks), *Later* keeps it on *Finish setup*.
     */
    Pens,

    /**
     * Only while Garmin Connect is on this phone or a watch has one of Sukrara's apps (null [SetupFacts.garmin]: no
     * step), wearer and follower alike: *Your Garmin watch*, *Send to Sukrara on your watch* (on by default, the same
     * switch as Settings › Share with apps › Garmin), each of Sukrara's watch apps in one line with its Connect IQ store
     * link (while published), *Continue* or *Skip*, both final; the Garmin page keeps all of it.
     */
    Garmin,

    /**
     * Wearer only, last: *Bring your history back* (Import history: LibreView, Tidepool or a file). Offered once: done
     * or skipped, it never comes back; Settings › Share with apps › Import history stays. Offered on its own at launch
     * when it is the only step left (`historyDue`: setup finished before it existed, or an update replaced the
     * database).
     */
    History,
    ;

    /** Welcome, Person and Source can't be skipped: the app does nothing useful without a source. Every other step can. */
    val skippable: Boolean get() = this != Welcome && this != Person && this != Source && this != Join

    /** Before [Ready]: monitoring and alerts can't be trusted until these are answered. */
    val essential: Boolean get() = ordinal < Ready.ordinal

    /** After [Ready]: never needed to start. */
    val extra: Boolean get() = ordinal > Ready.ordinal

    /** An extra whose skip is a final answer (*Not now*, *Start empty*): it leaves *Finish setup* like an answer. */
    internal val skipIsFinal: Boolean get() = this == Updates || this == Garmin || this == History
}

/**
 * What the person answered in setup, persisted (typed store `setup`): only answers, never where the screen is (a step
 * opened on its own is screen state, so leaving it half-way can't lose it). The source is NOT here: it lives in its own
 * store (`source`, the hub and the alert runtime read it), so a damaged setup file only shows the skipped steps again
 * and never turns running alerts off.
 */
@Serializable
data class SetupRecord(
    val completed: Set<SetupStep> = emptySet(),
    val skipped: Set<SetupStep> = emptySet(),
)

/** What setup reads from the phone and the other areas, re-read on every resume. */
data class SetupFacts(
    /** Whose glucose and where from, as answered (its own store); null = not answered yet. */
    val spec: SourceSpec?,
    /**
     * What the phone runs on: [spec], else what it is already set up to read (an install updated from before the
     * question): Person and Source are asked once more, preselected with it.
     */
    val running: SourceSpec? = spec,
    /** This phone follows another Sukrara (joined; not declined, used up or removed). */
    val following: Boolean = false,
    /** A live reading this phone got first-hand: its sensor or Juggluco ([RestoreGate.ownSensorLive]). */
    val ownSensorLive: Boolean,
    /** This phone already has a sharing identity (restored or started fresh). */
    val hasIdentity: Boolean,
    /** The alert thresholds were confirmed (here or in Settings › Alerts: `alerts.thresholdsConfirmedAt`). */
    val alertsConfirmed: Boolean = false,
    /** Every item of the alert checklist is met (the Allow-alerts row drops out). */
    val alertsReady: Boolean = false,
    /** The daily update check's answer; null = this build has no updater (Google Play): no updates step. */
    val updates: UpdateChoice? = null,
    /**
     * Insulin pens on this phone: null = it can't read pens (no NFC: no step); true = reading answered (on or off,
     * here, in Settings › Insulin pens or at a pen tap); false = still *Ask at the first pen tap*.
     */
    val pens: Boolean? = null,
    /** Sukrara has root (the root step is then done by itself). */
    val root: Boolean = false,
    /** Root can do something for Sukrara on this Android (from 14 on); false: no root step, there is nothing to ask. */
    val rootWorks: Boolean = true,
    /** She uses an insulin pump (`source.pump`); null = this build doesn't ask (no step). */
    val pump: Boolean? = null,
    /** Which one; null = none, or not answered. */
    val pumpSystem: PumpSystem? = null,
    /** It is chosen and not on the card (whose it is isn't known, or it only comes with its own glucose). */
    val pumpHeld: Boolean = false,
    /** The pump was answered, *No pump* included. */
    val pumpAnswered: Boolean = false,
    /** Not answered: the pump an earlier version read here, offered ticked on *Choose pump*; null = not known. */
    val pumpSuggested: PumpSystem? = null,
    /** *My infusion sets* has one. */
    val sets: Boolean = false,
    /**
     * *Send to Sukrara on your watch* while the Garmin step is offered (Garmin Connect on this phone, or a watch with
     * one of Sukrara's apps); null = neither: no step.
     */
    val garmin: Boolean? = null,
)

/** What a tap in the source picker does ([SetupMachine.pick]). */
enum class SourcePick {
    /** The source in use: its own step (Connect or status), nothing changes. */
    Same,

    /** Stored at once (nothing stored yet, or the source stored has nothing to lose): its own step follows. */
    Store,

    /** The change takes something from the person: its dialog says what first (*Cancel* = the picker as it was). */
    Ask,
}

/** Where the GitHub version's daily update check stands (it is opt-in: off until the person turns it on). */
enum class UpdateChoice {
    /** Off and never answered: setup's step and the suggestion banner offer it. */
    Open,

    /** Turned on (here, the banner or Settings › About). */
    On,

    /** Off on purpose: *Not now* (setup or the banner), or turned off in Settings › About. */
    Off,
}

/**
 * One line of the home "Finish setup" card: a skipped essential step that still matters; tapping reopens [step]
 * (the extras are Settings' *Finish setup*, [SetupMachine.extrasLeft]: home stays about glucose). In the order
 * the card names them and Continue walks them: what alerts need first.
 */
enum class FinishItem(val step: SetupStep) {
    AllowAlerts(SetupStep.Permissions),
    AlertsNotConfirmed(SetupStep.Alerts),
    ConnectSensor(SetupStep.Sensor),
}

/**
 * What home's *Finish setup* banner names; its *Continue* opens setup, which picks the same thing ([SetupMachine.card]).
 */
sealed interface SetupCard {
    /** The walk was left before its end (Back on its first step, or never reached): it resumes at [step]. */
    data class Resume(val step: SetupStep) : SetupCard

    /** The walk is over: the first skipped step that still matters (each is then shown alone, in item order). */
    data class Finish(val item: FinishItem) : SetupCard
}

/**
 * The pure setup rules: the ordered steps, what completes or skips each one, and the "Finish setup" items. No Android,
 * no I/O; [SetupViewModel] persists the records it returns.
 */
object SetupMachine {
    fun steps(facts: SetupFacts): List<SetupStep> {
        val spec = facts.spec ?: facts.running
        val all =
            when {
                // the history of a stream is on the other Sukrara: nothing to import; no pens, no followers of its own
                spec?.stream == true -> {
                    listOf(
                        SetupStep.Welcome,
                        SetupStep.Person,
                        SetupStep.Source,
                        SetupStep.Join,
                        SetupStep.Permissions,
                        SetupStep.Alerts,
                        SetupStep.Ready,
                        SetupStep.Updates,
                        SetupStep.Root,
                        SetupStep.Notification,
                        SetupStep.Garmin,
                    )
                }

                // someone else's glucose from an app on this phone: connect it, nothing shared, uploaded or imported
                spec?.owner == false -> {
                    SetupStep.entries - SetupStep.Join - SetupStep.Identity - SetupStep.Pens - SetupStep.History - SetupStep.Pump -
                        SetupStep.Sets
                }

                else -> {
                    SetupStep.entries - SetupStep.Join
                }
            }.filter {
                (it != SetupStep.Updates || facts.updates != null) &&
                    (it != SetupStep.Root || facts.rootWorks) &&
                    (it != SetupStep.Pens || facts.pens != null) &&
                    (it != SetupStep.Pump || facts.pump != null) &&
                    (it != SetupStep.Sets || facts.pump == true) &&
                    (it != SetupStep.Garmin || facts.garmin != null)
            }
        // nothing optional on this phone: the essentials end setup
        return if (all.none { it.extra }) all - SetupStep.Ready else all
    }

    /** [step]'s 1-based place in its part (the essentials or the extras) and the part's size; null = [SetupStep.Ready]. */
    fun place(
        step: SetupStep,
        facts: SetupFacts,
    ): Pair<Int, Int>? {
        if (step == SetupStep.Ready) return null
        val part = steps(facts).filter { it.essential == step.essential && it != SetupStep.Ready }
        return (part.indexOf(step) + 1).coerceAtLeast(1) to part.size
    }

    /** *Bring it back* opens Import history: the step is done (offered once). */
    fun completeHistory(record: SetupRecord): SetupRecord = record.done(SetupStep.History)

    /**
     * The history step to offer on its own at launch: a wearer's only step left (setup finished before it existed, or
     * an update replaced the database). Never while the walk stopped at an earlier step: home's banner (an essential)
     * or Settings' *Finish setup* (an extra) resumes the walk, which offers it last.
     */
    fun historyDue(
        record: SetupRecord,
        facts: SetupFacts,
    ): Boolean {
        if (facts.spec?.owner != true) return false
        // the infusion sets joined the walk after many finished it: they wait on Finish setup, the history doesn't for them
        val r = if (passed(SetupStep.Sets, record, facts)) record.copy(skipped = record.skipped + SetupStep.Sets) else record
        val next = next(r, facts)
        return next == SetupStep.History || (next == null && extrasLeft(r, facts) - SetupStep.Sets == listOf(SetupStep.History))
    }

    /** The step to show now, or null when setup is over (home). Resumes exactly where the person left. */
    fun next(
        record: SetupRecord,
        facts: SetupFacts,
    ): SetupStep? {
        // *Later* on Ready: the walk ends with the essentials (the extras wait on Settings' Finish setup)
        val walk = steps(facts).filter { SetupStep.Ready !in record.skipped || it.essential }
        return walk.firstOrNull { !done(it, record, facts) && it !in record.skipped }
    }

    /**
     * Settings' *Finish setup*: the extras still open once the essentials' walk is over (or paused at [SetupStep.Ready]):
     * not answered, not done elsewhere and not declined for good (*Not now*, *Start empty*); none before a source.
     */
    fun extrasLeft(
        record: SetupRecord,
        facts: SetupFacts,
    ): List<SetupStep> {
        if (facts.spec == null || next(record, facts)?.essential == true) return emptyList()
        return steps(facts).filter {
            it.extra && !done(it, record, facts) && !(it.skipIsFinal && it in record.skipped) &&
                // (the walk itself stays on the step while its first set is added: *Continue* ends it)
                !(it == SetupStep.Sets && facts.sets)
        }
    }

    /** *Set up the rest* (Ready) or Settings' *Finish setup*: the walk goes on into the extras, those put off included. */
    fun continueExtras(record: SetupRecord): SetupRecord =
        record.copy(
            completed = record.completed + SetupStep.Ready,
            skipped = record.skipped.filterNot { it == SetupStep.Ready || (it.extra && !it.skipIsFinal) }.toSet(),
        )

    /**
     * Home's *Finish setup* banner, or null (no source yet: home says setup is incomplete; or nothing left). Essentials
     * only: a walk left before the essentials' end comes first and resumes where it stopped (never the join step: a
     * stream's home already leads there); the extras are Settings' *Finish setup* ([extrasLeft]). An install updated
     * from before the question runs on what it reads ([SetupFacts.running]): its banner resumes at whose glucose.
     */
    fun card(
        record: SetupRecord,
        facts: SetupFacts,
    ): SetupCard? {
        if (facts.spec == null) return if (facts.running != null) SetupCard.Resume(SetupStep.Person) else null
        val next = next(record, facts)
        if (next != null && next.essential) return if (next == SetupStep.Join) null else SetupCard.Resume(next)
        return finishItems(record, facts).firstOrNull()?.let(SetupCard::Finish)
    }

    /**
     * Whether showing [to] after [from] goes back (setup's steps then slide in from the start, `Motion.sharedAxisX`): an
     * earlier step of the walk (the walk is in [SetupStep] order), as Back shows, or the source's Back to whose glucose
     * from Settings. The steps shown one by one after the walk ([finishing]: home's *Finish setup*) only go forward,
     * whatever their order.
     */
    fun goesBack(
        from: SetupStep,
        to: SetupStep,
        finishing: Boolean,
    ): Boolean = !finishing && to.ordinal < from.ordinal

    /**
     * Back in the walk from [step]: the step before it (its answer is kept), or null = Back leaves setup (home's banner
     * resumes the walk at the step left). The step after the source goes back to the picker (#267: a pick acts on tap,
     * so Back is how a pick is taken back), the picker to whose glucose; whose glucose is never reached from a later
     * step once answered (Settings › Source changes it).
     */
    fun previous(
        step: SetupStep,
        facts: SetupFacts,
    ): SetupStep? {
        val steps = steps(facts)
        val before = steps.getOrNull(steps.indexOf(step) - 1) ?: return null
        val asks = step == SetupStep.Source || step == SetupStep.Pump
        return before.takeIf { asks || facts.spec == null || it != SetupStep.Person }
    }

    /**
     * What a tap on [spec] in the source picker does (#267: a single choice acts on tap; a dialog only when the choice
     * loses something). [replaces] = the source stored now; [deletes] = history a person change deletes or a Sukrara
     * link it leaves (always asked, even on a first pick); [running] = the source stored is set up
     * to read, whatever it has delivered so far (the starter's readiness, `SetupModule.sourceReads`).
     */
    fun pick(
        spec: SourceSpec,
        replaces: SourceSpec?,
        deletes: Boolean,
        running: Boolean,
    ): SourcePick =
        when {
            replaces == spec && !deletes -> SourcePick.Same
            deletes -> SourcePick.Ask
            replaces == null || !running -> SourcePick.Store
            else -> SourcePick.Ask
        }

    /**
     * After the person's OK to change [replaces] for [spec]: whether [spec] waits until it connects before it replaces
     * the source (#267 "Discard": the old one keeps running meanwhile and Back from Connect changes nothing). Only an
     * online source of the same person that isn't [connected] yet (a saved LibreLinkUp or Dexcom account, a saved
     * Nightscout site): a person change deletes the other person's history once confirmed (nothing left to keep
     * running), and Juggluco or another Sukrara are only proven by being read.
     */
    fun switchesWhenConnected(
        spec: SourceSpec,
        replaces: SourceSpec?,
        connected: Boolean,
    ): Boolean =
        replaces != null && replaces != spec && replaces.person == spec.person && !connected &&
            spec.kind.connectsFirst

    /**
     * The Finish-setup walk (home's banner after the walk is over): the next skipped step that still matters, not shown
     * yet in this visit ([shown]), in item order; null = home.
     */
    fun nextItem(
        record: SetupRecord,
        facts: SetupFacts,
        shown: Set<SetupStep>,
    ): SetupStep? = finishItems(record, facts).firstOrNull { it.step !in shown }?.step

    /**
     * Whether [change] (one of this machine's step actions, its facts already captured) answers [step]: completes or
     * skips it. A step shown on its own (a Finish-setup item, Settings' *Set up sharing*) is over once this is true,
     * whatever was recorded for it before.
     */
    fun answers(
        step: SetupStep,
        change: (SetupRecord) -> SetupRecord,
    ): Boolean = change(SetupRecord()).let { step in it.completed || step in it.skipped }

    /** Welcome, Person and Source are done once a source is stored (a damaged setup file never asks for it again). */
    private fun done(
        step: SetupStep,
        record: SetupRecord,
        facts: SetupFacts,
    ): Boolean =
        // joined, and the person moved on from the waiting screen (its code); a follow that ended asks again
        if (step == SetupStep.Join) {
            facts.following && step in record.completed
        } else if (step == SetupStep.Updates) {
            step in record.completed || step in record.skipped || facts.updates != UpdateChoice.Open || passed(step, record, facts)
        } else if (step == SetupStep.Ready) {
            // an install that went past it before it existed
            step in record.completed || passed(step, record, facts)
        } else if (step == SetupStep.Root) {
            step in record.completed || facts.root || passed(step, record, facts)
        } else if (step == SetupStep.Notification || step == SetupStep.Garmin || step == SetupStep.Pump) {
            step in record.completed || passed(step, record, facts)
        } else if (step == SetupStep.Pens) {
            step in record.completed || facts.pens == true
        } else {
            step in record.completed ||
                (facts.spec != null && (step == SetupStep.Welcome || step == SetupStep.Person || step == SetupStep.Source)) ||
                (step == SetupStep.Alerts && facts.alertsConfirmed) ||
                // restored or started fresh elsewhere (Settings › Sharing's Set up)
                (step == SetupStep.Identity && facts.hasIdentity)
        }

    /**
     * The walk already went past [step]: a later step was answered. Only for a step added to the walk after people
     * finished it (*Keep Sukrara up to date*, [SetupStep.Ready], [SetupStep.Root], [SetupStep.Notification], [SetupStep.Garmin]): an install from before it isn't sent back into setup
     * for it.
     */
    private fun passed(
        step: SetupStep,
        record: SetupRecord,
        facts: SetupFacts,
    ): Boolean {
        val steps = steps(facts)
        return steps.drop(steps.indexOf(step) + 1).any { it in record.completed || it in record.skipped }
    }

    fun completeWelcome(record: SetupRecord): SetupRecord = record.done(SetupStep.Welcome)

    /** The answer to *Do you use an insulin pump?*: the step is done (which pump is the setting's). */
    fun completePump(record: SetupRecord): SetupRecord = record.done(SetupStep.Pump)

    /** *Continue* on the infusion sets' step, with one added. */
    fun completeSets(record: SetupRecord): SetupRecord = record.done(SetupStep.Sets)

    /** *Read my pens* (reading turned on) or *I don't use one* (final; a pen tap still asks): the pens step is done. */
    fun completePens(record: SetupRecord): SetupRecord = record.done(SetupStep.Pens)

    /** *Turn on* (or *Keep it on*) on the updates step: the daily check is on, the step done. */
    fun completeUpdates(record: SetupRecord): SetupRecord = record.done(SetupStep.Updates)

    /** *No* on the root step (final), or *Continue* once Sukrara has root. */
    fun completeRoot(record: SetupRecord): SetupRecord = record.done(SetupStep.Root)

    /** *Continue* on the glucose notification step: the choice made there stays. */
    fun completeNotification(record: SetupRecord): SetupRecord = record.done(SetupStep.Notification)

    /** *Continue* on the Garmin step: the switch stays as set there (it is stored as it is turned). */
    fun completeGarmin(record: SetupRecord): SetupRecord = record.done(SetupStep.Garmin)

    /**
     * The source picker's choice for [person] before the person picks one: what this phone runs on when it brings that
     * person's glucose, else the usual one (your sensor; their Sukrara, as following was).
     */
    fun preselected(
        running: SourceSpec?,
        person: Person,
    ): SourceKind =
        running?.kind?.takeIf { running.person == person }
            ?: if (person == Person.Theirs) SourceKind.Sukrara else SourceKind.Sensor

    /** The join step is done once this phone follows someone (the request may still be waiting). */
    fun completeJoin(
        record: SetupRecord,
        facts: SetupFacts,
    ): SetupRecord = if (facts.following) record.done(SetupStep.Join) else record

    /**
     * Whether a request to follow starts with the wearer's answer, as there is nothing here to ask about (#392): no source of this
     * phone's own ([stored]), and no history ([held]) but the one that came through this wearer's own link ([theirs]). Any other
     * waits beside what is here until *Follow* is tapped.
     */
    fun startsWithAnswer(
        stored: SourceSpec?,
        held: Boolean,
        theirs: Boolean,
    ): Boolean = stored?.stream != false && (theirs || !held)

    /** What *Follow* on an allowed request asks about the history here. */
    enum class FollowAsk { Nothing, Whose, Goes }

    /**
     * [held] = there is a history here, of the person [here] (null = not known), and [picked] was said to be whom this follows:
     * someone other than the one here, so only that it goes is left to ask, else whether it is the same person.
     */
    fun followAsks(
        picked: Person,
        here: Person?,
        held: Boolean,
    ): FollowAsk =
        when {
            !held -> FollowAsk.Nothing
            here != null && here != picked -> FollowAsk.Goes
            else -> FollowAsk.Whose
        }

    /** *Follow* was tapped on a request that was allowed beside the source in use: its step is answered. */
    fun followed(record: SetupRecord): SetupRecord = record.done(SetupStep.Join)

    /** The checklist step is done (missing items stay on the home reliability row). */
    fun completePermissions(record: SetupRecord): SetupRecord = record.done(SetupStep.Permissions)

    /** The sensor step completes only with a real live reading this phone got first-hand (its sensor or Juggluco). */
    fun completeSensor(
        record: SetupRecord,
        facts: SetupFacts,
    ): SetupRecord = if (facts.ownSensorLive) record.done(SetupStep.Sensor) else record

    /**
     * An online source's Connect step (Nightscout, LibreLinkUp, Dexcom Share) is answered by *Continue* once it is connected (its
     * *Continue* shows only then: signed in, someone picked): its readings may not come yet (a new sensor warming up,
     * the uploader stopped) and its health says why, there and on home (the owner's test, 2026-11-18: *Continue* did
     * nothing during a Libre 3's warm-up).
     */
    fun completeConnect(record: SetupRecord): SetupRecord = record.done(SetupStep.Sensor)

    /** P4: the only way to complete the alert step is "Confirm thresholds" (the thresholds are saved first). */
    fun confirmAlerts(record: SetupRecord): SetupRecord = record.done(SetupStep.Alerts)

    /** The identity exists (restored, or started fresh after confirming). */
    fun completeIdentity(
        record: SetupRecord,
        facts: SetupFacts,
    ): SetupRecord = if (facts.hasIdentity) record.done(SetupStep.Identity) else record

    /** Skip / "Later": the step goes to the Finish-setup card. Welcome, Person and Source can't be skipped. */
    fun skip(
        record: SetupRecord,
        step: SetupStep,
    ): SetupRecord = if (step.skippable) record.copy(skipped = record.skipped + step) else record

    /**
     * The home card's items: skipped essential steps that still matter. They drop out by themselves once the fact
     * behind them changes (the checklist is complete, a reading arrived, the thresholds were confirmed).
     */
    fun finishItems(
        record: SetupRecord,
        facts: SetupFacts,
    ): List<FinishItem> {
        if (facts.spec == null) return emptyList()
        val steps = steps(facts)
        return FinishItem.entries.filter { item ->
            val step = item.step
            step in steps &&
                step !in record.completed &&
                step in record.skipped &&
                when (item) {
                    FinishItem.ConnectSensor -> !facts.ownSensorLive
                    FinishItem.AlertsNotConfirmed -> !facts.alertsConfirmed
                    FinishItem.AllowAlerts -> !facts.alertsReady
                }
        }
    }

    /**
     * The answer to [step] is forgotten: the walk offers it again. Only for a fact that changed the step's meaning (an
     * update replaced the database: *Bring your history back* again); a step merely opened on its own is screen state.
     */
    fun reopen(
        record: SetupRecord,
        step: SetupStep,
    ): SetupRecord = record.copy(completed = record.completed - step, skipped = record.skipped - step)

    private fun SetupRecord.done(step: SetupStep) = copy(completed = completed + step, skipped = skipped - step)
}
