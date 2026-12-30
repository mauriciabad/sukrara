// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraShare
import SukraraTesting
import Synchronization
import Testing

/// The MiniMed source's CareLink channel over a fake CareLink (no network, no real account): the sign-in through
/// Medtronic's page (PKCE, the redirect), the tokens (rotation written before use, reuse = signed out), whose glucose,
/// display/message anchored, the pump's manual boluses and meals, its health.
@Suite(.endsInTime) struct CareLinkSourceTests {
    let clock = FakeClock()
    static let tz = 3600

    /// CareLink: discovery, the SSO config, the token endpoint, users/me, links/patients and display/message.
    final class Server: Sendable {
        let now: @Sendable () -> Date
        let role = Mutex("PATIENT_OUS")
        let patients = Mutex<[(String, String)]>([])
        /// Refresh tokens issued, in order; an old one presented again revokes them all.
        let issued = Mutex<[String]>([])
        let revoked = Mutex(false)
        let refreshes = Mutex(0)
        /// 401 for the next data calls (the access token stopped working early).
        let refuseData = Mutex(0)
        /// display/message's status override, and whether MiniMed Mobile can upload.
        let displayStatus = Mutex<(Int, String)?>(nil)
        let offline = Mutex(false)
        /// What the Keychain held when display/message was asked (the rotated token written before use).
        let keychainAtDisplay = Mutex<[String]>([])
        let keychain: @Sendable () -> String

        init(now: @escaping @Sendable () -> Date, keychain: @escaping @Sendable () -> String) {
            self.now = now
            self.keychain = keychain
        }

        static func stamp(_ t: Int) -> String {
            let f = DateFormatter()
            f.locale = Locale(identifier: "en_US_POSIX")
            f.timeZone = TimeZone(identifier: "UTC")
            f.dateFormat = "yyyy-MM-dd'T'HH:mm:ss"
            return f.string(from: Date(timeIntervalSince1970: TimeInterval(t)))
        }

        /// The newest reading's time on the pump's grid (UTC): 85 s or more ago.
        var newest: Int {
            let n = Int(now().timeIntervalSince1970) - 85
            return n - n % 300
        }

        func payload(patient: String?) -> [String: Any] {
            let newest = self.newest
            let base = patient == "wearer_e" ? 150 : 100
            let blank = offline.withLock { $0 }
            var sgs: [[String: Any]] = (0..<12).map { i in
                let t = newest - (11 - i) * 300
                return ["sg": base + i, "timestamp": Self.stamp(t + tz), "sensorState": "NO_ERROR_MESSAGE"]
            }
            if blank { sgs[11]["sg"] = 0 }
            let upload = blank ? newest - 300 + 84 : newest + 84
            let lastSG: [String: Any] = blank ? ["sg": 0] : ["sg": base + 11, "timestamp": Self.stamp(newest + tz)]
            // display/message v13's markers: values under data.dataValues, most of them numeric strings
            func marker(_ type: String, _ t: Int, _ values: [String: Any]) -> [String: Any] {
                ["type": type, "timestamp": Self.stamp(t + tz), "data": ["dataValues": values, "resourceValues": [:]]]
            }
            let bolus = marker(
                "INSULIN", newest - 3000,
                ["activationType": "RECOMMENDED", "programmedFastAmount": "4.0", "deliveredFastAmount": "4.0"])
            let auto = marker(
                "INSULIN", newest - 2400,
                ["activationType": "AUTOCORRECTION", "programmedFastAmount": "0.5", "deliveredFastAmount": "0.5"])
            let meal = marker("MEAL", newest - 3000, ["amount": 40.0])
            let basal = marker("AUTO_BASAL_DELIVERY", newest - 1800, ["bolusAmount": "0.1"])
            var pd: [String: Any] = [:]
            pd["lastConduitDateTime"] = Self.stamp(upload + tz) + ".000"
            pd["lastConduitUpdateServerDateTime"] = upload * 1000 + 412
            pd["sgs"] = sgs
            pd["lastSG"] = lastSG
            pd["lastSGTrend"] = "UP"
            pd["sensorState"] = blank ? "UNKNOWN" : "NO_ERROR_MESSAGE"
            pd["sensorDurationMinutes"] = 6000
            pd["activeInsulin"] = ["amount": 1.2]
            pd["markers"] = [bolus, meal, auto, basal]
            return ["metadata": ["kind": "SYNTHETIC"], "patientData": pd]
        }

