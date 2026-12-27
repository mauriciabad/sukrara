// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Observation
import SukraraAlerts
import SukraraCore
import SukraraGraph

/// What was being done when something failed.
nonisolated enum Doing: Equatable, Sendable {
    case log, undo, mute, unmute, repeating, settings, choose, invite, picture, follow, stopFollowing, scan, signIn,
        signOut, inviteSomeone, allow, dontAllow, stopSharing, sharing, uploading, takeOver
    /// A package's, by the title of what didn't work: "Not Sent".
    case other(LocalizedStringResource)
}

/// Something asked for that wasn't done: a page shows it as an alert.
nonisolated struct Problem: Equatable, Sendable {
    var doing: Doing
    var why: Refusal
}

/// The log's last change made here, for *Undo*.
nonisolated struct LogChange: Equatable, Identifiable, Sendable {
    enum Kind: Equatable, Sendable { case added, edited, deleted }

    let id: UUID
    /// When it was made.
    let at: Date
    var kind: Kind
    /// The entries as they were before (edited, deleted) or as they were added.
    var entries: [Treatment]

    init(_ kind: Kind, _ entries: [Treatment]) {
        id = UUID()
        at = .now
        self.kind = kind
        self.entries = entries
    }

    /// The versions that take the change back, written at `ms` (epoch ms), always newer than what they replace.
    func undone(at ms: Int64) -> [Treatment] {
        entries.map { entry in
            var back = entry
            back.u = max(ms, entry.u + 2)
            back.del = kind == .added
            return back
        }
    }
}

/// THE model of the screens: the logic's states as they came, and what a person can ask for. It decides nothing about
/// alerts and stores nothing.
@Observable
final class AppModel {
    private(set) var isReady = false
    private(set) var glucose = GlucoseFacts()
    private(set) var why = WhyFacts()
    private(set) var readings: [GraphReading] = []
    private(set) var sensor: SensorInfo?
    private(set) var pump = PumpState.none
    /// Newest first, without the deleted ones.
    private(set) var treatments: [Treatment] = []
    private(set) var locks: [String: LogFacts.Lock] = [:]
    private(set) var alerts = AlertFacts()
    private(set) var link = LinkFacts()
    private(set) var source = SourceFacts()
    private(set) var accounts = AccountFacts()
    /// Following a Sukrara: all that was logged there is here. False after a start, sleep or a lost connection until it has come.
    private(set) var hasTheirLog = false
    /// Which pump is used, whose it is, and why it doesn't show.
    private(set) var pumpUse = PumpFacts()
    private(set) var look = LookFacts()
    private(set) var sensorEnd = SensorEndSettings()
    /// `Fact.unread`.
    private(set) var cannotReadFile = false
    /// Who follows you; nil = this version can't share.
    private(set) var sharing: SharingFacts?
    /// nil = this build can't send to LibreView.
    private(set) var libreView: LibreViewFacts?
    /// The links of the invites that wait, to show one again.
    var inviteLinks: [SentInvite.ID: URL] { sharing?.links ?? [:] }
    /// The notification about someone who asks was tapped: home goes to it once it is known.
    var opensSharing = false { didSet { if opensSharing { fileDesk?.stepAside() } } }
    /// Who asks is told outside the app too, but not the one that a page in front shows (`shown`).
    @ObservationIgnored var tellsSharing: ((_ facts: SharingFacts, _ shown: Set<FollowRequest.ID>) -> Void)?
    /// A link opened Sukrara, so a person tapped: it answers a very low for the followers.
    @ObservationIgnored var tellsOpened: (() -> Void)?
    @ObservationIgnored var asksInFront = AsksInFront()
    private(set) var phone = PhoneFacts(isKnown: false) { didSet { turnPage() } }
    /// iOS told what it allows, or didn't in time: a first start that was ended goes on by it.
    private(set) var knowsPhone = false
    /// What *Undo* under the log's title takes back; it leaves by itself.
    private(set) var change: LogChange?
    /// The carbs logged in one tap during a low: that block has their *Undo*, for as long as it shows; afterwards it is
    /// under the log's title too.
    private(set) var oneTap: LogChange?
    /// The last change whose *Undo* line has left: a shake still takes it back.
    private(set) var past: LogChange?

