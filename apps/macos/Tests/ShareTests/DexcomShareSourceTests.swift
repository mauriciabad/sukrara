// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraTesting
import Synchronization
import Testing

@testable import SukraraCore
@testable import SukraraShare

/// The Dexcom Share source's loop over a fake Share (no network, no real account): one sign-in at a time, the session
/// kept, the waits a refusal or a lock leaves behind a restart too, another account, the treatment log.
@Suite(.endsInTime) struct DexcomShareSourceTests {
    let clock = FakeClock()
    static let ana = FakeDexcomShareHTTP.identity("ana_example")
    static let leo = FakeDexcomShareHTTP.identity("leo_example")
    static let password = FakeDexcomShareHTTP.password

    /// The loop's waits: it sleeps until the test wakes it.
    final class Waits: Sendable {
        private let state = Mutex<(asked: [Double], sleeping: [UUID: CheckedContinuation<Void, any Error>])>(([], [:]))
        var asked: [Double] { state.withLock { $0.asked } }

        func sleep(_ s: Double) async throws {
            let id = UUID()
            try await withTaskCancellationHandler {
                try await withCheckedThrowingContinuation { c in
                    let gone = state.withLock { st in
                        if Task.isCancelled { return true }
                        st.asked.append(s)
                        st.sleeping[id] = c
                        return false
                    }
                    if gone { c.resume(throwing: CancellationError()) }
                }
            } onCancel: {
                state.withLock { $0.sleeping.removeValue(forKey: id) }?.resume(throwing: CancellationError())
            }
        }

        func wake() {
            let all = state.withLock { st in
                defer { st.sleeping = [:] }
                return Array(st.sleeping.values)
            }
            for c in all { c.resume() }
        }
    }

    final class Rig: Sendable {
        let http: FakeDexcomShareHTTP
        let secrets = InMemorySecretStore()
        let waits = Waits()
        let dir = FileManager.default.temporaryDirectory.appending(path: "dexcomshare-\(UUID().uuidString)")
        let clock: FakeClock

        init(_ clock: FakeClock) {
            self.clock = clock
            http = FakeDexcomShareHTTP(clock: clock)
        }

        deinit { try? FileManager.default.removeItem(at: dir) }

        var kept: URL { dir.appending(path: "kept") }

        /// The source as a start of the app makes it: again = a restart over the same files and Keychain.
        func source() -> DexcomShareSource {
            DexcomShareSource(
                http: http, directory: dir, kept: kept, secrets: secrets, clock: clock,
                sleep: { [waits] in try await waits.sleep($0) })
        }

        /// A restart: the run before is gone, only its files and the Keychain are left.
        func restart(_ old: DexcomShareSource) async -> DexcomShareSource {
            await old.set(nil)
            return source()
        }

        var secret: String {
            (try? secrets.read(account: MacSettings.dexcomShareSecretAccount)).map {
                String(decoding: $0, as: UTF8.self)
            }
                ?? ""
        }
    }

    static func now(_ source: DexcomShareSource) async -> DexcomShareSnapshot {
        for await s in await source.snapshots() { return s }
        return .off
    }

    /// The source once `ok` is true of it.
    static func until(_ source: DexcomShareSource, _ ok: (DexcomShareSnapshot) -> Bool) async -> DexcomShareSnapshot {
        for _ in 0..<500 {
            let s = await now(source)
            if ok(s) { return s }
            try? await Task.sleep(for: .milliseconds(10))
        }
        return await now(source)
    }

    static func until(_ ok: () -> Bool) async {
        for _ in 0..<500 where !ok() { try? await Task.sleep(for: .milliseconds(10)) }
        #expect(ok())
    }

