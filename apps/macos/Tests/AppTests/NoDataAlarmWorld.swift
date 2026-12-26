// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraShare
import SukraraTesting
import Synchronization
import Testing

@testable import SukraraApp

/// A Mac with one source of its own over a fake service, the app model and the alert rules, on a virtual clock (#353):
/// the app can be opened again over what it kept, and the service answers, is down or refuses the sign-in. No network, no
/// Keychain, no file outside a temporary folder.
@MainActor final class NoDataAlarmWorld {
    nonisolated enum Source: CaseIterable, Sendable {
        case libreLinkUp, nightscout, careLink, juggluco, dexcomShare

        var kind: SourceKind {
            switch self {
            case .libreLinkUp: .libreLinkUp
            case .nightscout: .nightscout
            case .careLink: .miniMed
            case .juggluco: .lanJuggluco
            case .dexcomShare: .dexcomShare
            }
        }
        /// Its name in what the panel says of its account.
        var service: String {
            switch self {
            case .libreLinkUp: "LibreLinkUp"
            case .nightscout: "Nightscout"
            case .careLink: "CareLink"
            case .juggluco: "Juggluco"
            case .dexcomShare: "Dexcom Share"
            }
        }
        /// Where the source keeps its account in the Keychain (nil = the app hands it over, or it has none).
        var secret: String? {
            switch self {
            case .libreLinkUp: MacSettings.libreLinkUpSecretAccount
            case .careLink: MacSettings.careLinkSecretAccount
            case .dexcomShare: MacSettings.dexcomShareSecretAccount
            case .nightscout, .juggluco: nil
            }
        }
    }

    /// `signsIn`: the sign-in works, the glucose doesn't come (CareLink).
    nonisolated enum Service: Sendable { case answers, empty, down, refuses, signsIn }

    /// What the fake service does now, whose glucose it has, how old its newest reading is and when its sensor started.
    nonisolated struct Now: Sendable {
        var service = Service.answers
        var account = "ana_g"
        var age: TimeInterval = 60
        var mgdl = 131
        /// (Dexcom Share says nothing of it: set by hand as the app opens.)
        var sensorStart: Int?
        /// How far this Mac's clock is behind the service's (LibreLinkUp, Nightscout: Dexcom Share: their readings and `Date` header).
        var behind: TimeInterval = 0
        /// Nightscout: one more entry, dated this far ahead of the site's own time.
        var stray: TimeInterval?
    }

    /// `answer` with the service's own time in its `Date` header, as every web server sends it.
    nonisolated static func dated(
        _ answer: (status: Int, body: Data, headers: [String: String])?, _ at: Date
    ) -> (status: Int, body: Data, headers: [String: String])? {
        guard var answer else { return nil }
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.timeZone = TimeZone(identifier: "GMT")
        f.dateFormat = "EEE, dd MMM yyyy HH:mm:ss 'GMT'"
        answer.headers["Date"] = f.string(from: at)
        return answer
    }

    nonisolated static let ana = "11111111-2222-4333-8444-555555555555"
    nonisolated static let leo = "99999999-2222-4333-8444-555555555555"
    nonisolated static let phone = "192.168.1.50"

    let source: Source
    let clock = FakeClock(steady: true)
    let now = NowBox()
    let kept = MemoryAlertStore()
    let notifier = RecordingNotifier()
    let wake = RecordingWake()
    let dir = FileManager.default.temporaryDirectory.appending(path: "no-data-\(UUID().uuidString)")
    var secrets: any SecretStoring = InMemorySecretStore()
    private let live = InMemoryReadingsStore()
    private let settings = InMemorySettingsStore()
    private(set) var model: AppModel!
    private(set) var alerts: AlertController!

    nonisolated final class NowBox: Sendable {
        private let box = Mutex(Now())
        var value: Now { box.withLock { $0 } }
        func set(_ change: @Sendable (inout Now) -> Void) { box.withLock { change(&$0) } }
    }

    /// What the app takes for the time: the Mac's clock, put right by the readings as in the app (`HeardClock`, #396) or as it is.
    let time: any TimeSource

