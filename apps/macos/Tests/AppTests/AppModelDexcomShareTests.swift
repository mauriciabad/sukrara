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

/// Dexcom Share as the Mac's source (docs/56), over a fake Dexcom Share (no account, no network): the card, the alerts,
/// this Mac's own treatment log, the sensor started by hand, the no-data reasons, Connect and Settings › Source's words.
@MainActor @Suite struct AppModelDexcomShareTests {
    let clock = FakeClock()
    let http: FakeDexcomShareHTTP

    init() { http = FakeDexcomShareHTTP(clock: clock) }

    /// The running app over the fake, with Settings wired as `AppDelegate` wires it.
    @MainActor private final class Run {
        let store = InMemorySettingsStore()
        let model: AppModel
        let settings: SettingsModel
        let dir = FileManager.default.temporaryDirectory.appending(path: "dexcom-app-\(UUID().uuidString)")
        var dexcom: DexcomShareModel { settings.dexcomShare }

        init(_ http: FakeDexcomShareHTTP, clock: FakeClock, alerts: AlertController? = nil) {
            let source = DexcomShareSource(
                http: http, directory: dir, kept: dir.appending(path: "kept"), secrets: InMemorySecretStore(),
                clock: clock,
                sleep: { _ in try await Task.sleep(for: .seconds(3600)) })
            let plan = LaunchPlan(mode: .normal, services: .all, data: .user(home: URL(fileURLWithPath: "/Users/u")))
            let model = AppModel(
                plan: plan, clock: clock, alerts: alerts, dexcomShare: source, kept: dir.appending(path: "kept"))
            let settings = SettingsModel(
                store: store, follow: FollowModel(status: .notFollowing, actions: nil), version: "0.24.0")
            (self.model, self.settings) = (model, settings)
            let d = settings.dexcomShare
            d.haptic = { _ in }
            d.now = { clock.now }
            d.available = { true }
            d.snapshot = { model.dexcomShareSnapshot }
            d.sensor = { model.dexcomShareSensor }
            d.signIn = { await model.connectDexcomShare(region: $0, name: $1, password: $2) }
            d.checkSource = { await model.checkDexcomShare() }
            d.settle = { await model.settleDexcomShare(same: $0) }
            d.signOutSource = { model.signOutDexcomShare() }
            d.regionDraft = .ous
            model.run()
            model.sourceKind = .dexcomShare
        }

        /// What `AppDelegate` does when a setting changes.
        func sync() {
            let account = store.value(MacSettings.dexcomShareAccount)
            model.dexcomShareConfig = account.isEmpty ? nil : DexcomShareConfig(account: account)
            model.sensorLifeSettings = SensorLifeSettings(store: store)
        }

        func signIn(_ name: String = "ana", password: String = FakeDexcomShareHTTP.password) async {
            dexcom.nameDraft = name
            dexcom.passwordDraft = password
            dexcom.connect()
            await dexcom.settled()
            sync()
        }

        func until(_ ok: () -> Bool) async {
            for _ in 0..<500 where !ok() { try? await Task.sleep(for: .milliseconds(10)) }
            #expect(ok())
        }

        func end() async {
            await model.stop()
            try? FileManager.default.removeItem(at: dir)
        }
    }

