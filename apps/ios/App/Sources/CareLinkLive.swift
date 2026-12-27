// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraGraph
import SukraraShare
import Synchronization

// MiniMed CareLink as this iPhone's source: the shared `CareLinkSource` signs in, asks, waits and keeps.

nonisolated extension CareLinkSnapshot {
    /// nil: nobody signed in.
    func account(at now: Date, isUS: Bool) -> Account? {
        guard !username.isEmpty || running else { return nil }
        let isCarePartner = role == .carepartner
        return Account(
            login: username,
            people: isCarePartner
                ? patients.map {
                    Account.Person(
                        id: CareLinkState.whose(account: username, patient: $0.username), name: $0.name.orNil)
                } : [],
            reads: running ? whose.orNil : nil, state: running || signInAgain ? state(at: now) : nil,
            newest: running ? readings.last?.t : nil, answered: running ? lastAnswer : nil,
            treatmentsRead: running ? treatmentsRead : nil,
            careLink: Account.CareLink(isUS: isUS, isCarePartner: isCarePartner))
    }

    private func state(at now: Date) -> Account.State {
        .own(locked: keychainUnreadable || keychainRefused, lost: accountLost, behind: nil)
            ?? .of(
                health(at: now), newest: quietSince, personGone: pickedGone,
                warmUp: life(at: now).map { Date(timeIntervalSince1970: TimeInterval($0.warmupEnd)) })
    }

    /// CareLink says when the sensor ends, never when it began: 15 days before.
    private func life(at now: Date) -> SensorLives.Sensor? {
        SensorLives.life(
            .maybeEnd, person: .theirs, said: sensor.map { SensorLives.Said(id: $0.id, end: $0.end) }, wearMin: 0,
            manualStart: nil, now: now.timeIntervalSince1970)
    }

    /// What it says of `wanted` (`CareLinkState.whose`); nil while it still speaks of another person, or of nobody.
    func heard(of wanted: String, at now: Date) -> Heard? {
        guard running, !wanted.isEmpty, whose == wanted else { return nil }
        return Heard(
            history: KeptHistory.id(.miniMed, whose), name: name.orNil, firstName: firstName, readings: readings,
            answered: monitoring ? lastAnswer : nil, why: state(at: now).why(since: readings.last?.t, at: now),
            sensor: heard ? life(at: now).map { SensorInfo($0.wearer, renew: .pump) } : nil,
            log: LogFacts(
                entries: treatments + deleted + pumpLog,
                locks: Dictionary(pumpLog.map { ($0.id, LogFacts.Lock.pump) }, uniquingKeysWith: { first, _ in first }))
        )
    }
}

extension AccountSource where Snapshot == CareLinkSnapshot {
    /// `whose`: the account and whom it reads (`CareLinkState.whose`).
    static func careLink(_ source: any CareLinkSourcing, whose: String, clock: any TimeSource) -> AccountSource {
        AccountSource(
            .careLink, clock: clock,
            calls: AccountCalls(
                snapshots: { await source.snapshots() },
                begin: { await source.set(CareLinkConfig(patient: CareLinkSource.patient(of: whose))) },
                end: { await source.set(nil) },
                ask: {
                    // opening the app again and again doesn't ask Medtronic more often than its own app does
                    var last: Date?
                    for await snapshot in await source.snapshots() {
                        last = snapshot.outcome == .ok ? snapshot.lastAnswer : nil
                        break
                    }
                    if let last, (0..<CareLinkPoll.minimum).contains(clock.now.timeIntervalSince(last)) { return }
                    await source.retry(byPerson: false)
                },
                readings: { await source.readings(since: $0) }, write: { await source.write($0) },
                heard: { $0.heard(of: whose, at: $1) }))
    }
}

/// CareLink's calls with the app kept awake for them. It gives a new refresh token each time and ends the session when the old one
/// comes again: iOS must not put Sukrara to sleep between that question and the Keychain. So the question for a new token isn't
/// begun late: it has iOS's time from its own beginning, waits for the next wake when little of it is left, and gives up before
/// that is over. A network slower than that can still lose the answer.
nonisolated final class AwakeCareLinkHTTP: CareLinkHTTP {
    /// A new token is asked for only with this much time left, in seconds.
    static let needed: TimeInterval = 10
    /// And no longer than this.
    static let most: TimeInterval = 15

    /// Too little of iOS's time was left to begin.
    struct TooLate: Error {}

    private let inner: any CareLinkHTTP
    private let hold: @Sendable (_ name: String, _ anew: Bool) -> @Sendable () -> Void
    /// How long iOS lets Sukrara run yet, in seconds: endless on the screen.
    private let left: @Sendable () async -> TimeInterval
    /// The question for a new token that was sent last. Its answer lost, the sooner it is asked again the better.
    private let sent = Mutex<Data?>(nil)

    init(
        inner: any CareLinkHTTP, hold: @escaping @Sendable (_ name: String, _ anew: Bool) -> @Sendable () -> Void,
        left: @escaping @Sendable () async -> TimeInterval
    ) {
        (self.inner, self.hold, self.left) = (inner, hold, left)
    }

    func send(_ request: URLRequest) async throws -> (status: Int, body: Data, headers: [String: String]) {
        let isForToken = Self.isForToken(request)
        let done = hold("carelink", isForToken)
        defer {
            Task {
                try? await Task.sleep(for: .seconds(1))
                done()
            }
        }
        guard isForToken else { return try await inner.send(request) }
        if sent.withLock({ $0 != request.httpBody }), await left() < Self.needed { throw TooLate() }
        sent.withLock { $0 = request.httpBody }
        var request = request
        request.timeoutInterval = min(request.timeoutInterval, Self.most)
        return try await inner.send(request)
    }

    /// `CareLink.refreshForm`: it uses up the refresh token.
    static func isForToken(_ request: URLRequest) -> Bool {
        request.httpBody.map { String(decoding: $0, as: UTF8.self).contains("grant_type=refresh_token") } ?? false
    }

    func page(_ url: URL) -> URL { inner.page(url) }
}

/// The two halves of a sign-in: Medtronic's page is the browser's, Sukrara never sees the password.
nonisolated extension CareLinkBegin {
    /// Why there is no page to open; nil = there is.
    var trouble: SignInTrouble? {
        switch self {
        case .page: nil
        case .offline: .offline
        case .unreachable: .unreachable
        case .unsupportedCountry: .otherRegion
        case .stopped: .stopped
        }
    }
}

nonisolated extension CareLinkConnectResult {
    /// Whom to read, as `SourceChoice.picks` keeps it; `.failure` in the words of every sign-in.
    var answer: Result<(pick: String?, people: [Account.Person]), SignInTrouble> {
        switch self {
        case .connected(let username, let role, let patients, let picked):
            guard role == .carepartner else {
                return .success((CareLinkState.whose(account: username, patient: nil), []))
            }
            func whose(_ patient: String) -> String { CareLinkState.whose(account: username, patient: patient) }
            return .success(
                (picked.map(whose), patients.map { Account.Person(id: whose($0.username), name: $0.name.orNil) }))
        case .cancelled: return .failure(.cancelled)
        case .refused: return .failure(.refused(again: false))
        case .offline: return .failure(.offline)
        case .unreachable: return .failure(.unreachable)
        case .rateLimited: return .failure(.busy)
        case .stopped: return .failure(.stopped)
        case .noOne: return .failure(.nobodyShares)
        }
    }
}