    /// *Treatment* was chosen on an alert's notification: the form opens at what answers it.
    var answersAlert: TreatmentKind? { didSet { if answersAlert != nil { fileDesk?.stepAside() } } }
    /// *Forget This Sensor* was chosen on one: home asks, as wherever else it is chosen.
    var asksToForgetSensor = false { didSet { if asksToForgetSensor { fileDesk?.stepAside() } } }

    /// A link was opened, and what it leads to isn't known yet or couldn't be used.
    private var opening: OpenedInvite?
    @ObservationIgnored private var lookUp: Task<Void, Never>?
    /// The pages of another source are open: they go on with an opened invite themselves.
    @ObservationIgnored var isChangingSource = false

    /// Where home's graph looks.
    @ObservationIgnored let graph: GraphLook

    @ObservationIgnored let logic: any Logic
    @ObservationIgnored let device: any Phone
    @ObservationIgnored private let clock: () -> Date

    init(logic: any Logic, phone: any Phone, clock: @escaping () -> Date = { Date.now }) {
        self.logic = logic
        graph = GraphLook(
            stored: { await logic.readings(of: $0, from: $1, to: $2) },
            oldest: { await logic.oldestReading(of: $0) })
        device = phone
        self.clock = clock
        self.phone.setUp = phone.isSetUp
        turnPage()
        logic.start { [weak self] in self?.take($0) }
    }

    var now: Date { clock() }
    /// The history and the settings as files.
    var fileDesk: FileDesk? { logic.fileDesk }
    /// What the packages add: `doors.pump`.
    var doors: Doors { logic.doors }
    /// A CSV or a settings file, chosen here or opened with Sukrara. While an alert rings it waits: nothing covers that. It is
    /// no answer to a very low (`tellsOpened`): AirDrop from one's own Mac opens one with nobody there.
    func open(file: URL) { fileDesk?.open(file, aside: !ringing.isEmpty) }
    /// Why no history can be imported now; nil = it can. Told anew when the source changes.
    var importRefusal: ImportRefusal? {
        _ = (source, glucose)
        return fileDesk?.refusal
    }
    /// What the sheet shows. Not before the page is known: the file may have started the app, and an alert may ring.
    var shownFile: ImportRun? { isReady && fileDesk?.isAside == false ? fileDesk?.incoming : nil }
    /// The alerts that ring now: a quiet one doesn't.
    var ringing: Set<AlertKind> {
        guard alerts.rules.on, alerts.muteAll?.isOver(at: now) ?? true else { return [] }
        return Set(alerts.active.map(\.kind).filter { alerts.quiet($0, at: now) == nil })
    }
    /// `ringing` when the alerts were last told. Asked later it would be another: a mute ends by itself.
    @ObservationIgnored private var rang: Set<AlertKind> = []

    private func take(_ fact: Fact) {
        switch fact {
        case .glucose(let it): glucose = it
        case .why(let it): why = it
        case .readings(let it):
            readings = it
            graph.take(it, of: glucose.history)
        case .olderReadings: graph.olderChanged()
        case .sensor(let it): sensor = it
        case .pump(let it): pump = it
        case .pumpUse(let it): pumpUse = it
        case .treatments(let it):
            treatments = it.entries.filter { !$0.del }.sorted { ($0.t, $0.u) > ($1.t, $1.u) }
            locks = it.locks
            graph.take(CardData.marks(treatments))
            // deleted or changed since, here or on another device: there is nothing left to take back
            if let tap = oneTap, !tap.entries.allSatisfy(isInLog) { oneTap = nil }
            if let past, past.kind == .added, !past.entries.allSatisfy(isInLog) { self.past = nil }
        case .alerts(let it):
            alerts = it
            let before = rang
            rang = ringing
            if !rang.isSubset(of: before) { fileDesk?.stepAside() }
        case .link(let it): link = it
        case .source(let it): source = it
        case .accounts(let it): accounts = it
        case .theirLog(let isRead): hasTheirLog = isRead
        case .look(let it):
            if it.config.usedTrend != look.config.usedTrend { graph.trendChanged() }
            look = it
        case .sensorEnd(let it): sensorEnd = it
        case .unread(let it): cannotReadFile = it
        case .libreView(let it): libreView = it
        case .sharing(let it):
            sharing = it
            tellsSharing?(it, Set(it.requests.filter { asksInFront.shows($0) }.map(\.id)))
        case .ready: isReady = true
        }
        turnPage()
    }

