// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraGraph
import SukraraShare
import SukraraTesting
import Synchronization
import Testing

@testable import SukraraApp

/// MiniMed (CareLink) as the Mac's source (#216, docs/51), over a fake CareLink (no account, no network): the sign-in
/// through Medtronic's page, the card, the alerts, the pump's boluses and meals read-only, the sensor's end, the
/// no-data reasons and the status words.
@Suite struct AppModelCareLinkTests {
    let clock = FakeClock()

    /// A switch the fake CareLink reads (every token refused once set).
    final class Flag: Sendable {
        let value = Mutex(false)
    }

    /// A source that never says a word (macOS's question about the Keychain holds it up).
    nonisolated struct Silent: CareLinkSourcing {
        func snapshots() async -> AsyncStream<CareLinkSnapshot> { AsyncStream { _ in } }
        func set(_ config: CareLinkConfig?) async {}
        func begin(country: String) async -> CareLinkBegin { .unreachable }
        func finish(callback: URL?) async -> CareLinkConnectResult { .cancelled }
        func recheck(saved: String?) async -> CareLinkConnectResult { .unreachable }
        func signOut() async {}
        func retry(byPerson: Bool) async {}
        func network(online: Bool) async {}
        func readings(since: Date) async -> [Reading] { [] }
        func write(_ treatment: Treatment) async -> Bool { false }
    }

    nonisolated static func stamp(_ t: Int) -> String {
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.timeZone = TimeZone(identifier: "UTC")
        f.dateFormat = "yyyy-MM-dd'T'HH:mm:ss"
        return f.string(from: Date(timeIntervalSince1970: TimeInterval(t)))
    }

    /// CareLink with the wearer's own login; `revoked` = every token refused (another device signed in).
    func http(revoked: Flag) -> FakeCareLinkHTTP {
        let clock = self.clock
        return FakeCareLinkHTTP { r in
            let p = r.path
            if p.hasSuffix("/discover/android/3.6") {
                return FakeCareLinkHTTP.json([
                    "supportedCountries": [["ES": ["region": "EU"]]],
                    "CP": [
                        [
                            "region": "EU", "baseUrlCareLink": "https://carelink.minimed.eu/api/carepartner/v2",
                            "baseUrlCumulus": "https://clcloud.minimed.eu/connect/carepartner/v13",
                            "Auth0SSOConfiguration": "https://clcloud.minimed.eu/sso.json",
                        ]
                    ],
                ])
            }
            if p == "/sso.json" {
                return FakeCareLinkHTTP.json([
                    "server": ["hostname": "carelink-login.minimed.eu"],
                    "client": ["client_id": "c", "redirect_uri": "com.medtronic.carepartner:/sso"],
                    "system_endpoints": [
                        "authorization_endpoint_path": "/authorize", "token_endpoint_path": "/oauth/token",
                    ],
                ])
            }
            if p == "/oauth/token" {
                if revoked.value.withLock({ $0 }) {
                    return FakeCareLinkHTTP.json(["error": "invalid_grant"], status: 403)
                }
                return FakeCareLinkHTTP.json(["access_token": "a", "refresh_token": "r", "expires_in": 10800])
            }
            if revoked.value.withLock({ $0 }) { return (401, Data(), [:]) }
            if p.hasSuffix("/users/me") {
                return FakeCareLinkHTTP.json(["role": "PATIENT_OUS", "username": "lucia_g", "country": "ES"])
            }
            let n = Int(clock.now.timeIntervalSince1970) - 85
            let newest = n - n % 300
            let sgs: [[String: Any]] = (0..<6).map { i in
                ["sg": 120 + i * 2, "timestamp": Self.stamp(newest - (5 - i) * 300 + 3600)]
            }
            // display/message v13's markers: values under data.dataValues, most of them numeric strings
            let values: [String: Any] = [
                "activationType": "MANUAL", "programmedFastAmount": "4.0", "deliveredFastAmount": "2.1",
            ]
            let bolus: [String: Any] = [
                "type": "INSULIN", "timestamp": Self.stamp(newest - 1200 + 3600), "data": ["dataValues": values],
            ]
            let meal: [String: Any] = [
                "type": "MEAL", "timestamp": Self.stamp(newest - 1200 + 3600), "data": ["dataValues": ["amount": "30"]],
            ]
            var pd: [String: Any] = [:]
            pd["lastConduitDateTime"] = Self.stamp(newest + 84 + 3600)
            pd["lastConduitUpdateServerDateTime"] = (newest + 84) * 1000
            pd["sgs"] = sgs
            pd["lastSG"] = ["sg": 130, "timestamp": Self.stamp(newest + 3600)]
            pd["lastSGTrend"] = "UP"
            pd["sensorState"] = "NO_ERROR_MESSAGE"
            pd["sensorDurationHours"] = 48
            pd["markers"] = [bolus, meal]
            return FakeCareLinkHTTP.json(["patientData": pd])
        }
    }

