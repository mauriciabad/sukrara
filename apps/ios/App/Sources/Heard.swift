// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraGraph
import SukraraShare

/// All that a source says at one moment about the person it reads, whole. What the hub is told is the difference to the
/// moment before (`news`), so that no source has to work out what changed.
nonisolated struct Heard: Equatable, Sendable {
    /// Whose (`KeptHistory.id`): two people never share one.
    var history: String
    var name: String?
    /// The last day, oldest first.
    var readings: [Reading] = []
    var answered: Date?
    var why = WhyFacts()
    var sensor: SensorInfo?
    var log = LogFacts()
    /// LibreLinkUp: the Libre app that uploads the glucose, once it answered.
    var libreApp: LibreApp?

    /// What to tell when `old` was told before. Another person: that it is one comes first, then everything.
    static func news(from old: Heard?, to new: Heard) -> [SourceNews] {
        let old = old?.history == new.history ? old : nil
        var news: [SourceNews] = []
        if old == nil { news.append(.history(new.history)) }
        if old == nil || old?.name != new.name { news.append(.name(new.name)) }
        if old == nil || old?.sensor != new.sensor { news.append(.sensor(new.sensor)) }
        if old == nil || old?.log != new.log { news.append(.treatments(new.log)) }
        if old?.libreApp != new.libreApp { news.append(.libreApp(new.libreApp)) }
        let known = Set(old?.readings ?? [])
        let readings = new.readings.filter { !known.contains($0) }
        if !readings.isEmpty { news.append(.readings(readings)) }
        if let at = new.answered, at != old?.answered { news.append(.answered(at)) }
        if old == nil || old?.why != new.why { news.append(.why(new.why)) }
        return news
    }
}

/// How an account or a site does, from what the shared source says (contracts/sources/health.json).
nonisolated extension Account.State {
    static func of(
        _ health: SourceHealth.State, newest: Date?, personGone: Bool = false, warmUp: Date? = nil,
        maintenance: Date? = nil
    ) -> Self {
        switch health {
        case .connecting: .connecting
        case .live: .works
        case .late: .late
        case .noNewReadings: .trouble(.silent(never: newest == nil))
        case .offline: .offline
        case .unreachable: .trouble(.unreachable)
        case .signedOut: .trouble(.signedOut)
        case .rateLimited: .trouble(.busy)
        case .actionNeeded: .trouble(.terms)
        case .notShared: .trouble(personGone ? .personGone : .notShared)
        case .stopped: .trouble(.stopped)
        case .warmingUp: .warmUp(until: warmUp)
        case .maintenance: .maintenance(until: maintenance)
        }
    }

    /// What this iPhone itself is in the way with, which comes before anything the service says.
    static func own(locked: Bool, lost: Bool = false, behind: TimeInterval?) -> Self? {
        if locked { return .trouble(.locked) }
        if lost { return .trouble(.signedOut) }
        return behind.map { .trouble(.clockBehind(minutes: Int(($0 / 60).rounded()))) }
    }

    /// Home says it only once it matters: one answer that failed, with the last reading still new, is nobody's concern. What
    /// only the person can end is said at once.
    func why(since newest: Date?, at now: Date) -> WhyFacts {
        let isNew = newest.map { now.timeIntervalSince($0) <= SourceHealth.silentAfter } ?? false
        return switch self {
        case .connecting, .works, .late: WhyFacts(state: .live, since: newest)
        case .trouble(let trouble) where isNew && !trouble.needsPerson && !trouble.isClock: WhyFacts(since: newest)
        case .offline where isNew: WhyFacts(since: newest)
        case .trouble(let trouble): WhyFacts(state: .account(trouble), since: newest)
        case .offline: WhyFacts(state: .offline, since: newest)
        case .warmUp(let until): WhyFacts(state: .warmUp, since: newest, until: until)
        case .maintenance(let until): WhyFacts(state: .maintenance, since: newest, until: until)
        }
    }
}

nonisolated extension String {
    /// nil when there is nothing in it.
    var orNil: String? { isEmpty ? nil : self }
}

nonisolated extension SensorInfo {
    init(_ sensor: WearerSensor, renew: SensorRenew? = nil) {
        self.init(
            start: TimeInterval(sensor.start), end: TimeInterval(sensor.end), warmupEnd: TimeInterval(sensor.warmupEnd),
            renew: renew)
    }
}

// MARK: LibreLinkUp