    init(_ source: Source, putRight: Bool = false) {
        self.source = source
        time = putRight ? HeardClock(clock) : clock
    }

    deinit { try? FileManager.default.removeItem(at: dir) }

    // MARK: the app

    /// Opens the app over what the last run kept, set up as the app delegate does (`setUp`: with its source).
    func open(setUp: Bool = true) {
        let kept = dir.appending(path: "kept")
        let sleep: @Sendable (Double) async throws -> Void = { _ in try await Task.sleep(for: .seconds(3600)) }
        alerts = AlertController(
            settings: AlertSettings(), clock: time, store: self.kept, notifier: notifier, wake: wake)
        let plan = LaunchPlan(mode: .normal, services: .all, data: .user(home: URL(fileURLWithPath: "/Users/u")))
        var lan: (any LanSourcing)?
        var nightscout: (any NightscoutSourcing)?
        var libreLinkUp: (any LibreLinkUpSourcing)?
        var careLink: (any CareLinkSourcing)?
        var dexcomShare: (any DexcomShareSourcing)?
        switch source {
        case .libreLinkUp:
            libreLinkUp = LibreLinkUpSource(
                http: libreLinkUpHTTP(), directory: dir, kept: kept, secrets: secrets, clock: time, sleep: sleep)
        case .nightscout:
            nightscout = NightscoutSource(http: nightscoutHTTP(), kept: kept, clock: time, sleep: sleep)
        case .careLink:
            careLink = CareLinkSource(
                http: careLinkHTTP(), directory: dir, kept: kept, secrets: secrets, clock: time, sleep: sleep)
        case .juggluco:
            lan = JugglucoLanSource(http: lanHTTP(), store: live, clock: time, interfaces: { [] }, sleep: sleep)
        case .dexcomShare:
            dexcomShare = DexcomShareSource(
                http: dexcomShareHTTP(), directory: dir, kept: kept, secrets: secrets, clock: time, sleep: sleep)
            if let start = now.value.sensorStart { settings.set(Double(start), for: MacSettings.manualStart) }
        }
        model = AppModel(
            plan: plan, clock: time, alerts: alerts, lan: lan, nightscout: nightscout, libreLinkUp: libreLinkUp,
            dexcomShare: dexcomShare, careLink: careLink, kept: kept)
        if source == .dexcomShare { model.sensorLifeSettings = SensorLifeSettings(store: settings) }
        if setUp { pick() }
        model.run()
    }

    /// The source is the one read (Settings › Source), for `person` (LibreLinkUp's pick, or the site).
    func pick(leo: Bool = false) {
        model.sourceKind = source.kind
        configure(leo: leo)
    }

    func configure(leo: Bool = false) {
        switch source {
        case .libreLinkUp: model.libreLinkUpConfig = LibreLinkUpConfig(patient: leo ? Self.leo : Self.ana)
        case .nightscout:
            model.nightscoutConfig = NightscoutConfig(
                site: "https://\(leo ? "leo" : "ana").example.org", secret: "sukrara-0123456789abcdef")
        case .careLink: model.careLinkConfig = CareLinkConfig(patient: "")
        case .juggluco: model.lanConfig = LanConfig(address: Self.phone)
        case .dexcomShare:
            model.dexcomShareConfig = DexcomShareConfig(account: FakeDexcomShareHTTP.identity(leo ? "leo" : "ana"))
        }
    }

    /// Leo picked while Ana is read. Dexcom Share: his account signed in (*Someone Else*), as only that says who he is.
    func another() async {
        if source == .dexcomShare { await signIn(leo: true) }
        configure(leo: true)
    }

    /// Another source picked that gives nothing here: following a phone, nobody followed yet.
    func leave() {
        model.sourceKind = .sukrara
        model.libreLinkUpConfig = nil
        model.nightscoutConfig = nil
        model.careLinkConfig = nil
        model.lanConfig = nil
        model.dexcomShareConfig = nil
        // the start set by hand goes with the source (`SourceSpec.store`)
        settings.set(0, for: MacSettings.manualStart)
        if source == .dexcomShare { model.sensorLifeSettings = SensorLifeSettings(store: settings) }
    }