    private func isInLog(_ entry: Treatment) -> Bool {
        treatments.contains { $0.id == entry.id && $0.a == entry.a }
    }

    // MARK: What the screens put together

    private(set) var page = AppPage.start

    private func turnPage() {
        let next = AppPage.of(
            isReady: isReady, why: why.state, source: source, link: link, phone: phone, before: page)
        if next != page { page = next }
    }

    /// Someone else's glucose. Your own from your other phone isn't.
    var isFollowing: Bool { glucose.whose == .theirs }
    /// More of the log may come at any moment: an empty one isn't *nothing logged*.
    var isLogOnItsWay: Bool { source.kind == .sukrara && !hasTheirLog }

    /// What *Where Alerts Ring* does to the alerts now (SPEC §2): as they are set while its answer doesn't hold.
    var ringPreset: RingPreset {
        pumpCare?.holds(alerts.rules, at: .now) == true ? alerts.rules.preset : .asSet
    }

    /// Whom this phone follows, in the words of `Words.person`.
    var followed: Followed { Followed(whose: glucose.whose, name: glucose.name) }
    /// The same where a voice says it.
    var followedAloud: Followed { Followed(whose: glucose.whose, name: spokenName) }

    /// Why this phone can't write in the log it shows; nil = it can.
    var logLock: LogLock? {
        if why.state == .noLogic { return .noLogic }
        if source.lacksSensor { return .noSensor }
        return source.isLinked && !link.canWrite ? .notAllowed(followed) : nil
    }

    var canLog: Bool { logLock == nil }

    /// The last thing logged here that is still offered to be undone, and when that was done: the graph goes there. Nothing for
    /// what was deleted or taken back: there is no mark to look at.
    var logged: Logged? {
        [change, oneTap].compactMap(\.self).max { $0.at < $1.at }.flatMap { change in
            guard change.kind != .deleted, let entry = treatments.first(where: { $0.id == change.entries.last?.id })
            else { return nil }
            return Logged(t: TimeInterval(entry.t), at: change.at)
        }
    }

    struct Logged: Equatable {
        let t: TimeInterval
        let at: Date
    }

    /// What a shake takes back: the newest one.
    var lastChange: LogChange? { [change, oneTap, past].compactMap(\.self).max { $0.at < $1.at } }

    /// Carbs in one tap: only where they are your own. On a follower's phone they would log for someone else.
    var logsInOneTap: Bool { !isFollowing && canLog }

    /// Why this phone can't change `entry`; nil = it can.
    func lock(_ entry: Treatment) -> LogLock? { logLock ?? locks[entry.id].map(LogLock.entry) }

    /// The card's whole input at `now`.
    func card(at now: Date) -> CardData {
        CardData.of(
            readings: readings, treatments: treatments, sensor: sensor, alerts: alerts.card, why: why, pump: pump,
            params: pumpCare?.params(look.config) ?? PumpParams(), now: now)
    }

    /// The reading nearest to `entry`, at most 15 min away.
    func reading(at entry: Treatment) -> GraphReading? {
        let t = TimeInterval(entry.t)
        // readings come oldest first
        var low = 0
        var high = readings.count
        while low < high {
            let middle = (low + high) / 2
            if readings[middle].t < t { low = middle + 1 } else { high = middle }
        }
        let near = [low - 1, low].filter(readings.indices.contains).map { readings[$0] }
        return near.min { abs($0.t - t) < abs($1.t - t) }.flatMap { abs($0.t - t) <= 15 * 60 ? $0 : nil }
    }

    // MARK: The log

    private var stamp: Int64 { Int64(now.timeIntervalSince1970 * 1000) }
    private var origin: Treatment.Origin { source.isLinked ? .follower : .phone }