nonisolated extension LibreLinkUpSnapshot {
    /// nil: nobody signed in.
    func account(at now: Date) -> Account? {
        guard !email.isEmpty || running else { return nil }
        return Account(
            login: email, people: people.map { Account.Person(id: $0.id, name: $0.name.orNil) },
            reads: running ? patient.orNil : nil,
            // a password refused is said whether it is read now or not
            state: running || signInAgain ? state(at: now) : nil, newest: running ? readings.last?.t : nil,
            answered: running ? lastAnswer : nil)
    }

    private func state(at now: Date) -> Account.State {
        .own(locked: keychainUnreadable || keychainRefused, lost: accountLost, behind: clockBehind)
            ?? .of(
                health(at: now), newest: readings.last?.t, personGone: pickedGone,
                warmUp: sensor.map { Date(timeIntervalSince1970: TimeInterval($0.sensor.warmupEnd)) },
                maintenance: maintenanceUntil(at: now))
    }

    /// What it says of `wanted`; nil while it still speaks of another person, or of nobody.
    func heard(of wanted: String, at now: Date) -> Heard? {
        guard running, !wanted.isEmpty, patient == wanted else { return nil }
        return Heard(
            history: KeptHistory.id(.libreLinkUp, patient), name: name.orNil, readings: readings,
            answered: monitoring ? lastAnswer : nil, why: state(at: now).why(since: readings.last?.t, at: now),
            // the one it says now, never one kept from the last time this account was read
            sensor: heard ? sensor.map { SensorInfo($0.sensor, renew: .libreApp) } : nil,
            log: LogFacts(entries: treatments + deleted),
            libreApp: monitoring ? LibreApp(type: deviceType, newest: readings.last?.t, answered: lastAnswer) : nil)
    }
}

// MARK: Dexcom Share

nonisolated extension DexcomShareSnapshot {
    func account(at now: Date) -> Account? {
        guard !name.isEmpty || running else { return nil }
        return Account(
            login: name, region: region, state: running || signInAgain ? state(at: now) : nil,
            newest: running ? readings.last?.t : nil, answered: running ? lastAnswer : nil)
    }

    private func state(at now: Date) -> Account.State {
        .own(locked: keychainUnreadable || keychainRefused, lost: accountLost, behind: clockBehind)
            ?? .of(health(at: now), newest: readings.last?.t)
    }

    func heard(of wanted: String, at now: Date) -> Heard? {
        guard running, !wanted.isEmpty, held == wanted else { return nil }
        return Heard(
            history: KeptHistory.id(.dexcomShare, held), readings: readings, answered: monitoring ? lastAnswer : nil,
            why: state(at: now).why(since: readings.last?.t, at: now), log: LogFacts(entries: treatments + deleted))
    }
}

// MARK: Nightscout

nonisolated extension NightscoutSnapshot {
    func account(site: String, at now: Date) -> Account {
        let isRead = NightscoutSite.parse(site).host == host
        return Account(
            login: NightscoutSite.parse(site).host, state: isRead ? state(at: now) : nil,
            newest: isRead ? readings.last?.t : nil, answered: isRead ? lastAnswer : nil,
            isReadOnly: isRead && readOnly,
            treatmentsRead: isRead ? treatmentsRead : nil)
    }

    private func state(at now: Date) -> Account.State {
        .own(locked: keychainUnreadable || keychainRefused, behind: clockBehind)
            ?? .of(
                health(at: now), newest: readings.last?.t,
                warmUp: sensor.map { Date(timeIntervalSince1970: TimeInterval($0.warmupEnd)) })
    }

    /// `wanted`: the site's root.
    func heard(of wanted: String, at now: Date) -> Heard? {
        let site = NightscoutSite.parse(wanted)
        guard site.problem == nil, !host.isEmpty, site.host == host else { return nil }
        return Heard(
            history: KeptHistory.id(.nightscout, site.root), readings: readings,
            answered: monitoring ? lastAnswer : nil, why: state(at: now).why(since: readings.last?.t, at: now),
            sensor: heard ? sensor.map { SensorInfo($0, renew: .itsApp) } : nil,
            log: LogFacts(
                entries: treatments + deleted, locks: Dictionary(uniqueKeysWithValues: pulled.map { ($0, .nightscout) })
            ))
    }
}

// MARK: Another Sukrara

