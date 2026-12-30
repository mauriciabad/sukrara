// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraGraph
import SukraraShare
import Synchronization

/// What the person chose of sharing, and this iPhone keeps (the followers and the identity are the engine's).
nonisolated struct KeptSharing: Codable, Equatable, Sendable {
    var isOn = true
    /// Whether it was on can't be read, here or in the second copy (`LiveShare.known`): off until it can be, or the person says.
    var isUnknown: Bool?
    /// The switch is as the second copy has it, which may be an older one: once the file can be read, that counts.
    var isFromCopy: Bool?
    /// *Upload Interval*, in minutes; nil = never changed, which is every reading.
    var every: Int?
    /// Over Bluetooth too; nil = never changed, which is off: what it costs the battery and the sensor's own link in a night isn't
    /// measured yet (docs/62), so nobody has it without having asked for it.
    var nearby: Bool?
    var name: String?
    var picture: Avatar?
    /// Whether the identity's key goes to the person's keychain in iCloud; nil = they were never asked, and then it doesn't.
    var inCloud: Bool?
    /// `ThisIPhone` was marked.
    var isMarked: Bool?
    /// The names of who follows, as last known. The keys stay on this iPhone; this comes along to a new one in the backup, and
    /// there it says that somebody counts on what doesn't come any more.
    var follow: [String]?
    /// `SharingFacts.lost`.
    var lost: [String]?
    /// Those of the engine's who stopped following that the person has seen.
    var seenLeft: Set<String>?

    /// What the engine says now changes who follows and who was lost.
    mutating func hear(_ now: SharingFacts) {
        switch now.state {
        case .sharing:
            // the followers of another phone bring how they see you with them
            if let theirs = now.name { (name, picture) = (theirs, now.picture) }
            let names = now.followers.map(\.name)
            follow = names.isEmpty ? nil : names
            // invited again
            lost?.removeAll(where: names.contains)
        case .never:
            if let follow { lost = (lost ?? []) + follow }
            follow = nil
        // who follows isn't known now, or not told
        case .starting, .notYours, .unreadable, .older, .elsewhere: return
        }
        if lost?.isEmpty == true { lost = nil }
    }
}

/// One's own glucose on its way to the followers: what the hub hands over, of its own history alone, and the screens' questions.
/// The hub says whose the glucose is (`begin`, `end`); before the one and after the other nothing here goes on (#402).
final class LiveShare: Sharing {
    /// Makes the engine: Android's, or a test's.
    typealias Engine = (_ log: any SharedLog, _ telling: @escaping (SharingFacts) -> Void) -> any SharingEngine

    /// Where the links of the invites that wait are kept: whoever has one may ask, so beside the identity and not in a file.
    private static let linksAccount = "identity.owner.links"
    /// All that the Keychain has of sharing: that, and Android's identity with the followers (OwnerIdentityStore.NAME). Of an app that
    /// was deleted it is nobody's any more: whoever installs Sukrara next, their glucose goes to none of the followers of before.
    static let accounts = ["identity.owner", linksAccount, chosenAccount]
    /// What was chosen, a second time: off must stay off, and on must reach whoever counts on it, also when its file can't be read.
    private static let chosenAccount = "identity.owner.chosen"

    /// What was chosen, as its file says (`said`) or, when that can't be read, the second copy. With neither, off: glucose that goes out
    /// against the person's word can't be taken back.
    static func known(_ said: KeptSharing?, isRead: Bool, in secrets: any SecretStoring) -> KeptSharing? {
        guard said?.isUnknown == true || said == nil && !isRead else {
            // one from before there was a second copy, or that the Keychain refused then
            if let said, said.isFromCopy != true, copy(in: secrets) != said { keepCopy(said, in: secrets) }
            return said
        }
        if var copy = copy(in: secrets) {
            copy.isFromCopy = true
            return copy
        }
        var off = said ?? KeptSharing()
        (off.isOn, off.isUnknown) = (false, true)
        return off
    }

    private static func copy(in secrets: any SecretStoring) -> KeptSharing? {
        (try? secrets.read(account: chosenAccount)).flatMap { try? JSONDecoder().decode(KeptSharing.self, from: $0) }
    }