    /// New entries, all at `t` (epoch s).
    func add(_ entries: [(kind: Treatment.Kind, amount: Double, note: String)], at t: Int64) async -> Problem? {
        if case .failure(let failure) = await add(made(entries, at: t)) { return failure.problem }
        return nil
    }

    /// The same, before anybody stores them: each has its id from here on.
    func made(_ entries: [(kind: Treatment.Kind, amount: Double, note: String)], at t: Int64) -> [Treatment] {
        entries.map { Treatment(k: $0.kind, a: $0.amount, t: t, n: $0.note, u: stamp, o: origin) }
    }

    /// Those said to Siri or typed at an alert (`QuickLog`), each at its own time and with its id from the yes on.
    func add(quick entries: [Treatment]) async -> Result<LogChange, Problem.Error> {
        await add(
            entries.map {
                var entry = $0
                entry.o = origin
                return entry
            })
    }

    func add(_ new: [Treatment]) async -> Result<LogChange, Problem.Error> {
        if let problem = problem(.log, await logic.log(new)) { return .failure(Problem.Error(problem: problem)) }
        let added = LogChange(.added, new)
        change = added
        return .success(added)
    }

    /// *15g carbs* in a low's block: saved at once.
    func logCarbs(_ grams: Double) async -> Problem? {
        let entry = Treatment(k: .carbs, a: grams, t: Int64(now.timeIntervalSince1970), u: stamp, o: origin)
        if let problem = problem(.log, await logic.log([entry])) { return problem }
        oneTap = LogChange(.added, [entry])
        return nil
    }

    func edit(_ old: Treatment, to new: Treatment) async -> Problem? {
        var entry = new
        entry.u = max(stamp, old.u + 1)
        if let problem = problem(.log, await logic.log([entry])) { return problem }
        change = LogChange(.edited, [old])
        return nil
    }

    func delete(_ entry: Treatment) async -> Problem? {
        var gone = entry
        gone.del = true
        gone.u = max(stamp, entry.u + 1)
        if let problem = problem(.log, await logic.log([gone])) { return problem }
        change = LogChange(.deleted, [entry])
        return nil
    }

    /// Takes `change` back. It stays offered when that fails.
    func undo(_ change: LogChange) async -> Problem? {
        if let problem = problem(.undo, await logic.log(change.undone(at: stamp))) { return problem }
        forget(change)
        if past?.id == change.id { past = nil }
        return nil
    }

    /// The time of its *Undo* line is over.
    func fade(_ change: LogChange) {
        forget(change)
        if past.map({ $0.at < change.at }) ?? true { past = change }
    }

    private func forget(_ change: LogChange) {
        if self.change?.id == change.id { self.change = nil }
        if oneTap?.id == change.id { oneTap = nil }
    }

    // MARK: Alerts

    func mute(_ side: AlertSide, minutes: Int) async -> Problem? {
        problem(.mute, await logic.mute(side, minutes: minutes))
    }
    func unmute(_ side: AlertSide) async -> Problem? { problem(.unmute, await logic.unmute(side)) }
    func repeatLess(_ side: AlertSide) async -> Problem? { problem(.repeating, await logic.repeatLess(side)) }
    func repeatAsUsual(_ side: AlertSide) async -> Problem? { problem(.repeating, await logic.repeatAsUsual(side)) }
    func muteAll(_ mute: MuteAll) async -> Problem? { problem(.mute, await logic.muteAll(mute)) }
    func unmuteAll() async -> Problem? { problem(.unmute, await logic.unmuteAll()) }
    /// The rules this iPhone would alert by with `alerts` set.
    func inForce(_ alerts: AlertSettings) -> AlertSettings { logic.inForce(alerts) }
    /// All that `new`, a file's settings or those from before one, makes quieter on this iPhone, now and later.
    func quieter(with new: OwnSettings) -> QuieterFile {
        guard let desk = fileDesk else { return QuieterFile() }
        // the followed person's may change while it is read
        _ = alerts
        return QuieterFile(
            from: desk.settings, to: new, alarmsAllowed: phone.alarms != .denied, inForce: desk.inForce)
    }
    /// `new` changes what the phones of your followers alert by: of those who chose your settings.
    func reachesFollowers(_ new: OwnSettings) -> Bool {
        guard let desk = fileDesk, let sharing, !sharing.followers.isEmpty else { return false }
        return switch sharing.state {
        // the switch is off: they get them with everything else, at *On*
        case .sharing, .elsewhere: desk.settings.alerts.asFollowed != new.alerts.asFollowed
        case .starting, .notYours, .never, .unreadable, .older: false
        }
    }
    func set(alerts: AlertSettings) async -> Problem? { problem(.settings, await logic.set(alerts: alerts)) }
    func set(look: LookFacts) async -> Problem? { problem(.settings, await logic.set(look: look)) }
    func set(sensorEnd: SensorEndSettings) async -> Problem? {
        problem(.settings, await logic.set(sensorEnd: sensorEnd))
    }