        func answer(_ r: FakeCareLinkHTTP.Request) -> FakeCareLinkHTTP.Answer? {
            let host = r.url.host() ?? ""
            guard r.url.scheme == "https", host.hasSuffix(".minimed.eu") else { return nil }
            switch r.path {
            case "/connect/carepartner/v13/discover/android/3.6":
                return FakeCareLinkHTTP.json([
                    "supportedCountries": [["ES": ["region": "EU"]], ["US": ["region": "US"]]],
                    "CP": [
                        [
                            "region": "EU", "baseUrlCareLink": "https://carelink.minimed.eu/api/carepartner/v2",
                            "baseUrlCumulus": "https://clcloud.minimed.eu/connect/carepartner/v13",
                            "Auth0SSOConfiguration": "https://clcloud.minimed.eu/connect/carepartner/v13/sso/a.json",
                            "UseSSOConfiguration": "Auth0SSOConfiguration",
                        ]
                    ],
                ])
            case "/connect/carepartner/v13/sso/a.json":
                return FakeCareLinkHTTP.json([
                    "server": ["hostname": "carelink-login.minimed.eu", "prefix": ""],
                    "client": [
                        "client_id": "SYNTHETIC-client", "scope": "profile openid offline_access",
                        "audience": "carepartner.patient.ous", "redirect_uri": "com.medtronic.carepartner:/sso",
                    ],
                    "system_endpoints": [
                        "authorization_endpoint_path": "/authorize", "token_endpoint_path": "/oauth/token",
                        "token_revocation_endpoint_path": "/oauth/revoke",
                    ],
                ])
            case "/oauth/token":
                let f = r.form
                if f["grant_type"] == "authorization_code" {
                    guard f["code"] == "code-1", f["code_verifier"] != nil else {
                        return FakeCareLinkHTTP.json(["error": "invalid_grant"], status: 403)
                    }
                    issued.withLock { $0 = ["refresh-1"] }
                    revoked.withLock { $0 = false }
                    return FakeCareLinkHTTP.json([
                        "access_token": "access-1", "refresh_token": "refresh-1", "expires_in": 10800,
                    ])
                }
                refreshes.withLock { $0 += 1 }
                let list = issued.withLock { $0 }
                guard !revoked.withLock({ $0 }), f["refresh_token"] == list.last else {
                    revoked.withLock { $0 = true }
                    return FakeCareLinkHTTP.json(
                        ["error": "invalid_grant", "error_description": "Unknown or invalid refresh token."],
                        status: 403)
                }
                let n = list.count + 1
                issued.withLock { $0.append("refresh-\(n)") }
                return FakeCareLinkHTTP.json([
                    "access_token": "access-\(n)", "refresh_token": "refresh-\(n)", "expires_in": 10800,
                ])
            case "/oauth/revoke":
                revoked.withLock { $0 = true }
                return (200, Data(), [:])
            default: break
            }
            let access = issued.withLock { $0 }.last.map { "Bearer access-\($0.dropFirst("refresh-".count))" }
            guard !revoked.withLock({ $0 }), r.headers["Authorization"] == access else { return (401, Data(), [:]) }
            if refuseData.withLock({ n in
                defer { n = max(0, n - 1) }
                return n > 0
            }) {
                return (401, Data(), [:])
            }
            switch r.path {
            case "/api/carepartner/v2/users/me":
                let role = role.withLock { $0 }
                return FakeCareLinkHTTP.json([
                    "role": role, "username": role.contains("PARTNER") ? "partner_c" : "wearer_a", "country": "ES",
                ])
            case "/api/carepartner/v2/links/patients":
                return FakeCareLinkHTTP.json(
                    patients.withLock { $0 }.map {
                        ["username": $0.0, "firstName": $0.1, "lastName": "Example", "status": "ACTIVE"]
                    })
            case "/connect/carepartner/v13/display/message":
                keychainAtDisplay.withLock { $0.append(keychain()) }
                if let (code, body) = displayStatus.withLock({ $0 }) {
                    return (code, Data(body.utf8), [:])
                }
                return FakeCareLinkHTTP.json(payload(patient: r.json["patientId"]))
            default: return (404, Data(), [:])
            }
        }
    }