    @MainActor func model(_ http: FakeCareLinkHTTP, alerts: AlertController? = nil) -> (AppModel, URL) {
        let dir = FileManager.default.temporaryDirectory.appending(path: "carelink-app-\(UUID().uuidString)")
        let source = CareLinkSource(
            http: http, directory: dir, kept: dir.appending(path: "kept"), secrets: InMemorySecretStore(), clock: clock,
            sleep: { _ in try await Task.sleep(for: .seconds(3600)) })
        let plan = LaunchPlan(mode: .normal, services: .all, data: .user(home: URL(fileURLWithPath: "/Users/u")))
        return (AppModel(plan: plan, clock: clock, alerts: alerts, careLink: source), dir)
    }

    func until(_ ok: () -> Bool) async {
        for _ in 0..<500 where !ok() { try? await Task.sleep(for: .milliseconds(10)) }
    }

    /// Medtronic's page answered: the callback with the page's own state.
    static func callback(_ page: URL) -> URL {
        let state = URLComponents(url: page, resolvingAgainstBaseURL: false)?.queryItems?.first { $0.name == "state" }
        return URL(string: "com.medtronic.carepartner:/sso?code=c1&state=\(state?.value ?? "")")!
    }

    @MainActor @Test func careLinkFeedsTheCardTheAlertsThePumpsEntriesAndTheSensor() async throws {
        let alerts = AlertController(
            settings: AlertSettings(), clock: clock, store: MemoryAlertStore(), notifier: RecordingNotifier(),
            wake: RecordingWake())
        let revoked = Flag()
        let (model, dir) = model(http(revoked: revoked), alerts: alerts)
        defer { try? FileManager.default.removeItem(at: dir) }
        model.run()
        model.sourceKind = .miniMed
        model.careLinkConfig = CareLinkConfig(patient: "")
        // nobody signed in: the way is the sign-in
        await until { model.noDataReason == .careLink(.notSignedIn) }
        #expect(model.noDataReason?.action == .careLink)
        guard case .page(let page) = await model.beginCareLink(country: "ES") else {
            Issue.record("no sign-in page")
            return
        }
        #expect(page.host() == "carelink-login.minimed.eu")
        let result = await model.finishCareLink(callback: Self.callback(page))
        #expect(result == .connected(username: "lucia_g", role: .patient, patients: [], picked: ""))
        await until { model.readings.last?.mgdl == 130 }
        #expect(model.readings.count == 6)
        #expect(model.noDataReason == nil)
        #expect(model.onlinePath?.site == "CareLink" && model.onlinePath?.path == .internet)
        #expect(!alerts.mirroring && alerts.nextWake != nil)
        // the pump's manual bolus (stopped early) and meal: marks and quiets, read-only
        await until { model.treatments.count == 2 }
        #expect(Set(model.treatments.map(\.k)) == Set<Treatment.Kind>([.rapid, .carbs]))
        // CareLink gives a day: an assistant is told of nothing before it
        let read = try #require(model.careLinkSnapshot.treatmentsRead)
        #expect(model.assistantFacts.log == .arrives(from: read.lowerBound.timeIntervalSince1970, read: true))
        #expect(clock.now.timeIntervalSince(read.lowerBound) < 86_400)
        #expect(model.treatments.first { $0.k == .rapid }?.a == 2.1)
        // the sensor's end from its time left, the start the wear length before it; a new one on the pump
        let end = try #require(model.sensor?.end)
        #expect(model.sensor?.renew == .pump)
        #expect(end - (model.sensor?.start ?? 0) == 15 * 86_400)
        // this Mac's own entries beside the pump's
        let note = Treatment(
            k: .carbs, a: 12, t: Int64(clock.now.timeIntervalSince1970),
            u: Int64(clock.now.timeIntervalSince1970 * 1000),
            o: .mac)
        #expect(await model.writeCareLink(note))
        await until { model.treatments.count == 3 }
        // another device signed in with the login: signed out, said with its way back
        revoked.value.withLock { $0 = true }
        clock.advance(by: 11_000)
        model.retryCareLink()
        await until { model.careLinkSnapshot.signInAgain }
        clock.advance(by: 1500)
        await until { model.noDataReason == .careLink(.signedOut) }
        #expect(model.noDataReason == .careLink(.signedOut))
        #expect(CareLinkStatus.of(model.careLinkSnapshot, now: clock.now).action == .signIn)
        // another source: CareLink's readings and entries leave the card at once
        model.sourceKind = .lanJuggluco
        await until { model.readings.isEmpty }
        #expect(model.readings.isEmpty && model.treatments.isEmpty)
        await model.stop()
    }

