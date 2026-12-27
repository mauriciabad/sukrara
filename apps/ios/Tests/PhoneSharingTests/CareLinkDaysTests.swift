// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later

#if canImport(SukraraKotlin)
    import Foundation
    import SukraraCore
    import SukraraShare
    import SukraraTesting
    import Synchronization
    import Testing

    @testable import PhoneModel

    /// CareLink's last 90 days by themselves, over a made-up CareLink that answers as contracts/history/carelink-reports.json has it: the
    /// source's own session, Android's fill, this iPhone's shelf. No account was ever used.
    @Suite(.timeLimit(.minutes(5))) final class CareLinkDaysTests {
        private let folder = FileManager.default.temporaryDirectory.appending(path: "days-\(UUID().uuidString)")
        deinit { try? FileManager.default.removeItem(at: folder) }

        private struct Fixture: Decodable {
            struct Import: Decodable {
                struct Expect: Decodable {
                    var windowsAsked: [[String]]
                    var readings: Int
                    var entries: Int
                }
                /// nil: one that ends otherwise.
                var expect: Expect?

                enum CodingKeys: CodingKey { case expect }

                init(from decoder: any Decoder) throws {
                    expect = try? decoder.container(keyedBy: CodingKeys.self).decode(Expect.self, forKey: .expect)
                }
            }
            var imports: [Import]
            var csv: [String: String]
        }

        private static let fixture = Result {
            try JSONDecoder().decode(
                Fixture.self, from: Data(contentsOf: Contracts.url("history/carelink-reports.json")))
        }

        /// A CareLink: what it was asked, and what it answers instead of the usual.
        private nonisolated final class MadeUp: Sendable {
            struct State {
                var access = "access-1"
                var refresh = "refresh-1"
                var renewals = 0
                /// The windows whose report was ordered, `2026-11-30..2026-12-13`.
                var ordered: [String] = []
                var fetched: [String] = []
                var tokens: Set<String> = []
                var agents: Set<String> = []
                var live = 0
                /// Every question for a report.
                var asks = 0
                /// When a report was ordered, as it is said to CareLink.
                var ordering: Set<String> = []
            }
            let state = Mutex(State())
            let csv: [String: String]
            /// Before the usual answer: its path, the window, how many were ordered.
            let instead = Mutex<@Sendable (String, String, Int) -> FakeCareLinkHTTP.Answer?>({ _, _, _ in nil })

            init(_ csv: [String: String]) { self.csv = csv }

            /// The contract's for these days, also when they begin or end a day beside its own.
            private func report(_ window: String) -> String {
                func end(_ of: String) -> Date { CareLinkDaysTests.day(String(of.suffix(10))) }
                let near = csv.keys.filter { $0.count > 10 && !$0.hasPrefix("2026-11-23") }
                    .first { abs(end($0).timeIntervalSince(end(window))) < 2 * 86_400 }
                return near.flatMap { csv[$0] } ?? csv["empty"] ?? ""
            }

            func answer(_ r: FakeCareLinkHTTP.Request) -> FakeCareLinkHTTP.Answer? {
                #expect(r.url.scheme == "https" && r.url.host()?.hasSuffix(".minimed.eu") == true)
                if r.path == "/oauth/token" {
                    return state.withLock {
                        // a refresh token that comes twice ends the session
                        guard r.form["refresh_token"] == $0.refresh else {
                            return FakeCareLinkHTTP.json(["error": "invalid_grant"], status: 403)
                        }
                        $0.renewals += 1
                        ($0.access, $0.refresh) = ("access-\($0.renewals + 1)", "refresh-\($0.renewals + 1)")
                        return FakeCareLinkHTTP.json([
                            "access_token": $0.access, "refresh_token": $0.refresh, "expires_in": 10800,
                        ])
                    }
                }
                let token = r.headers["Authorization"] ?? ""
                let window = r.url.query()?.split(separator: "&").first { $0.hasPrefix("uuid=") }?.dropFirst(5)
                let body = (try? JSONSerialization.jsonObject(with: r.body ?? Data())) as? [String: Any]
                let of =
                    window.map(String.init) ?? body.map { "\($0["startDate"] ?? "")..\($0["endDate"] ?? "")" } ?? ""
                let (isKnown, count) = state.withLock {
                    if r.path.hasPrefix("/patient/") {
                        $0.tokens.insert(token)
                        $0.asks += 1
                        $0.agents.insert(r.headers["User-Agent"] ?? "")
                    }
                    return (token == "Bearer \($0.access)", $0.ordered.count)
                }
                let other = instead.withLock { $0 }
                if let other = other(r.path, of, count) { return other }
                guard isKnown else { return (401, Data(), [:]) }
                switch r.path {
                case "/connect/carepartner/v13/display/message":
                    state.withLock { $0.live += 1 }
                    return FakeCareLinkHTTP.json(["metadata": [:], "patientData": ["sgs": [], "markers": []]])
                case "/patient/users/me": return FakeCareLinkHTTP.json(["id": "SYNTHETIC-patient-1", "accountId": 99])
                case "/patient/reports/snapshotTimelinesRange":
                    return FakeCareLinkHTTP.json([
                        "start": "2025-06-01T00:00:00.000Z", "end": "2026-12-13T23:59:59.000Z",
                    ])
                case "/patient/reports/generateReport":
                    #expect(body?["patientId"] as? String == "SYNTHETIC-patient-1")
                    state.withLock {
                        $0.ordered.append(of)
                        $0.ordering.insert(body?["clientTime"] as? String ?? "")
                    }
                    return FakeCareLinkHTTP.json(["uuid": of])
                case "/patient/reports/reportStatus": return FakeCareLinkHTTP.json(["status": "READY"])
                case "/patient/reports/reportCsv":
                    state.withLock { $0.fetched.append(of) }
                    return (200, Data(report(of).utf8), ["Content-Type": "application/csv"])
                default: return (404, Data(), [:])
                }
            }
        }

        /// The source, the shelf and the fill, as the app has them.
        private final class Rig {
            let source: CareLinkSource
            let shelf: ImportShelf
            let desk: CareLinkFillDesk
            let secrets: InMemorySecretStore
            let account: String
            /// Whether the glucose that shows is one's own.
            let owns: Flag
            private var hearing: Task<Void, Never>?

            nonisolated final class Flag: Sendable { let on = Mutex(true) }

            init(
                _ http: MadeUp, _ folder: URL, _ clock: FakeClock, login: String = "alex", role: String = "patient"
            ) throws {
                secrets = InMemorySecretStore()
                let item: [String: Any] = [
                    "country": "ES", "username": login, "role": role, "access": "access-1", "refresh": "refresh-1",
                    "expiresAt": Int(clock.now.timeIntervalSince1970) + 10 * 86_400, "signedOut": false,
                    "region": [
                        "region": "EU", "careLink": "https://carelink.minimed.eu/api/carepartner/v2",
                        "cumulus": "https://clcloud.minimed.eu/connect/carepartner/v13",
                        "sso": "https://clcloud.minimed.eu/connect/carepartner/v13/sso/a.json",
                    ],
                    "signIn": [
                        "authorize": "https://carelink-login.minimed.eu/authorize",
                        "token": "https://carelink-login.minimed.eu/oauth/token", "clientId": "SYNTHETIC-client",
                        "scope": "openid", "audience": "a", "redirect": "com.medtronic.carepartner:/sso",
                    ],
                ]
                try secrets.write(
                    JSONSerialization.data(withJSONObject: item), account: MacSettings.careLinkSecretAccount)
                source = CareLinkSource(
                    http: FakeCareLinkHTTP { http.answer($0) }, directory: folder.appending(path: login),
                    kept: folder.appending(path: "kept-\(login)"), secrets: secrets, clock: clock,
                    // a round only when a test asks for one
                    sleep: { _ in try await Task.sleep(for: .seconds(3600)) })
                shelf = ImportShelf(folder: folder.appending(path: "imports"), clock: clock)
                account = CareLinkState.whose(account: login, patient: nil)
                let (owns, live) = (Flag(), folder.appending(path: "live"))
                self.owns = owns
                let place = FillPlace(source, shelf, file: folder.appending(path: "days.json")) {
                    guard owns.on.withLock({ $0 }) else { return nil }
                    return .init(
                        readings: ReadingsFileStore(directory: live, clock: clock), entries: [], reader: "carelink")
                }
                let engine = KotlinHistory(
                    .none, version: "9", clock: clock, pauseMs: 0, zone: { "Europe/Rome" }, account: { nil },
                    log: { _ in })
                desk = CareLinkFillDesk(engine, place, isOwn: { true }, changed: {})
            }

            func begin(_ patient: String = "") async {
                hearing = Task { [source, weak desk] in
                    for await said in await source.snapshots() { desk?.hears(said) }
                }
                await source.set(CareLinkConfig(patient: patient))
            }

            func end() async {
                await source.set(nil)
                hearing?.cancel()
            }

            /// Another look at CareLink, and time for what it may begin.
            func looks(again clock: FakeClock, after seconds: TimeInterval) async throws {
                clock.advance(by: seconds)
                await source.retry(byPerson: false)
                try await Task.sleep(for: .milliseconds(400))
            }

            func until(_ what: (CareLinkFillDesk) -> Bool) async -> Bool {
                for _ in 0..<400 {
                    if what(desk) { return true }
                    try? await Task.sleep(for: .milliseconds(25))
                }
                return false
            }

            /// It ran, and nothing is left of it to do.
            func isThrough() async -> Bool {
                await until { $0.state.stage == .fills && $0.state.days == 0 && $0.said > 2 }
            }

            func has(_ what: [Int], _ at: SourceLocation = #_sourceLocation) async {
                let came = await came()
                #expect(came == what, sourceLocation: at)
            }

            /// What came: readings and entries.
            func came() async -> [Int] {
                let all = await shelf.readings(from: .distantPast, to: .distantFuture)
                #expect(Set(all.map(\.t)).count == all.count)
                return [all.count, await shelf.entries().count]
            }
        }

        /// The day after the contract's: the last 24 hours are the source's own, so the days asked for by themselves end the day before.
        private static let noon = Date(timeIntervalSince1970: 1_797_249_600)

        private func begun(_ clock: FakeClock) throws -> (MadeUp, Rig, Fixture.Import.Expect) {
            let fixture = try Self.fixture.get()
            let http = MadeUp(fixture.csv)
            var expect = try #require(fixture.imports[0].expect)
            // the oldest of the contract's days is half over 90 days ago: its morning's reading, bolus and meal
            (expect.readings, expect.entries) = (expect.readings - 1, expect.entries - 2)
            return try (http, Rig(http, folder, clock), expect)
        }

        private static func windows(_ expect: Fixture.Import.Expect) -> [String] {
            expect.windowsAsked.map { $0.joined(separator: "..") }.dropLast() + ["2026-09-16..2026-09-26"]
        }

        /// The person stops it while the fourth report is ordered.
        private static func stops(_ http: MadeUp, _ desk: CareLinkFillDesk) {
            http.instead.withLock {
                $0 = { path, _, count in
                    guard path.hasSuffix("generateReport"), count == 3 else { return nil }
                    Task { @MainActor in desk.stop() }
                    Thread.sleep(forTimeInterval: 0.3)
                    return nil
                }
            }
        }

        private nonisolated final class Step: Sendable {
            let at = Mutex(0)
            func goes(from: Int, to: Int) -> Bool {
                at.withLock {
                    guard $0 == from else { return false }
                    $0 = to
                    return true
                }
            }
        }

        private nonisolated static func waits(_ until: () -> Bool) {
            for _ in 0..<300 where !until() { Thread.sleep(forTimeInterval: 0.01) }
        }

        private static func asUsual(_ http: MadeUp) { http.instead.withLock { $0 = { _, _, _ in nil } } }

        @Test func the90DaysComeOnceByThemselves() async throws {
            let clock = FakeClock(Self.noon)
            let (http, rig, expect) = try begun(clock)
            await rig.begin()
            #expect(await rig.isThrough())
            #expect(http.state.withLock { $0.fetched } == Self.windows(expect))
            await rig.has([expect.readings, expect.entries])
            // the source's own readings, which the alerts and whoever is told read, have none of it
            #expect(await rig.source.readings(since: .distantPast).isEmpty)
            // with the source's token, and as Android asks
            #expect(http.state.withLock { $0.tokens } == ["Bearer access-1"])
            #expect(http.state.withLock { $0.agents }.allSatisfy { $0.hasPrefix("Mozilla/5.0 (Linux; Android") })
            #expect(http.state.withLock { $0.ordering } == ["2026-12-14T13:00+01:00"])
            #expect(http.state.withLock { $0.renewals } == 0)
            // one import, which says that it came by itself
            let kept = await rig.shelf.kept()
            #expect(kept.map(\.byItself) == [KeptHistory.id(.miniMed, rig.account)])
            #expect(kept.first?.readings == expect.readings && kept.first?.entries == expect.entries)
            #expect(kept.first?.hasPump == true)

            for _ in 0..<3 { try await rig.looks(again: clock, after: 3_600) }
            #expect(http.state.withLock { $0.live } == 4)
            // only today, which isn't over, may be looked at again
            #expect(http.state.withLock { $0.fetched.dropFirst(7).allSatisfy { $0 > "2026-12-1" } })
            await rig.has([expect.readings, expect.entries])
            await rig.end()
        }

        @Test func stoppedInTheMiddleItGoesOnWhenAsked() async throws {
            let clock = FakeClock(Self.noon)
            let (http, rig, expect) = try begun(clock)
            Self.stops(http, rig.desk)
            await rig.begin()
            #expect(await rig.until { $0.state.stage == .stopped })
            let part = await rig.came()
            #expect(part[0] > 0 && part[0] < expect.readings)
            #expect(rig.desk.state.daysDone > 0 && rig.desk.state.days == 89)
            Self.asUsual(http)
            // it sticks: another day, and another start of the app
            try await rig.looks(again: clock, after: 86_400)
            await rig.has(part)
            let done = http.state.withLock { $0.fetched }
            await rig.end()

            let next = try Rig(http, folder, clock)
            await next.begin()
            try await Task.sleep(for: .milliseconds(400))
            #expect(next.desk.state.stage == .stopped)
            #expect(http.state.withLock { $0.fetched } == done)
            next.desk.bringBack()
            #expect(await next.isThrough())
            // the windows that were done aren't asked again
            #expect(http.state.withLock { $0.fetched } == Self.windows(expect))
            // a day later the oldest evening is over 90 days ago too
            await next.has([expect.readings - 1, expect.entries])
            await next.end()
        }

        @Test func daysThatFailWaitAndThenGoOnByThemselves() async throws {
            let clock = FakeClock(Self.noon)
            let (http, rig, expect) = try begun(clock)
            http.instead.withLock {
                $0 = { path, of, _ in
                    path.hasPrefix("/patient/") && of == "2026-10-22..2026-11-04" ? (500, Data(), [:]) : nil
                }
            }
            await rig.begin()
            #expect(await rig.until { $0.state.stage == .retrying && $0.state.why != nil })
            #expect(rig.desk.state.why == .unavailable(.careLink))
            #expect(rig.desk.state.nextTry == Self.noon.addingTimeInterval(3_600))
            let part = await rig.came()
            #expect(part[0] > 0 && part[0] < expect.readings)
            let asked = http.state.withLock { $0.ordered.count }
            // not before its time, and the glucose of now doesn't wait for it
            try await rig.looks(again: clock, after: 1_800)
            #expect(http.state.withLock { $0.ordered.count } == asked)
            #expect(http.state.withLock { $0.live } == 2)
            Self.asUsual(http)
            try await rig.looks(again: clock, after: 1_900)
            #expect(await rig.isThrough())
            #expect(http.state.withLock { $0.fetched } == Self.windows(expect))
            await rig.has([expect.readings, expect.entries])
            await rig.end()
        }

        @Test func stoppedWhileItWaitsForItsNextTryItStaysStopped() async throws {
            let clock = FakeClock(Self.noon)
            let (http, rig, _) = try begun(clock)
            http.instead.withLock { $0 = { path, _, _ in path.hasPrefix("/patient/") ? (500, Data(), [:]) : nil } }
            await rig.begin()
            #expect(await rig.until { $0.state.stage == .retrying && $0.state.why != nil })
            Self.asUsual(http)
            rig.desk.stop()
            #expect(await rig.until { $0.state.stage == .stopped })
            let asks = http.state.withLock { $0.asks }
            try await rig.looks(again: clock, after: 86_400)
            #expect(http.state.withLock { $0.asks } == asks)
            #expect(rig.desk.state.stage == .stopped)
            await rig.end()
        }

        /// Whoever hears first that the token is over has it renewed, and the other one goes on with the new one.
        @Test(arguments: [true, false]) func anExpiredTokenIsRenewedOnceByTheSource(reportIsFirst: Bool) async throws {
            let clock = FakeClock(Self.noon)
            let (http, rig, expect) = try begun(clock)
            let source = rig.source
            // 0: as usual · 1: the token is over, the third report was asked · 2: so was the glucose of now, with the same one
            let step = Step()
            let isRenewed: @Sendable () -> Void = { [http] in
                Self.waits { http.state.withLock { $0.renewals } > 0 }
                // and stored
                Thread.sleep(forTimeInterval: 0.2)
            }
            http.instead.withLock {
                $0 = { [http] path, _, count in
                    if path.hasSuffix("display/message"), step.goes(from: 1, to: 2) {
                        if reportIsFirst { isRenewed() }
                        return (401, Data(), [:])
                    }
                    guard path.hasSuffix("generateReport"), count == 2, step.goes(from: 0, to: 1) else { return nil }
                    http.state.withLock { $0.access = "over" }
                    Task { await source.retry(byPerson: false) }
                    Self.waits { step.at.withLock { $0 } == 2 }
                    if !reportIsFirst { isRenewed() }
                    return (401, Data(), [:])
                }
            }
            await rig.begin()
            #expect(await rig.isThrough())
            #expect(http.state.withLock { $0.renewals } == 1)
            #expect(http.state.withLock { $0.tokens } == ["Bearer access-1", "Bearer access-2"])
            await rig.has([expect.readings, expect.entries])
            // the source lives on with the new one, which the Keychain has
            try await Task.sleep(for: .milliseconds(400))
            let live = http.state.withLock { $0.live }
            try await rig.looks(again: clock, after: 300)
            #expect(http.state.withLock { $0.live } == live + 1)
            #expect(http.state.withLock { $0.renewals } == 1)
            let item = rig.secrets.read(account: MacSettings.careLinkSecretAccount).map {
                String(decoding: $0, as: UTF8.self)
            }
            #expect(item?.contains("refresh-2") == true && item?.contains("\"signedOut\":false") == true)
            await rig.end()
        }

        @Test func reportsThatAreRefusedLeaveTheSourceAlone() async throws {
            let clock = FakeClock(Self.noon)
            let (http, rig, _) = try begun(clock)
            http.instead.withLock {
                $0 = { path, _, _ in path.hasPrefix("/patient/reports/g") ? (401, Data(), [:]) : nil }
            }
            await rig.begin()
            #expect(await rig.until { $0.state.stage == .refused })
            #expect(http.state.withLock { $0.renewals } == 1)
            let asks = http.state.withLock { $0.asks }
            // signed in as before, and not asked again: not in an hour, nor the next day, when the token is renewed as ever
            try await rig.looks(again: clock, after: 3_600)
            #expect(http.state.withLock { $0.live } == 2 && rig.desk.access == .open)
            #expect(http.state.withLock { $0.renewals } == 1)
            try await rig.looks(again: clock, after: 86_400)
            #expect(http.state.withLock { $0.live } == 3 && rig.desk.access == .open)
            #expect(http.state.withLock { $0.renewals } == 2)
            #expect(http.state.withLock { $0.asks } == asks)
            await rig.end()
        }

        @Test func anotherSourceInTheMiddleKeepsNothingMore() async throws {
            let clock = FakeClock(Self.noon)
            let (http, rig, expect) = try begun(clock)
            let source = rig.source
            http.instead.withLock {
                $0 = { path, of, _ in
                    guard path.hasSuffix("reportCsv"), of == "2026-11-04..2026-11-17" else { return nil }
                    // the person chooses another source while this report is on its way
                    let done = DispatchSemaphore(value: 0)
                    Task.detached {
                        await source.set(nil)
                        done.signal()
                    }
                    done.wait()
                    return nil
                }
            }
            await rig.begin()
            #expect(await rig.until { $0.access == .none && http.state.withLock { $0.fetched.count } == 3 })
            try await Task.sleep(for: .milliseconds(500))
            #expect(http.state.withLock { $0.fetched } == Array(Self.windows(expect).prefix(3)))
            #expect(rig.desk.state.stage != .running)
            // that report's days aren't kept
            #expect(await rig.shelf.readings(from: .distantPast, to: Self.day("2026-11-17")).isEmpty)
            #expect(await rig.came()[0] > 0)
            await rig.end()
        }

        @Test func anotherAccountBeginsAnew() async throws {
            let clock = FakeClock(Self.noon)
            let (http, rig, expect) = try begun(clock)
            Self.stops(http, rig.desk)
            await rig.begin()
            #expect(await rig.until { $0.state.stage == .stopped })
            await rig.end()
            Self.asUsual(http)
            http.state.withLock { ($0.ordered, $0.fetched) = ([], []) }
            // neither the other one's stop nor the days it had count for this one
            let other = try Rig(http, folder, clock, login: "sam")
            await other.begin()
            #expect(await other.isThrough())
            #expect(http.state.withLock { $0.fetched } == Self.windows(expect))
            #expect(await Set(other.shelf.kept().map(\.byItself)).count == 2)
            await other.end()
        }

        @Test func aCarePartnersAccountIsNotAsked() async throws {
            let clock = FakeClock(Self.noon)
            let http = MadeUp([:])
            let rig = try Rig(http, folder, clock, role: "carepartner")
            await rig.begin("sam")
            #expect(await rig.until { $0.access == .carePartner })
            rig.desk.bringBack()
            try await Task.sleep(for: .milliseconds(300))
            #expect(http.state.withLock { $0.tokens }.isEmpty)
            await rig.end()
        }

        @Test func somebodyElsesGlucoseTakesNothing() async throws {
            let clock = FakeClock(Self.noon)
            let (http, rig, _) = try begun(clock)
            rig.owns.on.withLock { $0 = false }
            await rig.begin()
            #expect(await rig.until { $0.state.stage == .retrying }, "\(rig.desk.state)")
            await rig.has([0, 0])
            // as with no room on the iPhone: not every half hour
            #expect(rig.desk.state.why == .notStored)
            let asks = http.state.withLock { $0.asks }
            try await rig.looks(again: clock, after: 3_000)
            #expect(http.state.withLock { $0.asks } == asks)
            await rig.end()
        }

        @Test func deletedItDoesNotComeAgainByItself() async throws {
            let clock = FakeClock(Self.noon)
            let (http, rig, _) = try begun(clock)
            await rig.begin()
            #expect(await rig.isThrough())
            await rig.desk.removed()
            for one in await rig.shelf.kept() { _ = await rig.shelf.remove(one.id) }
            try await rig.looks(again: clock, after: 86_400)
            await rig.has([0, 0])
            #expect(rig.desk.state.stage == .stopped)
            #expect(CareLinkDaysWords.ask(rig.desk.state) != nil)
            http.state.withLock { $0.fetched = [] }
            rig.desk.bringBack()
            #expect(await rig.until { _ in http.state.withLock { $0.fetched.count } >= 7 })
            #expect(await rig.isThrough())
            #expect(await rig.came()[0] > 0)
            await rig.end()
        }

        fileprivate nonisolated static func day(_ iso: String) -> Date {
            (try? Date(iso + "T00:00:00Z", strategy: .iso8601)) ?? .distantPast
        }
    }
#endif
