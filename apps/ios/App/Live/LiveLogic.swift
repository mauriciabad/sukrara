// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraGraph
import SukraraShare

/// THE hub of the real app: it keeps what the desk tells (readings, the log, the sensor), runs the Mac's alert rules over
/// it and tells the screens and what shows outside. It decides nothing about alerts itself: `AlertController` does.
///
/// Everything that comes is handled one after the other, and what must survive is on the disk before the next one: iOS may
/// end the app between any two.
final class LiveLogic: Logic {
    /// The rules, for whoever answers the notifications.
    let alerts: AlertController

    // What isn't private here is for the packages' parts too (`HubPart`). Only the hub changes it.
    let desk: any Desk
    let files: LiveFiles
    let clock: ListeningClock
    private let outside: (any Outside)?
    /// The Keychain, or what stands in for it; nil = none.
    let secrets: (any SecretStoring)?
    /// Made-up glucose, in a debug build: it never leaves the app.
    let isMadeUp: Bool
    let doors = Doors()
    private(set) lazy var parts = HubParts(self, doors)
    private let kept: JSONFileStore<KeptSource>
    private let lookFile: JSONFileStore<LookFacts>
    private let sensorEndFile: JSONFileStore<SensorEndSettings>
    private var alertFile: KeptFile<AlertSettings>
    /// The person is told that a file can't be read.
    private var isUnread = false
    /// A file is to be looked at again, after what comes next.
    private var isLookDue = false
    private let halfFile: JSONFileStore<OwnSettings>
    /// All settings as they were before a file's, of which only some could be kept or put back: they come back (`putHalfBack`).
    private var half: OwnSettings?
    /// All settings as this run began with them, while it can't be read whether they were half a file's.
    private var begunWith: OwnSettings?
    /// They are being put back now; whether they were.
    private var puttingBack: Task<Bool, Never>?
    /// The parts' files are being looked at again.
    private var partsLook: Task<Void, Never>?

    private var tell: (Fact) -> Void = { _ in }
    private var isReady = false

    private(set) var state: KeptSource
    /// Whose glucose is open: its files, and what of it is in memory.
    private(set) var history: (id: String, files: OpenHistory<KeptLog>)?
    private(set) var readings = Readings()
    /// What a forgotten sensor left: home goes on showing it until glucose comes from somewhere. Only shown there: the
    /// rules, the widgets and the Live Activity know of nobody's glucose then.
    private var past: (readings: [GraphReading], log: KeptLog)?
    /// What came from files, never in `readings` nor in `log`: the rules don't know of it. Of it what shows.
    private let shelf: ImportShelf
    private var imported = ImportShelf.Shown()
    private var importsLook: (count: Int, work: Task<Void, Never>?) = (0, nil)
    private(set) lazy var fileDesk: FileDesk? = FileDesk(self, shelf, before: files.settingsBefore, clock: clock)
    private(set) var sensor: SensorInfo?
    private(set) var why = WhyFacts()
    /// What *No data* says of it.
    private var alertWhy: AlertText.Why? {
        why.inAlert(readsSensor: state.source.readsSensor && !state.source.lacksSensor)
    }
    private(set) var pump = PumpState.none
    private(set) var link = LinkFacts()
    /// As it shows: the person's own unit, and the card as the followed person set it (*Settings from*).
    var look: LookFacts { ownLook.shown(as: theirLook) }
    private var ownLook = LookFacts()
    private var sensorEnd = SensorEndSettings()
    private var theirLook: GraphConfig?
    /// The person's own settings; the rules run `inUse`.
    private(set) var own: AlertSettings
    private var wearer: FollowerSnapshot?
    /// The disk refused readings: the store has them in memory only, and writes them with the next ones.
    private var isBehind = false
    /// Readings of someone followed that came before their settings: judged by those, not by what stands in for them.
    private var early: [Reading] = []
    /// When the source last answered, and when this run began to read it.
    private var answered: Date?
    private var readsSince: Date?
    /// What the source said of its sensor waits for what came with it.
    private var isSensorDue = false
    /// An account, a site or another Sukrara that started then and hasn't said anything that counts; whether it told readings since,
    /// its own stored ones too.
    private var unheard: (since: Date, hasTold: Bool)?
    /// What the rules know of it.
    private var toldSensor: SensorWindow?

    /// Who sends one's own glucose to followers; nil = this version can't.
    private(set) var share: LiveShare?
    /// Where the second copy of what was chosen for them is (`LiveShare.known`).
    private let sharingSecrets: (any SecretStoring)?
    /// The rules as the followers hear them, while the glucose that is open is one's own.
    private var followersAlerts: FollowersAlerts?
    /// Who sends the sensor's glucose to LibreView; nil = this version can't.
    private var upload: LiveLibreView?
    private(set) var worn: WornSensor?
    /// The Libre app beside which one's own treatments go to LibreView.
    private var libreApp: LibreApp?
    /// Answered here before `followersAlerts` was there.
    private var isAnswered = false
    private let makesWake: () -> any WakeScheduling
    let zone: () -> TimeZone
    /// When a set's reminders come (Android's rules); nil = this build has none.
    let pumpRules: (any PumpCareRules)?

    private var toldAlerts: AlertFacts?
    /// The time in the background for what is still to be told outside; nil = nothing is.
    private var outsideDue: (() -> Void)?
    /// Time in the background for something, until what it gives is called.
    let hold: (String) -> @Sendable () -> Void
    let line = Line()
    /// Something in the log isn't on the disk yet (`keepLogAfterwards`).
    private var isLogDue = false
    /// Readings that have come and wait in the line.
    private var readingsToCome = 0
    /// What rings later isn't planned again yet (`holdPlan`).
    private var isPlanHeld = false
    /// How long the source waits for the parts to begin. More in a test: there hundreds share one thread, and a slow Mac is no part that hangs.
    var partsPatience: TimeInterval = 2
    private var beat: Task<Void, Never>?
    /// Where iOS says that the clock or the time zone was changed.
    private let changes: NotificationCenter
    private var clockChanges: [any NSObjectProtocol] = []

    init(
        desk: any Desk, files: LiveFiles, notifier: any AlertNotifying, outside: (any Outside)?,
        clock: any TimeSource = PhoneClock(), wake: any WakeScheduling = TaskWake(),
        zone: @escaping () -> TimeZone = { .current }, changes: NotificationCenter = .default,
        secrets: (any SecretStoring)? = nil, isMadeUp: Bool = false,
        shares: (engine: LiveShare.Engine, secrets: any SecretStoring)? = nil,
        cloud: any IdentityKeeping = NoCloud(),
        uploads: LiveLibreView.Engine? = nil,
        hold: @escaping (String) -> @Sendable () -> Void = { _ in {} },
        followersWake: @escaping () -> any WakeScheduling = { TaskWake() },
        pumpRules: (any PumpCareRules)? = nil
    ) {
        files.prepare()
        (self.zone, self.hold, makesWake, self.pumpRules) = (zone, hold, followersWake, pumpRules)
        let clock = ListeningClock(clock)
        self.desk = desk
        self.files = files
        shelf = ImportShelf(folder: files.imports, clock: clock)
        self.clock = clock
        self.outside = outside
        (self.secrets, self.isMadeUp) = (secrets, isMadeUp)
        self.changes = changes
        let opened = files.openSource(clock)
        (kept, state) = (opened.store, opened.now)
        sharingSecrets = shares?.secrets
        if let shares {
            state.sharing = LiveShare.known(state.sharing, isRead: opened.isKnown, in: shares.secrets)
        }
        lookFile = files.look(clock)
        sensorEndFile = files.sensorEnd(clock)
        alertFile = files.alertFile
        (halfFile, half) = files.openSettingsHalf(clock)
        let alertsKept = alertFile.read(now: clock.now)
        own = half?.alerts ?? alertsKept ?? AlertSettings()
        alerts = AlertController(
            settings: own, clock: clock, store: AlertStateFile(paths: files.paths), notifier: notifier, wake: wake,
            zone: zone,
            wearersOwn: state.source.person != .theirs)
        alerts.setFollowsSomeoneElse(state.source.person == .theirs)
        alerts.asksSource = state.source.mustBeAsked
        clock.hears(!state.source.mustBeAsked)
        // until the pump's part says that the answer to *Alert sources* holds, every alert rings as set
        alerts.ringsHold = { [weak self] in self?.parts.pump.care.holds($0, at: $1) ?? false }
        if let shares {
            share = LiveShare(
                engine: shares.engine, log: HubLog(self), secrets: shares.secrets, cloud: cloud,
                thisIPhone: ThisIPhone(file: files.thisIPhone),
                chosen: state.sharing ?? KeptSharing(),
                hold: hold, keep: { [weak self] in await self?.keep(sharing: $0) ?? false },
                note: { [weak self] change in
                    self?.line.add { [weak self] in _ = await self?.save(sharing: change) }
                },
                telling: { [weak self] in self?.tell(.sharing($0)) })
        }
        if let uploads {
            upload = LiveLibreView(
                engine: uploads, histories: LibreViewLog(self), hold: hold,
                resend: { [weak self] in self?.desk.resend(from: $0) },
                telling: { [weak self] in self?.tell(.libreView($0)) })
        }
        alerts.beside = { [weak self] in self?.tellFollowersRules($0) }
    }

