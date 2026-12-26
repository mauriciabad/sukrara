// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Observation
import SukraraAlerts
import SukraraCore
import SukraraShare

/// What the user did to the alerts (notification action, panel, menu).
enum AlertAction: Equatable {
    case mute(AlertSide, minutes: Int)
    case remindLess(AlertSide)
    case unmute(AlertSide)
    case remindAsUsual(AlertSide)
    case muteAll(until: Date)
    case unmuteAll
    /// A *Mute* reply that isn't a length: nothing changes, the side's notification comes back
    /// silently (macOS removed it when the action was used).
    case reshow(AlertSide)
    /// *Treatment* (any side but no data): Add Treatment opens as an answer to the side's alert (THE kinds' order counts
    /// it as ringing: carbs focused for the alerts carbs answer), and the side's notification comes back silently (macOS
    /// removed it); the entry, once saved, quiets the side like any entry (`muteAfterCarbs` / `muteAfterRapid`).
    case treatment(AlertSide)
}

/// Runs the alert rules on this Mac (`SukraraAlerts`) and shows what they decide through the `Notifier`.
///
/// - Own rules, or (`mirroring`) the wearer's alerts through `AlertMirror` plus this Mac's own no-data rule. This Mac's Mute and
///   Remind Less of a side are kept by whichever shows its alerts (`mirrors`), so what is said of them is what is done (#385).
/// - Every time kept here is by this Mac's clock, as the rules count it: what is dated after now counts as taken now, and a
///   clock set back moves all of it (`moveBack`).
/// - The no-data rule is timed by the engine's `schedule` effect (a wake), never by the next reading, and re-checked on
///   wake from sleep and clock changes (`tick`). No data counts from the last reading or the source's start
///   (`sourceStarted`), whichever is newer: a Mac with nothing set up never rings, a source that is set up but never
///   delivers a reading does, also after a relaunch (#353).
/// - Every change is saved (`AlertStateStoring`), so a relaunch resumes the alerts that were up, silently, and keeps
///   the mutes.
@Observable
final class AlertController {
    /// The alerts' state for the panel and the menu bar (bell, quiet lines, countdowns).
    private(set) var ui: AlertUIState = .idle
    /// When the engine wants its next check (nil = no timer).
    private(set) var nextWake: Date?
    private(set) var mirroring = false
    /// The alert posts macOS refused on their last try (`Show:level UNErrorDomain 1`; the notifier's): the panel's
    /// "An alert couldn't be shown" with *Copy Report*, until an alert of that group is posted.
    var failedSteps: Set<String> = []
    /// `ui` changed (an alert came up or ended, a mute started or ran out): the widgets redraw the card's badge.
    @ObservationIgnored var onUIChange: (() -> Void)?
    /// What the rules heard and what the person answered, once these have rung: for the same rules run beside these for whoever
    /// follows this device, without its Mute and Remind Less (SPEC §2). An iPhone's; nobody follows a Mac.
    @ObservationIgnored var beside: ((Beside) -> Void)?
    enum Beside {
        case heard(AlertInput)
        /// An answer to the alerts of that side, nil = of all.
        case answered(AlertSide?)
        case slept(TimeInterval)
        /// Another source or person: nothing said before is about them.
        case reset
    }
    /// The lines of the alerts' recent history (`AlertNotes`), each once what it is about was shown: an iPhone lists them. Nothing here
    /// asks the listener or its lines anything, so with or without one every alert is the same (`AlertNotesTests`). Those from before
    /// this was set come at once.
    @ObservationIgnored var onNote: ((AlertNote) -> Void)? {
        didSet {
            guard let onNote else { return }
            let waited = unheardNotes
            unheardNotes = []
            waited.forEach(onNote)
        }
    }
    /// A Mac lists none: the newest few are all that wait.
    @ObservationIgnored private var unheardNotes: [AlertNote] = []
    private static let mostUnheard = 50
    @ObservationIgnored private var lines = AlertNotes()
    /// Whether this Mac can add treatments now (following with *Can add treatments*): the notifications then offer *Treatment*
    /// (elsewhere Add Treatment couldn't open; the click already opens the panel).
    @ObservationIgnored var canLog: () -> Bool = { false }
    /// *Treatment* was chosen on the side's alert: Add Treatment answering it (`AppDelegate`).
    @ObservationIgnored var openAddTreatment: ((AlertSide) -> Void)?

    @ObservationIgnored private(set) var engine: AlertEngine
    @ObservationIgnored private var mirror = AlertMirror()
    /// This is the phone of the person whose glucose it is (`AlertContext.wearersOwn`; never a Mac).
    @ObservationIgnored private(set) var wearersOwn: Bool
    @ObservationIgnored private let clock: any TimeSource
    @ObservationIgnored private let store: any AlertStateStoring
    @ObservationIgnored private let notifier: any AlertNotifying
    @ObservationIgnored private let wake: any WakeScheduling
    /// When Mute all ends as last seen (nil = off): its end by itself gets one "Alerts back on" log line.
    @ObservationIgnored private var muteAllSeen: Date?
    /// #128: readings stamped at or before this don't feed the rules (set when monitoring ends, gone when a source starts).
    @ObservationIgnored private var fence: Date?
    /// The source read when Sukrara ended (#353), until the app says what is set up now (`sourceStarted`).
    @ObservationIgnored private var before: SourceBefore?
    /// For how long Sukrara was closed before this run.
    @ObservationIgnored private var closed: TimeInterval = 0
    /// Sukrara ended while it read a source, and nothing has ended that since: a follow whose key can't be read yet still
    /// counts (`AppModel.awaited`).
    @ObservationIgnored private(set) var resumesSource = false
    /// Whose readings no data counts for, across relaunches (`AlertState.source`).
    @ObservationIgnored private var source: String?
    /// The source in use was set up anew then (picked, another person, back in one used before) and hasn't answered since,
    /// also across relaunches: a sensor it kept that had ended by then is an earlier one's (`AppModel.awaitedSensor`).
    @ObservationIgnored private(set) var anew: Date?
    /// The newest reading judged, with the source's own time: the engine's moves back with this Mac's clock (#353, #355).
    @ObservationIgnored private var heard: GlucoseSample?
    /// `heard` as it was when Sukrara ended, for the source that goes on, or what was kept of the one that starts (`knew`).
    @ObservationIgnored private var heardBefore: GlucoseSample?
    /// How long the Mac had slept in all at the last input (nil = not known).
    @ObservationIgnored private var asleep: TimeInterval?
    /// #195 (SPEC §1 "Showing an alert"): the newest reading (what an alert up shows: `asNow`), what each group's notification
    /// says about it (its look when last posted), when each group last rang, and the groups the person dismissed or clicked
    /// away: those stay away until the next ring (an update or a silent show never brings them back).
    @ObservationIgnored private var latest: GlucoseSample?
    /// How many readings have come, and how many had when each group's newest alert was decided: an alert shows what came
    /// since. By their times alone, one from before a clock was changed would pass for newer (#385).
    @ObservationIgnored private var came = 0
    @ObservationIgnored private var decided: [AlertGroup: (id: String, came: Int)] = [:]
    /// The muted notes on screen, each with the end it says and how far from UTC its hour is: it goes with the Mute, and follows
    /// it when the clock moves the end or a journey the hour.
    @ObservationIgnored private var notes: [AlertSide: (until: Date, offset: Int)] = [:]
    /// The age `latest` turns old at (`GraphReading.stale`, nil = 5 min): the shown value ages as the card's (#216).
    @ObservationIgnored private var stale: TimeInterval?
    @ObservationIgnored private var shownLook: [AlertGroup: AlertLiveValue.Look] = [:]
    @ObservationIgnored private var rangAt: [AlertGroup: Date] = [:]
    @ObservationIgnored private(set) var dismissed: Set<AlertGroup> = []
    /// The engine's own next check (the wake is this or a shown value's next freshness step, the earlier).
    @ObservationIgnored private var engineWake: Date?
    /// An update held back by the guard after a ring: when it may be posted (the Mac wakes then).
    @ObservationIgnored private var deferredAt: Date?
    /// The no-data alert that is up doesn't say yet why (`whyChanged`): never right after it rang either, for iOS ends the sound of
    /// a notification that another one replaces.
    @ObservationIgnored private var whyIsNew = false
    /// SPEC §8: the wearer's pump alarms on this follower (`pumpAlarms`), and whether this Mac follows someone now (only
    /// then do they run).
    @ObservationIgnored private var pumpAlerts = PumpAlerts()
    @ObservationIgnored private var pumpFollowing = false
    /// SPEC §10: *Sensor ended* on this Mac, and what its source last said of the sensor's end (nil = nothing now).
    @ObservationIgnored private(set) var sensorEnded = SensorEndedNotice()
    @ObservationIgnored private var sensorEnd: SensorEndNow?
    /// The sensor's life as the source says it, and as last given to the rules: with whether its end is disproved.
    @ObservationIgnored private var window: SensorWindow?
    @ObservationIgnored private var judged: SensorWindow?
    /// When the Mac last woke, for a moment too (macOS wakes by itself): the readings get their time from there.
    @ObservationIgnored private var wokeAt: Int64?
    /// When the newest reading came, the one from before Sukrara opened too.
    @ObservationIgnored private var newest: Date?
    /// SPEC §9: the unexplained-high checklist on her own Mac, and her pump's set (nil = she uses no pump).
    @ObservationIgnored private var highCheck = HighCheck()
    @ObservationIgnored private var pumpSet: PumpSetNow?
    /// Whether `pumpSet` was heard since launch: until then the checklist keeps what it showed instead of reading
    /// "no pump" and taking it away (a relaunch's readings can come before the pump).
    @ObservationIgnored private var pumpSetHeard = false
    /// The glucose this Mac alerts on is someone else's (`AppModel.followsSomeoneElse`): her *Alert sources* and the
    /// unexplained-high checklist are her own glucose's only (SPEC §2 "Alert sources", §9).
    @ObservationIgnored private(set) var followsSomeoneElse = false
    /// Whether her *Alert sources* answer holds at a time (`PumpRings`), now or one to come: while its pump isn't the one in use
    /// or its data stopped, every alert rings as set.
    @ObservationIgnored var ringsHold: (AlertSettings, Date) -> Bool = { _, _ in true }
    /// The iPhone's: what rings if nothing new comes is given to iOS with every input (`RingsAhead`), which rings it whether
    /// Sukrara runs or not. A ring whose time has passed counts as rung with the next input, and is posted then like any
    /// other: the center knows that iOS sounded it.
    @ObservationIgnored var plansAhead = false { didSet { planAhead() } }
    /// The iPhone's: its source has to be asked, and asleep it can't. No data then counts only the time in which it could
    /// (`TimeSource.asleep`) and is never given to iOS ahead (SPEC §1 "A source that must be asked").
    @ObservationIgnored var asksSource = false { didSet { if asksSource != oldValue { planAhead() } } }
    /// The rules at each moment to come, and when (also on the clock that never jumps) they were played forward.
    @ObservationIgnored fileprivate var ahead: [RingsAhead.Step] = []
    /// The plan of the run before, kept until this one makes its own.
    @ObservationIgnored fileprivate var aheadBefore: [AlertState.Ahead]?
    @ObservationIgnored private var aheadFrom: (now: Date, monotonic: TimeInterval?) = (.distantPast, nil)
    /// The time zone the night's hours are read in.
    @ObservationIgnored private let zone: () -> TimeZone