    /// Only of what is known: the copy may be there and not to be read for a moment.
    static func keepCopy(_ chosen: KeptSharing, in secrets: any SecretStoring) {
        var chosen = chosen
        chosen.isFromCopy = nil
        guard chosen.isUnknown != true, let data = try? JSONEncoder().encode(chosen) else { return }
        try? secrets.write(data, account: chosenAccount)
    }

    private let engine: any SharingEngine
    private let secrets: any SecretStoring
    private let cloud: any IdentityKeeping
    private let thisIPhone: ThisIPhone
    private let hold: (String) -> @Sendable () -> Void
    /// Keeps a change on the disk; false = refused.
    typealias Keep = (_ change: @escaping (inout KeptSharing) -> Void) async -> Bool
    private let keep: Keep
    /// The same without waiting. It has its turn before this comes back, so whoever waits for the disk afterwards waits for it too.
    typealias Note = (_ change: @escaping (inout KeptSharing) -> Void) -> Void
    private let note: Note
    private let tell: (SharingFacts) -> Void
    /// How long between two looks at what can't be read (`tryAgain`).
    private let pause: Duration
    private var chosen: KeptSharing
    private var links: [SentInvite.ID: URL] = [:]
    /// The engine's word, once it has said one.
    private(set) var facts = SharingFacts()
    private(set) var history: String?
    private var kind = ""
    /// Who reads them, by its name in contracts/sources: the followers' devices say which sensor it is.
    private var reader: String { kind == SourceKind.sensor.contract ? "libre3" : kind }

    init(
        engine make: Engine, log: any SharedLog, secrets: any SecretStoring,
        cloud: any IdentityKeeping = NoCloud(), thisIPhone: ThisIPhone = ThisIPhone(file: nil), chosen: KeptSharing,
        hold: @escaping (String) -> @Sendable () -> Void, keep: @escaping Keep, note: @escaping Note,
        pause: Duration = .seconds(5), telling tell: @escaping (SharingFacts) -> Void
    ) {
        (self.secrets, self.chosen, self.hold, self.keep, self.note, self.tell) = (
            secrets, chosen, hold, keep, note, tell
        )
        (self.pause, self.cloud, self.thisIPhone) = (pause, cloud, thisIPhone)
        let news = News()
        engine = make(log) { news.tell($0) }
        news.tell = { [weak self] in self?.take($0) }
        links =
            (try? secrets.read(account: Self.linksAccount)).flatMap {
                try? JSONDecoder().decode([SentInvite.ID: URL].self, from: $0)
            } ?? [:]
        // before a word of the glucose: with the switch off nothing may leave, not even at a start
        tellChosen()
    }

    /// What was chosen couldn't be read when it began, and now it can (`KeptFile`).
    func goesOn(with now: KeptSharing) {
        guard now != chosen else { return }
        var before = chosen
        before.isFromCopy = now.isFromCopy
        guard now != before else { return chosen = now }
        let inCloud = chosen.inCloud
        chosen = now
        tellChosen()
        if now.inCloud != inCloud, facts.state == .sharing { keepKey() }
        show(facts)
    }

    /// The switch last: once it is on, what goes out goes by the rest.
    private func tellChosen() {
        if chosen.isMarked == true, !thisIPhone.isMarked { engine.wasPutBack() }
        engine.goesOn(every: every)
        engine.goesOn(nearby: chosen.nearby ?? false)
        engine.goesOn(isOn: chosen.isOn, me: chosen.name.map { Me(name: $0, picture: chosen.picture) })
    }

    private final class News {
        var tell: (SharingFacts) -> Void = { _ in }
    }

    private func take(_ now: SharingFacts) {
        // an invite that was used or has ended needs its link no more
        if now.state == .sharing {
            let waiting = links.filter { link in now.invites.contains { $0.id == link.key } }
            if waiting != links { keepLinks(waiting) }
        }
        chosen.hear(now)
        // each time: a disk that refused it is asked again, and one that has it writes nothing
        note { $0.hear(now) }
        everLeft = now.left
        mark(now.state)
        engineBackup = now.backup
        show(now)
        if now.state == .sharing, !isKeyKept { keepKey() }
    }

    /// Who stopped following, seen or not.
    private var everLeft: [LeftFollower] = []

