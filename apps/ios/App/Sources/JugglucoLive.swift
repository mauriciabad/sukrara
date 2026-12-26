// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Network
import SukraraCore
import SukraraGraph
import SukraraShare

/// Juggluco on this network for `SourceDesk`: the Mac's reader (`JugglucoLanSource`: finds it, reads it, tells one person's from
/// another's), its address and secret, and how it does. Plain http, only to addresses of a home network and only over Wi-Fi.
///
/// iOS asks the person for the local network at the first try, and answers that try with *refused* while its question is up
/// (Apple, TN3179): whoever tried asks again once the app is in front.
final class JugglucoLive {
    let source: JugglucoLanSource
    private(set) var snapshot = LanSnapshot.off
    private let places: SourcePlaces
    private let clock: any TimeSource
    /// The address as it was typed ("" = found by itself); nil = it isn't used.
    var address: String?
    /// The one that answered when the person looked for it last in this run, by its sensors.
    private(set) var found: (what: FoundJuggluco, sensors: Set<String>)?
    /// Wi-Fi came or went: the iPhone may be home now.
    private var isOnWiFi: Bool?

    init(_ places: SourcePlaces, support: URL, clock: any TimeSource) {
        self.places = places
        self.clock = clock
        source = Self.reader(
            places, in: support.appending(path: "juggluco", directoryHint: .isDirectory), kept: places.paths.kept,
            clock: clock)
    }

    private static func reader(
        _ places: SourcePlaces, in folder: URL, kept: URL, clock: any TimeSource
    ) -> JugglucoLanSource {
        JugglucoLanSource.files(
            directory: folder, kept: kept, http: places.lan, clock: clock, interfaces: places.lanInterfaces)
    }

    /// Reads on, and says whenever something changed; `isAnother`: it is another person's from here on.
    func listen(_ changed: @escaping @MainActor (_ isAnother: Bool) -> Void) -> Task<Void, Never> {
        Task { [weak self, source] in
            for await snapshot in await source.snapshots() {
                guard let self else { return }
                let before = self.snapshot.person
                let isAnother = !before.isEmpty && snapshot.person != before
                self.snapshot = snapshot
                changed(isAnother)
            }
        }
    }

    /// Whose it is, before anything else is told of it.
    func open() async {
        for await snapshot in await source.snapshots() {
            self.snapshot = snapshot
            break
        }
    }

    var history: String { snapshot.history }

    /// How to read it, the secret as the Keychain gives it now; one it doesn't give is asked for again with the next look.
    nonisolated static func config(_ address: String, _ secrets: any SecretStoring) -> LanConfig {
        let secret = try? secrets.read(account: MacSettings.jugglucoSecretAccount)
        return LanConfig(address: address, secret: secret.map { String(decoding: $0, as: UTF8.self) } ?? "")
    }

    /// As the source that is read.
    func live(clock: any TimeSource) -> any LiveSource {
        let (source, secrets) = (source, places.secrets)
        let config: @Sendable () async -> LanConfig = { [weak self] in
            Self.config(await self?.address ?? "", secrets)
        }
        return AccountSource<LanSnapshot>(
            .lanJuggluco, clock: clock,
            calls: AccountCalls(
                snapshots: { await source.snapshots() }, begin: { await source.set(config()) },
                end: { await source.set(nil) },
                ask: {
                    await source.set(config())
                    await source.retry()
                },
                readings: { await source.readings(since: $0) }, write: { await source.write($0) },
                heard: { $0.heard(at: $1) }, isFilling: { $0.bringingBackTo != nil }))
    }

    // MARK: Connecting

    /// Looks for it once with nothing kept of that: a wrong address or secret never takes the place of what works.
    func tryOut(address: String, secret typed: String) async -> Result<SignedIn, SignInTrouble> {
        let trial = FileManager.default.temporaryDirectory.appending(
            path: "juggluco-\(UUID().uuidString)", directoryHint: .isDirectory)
        defer { try? FileManager.default.removeItem(at: trial) }
        let reader = Self.reader(places, in: trial, kept: trial, clock: clock)
        var config = Self.config(address, places.secrets)
        if !typed.isEmpty { config.secret = typed }
        await reader.set(config)
        var answer: LanSnapshot?
        for await snapshot in await reader.snapshots() where snapshot.isAnswer {
            answer = snapshot
            break
        }
        let sensors = await reader.sensors
        await reader.set(nil)
        guard !Task.isCancelled, let answer else { return .failure(.cancelled) }
        if case .connected(let host) = answer.state {
            let isRead = await !source.sensors.isDisjoint(with: sensors)
            found = (
                FoundJuggluco(
                    host: host, sensor: answer.pair?.counts, newest: answer.readings.last, isRead: isRead), sensors
            )
            return .success(answer.readings.isEmpty ? .noGlucose : .ready)
        }
        return .failure(answer.trouble.map(SignInTrouble.juggluco) ?? .unreachable)
    }