    init(
        settings: AlertSettings, clock: any TimeSource, store: any AlertStateStoring, notifier: any AlertNotifying,
        wake: any WakeScheduling, zone: @escaping () -> TimeZone = { .current }, wearersOwn: Bool = false
    ) {
        self.wearersOwn = wearersOwn
        self.clock = clock
        self.store = store
        self.notifier = notifier
        self.wake = wake
        self.zone = zone
        let left = store.load()
        let saved = left.map { Self.rungMeanwhile($0, now: clock.now) }
        let (engine, effects) = AlertEngine.restore(
            saved?.engine, context: AlertContext(settings: settings, timeZone: zone(), wearersOwn: wearersOwn),
            at: clock.now)
        self.engine = engine
        before = self.engine.takeSource()
        aheadBefore = saved?.ahead?.filter { $0.at > clock.now }
        if let last = saved?.engine.lastNow { closed = max(0, clock.now.timeIntervalSince(last)) }
        resumesSource = before != nil
        source = saved?.source
        anew = saved?.anew
        heard = saved?.heard ?? saved?.engine.recent?.last
        heardBefore = heard
        if let m = saved?.mirror {
            mirror = m
            mirrored = saved?.mirrored ?? [:]
        }
        for f in mirrored.values { note(decided: f) }
        for case .resume(let f) in effects { note(decided: f) }
        for side in AlertSide.allCases {
            if let until = saved?.engine.snoozes[side]?.until ?? saved?.mirror.snoozes[side]?.until {
                notes[side] = noted(until)
            } else {
                // one an earlier run left there: no Mute is known that would take it away
                notifier.removeMuted(side)
            }
        }
        fence = saved?.fence
        dismissed = saved?.dismissed ?? []
        pumpAlerts = PumpAlerts(saved?.pump)
        // what was up was a follow's: it ends only when the follow's state says this Mac no longer follows
        pumpFollowing = !(saved?.pump?.up.isEmpty ?? true)
        sensorEnded = SensorEndedNotice(saved?.sensorEnded)
        highCheck = HighCheck(saved?.highCheck)
        // set back while Sukrara was closed: what is kept beside the engine moves as far as the engine's
        if engine.movedBack > 0 { moveBack(engine.movedBack) }
        mirror.sanitize(at: clock.now)
        // this Mac's own until the app says that it mirrors (`setMirroring`)
        self.engine.takeMutes(from: &mirror)
        // what was up is shown again with the last glucose from before, not with the one it rang for
        latest = self.engine.recent.last
        came = 1
        run(effects)
        // over by now, and the rules say nothing of it: iOS rang on, and by its last ring they had ended it already (#406)
        for g in Self.onScreen(left, now: clock.now) where self.engine.showing(g) == nil && !effects.clears(g) {
            remove(g)
        }
        if let left { noteDown(Self.notedMeanwhile(left, now: clock.now, &lines)) }
        noteDown(lines.of(effects, at: clock.now))
        resumeMirrored()
        engineWake = [engineWake, self.engine.nextCheck(after: clock.now)].compactMap { $0 }.min()
        scheduleWake()
        // what was up shows again without sound (unless dismissed)
        presentPump(pumpAlerts.resume())
        presentSensorEnded(sensorEnded.resume())
        presentHigh(highCheck.resume())
    }

    var settings: AlertSettings { engine.settings }

    /// The settings with the rules in force now, the night's in its hours (SPEC §1 "Night alerts"): what an alert up now repeats by.
    private var rulesNow: AlertSettings { settings.at(clock.now, in: zone()) }
    /// How long the source is silent before no data rings, by the rules in force now (s); never with it turned off.
    var noDataAfter: TimeInterval { rulesNow[.noData].on ? rulesNow[.noData].threshold * 60 : .infinity }

    /// The settings an alert rings with here: her *Alert sources* only on her own glucose; following someone else every
    /// alert rings as the rules decide (SPEC §2 "Alert sources"), and so with an answer that no longer holds (`ringsHold`).
    var ringSettings: AlertSettings { ringSettings(at: clock.now) }

    /// The same for a ring that comes at `t` if nothing new does (`RingsAhead`): by then her pump's data may be old.
    func ringSettings(at t: Date) -> AlertSettings {
        let s = engine.settings
        return followsSomeoneElse || (!s.rings.isEmpty && !ringsHold(s, t)) ? s.ringingAsSet : s
    }

    /// Her *Alert sources* answer may hold for another time than before (the iPhone): what iOS was given rings by that.
    func ringsMoved() { planAhead() }