    /// Tells the screens, with what this iPhone keeps beside the engine.
    private func show(_ now: SharingFacts) {
        var now = now
        now.links = links
        now.every = every
        now.left = everLeft.filter { chosen.seenLeft?.contains($0.id) != true }
        now.lost = chosen.lost ?? []
        now.olderList = now.state == .older ? chosen.follow ?? [] : []
        now.olderIsSought = now.state == .older && !hasSought
        now.isStuck = facts.isStuck && now.state == .unreadable(passes: true)
        now.isUnknown = chosen.isUnknown == true
        now.backup = engineBackup
        (now.backup.isInCloud, now.backup.cloudFailed) = (chosen.inCloud ?? isThere, cloudFailed)
        now.backup.asksForCloud = chosen.inCloud == nil && !isThere && (now.state == .never || ownKey != nil)
        now.backup.others = others
        guard now != facts else { return }
        facts = now
        tell(now)
        tryAgain()
    }

    private func keepLinks(_ now: [SentInvite.ID: URL]) {
        links = now
        if let data = try? JSONEncoder().encode(now) { try? secrets.write(data, account: Self.linksAccount) }
    }

    // MARK: The way to a new iPhone

    /// The engine's part of it.
    private var engineBackup = SharingBackup()
    /// iCloud has this identity's key, whoever put it there.
    private var isThere = false
    private var cloudFailed = false
    /// Looked after since the start, or since the identity changed.
    private var isKeyKept = false
    private var ownKey: KeptIdentity.ID?
    private var others: [KeptIdentity] = []

    /// Who follows is known on this iPhone now, so its list is as new as the iPhone itself.
    private func mark(_ state: SharingFacts.State) {
        switch state {
        case .starting, .notYours, .unreadable, .older: return
        case .never, .sharing, .elsewhere: break
        }
        // whether it came back with a backup is still to be read
        guard chosen.isUnknown != true else { return }
        guard thisIPhone.isMarked || thisIPhone.mark(), chosen.isMarked != true, thisIPhone.file != nil else { return }
        chosen.isMarked = true
        note { $0.isMarked = true }
    }

    /// The identity's key goes to the person's keychain in iCloud, or out of it, as they said; not a word there before they did. Asked of
    /// the engine: only it has the key.
    private func keepKey() {
        isKeyKept = true
        Task { _ = await keyIsKept() }
    }

    private enum KeyKept {
        /// As they said, or this iPhone has no key yet.
        case done
        /// iOS doesn't let it be written, or taken out.
        case refused
        /// This iPhone's own can't be read now: whether it is in iCloud isn't known.
        case unknown
    }

    private func keyIsKept() async -> KeyKept {
        let (cloud, name, said, done) = (self.cloud, facts.name, chosen.inCloud, Done())
        let isKnown = await engine.key { id, key in
            do {
                switch said {
                case true?: try cloud.keep(key, as: id, name: name)
                case false?: try cloud.forget(id)
                case nil: break
                }
                done.tell(id, true)
            } catch {
                done.tell(id, false)
            }
        }
        let (id, isDone) = done.answer
        if let id { ownKey = id }
        cloudFailed = said == true && id != nil && !isDone
        lookAtCloud()
        return id == nil ? (isKnown ? .done : .unknown) : isDone ? .done : .refused
    }

    /// What the engine's thread said.
    private nonisolated final class Done: Sendable {
        private let said = Mutex<(KeptIdentity.ID?, Bool)>((nil, false))
        var answer: (KeptIdentity.ID?, Bool) { said.withLock { $0 } }
        func tell(_ id: KeptIdentity.ID, _ isDone: Bool) { said.withLock { $0 = (id, isDone) } }
    }

    /// Another iPhone's may have come since: iCloud takes its time on a new one.
    private func lookAtCloud() {
        if let all = try? cloud.all() {
            others = all.filter { $0.id != ownKey }
            isThere = all.contains { $0.id == ownKey }
        }
        show(facts)
    }

    func set(inCloud: Bool) async -> Answer {
        let before = chosen.inCloud
        guard await change({ $0.inCloud = inCloud }) else { return .failure(.notStored) }
        let kept = await keyIsKept()
        if kept == .done { return .success(()) }
        // the switch says what is true. One that iOS refused to keep there stays on: it is tried again, and the page says so
        if !(inCloud && kept == .refused) {
            _ = await change { $0.inCloud = before }
            show(facts)
        }
        return .failure(.notStored)
    }

