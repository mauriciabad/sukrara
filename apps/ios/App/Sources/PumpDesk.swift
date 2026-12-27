// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraShare

/// What is kept of the pump for the next start (`pump.json`).
nonisolated struct PumpChoice: Codable, Equatable, Sendable {
    /// `PumpSystem`'s stored answer: "" = not answered, `none` = no pump.
    var pump = ""
    /// What was said of a pump that can't say whose it is, by its id.
    var whose: [String: WhosePump] = [:]
}

/// THE one place that knows of pumps: the shared `PumpHub` with every pump source an iPhone has (CareLink's, EasyView's, the
/// Nightscout site's, the followed Sukrara's), their stores, which pump is used and whose it is. It hears the same news as the
/// hub (`hears`), so what it tells is always about the glucose that shows; the rule of whose pump shows is `PumpPerson`'s.
final class PumpDesk: Pumps, TakesPumpPasts {
    /// A source in the hub, until `leave`.
    private struct Feed {
        let mark: UUID
        let into: AsyncStream<PumpUpdate>.Continuation
        let task: Task<Void, Never>
    }

    private let clock: any TimeSource
    private var file: KeptFile<PumpChoice>
    private let kept: URL
    private let easyView: any EasyViewSourcing
    /// The rows of every pump but CareLink's, which are in their person's own history (`KeptHistory`).
    private let store: PumpFileStore
    private var ownStores: [String: PumpFileStore] = [:]

    private var tell: ((SourceNews) -> Void)?
    private var choice = PumpChoice()
    private var tasks: [Task<Void, Never>] = []

    /// Whose glucose shows, as the source's news said it.
    private var source = SourceFacts()
    private var history: String?
    private var name: String?
    /// The Nightscout site read, its root.
    private var site: String?

    private var hub = PumpHub()
    private var feeds: [String: Feed] = [:]
    /// The last feed of each id, which may still be storing.
    private var ending: [String: Task<Void, Never>] = [:]
    private var told: (state: PumpState?, facts: PumpFacts?) = (nil, nil)
    /// The sources that said something in this run: what is only kept of a past one answers nothing.
    private var spoke: Set<String> = []

    private var care = CareLinkSnapshot.off
    private var careOf: (history: String, seq: Int)?
    private var easy = EasyViewSnapshot.off
    private var easyOf: (id: String, seq: Int)?
    private var easyWork: Task<Void, Never>?
    private var isAsking = false
    private var asked = Date.distantPast
    /// The pumps in the hub that came with imports.
    private var pasted: Set<String> = []
    private var nightscout: (info: PumpSourceInfo, updates: Task<Void, Never>)?
    private var followed: (info: PumpSourceInfo, newest: PumpUpdate)?

    init(places: SourcePlaces, clock: any TimeSource) {
        self.clock = clock
        let support = places.paths.appSupport
        file = .json(support.appending(path: "pump.json", directoryHint: .notDirectory))
        kept = places.paths.kept
        store = PumpFileStore(directory: support.appending(path: "pump", directoryHint: .isDirectory), clock: clock)
        easyView = EasyViewPumpSource.files(
            directory: support.appending(path: "easyview", directoryHint: .isDirectory), secrets: places.secrets,
            http: places.easyView)
    }

    private var now: Int64 { Int64(clock.now.timeIntervalSince1970) }

    // MARK: Starting

    /// Once the files can be read. `follower`: the pump of whoever is followed.
    func start(_ follower: FollowerRuntime, telling tell: @escaping (SourceNews) -> Void) {
        choice = file.read(now: clock.now) ?? PumpChoice()
        self.tell = tell
        tasks = [
            Task { [weak self, easyView] in
                for await snapshot in await easyView.snapshots() { self?.hears(easyView: snapshot) }
            },
            Task { [weak self, follower] in
                for await message in await follower.pump() { self?.hears(followed: message) }
            },
            Task { [weak self] in await self?.bringBack() },
        ]
    }

    /// The sources that were in the hub when the app was ended come back from the disk before they speak.
    private func bringBack() async {
        for info in (try? await store.attached()) ?? [] where feeds[info.id] == nil {
            let rows = try? await store.replay(info.id, now: now)
            guard tell != nil, feeds[info.id] == nil else { continue }
            hub.seed(info, rows, now: now)
        }
        publish()
    }

    func end() async {
        tell = nil
        tasks.forEach { $0.cancel() }
        nightscout?.updates.cancel()
        feeds.values.forEach { $0.into.finish() }
        await easyWork?.value
        await easyView.set(on: false)
    }

    // MARK: Whose glucose shows