    /// Whether this is now the phone of the person whose glucose it is.
    func setWearersOwn(_ on: Bool) {
        guard on != wearersOwn else { return }
        wearersOwn = on
        engine.setWearersOwn(on)
        handle(.tick)
    }

    /// Whether the glucose this Mac alerts on is someone else's now: the alerts ring as the rules decide and the
    /// checklist goes (SPEC §2 "Alert sources", §9).
    func setFollowsSomeoneElse(_ on: Bool) {
        guard on != followsSomeoneElse else { return }
        followsSomeoneElse = on
        evaluateHigh()
        planAhead()
    }

    // MARK: inputs

    /// The newest reading the Mac has (also an old one at launch: "no data" is measured from it), old from `stale` (its
    /// `GraphReading.stale`: the source's cadence and delay; nil = 5 min), which only the shown value's look reads.
    /// `answered`: the source said it in this run; false = it may be the one stored from before (a follow's, shown before
    /// the wearer is heard). One this Mac had judged before it opened rings nothing again: only no data counts from it (#353).
    /// `mayCome`: `AlertInput.kept`.
    func reading(_ r: Reading, stale: TimeInterval? = nil, answered: Bool = true, mayCome: Bool = false) {
        // still on its way from a follow or source that ended: it can't arm no data again (#128)
        if let fence, r.t <= fence { return }
        noteClock()
        let said = GlucoseSample(r)
        let again = heard.map { said.at == $0.at && said.mgdl == $0.mgdl } ?? false
        // as the rules count it: one dated after now is taken now (SPEC §1 "The clock"). Handed on again, as a follow does with
        // every change and a source after a relaunch, it is as old as it was
        var sample = said
        if said.at > clock.now { sample.at = again ? latest?.at ?? clock.now : clock.now }
        if latest.map({ sample.at >= $0.at }) ?? true {
            if latest == nil || !again { came += 1 }
            latest = sample
            self.stale = stale
            (notifier as? Notifier)?.stale = stale
        }
        if !answered, let kept = engine.kept, knew(said) {
            newest = max(newest ?? kept.at, kept.at)
            handle(.kept(kept, mayCome: mayCome))
            refreshValues()
            return
        }
        if heard.map({ said.at >= $0.at }) ?? true { heard = said }
        newest = max(newest ?? .distantPast, sample.at)
        endMirrorMutes(sample)
        handle(.reading(sample))
        refreshValues()
    }

    /// `r` is no news to the rules: not newer than the last reading from before Sukrara opened, nor that one corrected. By
    /// the source's own times: this Mac's clock set back since moved the engine's, and the stored one would pass for new.
    private func knew(_ r: GlucoseSample) -> Bool {
        guard let last = heardBefore else { return false }
        return r.at < last.at || (r.at == last.at && r.mgdl == last.mgdl)
    }

    /// While mirroring, a reading (nil = none) ends this Mac's Mute and Remind Less of a side that is back by the margin.
    private func endMirrorMutes(_ r: GlucoseSample?) {
        guard mirroring else { return }
        for side in mirror.reading(r, settings, at: clock.now) {
            notifier.log(AlertLog.back(side))
            noteDown([AlertNote(.back, side.mainKind, at: clock.now)])
            takeNote(side)
        }
    }

    func treatments(_ list: [AlertTreatment]) { handle(.treatments(list)) }
    func sensor(_ window: SensorWindow?) {
        self.window = window
        judge()
    }

    /// The rules get the sensor's life, and that another sensor is on once its readings have shown it
    /// (`SensorEndedNotice.disproves`).
    private func judge() {
        var w = window
        w?.disproved = disproved
        judged = w
        handle(.sensor(w))
    }

    /// Until the source has said something of the sensor's end in this run, the end is the one its life has: what the readings had
    /// shown before Sukrara opened again still holds, so a *No data* that is up doesn't go for a moment (#385).
    private var disproved: Bool {
        let life = window.map {
            SensorEndNow(end: Int64($0.end.timeIntervalSince1970), start: Int64($0.start.timeIntervalSince1970))
        }
        return sensorEnded.disproves(sensorEnd ?? life, latest: newestRead)
    }

    /// The reading source started (following someone, a source set up on this Mac, whether or not it has answered): no
    /// data counts from now until a reading, also with none ever. A source already running keeps its start, across
    /// relaunches too (`AlertEngine.sourceStart(after:)`); `resetMonitoring` forgets it. `who`: the source and whose
    /// readings (nil = not known yet: the account can't be read); what was kept of another one before a relaunch (its
    /// mutes, its last reading) is never this one's.
    ///
    /// `kept`: the newest reading that the app has of this person. Of one that starts only now, or hasn't delivered since it
    /// did, *No data* names it and counts from the start (SPEC §1). False: such a one, so `kept` is no reading of it.
    @discardableResult
    func sourceStarted(_ who: String? = nil, kept: Reading? = nil) -> Bool {
        if let who, let source, source != who { resetMonitoring() }
        source = who ?? source
        // a new source (a join, Juggluco reached): its backfill counts, so no fence (#128)
        fence = nil
        guard engine.context.sourceStart == nil else { return true }
        if before == nil { anew = clock.now }
        let since = engine.sourceStart(after: before, at: clock.now)
        let delivered = before?.delivered ?? false
        var last = before?.last
        if last == nil, !delivered, let kept {
            last = GlucoseSample(kept)
            // told again it is no news (`knew`)
            heardBefore = last
            // one of before this device's clock was set back is as old as the source
            last?.at = min(kept.t, clock.now)
        }
        // the source is asked before no data rings; the time from this run's start on is the source's to answer
        let closed = before == nil ? nil : closed
        before = nil
        handle(.source(since: since, last: last, closed: closed))
        return delivered
    }

    /// The person scanned this iPhone's own sensor again, or another one in its place: a new start of the same person's source
    /// (`AlertInput.sourceAnew`). A Mac never does.
    func sourceStartsAnew() { handle(.sourceAnew) }

    /// The source in use has answered with a reading or a sensor: what it says of its sensor is now's.
    func sourceAnswered() {
        guard anew != nil else { return }
        anew = nil
        save()
    }

    func settings(_ s: AlertSettings) {
        guard s != engine.settings else { return }
        // off: the wearer's alert goes as this Mac's own do
        if !s.on { hideMirrored() }
        handle(.settings(s))
        evaluatePump()
    }

    /// Following a wearer whose alerts this Mac mirrors (settings source "wearer"): only no-data runs here.
    func setMirroring(_ on: Bool) {
        guard on != mirroring else { return }
        mirroring = on
        // the same person's alerts: this Mac's mutes go on, with who shows them
        if on {
            engine.giveMutes(to: &mirror)
        } else {
            engine.takeMutes(from: &mirror)
            hideMirrored()
            mirror.forgetWearer()
            mirrored = [:]
        }
        handle(.scope(on ? .noDataOnly : .all))
    }

    /// The wearer's alerts that were up when Sukrara ended are shown again without sound, as this Mac's own: their glucose follows
    /// the readings, and turns late and old when none come (#385). One whose glucose is too old to alert goes: what came of it
    /// nobody knows here, and it is there again with the first glucose that says it lasts. So does one that is over by the last (#395). One
    /// said to be up without its firing isn't: what is on screen in its group is this Mac's own.
    private func resumeMirrored() {
        for g in AlertGroup.allCases where mirror.isShowing(g) && mirrored[g] == nil { mirror.hide(g) }
        let gone = mirror.endOver(latest, rulesNow, at: clock.now) + mirror.dropOld(latest, at: clock.now)
        for g in gone { remove(g) }
        for g in AlertGroup.allCases where mirror.isShowing(g) {
            guard let f = mirrored[g] else { continue }
            present(f, sound: false, category: category(f.kind), escalated: mirror.isEscalated(g))
        }
    }

    /// What this Mac shows of the wearer's alerts goes.
    private func hideMirrored() {
        for g in AlertGroup.allCases where mirror.isShowing(g) { remove(g) }
        mirror.forgetShown()
    }

    // MARK: the unexplained-high checklist (SPEC §9)