    final class Waits: Sendable {
        let list = Mutex<[Double]>([])
    }

    struct Rig {
        let source: CareLinkSource
        let http: FakeCareLinkHTTP
        let server: Server
        let secrets: InMemorySecretStore
        let waits: Waits
        let dir: URL
        var kept: URL { dir.appending(path: "kept") }
    }

    func rig(offline: Bool = false) -> Rig {
        let secrets = InMemorySecretStore()
        let clock = self.clock
        let server = Server(now: { clock.now }) {
            String(data: secrets.read(account: MacSettings.careLinkSecretAccount) ?? Data(), encoding: .utf8) ?? ""
        }
        let http = FakeCareLinkHTTP(unanswered: offline ? URLError(.notConnectedToInternet) : URLError(.timedOut)) {
            offline ? nil : server.answer($0)
        }
        let dir = FileManager.default.temporaryDirectory.appending(path: "carelink-test-\(UUID().uuidString)")
        let waits = Waits()
        let source = CareLinkSource(
            http: http, directory: dir, kept: dir.appending(path: "kept"), secrets: secrets, clock: clock,
            sleep: { s in
                waits.list.withLock { $0.append(s) }
                try await Task.sleep(for: .seconds(3600))
            })
        return Rig(source: source, http: http, server: server, secrets: secrets, waits: waits, dir: dir)
    }

    func wait(_ source: CareLinkSource, _ ok: @escaping @Sendable (CareLinkSnapshot) -> Bool) async
        -> CareLinkSnapshot?
    {
        await withTaskGroup(of: CareLinkSnapshot?.self) { group in
            group.addTask {
                for await s in await source.snapshots() where ok(s) { return s }
                return nil
            }
            group.addTask {
                try? await Task.sleep(for: .seconds(5))
                return nil
            }
            let first = await group.next() ?? nil
            group.cancelAll()
            return first
        }
    }

    /// Whether `ok` holds within 5 s.
    func eventually(_ ok: () -> Bool) async -> Bool {
        for _ in 0..<500 {
            if ok() { return true }
            try? await Task.sleep(for: .milliseconds(10))
        }
        return ok()
    }

    /// The sign-in page's URL and the callback Medtronic's page would redirect to.
    func signIn(_ r: Rig, code: String = "code-1") async throws -> (URL, URL) {
        let begin = await r.source.begin(country: "es")
        guard case .page(let url) = begin else { throw CancellationError() }
        let q = Dictionary(
            uniqueKeysWithValues: (URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems ?? []).map {
                ($0.name, $0.value ?? "")
            })
        let state = q["state"] ?? ""
        return (url, URL(string: "com.medtronic.carepartner:/sso?code=\(code)&state=\(state)")!)
    }