    func recoveryCode(password: String) async -> String? { await engine.recoveryCode(password: password) }
    func codeIsKept() async { await engine.codeIsKept() }

    func bring(_ with: BringWith, replaces: Bool) async -> Result<Int, NotBrought> {
        let answer: Result<Int, NotBrought>
        switch with {
        case .code(let code, let password):
            answer = await engine.bring(code: code, password: password, replaces: replaces)
        case .cloud(let id):
            guard let key = try? cloud.key(of: id) else { return .failure(.notInCloud) }
            answer = await engine.bring(code: key, password: nil, replaces: replaces)
        }
        guard case .success = answer else { return answer }
        let isFromCloud = if case .cloud = with { true } else { false }
        _ = await change {
            // they needn't be invited again
            $0.lost = nil
            // it is there already, and there it stays
            if isFromCloud { $0.inCloud = true }
        }
        ownKey = nil
        _ = await keyIsKept()
        return answer
    }

    func startAnew() async -> Answer {
        let old = ownKey
        let answer = await engine.startAnew()
        guard case .success = answer else { return answer }
        ownKey = nil
        // the old one is given up: left there it would be offered as another iPhone's, by the same name
        if await keyIsKept() == .done, chosen.inCloud == true, let old, let ownKey, old != ownKey {
            try? cloud.forget(old)
            lookAtCloud()
        }
        return answer
    }

    func cancelReplace() { engine.cancelReplace() }
    func goOnWithOlderList() async -> Answer { await engine.goOnWithOlderList() }

    // MARK: What the hub hands over

    /// This iPhone's own history is open: from here on it goes out, all of it that is given in `readings`.
    func begin(_ id: String, _ kind: SourceKind, readings: [Reading]) {
        history = id
        self.kind = kind.contract
        toldPump = nil
        engine.history(id, from: self.kind)
        whole(readings)
    }

    /// Nobody's, or someone else's: nothing goes out.
    func end() {
        history = nil
        engine.history(nil, from: "")
    }

    /// They replace all that was given before.
    func whole(_ readings: [Reading]) {
        guard let history else { return }
        engine.readings(readings, from: reader, of: history, whole: true)
        seeOff()
    }

    func add(_ readings: [Reading]) {
        guard let history else { return }
        engine.readings(readings, from: reader, of: history, whole: false)
        seeOff()
    }

    func stored(_ entries: [SharedEntry]) {
        guard let history, !entries.isEmpty else { return }
        entries.forEach { engine.stored($0, in: history) }
        seeOff()
    }

    func why(_ why: WhyFacts) {
        guard let history else { return }
        engine.source(says: why.state.contract, until: why.until, of: history)
    }

    func sensor(_ life: SensorInfo?) {
        guard let history else { return }
        engine.sensor(life, of: history)
    }

    /// One's own pump as it shows here: followers' devices draw it beside the glucose. Each state goes over once.
    func pump(_ state: PumpState) {
        guard let history else { return }
        let said = SharedPump.text(state)
        guard said != toldPump else { return }
        toldPump = said
        engine.pump(said, of: history)
    }
    /// What the engine has of it; nil = none, as each history begins.
    private var toldPump: String?

    func alert(_ json: String) {
        guard let history else { return }
        engine.alert(json: json, of: history)
        seeOff()
    }

    func settings(_ alerts: AlertSettings, _ look: GraphConfig) {
        guard history != nil else { return }
        engine.settings(graph: look.wire, alerts: String(decoding: alerts.encoded(), as: UTF8.self))
    }

    /// iOS lets the app run: whatever stopped is looked at again.
    func look() { engine.look() }

    /// Whether all that followers may have logged is here: none of them may, or the relays gave all of it now. Asked at each question,
    /// for iOS may have closed the connection meanwhile. false: they didn't, or who follows isn't known yet.
    func added(within seconds: Double) async -> Bool {
        let end = ContinuousClock.now + .seconds(seconds)
        while facts.state == .starting, ContinuousClock.now < end, !Task.isCancelled {
            try? await Task.sleep(for: .milliseconds(50))
        }
        switch facts.state {
        case .never, .notYours: return true
        case .starting, .unreadable, .older: return false
        case .sharing, .elsewhere:
            guard facts.followers.contains(where: \.canAdd) else { return true }
            return await engine.added(within: max(0, (end - .now) / .seconds(1)))
        }
    }