    /// Her pump's set (nil = she uses no pump): `AppDelegate` from *I use an insulin pump*, the pump and the set log.
    func setPumpSet(_ p: PumpSetNow?) {
        guard p != pumpSet || !pumpSetHeard else { return }
        pumpSet = p
        pumpSetHeard = true
        evaluateHigh()
    }

    /// She dismissed or clicked it away: it stays away for the rest of the high.
    func highCheckSeen() {
        highCheck.seen()
        save()
    }

    /// On this Mac's own rules and her own glucose only (a Mac that follows someone else, mirroring or not, never asks
    /// them about "your bolus, your set": SPEC §9): her boluses, its Mute all.
    private func evaluateHigh() {
        guard pumpSetHeard else { return }
        let boluses = engine.doses.filter { $0.kind == .rapidInsulin }.map(\.at)
        let effects = highCheck.evaluate(
            ringSettings, pump: mirroring || followsSomeoneElse ? nil : pumpSet, boluses: boluses,
            muteAllUntil: engine.muteAllEnd(at: clock.now),
            now: clock.now, zone: zone())
        presentHigh(effects)
        if !effects.isEmpty { save() }
    }

    private func presentHigh(_ effects: [HighCheckEffect]) {
        for e in effects {
            switch e {
            case .ask(let quiet): notifier.postHighCheck(sound: !quiet)
            case .resume: notifier.postHighCheck(sound: false)
            case .clear: notifier.clearHighCheck()
            }
        }
    }

    // MARK: *Sensor ended* (SPEC §10)

    /// What the source says now of its sensor's end (nil = nothing, which changes nothing): `AppModel`, with every change
    /// of the sensor, the source or the wearer's status.
    func sensorEnd(_ now: SensorEndNow?) {
        var now = now
        if let wokeAt, let start = now?.sourceStart { now?.sourceStart = max(start, wokeAt) }
        guard now != sensorEnd else { return }
        catchUp()
        sensorEnd = now
        evaluateSensorEnded()
        planAhead()
    }

    /// The person dismissed or clicked it away: it stays away until it rings again.
    func sensorEndedSeen() {
        catchUp()
        sensorEnded.seen()
        save()
    }

    /// Until when it is held without sound: no data is off now, by the night rule or by the day's alone (0 = it isn't).
    private var noDataOffUntil: Int64 { settings.noDataOffUntil(clock.now, in: zone()) }

    /// With every input (a reading, Mute all, the settings, the timer) and every word of the source.
    private func evaluateSensorEnded() {
        let was = sensorEnded.state
        let on = settings.on && settings.sensorEnded
        presentSensorEnded(
            sensorEnded.evaluate(
                sensorEnd, latest: newestRead, on: on, muteAllUntil: pumpMuteAll,
                now: Int64(clock.now.timeIntervalSince1970), quietUntil: noDataOffUntil))
        if sensorEnd != nil || was != nil { scheduleWake() }
        if sensorEnded.state != was { save() }
        if let judged, judged.disproved != disproved { judge() }
    }

    /// Also the last one from before Sukrara opened (`AlertEngine.kept`): this Mac has read that sensor.
    private var newestRead: Int64? {
        [newest, engine.kept?.at].compactMap { $0 }.max().map { Int64($0.timeIntervalSince1970) }
    }

    private func presentSensorEnded(_ effect: SensorEndedNotice.Effect?) {
        switch effect {
        case .ring: notifier.postSensorEnded(sure: sensorEnded.state?.sure ?? true, sound: true)
        case .show: notifier.postSensorEnded(sure: sensorEnded.state?.sure ?? true, sound: false)
        case .clear: notifier.clearSensorEnded()
        case nil: break
        }
    }

    // MARK: the wearer's pump alarms (SPEC §8)

    /// Whether this Mac follows a Sukrara now: only then do the wearer's pump alarms ring here. Stopping (or another
    /// person, `resetMonitoring`) takes every one away.
    func setPumpFollowing(_ on: Bool) {
        guard on != pumpFollowing else { return }
        pumpFollowing = on
        if !on { presentPump(pumpAlerts.clearAll()) }
        save()
    }

    /// The wearer's newest pump event as alarms open now (`.noPump`: the wearer has no pump any more).
    func pumpAlarms(_ now: PumpAlarmsNow) {
        guard pumpFollowing else { return }
        pumpAlerts.feed(now)
        evaluatePump()
    }

    /// The person dismissed or clicked away the pump alarm of `kind`: it stays away until its next ring.
    func pumpSeen(_ kind: PumpAlertKind) {
        pumpAlerts.seen(kind)
        save()
    }

    /// The kinds this Mac sounds now (none while its alerts are off), with its Mute all.
    private func evaluatePump() {
        guard pumpFollowing else { return }
        let now = Int64(clock.now.timeIntervalSince1970)
        let kinds = settings.on ? settings.pump : []
        presentPump(pumpAlerts.evaluate(kinds: kinds, muteAllUntil: pumpMuteAll, now: now))
        scheduleWake()
        save()
    }

    /// This Mac's Mute all end as epoch s (0 = off; `Int64.max` = until turned off), the rules' or the mirror's.
    private var pumpMuteAll: Int64 {
        let end = [engine.muteAllEnd(at: clock.now), mirror.muteAllEnd(at: clock.now)].compactMap { $0 }.max()
        guard let end else { return 0 }
        return end >= muteAllForever ? Int64.max : Int64(end.timeIntervalSince1970)
    }

    private func presentPump(_ effects: [PumpAlertEffect]) {
        for e in effects {
            switch e {
            case .ring(let k, let cause): notifier.postPump(k, cause: cause, sound: true)
            case .show(let k, let cause): notifier.postPump(k, cause: cause, sound: false)
            case .clear(let k): notifier.clearPump(k)
            }
        }
    }

    /// An alert event of the wearer's phone (PROTOCOL-v2 "Alerts"). No data is always this Mac's own.
    func wearerAlert(_ p: AlertPayload) {
        // with alerts off here it is heard all the same, so that what is still so when they are turned on again rings
        guard mirroring, let kind = AlertKind(rawValue: p.kind), kind != .noData else { return }
        noteClock()
        defer { lookAtMirror() }
        let now = clock.now
        let on = settings.on
        if p.fires || p.shows {
            let firing = AlertFiring(
                id: p.id, kind: kind, at: Date(timeIntervalSince1970: TimeInterval(p.at)),
                reading: p.sgv.map { sgv in
                    GlucoseSample(
                        at: min(Date(timeIntervalSince1970: TimeInterval(p.t ?? p.at)), now), mgdl: Double(sgv),
                        rate: p.rate)
                },
                threshold: p.threshold ?? settings[kind].threshold, n: p.count, treated: p.treatments)
            mirrored[kind.group] = firing
            note(decided: firing)
            // #39: the wearer's very low nobody answered there, when this Mac takes escalations
            let escalated = p.esc != nil && settings.escalation.follow
            // this Mac's Mutes are by its own clock, not by the wearer's (#385)
            if p.shows {
                // #195: the wearer's alert on screen again without sound (back out of range, a milder kind)
                if mirror.show(firing, at: now, last: latest, on: on) {
                    present(firing, sound: false, category: category(kind))
                }
            } else if mirror.fire(firing, at: now, last: latest, on: on, escalated: escalated) {
                if escalated { notifier.log(AlertLog.escalated(kind)) }
                present(
                    firing, sound: true, category: category(kind),
                    escalated: escalated || mirror.isEscalated(kind.group))
                noteDown([lines.fired(firing, at: now, isTheirs: true, escalated: escalated)])
            }
        } else if p.answered {
            // answered on the wearer's phone: shown again plain, without sound
            if let id = mirror.answered(kind), let f = mirrored[kind.group], f.id == id {
                notifier.log(AlertLog.answered(kind))
                present(f, sound: false, category: category(kind))
                noteDown([AlertNote(.answered, kind, at: now, isTheirs: true)])
            }
        } else if mirror.clear(kind, id: p.id) {
            remove(kind.group)
            noteDown([lines.theirsEnded(kind, at: now)])
        }
        // it turns late and old by itself (`AlertLiveValue`)
        scheduleWake()
        save()
    }