    /// What the hub was just told.
    func hears(_ news: SourceNews) {
        if file.look(now: clock.now), let was = file.owed {
            choice = .joined(was, choice)
            file.taken()
            follow()
        }
        switch news {
        case .source(let now):
            source = now
            follow()
        case .history(let id):
            // another person: the hub has let go of the pump, and it is told anew
            if id != history { name = nil }
            history = id
            told.state = nil
            follow()
            tellAlarms()
        case .name(let now, first: _):
            name = now
            publish()
        case .forgotten(let id):
            guard let store = ownStores[id] else { break }
            Task { try? await store.removeAll() }
        default: break
        }
    }

    /// What the rule of whose pump shows asks of the glucose. A sensor this iPhone reads brings no pump: any kind that brings none
    /// says so.
    private var glucose: PumpGlucose? {
        guard let kind = source.kind else { return nil }
        return PumpGlucose(
            person: source.person == .theirs ? .theirs : .yours, source: Self.shared(kind),
            site: shownSite.map { NightscoutPump.sourceId(root: $0) }, shown: history, answers: choice.whose)
    }

    /// The site whose glucose shows, never one that only waits to take over: its pump is another person's.
    private var shownSite: String? {
        site.flatMap { source.kind == .nightscout && KeptHistory.id(.nightscout, $0) == history ? $0 : nil }
    }

    nonisolated static func shared(_ kind: SourceKind) -> SukraraCore.SourceKind {
        switch kind {
        case .sensor, .lanJuggluco: .lanJuggluco
        case .libreLinkUp: .libreLinkUp
        case .dexcomShare: .dexcomShare
        case .careLink: .miniMed
        case .nightscout: .nightscout
        case .sukrara: .sukrara
        }
    }

    private func shows(_ id: String) -> Bool { PumpPerson.shows(id, glucose?.heeding(choice.pump)) }

    /// Every source is in the hub, or out of it, by whose glucose shows now.
    private func follow() {
        followCareLink()
        followEasyView()
        followSukrara()
        publish()
    }

    // MARK: The hub

    /// `clean`: rows of another pump than `info`'s under the same id go first.
    private func enter(_ info: PumpSourceInfo, _ store: PumpFileStore, isShared: Bool = true, clean: Bool = false) {
        let id = info.id
        leave(id, stays: true)
        hub.attach(info)
        let (stream, into) = AsyncStream.makeStream(of: PumpUpdate.self)
        let (mark, before) = (UUID(), ending[id])
        let task = Task { [weak self] in
            await before?.value
            if isShared { try? await store.attach(info) }
            var rows = try? await store.replay(id, now: self?.now ?? 0)
            if clean, let was = rows?.status?.model, let model = info.model, was != model {
                _ = try? await store.take(id)
                try? await store.attach(info)
                rows = nil
            }
            self?.seed(info, rows, mark)
            for await update in stream {
                self?.take(update, id, mark)
                // also what came just before it left: it is this pump's
                try? await store.store(info, update)
            }
        }
        feeds[id] = Feed(mark: mark, into: into, task: task)
    }

    private func seed(_ info: PumpSourceInfo, _ rows: PumpUpdate?, _ mark: UUID) {
        guard feeds[info.id]?.mark == mark else { return }
        hub.seed(info, rows, now: now)
        publish()
    }

    private func take(_ update: PumpUpdate, _ id: String, _ mark: UUID) {
        guard feeds[id]?.mark == mark else { return }
        hub.apply(update, from: id, now: now)
        spoke.insert(id)
        publish()
    }

    /// Out of the hub; its rows stay. `stays`: another feed of the same id follows.
    private func leave(_ id: String, stays: Bool = false) {
        if let feed = feeds.removeValue(forKey: id) {
            feed.into.finish()
            ending[id] = feed.task
        }
        hub.detach(id)
        guard !stays, id != CareLinkPumpMap.info.id else { return }
        let (before, store) = (ending[id], store)
        ending[id] = Task {
            await before?.value
            try? await store.detach(id)
        }
    }

    /// Where the hub's own clock may change its pick: every half minute.
    func minute() { publish() }

    private func publish() {
        guard tell != nil else { return }
        let state = hub.state(now, glucose: glucose?.heeding(choice.pump))
        answerByItself(state)
        if state != told.state {
            told.state = state
            tell?(.pump(state))
        }
        let facts = facts(state)
        guard facts != told.facts else { return }
        told.facts = facts
        tell?(.pumpUse(facts))
    }

    /// A pump whose data comes while nobody said which is used is the answer, once.
    private func answerByItself(_ state: PumpState) {
        guard choice.pump.isEmpty, source.person == .yours, let id = state.source?.id, spoke.contains(id),
            let pump = PumpSystem.of(pump: id), pump != .sukrara
        else { return }
        _ = change { $0.pump = pump.rawValue }
    }