    @Test func signsInThroughMedtronicsPageAndReadsTheWearersGlucose() async throws {
        let r = rig()
        defer { try? FileManager.default.removeItem(at: r.dir) }
        let (page, callback) = try await signIn(r)
        // Medtronic's page: PKCE S256, the public client, the code back in the query
        #expect(page.host() == "carelink-login.minimed.eu" && page.path() == "/authorize")
        let q = URLComponents(url: page, resolvingAgainstBaseURL: false)?.queryItems ?? []
        #expect(q.contains { $0.name == "code_challenge_method" && $0.value == "S256" })
        #expect(q.contains { $0.name == "response_mode" && $0.value == "query" })
        #expect(q.contains { $0.name == "client_id" && $0.value == "SYNTHETIC-client" })
        // nothing is saved before the code is swapped
        #expect(r.secrets.read(account: MacSettings.careLinkSecretAccount) == nil)
        let result = await r.source.finish(callback: callback)
        #expect(result == .connected(username: "wearer_a", role: .patient, patients: [], picked: ""))
        await r.source.set(CareLinkConfig(patient: ""))
        let snap = try #require(await wait(r.source) { $0.monitoring })
        // the pump's times anchored to UTC; the arrow on the newest only
        #expect(snap.readings.count == 12)
        #expect(Int(snap.readings.last?.t.timeIntervalSince1970 ?? 0) == r.server.newest)
        #expect(snap.readings.last?.mgdl == 111 && snap.readings.last?.sensorRate == 1.5)
        #expect(snap.readings.dropLast().allSatisfy { $0.sensorRate == nil })
        #expect(snap.health(at: clock.now) == .live)
        // manual boluses and meals only (D4)
        #expect(snap.fromPump.map(\.kind) == [.carbs, .rapid])
        #expect(snap.fromPump.map(\.amount) == [40, 4])
        // the sensor's end from its time left
        #expect(snap.sensor?.end == r.server.newest + 84 + 6000 * 60)
        #expect(snap.username == "wearer_a" && snap.role == .patient)
        // every call: https on Medtronic's hosts; the tokens only in the Keychain item
        #expect(
            r.http.requests.allSatisfy { $0.url.scheme == "https" && $0.url.host()?.hasSuffix(".minimed.eu") == true })
        let body = try #require(r.http.requests.last { $0.path.hasSuffix("/display/message") })
        #expect(body.json == ["username": "wearer_a", "role": "patient", "appVersion": "3.8.0", "os": "android"])
        let item = String(data: r.secrets.read(account: MacSettings.careLinkSecretAccount) ?? Data(), encoding: .utf8)
        #expect(item?.contains("refresh-1") == true)
        let state = try String(
            contentsOf: KeptHistory.folder(KeptHistory.id(.miniMed, "wearer_a/wearer_a"), in: r.kept)
                .appending(path: "state.json"), encoding: .utf8)
        #expect(!state.contains("refresh-1") && !state.contains("access-1"))
        // the next call waits for the next reading: 5 min after the newest plus the margin, 2 min at least
        let due = max(120, Double(r.server.newest + 300 + 90) - clock.now.timeIntervalSince1970)
        #expect(await eventually { r.waits.list.withLock { $0 }.last == due })
    }

    /// CareLink gives only its last day: after longer with the Mac off, what was logged in between never came.
    @Test func whatTheAnswersSpokeForEndsAtAHole() {
        var log = CareLinkState()
        log.spoke(for: nil, upload: 87_000)
        #expect(log.spokenFor == nil)
        log.spoke(for: 2800...87_000, upload: 87_000)
        log.spoke(for: 3100...87_300, upload: 87_300)
        log.spoke(for: nil, upload: 87_600)
        #expect(log.spokenFor == 2800...87_300)
        // blank, the phone offline: nothing new, and nothing lost
        log.spoke(for: nil, upload: 87_300)
        #expect(log.spokenFor == 2800...87_300)
        // three days later: the first answer is blank too, and what was before must not pass as known till now
        log.spoke(for: nil, upload: 346_500)
        #expect(log.spokenFor == nil)
        log.spoke(for: 262_200...346_800, upload: 346_800)
        #expect(log.spokenFor == 262_200...346_800)
        // a day and two hours: a hole of two hours is one
        log.spoke(for: 355_800...440_400, upload: 440_400)
        #expect(log.spokenFor == 355_800...440_400)
    }

    @Test func closingThePageOrAForgedAnswerSavesNothing() async throws {
        let r = rig()
        defer { try? FileManager.default.removeItem(at: r.dir) }
        _ = try await signIn(r)
        #expect(await r.source.finish(callback: nil) == .cancelled)
        let (_, good) = try await signIn(r)
        let forged = URL(string: good.absoluteString.replacingOccurrences(of: "state=", with: "state=x"))!
        #expect(await r.source.finish(callback: forged) == .refused)
        // the person cancelled on Medtronic's page
        let (_, next) = try await signIn(r)
        let cancel = next.absoluteString.replacingOccurrences(of: "code=code-1", with: "error=access_denied")
        #expect(await r.source.finish(callback: URL(string: cancel)) == .cancelled)
        #expect(r.secrets.read(account: MacSettings.careLinkSecretAccount) == nil)
        #expect(!r.http.requests.contains { $0.path == "/oauth/token" })
    }

    @Test func aRotatedRefreshTokenIsInTheKeychainBeforeItsAccessTokenIsUsed() async throws {
        let r = rig()
        defer { try? FileManager.default.removeItem(at: r.dir) }
        let (_, callback) = try await signIn(r)
        _ = await r.source.finish(callback: callback)
        await r.source.set(CareLinkConfig(patient: ""))
        _ = try #require(await wait(r.source) { $0.monitoring })
        // the access token refused early: one refresh, the rotated token written, then the call again
        r.server.refuseData.withLock { $0 = 1 }
        await r.source.retry()
        _ = try #require(await wait(r.source) { _ in r.server.keychainAtDisplay.withLock { $0.count } >= 2 })
        #expect(r.server.refreshes.withLock { $0 } == 1)
        #expect(r.server.keychainAtDisplay.withLock { $0 }.last?.contains("refresh-2") == true)
        // three hours on: renewed before the call, once
        clock.advance(by: 10800)
        await r.source.retry()
        _ = try #require(await wait(r.source) { _ in r.server.keychainAtDisplay.withLock { $0.count } >= 3 })
        #expect(r.server.refreshes.withLock { $0 } == 2)
        #expect(r.server.keychainAtDisplay.withLock { $0 }.last?.contains("refresh-3") == true)
        let snap = try #require(await wait(r.source) { $0.outcome == .ok })
        #expect(!snap.signInAgain)
    }

    @Test func aRevokedSessionSignsOutAndStopsAsking() async throws {
        let r = rig()
        defer { try? FileManager.default.removeItem(at: r.dir) }
        let (_, callback) = try await signIn(r)
        _ = await r.source.finish(callback: callback)
        await r.source.set(CareLinkConfig(patient: ""))
        _ = try #require(await wait(r.source) { $0.monitoring })
        // another device signed in with the login: every token of this session refused
        r.server.revoked.withLock { $0 = true }
        await r.source.retry()
        let snap = try #require(await wait(r.source) { $0.signInAgain })
        #expect(snap.health(at: clock.now) == .signedOut)
        #expect(snap.username == "wearer_a")
        let calls = r.http.requests.count
        await r.source.retry()
        try await Task.sleep(for: .milliseconds(200))
        // signed out: nothing more is asked (a refresh would only be refused again)
        #expect(r.http.requests.count == calls)
        // signing in again picks up where it was
        let (_, again) = try await signIn(r)
        #expect(
            await r.source.finish(callback: again)
                == .connected(username: "wearer_a", role: .patient, patients: [], picked: ""))
        let back = try #require(await wait(r.source) { !$0.signInAgain && $0.outcome == .ok })
        #expect(back.health(at: clock.now) == .live)
    }

    @Test func theBlankAnswerSaysNothingNewSinceTheLastUpload() async throws {
        let r = rig()
        defer { try? FileManager.default.removeItem(at: r.dir) }
        r.server.offline.withLock { $0 = true }
        let (_, callback) = try await signIn(r)
        _ = await r.source.finish(callback: callback)
        await r.source.set(CareLinkConfig(patient: ""))
        let snap = try #require(await wait(r.source) { $0.monitoring })
        #expect(snap.blank)
        // the blank slot isn't 0 mg/dL; nothing from it for the sensor
        #expect(snap.readings.count == 11 && snap.readings.allSatisfy { $0.mgdl > 0 })
        #expect(Int(snap.quietSince?.timeIntervalSince1970 ?? 0) == r.server.newest - 300 + 84)
        #expect(snap.sensor == nil)
        clock.advance(by: 1200)
        #expect(snap.health(at: clock.now) == .noNewReadings)
    }

    @Test func aCarePartnerReadsThePersonPicked() async throws {
        let r = rig()
        defer { try? FileManager.default.removeItem(at: r.dir) }
        r.server.role.withLock { $0 = "CARE_PARTNER_OUS" }
        r.server.patients.withLock { $0 = [("wearer_a", "Alex"), ("wearer_e", "Leo")] }
        let (_, callback) = try await signIn(r)
        let result = await r.source.finish(callback: callback)
        let both = [
            CareLinkPatient(username: "wearer_a", name: "Alex Example", firstName: "Alex"),
            CareLinkPatient(username: "wearer_e", name: "Leo Example", firstName: "Leo"),
        ]
        // two people: whose glucose is asked
        #expect(result == .connected(username: "partner_c", role: .carepartner, patients: both, picked: nil))
        await r.source.set(CareLinkConfig(patient: "wearer_e"))
        let snap = try #require(await wait(r.source) { $0.monitoring })
        #expect(snap.readings.last?.mgdl == 161 && snap.name == "Leo Example" && snap.patient == "wearer_e")
        #expect(snap.firstName == "Leo")
        let body = try #require(r.http.requests.last { $0.path.hasSuffix("/display/message") })
        #expect(body.json["patientId"] == "wearer_e" && body.json["role"] == "carepartner")
        // she removed this care partner: pick again (the other still shares)
        r.server.patients.withLock { $0 = [("wearer_a", "Alex")] }
        clock.advance(by: 3600)
        await r.source.retry()
        let gone = try #require(await wait(r.source) { $0.outcome == .notShared })
        #expect(gone.pickedGone && gone.health(at: clock.now) == .notShared)
    }

    @Test func medtronicRefusingThisClientStops() async throws {
        let r = rig()
        defer { try? FileManager.default.removeItem(at: r.dir) }
        r.server.displayStatus.withLock { $0 = (403, #"{"message":"Upgrade application"}"#) }
        let (_, callback) = try await signIn(r)
        _ = await r.source.finish(callback: callback)
        await r.source.set(CareLinkConfig(patient: ""))
        let snap = try #require(await wait(r.source) { $0.outcome != nil })
        #expect(snap.health(at: clock.now) == .stopped)
        #expect(await eventually { r.waits.list.withLock { $0 }.last == CareLinkPoll.retired })
    }

    @Test func signingOutEndsTheSessionAndForgetsTheTokens() async throws {
        let r = rig()
        defer { try? FileManager.default.removeItem(at: r.dir) }
        let (_, callback) = try await signIn(r)
        _ = await r.source.finish(callback: callback)
        await r.source.set(CareLinkConfig(patient: ""))
        _ = try #require(await wait(r.source) { $0.monitoring })
        await r.source.signOut()
        #expect(r.http.requests.contains { $0.path == "/oauth/revoke" && $0.form["token"] == "refresh-1" })
        #expect(r.secrets.read(account: MacSettings.careLinkSecretAccount) == nil)
        let snap = try #require(await wait(r.source) { $0.username.isEmpty })
        #expect(!snap.running)
    }

    /// #426: whom it read couldn't be read when Sukrara started, and was signed out later: neither they nor the sign-in come back.
    @Test func signedOutAfterItCouldntBeReadStaysSignedOut() async throws {
        let r = rig()
        defer { try? FileManager.default.removeItem(at: r.dir) }
        let (_, callback) = try await signIn(r)
        _ = await r.source.finish(callback: callback)
        await r.source.set(CareLinkConfig(patient: ""))
        #expect(await wait(r.source) { $0.monitoring } != nil)
        await r.source.set(nil)
        func again() -> CareLinkSource {
            CareLinkSource(
                http: r.http, directory: r.dir, kept: r.kept, secrets: r.secrets, clock: clock,
                sleep: { _ in try await Task.sleep(for: .seconds(3600)) })
        }
        let file = r.dir.appending(path: "reads.json").path
        try FileManager.default.setAttributes([.posixPermissions: 0], ofItemAtPath: file)
        let source = again()
        #expect(await wait(source) { $0.whose.isEmpty } != nil)
        try FileManager.default.setAttributes([.posixPermissions: 0o644], ofItemAtPath: file)
        clock.advance(by: 60)
        await source.signOut()
        let next = try #require(await wait(again()) { _ in true })
        #expect(next.whose.isEmpty && next.nobody && !next.accountLost)
    }

    @Test func noNetworkSaysOffline() async throws {
        let r = rig(offline: true)
        defer { try? FileManager.default.removeItem(at: r.dir) }
        #expect(await r.source.begin(country: "ES") == .offline)
    }
}