    /// The wearer's newest firing per group, shown here or not (Unmute / Remind as usual shows it again).
    @ObservationIgnored private var mirrored: [AlertGroup: AlertFiring] = [:]

    /// Whether this Mac's Mute and Remind Less of `side` are the mirror's: what they quiet is the wearer's alert. No data is
    /// always this Mac's own.
    private func mirrors(_ side: AlertSide) -> Bool { mirroring && side != .noData }

    /// This Mac's Mute and Remind Less, by whoever keeps each side's (`mirrors`).
    private func muteEnd(_ side: AlertSide) -> Date? {
        (mirrors(side) ? mirror.snoozes : engine.snoozes).muteEnd(side, at: clock.now)
    }
    private func isRelaxed(_ side: AlertSide) -> Bool {
        (mirrors(side) ? mirror.snoozes : engine.snoozes).relaxMin(side) > 0
    }

    /// A user action from a notification, the panel or the menu.
    func perform(_ action: AlertAction) {
        let now = clock.now
        noteClock()
        if let line = Self.logLine(action, settings: settings, now: now) { notifier.log(line) }
        noteDown([Self.line(action, now: now)])
        switch action {
        case .mute(let side, let minutes):
            let until = now.addingTimeInterval(TimeInterval(minutes * 60))
            notes[side] = noted(until)
            let group = side.mainKind.group
            if mirrors(side) {
                if mirror.mute(side, until: until) { remove(group) }
                handle(.tick)
            } else {
                // the answer opened Sukrara, and the follow isn't back yet: the wearer's alert shown again goes all the same
                if mirror.isShowing(group), mirrored[group]?.kind.side == side {
                    remove(group)
                    mirror.hide(group)
                }
                handle(.mute(side, minutes: minutes))
            }
            postNote(side, until: until)
        case .remindLess(let side):
            if mirrors(side) {
                mirror.remindLess(side, relaxMin: settings.notificationActions.relaxMin)
                handle(.tick)
            } else {
                handle(.remindLess(side))
            }
            reshow(side)
        case .unmute(let side):
            takeNote(side)
            if mirrors(side) {
                mirror.unmute(side, at: now)
                handle(.tick)
            } else {
                handle(.unmute(side))
            }
        case .remindAsUsual(let side):
            var rang = false
            if mirrors(side) {
                mirror.remindAsUsual(side)
                rang = lookAtMirror().contains(side)
                handle(.tick)
            } else {
                rang = handle(.remindAsUsual(side)).contains {
                    if case .fire(let f) = $0 { f.kind.side == side } else { false }
                }
            }
            if !rang { reshow(side) }
        case .muteAll(let until):
            for g in mirror.muteAll(until: until) { remove(g) }
            handle(.muteAll(until: until))
            evaluatePump()
        case .unmuteAll:
            mirror.unmuteAll()
            handle(.unmuteAll)
            // a pump alarm Mute all held rings now (SPEC §8)
            evaluatePump()
        case .reshow(let side):
            reshow(side)
        case .treatment(let side):
            reshow(side)
            openAddTreatment?(side)
        }
    }

    /// The event log's line for `action` (`AlertLog`); nil for one that changes nothing (`reshow`).
    static func logLine(_ action: AlertAction, settings: AlertSettings, now: Date) -> String? {
        switch action {
        case .mute(let side, let minutes): AlertLog.muted(side, minutes: minutes)
        case .unmute(let side): AlertLog.unmuted(side)
        case .remindLess(let side):
            AlertLog.remindLess(side, intervalMin: settings.notificationActions.relaxMin)
        case .remindAsUsual(let side): AlertLog.remindAsUsual(side)
        case .muteAll(let until): AlertLog.allMuted(until: until, now: now)
        case .unmuteAll: AlertLog.allUnmuted
        case .reshow, .treatment: nil
        }
    }

    /// The same for the recent history.
    private static func line(_ action: AlertAction, now: Date) -> AlertNote? {
        switch action {
        case .mute(let side, let minutes): AlertNote(.muted, side.mainKind, at: now, minutes: minutes)
        case .unmute(let side): AlertNote(.unmuted, side.mainKind, at: now)
        case .remindLess(let side): AlertNote(.remindLess, side.mainKind, at: now)
        case .remindAsUsual(let side): AlertNote(.remindAsUsual, side.mainKind, at: now)
        case .muteAll(let until):
            AlertNote(
                .allMuted, at: now,
                minutes: until >= muteAllForever ? nil : Int((until.timeIntervalSince(now) / 60).rounded(.up)))
        case .unmuteAll: AlertNote(.allUnmuted, at: now)
        case .reshow, .treatment: nil
        }
    }

    /// For the recent history, after what it is about was shown: no alert waits for a list.
    private func noteDown(_ new: [AlertNote?]) {
        let new = new.compactMap(\.self)
        if let onNote {
            new.forEach(onNote)
        } else {
            unheardNotes = (unheardNotes + new).suffix(Self.mostUnheard)
        }
    }

    /// What iOS rang by its plan while Sukrara was closed (`rungMeanwhile`), each at its own time. Of the steps only the rules'
    /// state is kept: a firing that wasn't up before rang then.
    private static func notedMeanwhile(_ left: AlertState, now: Date, _ lines: inout AlertNotes) -> [AlertNote] {
        func up(_ engine: AlertEngine.Snapshot) -> [AlertFiring] { engine.episodes.compactMap(\.shown) }
        var known = Set(up(left.engine).map(\.id))
        for f in up(left.engine) { lines.isUp(f.kind) }
        for f in left.mirrored.values where left.mirror.isShowing(f.kind.group) { lines.isUp(f.kind) }
        var notes: [AlertNote] = []
        // told once: the state is kept with the end still in it
        if let end = left.engine.muteAllUntil, end < muteAllForever, end <= now,
            end > left.engine.lastNow ?? .distantPast
        {
            notes.append(AlertNote(.allBack, at: end))
        }
        for step in left.ahead ?? [] where step.at <= now {
            for f in up(step.engine) where known.insert(f.id).inserted {
                if let note = lines.fired(f, at: step.at) { notes.append(note) }
            }
        }
        return notes
    }

    /// Shows `side`'s notification again without sound, as it is now (SPEC §2: macOS removes a notification once one
    /// of its actions is used): the alert still up, in its current category (after *Remind Less* with *Remind as
    /// Usual*), this Mac's own or the wearer's; with no alert up, the muted note while the side is muted.
    private func reshow(_ side: AlertSide) {
        let group = side.mainKind.group
        dismissed.remove(group)  // the person acted on it: it is on screen
        if let f = engine.showing(group), f.kind.side == side {
            present(f, sound: false, category: category(f.kind))
        } else if mirror.isShowing(group), let f = mirrored[group], f.kind.side == side {
            present(f, sound: false, category: category(f.kind))
        } else if let until = muteEnd(side) {
            postNote(side, until: until)
        }
    }

    /// The muted note of `side`: it says until when.
    private func postNote(_ side: AlertSide, until: Date) {
        notes[side] = noted(until)
        notifier.postMuted(side, until: until, category: mutedCategory(side))
    }

    private func takeNote(_ side: AlertSide) {
        notes[side] = nil
        notifier.removeMuted(side)
    }

    /// What a muted note says now of a Mute until `until` (`notes`).
    private func noted(_ until: Date) -> (until: Date, offset: Int) { (until, zone().secondsFromGMT(for: until)) }

    /// A muted note goes when its Mute is over, by its time too (macOS keeps it until it is taken away), and says the new
    /// end when the clock was set back, and the new hour after a journey.
    private func refreshNotes() {
        for (side, said) in notes {
            guard let until = muteEnd(side) else {
                takeNote(side)
                continue
            }
            if abs(until.timeIntervalSince(said.until)) >= 1 || noted(until).offset != said.offset {
                postNote(side, until: until)
            }
        }
    }

    /// A line in *Recent activity*.
    func note(_ line: String) { notifier.log(line) }

