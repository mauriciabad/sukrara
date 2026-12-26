// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraGraph
import SukraraShare

/// What the person chose of sharing, and this iPhone keeps (the followers and the identity are the engine's).
nonisolated struct KeptSharing: Codable, Equatable, Sendable {
    var isOn = true
    /// Whether it was on can't be read, here or in the second copy (`LiveShare.known`): off until it can be, or the person says.
    var isUnknown: Bool?
    var name: String?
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
            let names = now.followers.map(\.name)
            follow = names.isEmpty ? nil : names
            // invited again
            lost?.removeAll(where: names.contains)
        case .never:
            if let follow { lost = (lost ?? []) + follow }
            follow = nil
        // who follows isn't known now, or not told
        case .starting, .notYours, .unreadable, .elsewhere: return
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
            if let said, copy(in: secrets) != said { keepCopy(said, in: secrets) }
            return said
        }
        if let copy = copy(in: secrets) { return copy }
        var off = said ?? KeptSharing()
        (off.isOn, off.isUnknown) = (false, true)
        return off
    }

    private static func copy(in secrets: any SecretStoring) -> KeptSharing? {
        (try? secrets.read(account: chosenAccount)).flatMap { try? JSONDecoder().decode(KeptSharing.self, from: $0) }
    }

    /// Only of what is known: the copy may be there and not to be read for a moment.
    static func keepCopy(_ chosen: KeptSharing, in secrets: any SecretStoring) {
        guard chosen.isUnknown != true, let data = try? JSONEncoder().encode(chosen) else { return }
        try? secrets.write(data, account: chosenAccount)
    }

    private let engine: any SharingEngine
    private let secrets: any SecretStoring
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
        engine make: Engine, log: any SharedLog, secrets: any SecretStoring, chosen: KeptSharing,
        hold: @escaping (String) -> @Sendable () -> Void, keep: @escaping Keep, note: @escaping Note,
        pause: Duration = .seconds(5), telling tell: @escaping (SharingFacts) -> Void
    ) {
        (self.secrets, self.chosen, self.hold, self.keep, self.note, self.tell) = (
            secrets, chosen, hold, keep, note, tell
        )
        self.pause = pause
        let news = News()
        engine = make(log) { news.tell($0) }
        news.tell = { [weak self] in self?.take($0) }
        links =
            (try? secrets.read(account: Self.linksAccount)).flatMap {
                try? JSONDecoder().decode([SentInvite.ID: URL].self, from: $0)
            } ?? [:]
        // before a word of the glucose: with the switch off nothing may leave, not even at a start
        engine.goesOn(isOn: chosen.isOn, name: chosen.name)
    }

    /// What was chosen couldn't be read when it began, and now it can (`KeptFile`).
    func goesOn(with now: KeptSharing) {
        guard now != chosen else { return }
        chosen = now
        engine.goesOn(isOn: now.isOn, name: now.name)
        show(facts)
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
        show(now)
    }

    /// Who stopped following, seen or not.
    private var everLeft: [LeftFollower] = []

    /// Tells the screens, with what this iPhone keeps beside the engine.
    private func show(_ now: SharingFacts) {
        var now = now
        now.links = links
        now.left = everLeft.filter { chosen.seenLeft?.contains($0.id) != true }
        now.lost = chosen.lost ?? []
        now.isStuck = facts.isStuck && now.state == .unreadable(passes: true)
        now.isUnknown = chosen.isUnknown == true
        guard now != facts else { return }
        facts = now
        tell(now)
        tryAgain()
    }

    private func keepLinks(_ now: [SentInvite.ID: URL]) {
        links = now
        if let data = try? JSONEncoder().encode(now) { try? secrets.write(data, account: Self.linksAccount) }
    }

    // MARK: What the hub hands over

    /// This iPhone's own history is open: from here on it goes out, all of it that is given in `readings`.
    func begin(_ id: String, _ kind: SourceKind, readings: [Reading]) {
        history = id
        self.kind = kind.contract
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

    /// Sukrara is in front, so the iPhone is unlocked, and what was kept can be read.
    var isInFront = false { didSet { tryAgain() } }
    private var trying: Task<Void, Never>?

    /// Looks again every few seconds while Sukrara is in front. Still locked the second time: then it isn't the lock, and the
    /// person has to know that nobody gets anything.
    private func tryAgain() {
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

    func set(name: String) async -> Answer {
        guard await change({ $0.name = name }) else { return .failure(.notStored) }
        return await engine.set(name: name)
    }

    func set(on: Bool) async -> Answer {
        guard await change({ ($0.isOn, $0.isUnknown) = (on, nil) }) else { return .failure(.notStored) }
        let answer = await engine.set(on: on)
        show(facts)
        return answer
    }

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
    /// Its name in contracts/sources.
    nonisolated var contract: String { self == .careLink ? "miniMed" : rawValue }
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
            }
        }
    }
}

extension GraphConfig {
    /// What the iPhone lets a person set of the graph, as a follower's device reads it (`"wire": "graph.…"` in
    /// contracts/settings/settings.json); what isn't there is the preset on both.
    nonisolated var wire: String {
        let all: [String: Any] = [
            "veryLow": bands.veryLow, "low": bands.low, "tight": bands.tight, "high": bands.high,
            "veryHigh": bands.veryHigh, "extremelyHigh": bands.extremelyHigh, "defaultHours": hours,
            "metricsCount": "\(metricsShown)", "ringMarks": ringMarks, "side": side, "gridHours": gridHours,
            "last": lastOn,
        ]
        let data = (try? JSONSerialization.data(withJSONObject: all, options: [.sortedKeys])) ?? Data("{}".utf8)
        return String(decoding: data, as: UTF8.self)
    }
}