    private func facts(_ state: PumpState) -> PumpFacts {
        let kind = source.kind.map(Self.shared)
        var account: AccountPump?
        if let id = easy.pumpId {
            account = AccountPump(
                id: id, follows: easy.name.orNil, shown: history, shownName: name,
                site: shownSite.map { NightscoutSite.parse($0).host }, said: glucose.flatMap { PumpPerson.said(id, $0) }
            )
        }
        // the shared rule of why one doesn't show
        var rule = SourceNow(kind: kind, pumpState: state, account: account)
        rule.pump = .inUse(chosen: choice.pump, glucose: kind, read: state.source?.id)
        return PumpFacts(
            pump: rule.pump, isAnswered: !choice.pump.isEmpty, held: rule.held, account: account, person: source.person,
            at: rule.pumpAt.map { Date(timeIntervalSince1970: TimeInterval($0)) }, easyView: EasyViewFacts(easy),
            clock: isCareShown ? care.clock.map { PumpFacts.Clock(offsetS: Int64(-$0.offset), t: Int64($0.last)) } : nil
        )
    }

    // MARK: CareLink

    /// What CareLink says is about the person whose glucose shows.
    private var isCareShown: Bool {
        source.kind == .careLink && !care.whose.isEmpty && KeptHistory.id(.miniMed, care.whose) == history
    }

    func hears(careLink snapshot: CareLinkSnapshot) {
        care = snapshot
        followCareLink()
        publish()
    }

    /// CareLink's pump comes with its glucose and is that person's: the rows lie in their history, so another person only opens
    /// other ones.
    private func followCareLink() {
        let id = CareLinkPumpMap.info.id
        guard source.kind == .careLink, let history else {
            if careOf != nil { leave(id) }
            careOf = nil
            return
        }
        let isTheirs = isCareShown
        if careOf?.history != history {
            // an answer that is here already is new to the hub, if it is this person's
            careOf = (history, isTheirs && care.pump != nil ? care.pumpSeq - 1 : care.pumpSeq)
            enter(CareLinkPumpMap.info, ownStore(history), isShared: false)
        }
        guard isTheirs, let update = care.pump, care.pumpSeq != careOf?.seq else { return }
        careOf?.seq = care.pumpSeq
        feeds[id]?.into.yield(update)
    }

    private func ownStore(_ history: String) -> PumpFileStore {
        if let store = ownStores[history] { return store }
        let store = PumpFileStore(
            directory: KeptHistory.folder(history, in: kept)
                .appending(path: PumpFileStore.folderName, directoryHint: .isDirectory), clock: clock)
        ownStores[history] = store
        return store
    }

    // MARK: Imported

    /// What imports have of the person's own pumps, only while their own glucose shows. The hub takes it for the time before what a
    /// source says (`PumpHistory`), never for what the pump does now, and no alarm of it is ever told.
    func imported(_ pasts: [(info: PumpSourceInfo, rows: PumpUpdate)]) {
        let ids = Set(pasts.map(\.info.id))
        guard !(ids.isEmpty && pasted.isEmpty) else { return }
        for id in pasted.subtracting(ids) { hub.detach(id) }
        pasted = ids
        for past in pasts { hub.seed(past.info, past.rows, now: now) }
        publish()
    }

    // MARK: Nightscout

    /// `site`: the root of the one that is read; nil = none is.
    func hears(nightscout snapshot: NightscoutSnapshot, of site: String?, _ source: (any NightscoutSourcing)?) {
        self.site = site
        let info = site == nil ? nil : snapshot.pump
        defer { publish() }
        guard info != nightscout?.info else { return }
        if let old = nightscout {
            old.updates.cancel()
            if old.info.id != info?.id { leave(old.info.id) }
        }
        nightscout = nil
        guard let info, let source else { return }
        enter(info, store)
        nightscout = (
            info,
            Task { [weak self] in
                for await update in await source.pumpUpdates() {
                    guard !Task.isCancelled else { return }
                    self?.feeds[info.id]?.into.yield(update)
                }
            }
        )
    }

    // MARK: The followed Sukrara

    private func hears(followed message: FollowerPump) {
        let id = FollowerPumpFeed.sourceId
        switch message {
        case .source(let info, let update):
            followed = (info, update)
            leave(id, stays: true)
            followSukrara()
            tellAlarms()
        case .update(let update):
            if update.status != nil, let info = followed?.info { followed = (info, update) }
            feeds[id]?.into.yield(update)
            if update.status != nil { tellAlarms() }
        case .detach:
            followed = nil
            leave(id)
            // they have no pump any more: what is up goes (contracts/alerts/SPEC.md §8)
            if source.kind == .sukrara { tell?(.pumpAlarms(.noPump)) }
        case .forget:
            followed = nil
            leave(id)
            // another person's rows are never theirs
            let (before, store) = (ending[id], store)
            ending[id] = Task {
                await before?.value
                _ = try? await store.take(id)
            }
        }
        publish()
    }

