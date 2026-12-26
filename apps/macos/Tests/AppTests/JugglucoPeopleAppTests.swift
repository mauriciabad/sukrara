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

/// *Is it the same person?* about another Juggluco (#323) in the app: the panel says it, *No data* counts as always, and
/// someone else starts without the mutes and the readings of the one before.
@MainActor @Suite struct JugglucoPeopleAppTests {
    let clock = FakeClock(Date(timeIntervalSince1970: 1_800_000_030), steady: true)
    let notifier = RecordingNotifier()
    let wake = RecordingWake()

    func until(_ ok: () -> Bool) async {
        for _ in 0..<800 where !ok() { try? await Task.sleep(for: .milliseconds(10)) }
    }

    @Test func anotherJugglucoWaitsForAnAnswerAndNoDataCounts() async {
        let dir = FileManager.default.temporaryDirectory.appending(path: "juggluco-app-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: dir) }
        let (ana, leo) = ("192.168.1.50", "192.168.1.20")
        let phones = JugglucoPhones(clock)
        phones[ana] = .init(sensors: [("ANA1", 1_799_300_000)], mgdl: 110)
        let kept = dir.appending(path: "kept")
        let mac = [LanInterface(address: LanAddress("192.168.1.10")!, netmask: LanAddress("255.255.255.0")!)]
        let clock = clock
        let lan = JugglucoLanSource(
            http: phones.http,
            open: { who in
                LanHistory(
                    readings: ReadingsFileStore(
                        directory: KeptHistory.folder(KeptHistory.id(.lanJuggluco, who), in: kept), clock: clock))
            }, kept: kept, people: nil, clock: clock, interfaces: { mac },
            sleep: { if $0 >= 30 { try await Task.sleep(for: .seconds(3600)) } }, pause: { _ in })
        let alerts = AlertController(
            settings: AlertSettings(), clock: clock, store: MemoryAlertStore(), notifier: notifier, wake: wake)
        let plan = LaunchPlan(mode: .normal, services: .all, data: .user(home: URL(fileURLWithPath: "/Users/u")))
        let model = AppModel(plan: plan, clock: clock, alerts: alerts, lan: lan, kept: kept)
        model.sourceKind = .lanJuggluco
        model.lanConfig = LanConfig()
        model.run()
        await until { !model.readings.isEmpty }
        alerts.perform(.muteAll(until: clock.now.addingTimeInterval(8 * 3600)))
        alerts.perform(.unmuteAll)
        alerts.perform(.mute(.high, minutes: 480))
        // Ana's phone leaves and Leo's, high, answers
        phones[ana] = nil
        phones[leo] = .init(sensors: [("LEO1", 1_799_300_000)], mgdl: 230, second: 20)
        clock.advance(by: 300)
        model.retryLan()
        await until { model.lanSnapshot.asks }
        #expect(model.noDataReason == .juggluco(.another) && model.noDataReason?.action == .juggluco)
        #expect(model.readings.allSatisfy { $0.mgdl < 120 } && model.keptNotShown().isEmpty)
        var rang = 0
        func noData() -> Int {
            notifier.posts.filter { if case .post(.noData, _, true, _) = $0 { true } else { false } }.count
        }
        for minute in 1...20 where rang == 0 {
            clock.advance(by: 60)
            if let at = wake.at, at <= clock.now { alerts.tick() }
            if noData() > 0 { rang = minute }
        }
        // 20 minutes after Ana's last reading (30 s before the 5 minutes)
        #expect((14...15).contains(rang), "\(rang)")
        // the question, as Settings asks it
        let settings = JugglucoModel(store: InMemorySettingsStore())
        settings.state = { model.lanSnapshot.state }
        settings.snapshot = { model.lanSnapshot }
        settings.answer = { model.answerLan($0, host: $1) }
        #expect(settings.asked == leo)
        settings.close(leo)
        #expect(settings.asked == nil)
        settings.asking = true
        #expect(settings.asked == leo)
        let question = JugglucoModel.question(leo, answer: settings.answer)
        #expect(question.answers.count == 2 && question.answers.allSatisfy { !$0.destructive })
        question.answers[1].act()
        await until { model.readings.last.map { $0.mgdl >= 230 } == true }
        #expect(model.readings.allSatisfy { $0.mgdl >= 230 } && model.noDataReason == nil)
        // nothing of Ana's is Leo's: his high rings
        #expect(alerts.ui.quiets.isEmpty)
        #expect(notifier.posts.contains { if case .post(.high, _, true, _) = $0 { true } else { false } })
        await until { model.keptNotShown().count == 1 }
        #expect(model.keptNotShown().map(\.id) == [KeptHistory.id(.lanJuggluco, LanPeople.first)])
        let anas = await KeptHistory.readings(KeptHistory.id(.lanJuggluco, LanPeople.first), in: kept)
        #expect(!anas.isEmpty && anas.allSatisfy { $0.mgdl < 120 })
        await model.stop()
    }
}