    isolated deinit {
        beat?.cancel()
        clockChanges.forEach(changes.removeObserver)
        line.stop()
        outsideDue?()
    }

    // MARK: start

    func start(telling tell: @escaping (Fact) -> Void) {
        self.tell = { [weak self] fact in
            tell(fact)
            self?.parts.heard(fact)
        }
        line.start { [weak self] in self?.tellOutsideIfDue() }
        line.add { [weak self] in await self?.resume() }
        if let share { tell(.sharing(share.facts)) }
        if let upload { tell(.libreView(upload.facts)) }
        alerts.onUIChange = { [weak self] in self?.tellAlerts() }
        alerts.setWhy { [weak self] in self?.alertWhy }
        // what waits in iOS goes by the night of the time zone it was planned in. An app that sleeps isn't woken for either: iOS
        // tells it the next time it runs, in front or not, before anything else (Apple, "Processing queued notifications")
        for change in [Notification.Name.NSSystemClockDidChange, .NSSystemTimeZoneDidChange] {
            clockChanges.append(
                changes.addObserver(forName: change, object: nil, queue: .main) { [weak self] _ in
                    MainActor.assumeIsolated { self?.timeMoved() }
                })
        }
        // what counts down (a mute, the last treatment) moves without anything coming
        beat = Task { [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(20), tolerance: .seconds(5))
                self?.beatOnce()
            }
        }
    }

    func beatOnce() {
        alerts.refreshUI()
        tellAlerts()
        // the disk was full: once it isn't
        if half != nil, puttingBack == nil { Task { [weak self] in await self?.putHalfBack() } }
        lookSoon()
    }

    /// Nothing is looked at while everything could be read. Else after the next news: iOS wakes the app for a moment with a reading,
    /// and no alert may wait behind a file. Without news for a whole beat, now.
    private func lookSoon() {
        guard files.hasUnread || isUnread else { return }
        if isLookDue { line.add { [weak self] in await self?.lookAgain() } }
        isLookDue = true
    }

    /// What was there and couldn't be read when it was to be: once it can be, it joins what came since and shows. The rules never
    /// waited for it. The person hears of it only when it lasts.
    func lookAgain() async {
        isLookDue = false
        alertFile.look(now: clock.now)
        if let was = alertFile.owed {
            own = .joined(was, own)
            alertFile.taken()
            applySettings()
            tellAlerts()
            tellOutside()
        }
        if let was = await lookFile.back() {
            ownLook = .joined(was, ownLook)
            await lookFile.taken()
            lookChanged()
        }
        if let was = await sensorEndFile.back() {
            sensorEnd = .joined(was, sensorEnd)
            await sensorEndFile.taken()
            tell(.sensorEnd(sensorEnd))
        }
        let chosen = state.sharing
        if let was = await kept.back() {
            state = .joined(was, state)
            await kept.taken()
        }
        if let secrets = sharingSecrets, state.sharing != chosen || chosen?.isUnknown == true {
            // the second copy may have been locked for that moment too
            state.sharing = LiveShare.known(state.sharing, isRead: true, in: secrets)
            if let now = state.sharing, now != chosen { share?.goesOn(with: now) }
        }
        if history == nil, let id = state.history {
            // whose glucose it is wasn't known at the start, and the desk hasn't said it yet: as at a start (`resume`), No Readings too
            tell(.source(state.source))
            await open(id)
            tellUpload()
            tellHistory()
            lookAtImports()
            tellAlerts()
            tellOutside()
            if state.source.kind != nil { ready() }
        } else {
            await historyAgain()
        }
        lookAtParts()
        let lasts = !files.unread(now: clock.now).isEmpty
        guard lasts != isUnread else { return }
        isUnread = lasts
        tell(.unread(lasts))
    }

    /// The parts look at their own files again, in no turn: nothing of theirs is worth a reading's time.
    private func lookAtParts() {
        guard partsLook == nil else { return }
        partsLook = Task { [weak self] in
            guard let self else { return }
            await parts.filesAgain()
            await halfAgain()
            partsLook = nil
        }
    }

    /// For the tests.
    func partsLooked() async { await partsLook?.value }

    /// A file's settings were half taken when the app was ended, and that couldn't be read until now: those of before it come back, but
    /// for what was changed since.
    private func halfAgain() async {
        guard half == nil, let was = await halfFile.back() else { return }
        await halfFile.taken()
        let all = begunWith.map { StoreFiles.joined(was, ownSettings, since: $0) } ?? was
        half = all
        (own, ownLook, sensorEnd) = (all.alerts, all.look, all.sensorEnd)
        applySettings()
        lookChanged()
        tell(.sensorEnd(sensorEnd))
        tellAlerts()
        tellOutside()
        try? await halfFile.save(all)
        await putHalfBack()
    }

    private func historyAgain() async {
        guard let id = history?.id, let files = history?.files else { return }
        let was = await files.file.back()
        let isBack = await files.readings.cameBack()
        guard history?.id == id, was != nil || isBack else { return }
        if let was, let log = history?.files.log {
            history?.files.log = .joined(was, log)
            await files.file.taken()
        }
        let now = clock.now
        let stored =
            (try? await files.readings.load(since: now.addingTimeInterval(-Readings.span))) ?? []
        readings.open(
            stored, history?.files.log.earlier ?? readings.earlier, now: now, monotonic: clock.monotonic)
        tellReadings()
        share?.whole(forFollowers)
        tellLog()
        tellGlucose()
        tellAlerts()
        tellOutside()
    }

    /// Goes on where the app was ended: what was kept is shown and judged by before the source has said a word.
    private func resume() async {
        // a damaged file is gone by now: that nobody knows the switch must not be
        if state.sharing?.isUnknown == true { try? await kept.save(state) }
        if let half {
            (ownLook, sensorEnd) = (half.look, half.sensorEnd)
        } else {
            ownLook = await lookFile.load() ?? LookFacts()
            sensorEnd = await sensorEndFile.load() ?? SensorEndSettings()
        }
        tell(.look(look))
        tell(.sensorEnd(sensorEnd))
        tell(.source(state.source))
        if let id = state.history {
            await open(id)
        } else {
            share?.end()
            await openPast()
            // the rules began with one's own, and somebody's may be waited for
            applySettings()
        }
        tellUpload()
        tellHistory()
        lookAtImports()
        tell(.pump(pump))
        tell(.link(link))
        tellAlerts()
        // the page and its glucose wait neither for the desk nor for iOS
        if state.source.kind != nil { ready() }
        // one that hangs doesn't keep the sensor unread: it hears later what it missed
        _ = await atMost(partsPatience) { [parts] in await parts.begin() }
        if await halfFile.isUnread { begunWith = ownSettings }
        desk.start(newest: { [weak self] in await self?.newest(of: $0) }) { [weak self] news in
            guard let self else { return }
            if case .readings = news { readingsToCome += 1 }
            line.add { [weak self] in await self?.take(news) }
        }
        // the rules go by `half` already: no reading waits for the rest of it
        if half != nil { Task { [weak self] in await self?.putHalfBack() } }
    }

    // MARK: what comes

    private func take(_ news: SourceNews) async {
        switch news {
        case .source(let now): await take(now)
        case .history(let id): await read(id)
        case .scanned: alerts.sourceStartsAnew()
        case .readings(let new):
            readingsToCome -= 1
            await add(new)
            planNow()
        case .olderStored: return tell(.olderReadings)
        case .stored(let done):
            if history != nil, !isBehind { done() }
            return
        case .worn(let now):
            worn = now
            return tellUpload()
        case .libreApp(let now):
            libreApp = now
            return tellUpload()
        case .said(let words, let done):
            // last of all: the readings made of it were judged and kept before it came here
            guard let upload else { return done() }
            return upload.said(words, done: done)
        case .resent(let from):
            upload?.resent(from: from)
            return
        case .answered(let at):
            answered = at
            // that it knew of no other sensor holds after a restart too: No data doesn't ring before its next answer
            if let sensor, sensor.isOver(at: clock.now) { keepLogAfterwards { $0.answered = at } }
            sensorAfterwards()
        case .why(let now):
            let said = alertWhy
            why = now
            share?.why(why)
            tell(.why(why))
            if alertWhy != said { alerts.whyChanged() }
        case .sensor(let said):
            parts.settings.heard(sensor: said)
            applySensorChoices()
            if said != nil { alerts.sourceAnswered() }
        case .name(let now, let first):
            keepLogAfterwards { ($0.name, $0.firstName) = (now, first) }
            tellGlucose()
        case .treatments(let now):
            let before = Set(log.entries)
            keepLogAfterwards {
                $0.given = now.entries
                $0.locks = now.locks
            }
            if let id = history?.id {
                share?.stored(shared(in: id).filter { $0.author == nil && !before.contains($0.treatment) })
            }
            // carbs may take back a low's repeats, and the reading that came with them be a very low
            if readingsToCome > 0 { holdPlan() }
            tellLog()
        case .pump(let now):
            pump = now
            // it may come just before the reading of the same answer, and moves what iOS rings by itself (*Where Alerts Ring*)
            if readingsToCome > 0 { holdPlan() }
            tell(.pump(pump))
        case .pumpUse(let now): tell(.pumpUse(now))
        case .pumpAlarms(let now):
            alerts.setPumpFollowing(state.source.isLinked)
            alerts.pumpAlarms(now)
        case .link(let now):
            let ended = link.state == .following && ![.following, .none].contains(now.state)
            link = now
            if ended {
                let who = Words.sentence(Followed(whose: glucose.whose, name: glucose.name))
                alerts.monitoringStopped(String(localized: "\(who) stopped sharing with this phone"))
            } else if now.state == .following {
                alerts.monitoringStopped(nil)
            }
            tell(.link(link))
            tellGlucose()
        case .accounts(let now): tell(.accounts(now))
        case .forgotten(let id):
            // not in the line: it can wait for CareLink's 90 days, which ask what is here in this line, and no reading would be heard any more
            Task { [fileDesk] in await fileDesk?.forgotten(id) }
            guard id != history?.id else { break }
            files.forget(id)
            if id == state.past { await dropPast() }
        case .wearer(let now):
            wearer = now
            tell(.theirLog(isRead: now.treatmentsRead))
            applySettings()
            sensorAfterwards()
            let waited = early
            early = []
            await add(waited)
        case .wearerAlert(let theirs):
            alerts.wearerAlert(theirs)
            // its alarm hangs on what iOS says once it has a plan, and theirs may come without a reading
            if theirs.fires, !isPlanHeld {
                holdPlan()
                planNow()
            }
        }
        tellAlerts()
        tellOutsideAfterAll()
        if isLookDue { line.add { [weak self] in await self?.lookAgain() } }
    }

    private func take(_ now: SourceFacts) async {
        let before = state.source
        state.source = now
        state.isSaid = true
        // somebody else's from now on: nothing more goes out, before anything else is done. That it is one's own again only its
        // history says (`read`)
        if !Self.isOwn(now) { endSharing() }
        // it may be forgotten while something else is read; it says itself anew once it is read again
        if now.kind != .sensor { worn = nil }
        if now.kind != .libreLinkUp { libreApp = nil }
        tellUpload()
        try? await kept.save(state)
        // another source: its history comes next, and until then the rules are about the one before
        if before.kind == now.kind || history == nil {
            applyPerson()
            applySettings()
        }
        tell(.source(now))
        if past != nil, now.kind != .sensor { await dropPast() }
        tellGlucose()
        ready()
    }

    private func ready() {
        guard !isReady else { return }
        isReady = true
        tell(.ready)
    }

    /// Whose glucose comes from here on. Another person's: everything of the one before is put aside, the alerts and
    /// mutes about them end, and nothing of theirs is in what follows.
    private func read(_ id: String?) async {
        defer { tellUpload() }
        let own = id != nil && Self.isOwn(state.source)
        guard id != history?.id else {
            guard let history else { return }
            if own != (state.isOwn == true) {
                state.isOwn = own
                try? await kept.save(state)
                lookAtImports()
                // what was read of them further back goes too, or can be reached again
                tell(.olderReadings)
            }
            if !own {
                endSharing()
            } else if share?.history != history.id {
                beginSharing(history.id)
                for one in [AlertController.Beside.heard(.source(since: clock.now))] + known {
                    followersAlerts?.take(one)
                }
            }
            return
        }
        endSharing()
        // it was the app of the person before
        libreApp = nil
        if isLogDue { await keepLog { _ in } }
        // the same one may be known and not open yet: their file couldn't be read at the start. Their mutes hold, and nothing rings anew
        if history != nil || state.history != nil && state.history != id {
            alerts.resetMonitoring()
            toldSensor = nil
        }
        state.past = id == nil && state.source.lacksSensor ? state.history ?? state.past : nil
        history = nil
        forgetImports()
        readings = Readings()
        (sensor, why, pump, wearer, answered, readsSince) = (nil, WhyFacts(), .none, nil, nil, nil)
        tell(.theirLog(isRead: false))
        early = []
        unheard = nil
        isBehind = false
        (state.history, state.isOwn) = (id, own)
        try? await kept.save(state)
        past = nil
        // it is read again, or something else is: a note that nothing is goes
        if id != nil { alerts.monitoringStopped(nil) }
        if let id { await open(id) } else { await openPast() }
        tellHistory()
        lookAtImports()
        tell(.pump(pump))
    }

    /// Reads what the forgotten sensor left, to be shown.
    private func openPast() async {
        guard let id = state.past, state.source.lacksSensor else { return }
        let files = await files.open(id, clock)
        let now = clock.now
        let stored = (try? await files.readings.load(since: now.addingTimeInterval(-Readings.span))) ?? []
        var shown = Readings()
        shown.stampedHere = true
        shown.trend = look.config.usedTrend
        shown.open(stored, files.log.earlier ?? EarlierClock(), now: now, monotonic: clock.monotonic)
        past = (shown.graph, files.log)
    }

    private func dropPast() async {
        (past, state.past) = (nil, nil)
        try? await kept.save(state)
        lookAtImports()
        tellHistory()
    }

    /// Opens `id`'s files, and arms *No data*: it counts from now, or goes on counting after a restart.
    private func open(_ id: String) async {
        let files = await files.open(id, clock)
        let now = clock.now
        let stored = (try? await files.readings.load(since: now.addingTimeInterval(-Readings.span))) ?? []
        history = (id, files)
        sensor = files.log.sensor
        answered = files.log.answered
        let kind = state.source.kind
        readings = Readings()
        readings.stampedHere = kind == .sensor
        readings.trend = look.config.usedTrend
        readings.delay = kind?.delay ?? 60
        readings.every = kind == .dexcomShare || kind == .careLink ? 300 : nil
        readings.open(stored, files.log.earlier ?? EarlierClock(), now: now, monotonic: clock.monotonic)
        await keepEarlier()
        let begun = Self.begun(files.log.readsSince, newest: readings.newest?.t, now: now)
        readsSince = begun
        await keepLog { $0.readsSince = begun }
        if state.isOwn == true, Self.isOwn(state.source) { beginSharing(id) } else { endSharing() }
        // in the Mac's order (`AppModel`): the source that is read first, else a No data that is up would go for a moment, and
        // its alarm with it; then whose it is, their log and their settings, before a reading may ring (#395)
        // (one past its end before that: No data would show for a moment. Not once another sensor has disproved that end, SPEC
        // §1: a No data that rings stays)
        // What rings later is planned once, by all of it: a low that is up has its repeats only from its reading on
        holdPlan()
        if let sensor, sensor.isOver(at: now), !isDisproved(sensor) { tellSensor() }
        let goesOn = alerts.sourceStarted(id, kept: readings.newest)
        // a sensor tells known readings again when it fills a gap: those are no answer
        unheard = goesOn || kind == .sensor ? nil : (now, false)
        applyPerson()
        applyLog()
        applySettings()
        applySensor()
        if let newest = readings.newest {
            // this iPhone's own sensor said it: a low that is up goes on ringing without a new one. An older one, or another
            // source's, is from before the app was opened: no data counts from it, nothing rings about it. Of a source that hasn't
            // delivered since it started, no data counts from that start: a sensor scanned again gets its 20 minutes
            // (forgotten and scanned again, one that No Readings would have rung about by now is no longer of now; Sukrara started
            // again after a scan, the rules know themselves what was up at it)
            let age = now.timeIntervalSince(newest.t)
            let isNow =
                kind == .sensor && age <= 15 * 60 && (goesOn || alerts.resumesSource || age < alerts.noDataAfter)
            if goesOn || isNow { alerts.reading(newest, stale: readings.graph.last?.stale, answered: isNow) }
        }
        planNow()
    }

    /// The rules hear more in this turn, an alert maybe: what rings later is planned after it (`planNow`), once. What a plan takes back
    /// iOS lets the app wait for.
    private func holdPlan() {
        guard alerts.plansAhead else { return }
        alerts.plansAhead = false
        isPlanHeld = true
    }

    private func planNow() {
        guard isPlanHeld else { return }
        isPlanHeld = false
        alerts.plansAhead = true
    }

    /// From when on the readings get their 15 min to come before *Sensor ended* (SPEC §10): anew with each start of the app
    /// or the source, but, with no reading since, not while such a wait runs or has just run out (as on Android). iOS starts
    /// the app again and again, and the notice would never come.
    static func begun(_ before: Date?, newest: Date?, now: Date) -> Date {
        guard let before, before <= now, before > newest ?? .distantPast,
            now.timeIntervalSince(before) <= 2 * (SensorTiming.stoppedAfter + 1)
        else { return now }
        return before
    }

    private func add(_ new: [Reading]) async {
        guard let history else { return }
        if state.source.isLinked, wearer == nil { return early += new }
        await lookAtClock()
        if !new.isEmpty { unheard?.hasTold = true }
        let before = readings.newest
        let changed = readings.add(new.map(\.asKept), now: clock.now)
        guard !changed.isEmpty else { return }
        if let newest = readings.newest, newest.t != before?.t || newest.mgdl != before?.mgdl {
            alerts.sourceAnswered()
            alerts.reading(newest, stale: readings.graph.last?.stale)
            unheard = nil
            readsAgain?()
            applySensorEnd()
        }
        planNow()
        tellReadings()
        // the rules have rung by now: nobody's alert waits for the relays
        share?.add(changed)
        do {
            try await history.files.readings.correct(changed)
            isBehind = false
        } catch { isBehind = true }
        await keepEarlier()
        parts.added(changed)
    }

    /// It has answered, and all that it knows this iPhone had kept (an account, a site or a person chosen again): only old readings
    /// come, so no data counts from the last of them and not from the choice (SPEC §1, #354). Nothing else rings about it.
    private func hearNothingNewer() {
        guard let unheard, unheard.hasTold, let answered, answered >= unheard.since, let newest = readings.newest else {
            return
        }
        self.unheard = nil
        // a followed Sukrara says that it is there and what it read in messages of their own, in any order
        alerts.reading(
            newest, stale: readings.graph.last?.stale, answered: false, mayCome: state.source.kind == .sukrara)
    }

    /// This iPhone's clock was set back: the readings stamped before are left out, so that the next one is the newest.
    private func lookAtClock() async {
        guard readings.look(now: clock.now, monotonic: clock.monotonic) else { return }
        tellReadings()
        share?.whole(forFollowers)
        await keepEarlier()
    }

    private func keepEarlier() async {
        let now = readings.earlier
        guard let history, now != history.files.log.earlier ?? EarlierClock() else { return }
        await keepLog { $0.earlier = now }
    }

    private func newest(of id: String) async -> Date? {
        let now = clock.now
        if let history, history.id == id { return readings.since.map { min($0, now) } }
        let store = await files.open(id, clock).readings
        var last = try? await store.load(since: now.addingTimeInterval(-Readings.span)).last
        // from long ago: rarely, for it reads all of them
        if last == nil { last = try? await store.load(since: .distantPast).last }
        return (last?.t).map { min($0, now) }
    }

    // MARK: what the rules know

    /// On the phone of the person with the sensor carbs quiet very low too (SPEC §2); on a follower's never. And whether
    /// this iPhone hears the glucose asleep.
    private func applyPerson() {
        listen()
        alerts.asksSource = state.source.mustBeAsked
        alerts.setFollowsSomeoneElse(state.source.person == .theirs)
        alerts.setWearersOwn(state.source.person != .theirs)
        if !state.source.isLinked { alerts.setPumpFollowing(false) }
    }

    private func applySettings() {
        let linked = state.source.isLinked
        alerts.settings(used(own))
        // what a mute held back may ring as soon as this phone mirrors: not before their settings are here
        alerts.setMirroring(linked && history != nil && wearer != nil && own.source == .wearer)
        shareSettings()
        let before = theirLook
        let isPump = readsPump
        theirLook = linked && history != nil && own.source == .wearer ? .theirs(theirSettings) : nil
        theirLook?.pumpArrows = isPump
        let isSame = ownLook.config.pumpArrows == isPump
        ownLook.config.pumpArrows = isPump
        if theirLook != before || !isSame { lookChanged() }
    }

    /// The readings are a pump's, which sends its own arrow: here, or on the followed phone (*Same as your pump*).
    private var readsPump: Bool {
        PumpArrows.of(
            miniMed: state.source.kind == .careLink, wearer: state.source.isLinked ? wearer?.wearerStatus?.src : nil)
    }

    private var theirSettings: WearerSettings? {
        wearer?.wearerSettings.flatMap { WearerSettings(json: $0.json, wearer: nil) }
    }

    /// The rules that run with `own` as the person's own settings.
    private func used(_ own: AlertSettings) -> AlertSettings {
        own.inUse(from: state.source.isLinked && own.source == .wearer ? .wearer : .custom, wearer: theirSettings)
    }

    /// Whoever reads the sensor says when it ends; of any other source only an answer after the end does.
    private var sensorWord: SensorWindow.Word {
        state.source.kind == .sensor ? .holds : .asked(answered)
    }

    /// The sensor by what its source said and what the person says of it (`SensorChoices`): either has changed.
    func applySensorChoices() {
        let now = parts.settings.sensor.sensor(state.source, at: clock.now)
        sensor = now
        share?.sensor(now)
        keepLogAfterwards { $0.sensor = now }
        tell(.sensor(now))
        sensorAfterwards()
    }

    /// The rules look at everything due whenever they hear something. So the reading that came with this word of the sensor is
    /// heard first: a repeat due in the same second must not ring for a low that this reading ends.
    private func sensorAfterwards() {
        guard !isSensorDue else { return }
        isSensorDue = true
        line.add { [weak self] in
            guard let self, isSensorDue else { return }
            applySensor()
            hearNothingNewer()
            tellAlerts()
            tellOutsideAfterAll()
        }
    }

    private func applySensor() {
        isSensorDue = false
        tellSensor()
        applySensorEnd()
    }

    private func tellSensor() {
        // one that had ended before this source was set up says nothing of now
        var known = sensor
        if let end = known?.end, let anew = alerts.anew, end <= anew.timeIntervalSince1970 { known = nil }
        let window = known.map {
            SensorWindow(
                start: Date(timeIntervalSince1970: $0.start), end: Date(timeIntervalSince1970: $0.end),
                warmupEnd: Date(timeIntervalSince1970: $0.warmupEnd), word: sensorWord)
        }
        // nothing new for the rules: hearing it would only have them look once more
        if window != toldSensor {
            toldSensor = window
            alerts.sensor(window)
        }
    }

    /// Readings have shown that another sensor is on (`SensorEndedNotice.disproves`).
    private func isDisproved(_ sensor: SensorInfo) -> Bool {
        alerts.sensorEnded.disproves(
            SensorEndNow(
                end: sensor.end.isFinite ? Int64(sensor.end) : nil, start: Int64(sensor.start),
                id: String(Int64(sensor.start))),
            latest: readings.newest.map { Int64($0.t.timeIntervalSince1970) })
    }

    /// *Sensor ended* is for who doesn't read the sensor (SPEC §10): never on the iPhone that does.
    private func applySensorEnd() {
        guard history != nil, state.source.kind != .sensor else { return }
        // their night isn't known yet: one that is held until the morning would ring at every start
        if state.source.isLinked, wearer == nil, own.source == .wearer { return }
        var known = sensor
        if let end = known?.end, let anew = alerts.anew, end <= anew.timeIntervalSince1970 { known = nil }
        let said: Int64? =
            switch sensorWord {
            case .holds: .max
            case .asked(let at): at.map { Int64($0.timeIntervalSince1970) }
            }
        alerts.sensorEnd(
            known.map {
                SensorEndNow(
                    end: $0.end.isFinite ? Int64($0.end) : nil, endedAt: $0.endedAt.map { Int64($0) },
                    sourceStart: readsSince.map { Int64($0.timeIntervalSince1970) }, start: Int64($0.start),
                    id: String(Int64($0.start)), saidAt: said, dated: state.source.kind != .nightscout)
            })
    }

    private func applyLog() { alerts.treatments(doses) }

    private var doses: [AlertTreatment] {
        live.compactMap { entry in
            let kind: TreatmentKind? =
                switch entry.k {
                case .carbs: .carbs
                case .rapid: .rapidInsulin
                case .long, .note, .site: nil
                }
            return kind.map { AlertTreatment(kind: $0, at: Date(timeIntervalSince1970: TimeInterval(entry.t))) }
        }
    }

    private func timeMoved() {
        line.add { [weak self] in
            guard let self else { return }
            await lookAtClock()
            tellAlerts()
            tellOutsideAfterAll()
        }
        alerts.tick()
        tellAlerts()
        tellOutside()
    }

    // MARK: the log

    /// Without what came from files, which only shows.
    var log: LogFacts { (history?.files.log).map(Self.facts) ?? LogFacts() }

    /// An entry can be in both: a pen's dose took the place of one typed into the source's log, or was edited there since. The newer
    /// version holds, wherever it is.
    static func facts(of kept: KeptLog) -> LogFacts {
        var own = kept.own.entries
        let given = kept.given.map { TreatmentMerge.winner(own.removeValue(forKey: $0.id), $0) }
        return LogFacts(entries: given + own.values, locks: kept.locks)
    }

    private var live: [Treatment] { log.entries.filter { !$0.del } }

    /// Changes what is kept beside the readings. What the disk refuses stays right in memory and is written with the next
    /// change; the source tells it again after a restart.
    private func keepLog(_ change: (inout KeptLog) -> Void) async {
        guard let history else { return }
        change(&self.history!.files.log)
        isLogDue = false
        try? await history.files.file.save(self.history!.files.log)
    }

    /// Known at once, and written once what came with it is done: a reading that comes behind it may ring, and doesn't wait for a file.
    private func keepLogAfterwards(_ change: (inout KeptLog) -> Void) {
        guard history != nil else { return }
        change(&history!.files.log)
        guard !isLogDue else { return }
        isLogDue = true
        let release = hold("log")
        line.add { [weak self] in
            defer { release() }
            if let self, isLogDue { await keepLog { _ in } }
        }
    }

    func log(_ entries: [Treatment]) async -> Answer {
        if let answer = await logImported(entries) { return answer }
        return await line.answer(.failure(.notStored)) { [weak self] in
            guard let self, let history else { return .failure(.notStored) }
            if entries.contains(where: { history.files.log.locks[$0.id] != nil }) { return .failure(.notAllowed) }
            let mine = entries.map { SharedEntry(treatment: $0, creator: history.files.log.writers?[$0.id]?.creator) }
            // a site may take long to answer: what came before is told outside by then
            tellOutsideIfDue()
            if let answer = await desk.log(entries) {
                if case .success = answer { await keepLog { $0.wrote(mine) } } else { await keepOwn(entries) }
                return answer
            }
            return await store(mine)
        }
    }

    /// The source stores all of `entries` or takes back what it had, as deleted what it didn't know. A pen's dose is known only here: what
    /// it was stays, newer than that.
    private func keepOwn(_ entries: [Treatment]) async {
        guard let own = history?.files.log.own.entries else { return }
        let back = entries.compactMap { entry in
            own[entry.id].map { was in
                var one = was
                one.u = max(was.u, entry.u + 2)
                return one
            }
        }
        if !back.isEmpty { await keepLog { $0.own.merge(back) } }
    }

    /// Entries of the hub's own log, on the disk before anybody hears of them; the followers get them as every other. `pens`: what is known
    /// of the pens from here on, in the same write.
    func store(_ entries: [SharedEntry], pens: String? = nil) async -> Answer {
        guard let history else { return .failure(.notStored) }
        var log = history.files.log
        log.own.merge(entries.map(\.treatment))
        log.wrote(entries)
        if let pens { (log.pens, log.pensAt) = (pens, clock.now) }
        do { try await history.files.file.save(log) } catch { return .failure(.notStored) }
        self.history?.files.log = log
        tellLog()
        tellAlerts()
        tellOutside()
        // what a follower wrote is in the engine already: it goes on from there
        share?.stored(entries.filter { $0.author == nil })
        return .success(())
    }

    // MARK: alerts

    private func perform(_ action: AlertAction) -> Answer {
        alerts.perform(action)
        tellAlerts()
        tellOutside()
        return .success(())
    }

    func mute(_ side: AlertSide, minutes: Int) async -> Answer { perform(.mute(side, minutes: minutes)) }
    func unmute(_ side: AlertSide) async -> Answer { perform(.unmute(side)) }
    func repeatLess(_ side: AlertSide) async -> Answer { perform(.remindLess(side)) }
    func repeatAsUsual(_ side: AlertSide) async -> Answer { perform(.remindAsUsual(side)) }
    func muteAll(_ mute: MuteAll) async -> Answer {
        switch mute {
        case .until(let end): perform(.muteAll(until: end))
        case .untilTurnedOff: perform(.muteAll(until: muteAllForever))
        }
    }
    func unmuteAll() async -> Answer { perform(.unmuteAll) }

    func inForce(_ new: AlertSettings) -> AlertSettings { used(mine(new)) }
    /// The same with `own` whole as the person's own settings, as a file brings them.
    func inForce(own: AlertSettings) -> AlertSettings { used(own) }

    /// `new` as the person's own settings.
    private func mine(_ new: AlertSettings) -> AlertSettings {
        // whose levels the page showed, the rules in force say: the followed person's, also what stands in for them while a
        // request waits, and until the next source's glucose is here. What is theirs is never kept as one's own
        let shown = alerts.settings
        var mine = shown.source == .wearer ? new.keeping(own, shown: shown) : new
        // *Settings From* wasn't touched, or isn't there
        if !state.source.isLinked || new.source == shown.source { mine.source = own.source }
        return mine
    }

    func set(alerts new: AlertSettings) async -> Answer {
        guard await putHalfBack() else { return .failure(.notStored) }
        let mine = mine(new)
        do { own = try alertFile.save(mine, now: clock.now) } catch { return .failure(.notStored) }
        alertFile.taken()
        applySettings()
        tellAlerts()
        tellOutside()
        return .success(())
    }

    func set(look new: LookFacts) async -> Answer {
        guard await putHalfBack() else { return .failure(.notStored) }
        // the card's look is the followed person's while it shows; the Live Activity is always chosen here
        let mine = ownLook.with(new, while: theirLook)
        do { try await lookFile.save(mine) } catch { return .failure(.notStored) }
        ownLook = mine
        lookChanged()
        tellAlerts()
        tellOutside()
        return .success(())
    }

    func set(sensorEnd new: SensorEndSettings) async -> Answer {
        guard await putHalfBack() else { return .failure(.notStored) }
        do { try await sensorEndFile.save(new) } catch { return .failure(.notStored) }
        sensorEnd = new
        tell(.sensorEnd(new))
        tellOutside()
        return .success(())
    }

    private func lookChanged() {
        shareSettings()
        tell(.look(look))
        guard readings.trend != look.config.usedTrend else { return }
        readings.trend = look.config.usedTrend
        readings.workAll()
        tellReadings()
        if !imported.isEmpty { lookAtImports() }
    }

    // MARK: one's own glucose, for others

    var sharing: any Sharing { share ?? noSharing }
    private let noSharing = NoSharing()
    /// The person asks for it: the relays that don't answer are tried again at once.
    func lookAtRelays() { share?.look() }
    /// Whether all that followers logged is in one's own log now, asked of the relays at most this long (`LiveShare.added`).
    func followersLog(within seconds: Double) async -> Bool {
        let isHere = await share?.added(within: seconds) ?? true
        await settled()
        return isHere
    }

    /// Read by this iPhone, of its own person. What comes from another Sukrara goes out from there.
    private static func isOwn(_ source: SourceFacts) -> Bool { source.person == .yours && source.kind != .sukrara }
    /// The glucose that is open is this iPhone's own person's, read here: only then may it go to a site, an app or anybody (#402).
    var goesOut: Bool { history != nil && state.isOwn == true && Self.isOwn(state.source) }

    /// The readings that followers get at once: a day and an hour.
    private var forFollowers: [Reading] {
        let from = clock.now.addingTimeInterval(-26 * 3600)
        return readings.all.filter { $0.t >= from }
    }

    /// `id` is open, and it is one's own.
    private func beginSharing(_ id: String) {
        guard let share, let kind = state.source.kind, share.history != id else { return }
        share.begin(id, kind, readings: forFollowers)
        share.why(why)
        share.sensor(sensor)
        parts.pump.tellFollowers()
        shareSettings()
        let theirs = FollowersAlerts(
            of: id, settings: alerts.settings, answered: isAnswered, file: files.followersAlerts, clock: clock,
            wake: makesWake(), zone: zone
        ) { [weak share] in share?.alert($0) }
        theirs.onNote = { [weak self] in
            if self?.share?.facts.followers.isEmpty == false { self?.parts.history.note($0) }
        }
        followersAlerts = theirs
        isAnswered = false
    }

    /// What the rules here heard, and what the person answered, for the same rules as the followers hear them. iOS may start
    /// Sukrara for an answer: it comes before the history is open, and waits for it.
    private func tellFollowersRules(_ news: AlertController.Beside) {
        if let followersAlerts { return followersAlerts.take(news) }
        if case .answered(let side) = news, side != .high { isAnswered = true }
    }

    /// What the rules know now, for a run of them that begins in the middle.
    private var known: [AlertController.Beside] {
        [.heard(.treatments(doses)), .heard(.sensor(toldSensor))]
    }

    private func endSharing() {
        share?.end()
        followersAlerts?.end()
        followersAlerts = nil
        isAnswered = false
    }

    private func shareSettings() { share?.settings(own, ownLook.config) }

    var libreView: any LibreViewUpload { upload ?? noLibreView }
    private let noLibreView = NoLibreView()

    /// The sensor's words go to LibreView only while this iPhone reads it and its history is this iPhone's own person's; beside the Libre
    /// app only what was logged. Another person's from now on: nothing that waited goes any more, not even to an account that may be
    /// theirs (#402).
    private func tellUpload() {
        guard let upload else { return }
        switch state.source.kind {
        case .sensor where goesOut:
            if let worn, let history { return upload.reads(worn, in: history.id) }
        case .libreLinkUp where goesOut:
            if let libreApp, let history { return upload.goesBeside(libreApp, in: history.id) }
        default: break
        }
        upload.readsNone(another: state.source.person == .theirs)
    }

    private func keep(sharing change: @escaping (inout KeptSharing) -> Void) async -> Bool {
        await line.answer(false) { [weak self] in await self?.save(sharing: change) ?? false }
    }

    /// In the line only.
    private func save(sharing change: (inout KeptSharing) -> Void) async -> Bool {
        var next = state.sharing ?? KeptSharing()
        change(&next)
        guard next != (state.sharing ?? KeptSharing()) else { return true }
        let before = state.sharing
        state.sharing = next
        if let secrets = sharingSecrets { LiveShare.keepCopy(next, in: secrets) }
        do { try await kept.save(state) } catch {
            state.sharing = before
            if let secrets = sharingSecrets { LiveShare.keepCopy(before ?? KeptSharing(), in: secrets) }
            return false
        }
        return true
    }

    /// `id`'s entries as followers get them: none unless it is open and one's own.
    private func shared(in id: String) -> [SharedEntry] {
        guard let history, history.id == id, share?.history == id else { return [] }
        return log.entries.map {
            let writers = history.files.log.writers?[$0.id]
            let author = writers?.u == $0.u ? writers?.author : nil
            var entry = $0
            // an account's log calls everything its own: whoever follows would see that you wrote it
            if author != nil { entry.o = .follower }
            return SharedEntry(treatment: entry, creator: writers?.creator, author: author)
        }
    }

    /// The log as the engine asks for it.
    @MainActor private final class HubLog: SharedLog {
        private weak var hub: LiveLogic?
        init(_ hub: LiveLogic) { self.hub = hub }

        @MainActor func changed(in history: String, since: Date) async -> [SharedEntry] {
            hub?.shared(in: history).filter { Double($0.treatment.u) >= since.timeIntervalSince1970 * 1000 } ?? []
        }

        @MainActor func find(_ id: String, in history: String) async -> SharedEntry? {
            hub?.shared(in: history).first { $0.treatment.id == id }
        }

        @MainActor func store(_ entry: SharedEntry, in history: String) async -> Bool {
            guard let hub else { return false }
            return await hub.line.answer(false) { [weak hub] in
                guard let hub, hub.history?.id == history, hub.share?.history == history else { return false }
                let old = hub.shared(in: history).first { $0.treatment.id == entry.treatment.id }?.treatment
                guard TreatmentMerge.winner(old, entry.treatment) == entry.treatment, old != entry.treatment else {
                    return false
                }
                // a site that keeps the log gets it as what is logged here
                hub.tellOutsideIfDue()
                if let answer = await hub.desk.log([entry.treatment]) {
                    guard case .success = answer else { return false }
                    await hub.keepLog { $0.wrote([entry]) }
                    return true
                }
                return (try? await hub.store([entry]).get()) != nil
            }
        }
    }

    // MARK: whose glucose, and from where

    var accounts: any Accounts { desk.accounts }
    var pumps: any Pumps { desk.pumps }

    func choose(_ person: Whose, _ kind: SourceKind) async -> Answer { await told(desk.choose(person, kind)) }
    func lookUp(invite: String) async -> Result<InviteFacts, Refusal> { await told(desk.lookUp(invite: invite)) }
    func open(invite: String) async -> Answer {
        // it may have started the app: the desk begins once what was kept is read
        await settled()
        return await told(desk.open(invite: invite))
    }
    func forgetInvite() async {
        await desk.forgetInvite()
        await settled()
    }
    func join(_ invite: InviteFacts, whose: Whose, as name: String) async -> Answer {
        desk.picture = state.sharing?.picture
        return await told(desk.join(invite, whose: whose, as: name))
    }
    /// The same for whoever follows and for who is followed.
    func set(me: Me) async -> Answer {
        if case .failure(let why) = await sharing.set(me: me) { return .failure(why) }
        return await told(desk.set(me: me))
    }
    func stopFollowing() async -> Answer { await told(desk.stopFollowing()) }
    func scanSensor() async -> Result<ScanOutcome, Refusal> { await told(desk.scanSensor()) }
    func signInToLibreView(email: String, password: String) async -> Answer {
        await told(desk.signInToLibreView(email: email, password: password))
    }
    /// Nothing rings here afterwards: a silent note says so outside until a sensor is scanned or another source chosen.
    func forgetSensor() async -> Answer {
        let answer = await told(desk.forgetSensor())
        if case .success = answer, state.source.lacksSensor {
            alerts.monitoringEnded(
                String(
                    localized:
                        "This iPhone gets no readings, and nothing here warns you of a low, until you scan a sensor."))
        }
        return answer
    }

    /// There is a sensor to forget. iOS may have started the app for just this question.
    func canForgetSensor() async -> Bool {
        await settled()
        return state.source.readsSensor && !state.source.lacksSensor
    }

    /// The state that changed with an answer is told before it.
    private func told<T>(_ answer: T) async -> T {
        await settled()
        return answer
    }

    // MARK: iOS wakes the app

    /// Sukrara is on the screen, or something new came: that it was closed is over (`ClosedNotice`).
    var readsAgain: (() -> Void)?

    /// Somebody's glucose is read here and may ring: closed, that ends, and they have to know. Not without a source or a sensor, after the
    /// sensor's end or once another app has it (opening Sukrara brings neither back), or with the alerts turned off.
    var isCountedOn: Bool {
        history != nil && !state.source.lacksSensor && ![.sensorEnded, .sensorTaken].contains(why.state)
            && alerts.settings.on
    }

    private var isInFront = false
    /// In front, and nobody has touched it since it came there.
    private var isUntouched = false
    private var focus = FocusMoves()
    private var wakes = 0

    /// A sensor wakes the app; anything else is only heard while iOS lets it run, and no data counts only that time.
    private func listen() { clock.hears(isInFront || wakes > 0 || !state.source.mustBeAsked) }

    /// The app came to the front. That is nobody's answer to a very low (contracts/alerts/SPEC.md §4, #372): a call that ends, an
    /// alarm that is stopped or an unlock brings it there too, and iOS doesn't say which it was.
    func cameToFront() {
        isInFront = true
        isUntouched = true
        focus.changed(at: clock.monotonic)
        readsAgain?()
        share?.isInFront = true
        listen()
        desk.look()
        share?.look()
        timeMoved()
        upload?.look()
        parts.cameToFront()
    }

    /// A touch, or a key. The first one since Sukrara came to the front says that somebody is there; later ones are about the app.
    func touched() {
        guard isUntouched else { return }
        isUntouched = false
        opened()
    }

    /// VoiceOver is on something else: that is a touch once it can only have been a person (#411).
    func focusMoved() {
        if isInFront, isUntouched, focus.moved(at: clock.monotonic) { touched() }
    }

    /// The person opened Sukrara by a tap that iOS tells of (`PhoneAlerts.opened`, `AppModel.tellsOpened`), all but the icon: that
    /// answers a very low for the followers. Nothing changes on this iPhone.
    func opened() { tellFollowersRules(.answered(nil)) }

    /// iOS woke the app in the background: looks, waits for something new at most this long, and comes back with everything
    /// on the disk and told outside. Whether a new reading came.
    @discardableResult
    func wake(atMost seconds: Double = 20) async -> Bool { await wake { _ in seconds } }

    /// iOS gives some minutes while the iPhone lies idle. Its own sensor calls once a minute: they are for two calls. A source that must
    /// be asked gets what any wake gives it, which is enough for an answer: after half a minute the rules count it as asked, and *No
    /// Readings* would ring in the night because this iPhone has no network or their phone is off (SPEC §1).
    @discardableResult
    func wakeWhileIdle() async -> Bool { await wake { $0.mustBeAsked ? 20 : 150 } }

    /// `seconds`: asked once it is known what is read, for iOS may have started the app for just this.
    private func wake(atMost seconds: (SourceFacts) -> Double) async -> Bool {
        wakes += 1
        listen()
        defer {
            wakes -= 1
            listen()
        }
        await settled()
        let before = readings.newest?.t
        share?.look()
        await desk.refresh(within: seconds(state.source))
        await settled()
        timeMoved()
        upload?.look()
        await share?.settled()
        await parts.woken()
        return readings.newest?.t != before
    }

    /// The app went to the background: iOS may stop it at any moment now.
    func wentAway() async {
        isInFront = false
        isUntouched = false
        share?.isInFront = false
        listen()
        await desk.rest()
        await settled()
        await parts.wentAway()
    }

    /// All that came so far is handled and on the disk. Half a file's settings may still wait to be put back (`settings`).
    func settled() async {
        await line.settled()
        await parts.pump.care.settled()
    }

    /// As `settled`, and it is known where the glucose comes from, whose it is and what may be added there.
    func begun() async {
        await settled()
        await desk.begun()
        await settled()
    }

    // MARK: telling

    private func tellHistory() {
        tellGlucose()
        tell(.why(why))
        tell(.sensor(sensor))
        tellReadings()
        tellLog()
    }

    private func tellReadings() { tell(.readings(shownReadings)) }

    /// With the imported ones between them: never after the newest, which stays the source's.
    private var shownReadings: [GraphReading] {
        let own = past?.readings ?? readings.graph
        guard !imported.graph.isEmpty, let newest = own.last?.t else { return own }
        let from = clock.now.timeIntervalSince1970 - Readings.span
        return ImportRules.joined(own, imported.graph.filter { $0.t >= from && $0.t < newest }) { $0.t }
    }

    private var shownLog: LogFacts {
        var facts = (past?.log).map(Self.facts) ?? log
        facts.entries += imported.entries
        for id in imported.pumps { facts.locks[id] = .pump }
        return facts
    }

    private func tellGlucose() {
        focus.changed(at: clock.monotonic)
        tell(.glucose(glucose))
    }

    private var glucose: GlucoseFacts {
        // a request that waits beside another source has a name too: it isn't whose glucose this is
        GlucoseFacts(
            whose: state.source.person ?? .yours,
            name: (state.source.isLinked ? link.name : nil) ?? history?.files.log.name,
            firstName: history?.files.log.firstName, history: shown)
    }

    /// What is kept of it is on the screens: whose glucose is read, or what a forgotten sensor left.
    private var shown: String? { history?.id ?? (past == nil ? nil : state.past) }

    private func files(of id: String) async -> OpenHistory<KeptLog>? {
        guard id == shown else { return nil }
        if let history { return history.files }
        return await files.open(id, clock)
    }

    /// What is kept of `id`, with the years its source keeps beside.
    private func store(_ id: String, _ files: OpenHistory<KeptLog>) async -> any ReadingsStoring {
        guard let older = await desk.stored(of: id) else { return files.readings }
        return WithOlder(own: files.readings, older: older)
    }

    func readings(of id: String, from: Date, to: Date) async -> [GraphReading] {
        guard let files = await files(of: id) else { return [] }
        // a trend is worked out from the readings before it
        let stored =
            (try? await store(id, files).load(from: from.addingTimeInterval(-Readings.context), to: to)) ?? []
        let own = await Readings.worked(stored, from: from, files.log.earlier, look.config.usedTrend)
        guard isOwn else { return own }
        let imported = await shelf.readings(from: from.addingTimeInterval(-Readings.context), to: to)
        guard !imported.isEmpty else { return own }
        return ImportRules.joined(own, await Readings.worked(imported, from: from, nil, look.config.usedTrend)) { $0.t }
    }

    func oldestReading(of id: String) async -> Date? {
        guard let files = await files(of: id) else { return nil }
        return [try? await store(id, files).oldest(), isOwn ? await shelf.oldest() : nil].compactMap { $0 }.min()
    }

    // MARK: files

    /// The glucose that shows is the person's own, read here: what was imported is part of it.
    var isOwn: Bool { state.source.person != .theirs && !state.source.isLinked }
    /// Somebody's glucose is here, read now or left by a forgotten sensor.
    var hasHistory: Bool { shown != nil }

    func ownHistory() async -> OwnHistory? {
        await settled()
        await importsShown()
        guard let shown, let files = await files(of: shown) else { return nil }
        return OwnHistory(
            readings: await store(shown, files), log: shownLog, sensor: files.log.sensor, earlier: files.log.earlier,
            isWhole: isOwn, reader: state.source.kind == .careLink ? "carelink" : state.source.kind?.contract ?? "")
    }

    private func forgetImports() { (imported, importsLook) = (.init(), (importsLook.count + 1, nil)) }

    /// Looks up what shows of the imports. In no turn: years of them take a while, and neither the source nor the rules
    /// wait for that. The rules hear nothing of it, not even that they could look again.
    private func lookAtImports() {
        guard isOwn, shown != nil else {
            let had = !imported.isEmpty
            forgetImports()
            (desk.pumps as? any TakesPumpPasts)?.imported([])
            guard had else { return }
            tellReadings()
            return tell(.treatments(shownLog))
        }
        let count = importsLook.count + 1
        let own = (past?.log).map(Self.facts) ?? log
        let (from, trend) = (clock.now.addingTimeInterval(-Readings.span), look.config.usedTrend)
        let work = Task { [weak self, shelf] in
            let found = await shelf.shown(beside: own.entries, from: from, trend)
            let pumps = await shelf.pumps()
            guard let self, importsLook.count == count else { return }
            (desk.pumps as? any TakesPumpPasts)?.imported(pumps)
            guard !(found.isEmpty && imported.isEmpty) else { return }
            imported = found
            tellReadings()
            tell(.treatments(shownLog))
            tellOutside()
        }
        importsLook = (count, work)
    }

    /// Whole imports come or go, their readings of years ago too.
    func changeImports(_ change: (ImportShelf) async -> Answer) async -> Answer {
        let answer = await change(shelf)
        lookAtImports()
        if case .success = answer { tell(.olderReadings) }
        await importsShown()
        return answer
    }

    func importsShown() async { await importsLook.work?.value }

    /// Entries that came from files are changed where they are; nil = these didn't.
    private func logImported(_ entries: [Treatment]) async -> Answer? {
        guard isOwn, !imported.entries.isEmpty, let answer = await shelf.log(entries) else { return nil }
        lookAtImports()
        await importsShown()
        return answer
    }

    /// This iPhone's own settings, also while a followed person's show.
    var ownSettings: OwnSettings {
        OwnSettings(
            look: ownLook, alerts: own, sensorEnd: sensorEnd, pens: doors.pens.settings,
            pump: parts.pump.care.kept,
            uploadsEvery: share?.every, libreViewEvery: upload?.facts.minutes)
    }

    /// All of them from here on, or none. Each is kept in a file of its own, one after the other: those of before are on the disk, whole,
    /// until the last one is, and come back if the app is ended or the disk is full in between. An alert never stays quieter by half a file.
    func set(_ new: OwnSettings) async -> Answer {
        guard await putHalfBack() else { return .failure(.notStored) }
        let before = ownSettings
        do { try await halfFile.save(before) } catch { return .failure(.notStored) }
        guard await keep(new, all: false) else {
            half = before
            await putHalfBack()
            return .failure(.notStored)
        }
        try? await halfFile.save(nil)
        (own, ownLook, sensorEnd) = (new.alerts, new.look, new.sensorEnd)
        applySettings()
        lookChanged()
        tell(.sensorEnd(sensorEnd))
        tellAlerts()
        tellOutside()
        return .success(())
    }

    /// `settings` into the files, other parts' only where they are others; false = not all of them, and the rest wasn't tried. `all`: every
    /// one, whatever seems to be there, and as many as can be.
    private func keep(_ settings: OwnSettings, all: Bool) async -> Bool {
        let each: [() async -> Bool] = [
            { [share] in
                guard let share, let every = settings.uploadsEvery, all || every != share.every else { return true }
                return await share.set(every: every).isKept
            },
            { [upload] in
                guard let upload, let every = settings.libreViewEvery, all || every != upload.facts.minutes else {
                    return true
                }
                return await upload.set(minutes: every).isKept
            },
            { [parts] in
                guard all || settings.pump.checked != parts.pump.care.kept else { return true }
                return await parts.pump.care.set(settings.pump).isKept
            },
            { [parts, doors] in
                guard all || settings.pens != doors.pens.settings else { return true }
                return await parts.pens.set(settings.pens) == nil
            },
            { [self] in (try? alertFile.save(settings.alerts, now: clock.now)) != nil },
            { [lookFile] in (try? await lookFile.save(settings.look)) != nil },
            { [sensorEndFile] in (try? await sensorEndFile.save(settings.sensorEnd)) != nil },
        ]
        var isWhole = true
        for one in each where isWhole || all { isWhole = await one() && isWhole }
        return isWhole
    }

    /// `ownSettings` once nothing of them is half a file's any more, or the disk still can't.
    func settings() async -> OwnSettings {
        await settled()
        await putHalfBack()
        return ownSettings
    }

    /// Half a file was taken: everything as it was before it. false = the disk still can't, and nothing else may be kept over it.
    /// One at a time: whoever comes meanwhile waits for the same. **Never in the line:** the sharing keeps its part in a turn of its own
    /// there, and no reading may wait for a settings file.
    @discardableResult func putHalfBack() async -> Bool {
        if let puttingBack { return await puttingBack.value }
        guard let half else { return true }
        let release = hold("settings")
        let work = Task {
            let isBack = await keep(half, all: true)
            if isBack {
                self.half = nil
                try? await halfFile.save(nil)
            }
            puttingBack = nil
            release()
            return isBack
        }
        puttingBack = work
        return await work.value
    }

    private func tellLog() {
        applyLog()
        tell(.treatments(shownLog))
        upload?.logged(log.entries)
        // one of them may be a copy of what came now
        if !imported.entries.isEmpty { lookAtImports() }
    }

    private func tellAlerts() {
        let now = clock.now
        var facts = AlertFacts(
            alerts, marks: CardAlertsMapping.marks(live), recent: readings.all.suffix(20), shown: look.config.lastShown,
            now: now)
        facts.nightGoesByDay = alerts.mirroring && !own.night.isSet
        guard facts != toldAlerts else { return }
        toldAlerts = facts
        focus.changed(at: clock.monotonic)
        tell(.alerts(facts))
    }

    /// Once everything that has come by now is handled: news come several at once, the reading not always first, and a low doesn't
    /// wait for the widgets.
    private func tellOutsideAfterAll() {
        if outside != nil, outsideDue == nil { outsideDue = hold("outside") }
    }

    private func tellOutsideIfDue() { if outsideDue != nil { tellOutside() } }

    func tellOutside() {
        defer {
            outsideDue?()
            outsideDue = nil
        }
        guard isReady, let outside else { return }
        let facts = OutsideFacts(
            card: .of(
                readings: past == nil ? shownReadings : readings.graph,
                treatments: past == nil ? shownLog.entries.filter { !$0.del } : live, sensor: sensor,
                alerts: toldAlerts?.card ?? .none, why: why, pump: pump, params: parts.pump.care.params(look.config),
                now: clock.now),
            newest: readings.newest, why: why, alerts: toldAlerts ?? AlertFacts(), glucose: glucose, look: look,
            sensor: state.source.readsSensor && why.state != .sensorTaken ? sensor : nil,
            sensorEnd: sensorEnd, night: (own.night.from, own.night.to), pumpCare: parts.pump.care.telling(),
            ownSensor: state.source.readsSensor)
        outside.show(facts)
        parts.shown(facts)
    }
}