    // MARK: Whose glucose, and from where

    func choose(_ person: Whose, _ kind: SourceKind) async -> Problem? {
        problem(.choose, await logic.choose(person, kind))
    }
    func lookUp(invite: String) async -> Result<InviteFacts, Problem.Error> {
        await logic.lookUp(invite: invite).mapError { Problem.Error(problem: Problem(doing: .invite, why: $0)) }
    }
    /// The invite of a link that was opened, until it is answered: whatever page there is shows it. Only once the page is
    /// known: a link may have started the app.
    var openedInvite: OpenedInvite? { isReady ? opening ?? link.opened.map(OpenedInvite.found) : nil }
    /// A link of Sukrara's was opened, maybe the one that started the app. The Live Activity's and the widgets' says no more than that
    /// somebody tapped them.
    func open(_ url: URL) {
        tellsOpened?()
        guard url.isInvite else { return }
        fileDesk?.stepAside()
        // tapped twice: its page is there, and what was typed on it stays
        if case .found(let shown)? = openedInvite, shown.link.inviteCode == url.absoluteString.inviteCode { return }
        lookUp?.cancel()
        opening = .lookingUp
        lookUp = Task {
            let answer = await logic.open(invite: url.absoluteString)
            guard !Task.isCancelled else { return }
            opening = problem(.invite, answer).map(OpenedInvite.failed)
        }
    }
    func forgetInvite() async {
        lookUp?.cancel()
        opening = nil
        await logic.forgetInvite()
    }
    /// What the first start's way goes by.
    var wayFacts: StartWay.Facts {
        StartWay.Facts(
            isKnown: isReady && knowsPhone, invite: openedInvite, asked: asked, source: source, phone: phone)
    }
    /// The page that looks it up was left.
    func leaveOpenedInvite() {
        if opening != nil { Task { await forgetInvite() } }
    }
    /// Why it can't be used was read. The alert also goes when another link is tapped: that one is looked up.
    func closeInviteProblem() {
        if case .failed? = opening { leaveOpenedInvite() }
    }
    func join(_ invite: InviteFacts, whose: Whose, as name: String) async -> Problem? {
        // begun, it is finished: its page goes with the request, and would take the rest of the work with it
        problem(.follow, await Task { await logic.join(invite, whose: whose, as: name) }.value)
    }
    func question(_ invite: InviteFacts) -> InviteQuestion { .of(invite, link, source) }
    /// Who is followed or was asked, once it is the source too, now or next; nil = nobody.
    var asked: String? {
        guard source.isLinked || source.next == .sukrara else { return nil }
        return switch link.state {
        case .requested, .following: link.of ?? ""
        case .none, .declined, .revoked, .inviteUsed, .inviteExpired, .broken: nil
        }
    }
    func signIn(_ login: SourceLogin) async -> Result<SignedIn, SignInTrouble> { await logic.accounts.signIn(login) }
    func signInAgain(_ kind: SourceKind) async -> Result<SignedIn, SignInTrouble> {
        await logic.accounts.signInAgain(kind)
    }
    func read(_ person: Account.Person, from kind: SourceKind) async -> Problem? {
        problem(.choose, await logic.accounts.read(person, from: kind))
    }
    func retry(_ kind: SourceKind) { logic.accounts.retry(kind) }
    /// Which pump, whose, and Medtrum's account.
    var pumps: any Pumps { logic.pumps }
    func tellJuggluco(_ ask: JugglucoAsk) async { await logic.accounts.tellJuggluco(ask) }
    var foundJuggluco: FoundJuggluco? { logic.accounts.foundJuggluco }
    func signOut(_ kind: SourceKind) async -> Problem? { problem(.signOut, await logic.accounts.signOut(kind)) }
    func keepCurrentSource() async -> Problem? { problem(.choose, await logic.accounts.keepCurrent()) }
    func delete(_ kept: KeptPerson) async { await logic.accounts.delete(kept) }
    func stopFollowing() async -> Problem? { problem(.stopFollowing, await logic.stopFollowing()) }
    func scanSensor() async -> Result<ScanOutcome, Problem.Error> {
        await logic.scanSensor().mapError { Problem.Error(problem: Problem(doing: .scan, why: $0)) }
    }
    func signInToLibreView(email: String, password: String) async -> Problem? {
        problem(.signIn, await logic.signInToLibreView(email: email, password: password))
    }
    func forgetSensor() async -> Problem? { problem(.choose, await logic.forgetSensor()) }