    @Test func dexcomShareFeedsTheCardTheAlertsAndTheOwnLog() async {
        let alerts = AlertController(
            settings: AlertSettings(), clock: clock, store: MemoryAlertStore(), notifier: RecordingNotifier(),
            wake: RecordingWake())
        let r = Run(http, clock: clock, alerts: alerts)
        await r.until { r.model.noDataReason == .dexcomShare(.notSignedIn) }
        #expect(r.model.noDataReason?.action == .dexcomShare)
        #expect(r.dexcom.mode == .form)
        await r.signIn()
        #expect(r.store.value(MacSettings.dexcomShareAccount) == FakeDexcomShareHTTP.identity("ana"))
        #expect(r.dexcom.passwordDraft.isEmpty)
        #expect(AddTreatmentAvailability(r.model) == .available)
        await r.until { r.model.readings.last?.mgdl == 120 && r.dexcom.mode == .connected }
        #expect(r.model.statusTitle.hasPrefix("120") && r.model.noDataReason == nil)
        #expect(r.model.onlinePath?.site == "Dexcom Share" && r.model.onlinePath?.path == .internet)
        #expect(!alerts.mirroring && alerts.nextWake != nil)
        #expect(DexcomShareConnect.received(r.dexcom))
        // one sign-in for the form and the source that goes on from it
        #expect(http.signIns == 1)
        // the sensor: only what the person says, replaced in the Dexcom app
        #expect(r.model.sensor == nil)
        let start = clock.now.timeIntervalSince1970 - 2 * 86_400
        r.store.set(start, for: MacSettings.manualStart)
        r.sync()
        #expect(r.model.sensor?.start == start && r.model.sensor?.renew == .dexcomApp)
        // this Mac's own treatment log
        let carbs = Treatment(
            id: UUID().uuidString.lowercased(), k: .carbs, a: 30, t: Int64(clock.now.timeIntervalSince1970), n: "",
            u: Int64(clock.now.timeIntervalSince1970 * 1000), o: .mac)
        #expect(await r.model.writeDexcomShare(carbs))
        await r.until { r.model.treatments.count == 1 && r.model.marks.count == 1 }
        // another source: Dexcom's readings and the log leave the card, and nobody asks Dexcom any more
        r.model.sourceKind = .lanJuggluco
        await r.until { r.model.readings.isEmpty && !r.model.dexcomShareSnapshot.running }
        #expect(r.model.treatments.isEmpty && r.model.marks.isEmpty)
        await r.end()
    }

    /// What an assistant is told (docs/69): nothing before the source answered, and an age that counts to now,
    /// also between two things the card draws.
    @Test func anAssistantHearsTheAgeNow() async throws {
        let run = Run(http, clock: clock)
        let ask = AssistantQuestion.now
        #expect(AssistantAnswer.of(ask, run.model.assistantFacts).error)
        await run.signIn()
        await run.until { run.model.assistantFacts.ready && run.model.readings.last != nil }
        #expect(!AssistantAnswer.of(ask, run.model.assistantFacts).error)
        #expect(run.model.assistantFacts.whose == .source("Dexcom Share"))
        #expect(run.model.assistantFacts.log == .here, "Dexcom brings no treatments")
        let latest = try #require(run.model.readings.last?.t)
        clock.advance(by: 100)
        let card = run.model.assistantFacts.card
        #expect(card.now == clock.now.timeIntervalSince1970)
        #expect(card.now - latest.timeIntervalSince1970 >= 100)
    }

    /// Refused: nothing is saved, the second in a row says what comes next; locked: *Sign In* waits, with the time.
    @Test func aRefusedAndALockedSignIn() async {
        let r = Run(http, clock: clock)
        await r.signIn(password: "wrong")
        #expect(r.dexcom.result == .refused(again: false) && r.dexcom.mode == .form)
        #expect(DexcomShareModel.problem(r.dexcom.result)?.contains("More wrong tries") == false)
        r.dexcom.edited()
        #expect(r.dexcom.result == nil)
        await r.signIn(password: "wrong")
        #expect(DexcomShareModel.problem(r.dexcom.result)?.hasSuffix("in the Dexcom app too.") == true)
        http.change { $0.signIn = FakeDexcomShareHTTP.State.fault("SSO_AuthenticateMaxAttemptsExceeded") }
        await r.signIn()
        await r.until { r.dexcom.wait != nil }
        let calls = http.calls.count
        // greyed, and Return in the field asks nothing either
        r.dexcom.connect()
        await r.dexcom.settled()
        #expect(http.calls.count == calls)
        // another name isn't locked, and the lock ends by itself
        r.dexcom.nameDraft = "leo"
        #expect(r.dexcom.wait == nil)
        r.dexcom.nameDraft = "ana"
        clock.advance(by: 16 * 60)
        #expect(r.dexcom.wait == nil)
        #expect(r.store.value(MacSettings.dexcomShareAccount).isEmpty)
        await r.end()
    }