    func quit() async { await model.stop() }

    /// The kept-history id of the person read.
    var person: String {
        switch source {
        case .libreLinkUp: KeptHistory.id(.libreLinkUp, Self.ana)
        case .nightscout: KeptHistory.id(.nightscout, "https://ana.example.org")
        case .careLink: KeptHistory.id(.miniMed, "ana_g/ana_g")
        case .juggluco: KeptHistory.id(.lanJuggluco, "network")
        case .dexcomShare: KeptHistory.id(.dexcomShare, FakeDexcomShareHTTP.identity("ana"))
        }
    }
    var keptFolder: URL { dir.appending(path: "kept") }

    /// Signs in where the source has an account, and reads: a Mac that works.
    func working() async {
        open(setUp: false)
        await signIn()
        pick()
        await reads()
    }

    /// Reads now, as at the next call.
    func reads() async {
        let want = clock.now.addingTimeInterval(-now.value.age - 360)
        await until { self.model.readings.last.map { $0.t >= want } ?? false }
        #expect(model.readings.last.map { $0.t >= want } ?? false, "\(source) reads")
    }

    func signIn(leo: Bool = false) async {
        switch source {
        case .libreLinkUp: _ = await model.connectLibreLinkUp(email: "alex@example.com", password: "pw")
        case .careLink:
            guard case .page(let page) = await model.beginCareLink(country: "ES") else { return }
            _ = await model.finishCareLink(callback: AppModelCareLinkTests.callback(page))
        case .dexcomShare:
            let answer = await model.connectDexcomShare(
                region: .ous, name: leo ? "leo" : "ana", password: FakeDexcomShareHTTP.password)
            if case .connected(_, _, other: true) = answer { await model.settleDexcomShare(same: false) }
        case .nightscout, .juggluco: break
        }
    }

    /// Try Again, the network back, the next call's time.
    func ask() {
        model.retryLibreLinkUp()
        model.retryNightscout()
        model.retryCareLink()
        model.retryDexcomShare()
        model.retryLan()
    }

    /// The service was asked and gave nothing (or refused).
    func unanswered() async {
        await until { self.failed }
        #expect(failed, "\(source) asked")
        // what the snapshot changes has reached the model
        try? await Task.sleep(for: .milliseconds(20))
    }

    /// Nobody is signed in, and the source has said so (CareLink counts until it does).
    func nobody() async {
        if source == .careLink {
            await until { self.model.careLinkSnapshot.nobody }
            #expect(model.careLinkSnapshot.nobody)
        }
        try? await Task.sleep(for: .milliseconds(100))
    }

    private var failed: Bool {
        switch source {
        case .libreLinkUp: model.libreLinkUpSnapshot.outcome.map { $0 != .ok } ?? false
        case .nightscout: model.nightscoutSnapshot.outcome.map { $0 != .ok } ?? false
        case .careLink: model.careLinkSnapshot.outcome.map { $0 != .ok } ?? false
        case .dexcomShare: model.dexcomShareSnapshot.outcome.map { $0 != .ok } ?? false
        case .juggluco:
            switch model.lanSnapshot.state {
            case .unreachable, .notFound, .unauthorized: true
            default: false
            }
        }
    }

    /// When the source last answered, as the app model knows it.
    var answered: Date? {
        source == .careLink ? model.careLinkSnapshot.lastAnswer : lastAnswer
    }

    func until(_ ok: () -> Bool) async {
        for _ in 0..<500 where !ok() { try? await Task.sleep(for: .milliseconds(10)) }
    }

    // MARK: time

    /// Minutes pass: the alert rules' timer fires when it is due. Returns the minutes at which *No data* rang.
    @discardableResult
    func pass(_ minutes: Int) -> [Int] {
        var rang: [Int] = []
        for m in 1...minutes {
            let before = rings
            clock.advance(by: 60)
            if let at = wake.at, at <= time.now { alerts.tick() }
            if rings > before { rang.append(m) }
        }
        return rang
    }