    @Test func theStatusWordsFollowTheHealth() {
        let now = Date(timeIntervalSince1970: 1_800_000_000)
        func snap(_ outcome: SourceHealth.Outcome?, age: TimeInterval?, blank: Bool = false) -> CareLinkSnapshot {
            CareLinkSnapshot(
                username: "lucia_g", role: .patient, running: true, outcome: outcome,
                readings: age.map { [Reading(t: now.addingTimeInterval(-$0), mgdl: 120)] } ?? [], monitoring: true,
                blank: blank, lastUpload: age.map { now.addingTimeInterval(-$0 + 84) })
        }
        #expect(CareLinkStatus.of(snap(.ok, age: 100), now: now).symbol == "dot.radiowaves.up.forward")
        #expect(CareLinkStatus.of(snap(.ok, age: 2400, blank: true), now: now).action == .tryAgain)
        #expect(AppModel.careLinkWait(snap(.ok, age: 2400, blank: true), now: now) != nil)
        #expect(AppModel.careLinkWait(snap(.retired, age: 100), now: now) == .careLink(.stopped))
        #expect(AppModel.careLinkWait(snap(.network, age: 100), now: now) == .careLink(.unreachable))
        #expect(AppModel.careLinkWait(snap(.ok, age: 100), now: now) == nil)
        var choose = snap(.notShared, age: nil)
        choose.role = .carepartner
        choose.patients = [.init(username: "a", name: "A"), .init(username: "b", name: "B")]
        #expect(AppModel.careLinkWait(choose, now: now) == .careLink(.choose))
    }

    /// Answers with glucose that speak for no treatment: after one more nothing can be missing that another source would have, after two it can.
    @Test func answersWithoutTreatmentsEndWhatIsKnown() {
        let upload = Date(timeIntervalSince1970: 1_800_000_000)
        let spoken = upload.addingTimeInterval(-86_400)...upload.addingTimeInterval(300)
        func log(_ minutes: Double) -> AssistantFacts.Log {
            let at = upload.addingTimeInterval(minutes * 60)
            return AppModel.careLinkLog(spoken, newest: at, now: at.addingTimeInterval(30))
        }
        let from = spoken.lowerBound.timeIntervalSince1970
        #expect(log(0) == .arrives(from: from, read: true) && log(5) == .arrives(from: from, read: true))
        #expect(log(10) == .arrives(from: from, read: false) && log(15) == .arrives(from: from, read: false))
    }
}