    /// Signed in without glucose: a step of its own; *Try Again* needs no password; *Use It Anyway* says why home is empty.
    @Test func anAccountWithoutGlucose() async {
        http.change { $0.noGlucose = true }
        let r = Run(http, clock: clock)
        await r.signIn()
        await r.until { r.dexcom.mode == .noGlucose }
        #expect(r.store.value(MacSettings.dexcomShareAccount).isEmpty)
        #expect(r.model.noDataReason == .dexcomShare(.noGlucose))
        r.dexcom.check()
        await r.dexcom.settled()
        #expect(r.dexcom.mode == .noGlucose && http.signIns == 1)
        r.dexcom.useAnyway()
        r.sync()
        await r.until { r.dexcom.mode == .connected }
        #expect(r.model.noDataReason == .dexcomShare(.noGlucose))
        let status = DexcomShareStatus.of(r.dexcom.snapshot(), sensor: nil, now: clock.now)
        #expect(status.action == .tryAgain && status.text.hasPrefix("Dexcom Share has no glucose."))
        #expect(!DexcomShareConnect.received(r.dexcom))
        await r.end()
    }

    /// Another account while this Mac holds one's readings: asked first; *Cancel* keeps the first one, *Same Person* goes
    /// on with the history and the sensor, *Someone Else* keeps it apart.
    @Test func anotherAccountAsksWhoseItIs() async {
        let r = Run(http, clock: clock)
        await r.signIn()
        await r.until { r.model.readings.count == 12 }
        let start = clock.now.timeIntervalSince1970 - 86_400
        r.store.set(start, for: MacSettings.manualStart)
        r.dexcom.change()
        #expect(r.dexcom.mode == .form && r.dexcom.nameDraft == "ana" && r.dexcom.keeps)
        await r.signIn("leo")
        await r.until { r.dexcom.snapshot().pending == .glucose }
        #expect(r.dexcom.confirming == FakeDexcomShareHTTP.identity("leo"))
        // the password's field emptied says it changed: the form stays under the question
        r.dexcom.edited()
        #expect(r.dexcom.mode == .form)
        #expect(r.store.value(MacSettings.dexcomShareAccount) == FakeDexcomShareHTTP.identity("ana"))
        await r.dexcom.keep()
        await r.until { r.dexcom.mode == .connected && r.dexcom.snapshot().name == "ana" }
        // the same person's new account
        r.dexcom.change()
        await r.signIn("ana2")
        r.dexcom.answer(same: true)
        // the dialog closes: the answer is already taken
        r.dexcom.confirming = nil
        await r.dexcom.settled()
        r.sync()
        await r.until { r.dexcom.mode == .connected && r.model.readings.count >= 12 }
        #expect(r.store.value(MacSettings.dexcomShareAccount) == FakeDexcomShareHTTP.identity("ana2"))
        #expect(r.store.value(MacSettings.manualStart) == start)
        #expect(r.model.keptNotShown().isEmpty)
        // somebody else's
        r.dexcom.change()
        await r.signIn("leo")
        r.dexcom.answer(same: false)
        // the dialog closes: the answer is already taken
        r.dexcom.confirming = nil
        await r.dexcom.settled()
        r.sync()
        await r.until { r.model.keptNotShown().count == 1 }
        #expect(r.store.value(MacSettings.manualStart) == 0)
        #expect(r.model.keptNotShown().first?.kind == .dexcomShare)
        await r.end()
    }

    /// *Cancel* while signing in: back to the fields as they were, nothing saved, whatever the answer says later.
    @Test func aSignInCanBeCancelled() async {
        http.change { $0.before = { _ in try? await Task.sleep(for: .milliseconds(200)) } }
        let r = Run(http, clock: clock)
        r.dexcom.nameDraft = "ana"
        r.dexcom.passwordDraft = FakeDexcomShareHTTP.password
        r.dexcom.connect()
        #expect(r.dexcom.busy)
        r.dexcom.cancel()
        #expect(!r.dexcom.busy && r.dexcom.nameDraft == "ana" && !r.dexcom.passwordDraft.isEmpty)
        try? await Task.sleep(for: .milliseconds(900))
        #expect(r.dexcom.result == nil && r.dexcom.snapshot().name.isEmpty)
        #expect(r.store.value(MacSettings.dexcomShareAccount).isEmpty)
        await r.end()
    }