nonisolated extension FollowerSnapshot {
    /// What it says of the person followed; nil while nobody is. `known`: whom this iPhone followed when the Keychain
    /// can't be read: the readings it holds are still theirs.
    func heard(known: String?, at now: Date, online: Bool, behind: TimeInterval? = nil) -> Heard? {
        guard link.isFollowing || (keychainUnreadable && !readings.isEmpty), let identity = identity ?? known else {
            return nil
        }
        return Heard(
            history: KeptHistory.id(.sukrara, identity), name: Profile.shownName(wearer?.name), readings: readings,
            answered: lastHeard(at: now), why: why(at: now, online: online, behind: behind),
            sensor: sensor.map { SensorInfo($0) },
            log: LogFacts(
                entries: treatments,
                locks: Dictionary(
                    // the ones this iPhone sent have a delivery; the rest are someone else's
                    uniqueKeysWithValues: treatments.filter { deliveries[$0.id] == nil }.map { ($0.id, .others) })))
    }

    /// When the followed phone was last heard, with a reading or only that it is there.
    func lastHeard(at now: Date) -> Date? {
        WearerStatus.heard(
            reading: readings.last.map { Int($0.t.timeIntervalSince1970) }, status: wearerStatus,
            now: Int(now.timeIntervalSince1970)
        ).map { Date(timeIntervalSince1970: TimeInterval($0)) }
    }

    func why(at now: Date, online: Bool, behind: TimeInterval? = nil) -> WhyFacts {
        let newest = readings.last?.t
        // said even while the last value shows: every new one is being dropped
        if let update { return WhyFacts(state: .otherVersion(thisApp: update == .thisApp), since: newest) }
        if let newest, now.timeIntervalSince(newest) <= SourceHealth.silentAfter {
            // the value is right, this iPhone's clock isn't
            guard case .trouble(let clock)? = Account.State.own(locked: false, behind: behind) else {
                return WhyFacts(since: newest)
            }
            return WhyFacts(state: .account(clock), since: newest)
        }
        let quiet = WearerQuiet.of(
            status: wearerStatus, heardAt: lastHeard(at: now).map { Int($0.timeIntervalSince1970) },
            now: Int(now.timeIntervalSince1970))
        guard case .source(var status, _) = quiet else {
            return WhyFacts(state: online || LinkPath.of(self) == .nearby ? .wearerQuiet : .offline, since: newest)
        }
        if status.st == "warmingUp", let sensor, TimeInterval(sensor.warmupEnd) > now.timeIntervalSince1970 {
            return WhyFacts(
                state: .warmUp, since: newest, until: Date(timeIntervalSince1970: TimeInterval(sensor.warmupEnd)))
        }
        guard status.problem else { return WhyFacts(state: .wearerQuiet, since: newest) }
        if status.st == "maintenance" {
            return WhyFacts(
                state: .maintenance, since: newest,
                until: status.until.map { Date(timeIntervalSince1970: TimeInterval($0)) })
        }
        if status.st == "ended" { return WhyFacts(state: .sensorEnded, since: newest) }
        // its beat moves the time alone, which is no other reason
        status.at = 0
        return WhyFacts(state: .theirSource(status), since: newest)
    }

    /// Where following stands, for the screens.
    func linkFacts(at now: Date, me: Profile?, opened: InviteFacts?) -> LinkFacts {
        var facts = LinkFacts(
            of: identity, name: Profile.shownName(wearer?.name), picture: wearer?.avatar, me: me?.name,
            myPicture: me?.avatar, heard: lastHeard(at: now), status: wearerStatus, opened: opened)
        switch link {
        case .notFollowing, .joining: facts.state = .none
        case .requested(let code, let name, let pairing):
            facts.state = .requested(code: pairing == nil ? code.orNil : nil)
            facts.name = facts.name ?? name
        case .following(let name, let canWrite):
            facts.state = .following
            facts.name = facts.name ?? name
            facts.canWrite = canWrite
        case .declined: facts.state = .declined
        case .inviteUsed: facts.state = .inviteUsed
        case .inviteExpired: facts.state = .inviteExpired
        case .revoked: facts.state = .revoked
        // the Keychain is read again by itself: they are still followed
        case .broken(.keyUnreadable): facts.state = .following
        case .broken: facts.state = .broken
        }
        facts.nearby = nearbyFacts
        facts.path =
            switch LinkPath.of(self) {
            case .nearby: .nearby
            case .offline: .offline
            case .internet, nil: .internet
            }
        return facts
    }
}