    /// Settings › Alerts › Send Test Alert: a real notification titled "Test" (the engine and its mutes don't see it).
    func sendTest(_ kind: AlertKind) { notifier.postTest(kind) }

    /// Why no data comes now (LibreView's maintenance, from the app model): the no-data alert's words say it; its
    /// timing never changes (docs/45).
    func setWhy(_ why: @escaping () -> AlertText.Why?) { (notifier as? Notifier)?.why = why }

    /// Why no data comes changed (the iPhone): the one that is up says it too, without a sound, and those that iOS was given to
    /// ring later. When they ring stays as it was.
    func whyChanged() {
        noteClock()
        whyIsNew = true
        refreshValues()
        planAhead()
    }

    /// A LibreView maintenance window ahead: its one quiet heads-up an hour before (`Notifier.scheduleMaintenance`).
    func scheduleMaintenance(_ w: MaintenanceWindow, now: Date) {
        (notifier as? Notifier)?.scheduleMaintenance(w, now: now)
    }

    /// Monitoring dropped without the person stopping it (the wearer stopped sharing, the follow broke): a passive
    /// notification says why. nil = monitoring is back (or the person ended it): the note goes.
    func monitoringStopped(_ reason: String?) { notifier.monitoringStopped(reason) }

    /// The person let go of their sensor: the same note says `what`, until `monitoringStopped(nil)`.
    func monitoringEnded(_ what: String) { notifier.monitoringEnded(what) }

    /// Stopped following, following someone new, or moved between a wearer and Juggluco: the readings this Mac watches
    /// are someone else's (#6), so it starts fresh: nothing measures "no data" from the old readings, their alerts go,
    /// and this Mac's Mute all and side mutes end too (a "Mute all until you turn it off" set for one person must not
    /// silence the next one's very lows). A *Settings from* change is the same person: `setMirroring` keeps them.
    func resetMonitoring() {
        for g in AlertGroup.allCases { remove(g) }
        for side in AlertSide.allCases { takeNote(side) }
        rangAt = [:]
        dismissed = []
        latest = nil
        decided = [:]
        newest = nil
        before = nil
        resumesSource = false
        source = nil
        anew = nil
        heard = nil
        heardBefore = nil
        if engine.muteAllEnd(at: clock.now) != nil || mirror.muteAllEnd(at: clock.now) != nil
            || !engine.snoozes.active(at: clock.now).isEmpty || !mirror.snoozes.active(at: clock.now).isEmpty
        {
            notifier.log(AlertLog.freshState)
        }
        // the ages of what is logged stay known: with another source for one's own glucose the log is the same (#359)
        let snapshot = AlertEngine.Snapshot(
            episodes: [], snoozes: SideSnoozes(), muteAllUntil: nil, lastNow: engine.snapshot.lastNow,
            doses: engine.snapshot.doses)
        let (fresh, effects) = AlertEngine.restore(
            snapshot,
            context: AlertContext(
                settings: settings, scope: engine.context.scope, timeZone: zone(), wearersOwn: wearersOwn),
            at: clock.now)
        engine = fresh
        presentPump(pumpAlerts.clearAll())
        presentSensorEnded(sensorEnded.clear())
        sensorEnd = nil
        window = nil
        judged = nil
        mirror = AlertMirror()
        mirrored = [:]
        muteAllSeen = nil
        lines = AlertNotes()
        // what is still on its way from the old source can't arm no data again (#128); the next source's start clears it
        fence = clock.now
        run(effects)
        planAhead()
        beside?(.reset)
    }

    /// The timer fired, the Mac woke, or the clock or the time zone changed.
    func tick() {
        noteClock()
        endMirrorMutes(latest)
        handle(.tick)
        refreshValues()
        evaluatePump()
    }

    /// Quitting: no timer outlives the controller, and until when it ran is kept (`closed`).
    func stop() {
        noteClock()
        save()
        wake.schedule(at: nil) {}
    }

    // MARK: engine

    @discardableResult
    private func handle(_ input: AlertInput) -> [AlertEffect] {
        noteClock()
        let effects = engine.handle(input, at: clock.now, monotonic: clock.monotonic)
        if case .reading(let r) = input { highCheck.reading(r) }
        run(effects)
        noteDown(lines.of(effects, byPerson: input.isPersons, at: clock.now))
        lookAtMirror()
        evaluateHigh()
        evaluateSensorEnded()
        planAhead()
        if let beside {
            switch input {
            case .mute(let side, _), .remindLess(let side), .unmute(let side), .remindAsUsual(let side):
                beside(.answered(side))
            case .muteAll, .unmuteAll: beside(.answered(nil))
            default: beside(.heard(input))
            }
        }
        return effects
    }

    // MARK: what rings if nothing new comes (the iPhone)

    private func planAhead() {
        // until the app says what is set up, the rules count no data from nothing: what iOS was given before holds
        guard plansAhead, before == nil else { return }
        aheadBefore = nil
        let judge = RingsAhead.Ended(
            evaluate: { [self] notice, t, all in
                notice.evaluate(
                    sensorEnd, latest: newestRead, on: settings.on && settings.sensorEnded,
                    muteAllUntil: Self.unix(all),
                    now: Int64(t.timeIntervalSince1970), quietUntil: settings.noDataOffUntil(t, in: zone()))
            },
            next: { [self] notice, t, all in
                guard settings.on, settings.sensorEnded else { return nil }
                return notice.nextCheckAt(
                    sensorEnd, latest: newestRead, muteAllUntil: Self.unix(all), now: Int64(t.timeIntervalSince1970),
                    quietUntil: settings.noDataOffUntil(t, in: zone())
                ).map { Date(timeIntervalSince1970: TimeInterval($0)) }
            })
        aheadFrom = (clock.now, clock.monotonic)
        var rules = engine
        rules.isCutOff = asksSource
        ahead = RingsAhead.steps(rules, sensorEnded, ended: judge, now: clock.now, monotonic: clock.monotonic)
        let rings = ahead.flatMap { step -> [RingAhead] in
            let s = ringSettings(at: step.at).at(step.at, in: zone())
            let alerts = step.effects.compactMap { effect -> RingAhead? in
                // one her Alert sources quiet makes no sound: it waits for Sukrara
                guard case .fire(var f) = effect, s.ring(f.kind) != .silent else { return nil }
                if f.kind != .noData, let r = latest, f.reading.map({ $0.at < r.at }) ?? true { f.reading = r }
                return RingAhead(at: step.at, what: .alert(f, category: category(f.kind)))
            }
            // it rings as no data does, and only while that is on
            guard step.endedEffect == .ring, settings.at(step.at, in: zone())[.noData].on else { return alerts }
            return alerts + [RingAhead(at: step.at, what: .sensorEnded(sure: step.ended.state?.sure ?? true))]
        }
        notifier.plan(RingsAhead.thinned(rings))
        save()
    }

    /// The moments that have come since the last input: the rules go on from there, with everything they asked for then.
    private func catchUp() {
        guard !ahead.isEmpty else { return }
        // by the time that really passed: a clock put forward rang nothing, one set back didn't stop it
        var now = clock.now
        if let m = clock.monotonic, let from = aheadFrom.monotonic { now = aheadFrom.now.addingTimeInterval(m - from) }
        let due = Array(ahead.prefix { $0.at <= now })
        guard !due.isEmpty else { return }
        ahead.removeFirst(due.count)
        guard let last = due.last else { return }
        engine = last.engine
        engine.isCutOff = false
        sensorEnded = last.ended
        // of each alert only how it ended up: an earlier ring or its end would take the last one's sound away
        let effects = due.flatMap(\.effects)
        run(
            effects.enumerated().filter { i, effect in
                guard let g = effect.group else { return true }
                return !effects[(i + 1)...].contains { $0.group == g }
            }.map(\.element))
        presentSensorEnded(due.last { $0.endedEffect != nil }?.endedEffect)
        for step in due { noteDown(lines.of(step.effects, at: step.at)) }
    }