    /// Keeps the secret that worked; an empty one leaves the one there is.
    func keep(secret: String) throws {
        guard !secret.isEmpty else { return }
        try places.secrets.write(Data(secret.utf8), account: MacSettings.jugglucoSecretAccount)
    }

    /// Another person's from here on: the one that was found last, in a history of its own. false = none was found.
    func readsAnother() async -> Bool {
        guard let found else { return false }
        await source.reads(another: found.sensors)
        // what is asked of it next is about them already
        await open()
        return true
    }

    func forget() {
        (address, found) = (nil, nil)
        try? places.secrets.delete(account: MacSettings.jugglucoSecretAccount)
    }

    // MARK: Its page

    func does(_ ask: JugglucoAsk) async {
        switch ask {
        case .answer(let whose, let host):
            let answer: LanAnswer =
                switch whose {
                case .samePerson: .samePerson
                case .someoneElse: .someoneElse
                case .notNow: .cancel
                }
            await source.answer(answer, host: host)
        case .use(let sensor): await source.use(sensor)
        }
    }

    /// The network this iPhone is on changed. true = it came onto a Wi-Fi: Juggluco may be there.
    func moved(isOnWiFi now: Bool) -> Bool {
        defer { isOnWiFi = now }
        return now && isOnWiFi == false
    }
}

nonisolated extension LanSnapshot {
    /// How long ago it may have answered and still be there: it says something every 20 s, and that is told once a minute.
    private static let isThere: TimeInterval = 150

    var history: String { KeptHistory.id(.lanJuggluco, whose) }
    /// Its key, before the first word too.
    var whose: String { person.isEmpty ? LanPeople.first : person }

    /// A try has come to its end.
    var isAnswer: Bool {
        switch state {
        case .off, .looking: false
        default: true
        }
    }

    var trouble: JugglucoTrouble? {
        switch state {
        case .off, .looking, .connected: nil
        case .notFound, .unreachable: .notHere
        case .unauthorized: .secret
        case .refused: .notHomeAddress
        case .localNetworkDenied: .networkRefused
        case .another(let host): .another(host)
        }
    }

    /// `address`: as it was typed; `isRead`: it is the source, or the next one.
    func account(address: String, isRead: Bool, at now: Date) -> Account {
        var facts = JugglucoFacts()
        if case .connected(let host) = state {
            facts.host = host
            if let pair, let other = pair.other { (facts.counts, facts.other) = (pair.counts, other) }
        }
        return Account(
            login: address, state: isRead ? health(at: now) : nil, newest: isRead ? readings.last?.t : nil,
            answered: isRead ? lastAnswer : nil, juggluco: facts)
    }

    func health(at now: Date) -> Account.State {
        if let trouble { return .trouble(.juggluco(trouble)) }
        // asleep in between, the iPhone lost it without a word: it is looked for again
        guard case .connected = state, let lastAnswer, now.timeIntervalSince(lastAnswer) <= Self.isThere else {
            return .connecting
        }
        let newest = readings.last?.t
        let health = SourceHealth.state(
            outcome: .ok, online: true, newestAge: newest.map { now.timeIntervalSince($0) },
            warmingUp: SourceHealth.warming(sensor, latest: newest, now: now))
        return .of(
            health, newest: newest, warmUp: sensor.map { Date(timeIntervalSince1970: TimeInterval($0.warmupEnd)) })
    }

    /// What it says of the person it reads; nil while it isn't read.
    func heard(at now: Date) -> Heard? {
        guard state != .off else { return nil }
        return Heard(
            history: history, readings: readings, answered: [lastAnswer, theirsAnswered].compactMap(\.self).max(),
            why: health(at: now).why(since: readings.last?.t, at: now),
            sensor: sensor.map { SensorInfo($0, renew: .juggluco) },
            log: LogFacts(entries: treatments + deleted))
    }
}