    /// *Sign Out*: the account goes and the readings stay, listed nowhere else while it is still the source.
    @Test func signingOut() async {
        let r = Run(http, clock: clock)
        await r.signIn()
        await r.until { !r.model.readings.isEmpty }
        r.dexcom.signOut()
        r.sync()
        await r.until { r.dexcom.snapshot().name.isEmpty }
        #expect(r.dexcom.mode == .form && r.model.noDataReason == .dexcomShare(.notSignedIn))
        await r.end()
    }

    @Test func eachHealthStateIsAReasonAndALineInWords() {
        let now = clock.now
        func snap(_ outcome: SourceHealth.Outcome?, ages: [TimeInterval], online: Bool = true) -> DexcomShareSnapshot {
            DexcomShareSnapshot(
                name: "ana", region: .ous, account: "ous:a", running: true, outcome: outcome, online: online,
                readings: ages.map { Reading(t: now.addingTimeInterval(-$0), mgdl: 100) })
        }
        func wait(_ s: DexcomShareSnapshot) -> NoDataReason? { AppModel.dexcomShareWait(s, s.health(at: now)) }
        func line(_ s: DexcomShareSnapshot) -> DexcomShareStatus { .of(s, sensor: nil, now: now) }
        #expect(wait(snap(nil, ages: [])) == .dexcomShare(.connecting))
        #expect(wait(snap(.ok, ages: [60])) == nil)
        #expect(line(snap(.ok, ages: [130])).text == "Live · last reading 2 min ago")
        #expect(wait(snap(.ok, ages: [])) == .dexcomShare(.noGlucose))
        #expect(wait(snap(.ok, ages: [2400])) == .dexcomShare(.silent(since: now.timeIntervalSince1970 - 2400)))
        #expect(
            line(snap(.ok, ages: [2400])).text
                == "Nothing new from Dexcom Share: its last reading was 40 min ago. Check that the phone with the Dexcom app is on and has internet."
        )
        #expect(wait(snap(.network, ages: [], online: false)) == .dexcomShare(.offline))
        #expect(wait(snap(.server, ages: [])) == .dexcomShare(.unreachable))
        #expect(line(snap(.server, ages: [])).page && !line(snap(.ok, ages: [])).page)
        #expect(wait(snap(.refused, ages: [])) == .dexcomShare(.signedOut))
        #expect(line(snap(.refused, ages: [])).action == .signIn)
        #expect(wait(snap(.rateLimited, ages: [])) == .dexcomShare(.rateLimited))
        #expect(line(snap(.rateLimited, ages: [])).action == nil)
        #expect(wait(snap(.retired, ages: [])) == .dexcomShare(.stopped))
        #expect(
            NoDataText.of(
                .dexcomShare(.silent(since: now.timeIntervalSince1970 - 2400)), now: now.timeIntervalSince1970)
                == NoDataText(
                    title: "Nothing new from Dexcom Share",
                    body:
                        "Its last reading was 40 min ago. Check that the phone with the Dexcom app is on and has internet."
                ))
        // a sensor started by hand 20 min ago, no reading of it yet
        let start = Int(now.timeIntervalSince1970) - 20 * 60
        let sensor = WearerSensor(start: start, end: start + 15 * 86_400, warmupEnd: start + 1800)
        let s = snap(.ok, ages: [4 * 3600])
        #expect(DexcomShareStatus.of(s, sensor: sensor, now: now).text.hasPrefix("Sensor warming up"))
        #expect(AppModel.dexcomShareWait(s, s.health(at: now, sensor: sensor)) == nil)
    }

    @Test func theListSaysWhatDexcomShareBrings() {
        #expect(SourceKind.dexcomShare.group == .online)
        #expect(SourceChoiceModel.title(.dexcomShare) == "Dexcom Share")
        #expect(SourceChoiceModel.means(.dexcomShare) == "What the Dexcom app shares, from any phone, iPhone too")
    }

    /// The country offered first is this Mac's own.
    @Test func theCountryIsTheMacsFirst() {
        #expect(DexcomShareModel(store: InMemorySettingsStore(), country: "US").regionDraft == .us)
        #expect(DexcomShareModel(store: InMemorySettingsStore(), country: "JP").regionDraft == .jp)
        #expect(DexcomShareModel(store: InMemorySettingsStore(), country: "ES").regionDraft == .ous)
        #expect(DexcomShareModel(store: InMemorySettingsStore(), country: nil).regionDraft == .ous)
    }
}