    /// The same after a relaunch: what is kept with the state of the rules at each planned ring.
    private static func rungMeanwhile(_ saved: AlertState, now: Date) -> AlertState {
        guard let last = saved.ahead?.last(where: { $0.at <= now }) else { return saved }
        var state = saved
        state.engine = last.engine.goingOn(until: now)
        state.engine.doses = saved.engine.doses
        state.sensorEnded = last.sensorEnded
        state.dismissed = nil
        return state
    }

    /// The alerts on screen as this run starts: those up when the one before saved, and those iOS has rung since by its plan.
    private static func onScreen(_ left: AlertState?, now: Date) -> [AlertGroup] {
        guard let left else { return [] }
        let states = [left.engine] + (left.ahead ?? []).filter { $0.at <= now }.map(\.engine)
        let up = Set(states.flatMap(\.episodes).compactMap { $0.shown?.kind.group })
        return AlertGroup.allCases.filter(up.contains)
    }

    private static func unix(_ muteAll: Date?) -> Int64 {
        guard let muteAll else { return 0 }
        return muteAll >= muteAllForever ? Int64.max : Int64(muteAll.timeIntervalSince1970)
    }

    /// A clock set back moves the engine's kept times and what is kept beside it alike; the night's hours are those of where
    /// this Mac is now.
    private func noteClock() {
        catchUp()
        engine.timeZone = zone()
        let back = engine.observeClock(clock.now, monotonic: clock.monotonic)
        if back > 0 { moveBack(back) }
        noteSleep()
    }

    /// Everything kept here by this Mac's clock moves `back` with it, as the engine's: one left where it was would pass for
    /// newer than what follows until the clock caught up (#355, #385). `heard` keeps the source's own time.
    private func moveBack(_ back: TimeInterval) {
        latest?.at.addTimeInterval(-back)
        newest?.addTimeInterval(-back)
        mirror.shiftBack(back)
        for g in AlertGroup.allCases { mirrored[g]?.reading?.at.addTimeInterval(-back) }
        highCheck.shiftBack(back)
        sensorEnded.shiftBack(Int64(back))
        if let said = sensorEnd?.saidAt, said != .max { sensorEnd?.saidAt = said - Int64(back) }
        anew?.addTimeInterval(-back)
    }

    /// The Mac slept since the last input: the source is only asked again now, and no data waits for it (#353,
    /// `AlertEngine.slept`). Read from the clocks and not from the wake notice, which can come after the timer that was due
    /// meanwhile.
    private func noteSleep() {
        guard let slept = clock.asleep else { return }
        defer { asleep = slept }
        guard let asleep, slept - asleep > 60 else { return }
        // nor does a sensor past its end have ended because no reading came meanwhile (#343)
        wokeAt = Int64(clock.now.timeIntervalSince1970)
        sensorEnd?.sourceStart = wokeAt
        engine.slept(slept - asleep, until: clock.now)
        beside?(.slept(slept - asleep))
    }

    /// The wearer's alerts here, after everything that this Mac hears or does (`AlertMirror.look`): those that are over by the glucose
    /// go, and what a Mute that ended held back rings if it lasts. Until the follow is back after a launch they wait for it. The sides
    /// that rang.
    @discardableResult
    private func lookAtMirror() -> [AlertSide] {
        guard mirroring else { return [] }
        let was = mirror
        let did = mirror.look(latest, rulesNow, doses: engine.doses, at: clock.now)
        for g in did.gone { remove(g) }
        for ring in did.rings { ringAgain(ring) }
        noteDown(did.gone.map { g in mirrored[g].map { lines.theirsEnded($0.kind, at: clock.now) } })
        noteDown(
            did.rings.map { r in mirrored[r.kind.group].flatMap { lines.fired($0, at: clock.now, isTheirs: true) } })
        // what a start took away is confirmed: there again without sound
        for g in did.shows {
            guard let f = mirrored[g] else { continue }
            present(f, sound: false, category: category(f.kind), escalated: mirror.isEscalated(g))
        }
        // what shows now turns late and old by itself
        if !did.gone.isEmpty || !did.rings.isEmpty || !did.shows.isEmpty { scheduleWake() }
        if mirror != was { save() }
        return did.rings.map(\.kind.side)
    }

    private func run(_ effects: [AlertEffect]) {
        // a timed Mute all that ran out by itself, logged before what it lets ring (Unmute all ends it early: no line)
        let allEnd = engine.muteAllEnd(at: clock.now)
        let ended = muteAllSeen.flatMap { $0 <= clock.now && allEnd == nil ? $0 : nil }
        if ended != nil { notifier.log(AlertLog.allBack) }
        muteAllSeen = allEnd
        for effect in effects {
            switch effect {
            case .fire(let f): present(f, sound: true, category: category(f.kind))
            case .resume(let f): present(f, sound: false, category: category(f.kind))
            // the episode's alert on screen again without sound, unless the person dismissed it (then the next ring)
            case .show(let f): present(f, sound: false, category: category(f.kind))
            case .clear(let f): remove(f.kind.group)
            case .back(let side):
                notifier.log(AlertLog.back(side))
                takeNote(side)
            case .schedule(let at):
                engineWake = at
            }
        }
        if effects.contains(where: { if case .schedule = $0 { true } else { false } }) { scheduleWake() }
        refreshNotes()
        refreshUI()
        save()
        if let ended { noteDown([AlertNote(.allBack, at: ended)]) }
    }

    /// Wakes at the engine's next check, or earlier at a shown value's next freshness step (its time, then the ring).
    private func scheduleWake() {
        let step = [AlertGroup.level, .rate].compactMap { g -> Date? in
            guard shownLook[g] != nil, !dismissed.contains(g), let r = onScreen(g).map({ asNow($0) })?.reading
            else { return nil }
            return AlertLiveValue.nextStep(r, now: clock.now, stale: stale)
        }.min()
        // this Mac's Mute on the wearer's alerts ends by its time
        let muted = mirror.nextCheck(after: clock.now)
        let held = deferredAt.flatMap { $0 > clock.now ? $0 : nil }
        // a pump alarm held by Mute all rings when it ends (SPEC §8)
        let pump = pumpAlerts.nextCheckAt(muteAllUntil: pumpMuteAll, now: Int64(clock.now.timeIntervalSince1970))
            .map { Date(timeIntervalSince1970: TimeInterval($0)) }
        // the readings stop without a word: the moment *Sensor ended* can be told (SPEC §10)
        let ended =
            settings.on && settings.sensorEnded
            ? sensorEnded.nextCheckAt(
                sensorEnd, latest: newestRead, muteAllUntil: pumpMuteAll, now: Int64(clock.now.timeIntervalSince1970),
                quietUntil: noDataOffUntil
            ).map { Date(timeIntervalSince1970: TimeInterval($0)) } : nil
        let at = [engineWake, step, held, muted, pump, ended].compactMap { $0 }.min()
        nextWake = at
        wake.schedule(at: at) { [weak self] in self?.tick() }
    }

    /// Posts `f` (`sound` false: a resume, a silent show or an action's re-post): a silent one never brings back what
    /// the person dismissed; a ring does. A level or rate alert shows the newest reading (#195).
    private func present(_ f: AlertFiring, sound wanted: Bool, category: String, escalated: Bool = false) {
        let g = f.kind.group
        if !wanted && dismissed.contains(g) { return }
        // her Alert sources (SPEC §2): a ring they quiet is a new alert shown without sound
        let sound = wanted && ringSettings.at(clock.now, in: zone()).ring(f.kind) != .silent
        if wanted {
            dismissed.remove(g)
        }
        if sound {
            rangAt[g] = clock.now
        }
        note(decided: f)
        let shown = asNow(f)
        notifier.post(shown, sound: sound, category: category, escalated: escalated)
        shownLook[g] = shown.reading.map { AlertLiveValue.look($0, now: clock.now, stale: stale) }
    }

    /// `f` is decided now, on the readings that have come so far (the same one again changes nothing).
    private func note(decided f: AlertFiring) {
        let g = f.kind.group
        if decided[g]?.id != f.id { decided[g] = (f.id, came) }
    }