    /// Sukrara is in front, so the iPhone is unlocked, and what was kept can be read.
    var isInFront = false {
        didSet {
            tryAgain()
            if isInFront { lookAtCloud() }
        }
    }
    private var trying: Task<Void, Never>?
    /// The newest list of followers was looked for once, and not found.
    private var hasSought = false

    /// Looks again every few seconds while Sukrara is in front. Still locked the second time: then it isn't the lock, and the
    /// person has to know that nobody gets anything.
    private func tryAgain() {
        if facts.state == .older { return askAgain() }
        guard isInFront, facts.state == .unreadable(passes: true), trying == nil else { return }
        trying = Task { [weak self, pause] in
            var times = 0
            while let self, isInFront, facts.state == .unreadable(passes: true) {
                engine.look()
                try? await Task.sleep(for: pause)
                times += 1
                guard times == 2, facts.state == .unreadable(passes: true), !facts.isStuck else { continue }
                facts.isStuck = true
                tell(facts)
            }
            self?.trying = nil
        }
    }

    /// Who follows isn't found on the relays yet, or there is no internet.
    private func askAgain() {
        guard isInFront, trying == nil else { return }
        trying = Task { [weak self, pause] in
            while let self, isInFront, facts.state == .older {
                try? await Task.sleep(for: pause * 4)
                // the look at the start, 12 s at most, found none
                if !hasSought {
                    hasSought = true
                    show(facts)
                }
                engine.look()
            }
            self?.trying = nil
        }
    }

    // MARK: Asleep

    private var seeing: Task<Void, Never>?
    private var isMore = false
    private var failures = 0

    /// Keeps the app awake until a relay has what was handed over, or for some seconds: a sensor wakes it for a reading, and iOS
    /// may have closed the sockets since the last one.
    private func seeOff() {
        guard facts.shares else { return }
        isMore = true
        guard seeing == nil else { return }
        let release = hold("sharing")
        seeing = Task {
            defer {
                seeing = nil
                release()
            }
            while isMore {
                isMore = false
                var isSent = await engine.sent(within: 1.5)
                // with no internet for a while the battery isn't spent on waiting
                if !isSent, failures < 3 {
                    engine.look()
                    isSent = await engine.sent(within: 7)
                }
                failures = isSent ? 0 : failures + 1
            }
        }
    }

    /// Nothing is on its way any more.
    func settled() async { await seeing?.value }

    // MARK: What the screens ask

    func invite(label: String, canAdd: Bool) async -> Result<SentInvite.Link, Refusal> {
        let answer = await engine.invite(label: label, canAdd: canAdd)
        if case .success(let made) = answer {
            keepLinks(links.merging([made.invite.id: made.url]) { $1 })
            show(facts)
        }
        return answer
    }

    func allow(_ request: FollowRequest.ID, canAdd: Bool, code: String?) async -> Answer {
        await engine.allow(request, canAdd: canAdd, code: code)
    }
    func deny(_ request: FollowRequest.ID) async -> Answer { await engine.deny(request) }
    func remove(_ follower: Follower.ID) async -> Answer { await engine.remove(follower) }
    func set(canAdd: Bool, for follower: Follower.ID) async -> Answer {
        await engine.set(canAdd: canAdd, for: follower)
    }

    func set(me: Me) async -> Answer {
        let picture = me.picture ?? chosen.picture
        guard await change({ ($0.name, $0.picture) = (me.name, picture) }) else { return .failure(.notStored) }
        let answer = await engine.set(me: Me(name: me.name, picture: picture))
        // a new iPhone says by the name whose followers they are
        if case .success = answer, facts.state == .sharing { keepKey() }
        show(facts)
        return answer
    }

    func set(on: Bool) async -> Answer {
        guard await change({ ($0.isOn, $0.isUnknown, $0.isFromCopy) = (on, nil, nil) }) else {
            return .failure(.notStored)
        }
        let answer = await engine.set(on: on)
        show(facts)
        return answer
    }