    private func followSukrara() {
        let id = FollowerPumpFeed.sourceId
        guard source.kind == .sukrara, let followed else {
            if feeds[id] != nil { leave(id) }
            return
        }
        guard feeds[id] == nil else { return }
        enter(followed.info, store, clean: true)
        feeds[id]?.into.yield(followed.newest)
    }

    /// Their pump's open alarms, as its newest event says them.
    private func tellAlarms() {
        guard source.kind == .sukrara, history != nil, let followed,
            let now = PumpAlarmsNow.of(followed.newest, info: followed.info)
        else { return }
        tell?(.pumpAlarms(now))
    }

    // MARK: EasyView

    private func hears(easyView snapshot: EasyViewSnapshot) {
        easy = snapshot
        followEasyView()
        publish()
    }

    /// Medtrum's pump is in the hub, and EasyView asked for it, only while somebody said it is the person's whose glucose shows.
    private func followEasyView() {
        let id = easy.pumpId.flatMap { shows($0) ? $0 : nil }
        if let old = easyOf, old.id != id {
            leave(old.id)
            easyOf = nil
        }
        // one that an earlier run left there
        if let read = easy.pumpId {
            for other in hub.feeds.keys where PumpPerson.of(other) == .account && other != read { leave(other) }
        }
        ask(id != nil)
        guard let id else { return }
        if easyOf == nil {
            var info = EasyViewPumpMap.info
            info.id = id
            easyOf = (id, easy.pumpSeq - (easy.pump == nil ? 0 : 1))
            enter(info, store)
        }
        guard let update = easy.pump, easy.pumpSeq != easyOf?.seq else { return }
        easyOf?.seq = easy.pumpSeq
        feeds[id]?.into.yield(update)
    }

    private func ask(_ isOn: Bool) {
        guard isOn != isAsking else { return }
        isAsking = isOn
        asked = clock.now
        toEasyView { await $0.set(on: isOn) }
    }

    /// One after the other.
    private func toEasyView(_ step: @escaping @Sendable (any EasyViewSourcing) async -> Void) {
        let (before, easyView) = (easyWork, easyView)
        easyWork = Task {
            await before?.value
            await step(easyView)
        }
    }

    /// iOS woke the app, or it came to the front.
    func look() {
        publish()
        // it asks every 2 minutes by itself while the app runs
        guard isAsking, clock.now.timeIntervalSince(asked) >= 45 else { return }
        asked = clock.now
        toEasyView { await $0.retry() }
    }

    func network(online: Bool) async { await easyView.network(online: online) }

    // MARK: What the person says

    /// On the disk first; false = it couldn't be kept, and nothing changed.
    private func change(_ edit: (inout PumpChoice) -> Void) -> Bool {
        var new = choice
        edit(&new)
        guard new != choice else { return true }
        do { choice = try file.save(new, now: clock.now) } catch { return false }
        file.taken()
        return true
    }

    func choose(_ pump: PumpSystem?) async -> Answer {
        guard tell != nil, change({ $0.pump = pump?.rawValue ?? PumpSystem.none }) else { return .failure(.notStored) }
        follow()
        return .success(())
    }

    func answer(_ asked: AccountPump, same: Bool) async -> Answer {
        // another account, or another person's glucose since it was asked, is another question
        guard let now = told.facts?.account, now.id == asked.id, now.shown == asked.shown, let shown = now.shown,
            let glucose
        else { return .failure(.notAllowed) }
        guard
            change({
                $0.whose = PumpPerson.answered($0.whose, asked.id, person: glucose.person, shown: shown, same: same)
            })
        else { return .failure(.notStored) }
        follow()
        return .success(())
    }

    func signInToEasyView(email: String, password: String, server: String) async -> EasyViewConnectResult {
        await easyWork?.value
        let answer = await easyView.connect(email: email, password: password, server: server)
        await hearEasyView()
        return answer
    }

    func read(_ person: Account.Person) async {
        toEasyView { await $0.pick(person.id) }
        await easyWork?.value
        await hearEasyView()
    }

    func retryEasyView() { toEasyView { await $0.retry() } }

    func signOutOfEasyView() async {
        toEasyView { await $0.signOut() }
        await easyWork?.value
        await hearEasyView()
    }

    /// How it stands now, told before the answer.
    private func hearEasyView() async {
        for await snapshot in await easyView.snapshots() {
            hears(easyView: snapshot)
            break
        }
    }
}