    // MARK: Your glucose and treatments, for your clinic

    /// Signed in, it is on: that is what the person signs in for.
    func signInToUpload(email: String, password: String) async -> Problem? {
        if let problem = problem(.signIn, await logic.libreView.signIn(email: email, password: password)) {
            return problem
        }
        return await set(uploading: true)
    }
    func set(uploading isOn: Bool) async -> Problem? { problem(.uploading, await logic.libreView.set(on: isOn)) }
    func takeOverUpload() async -> Problem? { problem(.takeOver, await logic.libreView.takeOver()) }
    func sendEarlier() async -> Problem? { problem(.uploading, await logic.libreView.sendEarlier()) }
    func sendAgain() async -> Problem? { problem(.uploading, await logic.libreView.sendAgain()) }
    func set(sends: LibreViewFacts.Choice) async -> Problem? {
        problem(.uploading, await logic.libreView.set(sends: sends))
    }
    func set(uploadMinutes minutes: Double) async -> Problem? {
        problem(.uploading, await logic.libreView.set(minutes: minutes))
    }
    /// Off first: without an account it would stay on and ask for one.
    func signOutOfUpload() async -> Problem? {
        if let problem = await set(uploading: false) { return problem }
        return problem(.signOut, await logic.libreView.signOut())
    }

    // MARK: Your own glucose, for others

    /// `name`: how they see you, when it was never said.
    func inviteSomeone(label: String, canAdd: Bool, name: String?) async -> Result<SentInvite, Problem.Error> {
        if let name, let problem = await set(me: Me(name: name)) { return .failure(Problem.Error(problem: problem)) }
        return await logic.sharing.invite(label: label, canAdd: canAdd)
            .map(\.invite)
            .mapError { Problem.Error(problem: Problem(doing: .inviteSomeone, why: $0)) }
    }
    func allow(_ request: FollowRequest, canAdd: Bool, code: String?) async -> Problem? {
        problem(.allow, await logic.sharing.allow(request.id, canAdd: canAdd, code: code))
    }
    func deny(_ request: FollowRequest) async -> Problem? {
        problem(.dontAllow, await logic.sharing.deny(request.id))
    }
    func remove(_ follower: Follower) async -> Problem? {
        problem(.stopSharing, await logic.sharing.remove(follower.id))
    }
    func set(canAdd: Bool, for follower: Follower) async -> Problem? {
        problem(.sharing, await logic.sharing.set(canAdd: canAdd, for: follower.id))
    }
    /// How the others see you, whoever follows and whoever is followed.
    func set(me: Me) async -> Problem? { problem(.sharing, await logic.set(me: me)) }
    func set(sharing isOn: Bool) async -> Problem? { problem(.sharing, await logic.sharing.set(on: isOn)) }
    func stopSharing() async -> Problem? { problem(.stopSharing, await logic.sharing.stop()) }
    func shareFromHere() async -> Problem? { problem(.sharing, await logic.sharing.goOn()) }
    func sawWhoLeft() async { if sharing?.left.isEmpty == false { await logic.sharing.sawWhoLeft() } }
    func forgetLost() async { await logic.sharing.forgetLost() }
    func recoveryCode(password: String) async -> String? { await logic.sharing.recoveryCode(password: password) }
    func codeIsKept() async { await logic.sharing.codeIsKept() }
    func set(uploadsEvery minutes: Int) async -> Problem? {
        problem(.sharing, await logic.sharing.set(every: minutes))
    }
    func set(inCloud: Bool) async -> Problem? { problem(.sharing, await logic.sharing.set(inCloud: inCloud)) }
    func bring(_ with: BringWith, replaces: Bool) async -> Result<Int, NotBrought> {
        await logic.sharing.bring(with, replaces: replaces)
    }
    func startSharingAnew() async -> Problem? { problem(.sharing, await logic.sharing.startAnew()) }
    func cancelReplace() { logic.sharing.cancelReplace() }
    func goOnWithOlderList() async -> Problem? { problem(.sharing, await logic.sharing.goOnWithOlderList()) }