/// One thing after the other, in the order they came. It begins in the turn after the first one came, with all that came by then.
final class Line {
    private var work: [@MainActor () async -> Void] = []
    /// The one being done counts too.
    private var waiting = 0
    private var idle: (() -> Void)?
    private var isGoing = false
    private var isStopped = false

    /// Something is being done, or waits for it.
    private var isBusy: Bool { waiting > 0 }

    /// The task that does the work, while it does.
    private var worker: Int?
    private static var task: Int? { withUnsafeCurrentTask { $0?.hashValue } }
    /// Whoever asks is part of what is being done: waiting for a turn it would wait for itself, for ever, and no reading would be judged any
    /// more.
    private var isInTurn: Bool { worker != nil && worker == Self.task }

    /// `idle`: each time nothing waits any more.
    func start(idle: @escaping () -> Void) {
        guard self.idle == nil else { return }
        self.idle = idle
        go()
    }

    func add(_ one: @escaping @MainActor () async -> Void) {
        guard !isStopped else { return }
        waiting += 1
        work.append(one)
        go()
    }

    private func go() {
        guard let idle, !isGoing, !work.isEmpty else { return }
        isGoing = true
        // whoever added it: a reading isn't handled in passing
        Task(priority: .userInitiated) {
            worker = Self.task
            while !work.isEmpty {
                await work.removeFirst()()
                waiting -= 1
                if waiting == 0 { idle() }
            }
            worker = nil
            isGoing = false
        }
    }