    /// How far behind the source says this Mac's clock is, and when it last answered.
    var behind: TimeInterval? {
        switch source {
        case .nightscout: model.nightscoutSnapshot.clockBehind
        case .dexcomShare: model.dexcomShareSnapshot.clockBehind
        default: model.libreLinkUpSnapshot.clockBehind
        }
    }
    var lastAnswer: Date? {
        switch source {
        case .nightscout: model.nightscoutSnapshot.lastAnswer
        case .dexcomShare: model.dexcomShareSnapshot.lastAnswer
        default: model.libreLinkUpSnapshot.lastAnswer
        }
    }

    /// How often *No data* rang.
    var rings: Int {
        notifier.posts.filter { if case .post(.noData, _, true, _) = $0 { true } else { false } }.count
    }

    /// How often anything else rang.
    var otherRings: Int {
        notifier.posts.filter { if case .post(let k, _, true, _) = $0 { k != .noData } else { false } }.count
    }

    // MARK: the services

    private func libreLinkUpHTTP() -> FakeLibreLinkUpHTTP {
        let clock = self.clock, box = now
        let answer: @Sendable (FakeLibreLinkUpHTTP.Request, Now, Date) -> FakeLibreLinkUpHTTP.Answer? = { r, n, t in
            if n.service == .down { return nil }
            if r.path == "/llu/auth/login" {
                if n.service == .refuses { return FakeLibreLinkUpHTTP.json(#"{"status":2}"#) }
                return FakeLibreLinkUpHTTP.json(
                    #"{"status":0,"data":{"user":{"id":"\#(AppModelLibreLinkUpTests.account)"},"authTicket":{"token":"tok","expires":\#(Int(t.timeIntervalSince1970) + 86_400)}}}"#
                )
            }
            if n.service == .refuses { return (401, Data(), [:]) }
            if r.path == "/llu/connections" {
                return FakeLibreLinkUpHTTP.json(
                    #"{"status":0,"data":[{"patientId":"\#(Self.ana)","firstName":"Ana","lastName":"Example"},{"patientId":"\#(Self.leo)","firstName":"Leo","lastName":"Example"}]}"#
                )
            }
            if n.service == .empty {
                return FakeLibreLinkUpHTTP.json(#"{"status":0,"data":{"connection":{},"graphData":[]}}"#)
            }
            let sensor = n.sensorStart.map { #""sensor":{"sn":"0D00ABC123","a":\#($0)},"# } ?? ""
            let at = AppModelLibreLinkUpTests.time(t.addingTimeInterval(-n.age))
            return FakeLibreLinkUpHTTP.json(
                #"{"status":0,"data":{"connection":{"firstName":"Ana","lastName":"Example",\#(sensor)"glucoseMeasurement":{"FactoryTimestamp":"\#(at)","ValueInMgPerDl":\#(n.mgdl),"TrendArrow":3}},"graphData":[]}}"#
            )
        }
        return FakeLibreLinkUpHTTP { r in
            let n = box.value, t = clock.now.addingTimeInterval(n.behind)
            return Self.dated(answer(r, n, t), t)
        }
    }

    private func nightscoutHTTP() -> FakeNightscoutHTTP {
        let clock = self.clock, box = now
        let answer: @Sendable (FakeNightscoutHTTP.Request, Now, TimeInterval) -> FakeNightscoutHTTP.Answer? = {
            r, n, t in
            switch n.service {
            case .down: return nil
            case .refuses: return (401, Data(), [:])
            case .answers, .empty, .signsIn: break
            }
            if r.path.hasPrefix("/api/v2/authorization/request/") {
                return FakeNightscoutHTTP.json(#"{"token":"jwt","exp":1900000000}"#)
            }
            switch r.path {
            case "/api/v1/entries/sgv.json":
                if n.service == .empty { return FakeNightscoutHTTP.json("[]") }
                let stray = n.stray.map { #","# + #"{"type":"sgv","sgv":140,"date":\#((t + $0) * 1000)}"# } ?? ""
                return FakeNightscoutHTTP.json(
                    #"[{"type":"sgv","sgv":\#(n.mgdl),"date":\#((t - n.age) * 1000)}\#(stray)]"#)
            case "/api/v1/treatments.json":
                guard r.query("find[eventType]") == "Sensor Start", let start = n.sensorStart else {
                    return FakeNightscoutHTTP.json("[]")
                }
                return FakeNightscoutHTTP.json(
                    #"[{"_id":"s1","eventType":"Sensor Start","created_at":"\#(NightscoutTime.iso(TimeInterval(start)))"}]"#
                )
            default: return (404, Data(), [:])
            }
        }
        return FakeNightscoutHTTP { r in
            let n = box.value, t = clock.now.addingTimeInterval(n.behind)
            return Self.dated(answer(r, n, t.timeIntervalSince1970), t)
        }
    }

    private func careLinkHTTP() -> FakeCareLinkHTTP {
        let clock = self.clock, box = now
        // the sign-in is the CareLink tests' own fake; whose account it is and the readings are this Mac's
        let signIn = AppModelCareLinkTests().http(revoked: AppModelCareLinkTests.Flag())
        return FakeCareLinkHTTP { r in
            let n = box.value
            if n.service == .down { return nil }
            if n.service == .refuses {
                return r.path == "/oauth/token"
                    ? FakeCareLinkHTTP.json(["error": "invalid_grant"], status: 403) : (401, Data(), [:])
            }
            if r.path.hasSuffix("/users/me") {
                return FakeCareLinkHTTP.json(["role": "PATIENT_OUS", "username": n.account, "country": "ES"])
            }
            guard r.path.hasSuffix("/display/message") else { return signIn.reply(r) }
            if n.service == .signsIn { return nil }
            var pd: [String: Any] = [:]
            let now = clock.now.addingTimeInterval(n.behind)
            let newest = Int(now.timeIntervalSince1970 - n.age)
            pd["lastConduitDateTime"] = AppModelCareLinkTests.stamp(newest + 30 + 3600)
            pd["lastConduitUpdateServerDateTime"] = (newest + 30) * 1000
            pd["sensorState"] = "NO_ERROR_MESSAGE"
            if n.service == .answers {
                let sg: [String: Any] = ["sg": n.mgdl, "timestamp": AppModelCareLinkTests.stamp(newest + 3600)]
                pd["sgs"] = [sg]
                pd["lastSG"] = sg
                pd["lastSGTrend"] = "NONE"
            }
            if let start = n.sensorStart {
                let left = start + 15 * 86_400 - newest
                pd["sensorDurationHours"] = max(0, left / 3600)
            }
            return Self.dated(FakeCareLinkHTTP.json(["patientData": pd]), now)
        }
    }

    private func dexcomShareHTTP() -> FakeDexcomShareHTTP {
        let clock = self.clock, box = now
        let http = FakeDexcomShareHTTP(clock: clock)
        http.change {
            $0.count = 1
            $0.before = { [weak http] _ in
                let n = box.value
                let dated = Self.dated((200, Data(), [:]), clock.now.addingTimeInterval(n.behind))
                http?.change {
                    $0.headers = dated?.headers ?? [:]
                    $0.unanswered = n.service == .down ? .cannotConnectToHost : nil
                    $0.signIn = n.service == .refuses ? FakeDexcomShareHTTP.State.fault("AccountPasswordInvalid") : nil
                    if n.service == .refuses { $0.sessions = [] }
                    $0.noGlucose = n.service == .empty || n.service == .signsIn
                    $0.age = n.age - n.behind
                    $0.value = n.mgdl
                }
            }
        }
        return http
    }

    private func lanHTTP() -> FakeLanHTTP {
        let clock = self.clock, box = now
        return FakeLanHTTP(
            answer: { url, _ in
                let n = box.value
                switch n.service {
                case .down: return nil
                case .refuses: return (401, Data())
                case .answers, .empty, .signsIn: break
                }
                guard url.path().hasSuffix("entries.json") else { return (404, Data()) }
                if n.service == .empty { return (200, Data("[]".utf8)) }
                let ms = (clock.now.timeIntervalSince1970 - n.age) * 1000
                return (200, Data(#"[{"sgv":131,"date":\#(ms)}]"#.utf8))
            },
            live: { _ in box.value.service == .answers ? (200, []) : nil })
    }
}