    // MARK: The phone

    /// iOS never tells when a permission changes: asked at the start and each time the app comes to the front.
    func readPhone() async {
        // seen once, just after iOS had started: it never answered
        let late = Task { [weak self] in
            try? await Task.sleep(for: .seconds(4))
            guard !Task.isCancelled, let self, !knowsPhone else { return }
            phone.setUp = device.isSetUp
            knowsPhone = true
        }
        defer { late.cancel() }
        phone = await device.facts()
        knowsPhone = true
    }

    func askToAlert(bluetooth: Bool) async {
        await device.askToAlert(bluetooth: bluetooth)
        await readPhone()
    }

    func tryAlert(_ kind: AlertKind, isAlarm: Bool, by rules: AlertSettings) async {
        await device.tryAlert(kind, isAlarm: isAlarm, by: rules)
    }
    func stopTryingAlert() { device.stopTryingAlert() }

    func finishSetUp() async {
        device.finishSetUp()
        await readPhone()
    }

    func problem(_ doing: Doing, _ answer: Answer) -> Problem? {
        if case .failure(let why) = answer { Problem(doing: doing, why: why) } else { nil }
    }
}

/// What a link that was opened leads to.
nonisolated enum OpenedInvite: Equatable, Sendable {
    case lookingUp
    case found(InviteFacts)
    case failed(Problem)
}

nonisolated extension URL {
    /// `https://sukrara.mauri.app/join#…`, or the app's own `sukrara:join#…` that the web page has, and any other `sukrara:`
    /// link: a broken one is told too. Whether an invite is in it is known when it is looked up.
    var isInvite: Bool {
        // not `path()`: iOS hands over an `NSURL`, whose path is empty in a link without "//"
        let parts = URLComponents(url: self, resolvingAgainstBaseURL: false)
        return switch parts?.scheme {
        // the other places the Mac's widget opens (`SukraraIDs.Link`)
        case SukraraIDs.urlScheme: !["open", "treatment"].contains(parts?.host)
        case "https": "applinks:\(parts?.host ?? "")" == SukraraIDs.associatedDomain && parts?.path == "/join"
        default: false
        }
    }
}

nonisolated extension String {
    /// An invite's own part, the same in both forms of its link.
    var inviteCode: Substring? { split(separator: "#", maxSplits: 1).dropFirst().first }
}

/// Whom this phone follows: someone, or you on your other phone.
nonisolated struct Followed: Hashable, Sendable {
    var whose: Whose
    /// Theirs; nil = not known yet.
    var name: String?
}

/// Why this phone can't write in the log, or change one entry of it.
nonisolated enum LogLock: Equatable, Sendable {
    case noLogic
    /// The log belongs to the readings, and there is no sensor to give any.
    case noSensor
    case notAllowed(Followed)
    case entry(LogFacts.Lock)
}

extension Problem {
    /// `Result` wants an `Error`.
    nonisolated struct Error: Swift.Error { var problem: Problem }
}