    /// Waits for its turn, does `one` and gives what it said; `stopped` when the line ended before. Asked in a turn, it is part of that one.
    func answer<T: Sendable>(_ stopped: T, _ one: @escaping @MainActor () async -> T) async -> T {
        if isInTurn { return await one() }
        guard !isStopped else { return stopped }
        return await withCheckedContinuation { said in add { said.resume(returning: await one()) } }
    }

    /// All that came so far is done; in a turn that can't be waited for.
    func settled() async {
        guard !isInTurn else { return }
        repeat { await answer(()) {} } while isBusy && !isStopped
    }

    /// What came before is still done.
    func stop() { isStopped = true }
}

extension SourceKind {
    /// How late it brings a reading (contracts/sources, `delay_s`).
    nonisolated var delay: TimeInterval {
        let theirs: SukraraCore.SourceKind? =
            switch self {
            case .sensor: nil
            case .libreLinkUp: .libreLinkUp
            case .dexcomShare: .dexcomShare
            case .careLink: .miniMed
            case .nightscout: .nightscout
            case .lanJuggluco: .lanJuggluco
            case .sukrara: .sukrara
            }
        return TimeInterval(theirs?.delaySeconds ?? 60)
    }
}

extension SensorInfo {
    /// Its end, planned or said, is behind it.
    nonisolated fileprivate func isOver(at now: Date) -> Bool { min(end, endedAt ?? end) <= now.timeIntervalSince1970 }
}

extension Answer {
    fileprivate var isKept: Bool { if case .success = self { true } else { false } }
}