    var every: Int { chosen.every ?? 0 }
    func set(every minutes: Int) async -> Answer {
        let minutes = Int(SettingsSpec.nostrInterval.coerce(Double(minutes)))
        guard await change({ $0.every = minutes }) else { return .failure(.notStored) }
        show(facts)
        return await engine.set(every: minutes)
    }

    func set(nearby: Bool) async -> Answer {
        guard await change({ $0.nearby = nearby }) else { return .failure(.notStored) }
        return await engine.set(nearby: nearby)
    }
    func pairNearby() async -> Answer { await engine.pairNearby() }
    func endPairing() async { await engine.endPairing() }
    func bluetoothAllowed() { engine.bluetoothAllowed() }

    func stop() async -> Answer { await engine.stop() }
    func goOn() async -> Answer { await engine.goOn() }

    /// The disk first, then here: what the engine says may change something else meanwhile.
    private func change(_ what: @escaping (inout KeptSharing) -> Void) async -> Bool {
        guard await keep(what) else { return false }
        what(&chosen)
        return true
    }

    func sawWhoLeft() async {
        let ids = Set(everLeft.map(\.id))
        // a disk that refuses: it is said again
        _ = await change { $0.seenLeft = ($0.seenLeft ?? []).union(ids) }
        show(facts)
    }

    func forgetLost() async {
        _ = await change { $0.lost = nil }
        show(facts)
    }
}

extension SourceKind {
    /// Its name in contracts/sources, as those who follow know it: of Juggluco no more than that.
    nonisolated var contract: String {
        switch self {
        case .careLink: "miniMed"
        case .lanJuggluco: "phoneApp"
        default: rawValue
        }
    }
}

extension WhyFacts.State {
    /// Its word in contracts/sources/status.json, which the followers' devices put in their own.
    nonisolated var contract: String {
        switch self {
        case .live, .wearerQuiet, .theirSource, .otherVersion, .noLogic: "live"
        // a first reading that is late doesn't pass for fine with whoever follows
        case .connecting(let link): link.isLate ? "noReadings" : "connecting"
        // another phone may have it: that isn't certain, and only this one's person can find out
        case .sensorQuiet, .sensorSilent, .sensorElsewhere: "noReadings"
        case .sensorTaken: "scanNeeded"
        case .bluetoothOff, .bluetoothRefused: "bluetoothOff"
        case .warmUp: "warmingUp"
        case .sensorEnded: "ended"
        case .offline: "offline"
        case .maintenance: "maintenance"
        case .account(let trouble):
            switch trouble {
            case .silent: "late"
            case .signedOut: "signedOut"
            case .busy: "rateLimited"
            case .terms: "actionNeeded"
            case .notShared, .personGone: "notShared"
            case .stopped: "stopped"
            case .clockBehind: "clockBehind"
            case .unreachable, .locked: "unreachable"
            case .juggluco(.notHere): "appUnreachable"
            case .juggluco(.secret): "appRefused"
            case .juggluco: "unreachable"
            }
        }
    }
}

extension GraphConfig {
    /// What the iPhone lets a person set of the graph, as a follower's device reads it (`"wire": "graph.…"` in
    /// contracts/settings/settings.json); what isn't there is the preset on both.
    nonisolated var wire: String {
        var all: [String: Any] = [
            "veryLow": bands.veryLow, "low": bands.low, "tight": bands.tight, "high": bands.high,
            "veryHigh": bands.veryHigh, "extremelyHigh": bands.extremelyHigh, "defaultHours": hours,
            "ringMarks": ringMarks, "side": side, "gridHours": gridHours, "last": lastOn,
            "columnCrown": columnCrown, "countdownHours": countdownHours,
        ]
        func put(_ id: String, _ value: Any) {
            // one that is each device's own has no name there
            guard let wire = SettingsSpec.settings.first(where: { $0.id == id })?.wire else { return }
            all[String(wire.dropFirst("graph.".count))] = value
        }
        for one in LookText.all { put(one.id, one.read(self)) }
        for one in LookHours.all { put(one.id, one.read(self)) }
        for one in LookPump.values(self) { put(one.id, one.value) }
        let data =
            (try? JSONSerialization.data(withJSONObject: all, options: [.sortedKeys])) ?? Data("{}".utf8)
        return String(decoding: data, as: UTF8.self)
    }
}
