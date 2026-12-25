// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraShare
import SukraraTesting
import Testing

@testable import SukraraApp
@testable import SukraraGraph

/// A Nightscout site as the Mac's source (#213 step 1), over a fake site: the card, the alerts, the treatment log, the
/// no-data reasons, setup's first question and Connect, Settings › Source's words.
@Suite struct AppModelNightscoutTests {
    let clock = FakeClock()
    static let site = "https://ns.example.org"
    static let token = "sukrara-0123456789abcdef"

    /// The site: two readings, one AndroidAPS meal bolus; `refuse` = every call 401. `other`: a second host, with a
    /// newer reading and no treatments.
    func http(refuse: Bool = false, other: String? = nil) -> FakeNightscoutHTTP {
        let now = clock.now.timeIntervalSince1970
        let entries = Data(
            """
            [{"type":"sgv","sgv":131,"date":\((now - 60) * 1000)},{"type":"sgv","sgv":128,"date":\((now - 360) * 1000)}]
            """.utf8)
        let treatments = Data(
            """
            [{"_id":"a1","eventType":"Meal Bolus","insulin":4.5,"carbs":40,"created_at":"\(NightscoutTime.iso(now - 600))"}]
            """.utf8)
        let newer = Data(#"[{"type":"sgv","sgv":140,"date":\#((now - 30) * 1000)}]"#.utf8)
        return FakeNightscoutHTTP { r in
            let elsewhere = r.url.host() == other
            if refuse { return (401, Data(), [:]) }
            if r.path.hasPrefix("/api/v2/authorization/request/") {
                return FakeNightscoutHTTP.json(#"{"token":"jwt","exp":1900000000}"#)
            }
            switch (r.method, r.path) {
            case ("GET", "/api/v1/entries/sgv.json"): return (200, elsewhere ? newer : entries, [:])
            case ("GET", "/api/v1/treatments.json"):
                let known = !elsewhere && r.query("find[identifier]") == nil
                return (200, known ? treatments : Data("[]".utf8), [:])
            case ("POST", "/api/v1/treatments"): return (200, Data("[]".utf8), [:])
            default: return (404, Data(), [:])
            }
        }
    }

    func model(_ http: FakeNightscoutHTTP, alerts: AlertController? = nil) -> (AppModel, URL) {
        let dir = FileManager.default.temporaryDirectory.appending(path: "ns-app-\(UUID().uuidString)")
        let source = NightscoutSource(
            http: http, kept: dir.appending(path: "kept"), clock: clock,
            sleep: { _ in try await Task.sleep(for: .seconds(3600)) })
        let plan = LaunchPlan(mode: .normal, services: .all, data: .user(home: URL(fileURLWithPath: "/Users/u")))
        return (AppModel(plan: plan, clock: clock, alerts: alerts, nightscout: source), dir)
    }

    func until(_ ok: () -> Bool) async {
        for _ in 0..<500 where !ok() { try? await Task.sleep(for: .milliseconds(10)) }
    }

    @Test func nightscoutFeedsTheCardTheAlertsAndTheTreatmentLog() async {
        let alerts = AlertController(
            settings: AlertSettings(), clock: clock, store: MemoryAlertStore(), notifier: RecordingNotifier(),
            wake: RecordingWake())
        let (model, dir) = model(http(), alerts: alerts)
        defer { try? FileManager.default.removeItem(at: dir) }
        model.run()
        model.sourceKind = .nightscout
        model.nightscoutConfig = NightscoutConfig(site: Self.site, secret: Self.token)
        #expect(AddTreatmentAvailability(model) == .available)
        await until { model.readings.last?.mgdl == 131 && model.treatments.count == 2 }
        #expect(model.statusTitle.hasPrefix("131"))
        #expect(model.noDataReason == nil)
        #expect(alerts.nextWake != nil)  // no data is armed on the site's readings
        #expect(!alerts.mirroring)
        #expect(model.marks.count == 2)
        // another source: the site's readings and treatments leave the card at once
        model.sourceKind = .lanJuggluco
        await until { model.readings.isEmpty }
        #expect(model.treatments.isEmpty && model.marks.isEmpty)
        await model.stop()
    }

    /// A site whose newest reading is `readingAgo` old and whose Sensor Start was `sensorAgo` ago.
    func sensorSite(sensorAgo: TimeInterval, readingAgo: TimeInterval) -> FakeNightscoutHTTP {
        let now = clock.now.timeIntervalSince1970
        let entries = Data(#"[{"type":"sgv","sgv":140,"date":\#((now - readingAgo) * 1000)}]"#.utf8)
        let start = Data(
            #"[{"_id":"s1","eventType":"Sensor Start","created_at":"\#(NightscoutTime.iso(now - sensorAgo))"}]"#.utf8)
        return FakeNightscoutHTTP { r in
            if r.path.hasPrefix("/api/v2/authorization/request/") {
                return FakeNightscoutHTTP.json(#"{"token":"jwt","exp":1900000000}"#)
            }
            switch r.path {
            case "/api/v1/entries/sgv.json": return (200, entries, [:])
            case "/api/v1/treatments.json":
                return (200, r.query("find[eventType]") == "Sensor Start" ? start : Data("[]".utf8), [:])
            default: return (404, Data(), [:])
            }
        }
    }

    /// The site's Sensor Start is the card's sensor (warm-up, time left, ended) and the alert rules' sensor window.
    @Test func theSitesSensorStartIsTheCardsSensor() async {
        let (model, dir) = model(sensorSite(sensorAgo: 30 * 60, readingAgo: 40 * 60))
        defer { try? FileManager.default.removeItem(at: dir) }
        model.run()
        model.sourceKind = .nightscout
        model.nightscoutConfig = NightscoutConfig(site: Self.site, secret: Self.token)
        await until { model.sensor != nil }
        let start = clock.now.timeIntervalSince1970 - 30 * 60
        #expect(
            model.sensor
                == SensorInfo(
                    start: start, end: start + 15 * 86_400, warmupEnd: start + 3600, renew: .itsApp,
                    sourceStart: clock.now.timeIntervalSince1970))
        #expect(model.cardData.sensor == model.sensor)
        // no reading since the start: warming up, as the card shows it
        let life = NightscoutSensorLife.Life(
            id: "s1", start: Int(start), warmupEnd: Int(start) + 3600, end: Int(start) + 15 * 86_400)
        #expect(
            NightscoutSensorLife.state(
                life, latest: model.readings.last?.t.timeIntervalSince1970, now: clock.now.timeIntervalSince1970)
                == .warming)
        await model.stop()
    }

    /// A sensor that ended a day ago (started 16 days ago): its readings stopped, and no data stays quiet.
    @Test func anEndedSensorKeepsNoDataQuiet() async {
        let alerts = AlertController(
            settings: AlertSettings(), clock: clock, store: MemoryAlertStore(), notifier: RecordingNotifier(),
            wake: RecordingWake())
        let (model, dir) = model(sensorSite(sensorAgo: 16 * 86_400, readingAgo: 40 * 60), alerts: alerts)
        defer { try? FileManager.default.removeItem(at: dir) }
        model.run()
        model.sourceKind = .nightscout
        model.nightscoutConfig = NightscoutConfig(site: Self.site, secret: Self.token)
        await until { model.sensor != nil && !model.readings.isEmpty }
        #expect(model.sensor.map { $0.end < clock.now.timeIntervalSince1970 } == true)
        clock.advance(by: 60)
        alerts.tick()
        #expect(alerts.ui.active[.noData] == nil)
        await model.stop()
    }

    /// The same site without a Sensor Start: no data rings for readings 40 min old (the quiet above is the sensor's).
    @Test func withoutASensorNoDataRings() async {
        let alerts = AlertController(
            settings: AlertSettings(), clock: clock, store: MemoryAlertStore(), notifier: RecordingNotifier(),
            wake: RecordingWake())
        let (model, dir) = model(sensorSite(sensorAgo: -3600, readingAgo: 40 * 60), alerts: alerts)
        defer { try? FileManager.default.removeItem(at: dir) }
        model.run()
        model.sourceKind = .nightscout
        model.nightscoutConfig = NightscoutConfig(site: Self.site, secret: Self.token)
        await until { !model.readings.isEmpty }
        #expect(model.sensor == nil)  // a Sensor Start ahead of now doesn't count
        clock.advance(by: 60)
        alerts.tick()
        #expect(alerts.ui.active[.noData] != nil)
        await model.stop()
    }

    @Test func aRefusedTokenIsTheNoDataReasonWithItsWayOut() async {
        let (model, dir) = model(http(refuse: true))
        defer { try? FileManager.default.removeItem(at: dir) }
        model.run()
        model.sourceKind = .nightscout
        model.nightscoutConfig = NightscoutConfig(site: Self.site, secret: Self.token)
        await until { model.noDataReason == .nightscout(.signedOut) }
        #expect(model.noDataReason == .nightscout(.signedOut))
        #expect(model.noDataReason?.action == .nightscout)
        #expect(model.notMonitoringReason == "Nightscout refused the token")
        await model.stop()
    }

    @Test func eachHealthStateIsAReasonInWords() {
        let now = clock.now
        func snap(_ outcome: SourceHealth.Outcome?, ages: [TimeInterval], online: Bool = true) -> NightscoutSnapshot {
            NightscoutSnapshot(
                outcome: outcome, online: online, host: "ns.example.org",
                readings: ages.map { Reading(t: now.addingTimeInterval(-$0), mgdl: 100) })
        }
        #expect(AppModel.nightscoutWait(snap(nil, ages: []), now: now) == .nightscout(.connecting))
        #expect(AppModel.nightscoutWait(snap(.ok, ages: [60]), now: now) == nil)
        #expect(AppModel.nightscoutWait(snap(.ok, ages: [600]), now: now) == nil)  // late: the card's age says it
        #expect(AppModel.nightscoutWait(snap(.ok, ages: []), now: now) == .nightscout(.noGlucose))
        #expect(
            AppModel.nightscoutWait(snap(.ok, ages: [1200]), now: now)
                == .nightscout(.silent(since: now.timeIntervalSince1970 - 1200)))
        #expect(AppModel.nightscoutWait(snap(.network, ages: [], online: false), now: now) == .nightscout(.offline))
        #expect(
            AppModel.nightscoutWait(snap(.server, ages: []), now: now)
                == .nightscout(.unreachable(host: "ns.example.org")))
        #expect(AppModel.nightscoutWait(snap(.rateLimited, ages: []), now: now) == .nightscout(.rateLimited))
        #expect(
            NoDataText.of(.nightscout(.silent(since: now.timeIntervalSince1970 - 1200)), now: now.timeIntervalSince1970)
                == NoDataText(
                    title: "Nothing new from Nightscout",
                    body: "Its last reading was 20 min ago. Check the app that uploads to it."))
        // the status card says each state with its action
        #expect(NightscoutStatus.of(snap(.ok, ages: [130]), now: now).text == "Live · last reading 2 min ago")
        #expect(NightscoutStatus.of(snap(.ok, ages: [30]), now: now).text == "Live · last reading just now")
        #expect(NightscoutStatus.of(snap(.ok, ages: [600]), now: now).text == "Late · last reading 10 min ago")
        #expect(NightscoutStatus.of(snap(.refused, ages: [60]), now: now).action == .signIn)
        #expect(NightscoutStatus.of(snap(.server, ages: []), now: now).action == .tryAgain)
        #expect(
            NightscoutStatus.of(snap(.server, ages: []), now: now).text
                == "No answer from ns.example.org. Check the address.")
    }

    @Test func connectGoesFromTheFormToTheFirstReading() {
        let now = clock.now
        var s = NightscoutSnapshot(host: "ns.example.org")
        #expect(NightscoutConnect.stage(s, site: "", now: now) == .form)
        #expect(NightscoutConnect.stage(s, site: Self.site, now: now) == .connecting)
        s.outcome = .refused
        guard case .failed(let status) = NightscoutConnect.stage(s, site: Self.site, now: now) else {
            Issue.record("refused: not failed")
            return
        }
        #expect(status.text == "Nightscout refused the token.")
        s.outcome = .ok
        #expect(
            NightscoutConnect.stage(s, site: Self.site, now: now) == .waiting(NightscoutStatus.of(s, now: now).text))
        s.readings = [Reading(t: now.addingTimeInterval(-60), mgdl: 120)]
        #expect(NightscoutConnect.stage(s, site: Self.site, now: now) == .received)
    }

    @MainActor @Test func theSiteFieldTakesAPastedTokenAndRefusesPlainHttp() async {
        let secrets = InMemorySecretStore()
        let store = InMemorySettingsStore()
        let m = NightscoutModel(store: store, secrets: secrets)
        var told: String?
        m.secretChanged = { told = $0 }
        m.siteDraft = "https://NS.example.org/?token=\(Self.token)"
        m.typed(m.siteDraft)
        #expect(m.siteDraft == Self.site && m.secretDraft == Self.token)
        m.connect()
        #expect(store.value(MacSettings.nightscoutURL) == Self.site)
        #expect(NightscoutModel.secret(secrets) == Self.token && told == Self.token)
        #expect(m.secretDraft.isEmpty && m.hasSecret)
        m.siteDraft = "http://ns.example.org"
        m.connect()
        #expect(m.problem == .https && store.value(MacSettings.nightscoutURL) == Self.site)
        // a new token, or the same address written another way: the same site, nothing to ask
        m.siteDraft = "https://ns.example.org/api/v1/"
        m.connect()
        #expect(m.confirmingSite == nil && store.value(MacSettings.nightscoutURL) == Self.site)
        // another site: whose it is is asked first
        m.siteDraft = "https://other.example.org"
        m.connect()
        #expect(m.confirmingSite == "https://other.example.org" && store.value(MacSettings.nightscoutURL) == Self.site)
        // someone else's: the history isn't taken along
        var moves: [String] = []
        m.moveSite = { from, to in
            moves.append("\(from)>\(to)")
            #expect(store.value(MacSettings.nightscoutURL) == from, "before the new site is read")
        }
        store.set(5.0, for: MacSettings.manualStart)
        m.commit("https://other.example.org")
        #expect(store.value(MacSettings.nightscoutURL) == "https://other.example.org")
        #expect(moves.isEmpty && store.value(MacSettings.manualStart) == 0)
        // the same person's: it goes on under the new address, the sensor's start too
        store.set(5.0, for: MacSettings.manualStart)
        m.siteDraft = "https://third.example.org"
        m.connect()
        m.samePerson("https://third.example.org")
        m.asksWhose = false
        await m.moving?.value
        #expect(moves == ["https://other.example.org>https://third.example.org"])
        #expect(store.value(MacSettings.nightscoutURL) == "https://third.example.org" && m.confirmingSite == nil)
        #expect(store.value(MacSettings.manualStart) == 5)
    }

    /// The answer to *Is it the same person?* as the dialog gives it (#352): the button's action, then the dialog's binding
    /// goes false, and only then any task the action started. *Same Person* did nothing: it read the address too late.
    /// The same person's readings, treatments and pump go on under the new address; another person's never meet them.
    @MainActor @Test(arguments: [true, false])
    func theAnswerCarriesTheSiteItIsAbout(same: Bool) async throws {
        let other = "https://other.example.org"
        let dir = FileManager.default.temporaryDirectory.appending(path: "ns-moved-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: dir) }
        let source = NightscoutSource(
            http: http(other: "other.example.org"), kept: dir.appending(path: "kept"), clock: clock,
            sleep: { _ in try await Task.sleep(for: .seconds(3600)) })
        let pumps = PumpFileStore(directory: dir, clock: clock)
        let was = NightscoutPump.sourceId(root: Self.site)
        let goesOn = NightscoutPump.sourceId(root: other)
        var pump = FollowerPumpTests.info()
        pump.id = was
        let t = Int64(clock.now.timeIntervalSince1970) - 600
        try await pumps.store(pump, FollowerPumpTests.update(t, iob: 2.4))
        let plan = LaunchPlan(mode: .normal, services: .all, data: .user(home: URL(fileURLWithPath: "/Users/u")))
        let model = AppModel(plan: plan, clock: clock, nightscout: source, pumpStore: pumps)
        // Settings › Source › Nightscout, wired as `AppDelegate` does
        let store = InMemorySettingsStore()
        let m = NightscoutModel(store: store, secrets: InMemorySecretStore())
        m.moveSite = { [weak model] from, to in await model?.moveNightscout(from: from, to: to) }
        m.secretChanged = { [weak model] secret in
            model?.nightscoutConfig = NightscoutConfig(site: store.value(MacSettings.nightscoutURL), secret: secret)
        }
        model.run()
        model.sourceKind = .nightscout
        m.siteDraft = Self.site
        m.secretDraft = Self.token
        m.connect()
        await until { model.readings.count == 2 && model.treatments.count == 2 }

        m.siteDraft = other
        m.connect()
        #expect(m.asksWhose)
        let asked = try #require(m.confirmingSite)
        if same { m.samePerson(asked) } else { m.commit(asked) }
        m.asksWhose = false
        await m.moving?.value
        #expect(m.site == other && !m.asksWhose)
        await until { model.readings.last?.mgdl == 140 }
        #expect(model.readings.map(\.mgdl) == (same ? [128, 131, 140] : [140]))
        #expect(model.treatments.count == (same ? 2 : 0))
        let kept = KeptHistory.notShown(with: KeptHistory.id(.nightscout, other), in: dir.appending(path: "kept")).map(
            \.id)
        #expect(kept == (same ? [] : [KeptHistory.id(.nightscout, Self.site)]))
        #expect(try await pumps.rows(goesOn)?.iob.map(\.units) == (same ? [2.4] : nil))
        #expect(try await pumps.rows(was)?.iob.map(\.units) == (same ? nil : [2.4]))
        // Cancel (or Escape): the site read stays, in the field too, and the token typed for the other one goes
        m.siteDraft = Self.site
        m.secretDraft = "sukrara-another"
        m.connect()
        m.asksWhose = false
        #expect(m.site == other && m.confirmingSite == nil)
        #expect(m.siteDraft == other && m.secretDraft.isEmpty)
        await model.stop()
    }

    /// The answer has the token typed for its site, whether the dialog closes before its button acts or after; one typed for
    /// a site that was cancelled never goes with another.
    @MainActor @Test(arguments: [true, false])
    func theAnswerCarriesTheTokenTypedForIt(closesFirst: Bool) async {
        let secrets = InMemorySecretStore()
        let m = NightscoutModel(store: InMemorySettingsStore(), secrets: secrets)
        m.siteDraft = Self.site
        m.secretDraft = Self.token
        m.connect()
        m.siteDraft = "https://other.example.org"
        m.secretDraft = "sukrara-cancelled"
        m.connect()
        m.asksWhose = false
        #expect(NightscoutModel.secret(secrets) == Self.token)
        m.siteDraft = "https://third.example.org"
        m.secretDraft = "sukrara-third"
        m.connect()
        if closesFirst { m.asksWhose = false }
        m.samePerson("https://third.example.org")
        if !closesFirst { m.asksWhose = false }
        await m.moving?.value
        #expect(m.site == "https://third.example.org" && m.siteDraft == m.site)
        #expect(NightscoutModel.secret(secrets) == "sukrara-third" && m.secretDraft.isEmpty)
    }

    /// Setup's Connect with a mistyped address, then the right one: nothing was ever read from the first, so nobody is asked
    /// whose it is. Once a site has answered, or when the source doesn't say, it is asked.
    @MainActor @Test func aSiteThatNeverAnsweredAsksNothing() async {
        let refusing = model(http(refuse: true))
        let answering = model(http())
        defer { for m in [refusing, answering] { try? FileManager.default.removeItem(at: m.1) } }
        for (model, asks) in [(refusing.0, false), (answering.0, true)] {
            model.run()
            model.sourceKind = .nightscout
            model.nightscoutConfig = NightscoutConfig(site: Self.site, secret: Self.token)
            await until { model.nightscoutSnapshot.outcome != nil }
            let m = NightscoutModel(store: InMemorySettingsStore(), secrets: InMemorySecretStore())
            m.siteDraft = Self.site
            m.connect()
            m.siteDraft = "https://other.example.org"
            m.connect()
            #expect(m.asksWhose, "not known: asked")
            m.asksWhose = false
            m.snapshot = { [weak model] in model?.nightscoutSnapshot ?? .off }
            m.siteDraft = "https://other.example.org"
            m.connect()
            #expect(m.asksWhose == asks && m.site == (asks ? Self.site : "https://other.example.org"))
            await model.stop()
        }
    }

    /// #392: *Yes* in setup while a source reads here stopped it at once; it goes on until they allow this Mac.
    @Test func yesWhileASourceReadsAsksBesideIt() {
        let settings = SettingsModel(
            store: scratchStore(), follow: FollowModel(status: .notFollowing, actions: nil), version: "t")
        settings.source.choose(SourceSpec(kind: .nightscout))
        settings.store.set("https://site.example.org", for: MacSettings.nightscoutURL)
        let setup = SetupModel(settings: settings)
        setup.complete(.welcome)
        setup.pickedPhone = true
        setup.choosePhone()
        #expect(setup.flow.current == .follow && setup.asksToFollow)
        #expect(settings.source.stored == SourceSpec(kind: .nightscout))
        // no: the sources this Mac reads itself, as before
        setup.back()
        setup.pickedPhone = false
        setup.choosePhone()
        #expect(!setup.asksToFollow)
    }

    /// #392: *Follow* chose another Sukrara at once, whatever read here. It waits beside a source that reads; with none, the link
    /// is the source. While it waits, nothing says that the source goes on where it has nothing left to read.
    @Test func followingWaitsBesideASourceThatReads() {
        let follow = FollowModel(status: .notFollowing, actions: nil)
        let settings = SettingsModel(store: scratchStore(), follow: follow, version: "t")
        settings.source.choose(SourceSpec(kind: .nightscout))
        settings.store.set("https://site.example.org", for: MacSettings.nightscoutURL)
        #expect(settings.beginFollow())
        #expect(settings.source.stored == SourceSpec(kind: .nightscout))
        for answer in [LinkRules.Answer.none, .compare, .declined, .expired] {
            let reads = AskedFollow.note(answer, reads: true)
            let nothing = AskedFollow.note(answer, reads: false)
            #expect(reads.contains("your source goes on") && !nothing.contains("source"))
        }
        #expect(AskedFollow.note(.allowed, reads: true) == "Your source goes on, with its alerts, until you follow.")
        #expect(!AskedFollow.note(.allowed, reads: false).contains("source"))
        // *Follow*: the link takes its place, without the pump that was picked for another source
        settings.source.pendingPump = "omnipod5"
        settings.followAllowed()
        #expect(settings.source.stored == .sukrara && settings.source.pendingPump == nil)
        settings.source.choose(SourceSpec(kind: .nightscout))
        settings.store.set("", for: MacSettings.nightscoutURL)
        #expect(!settings.beginFollow())
        #expect(settings.source.stored == .sukrara)
    }

    /// The request as Settings › Source and the panel show it: whose turn it is, and why it ended.
    @Test func aRequestBesideASourceSaysWhoseTurnItIs() {
        let follow = FollowModel(status: .waiting(wearer: "Ana", pairing: nil), actions: nil)
        #expect(follow.asked == nil)  // the link is the source: its own pages say so
        follow.beside = true
        #expect(follow.asked == LinkRules.Answer.none)
        follow.status = .waiting(wearer: "Ana", pairing: .init(code: nil, confirmed: false))
        #expect(follow.asked == LinkRules.Answer.none)
        follow.status = .waiting(wearer: "Ana", pairing: .init(code: "123456", confirmed: false))
        #expect(follow.asked == .compare)
        follow.status = .waiting(wearer: "Ana", pairing: .init(code: "123456", confirmed: true))
        #expect(follow.asked == LinkRules.Answer.none)
        follow.status = .inviteExpired
        #expect(follow.asked == .expired)
        follow.status = .allowed(wearer: "Ana")
        #expect(follow.asked == .allowed)
        #expect(AskedFollow.text(.allowed, name: "the person who invited you").first == "T")
        follow.status = .revoked
        #expect(follow.asked == .removed)
        follow.beside = false
        follow.status = .following(wearer: "Ana", lastReading: nil, canWrite: false)
        #expect(follow.asked == nil)
    }

    /// docs/44 "The journey": the Mac asks *Do you have Sukrara on your phone?* first; yes follows it (no source
    /// step), no reads it online (Whose glucose → Source without another Sukrara → Connect). Back never changes
    /// anything and steps over the source step when the phone is followed.
    @Test func theFirstQuestionChoosesFollowOrOnline() {
        let settings = SettingsModel(
            store: scratchStore(), follow: FollowModel(status: .notFollowing, actions: nil), version: "t")
        let yes = SetupModel(settings: settings)
        yes.complete(.welcome)
        #expect(yes.flow.current == .phone)
        // nothing answered: Yes is preselected (the recommended answer)
        #expect(yes.phone)
        yes.choosePhone()
        #expect(yes.flow.current == .follow && settings.source.stored == .sukrara)
        yes.back()
        #expect(yes.flow.current == .phone)
        // changing the answer to no asks the pump, then the source, though yes had completed its step
        yes.pickedPhone = false
        yes.choosePhone()
        #expect(yes.flow.current == .pump)
        yes.answerPump(nil)
        #expect(yes.flow.current == .source)

        let settings2 = SettingsModel(
            store: scratchStore(), follow: FollowModel(status: .notFollowing, actions: nil), version: "t")
        let no = SetupModel(settings: settings2)
        no.complete(.welcome)
        no.pickedPhone = false
        no.choosePhone()
        #expect(no.flow.current == .pump)
        no.answerPump(nil)
        #expect(no.flow.current == .source && no.pickedKind == .nightscout)
        no.chooseSource()
        #expect(no.flow.current == .follow && no.runningKind == .nightscout)
        no.back()
        #expect(no.flow.current == .source)
        #expect(settings2.source.stored == SourceSpec(kind: .nightscout))
    }

    @Test func aMacSetUpBeforeTheQuestionIsNotAskedIt() {
        let store = scratchStore()
        SourceSpec.sukrara.store(in: store)
        SetupFlow(states: [
            .welcome: .done, .source: .done, .follow: .done, .alerts: .done, .notifications: .done,
            .openAtLogin: .done,
        ]).save(to: store)
        let m = SetupModel(
            settings: SettingsModel(
                store: store, follow: FollowModel(status: .notFollowing, actions: nil), version: "t"))
        #expect(m.flow.isComplete)
    }

    @Test func pulledEntriesAreReadOnlyAndSaySo() {
        let pulled = Treatment(id: "p", k: .carbs, a: 40, t: 100, u: 1, o: .phone)
        let own = Treatment(id: "o", k: .rapid, a: 2, t: 200, u: 1, o: .mac)
        let m = TreatmentsModel(rows: [], canWrite: true, actions: nil)
        m.pulled = ["p"]
        m.sync([pulled, own], deliveries: ["o": .sent], canWrite: true)
        let rows = Dictionary(uniqueKeysWithValues: m.rows.map { ($0.id, $0) })
        #expect(m.canChange(rows["o"]!) && !m.canChange(rows["p"]!))
        #expect(m.shown(rows["o"]!) == nil)  // nothing to say about an entry that's in the log
    }
}