    /// Ana signed in and read.
    static func reading(_ rig: Rig) async -> DexcomShareSource {
        let source = rig.source()
        #expect(
            await source.connect(region: .ous, name: "ana_example", password: password)
                == .connected(identity: ana, glucose: true, other: false))
        await source.set(DexcomShareConfig(account: ana))
        await until { !rig.waits.asked.isEmpty }
        return source
    }

    @Test func aSignInReadsTheGlucoseOnceAndGoesOnWithItsSession() async throws {
        let rig = Rig(clock)
        let source = await Self.reading(rig)
        // one sign-in brought the readings: using the account asks nothing again
        #expect(rig.http.calls == [.authenticate, .login, .read])
        var s = await Self.now(source)
        #expect(s.running && s.monitoring && s.outcome == .ok && s.readings.count == 12 && s.held == Self.ana)
        #expect(s.health(at: clock.now) == .live)
        // the reading is 60 s old: the next one is asked for when it is due, plus the margin
        #expect(rig.waits.asked == [260])
        // 5 minutes later the same session reads the last hour, no sign-in
        clock.advance(by: 300)
        rig.waits.wake()
        await Self.until { rig.waits.asked.count == 2 }
        #expect(rig.http.calls.suffix(1) == [.read] && rig.http.signIns == 1)
        #expect(rig.http.requests.last?.url?.query()?.contains("minutes=60&maxCount=24") == true)
        s = await Self.now(source)
        #expect(s.readings.count == 13)
        // the headers and the hosts the contract names
        for r in rig.http.requests {
            #expect(r.url?.scheme == "https" && r.url?.host() == "shareous1.dexcom.com" && r.httpMethod == "POST")
            #expect(r.value(forHTTPHeaderField: "User-Agent")?.hasPrefix("Sukrara/") == true)
        }
        await source.set(nil)
    }

    /// A session that ended signs in again once, by the account's id, and the new one is saved before it is read with.
    @Test func aNewSessionIsSavedBeforeItIsReadWith() async {
        let rig = Rig(clock)
        let source = await Self.reading(rig)
        let old = rig.secret
        rig.http.change { s in
            s.sessions = []
            s.before = { [rig] call in
                // the readings are asked again only with a session the Keychain already has
                if call == .read, rig.http.calls.last == .read, rig.http.calls.dropLast().last == .login {
                    #expect(rig.secret != old)
                }
            }
        }
        clock.advance(by: 300)
        rig.waits.wake()
        await Self.until { rig.waits.asked.count == 2 }
        #expect(rig.http.calls.suffix(3) == [.read, .login, .read])
        #expect(rig.secret != old)
        await source.set(nil)
    }

    /// Switched to another source, nothing is asked any more; a restart asks with the session kept.
    @Test func aSourceNotUsedStopsAndARestartKeepsItsSession() async {
        let rig = Rig(clock)
        let source = await Self.reading(rig)
        await source.set(nil)
        let calls = rig.http.calls.count
        clock.advance(by: 3600)
        await source.retry()
        await source.network(online: false)
        await source.network(online: true)
        try? await Task.sleep(for: .milliseconds(50))
        #expect(rig.http.calls.count == calls)
        #expect(await Self.now(source).running == false)
        let again = rig.source()
        await again.set(DexcomShareConfig(account: Self.ana))
        _ = await Self.until(again) { $0.outcome == .ok }
        #expect(rig.http.calls.count == calls + 1 && rig.http.calls.last == .read)
        await again.set(nil)
    }

    /// The saved password refused: said at once, tried once more after 15 minutes, then never, whatever asks.
    @Test func aRefusedPasswordIsTriedOnceMoreAndARestartGrantsNoTry() async {
        let rig = Rig(clock)
        var source = await Self.reading(rig)
        rig.http.change {
            $0.sessions = []
            $0.signIn = FakeDexcomShareHTTP.State.fault("AccountPasswordInvalid")
        }
        func signIns() -> Int { rig.http.calls.filter { $0 != .read }.count }
        let before = signIns()
        clock.advance(by: 300)
        rig.waits.wake()
        var s = await Self.until(source) { $0.signInAgain }
        #expect(s.health(at: clock.now) == .signedOut && signIns() == before + 1)
        await Self.until { rig.waits.asked.last == 900 }
        // Try Again, the network back and a restart don't try before that
        await source.retry()
        await source.network(online: false)
        await source.network(online: true)
        source = await rig.restart(source)
        clock.advance(by: 300)
        await source.set(DexcomShareConfig(account: Self.ana))
        await Self.until { rig.waits.asked.last == 600 }
        #expect(signIns() == before + 1)
        #expect(await Self.now(source).health(at: clock.now) == .signedOut)
        // the one more try, refused too: the password goes, and only the person can go on
        clock.advance(by: 601)
        rig.waits.wake()
        await Self.until { signIns() == before + 2 }
        await Self.until { !rig.secret.contains(Self.password) }
        await source.retry()
        source = await rig.restart(source)
        await source.set(DexcomShareConfig(account: Self.ana))
        clock.advance(by: 86_400)
        await source.retry()
        try? await Task.sleep(for: .milliseconds(50))
        #expect(signIns() == before + 2)
        s = await Self.now(source)
        #expect(s.signInAgain && s.name == "ana_example" && s.region == .ous)
        // signing in again goes on with the same history
        rig.http.change { $0.signIn = nil }
        #expect(
            await source.connect(region: .ous, name: "ana_example", password: Self.password)
                == .connected(identity: Self.ana, glucose: true, other: false))
        s = await Self.until(source) { $0.outcome == .ok }
        #expect(!s.signInAgain && s.health(at: clock.now) == .live && s.running)
        await source.set(nil)
    }

    @Test func aLockedAccountWaitsInTheFormAndLongerByItself() async {
        let rig = Rig(clock)
        var source = await Self.reading(rig)
        rig.http.change {
            $0.sessions = []
            $0.signIn = FakeDexcomShareHTTP.State.fault("SSO_AuthenticateMaxAttemptsExceeded")
        }
        clock.advance(by: 300)
        rig.waits.wake()
        var s = await Self.until(source) { $0.outcome == .rateLimited }
        await Self.until { rig.waits.asked.last == 1800 }
        let until = clock.now.addingTimeInterval(900)
        #expect(s.health(at: clock.now) == .rateLimited)
        s = await Self.until(source) { $0.locked != nil }
        #expect(s.wait(region: .ous, name: " Ana_example ", at: clock.now) == until)
        #expect(s.wait(region: .ous, name: "leo_example", at: clock.now) == nil)
        // Sign In before the time doesn't reach Dexcom, after a restart neither
        let calls = rig.http.calls.count
        source = await rig.restart(source)
        await source.set(DexcomShareConfig(account: Self.ana))
        #expect(
            await source.connect(region: .ous, name: "ana_example", password: Self.password) == .locked(until: until))
        #expect(rig.http.calls.count == calls)
        await Self.until { rig.waits.asked.last == 1800 }
        // by itself the wait doubles
        clock.advance(by: 1801)
        rig.waits.wake()
        await Self.until { rig.waits.asked.last == 3600 }
        // after 15 minutes the form may try, and a good sign-in ends every wait
        clock.advance(by: 901)
        rig.http.change { $0.signIn = nil }
        #expect(
            await source.connect(region: .ous, name: "ana_example", password: Self.password)
                == .connected(identity: Self.ana, glucose: true, other: false))
        s = await Self.now(source)
        #expect(s.locked == nil && s.outcome == .ok)
        await source.set(nil)
    }

    /// Whatever comes between two refusals, the second is the last by itself (poll.json `tries`).
    @Test func refusedLockedRefusedIsTriedNoThirdTime() async {
        let rig = Rig(clock)
        let source = await Self.reading(rig)
        func signIns() -> Int { rig.http.calls.filter { $0 != .read }.count }
        func answers(_ code: String) { rig.http.change { $0.signIn = FakeDexcomShareHTTP.State.fault(code) } }
        let before = signIns()
        rig.http.change { $0.sessions = [] }
        answers("AccountPasswordInvalid")
        clock.advance(by: 300)
        rig.waits.wake()
        await Self.until { rig.waits.asked.last == 900 }
        answers("SSO_AuthenticateMaxAttemptsExceeded")
        clock.advance(by: 901)
        rig.waits.wake()
        await Self.until { rig.waits.asked.last == 1800 }
        answers("AccountPasswordInvalid")
        clock.advance(by: 1801)
        rig.waits.wake()
        await Self.until { !rig.secret.contains(Self.password) }
        clock.advance(by: 86_400)
        await source.retry()
        try? await Task.sleep(for: .milliseconds(50))
        #expect(signIns() == before + 3)
        #expect(await Self.now(source).signInAgain)
        await source.set(nil)
    }

    /// A lock met in the form holds the source's own second try, which was due inside it.
    @Test func aLockMetInTheFormHoldsTheSourcesOwnTry() async {
        let rig = Rig(clock)
        let source = await Self.reading(rig)
        rig.http.change {
            $0.sessions = []
            $0.signIn = FakeDexcomShareHTTP.State.fault("AccountPasswordInvalid")
        }
        clock.advance(by: 300)
        rig.waits.wake()
        await Self.until { rig.waits.asked.last == 900 }
        rig.http.change { $0.signIn = FakeDexcomShareHTTP.State.fault("SSO_AuthenticateMaxAttemptsExceeded") }
        clock.advance(by: 600)
        let until = clock.now.addingTimeInterval(900)
        #expect(
            await source.connect(region: .ous, name: "Ana_example", password: Self.password) == .locked(until: until))
        await Self.until { rig.waits.asked.last == 1800 }
        await source.set(nil)
    }

    /// The session still reads while the form met a lock; were it to end in it, no sign-in follows until the lock is over.
    @Test func aSessionThatEndsInALockSignsInAfterIt() async {
        let rig = Rig(clock)
        let source = await Self.reading(rig)
        func signIns() -> Int { rig.http.calls.filter { $0 != .read }.count }
        rig.http.change { $0.signIn = FakeDexcomShareHTTP.State.fault("SSO_AuthenticateMaxAttemptsExceeded") }
        _ = await source.connect(region: .ous, name: "ana_example", password: Self.password)
        rig.http.change { $0.signIn = nil }
        let before = signIns()
        await Self.until { rig.waits.asked.count == 2 }
        clock.advance(by: 300)
        rig.waits.wake()
        await Self.until { rig.waits.asked.count == 3 }
        #expect(await Self.now(source).readings.count == 13)
        rig.http.change { $0.sessions = [] }
        clock.advance(by: 300)
        rig.waits.wake()
        // the lock's half hour, 10 minutes of it gone
        await Self.until { rig.waits.asked.last == 1200 }
        #expect(signIns() == before)
        #expect(await Self.now(source).health(at: clock.now) == .rateLimited)
        clock.advance(by: 1201)
        rig.waits.wake()
        await Self.until { signIns() == before + 1 }
        await source.set(nil)
    }

    /// Back to Dexcom Share after another source: nothing is monitored, nor said to be fine, before Dexcom answered. The
    /// stored readings are hours old, so *No data* would ring at once.
    @Test func comingBackFromAnotherSourceWaitsForTheFirstAnswer() async {
        let rig = Rig(clock)
        let source = await Self.reading(rig)
        for away in [60, 5 * 3600] as [TimeInterval] {
            await source.set(nil)
            rig.http.change { $0.unanswered = .notConnectedToInternet }
            clock.advance(by: away)
            await source.set(DexcomShareConfig(account: Self.ana))
            var s = await Self.until(source) { $0.outcome != nil }
            #expect(!s.monitoring && s.outcome == .network)
            rig.http.change { $0.unanswered = nil }
            await source.retry()
            s = await Self.until(source) { $0.monitoring }
            #expect(s.monitoring && s.outcome == .ok)
        }
        await source.set(nil)
    }

    /// Another account without glucose, used anyway: monitored at once, though the one before was switched off meanwhile.
    /// The person before is no longer monitored the moment the account is another's.
    @Test func anotherAccountUsedAnywayIsMonitoredAtOnce() async {
        let rig = Rig(clock)
        rig.http.change { $0.noGlucose = true }
        let source = rig.source()
        _ = await source.connect(region: .ous, name: "ana_example", password: Self.password)
        await source.set(DexcomShareConfig(account: Self.ana))
        #expect(await Self.now(source).monitoring)
        #expect(
            await source.connect(region: .ous, name: "leo_example", password: Self.password)
                == .connected(identity: Self.leo, glucose: false, other: false))
        #expect(await Self.now(source).monitoring == false)
        rig.http.change { $0.unanswered = .notConnectedToInternet }
        await source.set(nil)
        await source.set(DexcomShareConfig(account: Self.leo))
        let s = await Self.now(source)
        #expect(s.monitoring && s.health(at: clock.now) == .noNewReadings)
        await source.set(nil)
    }

    /// Odd answers (a session that ended as no client has told of) ask for one new session, at most once an hour.
    @Test func oddAnswersAskForOneNewSession() async {
        let rig = Rig(clock)
        let source = await Self.reading(rig)
        func logins() -> Int { rig.http.calls.filter { $0 == .login }.count }
        func round() async {
            let asked = rig.waits.asked
            clock.advance(by: (asked.last ?? 0) + 1)
            rig.waits.wake()
            await Self.until { rig.waits.asked.count == asked.count + 1 }
        }
        rig.http.change { $0.read = (401, "") }
        for _ in 0..<3 { await round() }
        #expect(logins() == 1)
        #expect(await Self.now(source).health(at: clock.now) == .unreachable)
        rig.http.change {
            $0.read = nil
            $0.sessions = []
        }
        await round()
        #expect(rig.http.calls.suffix(2) == [.login, .read] && logins() == 2)
        #expect(await Self.now(source).health(at: clock.now) == .live)
        rig.http.change { $0.read = (401, "") }
        for _ in 0..<5 { await round() }
        #expect(logins() == 2)
        clock.advance(by: 3600)
        await round()
        #expect(logins() == 3)
        await source.set(nil)
    }

    /// A lock met in the form alone is kept too: nothing is signed in, and quitting Sukrara doesn't grant a try.
    @Test func aLockMetInTheFormSurvivesARestart() async {
        let rig = Rig(clock)
        rig.http.change { $0.signIn = FakeDexcomShareHTTP.State.fault("SSO_AuthenticateMaxAttemptsExceeded") }
        let until = clock.now.addingTimeInterval(900)
        #expect(
            await rig.source().connect(region: .us, name: "ana@example.com", password: "x") == .locked(until: until))
        clock.advance(by: 60)
        let source = rig.source()
        #expect(await source.connect(region: .us, name: "ana@example.com", password: "y") == .locked(until: until))
        #expect(rig.http.calls == [.authenticate])
        #expect(await Self.now(source).name.isEmpty)
    }

    @Test func aWrongSignInIsSaidOnceAndThenWarnsOfTheLock() async {
        let rig = Rig(clock)
        let source = rig.source()
        #expect(await source.connect(region: .ous, name: "ana_example", password: "wrong") == .refused(again: false))
        #expect(
            await source.connect(region: .us, name: "ana_example", password: Self.password) == .refused(again: true))
        // nothing of a refused sign-in is kept
        #expect(!rig.secret.contains("ana_example"))
        rig.http.change { $0.unanswered = .notConnectedToInternet }
        #expect(await source.connect(region: .ous, name: "ana_example", password: "x") == .offline)
        rig.http.change { $0.unanswered = nil }
        rig.http.change { $0.signIn = (503, "<html></html>") }
        #expect(await source.connect(region: .ous, name: "ana_example", password: "x") == .unreachable)
        rig.http.change { $0.signIn = (404, "") }
        #expect(await source.connect(region: .ous, name: "ana_example", password: "x") == .stopped)
        rig.http.change { $0.signIn = (429, "") }
        #expect(await source.connect(region: .ous, name: "ana_example", password: "x") == .rateLimited)
    }

    /// *Sign In* while a round talks to Dexcom waits for it: never two sign-ins at once.
    @Test func aSignInWaitsForTheRoundUnderWay() async {
        let rig = Rig(clock)
        let source = await Self.reading(rig)
        let inside = Mutex((now: 0, most: 0))
        rig.http.change {
            $0.before = { _ in
                inside.withLock {
                    $0.now += 1
                    $0.most = max($0.most, $0.now)
                }
                try? await Task.sleep(for: .milliseconds(60))
                inside.withLock { $0.now -= 1 }
            }
        }
        clock.advance(by: 300)
        let calls = rig.http.calls.count
        rig.waits.wake()
        await Self.until { rig.http.calls.count > calls }
        async let a = source.connect(region: .ous, name: "ana_example", password: Self.password)
        async let b = source.connect(region: .ous, name: "ana_example", password: "wrong")
        _ = await (a, b)
        #expect(inside.withLock { $0.most } == 1)
        await source.set(nil)
    }

    /// The source switched off while a round waits for its answer: what arrives is dropped.
    @Test func anAnswerAfterTheSourceChangedIsDropped() async {
        let rig = Rig(clock)
        let source = await Self.reading(rig)
        let held = await source.readings(since: .distantPast).count
        rig.http.change { $0.before = { _ in try? await Task.sleep(for: .milliseconds(100)) } }
        clock.advance(by: 300)
        let calls = rig.http.calls.count
        rig.waits.wake()
        await Self.until { rig.http.calls.count > calls }
        await source.set(nil)
        try? await Task.sleep(for: .milliseconds(200))
        #expect(await source.readings(since: .distantPast).count == held)
        #expect(await Self.now(source).outcome == nil)
    }

    /// No glucose: signed in, told apart from a session that ended, asked again without a new sign-in; used anyway, it
    /// says *no glucose*, never *connecting*.
    @Test func anAccountWithoutGlucoseCanBeCheckedAgainOrUsedAnyway() async {
        let rig = Rig(clock)
        rig.http.change { $0.noGlucose = true }
        let source = rig.source()
        let none = DexcomShareResult.connected(identity: Self.ana, glucose: false, other: false)
        #expect(await source.connect(region: .ous, name: "ana_example", password: Self.password) == none)
        #expect(await source.check() == none)
        #expect(rig.http.calls == [.authenticate, .login, .read, .read])
        await source.set(DexcomShareConfig(account: Self.ana))
        let s = await Self.now(source)
        #expect(s.running && s.outcome == .ok && s.readings.isEmpty && s.health(at: clock.now) == .noNewReadings)
        rig.http.change { $0.noGlucose = false }
        #expect(await source.check() == .connected(identity: Self.ana, glucose: true, other: false))
        #expect(await Self.now(source).health(at: clock.now) == .live)
        await source.set(nil)
    }

    static func carbs(_ clock: FakeClock) -> Treatment {
        Treatment(
            id: UUID().uuidString.lowercased(), k: .carbs, a: 30, t: Int64(clock.now.timeIntervalSince1970), n: "",
            u: Int64(clock.now.timeIntervalSince1970 * 1000), o: .mac)
    }

    /// Another account while this Mac holds the first one's data: it waits for the person's word. Somebody else's: the
    /// first one's history stays in its folder and comes back; the same person's: the history goes on.
    @Test func anotherAccountWaitsForThePersonsWord() async {
        let rig = Rig(clock)
        let source = await Self.reading(rig)
        #expect(await source.write(Self.carbs(clock)))
        let other = DexcomShareResult.connected(identity: Self.leo, glucose: true, other: true)
        rig.http.change { $0.value = 200 }
        #expect(await source.connect(region: .ous, name: "leo_example", password: Self.password) == other)
        // Cancel: Ana is still the one read
        var s = await Self.now(source)
        #expect(s.pending == .glucose && s.name == "leo_example" && s.held == Self.ana && s.treatments.count == 1)
        #expect(s.readings.allSatisfy { $0.mgdl == 120 } && !rig.secret.contains("leo_example"))
        await source.drop()
        s = await Self.now(source)
        #expect(s.pending == nil && s.name == "ana_example" && s.account == Self.ana)
        // somebody else: Ana's stay, apart
        #expect(await source.connect(region: .ous, name: "leo_example", password: Self.password) == other)
        await source.adopt(same: false)
        // Ana's alerts end here: Leo is monitored once his account is the one used
        #expect(await Self.now(source).monitoring == false)
        await source.set(DexcomShareConfig(account: Self.leo))
        #expect(await Self.now(source).monitoring)
        s = await Self.now(source)
        #expect(s.held == Self.leo && s.treatments.isEmpty && s.readings.allSatisfy { $0.mgdl == 200 })
        let kept = KeptHistory.notShown(with: KeptHistory.id(.dexcomShare, Self.leo), in: rig.kept)
        #expect(kept.map(\.kind) == [.dexcomShare] && kept.map(\.name) == ["ana_example"])
        #expect(await KeptHistory.treatments(kept[0], in: rig.kept).count == 1)
        #expect(await KeptHistory.readings(kept[0].id, in: rig.kept).count == 12)
        // Ana again, as the same person's: Leo's readings go on, and Ana's kept ones come back into them
        rig.http.change { $0.value = 120 }
        #expect(
            await source.connect(region: .ous, name: "ana_example", password: Self.password)
                == .connected(identity: Self.ana, glucose: true, other: true))
        await source.adopt(same: true)
        await source.set(DexcomShareConfig(account: Self.ana))
        s = await Self.now(source)
        #expect(s.treatments.count == 1)
        #expect(KeptHistory.notShown(with: KeptHistory.id(.dexcomShare, Self.ana), in: rig.kept).isEmpty)
        #expect(Set(s.readings.map(\.mgdl)).isSuperset(of: [200]))
        await source.set(nil)
    }

    @Test func signingOutForgetsTheAccountAndKeepsTheReadings() async {
        let rig = Rig(clock)
        let source = await Self.reading(rig)
        await source.signOut()
        var s = await Self.now(source)
        #expect(rig.secret.isEmpty && s.name.isEmpty && !s.running && s.held == Self.ana)
        #expect(await source.readings(since: .distantPast).count == 12)
        // signed out behind another source: nothing of it stays unreachable
        #expect(
            await source.connect(region: .ous, name: "ana_example", password: Self.password)
                == .connected(identity: Self.ana, glucose: true, other: false))
        await source.signOut()
        s = await Self.now(source)
        #expect(s.held.isEmpty && KeptHistory.list(in: rig.kept).map(\.kind) == [.dexcomShare])
    }

    /// #426: whom it held couldn't be read when Sukrara started, and was signed out later: they don't come back.
    @Test func signedOutAfterItCouldntBeReadStaysSignedOut() async throws {
        let rig = Rig(clock)
        await Self.reading(rig).set(nil)
        let file = rig.dir.appending(path: "reads.json").path
        try FileManager.default.setAttributes([.posixPermissions: 0], ofItemAtPath: file)
        let source = rig.source()
        #expect(await Self.now(source).held.isEmpty)
        try FileManager.default.setAttributes([.posixPermissions: 0o644], ofItemAtPath: file)
        clock.advance(by: 60)
        await source.signOut()
        #expect(await Self.now(rig.source()).held.isEmpty)
    }

    /// A phone's and a watch's uploads of one reading are seconds apart, also over two answers: one reading.
    @Test func aReadingUploadedTwiceIsOne() async {
        let rig = Rig(clock)
        let source = await Self.reading(rig)
        // the same readings, stamped 20 s later
        clock.advance(by: 20)
        await source.retry()
        await Self.until { rig.waits.asked.count == 2 }
        #expect(await source.readings(since: .distantPast).count == 12)
        await source.set(nil)
    }
}