    /// `f` as it shows now (#195): with the newest reading, once one has come since the rules decided it. Until then the one it
    /// rings for is the newest, whatever their times say: the wearer's clock or this Mac's may have been changed between the
    /// two, and an alert never names another glucose than the one it rings for (#385). No data keeps its last value.
    private func asNow(_ f: AlertFiring) -> AlertFiring {
        let g = f.kind.group
        guard g != .noData, let r = latest else { return f }
        if let own = f.reading {
            guard own.at <= r.at, let then = decided[g], then.id == f.id, came > then.came else { return f }
        }
        var shown = f
        shown.reading = r
        return shown
    }

    /// `g`'s alert goes (the rules ended it, a Mute, a reset).
    private func remove(_ g: AlertGroup) {
        notifier.clear(g)
        shownLook[g] = nil
    }

    /// The alert of `g` on screen now (this Mac's own, or the wearer's mirrored one), or nil.
    func onScreen(_ g: AlertGroup) -> AlertFiring? {
        if let f = engine.showing(g) { return f }
        return mirror.isShowing(g) ? mirrored[g] : nil
    }

    /// #195: every alert up shows the newest reading, posted again without sound when what it says changed enough
    /// (`AlertLiveValue`: the value, the arrow, LO / HI or the freshness step changed; never right after it
    /// rang). One the person dismissed stays away; no data keeps its last value (a new reading ends it).
    private func refreshValues() {
        let now = clock.now
        let held = deferredAt
        deferredAt = nil
        for g in [AlertGroup.level, .rate] where !dismissed.contains(g) {
            guard let f = onScreen(g).map({ asNow($0) }), let r = f.reading, let shown = shownLook[g] else { continue }
            let next = AlertLiveValue.look(r, now: now, stale: stale)
            guard AlertLiveValue.changed(shown, next) else { continue }
            guard AlertLiveValue.due(shown, next, rangAt: rangAt[g], now: now) else {
                // it just rang: the update waits for the end of the guard (a wake then, not the next step)
                if let rang = rangAt[g] {
                    let end = rang.addingTimeInterval(AlertLiveValue.afterRing)
                    deferredAt = deferredAt.map { min($0, end) } ?? end
                }
                continue
            }
            notifier.post(
                f, sound: false, category: category(f.kind), escalated: mirror.isEscalated(g))
            shownLook[g] = next
        }
        if whyIsNew {
            if let rang = rangAt[.noData], (0..<AlertLiveValue.afterRing).contains(now.timeIntervalSince(rang)) {
                let end = rang.addingTimeInterval(AlertLiveValue.afterRing)
                deferredAt = deferredAt.map { min($0, end) } ?? end
            } else {
                whyIsNew = false
                if !dismissed.contains(.noData), let f = onScreen(.noData) {
                    notifier.post(f, sound: false, category: category(f.kind))
                }
            }
        }
        if deferredAt != held { scheduleWake() }
    }

    /// The person dismissed or clicked away `side`'s alert (#195; `firing` = the notification's, nil = whichever is up):
    /// it stays away until its next ring.
    func dismissed(_ side: AlertSide, firing: String? = nil) {
        catchUp()
        let g = side.mainKind.group
        guard let f = onScreen(g), f.kind.side == side, firing.map({ $0 == f.id }) ?? true else { return }
        dismissed.insert(g)
        scheduleWake()
        save()
        beside?(.answered(side))
    }

    /// Posts the wearer's firing with sound, as the kind it is now: this Mac held it back.
    private func ringAgain(_ ring: AlertMirror.Looked.Ring) {
        let g = ring.kind.group
        guard var f = mirrored[g], f.id == ring.id else { return }
        if f.kind != ring.kind {
            f.kind = ring.kind
            f.threshold = rulesNow[ring.kind].threshold
            mirrored[g] = f
        }
        present(f, sound: true, category: category(f.kind), escalated: ring.escalated)
    }

    /// This Mac's Mute of each side on the wearer's mirrored alerts, in force at `t`.
    func mirroredSideMutes(at t: Date) -> [AlertSide: Date] {
        Dictionary(
            uniqueKeysWithValues: AlertSide.allCases.compactMap { s in mirror.snoozes.muteEnd(s, at: t).map { (s, $0) }
            })
    }

    /// Recomputes `ui` (also from the panel's countdown, so an ended mute disappears).
    func refreshUI() {
        var state = engine.uiState(at: clock.now)
        if mirroring {
            if state.muteAllUntil == nil { state.muteAllUntil = mirror.muteAllEnd(at: clock.now) }
            // the mirror's word on the wearer's alerts, never the engine's: it holds them back
            state.quiets += mirror.quiets(rulesNow, at: clock.now)
        }
        guard state != ui else { return }
        ui = state
        onUIChange?()
    }

    private func category(_ kind: AlertKind) -> String {
        AlertNotificationIDs.category(for: kind, rulesNow, relaxed: isRelaxed(kind.side), canLog: canLog())
    }

    private func mutedCategory(_ side: AlertSide) -> String {
        AlertNotificationIDs.mutedCategory(side, canLog: canLog())
    }

    private func save() {
        var snapshot = engine.snapshot
        if snapshot.sourceStart == nil, let before {
            // ended again before the app said what is set up: the next run still knows
            snapshot.sourceStart = before.start
            snapshot.sourceDelivered = before.delivered
        }
        store.save(
            AlertState(
                engine: snapshot, mirror: mirror, mirrored: mirrored, fence: fence,
                dismissed: dismissed.isEmpty ? nil : dismissed,
                pump: pumpAlerts.snapshot.up.isEmpty ? nil : pumpAlerts.snapshot,
                sensorEnded: sensorEnded.state,
                highCheck: highCheck.state == HighCheck.State() ? nil : highCheck.state, source: source, anew: anew,
                heard: heard, ahead: aheadKept))
    }
}

extension AlertController {
    /// The planned rings as they are kept: each with the rules' state after it, without the doses (they don't change).
    fileprivate var aheadKept: [AlertState.Ahead]? {
        if let aheadBefore { return aheadBefore }
        let rings = ahead.filter(\.rings).prefix(RingsAhead.most)
        guard !rings.isEmpty else { return nil }
        return rings.map { step in
            var engine = step.engine.snapshot
            engine.doses = nil
            return AlertState.Ahead(at: step.at, engine: engine, sensorEnded: step.ended.state)
        }
    }
}

extension AlertInput {
    /// The person's own answer to an alert.
    fileprivate var isPersons: Bool {
        switch self {
        case .mute, .remindLess, .unmute, .remindAsUsual, .muteAll, .unmuteAll: true
        default: false
        }
    }
}

extension [AlertEffect] {
    /// The alert of `g` goes with these.
    fileprivate func clears(_ g: AlertGroup) -> Bool {
        contains { if case .clear(let f) = $0 { f.kind.group == g } else { false } }
    }
}

/// Wakes the alert engine at a time (`schedule(at: nil)` cancels). The app uses `TaskWake`; tests record the date and
/// call `tick()` themselves.
protocol WakeScheduling {
    func schedule(at date: Date?, _ fire: @escaping @MainActor () -> Void)
}

/// One `Task` sleeping until the date (wall clock re-checked after sleep: the engine compares dates, and a wake from
/// sleep or a clock change also ticks through `SystemEvents`).
final class TaskWake: WakeScheduling {
    private static let maxStep: TimeInterval = 60
    private var task: Task<Void, Never>?
    /// The rules' own: by a clock that is behind, the ring would come as much later (#396).
    private let clock: any TimeSource

    init(_ clock: any TimeSource = HeardClock.shared) { self.clock = clock }

    func schedule(at date: Date?, _ fire: @escaping @MainActor () -> Void) {
        task?.cancel()
        task = nil
        guard let date else { return }
        task = Task { [clock] in
            // short steps re-checked against the wall clock: a monotonic sleep alone can stretch over a sleeping Mac
            while case let left = date.timeIntervalSince(clock.now), left > 0 {
                let step = min(Self.maxStep, left)
                do { try await Task.sleep(for: .seconds(step), tolerance: .seconds(1)) } catch { return }
            }
            fire()
        }
    }
}
